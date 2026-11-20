# Launches the AFTERNET Local Emergency Gateway on the local LAN (no internet required).
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File gateway\backend\run_gateway.ps1
param(
    [int]$Port = 8765,
    [string]$BindHost = "0.0.0.0"
)
$ErrorActionPreference = 'Stop'
$backendDir = $PSScriptRoot
$venvPython = Join-Path $backendDir '.venv\Scripts\python.exe'
if (-not (Test-Path $venvPython)) {
    Write-Host "Creating Python virtual environment and installing requirements..."
    python -m venv (Join-Path $backendDir '.venv')
    & $venvPython -m pip install --upgrade pip
    & $venvPython -m pip install -r (Join-Path $backendDir 'requirements.txt')
}

$lanIps = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' -and $_.PrefixOrigin -ne 'WellKnown' } |
    Select-Object -ExpandProperty IPAddress -Unique

Write-Host ""
Write-Host "=== AFTERNET Local Emergency Gateway ===" -ForegroundColor Cyan
Write-Host "Dashboard (this laptop): http://127.0.0.1:$Port" -ForegroundColor Green
foreach ($ip in $lanIps) {
    Write-Host "Android LAN Gateway URL: http://${ip}:$Port" -ForegroundColor Yellow
}
Write-Host ""

Set-Location $backendDir
& $venvPython -m uvicorn app.main:app --host $BindHost --port $Port
