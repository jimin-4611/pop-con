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
    [Alias("SpringCount")][ValidateSet(0, 1, 3)][int]$SpringServers = 3,
    [ValidateRange(0, 60)][int]$FixedAdmissionRate = 0,
    [ValidateRange(1, 100)][int]$HikariPoolSize = 10,
    [ValidateSet('A', 'B', 'C')][string]$ComparisonRound,
    [string]$ProjectName = 'popcon-loadtest',
    [switch]$ExternalTestDatabase,
    [switch]$Build,
    [switch]$NewEvent
)
# docker는 진행 메시지를 stderr로 쓰므로 'Stop'이면 PowerShell 5.1이 오류로 본다. 종료 코드로 직접 확인한다
$ErrorActionPreference = 'Continue'
$root = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
$compose = @('compose', '-p', $ProjectName, '-f', (Join-Path $root 'compose.loadtest.yaml'))
if ($ExternalTestDatabase) {
    $compose += @('-f', (Join-Path $root 'compose.loadtest.remote-db.yaml'))
}
$resultsDir = Join-Path $PSScriptRoot '..\results'

New-Item -ItemType Directory -Force $resultsDir | Out-Null
if ($NewEvent -and $ComparisonRound) { throw "-NewEvent와 -ComparisonRound는 한 번에 사용할 수 없습니다." }
if (-not $SkipWarmup -and $UserOffset + $Users -gt $WarmupOffset -and $WarmupOffset + $WarmupUsers -gt $UserOffset) {
    # 측정 회원과 겹치지 않게 예열 회원을 측정 범위 바로 뒤로 옮긴다
    $WarmupOffset = $UserOffset + $Users
}
# 시드에는 lt0001~lt1000만 있다. 더 필요하면 아래 Add-LoadtestMembers가 같은 형식으로 만든다
$neededMembers = $UserOffset + $Users
if (-not $SkipWarmup) { $neededMembers = [Math]::Max($neededMembers, $WarmupOffset + $WarmupUsers) }

$runStamp = Get-Date -Format 'MMdd-HHmmssfff'
$admission = if ($FixedAdmissionRate -eq 0) { 'auto' } else { "fixed$FixedAdmissionRate" }
$runId = "measure-s$SpringServers-p$HikariPoolSize-$admission-$SeatPick-$runStamp"
$env:POPCON_LOADTEST_FIXED_ADMISSION_RATE = "$FixedAdmissionRate"
$env:POPCON_LOADTEST_HIKARI_POOL_SIZE = "$HikariPoolSize"
$env:POPCON_LOADTEST_RUN_ID = $runId
$env:POPCON_PG_PROVIDER = 'mock'
$grafanaPort = if ($env:POPCON_GRAFANA_PORT) { $env:POPCON_GRAFANA_PORT } else { '3000' }

function Invoke-K6([string[]]$k6Args) {
    & docker @compose run --rm --no-deps -v "${resultsDir}:/results" `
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
} elseif ($SpringServers -eq 1) {
    & docker @compose stop spring-b spring-c
    if ($LASTEXITCODE -ne 0) { throw 'Spring B·C를 중지하지 못했습니다.' }
}
& docker @compose up -d --no-build --wait --wait-timeout 180 @springServices payment
if ($LASTEXITCODE -ne 0) { throw '부하 테스트 Spring 또는 결제 서버를 시작하지 못했습니다.' }
& docker @compose up -d --no-build --no-deps --wait --wait-timeout 90 nginx prometheus grafana nginx-exporter redis-exporter
if ($LASTEXITCODE -ne 0) { throw 'NGINX 또는 모니터링 서비스가 준비되지 않았습니다.' }
Add-LoadtestMembers $neededMembers

if ($NewEvent) {
    $TicketingId = New-LoadtestEvent "팝콘 부하 측정 공연 $runId" $false
    Write-Host "      새 측정 행사 ticketingId=$TicketingId (500석)"
}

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
    if ($NewEvent) {
        $warmupId = New-LoadtestEvent "팝콘 부하 예열 공연 $runId" $true
    } else {
        $warmupId = (Invoke-Sql "SELECT t.ticketing_id FROM ticketing t JOIN event e ON e.event_id = t.event_id WHERE e.title = '팝콘 부하 테스트 예열용 공연'" @('-N')) | Select-Object -First 1
        if (-not $warmupId) { throw "예열용 행사가 없습니다. 'down -v' 후 다시 띄워 04-loadtest-seed.sql을 적용하세요." }
    }
    Reset-WaitingRoom ([int]$warmupId)
    Write-Host "[3/5] JVM 예열: 예열용 행사(ticketingId=$warmupId)에 $WarmupUsers 명이 같은 흐름을 한 번 돈다 (측정 제외)"
    Invoke-K6 @('--quiet', '--summary-mode=disabled', '--tag', "testid=warmup-$runStamp",
        '-e', "USERS=$WarmupUsers", '-e', "USER_OFFSET=$WarmupOffset", '-e', 'SEATS_PER_USER=2',
        '-e', "TICKETING_ID=$warmupId", '-e', 'LOGIN_SPREAD_SECONDS=10')
    Write-Host '      예열 끝 (임계값 판정은 무시)'
}

New-Item -ItemType Directory -Force $resultsDir | Out-Null
$summaryFile = Join-Path $resultsDir "$runId-summary.json"
$statsFile = Join-Path $resultsDir "$runId-docker-stats.csv"

# 측정 중 5초마다 컨테이너별 CPU·메모리를 기록한다 (1대·3대 비교에서 PC CPU가 한계였는지 본다)
$statsJob = Start-Job -ArgumentList $statsFile,$ProjectName -ScriptBlock {
    param($file,$project)
    'time,container,cpu,mem' | Out-File -Encoding utf8 $file
    while ($true) {
        $now = Get-Date -Format 'HH:mm:ss'
        docker stats --no-stream --format '{{.Name}},{{.CPUPerc}},{{.MemUsage}}' 2>$null |
            Where-Object { $_ -like "$project-*" } |
            ForEach-Object { "$now,$_" } | Out-File -Append -Encoding utf8 $file
        Start-Sleep -Seconds 5
    }
}

$first = 'lt{0:D4}' -f ($UserOffset + 1); $last = 'lt{0:D4}' -f ($UserOffset + $Users)
$hotInfo = if ($SeatPick -eq 'hot') { " (인기 좌석 $HotPool 석, 비율 $HotRatio)" } else { '' }
Write-Host "[4/5] k6 측정: 사용자 $Users 명 ($first ~ $last), 1인 $SeatsPerUser 매, 로그인 분산 $LoginSpreadSeconds 초, 좌석 선택 $SeatPick$hotInfo, ticketingId=$TicketingId"
$started = Get-Date
Write-Host "      Grafana: http://127.0.0.1:$grafanaPort (실행 = $runId)"
Invoke-K6 @('--tag', "testid=$runId", '--summary-export', "/results/$runId-summary.json",
    '-e', "HOT_RATIO=$HotRatio", '-e', "HOT_POOL=$HotPool", '-e', "SEAT_PICK=$SeatPick", '-e', "USERS=$Users",
    '-e', "USER_OFFSET=$UserOffset", '-e', "SEATS_PER_USER=$SeatsPerUser", '-e', "TICKETING_ID=$TicketingId",
    '-e', "LOGIN_SPREAD_SECONDS=$LoginSpreadSeconds")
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

Write-Host "비교 실행은 새 -ComparisonRound에서 같은 회원 범위와 좌석 정책을 사용하세요."
Write-Host "결과 파일: $summaryFile"
Write-Host "           $statsFile"
if ($SpringServers -eq 1) {
    Write-Host "spring-b·c는 멈춘 상태입니다. 다시 3대로: docker compose -f compose.loadtest.yaml up -d --wait spring-b spring-c"
}
if (-not $NewEvent) {
    Write-Host "다음 실행은 -UserOffset $($UserOffset + $Users) 처럼 다른 회원으로 하세요. 좌석이 다 팔리면 -NewEvent로 별도 행사를 만들 수 있어요."
}
exit $k6Exit
