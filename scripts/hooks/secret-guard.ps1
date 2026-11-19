# PreToolUse hook: blocks writing/editing/committing secrets, keystores, local DBs, or personal notes,
# and requires confirmation before pushing to a Git remote.
$ErrorActionPreference = 'Stop'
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

$toolName = $payload.toolCall.name
$argsObj = $payload.toolCall.args

$forbiddenFilePattern = '(?i)(\.(jks|keystore|p12|pfx|db|db-wal|db-shm|apk|aab|logcat)$|(^|[\\/])(keystore\.properties|signing\.properties|\.env(\..*)?|local\.properties|updated_chatgpt_recommendations\.txt|continuous-.*\.txt)$)'

if ($toolName -in @('write_file', 'edit_file')) {
    $targetPath = [string]$argsObj.Path
    if ($targetPath -match $forbiddenFilePattern) {
        $resp = @{
            decision = 'deny'
            reason   = "Blocked by AFTERNET secret-and-signing-guard: refusing to write or modify protected file '$targetPath'."
        } | ConvertTo-Json -Compress
        Write-Output $resp
        exit 0
    }
}

if ($toolName -eq 'run_command') {
    $cmd = [string]$argsObj.CommandLine
    if ($cmd -match '(?i)\bgit\s+push\b') {
        $resp = @{
            decision = 'ask'
            reason   = 'AFTERNET policy: pushing to a Git remote requires explicit user approval.'
        } | ConvertTo-Json -Compress
        Write-Output $resp
        exit 0
    }
    if ($cmd -match '(?i)\bgit\s+add\b.*(\.jks|\.keystore|\.p12|\.pfx|keystore\.properties|signing\.properties|\.env|updated_chatgpt_recommendations\.txt|continuous-)') {
        $resp = @{
            decision = 'deny'
            reason   = 'Blocked by AFTERNET secret-and-signing-guard: never stage signing material, secrets, raw captures, or personal notes.'
        } | ConvertTo-Json -Compress
        Write-Output $resp
        exit 0
    }
}

Write-Output '{"decision":"allow"}'
exit 0
