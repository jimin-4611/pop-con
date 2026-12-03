# [T-06][T-07][T-08][T-18] 예매 오픈 k6 시나리오 실행 도우미
# 사용 예 (저장소 루트에서):
#   .\docker\loadtest\k6\run-ticketing-open.ps1
#   .\docker\loadtest\k6\run-ticketing-open.ps1 -Users 500 -UserOffset 300
#   .\docker\loadtest\k6\run-ticketing-open.ps1 -SkipWarmup
# 하는 일: 1) NGINX IP 제한 상향  2) 대기실 초기화  3) JVM 예열(예열용 행사)  4) k6 측정  5) DB 결과 요약
param(
    [int]$Users = 300,
    [int]$UserOffset = 0,
    [int]$SeatsPerUser = 2,
    [int]$TicketingId = 2,
    [int]$LoginSpreadSeconds = 30,
    # random: 남은 좌석에서 무작위, hot: 80%가 앞줄·가운데 인기 좌석으로 몰림
    [ValidateSet('random', 'hot')][string]$SeatPick = 'random',
    [switch]$SkipWarmup,
    # 예열은 lt0851 ~ lt1000을 쓴다. 측정 회원 범위와 겹치지 않게 한다
    [int]$WarmupUsers = 150,
    [int]$WarmupOffset = 850,
    [ValidateSet(1, 3)][int]$SpringServers = 3,
    [ValidateRange(0, 60)][int]$FixedAdmissionRate = 0,
    [ValidateRange(1, 100)][int]$HikariPoolSize = 10,
    [ValidateSet('A', 'B', 'C')][string]$ComparisonRound,
    [string]$ProjectName = 'popcon-loadtest',
    [switch]$ExternalTestDatabase,
    [switch]$Build
)
# docker는 진행 메시지를 stderr로 쓰므로 'Stop'이면 PowerShell 5.1이 오류로 본다. 종료 코드로 직접 확인한다
$ErrorActionPreference = 'Continue'
$root = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
$compose = @('compose', '-p', $ProjectName, '-f', (Join-Path $root 'compose.loadtest.yaml'))
if ($ExternalTestDatabase) {
    $compose += @('-f', (Join-Path $root 'compose.loadtest.remote-db.yaml'))
}

if ($UserOffset + $Users -gt 1000) {
    throw "테스트 회원은 lt0001~lt1000 입니다. UserOffset($UserOffset) + Users($Users) 가 1000을 넘습니다."
}
if (-not $SkipWarmup -and $UserOffset + $Users -gt $WarmupOffset) {
    throw "측정 회원(~lt$('{0:D4}' -f ($UserOffset + $Users)))이 예열 회원(lt$('{0:D4}' -f ($WarmupOffset + 1))~)과 겹칩니다. -SkipWarmup 또는 범위를 바꾸세요."
}

$runStamp = Get-Date -Format 'MMdd-HHmmssfff'
$admission = if ($FixedAdmissionRate -eq 0) { 'auto' } else { "fixed$FixedAdmissionRate" }
$runId = "measure-s$SpringServers-p$HikariPoolSize-$admission-$SeatPick-$runStamp"
$env:POPCON_LOADTEST_FIXED_ADMISSION_RATE = "$FixedAdmissionRate"
$env:POPCON_LOADTEST_HIKARI_POOL_SIZE = "$HikariPoolSize"
$env:POPCON_LOADTEST_RUN_ID = $runId
$env:POPCON_PG_PROVIDER = 'mock'
$grafanaPort = if ($env:POPCON_GRAFANA_PORT) { $env:POPCON_GRAFANA_PORT } else { '3000' }

function Invoke-K6([string[]]$k6Args) {
    & docker @compose run --rm --no-deps `
        -e BASE_URL=http://nginx `
        -e K6_PROMETHEUS_RW_SERVER_URL=http://prometheus:9090/api/v1/write `
        -e K6_PROMETHEUS_RW_TREND_AS_NATIVE_HISTOGRAM=true `
        -e K6_PROMETHEUS_RW_PUSH_INTERVAL=5s `
        k6 run --out experimental-prometheus-rw @k6Args /scripts/ticketing-open.js
}

function Invoke-Sql([string]$query, [string[]]$extra = @()) {
    if ($ExternalTestDatabase) {
        $previousPassword = $env:MYSQL_PWD
        try {
            $env:MYSQL_PWD = $env:POPCON_LT_DB_PASSWORD
            $query | & docker run --rm -i -e MYSQL_PWD mysql:9.7.2 mysql --default-character-set=utf8mb4 `
                --ssl-mode=REQUIRED --connect-timeout=8 --host=$env:POPCON_LT_DB_HOST `
                --port=$env:POPCON_LT_DB_PORT --user=$env:POPCON_LT_DB_USER `
                --database=$env:POPCON_LT_DB_NAME @extra
        } finally {
            $env:MYSQL_PWD = $previousPassword
        }
        return
    }
    $query | & docker @compose exec -T mysql sh -c ('MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" "$MYSQL_DATABASE" ' + ($extra -join ' '))
}

function Reset-WaitingRoom([int]$id) {
    $room = "popcon:ticketing:{$id}:waiting-room:"
    & docker @compose exec -T redis redis-cli DEL "${room}queue" "${room}heartbeat" "${room}admitted" "${room}state" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Redis 대기실을 초기화하지 못했습니다.' }
}

Write-Host "[1/5] Spring ${SpringServers}대, 서버당 DB 풀 ${HikariPoolSize}개, 입장 $admission"
$env:NGINX_API_RATE = '3000r/s'; $env:NGINX_API_BURST = '6000'
$env:NGINX_HOLD_RATE = '3000r/s'; $env:NGINX_HOLD_BURST = '6000'
if ($Build) {
    & docker @compose build spring-a nginx payment
    if ($LASTEXITCODE -ne 0) { throw '부하 테스트 이미지를 빌드하지 못했습니다.' }
}
$springServices = @('spring-a')
if ($SpringServers -eq 3) {
    $springServices += @('spring-b', 'spring-c')
} else {
    & docker @compose stop spring-b spring-c
    if ($LASTEXITCODE -ne 0) { throw 'Spring B·C를 중지하지 못했습니다.' }
}
& docker @compose up -d --no-build --wait --wait-timeout 180 @springServices payment
if ($LASTEXITCODE -ne 0) { throw '부하 테스트 Spring 또는 결제 서버를 시작하지 못했습니다.' }
& docker @compose up -d --no-build --no-deps --wait --wait-timeout 90 nginx prometheus grafana nginx-exporter redis-exporter
if ($LASTEXITCODE -ne 0) { throw 'NGINX 또는 모니터링 서비스가 준비되지 않았습니다.' }

Write-Host '[2/5] 대기실 초기화 (처음 50명 입장부터 다시 측정)'
if ($ComparisonRound) {
    $roundData = Invoke-Sql "SELECT t.ticketing_id, COUNT(*), SUM(s.status = 'AVAILABLE') FROM ticketing t JOIN event e ON e.event_id = t.event_id JOIN layout_seat s ON s.layout_id = t.seat_layout_id WHERE e.title = '팝콘 부하 비교 $ComparisonRound' GROUP BY t.ticketing_id" @('-N')
    if ($LASTEXITCODE -ne 0 -or -not $roundData) {
        throw "비교 행사 $ComparisonRound 를 찾지 못했습니다. 05-comparison-seed.sql이 적용된 테스트 프로젝트를 사용하세요."
    }
    $roundColumns = ($roundData | Select-Object -First 1) -split "\s+"
    if ($roundColumns[1] -ne '500' -or $roundColumns[2] -ne '500') {
        throw "비교 행사 $ComparisonRound 의 좌석 상태가 최초 조건과 다릅니다. 사용하지 않은 비교 행사나 새 테스트 프로젝트를 사용하세요."
    }
    $TicketingId = [int]$roundColumns[0]
}
Reset-WaitingRoom $TicketingId

if ($SkipWarmup) {
    Write-Host '[3/5] 예열 건너뜀'
} else {
    $warmupId = (Invoke-Sql "SELECT t.ticketing_id FROM ticketing t JOIN event e ON e.event_id = t.event_id WHERE e.title = '팝콘 부하 테스트 예열용 공연'" @('-N')) | Select-Object -First 1
    if (-not $warmupId) { throw "예열용 행사가 없습니다. 'down -v' 후 다시 띄워 04-loadtest-seed.sql을 적용하세요." }
    Reset-WaitingRoom ([int]$warmupId)
    Write-Host "[3/5] JVM 예열: 예열용 행사(ticketingId=$warmupId)에 $WarmupUsers 명이 같은 흐름을 한 번 돈다 (측정 제외)"
    Invoke-K6 @('--quiet', '--summary-mode=disabled', '--tag', "testid=warmup-$runStamp",
        '-e', "USERS=$WarmupUsers", '-e', "USER_OFFSET=$WarmupOffset", '-e', 'SEATS_PER_USER=2',
        '-e', "TICKETING_ID=$warmupId", '-e', 'LOGIN_SPREAD_SECONDS=10')
    Write-Host '      예열 끝 (임계값 판정은 무시)'
}

$first = 'lt{0:D4}' -f ($UserOffset + 1); $last = 'lt{0:D4}' -f ($UserOffset + $Users)
Write-Host "[4/5] k6 측정: 사용자 $Users 명 ($first ~ $last), 1인 $SeatsPerUser 매, 로그인 분산 $LoginSpreadSeconds 초, 좌석 선택 $SeatPick"
$started = Get-Date
Write-Host "      Grafana: http://127.0.0.1:$grafanaPort (실행 = $runId)"
Invoke-K6 @('--tag', "testid=$runId", '-e', "SEAT_PICK=$SeatPick", '-e', "USERS=$Users",
    '-e', "USER_OFFSET=$UserOffset", '-e', "SEATS_PER_USER=$SeatsPerUser", '-e', "TICKETING_ID=$TicketingId",
    '-e', "LOGIN_SPREAD_SECONDS=$LoginSpreadSeconds")
$k6Exit = $LASTEXITCODE

Write-Host '[5/5] DB 결과 요약 (측정 행사)'
$since = $started.ToString('yyyy-MM-dd HH:mm:ss')
$query = @"
SELECT 'seats AVAILABLE/HOLD/BOOKED' AS item,
       CONCAT(SUM(s.status='AVAILABLE'), ' / ', SUM(s.status='HOLD'), ' / ', SUM(s.status='BOOKED')) AS value
  FROM layout_seat s JOIN ticketing t ON t.seat_layout_id = s.layout_id WHERE t.ticketing_id = $TicketingId
UNION ALL
SELECT 'reservations this run (status:count)', COALESCE(GROUP_CONCAT(CONCAT(status, ':', c) SEPARATOR ', '), '-')
  FROM (SELECT r.status, COUNT(*) c FROM reservation r JOIN ticketing t ON t.event_id = r.event_id
         WHERE t.ticketing_id = $TicketingId AND r.created_at >= '$since' GROUP BY r.status) x
UNION ALL
SELECT 'payments this run (status:count)', COALESCE(GROUP_CONCAT(CONCAT(status, ':', c) SEPARATOR ', '), '-')
  FROM (SELECT p.status, COUNT(*) c FROM payment p JOIN reservation r ON r.reservation_id = p.order_id
          JOIN ticketing t ON t.event_id = r.event_id
         WHERE t.ticketing_id = $TicketingId AND p.requested_at >= '$since' GROUP BY p.status) y
UNION ALL
SELECT 'outbox PENDING', COUNT(*) FROM payment_outbox WHERE status = 'PENDING'
UNION ALL
SELECT 'seat double-booked (must be 0)', COUNT(*) FROM (
  SELECT seat_id FROM reservation_item WHERE status = 'CONFIRMED' GROUP BY seat_id HAVING COUNT(*) > 1) d;
"@
Invoke-Sql $query @('-t')

Write-Host "비교 실행은 새 -ComparisonRound에서 같은 회원 범위와 좌석 정책을 사용하세요."
exit $k6Exit
