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

$lanInterfaces = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' -and $_.PrefixOrigin -ne 'WellKnown' } |
    Select-Object InterfaceAlias, IPAddress -Unique

$profiles = @{}
Get-NetConnectionProfile -ErrorAction SilentlyContinue | ForEach-Object {
    $profiles[$_.InterfaceAlias] = $_.NetworkCategory
}

$distIndex = Join-Path (Split-Path $backendDir -Parent) 'dashboard\dist\index.html'
$tokenConfigured = -not [string]::IsNullOrWhiteSpace($env:AFTERNET_RESPONDER_TOKEN)

Write-Host ""
Write-Host "=== AFTERNET Local Emergency Gateway ===" -ForegroundColor Cyan
Write-Host "Bind address:            http://${BindHost}:$Port"
Write-Host "Dashboard (this laptop): http://127.0.0.1:$Port" -ForegroundColor Green
Write-Host "Offline dashboard build: $(if (Test-Path $distIndex) { 'Present (served at /)' } else { 'Missing (run npm run build in gateway\dashboard)' })"
Write-Host "Responder auth token:    $(if ($tokenConfigured) { 'Configured (X-Responder-Token required)' } else { 'Not set (open local station mode)' })"
Write-Host ""
Write-Host "Private LAN URLs for Android phones (connect phone & laptop to same local Wi-Fi/hotspot):" -ForegroundColor Yellow
if (-not $lanInterfaces) {
    Write-Host "  No active non-loopback IPv4 interface detected." -ForegroundColor Red
} else {
    foreach ($iface in $lanInterfaces) {
        $cat = if ($profiles.ContainsKey($iface.InterfaceAlias)) { $profiles[$iface.InterfaceAlias] } else { 'Unknown' }
        Write-Host ("  [{0} | Profile: {1}]  http://{2}:{3}" -f $iface.InterfaceAlias, $cat, $iface.IPAddress, $Port) -ForegroundColor Yellow
        if ($cat -eq 'Public') {
            Write-Host ("    WARNING: '{0}' is set to Public profile; Windows Firewall may block Android phone uploads." -f $iface.InterfaceAlias) -ForegroundColor DarkYellow
            Write-Host ("    Switch to Private (Admin PowerShell): Set-NetConnectionProfile -InterfaceAlias `"{0}`" -NetworkCategory Private" -f $iface.InterfaceAlias) -ForegroundColor Gray
        }
    }
}

$fwRule = Get-NetFirewallPortFilter -ErrorAction SilentlyContinue |
    Where-Object { $_.Protocol -eq 'TCP' -and ($_.LocalPort -eq "$Port" -or $_.LocalPort -contains "$Port") } |
    Get-NetFirewallRule -ErrorAction SilentlyContinue |
    Where-Object { $_.Direction -eq 'Inbound' -and $_.Enabled -eq 'True' -and $_.Action -eq 'Allow' }

if (-not $fwRule) {
    Write-Host ""
    Write-Host "Windows Firewall note: No explicit inbound TCP $Port allow rule found." -ForegroundColor DarkYellow
    Write-Host "If Android phones cannot reach http://<LAN-IP>:$Port, run in Administrator PowerShell:" -ForegroundColor Gray
    Write-Host "  New-NetFirewallRule -DisplayName `"AFTERNET Local Gateway (TCP $Port)`" -Direction Inbound -Protocol TCP -LocalPort $Port -Profile Private -Action Allow" -ForegroundColor Gray
}

Write-Host ""
Write-Host "Security reminder: LAN HTTP is cleartext on your isolated local Wi-Fi. Use synthetic test data for demos." -ForegroundColor DarkGray
Write-Host ""

Set-Location $backendDir
& $venvPython -m uvicorn app.main:app --host $BindHost --port $Port
