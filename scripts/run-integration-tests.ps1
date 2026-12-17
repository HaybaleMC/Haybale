param(
    [string]$PaperclipJar = "",
    [string]$CompatPluginJar = "",
    [string]$LegacyPluginJar = "",
    [int]$TimeoutSeconds = 180
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path ".").Path

$mcVersion = (Select-String -Path (Join-Path $repoRoot "gradle.properties") -Pattern '^\s*mcVersion\s*=\s*(.+)$').Matches[0].Groups[1].Value.Trim()
if ([string]::IsNullOrWhiteSpace($PaperclipJar)) {
    $PaperclipJar = (Get-ChildItem (Join-Path $repoRoot "canvas-server\build\libs\haybale-$mcVersion-*.jar") | Where-Object { $_.Name -notlike "*bundler*" } | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
}
if ([string]::IsNullOrWhiteSpace($CompatPluginJar)) {
    $CompatPluginJar = (Get-ChildItem (Join-Path $repoRoot "haybale-compat-test-plugin\build\libs\haybale-compat-test-plugin-$mcVersion*.jar") | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
}
if ([string]::IsNullOrWhiteSpace($LegacyPluginJar)) {
    $LegacyPluginJar = (Get-ChildItem (Join-Path $repoRoot "haybale-legacy-test-plugin\build\libs\haybale-legacy-test-plugin-$mcVersion*.jar") | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
}

$paperclipPath = (Resolve-Path $PaperclipJar).Path
$compatPath = (Resolve-Path $CompatPluginJar).Path
$legacyPath = (Resolve-Path $LegacyPluginJar).Path

$runDir = Join-Path ([System.IO.Path]::GetTempPath()) ("haybale-it-" + [System.Guid]::NewGuid().ToString("N").Substring(0, 8))
New-Item -ItemType Directory -Path (Join-Path $runDir "config") -Force | Out-Null

$utf8NoBom = [System.Text.UTF8Encoding]::new($false)
[System.IO.File]::WriteAllText((Join-Path $runDir "eula.txt"), "eula=true`n", $utf8NoBom)
[System.IO.File]::WriteAllText((Join-Path $runDir "server.properties"), @"
online-mode=false
level-type=minecraft\:flat
spawn-protection=0
view-distance=4
simulation-distance=4
max-players=5
server-port=0
enable-status=false
"@, $utf8NoBom)

[System.IO.File]::WriteAllText((Join-Path $runDir "config\haybale.yml"), @"
compatibility:
  enabled: true
  plugin-loading:
    mode: EXPERIMENTAL
    approved-unmarked-plugins:
      - HaybaleLegacyTest
    blocked-plugins: []
    warn-on-experimental-load: true
  scheduler:
    legacy-async-bridge: true
    legacy-sync-mode: CALLER_REGION_OR_REJECT
    global-sync-approved-plugins: []
  diagnostics:
    record-runtime-failures: true
    max-failure-samples-per-plugin: 25
"@, $utf8NoBom)

Write-Host "[HB-07] Running live Haybale Paperclip integration suite in $runDir"
$javaArgs = @(
    "-Xms1G",
    "-Xmx2G",
    "-Dhaybale.integrationTest=true",
    "-jar", "`"$paperclipPath`"",
    "--nogui",
    "--add-plugin=`"$compatPath`"",
    "--add-plugin=`"$legacyPath`""
)

$stdoutLog = Join-Path $runDir "stdout.log"
$stderrLog = Join-Path $runDir "stderr.log"
$proc = Start-Process -FilePath "java" -ArgumentList $javaArgs -WorkingDirectory $runDir -NoNewWindow -PassThru -RedirectStandardOutput $stdoutLog -RedirectStandardError $stderrLog
$null = $proc.Handle

if (-not $proc.WaitForExit($TimeoutSeconds * 1000)) {
    Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue
    Write-Error "[HB-07] Server timed out after ${TimeoutSeconds}s. Logs: $stdoutLog"
    exit 1
}

$resultsFile = Join-Path $runDir "haybale-integration-results.properties"
Write-Host "=== SERVER EXIT CODE: $($proc.ExitCode) ==="
if (Test-Path $resultsFile) {
    Write-Host "=== INTEGRATION RESULTS ==="
    $lines = Get-Content $resultsFile
    $lines | ForEach-Object { Write-Host $_ }
    $failures = $lines | Where-Object { $_ -match "=FAIL" }
    $startupSummaryFound = Select-String -Path $stdoutLog -Pattern "Startup compatibility summary: mode=ENABLED, pluginLoading=EXPERIMENTAL, evaluated=2" -Quiet
    Write-Host "=== STARTUP COMPATIBILITY SUMMARY LOGGED: $startupSummaryFound ==="
    if (-not $startupSummaryFound) {
        Write-Host "=== LAST 60 STDOUT LINES ==="
        Get-Content $stdoutLog -Tail 60
        Write-Error "[HB-07] Missing post-enable startup compatibility summary log line!"
        exit 1
    }
    if ($failures.Count -gt 0 -or $proc.ExitCode -ne 0) {
        Write-Host "=== LAST 60 STDOUT LINES ==="
        Get-Content $stdoutLog -Tail 60
        exit 1
    }
    Write-Host "[HB-07] ALL $($lines.Count) LIVE INTEGRATION CHECKS PASSED!"
} else {
    Write-Host "=== STDOUT TAIL ==="
    Get-Content $stdoutLog -Tail 80 -ErrorAction SilentlyContinue
    Write-Host "=== STDERR TAIL ==="
    Get-Content $stderrLog -Tail 40 -ErrorAction SilentlyContinue
    Write-Error "[HB-07] Integration results file was not produced!"
    exit 1
}
