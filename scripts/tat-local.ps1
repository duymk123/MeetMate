# Tắt những gì chay-local đã bật rồi dừng container hạ tầng. Dữ liệu giữ nguyên.
# Service bật bằng IntelliJ hoặc terminal khác không bị đụng tới.
#   tat-local.bat -GiuDocker    để hạ tầng Docker chạy tiếp
param([switch]$GiuDocker, [string]$Root = (Split-Path $PSScriptRoot))
[Console]::OutputEncoding = [Text.Encoding]::UTF8
Set-Location $Root
$pidFile = 'logs\local\pids.csv'
if (Test-Path $pidFile) {
    foreach ($line in Get-Content $pidFile -Encoding UTF8) {
        $name, $id, $ticks = $line -split ','
        if (-not $id) { continue }
        $p = Get-Process -Id $id -ErrorAction SilentlyContinue
        # PID có thể đã được Windows cấp cho chương trình khác, nên so cả giờ khởi động.
        if ($p -and "$($p.StartTime.Ticks)" -eq $ticks) {
            cmd /c "taskkill /PID $id /T /F >nul 2>nul"
            Write-Host "Đã tắt $name"
        }
    }
    Remove-Item $pidFile
}
if (-not $GiuDocker) { cmd /c 'docker compose -f docker-compose.local.yml stop 2>&1' }
Write-Host 'Xong.' -ForegroundColor Green
