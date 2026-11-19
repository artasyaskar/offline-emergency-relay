# Stop hook: reminds the agent once if Kotlin sources were edited more recently than the last build/test output.
# Never loops: allows immediately when continuationActive is true or terminationReason is not NO_TOOL_CALL.
$ErrorActionPreference = 'Continue'
$raw = [Console]::In.ReadToEnd()
if ([string]::IsNullOrWhiteSpace($raw)) {
    Write-Output '{"decision":"allow"}'
    exit 0
}

try {
    $payload = $raw | ConvertFrom-Json
} catch {
    Write-Output '{"decision":"allow"}'
    exit 0
}

if ($payload.continuationActive -eq $true -or $payload.fullyIdle -eq $false -or $payload.terminationReason -ne 'NO_TOOL_CALL') {
    Write-Output '{"decision":"allow"}'
    exit 0
}

$repo = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$gitStatus = git -C $repo status --porcelain -- '*.kt' 2>$null
if (-not $gitStatus) {
    Write-Output '{"decision":"allow"}'
    exit 0
}

$newestSource = $null
foreach ($line in $gitStatus) {
    if ($line.Length -lt 4) { continue }
    $rel = $line.Substring(3).Trim('"')
    $full = Join-Path $repo $rel
    if (Test-Path $full) {
        $mtime = (Get-Item $full).LastWriteTimeUtc
        if ($null -eq $newestSource -or $mtime -gt $newestSource) {
            $newestSource = $mtime
        }
    }
}

if ($null -eq $newestSource) {
    Write-Output '{"decision":"allow"}'
    exit 0
}

$apkPath = Join-Path $repo 'android-app\app\build\outputs\apk\debug\app-debug.apk'
$protocolResultsDir = Join-Path $repo 'protocol\build\test-results\test'

$newestArtifact = $null
if (Test-Path $apkPath) {
    $newestArtifact = (Get-Item $apkPath).LastWriteTimeUtc
}
if (Test-Path $protocolResultsDir) {
    $latestTest = Get-ChildItem $protocolResultsDir -Filter '*.xml' -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
    if ($null -ne $latestTest -and ($null -eq $newestArtifact -or $latestTest.LastWriteTimeUtc -gt $newestArtifact)) {
        $newestArtifact = $latestTest.LastWriteTimeUtc
    }
}

if ($null -eq $newestArtifact -or $newestSource -gt $newestArtifact) {
    $resp = @{
        decision = 'continue'
        reason   = 'Validation reminder: Kotlin source files were modified after the newest build/test artifact. Verify protocol tests and Android build before declaring a milestone complete.'
    } | ConvertTo-Json -Compress
    Write-Output $resp
    exit 0
}

Write-Output '{"decision":"allow"}'
exit 0
