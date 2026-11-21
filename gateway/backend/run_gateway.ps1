# Launches the AFTERNET Local Emergency Gateway on the local LAN (no internet required).
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File gateway\backend\run_gateway.ps1
#   powershell -NoProfile -ExecutionPolicy Bypass -File gateway\backend\run_gateway.ps1 -PromptResponderToken
param(
    [int]$Port = 8765,
    [string]$BindHost = "0.0.0.0",
    [string]$StationName = "AFTERNET Local Station",
    [switch]$PromptResponderToken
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

$injectedToken = $false
if ($PromptResponderToken -and [string]::IsNullOrWhiteSpace($env:AFTERNET_RESPONDER_TOKEN)) {
    Write-Host "Enter responder station token (hidden input; kept in process memory only):" -ForegroundColor Cyan
    $sec = Read-Host "Responder token" -AsSecureString
    $plain = [Runtime.InteropServices.Marshal]::PtrToStringAuto(
        [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
    )
    if (-not [string]::IsNullOrWhiteSpace($plain)) {
        $env:AFTERNET_RESPONDER_TOKEN = $plain
        $injectedToken = $true
    }
}

$lanInterfaces = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' -and $_.PrefixOrigin -ne 'WellKnown' } |
    Select-Object InterfaceAlias, IPAddress -Unique

$profileByAlias = @{}
Get-NetConnectionProfile -ErrorAction SilentlyContinue | ForEach-Object {
    $profileByAlias[$_.InterfaceAlias] = $_
}

$distIndex = Join-Path (Split-Path $backendDir -Parent) 'dashboard\dist\index.html'
$tokenConfigured = -not [string]::IsNullOrWhiteSpace($env:AFTERNET_RESPONDER_TOKEN)

Write-Host ""
Write-Host "=== AFTERNET Local Emergency Gateway ===" -ForegroundColor Cyan
Write-Host "Station name:            $StationName"
Write-Host "Bind address:            http://${BindHost}:$Port"
Write-Host "Dashboard (this laptop): http://127.0.0.1:$Port  (laptop loopback only - never use 127.0.0.1 on a phone)" -ForegroundColor Green
Write-Host "Offline dashboard build: $(if (Test-Path $distIndex) { 'Present (served at /)' } else { 'Missing (run npm run build in gateway\dashboard)' })"
Write-Host "Responder auth token:    $(if ($tokenConfigured) { 'Configured (X-Responder-Token required)' } else { 'Not set (open local station mode)' })"
Write-Host "LAN UDP auto-discovery:  Enabled on UDP port 8766 (phones on same isolated Wi-Fi can tap Find on Wi-Fi)" -ForegroundColor Green
Write-Host ""
Write-Host "Active non-loopback IPv4 interfaces (use the trusted isolated Wi-Fi/hotspot URL on Android):" -ForegroundColor Yellow
if (-not $lanInterfaces) {
    Write-Host "  No active non-loopback IPv4 interface detected." -ForegroundColor Red
} else {
    foreach ($iface in $lanInterfaces) {
        $prof = if ($profileByAlias.ContainsKey($iface.InterfaceAlias)) { $profileByAlias[$iface.InterfaceAlias] } else { $null }
        $ssid = if ($prof) { $prof.Name } else { 'Unknown' }
        $cat = if ($prof) { "$($prof.NetworkCategory)" } else { 'Unknown' }
        $conn = if ($prof) { "$($prof.IPv4Connectivity)" } else { 'Unknown' }
        Write-Host ("  [{0} | Network: {1} | Profile: {2} | Connectivity: {3}]  http://{4}:{5}" -f $iface.InterfaceAlias, $ssid, $cat, $conn, $iface.IPAddress, $Port) -ForegroundColor Yellow
        Write-Host ("    Citizen iPhone / Android Browser SOS Portal: http://{0}:{1}/?mode=sos" -f $iface.IPAddress, $Port) -ForegroundColor Cyan
        if ($conn -match 'Internet') {
            Write-Host "    NOTICE: IPv4Connectivity reports 'Internet'. Disconnect router WAN or turn hotspot mobile data OFF for offline acceptance tests." -ForegroundColor DarkYellow
        }
        if ($cat -eq 'Public') {
            Write-Host ("    SECURITY WARNING: Network '{0}' ({1}) uses the Public firewall profile; inbound phone uploads may be blocked." -f $ssid, $iface.InterfaceAlias) -ForegroundColor DarkYellow
            Write-Host "    NEVER change a shared university, hostel, or public Wi-Fi network to Private, and NEVER disable Windows Firewall." -ForegroundColor Red
            Write-Host "    If (and ONLY if) this is your own dedicated trusted personal hotspot or offline router, run in Administrator PowerShell:" -ForegroundColor Gray
            Write-Host "      Set-NetConnectionProfile -Name `"<Your-Trusted-Hotspot-SSID>`" -NetworkCategory Private" -ForegroundColor Gray
        }
    }
}

$fwRule = Get-NetFirewallPortFilter -ErrorAction SilentlyContinue |
    Where-Object { $_.Protocol -eq 'TCP' -and ($_.LocalPort -eq "$Port" -or $_.LocalPort -contains "$Port") } |
    Get-NetFirewallRule -ErrorAction SilentlyContinue |
    Where-Object { $_.Direction -eq 'Inbound' -and $_.Enabled -eq 'True' -and $_.Action -eq 'Allow' -and ($_.Profile -match 'Private|Any') }

if (-not $fwRule) {
    Write-Host ""
    Write-Host "Windows Firewall note: No scoped inbound TCP $Port Private-profile allow rule found." -ForegroundColor DarkYellow
    Write-Host "Keeping Windows Firewall ENABLED, allow only Private-profile traffic to the gateway binary (Administrator PowerShell):" -ForegroundColor Gray
    Write-Host ("  New-NetFirewallRule -DisplayName `"AFTERNET Local Gateway (TCP $Port)`" -Direction Inbound -Program `"{0}`" -Protocol TCP -LocalPort {1} -Profile Private -Action Allow" -f $venvPython, $Port) -ForegroundColor Gray
}

Write-Host ""
Write-Host "Security reminder: LAN HTTP is cleartext on your isolated local Wi-Fi. Use synthetic test data ONLY." -ForegroundColor DarkGray
Write-Host ""

Set-Location $backendDir
$env:AFTERNET_ENABLE_DISCOVERY = "1"
$env:AFTERNET_STATION_NAME = $StationName
$env:AFTERNET_PORT = "$Port"
try {
    & $venvPython -m uvicorn app.main:app --host $BindHost --port $Port
} finally {
    Remove-Item Env:AFTERNET_ENABLE_DISCOVERY -ErrorAction SilentlyContinue
    Remove-Item Env:AFTERNET_STATION_NAME -ErrorAction SilentlyContinue
    Remove-Item Env:AFTERNET_PORT -ErrorAction SilentlyContinue
    if ($injectedToken) {
        Remove-Item Env:AFTERNET_RESPONDER_TOKEN -ErrorAction SilentlyContinue
    }
}
