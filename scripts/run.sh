#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS || true

if [[ ! -f "$SCRIPT_DIR/app.jar" ]]; then
    echo "[ERROR] app.jar tidak ditemukan di $SCRIPT_DIR" >&2
    exit 1
fi

if [[ -x "$SCRIPT_DIR/jre/bin/java" ]]; then
    JAVA_BIN="$SCRIPT_DIR/jre/bin/java"
else
    JAVA_BIN="$(command -v java || true)"
fi

if [[ -z "${JAVA_BIN:-}" ]]; then
    echo "[ERROR] Java 21 LTS tidak ditemukan." >&2
    exit 1
fi

JVM_OPTS="-Xms128m -Xmx2g -XX:+UseZGC -XX:+ZGenerational -Dfile.encoding=UTF-8"
exec "$JAVA_BIN" $JVM_OPTS -jar "$SCRIPT_DIR/app.jar" "$@"
