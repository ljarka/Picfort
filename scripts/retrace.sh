#!/usr/bin/env bash
# Deobfuscate a release stack trace using the mapping.txt attached to a GitHub release (T-116, ADR 0021).
# Usage: ./scripts/retrace.sh <tag-or-mapping-file> <trace-file>
set -euo pipefail

if [ "$#" -lt 2 ]; then
    echo "Usage: $0 <release-tag | path/to/mapping.txt> <trace-file>" >&2
    exit 2
fi

REF="$1"
TRACE="$2"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"

if [ ! -f "$TRACE" ]; then
    echo "Trace file not found: $TRACE" >&2
    exit 1
fi

if [ -f "$REF" ]; then
    MAPPING="$REF"
else
    CACHE_DIR="$ROOT/build/mappings"
    mkdir -p "$CACHE_DIR"
    MAPPING="$CACHE_DIR/picfort-${REF}-mapping.txt"
    if [ ! -f "$MAPPING" ]; then
        echo "Downloading picfort-${REF}-mapping.txt from GitHub release ${REF}..." >&2
        gh release download "$REF" \
            --pattern "picfort-${REF}-mapping.txt" \
            --dir "$CACHE_DIR"
    fi
fi

# 1. Prefer Android SDK's cmdline-tools retrace binary.
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
RETRACE_BIN="$(find "$SDK_DIR/cmdline-tools" -maxdepth 3 -name retrace -type f 2>/dev/null | sort | tail -n 1 || true)"
if [ -n "$RETRACE_BIN" ] && [ -x "$RETRACE_BIN" ]; then
    exec "$RETRACE_BIN" "$MAPPING" "$TRACE"
fi

# 2. Fall back to R8 jar already in Gradle's cache.
R8_JAR="$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/com.android.tools/r8" -name 'r8-*.jar' -type f 2>/dev/null | sort | tail -n 1 || true)"
if [ -n "$R8_JAR" ] && command -v java >/dev/null 2>&1; then
    exec java -cp "$R8_JAR" com.android.tools.r8.retrace.Retrace "$MAPPING" "$TRACE"
fi

# 3. Minimal Python fallback for ProGuard/R8 mapping files.
python3 - "$MAPPING" "$TRACE" <<'PY'
import re, sys

mapping_path, trace_path = sys.argv[1], sys.argv[2]
classes = {}   # obf_cls -> orig_cls
methods = {}   # (obf_cls, obf_method) -> [(start, end, orig_method, orig_line)]
cur_obf = None

with open(mapping_path, encoding="utf-8", errors="replace") as f:
    for raw in f:
        line = raw.rstrip("\n")
        if not line or line.startswith("#"):
            continue
        if not line.startswith(" "):
            m = re.match(r"^(.+?)\s+->\s+(.+?):\s*$", line)
            if m:
                orig_cls, obf_cls = m.group(1), m.group(2)
                classes[obf_cls] = orig_cls
                cur_obf = obf_cls
            else:
                cur_obf = None
        elif cur_obf:
            m = re.match(r"^\s+(?:(\d+):(\d+):)?[\w.$<>\[\]]+\s+([\w.$<>]+)\([^)]*\)(?::(\d+)(?::\d+)?)?\s+->\s+(.+)$", line)
            if m:
                s = int(m.group(1)) if m.group(1) else None
                e = int(m.group(2)) if m.group(2) else s
                orig_m, orig_l, obf_m = m.group(3), int(m.group(4)) if m.group(4) else None, m.group(5)
                methods.setdefault((cur_obf, obf_m), []).append((s, e, orig_m, orig_l))

frame_re = re.compile(r"^(?P<prefix>\s*(?:at\s+)?)(?P<cls>[A-Za-z0-9_.$]+)\.(?P<meth>[A-Za-z0-9_$<>]+)\((?P<file>[^:()]+?)(?::(?P<line>\d+))?\)(?P<suffix>.*)$")

with open(trace_path, encoding="utf-8", errors="replace") as f:
    for raw in f:
        line = raw.rstrip("\n")
        m = frame_re.match(line)
        if not m:
            print(line)
            continue
        obf_cls, obf_m = m.group("cls"), m.group("meth")
        ln = int(m.group("line")) if m.group("line") else None
        orig_cls = classes.get(obf_cls, obf_cls)
        orig_m, orig_ln = obf_m, ln
        for s, e, om, ol in methods.get((obf_cls, obf_m), []):
            if s is None or (ln is not None and s <= ln <= e):
                orig_m = om
                if ol is not None and s is not None and ln is not None:
                    orig_ln = ol + (ln - s)
                elif ol is not None:
                    orig_ln = ol
                break
        loc = f"{m.group('file')}:{orig_ln}" if orig_ln is not None else m.group("file")
        print(f"{m.group('prefix')}{orig_cls}.{orig_m}({loc}){m.group('suffix')}")
PY
