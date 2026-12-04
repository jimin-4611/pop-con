"""[공통] 같은 Compose 프로젝트의 서비스와 반대편 워치독을 직접 검사한다."""

import fcntl
import http.client
import json
import os
import socket
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Thread
from urllib.parse import urlencode

PROJECT = os.environ["COMPOSE_PROJECT_NAME"]
NETWORK = os.environ.get("WATCHDOG_NETWORK", f"{PROJECT}_default")
INTERVAL = int(os.environ.get("WATCHDOG_INTERVAL_SECONDS", "10"))
FAILURE_SECONDS = int(os.environ.get("WATCHDOG_FAILURE_SECONDS", "180"))
if INTERVAL < 1 or FAILURE_SECONDS < INTERVAL:
    raise ValueError("Watchdog failure threshold must be at least one positive probe interval")
RECOVERY_SECONDS = max(30, INTERVAL * 3)
STATE = Path("/watchdog-state")
SELF = os.environ.get("HOSTNAME", "")
HTTP_TIMEOUT = 3
STOP_TIMEOUT = 15

# 의존 서비스가 없어도 응답할 경로만 자동 재시작에 사용한다.
# 미정의 서비스는 Docker 헬스 상태만 기록한다.
HTTP_PROBES = {
    "nginx": (80, "/livez", (204,)),
    "lb": (80, "/livez", (204,)),
    "spring": (8080, "/", (200, 301, 302, 303, 307, 308)),
    "spring-a": (8080, "/", (200, 301, 302, 303, 307, 308)),
    "spring-b": (8080, "/", (200, 301, 302, 303, 307, 308)),
    "spring-c": (8080, "/", (200, 301, 302, 303, 307, 308)),
    # The internal-token filter returns 401 without needing the PG or database.
    "payment": (8081, "/", (401,)),
    "rabbitmq": (15672, "/", (200,)),
    "watchdog-a": (8085, "/livez", (204,)),
    "watchdog-b": (8085, "/livez", (204,)),
}
last_pass = time.monotonic()


class DockerConnection(http.client.HTTPConnection):
    def connect(self):
        self.sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        self.sock.settimeout(self.timeout)
        self.sock.connect("/var/run/docker.sock")


def docker(method, path, timeout=5):
    connection = DockerConnection("localhost", timeout=timeout)
    try:
        connection.request(method, path)
        response = connection.getresponse()
        body = response.read()
        if response.status == 404:
            return None
        if response.status >= 400:
            raise OSError(f"Docker {method} {path}: HTTP {response.status}")
        return json.loads(body) if body else True
    finally:
        connection.close()


def inspect_running(container_id):
    target = docker("GET", f"/containers/{container_id}/json")
    if not target:
        return None
    labels = target["Config"]["Labels"] or {}
    status = target["State"]
    if labels.get("com.docker.compose.project") != PROJECT or status["Status"] != "running":
        return None
    if labels.get("com.docker.compose.oneoff", "false").lower() == "true":
        return None
    return target


def service_name(target):
    return target["Config"]["Labels"].get("com.docker.compose.service", "")


def check(target):
    service = service_name(target)
    if service not in HTTP_PROBES and service != "redis":
        return {"healthy": True, "unhealthy": False}.get(target["State"].get("Health", {}).get("Status"))

    endpoint = target["NetworkSettings"]["Networks"].get(NETWORK, {})
    address = endpoint.get("IPAddress")
    if not address:
        return None
    try:
        if service == "redis":
            with socket.create_connection((address, 6379), timeout=HTTP_TIMEOUT) as connection:
                connection.sendall(b"*1\r\n$4\r\nPING\r\n")
                with connection.makefile("rb") as reader:
                    return reader.readline(256) == b"+PONG\r\n"

        port, path, expected = HTTP_PROBES[service]
        connection = http.client.HTTPConnection(address, port, timeout=HTTP_TIMEOUT)
        try:
            connection.request("GET", path)
            return connection.getresponse().status in expected
        finally:
            connection.close()
    except (OSError, http.client.HTTPException):
        return False


def can_restart(target):
    service = service_name(target)
    return service == "redis" or service in HTTP_PROBES


def log(message):
    print(f"[{time.strftime('%Y-%m-%d %H:%M:%S')}] {message}", flush=True)


def change_restart_record(target, recovering, label):
    container_id = target["Id"]
    marker = STATE / f"{container_id}.attempted"
    # 두 워치독이 같은 컨테이너를 재시작하거나 서로 동시에 재시작하지 않게 한다.
    with (STATE / "restart.lock").open("a") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            return False

        current = inspect_running(container_id)
        if not current or current["State"]["StartedAt"] != target["State"]["StartedAt"]:
            return True
        if recovering:
            if marker.exists() and check(current) is True:
                marker.unlink()
                log(f"{label}: recovered")
        elif marker.exists():
            log(f"{label}: still unhealthy after a restart attempt; operator attention required")
        elif check(current) is not False:
            return False
        else:
            marker.touch()
            log(f"{label}: restarting after {FAILURE_SECONDS}s without a healthy response")
            docker("POST", f"/containers/{container_id}/restart?t={STOP_TIMEOUT}", timeout=STOP_TIMEOUT + 15)
        return True


@dataclass
class Observation:
    started_at: str
    healthy: bool
    since: float
    reported: bool = False


def observe(target, healthy, observations):
    container_id = target["Id"]
    label = f"{service_name(target)} ({container_id[:12]})"
    started_at = target["State"]["StartedAt"]
    now = time.monotonic()
    previous = observations.get(container_id)
    if healthy is None:
        observations.pop(container_id, None)
        return
    if previous is None or previous.started_at != started_at or previous.healthy != healthy:
        previous = observations[container_id] = Observation(started_at, healthy, now)
        if not healthy:
            log(f"{label}: probe failed")
    elapsed = now - previous.since
    if healthy and elapsed >= RECOVERY_SECONDS and (STATE / f"{container_id}.attempted").exists():
        change_restart_record(target, True, label)
    if not healthy and elapsed >= FAILURE_SECONDS and not previous.reported:
        if can_restart(target):
            previous.reported = change_restart_record(target, False, label)
        else:
            log(f"{label}: unhealthy for {FAILURE_SECONDS}s; operator attention required")
            previous.reported = True


class HealthHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path != "/livez":
            self.send_error(404)
            return
        healthy = time.monotonic() - last_pass < max(INTERVAL * 3, STOP_TIMEOUT + 15) + 10
        self.send_response(204 if healthy else 503)
        self.end_headers()

    def log_message(self, *_args):
        pass


def main():
    global last_pass
    STATE.mkdir(parents=True, exist_ok=True)
    health = ThreadingHTTPServer(("0.0.0.0", 8085), HealthHandler)
    Thread(target=health.serve_forever, daemon=True).start()
    query = urlencode({"filters": json.dumps({"label": [f"com.docker.compose.project={PROJECT}"]})})
    observations = {}
    log(f"Watching Compose project {PROJECT}; probe every {INTERVAL}s; restart after {FAILURE_SECONDS}s")
    with ThreadPoolExecutor(max_workers=8) as executor:
        while True:
            started = time.monotonic()
            try:
                containers = docker("GET", f"/containers/json?{query}")
                ids = [item["Id"] for item in containers if not SELF or not item["Id"].startswith(SELF)]
                targets = [target for target in executor.map(inspect_running, ids) if target]
                active_ids = {target["Id"] for target in targets}
                for stale_id in observations.keys() - active_ids:
                    observations.pop(stale_id)
                for target, healthy in zip(targets, executor.map(check, targets)):
                    try:
                        observe(target, healthy, observations)
                    except (OSError, http.client.HTTPException) as error:
                        log(f"{service_name(target)}: {error}")
            except (OSError, http.client.HTTPException) as error:
                observations.clear()
                log(f"Docker API unavailable: {error}")
            last_pass = time.monotonic()
            time.sleep(max(0, INTERVAL - (last_pass - started)))


if __name__ == "__main__":
    main()
