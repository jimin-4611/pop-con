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
    [int]$WarmupOffset = 850
)
# docker는 진행 메시지를 stderr로 쓰므로 'Stop'이면 PowerShell 5.1이 오류로 본다. 종료 코드로 직접 확인한다
$ErrorActionPreference = 'Continue'
$root = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
$compose = @('compose', '-f', (Join-Path $root 'compose.loadtest.yaml'))
$script = Join-Path $PSScriptRoot 'ticketing-open.js'

if ($UserOffset + $Users -gt 1000) {
    throw "테스트 회원은 lt0001~lt1000 입니다. UserOffset($UserOffset) + Users($Users) 가 1000을 넘습니다."
}
if (-not $SkipWarmup -and $UserOffset + $Users -gt $WarmupOffset) {
    throw "측정 회원(~lt$('{0:D4}' -f ($UserOffset + $Users)))이 예열 회원(lt$('{0:D4}' -f ($WarmupOffset + 1))~)과 겹칩니다. -SkipWarmup 또는 범위를 바꾸세요."
}

$k6 = Get-Command k6 -ErrorAction SilentlyContinue
$k6Path = if ($k6) { $k6.Source } else { 'C:\Program Files\k6\k6.exe' }
if (-not (Test-Path $k6Path)) { throw "k6를 찾지 못했습니다. winget install k6 --source winget" }

# k6 지표를 Prometheus로 실시간 전송 → Grafana(http://localhost:3000)에서 본다.
# 응답 시간은 네이티브 히스토그램으로 보내야 Grafana에서 구간별 p95를 계산할 수 있다
$runStamp = Get-Date -Format 'MMdd-HHmm'
$env:K6_PROMETHEUS_RW_SERVER_URL = 'http://127.0.0.1:9090/api/v1/write'
$env:K6_PROMETHEUS_RW_TREND_AS_NATIVE_HISTOGRAM = 'true'
$env:K6_PROMETHEUS_RW_PUSH_INTERVAL = '5s'
$promOut = @('--out', 'experimental-prometheus-rw')
try {
    Invoke-WebRequest -UseBasicParsing -TimeoutSec 3 'http://127.0.0.1:9090/-/ready' | Out-Null
} catch {
    Write-Host 'Prometheus(9090)가 꺼져 있어 Grafana 전송 없이 실행합니다.'
    $promOut = @()
}

function Invoke-Sql([string]$query, [string[]]$extra = @()) {
    $query | & docker @compose exec -T mysql sh -c ('MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" "$MYSQL_DATABASE" ' + ($extra -join ' '))
}

function Reset-WaitingRoom([int]$id) {
    $room = "popcon:ticketing:{$id}:waiting-room:"
    & docker @compose exec -T redis redis-cli DEL "${room}queue" "${room}heartbeat" "${room}admitted" "${room}state" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Redis 대기실을 초기화하지 못했습니다.' }
}

Write-Host '[1/5] NGINX IP 제한 상향 (한 PC에서 여러 사용자를 흉내 내므로)'
$env:NGINX_API_RATE = '3000r/s'; $env:NGINX_API_BURST = '6000'
$env:NGINX_HOLD_RATE = '3000r/s'; $env:NGINX_HOLD_BURST = '6000'
& docker @compose up -d --wait nginx 2>$null | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'NGINX를 다시 띄우지 못했습니다. 스택이 떠 있는지 확인하세요.' }

Write-Host '[2/5] 대기실 초기화 (처음 50명 입장부터 다시 측정)'
Reset-WaitingRoom $TicketingId

if ($SkipWarmup) {
    Write-Host '[3/5] 예열 건너뜀'
} else {
    $warmupId = (Invoke-Sql "SELECT t.ticketing_id FROM ticketing t JOIN event e ON e.event_id = t.event_id WHERE e.title = '팝콘 부하 테스트 예열용 공연'" @('-N')) | Select-Object -First 1
    if (-not $warmupId) { throw "예열용 행사가 없습니다. 'down -v' 후 다시 띄워 04-loadtest-seed.sql을 적용하세요." }
    Reset-WaitingRoom ([int]$warmupId)
    Write-Host "[3/5] JVM 예열: 예열용 행사(ticketingId=$warmupId)에 $WarmupUsers 명이 같은 흐름을 한 번 돈다 (측정 제외)"
    & $k6Path run --quiet --summary-mode=disabled @promOut --tag "testid=warmup-$runStamp" `
        -e USERS=$WarmupUsers -e USER_OFFSET=$WarmupOffset -e SEATS_PER_USER=2 -e TICKETING_ID=$warmupId `
        -e LOGIN_SPREAD_SECONDS=10 $script 2>$null | Out-Null
    Write-Host '      예열 끝 (임계값 판정은 무시)'
}

$first = 'lt{0:D4}' -f ($UserOffset + 1); $last = 'lt{0:D4}' -f ($UserOffset + $Users)
Write-Host "[4/5] k6 측정: 사용자 $Users 명 ($first ~ $last), 1인 $SeatsPerUser 매, 로그인 분산 $LoginSpreadSeconds 초, 좌석 선택 $SeatPick"
$started = Get-Date
Write-Host "      Grafana: http://localhost:3000 (실행 = measure-$SeatPick-$runStamp)"
& $k6Path run @promOut --tag "testid=measure-$SeatPick-$runStamp" -e SEAT_PICK=$SeatPick `
    -e USERS=$Users -e USER_OFFSET=$UserOffset -e SEATS_PER_USER=$SeatsPerUser -e TICKETING_ID=$TicketingId `
    -e LOGIN_SPREAD_SECONDS=$LoginSpreadSeconds $script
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

Write-Host "다음 실행은 -UserOffset $($UserOffset + $Users) 처럼 다른 회원으로 하세요. 좌석이 다 팔리면 'docker compose -f compose.loadtest.yaml down -v' 후 다시 띄웁니다."
exit $k6Exit
