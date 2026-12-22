# Bật MeetMate trên máy: hạ tầng bằng Docker, service Java, ai-service và desktop chạy trực tiếp.
# Cần: Docker Desktop, JDK 21 trở lên, Node, MySQL trên máy (DB_PORT, DB_USERNAME, DB_PASSWORD trong .env),
# ai-service\.venv và DB_URL trong ai-service\.env. Tắt bằng tat-local.bat.
#   chay-local.bat              bật tất cả
#   chay-local.bat -KhongAi     không bật ai-service (nhẹ máy, không có phiên âm và tóm tắt)
#   chay-local.bat -KhongDesktop
#   chay-local.bat -Build       luôn build lại service Java
param([switch]$KhongAi, [switch]$KhongDesktop, [switch]$Build, [string]$Root = (Split-Path $PSScriptRoot))
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.Encoding]::UTF8
Set-Location $Root
$logs = Join-Path $Root 'logs\local'
$pidFile = Join-Path $logs 'pids.csv'
$services = [ordered]@{ 'auth-service' = 8081; 'team-service' = 8082; 'meeting-service' = 8083; 'task-service' = 8084
    'focus-service' = 8085; 'notification-service' = 8086; 'api-gateway' = 8080 }

function Write-Step($text) { Write-Host "`n== $text" -ForegroundColor Cyan }
function Stop-Script($text) { Write-Host "`nLỖI: $text" -ForegroundColor Red; exit 1 }
function Test-Port($port) { [bool](Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) }
function Test-Health($port) {
    try { (Invoke-WebRequest "http://127.0.0.1:$port/actuator/health" -UseBasicParsing -TimeoutSec 3).StatusCode -eq 200 } catch { $false }
}
function Wait-Until([scriptblock]$check, $seconds) {
    $end = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $end) { if (& $check) { return $true }; Start-Sleep 2 }
    return $false
}
function Test-Docker { cmd /c 'docker info >nul 2>nul'; $LASTEXITCODE -eq 0 }
# Ghi PID kèm giờ khởi động để tat-local chỉ tắt đúng tiến trình script này đã bật.
function Start-App($name, $file, $arguments, $folder) {
    $p = Start-Process $file $arguments -WorkingDirectory $folder -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput "$logs\$name.log" -RedirectStandardError "$logs\$name.err.log"
    Add-Content $pidFile "$name,$($p.Id),$($p.StartTime.Ticks)" -Encoding UTF8
}

New-Item -ItemType Directory -Force $logs | Out-Null
if (-not (Test-Path '.env')) { Stop-Script 'Chưa có file .env ở gốc repo. Chép từ .env.sample rồi điền.' }
# Lấy PATH mới nhất của Windows để thấy ffmpeg vừa cài mà không phải mở lại terminal.
$env:Path += ';' + [Environment]::GetEnvironmentVariable('Path', 'Machine') + ';' + [Environment]::GetEnvironmentVariable('Path', 'User')

Write-Step 'Docker và hạ tầng'
if (-not (Test-Docker)) {
    $docker = "$env:ProgramFiles\Docker\Docker\Docker Desktop.exe"
    if (-not (Test-Path $docker)) { Stop-Script 'Không tìm thấy Docker Desktop.' }
    Start-Process $docker
    Write-Host 'Đang mở Docker Desktop...'
    if (-not (Wait-Until { Test-Docker } 180)) { Stop-Script 'Docker Desktop chưa sẵn sàng sau 3 phút.' }
}
$dbPort = (Select-String '^DB_PORT=(\d+)' .env | Select-Object -Last 1).Matches.Groups[1].Value
if (-not $dbPort) { Stop-Script 'Chưa có DB_PORT trong .env. Script này dùng MySQL cài trên máy.' }
if (-not (Test-Port $dbPort)) { Stop-Script "MySQL chưa chạy ở cổng $dbPort. Bật service MySQL trong services.msc." }
# cmd gộp stderr để PowerShell 5.1 không coi dòng tiến độ của docker là lỗi.
cmd /c 'docker compose -f docker-compose.local.yml up -d kafka kafka-init keycloak keycloak-init minio minio-init mailpit 2>&1'
if ($LASTEXITCODE -ne 0) { Stop-Script 'Không bật được hạ tầng Docker, xem thông báo ở trên.' }

Write-Step 'Service Java'
$missing = @($services.Keys | Where-Object { -not (Test-Port $services[$_]) })
if ($missing) {
    # Chỉ build service chưa chạy: jar của service đang chạy bị Windows khóa.
    $stale = @($missing | Where-Object {
        $jar = Get-Item "$_\target\$_-0.0.1-SNAPSHOT.jar" -ErrorAction SilentlyContinue
        $Build -or -not $jar -or (Get-ChildItem "$_\src\main", "$_\pom.xml", 'pom.xml' -Recurse -File |
            Where-Object LastWriteTime -gt $jar.LastWriteTime | Select-Object -First 1)
    })
    if ($stale) {
        Write-Host "Build: $($stale -join ', ')"
        cmd /c ".\mvnw.cmd -q -pl $($stale -join ',') -am package -DskipTests 2>&1"
        if ($LASTEXITCODE -ne 0) { Stop-Script 'Build lỗi, xem thông báo ở trên.' }
    }
}
Set-Content $pidFile (@(Get-Content $pidFile -ErrorAction SilentlyContinue)) -Encoding UTF8
foreach ($name in $services.Keys) {
    $port = $services[$name]
    if ($missing -notcontains $name) { Write-Host "$name đã chạy sẵn ở cổng $port, bỏ qua"; continue }
    Start-App $name 'java' "-Xmx256m -jar $name\target\$name-0.0.1-SNAPSHOT.jar" $Root
    # Bật lần lượt để máy ít RAM không bị nghẽn.
    if (Wait-Until { Test-Health $port } 120) { Write-Host "$name UP, cổng $port" -ForegroundColor Green }
    else { Write-Host "$name chưa lên sau 2 phút, xem logs\local\$name.log" -ForegroundColor Yellow }
}

if (-not $KhongAi) {
    Write-Step 'ai-service'
    $ai = Join-Path $Root 'ai-service'
    $python = "$ai\.venv\Scripts\python.exe"
    if (Test-Port 8087) { Write-Host 'ai-service đã chạy sẵn ở cổng 8087, bỏ qua' }
    elseif (-not (Test-Path $python)) { Write-Host 'Chưa có ai-service\.venv, bỏ qua (docs/local-development.md)' -ForegroundColor Yellow }
    else {
        Push-Location $ai
        cmd /c '.venv\Scripts\python.exe -m alembic upgrade head > ..\logs\local\alembic.log 2>&1'
        $migrated = $LASTEXITCODE -eq 0
        Pop-Location
        if (-not $migrated) { Write-Host 'Migration lỗi, xem logs\local\alembic.log' -ForegroundColor Yellow }
        else {
            Start-App 'ai-service' $python '-m uvicorn app.main:app --port 8087' $ai
            if (Wait-Until { Test-Health 8087 } 90) { Write-Host 'ai-service UP, cổng 8087' -ForegroundColor Green }
            else { Write-Host 'ai-service chưa lên, xem logs\local\ai-service.err.log' -ForegroundColor Yellow }
        }
    }
}

if (-not $KhongDesktop) {
    Write-Step 'desktop-app'
    if (Test-Port 5173) { Write-Host 'desktop-app đã chạy sẵn, bỏ qua' }
    else {
        if (-not (Test-Path 'desktop-app\node_modules')) { cmd /c 'npm --prefix desktop-app install 2>&1' }
        Start-App 'desktop-app' 'cmd.exe' '/c npm run dev' (Join-Path $Root 'desktop-app')
        if (Wait-Until { Test-Port 5173 } 60) { Write-Host 'desktop-app đang mở cửa sổ' -ForegroundColor Green }
        else { Write-Host 'desktop-app chưa lên, xem logs\local\desktop-app.err.log' -ForegroundColor Yellow }
    }
}

Write-Host "`nXong. Tài khoản ở TAI-KHOAN.txt, log ở logs\local. Tắt bằng tat-local.bat." -ForegroundColor Green
