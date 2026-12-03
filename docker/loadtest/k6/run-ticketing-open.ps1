# [T-06][T-07][T-08][T-18] 예매 오픈 k6 시나리오 실행 도우미
# 사용 예 (저장소 루트에서):
#   .\docker\loadtest\k6\run-ticketing-open.ps1
#   .\docker\loadtest\k6\run-ticketing-open.ps1 -Users 500 -UserOffset 300
#   .\docker\loadtest\k6\run-ticketing-open.ps1 -SkipWarmup
#   Spring 1대·3대 비교 (같은 조건, 실행마다 새 500석 행사):
#   .\docker\loadtest\k6\run-ticketing-open.ps1 -NewEvent -SpringCount 3 -Users 800 -SeatsPerUser 1 -SeatPick hot -HotPool 50
#   .\docker\loadtest\k6\run-ticketing-open.ps1 -NewEvent -SpringCount 1 -Users 800 -SeatsPerUser 1 -SeatPick hot -HotPool 50
# 하는 일: 1) NGINX IP 제한 상향, 결제 서버 모의 PG로, Spring 대수 맞춤  2) 대기실 초기화  3) JVM 예열(예열용 행사)
#          4) k6 측정 (+ 컨테이너 CPU·메모리 기록)  5) DB 결과 요약. 결과 파일은 docker/loadtest/results/
param(
    [int]$Users = 300,
    [int]$UserOffset = 0,
    [int]$SeatsPerUser = 2,
    [int]$TicketingId = 2,
    [int]$LoginSpreadSeconds = 30,
    # random: 남은 좌석에서 무작위, hot: HotRatio 비율이 앞줄·가운데 인기 좌석으로 몰림
    [ValidateSet('random', 'hot')][string]$SeatPick = 'random',
    # hot 모드: 인기 좌석을 노리는 사용자 비율 / 노리는 범위(남은 좌석 중 가장 좋은 N석)
    [double]$HotRatio = 0.8,
    [int]$HotPool = 20,
    [switch]$SkipWarmup,
    # 예열은 기본 lt0851 ~ lt1000을 쓴다. 측정 회원 범위와 겹치면 측정 범위 바로 뒤로 옮긴다
    [int]$WarmupUsers = 150,
    [int]$WarmupOffset = 850,
    # 측정용·예열용 500석 행사를 새로 만들어 쓴다. 실행마다 같은 빈 좌석에서 시작하고, 회원을 다시 써도 1인 한도에 안 걸린다
    [switch]$NewEvent,
    # 측정할 Spring 대수. 1이면 spring-b·c를 멈추고(NGINX가 spring-a로만 보냄), 3이면 셋 다 띄운다. 0이면 그대로 둔다
    [ValidateSet(0, 1, 3)][int]$SpringCount = 0
)
# docker는 진행 메시지를 stderr로 쓰므로 'Stop'이면 PowerShell 5.1이 오류로 본다. 종료 코드로 직접 확인한다
$ErrorActionPreference = 'Continue'
$root = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
$composeFile = Join-Path $root 'compose.loadtest.yaml'
$compose = @('compose', '-f', $composeFile)
$script = Join-Path $PSScriptRoot 'ticketing-open.js'
$resultsDir = Join-Path $PSScriptRoot '..\results'

if (-not $SkipWarmup -and $UserOffset + $Users -gt $WarmupOffset -and $WarmupOffset + $WarmupUsers -gt $UserOffset) {
    # 측정 회원과 겹치지 않게 예열 회원을 측정 범위 바로 뒤로 옮긴다
    $WarmupOffset = $UserOffset + $Users
}
# 시드에는 lt0001~lt1000만 있다. 더 필요하면 아래 Add-LoadtestMembers가 같은 형식으로 만든다
$neededMembers = $UserOffset + $Users
if (-not $SkipWarmup) { $neededMembers = [Math]::Max($neededMembers, $WarmupOffset + $WarmupUsers) }

$k6 = Get-Command k6 -ErrorAction SilentlyContinue
$k6Path = if ($k6) { $k6.Source } else { 'C:\Program Files\k6\k6.exe' }
if (-not (Test-Path $k6Path)) { throw "k6를 찾지 못했습니다. winget install k6 --source winget" }

# k6 지표를 Prometheus로 실시간 전송 → Grafana(http://localhost:3000)에서 본다.
# 응답 시간은 네이티브 히스토그램으로 보내야 Grafana에서 구간별 p95를 계산할 수 있다
$runStamp = Get-Date -Format 'MMdd-HHmm'
$runName = if ($SpringCount -gt 0) { "spring$SpringCount-$SeatPick-$runStamp" } else { "$SeatPick-$runStamp" }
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

# 테스트 회원 lt0001 ~ lt{max}가 모두 있게 한다 (04-loadtest-seed.sql과 같은 형식·비밀번호, 이미 있는 회원은 건너뜀)
function Add-LoadtestMembers([int]$max) {
    if ($max -le 1000) { return }
    $sql = @"
SET NAMES utf8mb4;
SET SESSION cte_max_recursion_depth = $($max + 10);
INSERT INTO member (login_id, password, name, nickname, email, email_verified, role, status)
WITH RECURSIVE seq (n) AS (SELECT 1001 UNION ALL SELECT n + 1 FROM seq WHERE n < $max)
SELECT x.login_id, '`$2a`$10`$LyFQqvI60JEsF6P63RZRdu2tKrG59LpPqWRRHNW9IekuTEd4msl4e',
       CONCAT('부하테스트', x.n), CONCAT('부하', x.num), CONCAT(x.login_id, '@popcon.invalid'), 1, 'ROLE_USER', 'ACTIVE'
  FROM (SELECT n, IF(n < 10000, LPAD(n, 4, '0'), CAST(n AS CHAR)) AS num,
               CONCAT('lt', IF(n < 10000, LPAD(n, 4, '0'), CAST(n AS CHAR))) AS login_id FROM seq) x
 WHERE NOT EXISTS (SELECT 1 FROM member m WHERE m.login_id = x.login_id);
SELECT COUNT(*) FROM member WHERE login_id LIKE 'lt%';
"@
    $count = (Invoke-Sql $sql @('-N')) | Select-Object -Last 1
    if (-not ($count -match '^\d+$') -or [int]$count -lt $max) { throw "테스트 회원을 lt$max 까지 만들지 못했습니다 (지금 $count 명)." }
    Write-Host "      테스트 회원 lt0001 ~ lt$max 준비 (총 $count 명)"
}

# 04-loadtest-seed.sql과 같은 모양(20열 x 25석 = 500석, A~E열 5만 원·나머지 3만 원)의 행사를 만든다. 반환: ticketing_id
function New-LoadtestEvent([string]$title, [bool]$warmup) {
    $front = if ($warmup) { 30000 } else { 50000 }
    $sql = @"
SET NAMES utf8mb4;
SET time_zone = '+09:00';
SET SESSION cte_max_recursion_depth = 2000;
START TRANSACTION;
SET @organizer_id = (SELECT member_id FROM member WHERE login_id = 'demo_organizer');
SET @venue_id = (SELECT MIN(venue_id) FROM venue);
SET @opens_at = CURRENT_TIMESTAMP - INTERVAL 1 MINUTE;
SET @closes_at = CURRENT_TIMESTAMP + INTERVAL 30 DAY;
INSERT INTO seat_layout (owner_member_id, name, grid_columns, grid_rows)
VALUES (@organizer_id, '$title 배치도 (20열 x 25석)', 25, 21);
SET @layout_id = LAST_INSERT_ID();
INSERT INTO layout_seat (layout_id, name, grid_column, grid_row, price)
WITH RECURSIVE r (n) AS (SELECT 2 UNION ALL SELECT n + 1 FROM r WHERE n < 21),
               c (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM c WHERE n < 25)
SELECT @layout_id, CONCAT(CHAR(63 + r.n), '-', c.n), c.n, r.n,
       CASE WHEN r.n <= 6 THEN $front ELSE 30000 END
  FROM r CROSS JOIN c;
INSERT INTO layout_object (layout_id, object_type, name, grid_column, grid_row, width_cells, height_cells)
VALUES (@layout_id, 'STAGE', '무대', 1, 1, 25, 1);
INSERT INTO event (
    title, normalized_title, category, sale_type, source, status, description,
    start_date, end_date, min_price, max_price, venue_id, owner_member_id, layout_id, max_per_member, approved_at
)
VALUES (
    '$title', REPLACE('$title', ' ', ''), 'PERFORMANCE', 'SEAT', 'INTERNAL', 'APPROVED',
    'k6 부하 측정 전용 행사입니다 (run-ticketing-open.ps1 -NewEvent). 500석, 1인 4매.',
    CURRENT_DATE, DATE(@closes_at), 30000, $front, @venue_id, @organizer_id, @layout_id, 4, CURRENT_TIMESTAMP
);
INSERT INTO ticketing (event_id, seat_layout_id, booking_opens_at, booking_closes_at, max_per_member)
VALUES (LAST_INSERT_ID(), @layout_id, @opens_at, @closes_at, 4);
SELECT LAST_INSERT_ID();
COMMIT;
"@
    $id = (Invoke-Sql $sql @('-N')) | Select-Object -Last 1
    if (-not ($id -match '^\d+$')) { throw "행사를 만들지 못했습니다: $title" }
    return [int]$id
}

Write-Host '[1/5] NGINX IP 제한 상향 (한 PC에서 여러 사용자를 흉내 내므로), 결제 서버는 모의 PG로'
$env:NGINX_API_RATE = '3000r/s'; $env:NGINX_API_BURST = '6000'
$env:NGINX_HOLD_RATE = '3000r/s'; $env:NGINX_HOLD_BURST = '6000'
# [T-07] .env에 POPCON_PG_PROVIDER=toss가 있어도 부하 측정은 모의 PG로 한다 (토스 모드는 결제창 결제 키 없이 승인을 거절)
$env:POPCON_PG_PROVIDER = 'mock'
# nginx는 spring-a·b·c에 의존하므로, 이 명령이 멈춰 있던 spring-b·c도 띄운다. 1대 측정이면 아래에서 다시 멈춘다
& docker @compose up -d --wait nginx payment 2>$null | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'NGINX·결제 서버를 다시 띄우지 못했습니다. 스택이 떠 있는지 확인하세요.' }
if ($SpringCount -eq 1) {
    & docker @compose stop spring-b spring-c 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'spring-b·c를 멈추지 못했습니다.' }
    Write-Host '      Spring 1대 (spring-a만, spring-b·c 멈춤)'
} elseif ($SpringCount -eq 3) {
    Write-Host '      Spring 3대 (spring-a·b·c)'
}

Add-LoadtestMembers $neededMembers

if ($NewEvent) {
    $TicketingId = New-LoadtestEvent "팝콘 부하 측정 공연 $runName" $false
    Write-Host "      새 측정 행사 ticketingId=$TicketingId (500석)"
}

Write-Host '[2/5] 대기실 초기화 (처음 50명 입장부터 다시 측정)'
Reset-WaitingRoom $TicketingId

if ($SkipWarmup) {
    Write-Host '[3/5] 예열 건너뜀'
} else {
    if ($NewEvent) {
        $warmupId = New-LoadtestEvent "팝콘 부하 예열 공연 $runName" $true
    } else {
        $warmupId = (Invoke-Sql "SELECT t.ticketing_id FROM ticketing t JOIN event e ON e.event_id = t.event_id WHERE e.title = '팝콘 부하 테스트 예열용 공연'" @('-N')) | Select-Object -First 1
        if (-not $warmupId) { throw "예열용 행사가 없습니다. 'down -v' 후 다시 띄워 04-loadtest-seed.sql을 적용하세요." }
    }
    Reset-WaitingRoom ([int]$warmupId)
    Write-Host "[3/5] JVM 예열: 예열용 행사(ticketingId=$warmupId)에 $WarmupUsers 명이 같은 흐름을 한 번 돈다 (측정 제외)"
    & $k6Path run --quiet --summary-mode=disabled @promOut --tag "testid=warmup-$runName" `
        -e USERS=$WarmupUsers -e USER_OFFSET=$WarmupOffset -e SEATS_PER_USER=2 -e TICKETING_ID=$warmupId `
        -e LOGIN_SPREAD_SECONDS=10 $script 2>$null | Out-Null
    Write-Host '      예열 끝 (임계값 판정은 무시)'
}

New-Item -ItemType Directory -Force $resultsDir | Out-Null
$summaryFile = Join-Path $resultsDir "$runName-summary.json"
$statsFile = Join-Path $resultsDir "$runName-docker-stats.csv"

# 측정 중 5초마다 컨테이너별 CPU·메모리를 기록한다 (1대·3대 비교에서 PC CPU가 한계였는지 본다)
$statsJob = Start-Job -ArgumentList $statsFile -ScriptBlock {
    param($file)
    'time,container,cpu,mem' | Out-File -Encoding utf8 $file
    while ($true) {
        $now = Get-Date -Format 'HH:mm:ss'
        docker stats --no-stream --format '{{.Name}},{{.CPUPerc}},{{.MemUsage}}' 2>$null |
            Where-Object { $_ -like 'popcon-loadtest-*' } |
            ForEach-Object { "$now,$_" } | Out-File -Append -Encoding utf8 $file
        Start-Sleep -Seconds 5
    }
}

$first = 'lt{0:D4}' -f ($UserOffset + 1); $last = 'lt{0:D4}' -f ($UserOffset + $Users)
$hotInfo = if ($SeatPick -eq 'hot') { " (인기 좌석 $HotPool 석, 비율 $HotRatio)" } else { '' }
Write-Host "[4/5] k6 측정: 사용자 $Users 명 ($first ~ $last), 1인 $SeatsPerUser 매, 로그인 분산 $LoginSpreadSeconds 초, 좌석 선택 $SeatPick$hotInfo, ticketingId=$TicketingId"
$started = Get-Date
Write-Host "      Grafana: http://localhost:3000 (실행 = measure-$runName)"
& $k6Path run @promOut --tag "testid=measure-$runName" --summary-export $summaryFile -e SEAT_PICK=$SeatPick `
    -e HOT_RATIO=$HotRatio -e HOT_POOL=$HotPool `
    -e USERS=$Users -e USER_OFFSET=$UserOffset -e SEATS_PER_USER=$SeatsPerUser -e TICKETING_ID=$TicketingId `
    -e LOGIN_SPREAD_SECONDS=$LoginSpreadSeconds $script
$k6Exit = $LASTEXITCODE
Stop-Job $statsJob; Remove-Job $statsJob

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

Write-Host "결과 파일: $summaryFile"
Write-Host "           $statsFile"
if ($SpringCount -eq 1) {
    Write-Host "spring-b·c는 멈춘 상태입니다. 다시 3대로: docker compose -f compose.loadtest.yaml up -d --wait spring-b spring-c"
}
if (-not $NewEvent) {
    Write-Host "다음 실행은 -UserOffset $($UserOffset + $Users) 처럼 다른 회원으로 하세요. 좌석이 다 팔리면 'docker compose -f compose.loadtest.yaml down -v' 후 다시 띄웁니다."
}
exit $k6Exit
