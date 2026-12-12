param(
    [Parameter(Mandatory = $true)]
    [string]$ServerJar,
    [Parameter(Mandatory = $true)]
    [string]$Label,
    [string]$BenchmarkPluginJar = "haybale-benchmark-plugin/build/libs/haybale-benchmark-plugin-26.3.local-SNAPSHOT.jar",
    [switch]$EnableCompat,
    [int]$TimeoutSeconds = 240
)

$ErrorActionPreference = "Stop"
$serverPath = (Resolve-Path $ServerJar).Path
$benchPath = (Resolve-Path $BenchmarkPluginJar).Path
$utf8NoBom = [System.Text.UTF8Encoding]::new($false)

$runDir = Join-Path ([System.IO.Path]::GetTempPath()) ("haybale-bench-" + $Label + "-" + [System.Guid]::NewGuid().ToString("N").Substring(0, 6))
New-Item -ItemType Directory -Path (Join-Path $runDir "config") -Force | Out-Null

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

$compatBool = if ($EnableCompat) { "true" } else { "false" }
$loadMode = if ($EnableCompat) { "EXPERIMENTAL" } else { "STRICT" }
$syncMode = if ($EnableCompat) { "CALLER_REGION_OR_REJECT" } else { "REJECT" }

[System.IO.File]::WriteAllText((Join-Path $runDir "config\haybale.yml"), @"
compatibility:
  enabled: $compatBool
  plugin-loading:
    mode: $loadMode
    approved-unmarked-plugins: []
    blocked-plugins: []
    warn-on-experimental-load: true
  scheduler:
    legacy-async-bridge: $compatBool
    legacy-sync-mode: $syncMode
    global-sync-approved-plugins: []
  diagnostics:
    record-runtime-failures: true
    max-failure-samples-per-plugin: 25
"@, $utf8NoBom)

Write-Host "[HB-08] Running benchmark '$Label' (compat=$compatBool) in $runDir"
$javaArgs = @(
    "-Xms2G",
    "-Xmx2G",
    "-XX:+UseG1GC",
    "-Dhaybale.benchmark=true",
    "-Dhaybale.bench.label=$Label",
    "-jar", "`"$serverPath`"",
    "--nogui",
    "--add-plugin=`"$benchPath`""
)

$stdoutLog = Join-Path $runDir "stdout.log"
$stderrLog = Join-Path $runDir "stderr.log"
$proc = Start-Process -FilePath "java" -ArgumentList $javaArgs -WorkingDirectory $runDir -NoNewWindow -PassThru -RedirectStandardOutput $stdoutLog -RedirectStandardError $stderrLog
$null = $proc.Handle

if (-not $proc.WaitForExit($TimeoutSeconds * 1000)) {
    Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue
    Write-Error "[HB-08] Benchmark '$Label' timed out after ${TimeoutSeconds}s. Log: $stdoutLog"
    exit 1
}

$resultsFile = Join-Path $runDir "haybale-benchmark-results.properties"
if (-not (Test-Path $resultsFile)) {
    Get-Content $stdoutLog -Tail 60 -ErrorAction SilentlyContinue
    Write-Error "[HB-08] Benchmark '$Label' did not produce results file (exitCode=$($proc.ExitCode))"
    exit 1
}

Write-Host "=== BENCHMARK RESULTS ($Label) ==="
Get-Content $resultsFile
