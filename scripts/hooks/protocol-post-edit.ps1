# PostToolUse hook: when a file under protocol/src/ is written or edited, runs the verified
# scripts/run-protocol-tests.ps1 JVM suite. Always prints valid JSON {} to stdout.
$ErrorActionPreference = 'Continue'
$raw = [Console]::In.ReadToEnd()
if ([string]::IsNullOrWhiteSpace($raw)) {
    Write-Output '{}'
    exit 0
}

try {
    $payload = $raw | ConvertFrom-Json
} catch {
    Write-Output '{}'
    exit 0
}

$targetPath = [string]$payload.toolCall.args.Path
if ($targetPath -match '(?i)protocol[\\/]src[\\/].*\.kt$') {
    $repo = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
    $testScript = Join-Path $repo 'scripts\run-protocol-tests.ps1'
    if (Test-Path $testScript) {
        # Forward test output to stderr so hook stdout stays strictly valid JSON {}.
        & powershell -NoProfile -ExecutionPolicy Bypass -File $testScript 2>&1 | ForEach-Object {
            [Console]::Error.WriteLine([string]$_)
        }
    }
}

Write-Output '{}'
exit 0
