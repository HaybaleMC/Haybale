#!/usr/bin/env bash
set -euo pipefail

PAPERCLIP_JAR="${1:-}"
COMPAT_PLUGIN_JAR="${2:-}"
LEGACY_PLUGIN_JAR="${3:-}"
TIMEOUT_SECONDS="${4:-180}"

MC_VERSION="$(grep -E '^[[:space:]]*mcVersion[[:space:]]*=' gradle.properties | head -n 1 | cut -d= -f2 | tr -d '[:space:]')"

if [ -z "$PAPERCLIP_JAR" ]; then
  PAPERCLIP_JAR="$(ls -t canvas-server/build/libs/haybale-${MC_VERSION}-*.jar 2>/dev/null | grep -v bundler | head -n 1 || true)"
fi
if [ -z "$COMPAT_PLUGIN_JAR" ]; then
  COMPAT_PLUGIN_JAR="$(ls -t haybale-compat-test-plugin/build/libs/haybale-compat-test-plugin-${MC_VERSION}*.jar 2>/dev/null | head -n 1 || true)"
fi
if [ -z "$LEGACY_PLUGIN_JAR" ]; then
  LEGACY_PLUGIN_JAR="$(ls -t haybale-legacy-test-plugin/build/libs/haybale-legacy-test-plugin-${MC_VERSION}*.jar 2>/dev/null | head -n 1 || true)"
fi

if [ ! -f "$PAPERCLIP_JAR" ]; then
  echo "[HB-07] ERROR: Paperclip JAR not found: '${PAPERCLIP_JAR}'" >&2
  exit 1
fi
if [ ! -f "$COMPAT_PLUGIN_JAR" ]; then
  echo "[HB-07] ERROR: Compat test plugin JAR not found: '${COMPAT_PLUGIN_JAR}'" >&2
  exit 1
fi
if [ ! -f "$LEGACY_PLUGIN_JAR" ]; then
  echo "[HB-07] ERROR: Legacy test plugin JAR not found: '${LEGACY_PLUGIN_JAR}'" >&2
  exit 1
fi

PAPERCLIP_PATH="$(realpath "$PAPERCLIP_JAR")"
COMPAT_PATH="$(realpath "$COMPAT_PLUGIN_JAR")"
LEGACY_PATH="$(realpath "$LEGACY_PLUGIN_JAR")"

RUN_DIR="$(mktemp -d "${TMPDIR:-/tmp}/haybale-it-XXXXXXXX")"
trap 'rm -rf "$RUN_DIR"' EXIT
mkdir -p "${RUN_DIR}/config"

printf 'eula=true\n' > "${RUN_DIR}/eula.txt"

cat > "${RUN_DIR}/server.properties" <<'EOF'
online-mode=false
level-type=minecraft\:flat
spawn-protection=0
view-distance=4
simulation-distance=4
max-players=5
server-port=0
enable-status=false
EOF

cat > "${RUN_DIR}/config/haybale.yml" <<'EOF'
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
EOF

STDOUT_LOG="${RUN_DIR}/stdout.log"
STDERR_LOG="${RUN_DIR}/stderr.log"

echo "[HB-07] Running live Haybale Paperclip integration suite in ${RUN_DIR}"
set +e
(
  cd "$RUN_DIR"
  timeout "${TIMEOUT_SECONDS}" java \
    -Xms1G \
    -Xmx2G \
    -Dhaybale.integrationTest=true \
    -jar "$PAPERCLIP_PATH" \
    --nogui \
    "--add-plugin=${COMPAT_PATH}" \
    "--add-plugin=${LEGACY_PATH}" \
    >"$STDOUT_LOG" 2>"$STDERR_LOG"
)
EXIT_CODE=$?
set -e

echo "=== SERVER EXIT CODE: ${EXIT_CODE} ==="
if [ "$EXIT_CODE" -eq 124 ]; then
  echo "[HB-07] ERROR: Server timed out after ${TIMEOUT_SECONDS}s." >&2
  tail -n 80 "$STDOUT_LOG" || true
  tail -n 40 "$STDERR_LOG" || true
  exit 1
fi

RESULTS_FILE="${RUN_DIR}/haybale-integration-results.properties"
if [ ! -f "$RESULTS_FILE" ]; then
  echo "=== STDOUT TAIL ==="
  tail -n 80 "$STDOUT_LOG" || true
  echo "=== STDERR TAIL ==="
  tail -n 40 "$STDERR_LOG" || true
  echo "[HB-07] ERROR: Integration results file was not produced!" >&2
  exit 1
fi

echo "=== INTEGRATION RESULTS ==="
cat "$RESULTS_FILE"

STARTUP_SUMMARY_FOUND="false"
if grep -q "Startup compatibility summary: mode=ENABLED, pluginLoading=EXPERIMENTAL, evaluated=2" "$STDOUT_LOG"; then
  STARTUP_SUMMARY_FOUND="true"
fi
echo "=== STARTUP COMPATIBILITY SUMMARY LOGGED: ${STARTUP_SUMMARY_FOUND} ==="

FAILURES="$(grep -c '=FAIL' "$RESULTS_FILE" || true)"
TOTAL_CHECKS="$(wc -l < "$RESULTS_FILE" | tr -d ' ')"

if [ "$STARTUP_SUMMARY_FOUND" != "true" ]; then
  echo "=== LAST 60 STDOUT LINES ==="
  tail -n 60 "$STDOUT_LOG" || true
  echo "[HB-07] ERROR: Missing post-enable startup compatibility summary log line!" >&2
  exit 1
fi

if [ "$FAILURES" -gt 0 ] || [ "$EXIT_CODE" -ne 0 ]; then
  echo "=== LAST 60 STDOUT LINES ==="
  tail -n 60 "$STDOUT_LOG" || true
  exit 1
fi

echo "[HB-07] ALL ${TOTAL_CHECKS} LIVE INTEGRATION CHECKS PASSED!"
