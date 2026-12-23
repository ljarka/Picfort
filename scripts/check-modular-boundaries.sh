#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

echo "=== Checking Modular Architecture Boundaries ==="

FAILED=0

# 1. Check feature-to-feature dependencies: Features MUST NEVER depend on other features
echo "1. Checking feature isolation (no feature-to-feature dependencies)..."
for build_file in feature/*/build.gradle.kts; do
    if [ ! -f "$build_file" ]; then
        continue
    fi
    MODULE_NAME=$(dirname "$build_file")
    
    # Check for direct feature project references
    if grep -E 'project\(":feature:|projects\.feature\.' "$build_file" > /dev/null; then
        echo "  [ERROR] $build_file violates feature isolation by depending on another feature!"
        grep -E 'project\(":feature:|projects\.feature\.' "$build_file"
        FAILED=1
    else
        echo "  [OK] $MODULE_NAME has no sibling feature dependencies."
    fi

    # The part of a feature shared with iOS (ADR 0028) belongs to that feature alone.
    NAME=$(basename "$MODULE_NAME")
    if grep -oE 'project\(":shared:[^"]+"\)|projects\.shared\.[A-Za-z]+' "$build_file" \
        | grep -vxF "project(\":shared:$NAME\")"; then
        echo "  [ERROR] $build_file uses another feature's shared module!"
        FAILED=1
    fi
done

# 2. Check core layer dependencies
echo "2. Checking core layer boundaries..."
if grep -E 'project\(":core:|projects\.core\.' core/model/build.gradle.kts 2>/dev/null | grep -v 'core:model' > /dev/null; then
    echo "  [ERROR] :core:model must have no dependencies on other core modules!"
    FAILED=1
else
    echo "  [OK] :core:model is pure domain model."
fi

if grep -E 'project\(":core:database"|project\(":core:network"|projects\.core\.database|projects\.core\.network' core/ui/build.gradle.kts 2>/dev/null > /dev/null; then
    echo "  [ERROR] :core:ui must not depend on database or network!"
    FAILED=1
else
    echo "  [OK] :core:ui depends only on design tokens and models."
fi

# Modules shared with iOS (ADR 0028) may use only other shared core modules; :core:server is a bare contract.
if grep -E 'project\(|projects\.' core/server/build.gradle.kts; then
    echo "  [ERROR] :core:server must not depend on other modules!"
    FAILED=1
else
    echo "  [OK] :core:server is a bare contract."
fi
for build_file in shared/*/build.gradle.kts; do
    [ -f "$build_file" ] || continue
    if grep -oE 'project\([^)]*\)|projects\.[A-Za-z.]+' "$build_file" \
        | grep -vxE 'project\(":core:(model|ui|server)"\)'; then
        echo "  [ERROR] $build_file may depend only on :core:model, :core:ui and :core:server!"
        FAILED=1
    else
        echo "  [OK] $(dirname "$build_file") depends only on shared core modules."
    fi
done

# The iPhone app is a thin shell like :app, but only over the shared modules (ADR 0028).
if grep -oE 'project\([^)]*\)|projects\.[A-Za-z.]+' iosApp/build.gradle.kts \
    | grep -vxE 'project\(":(core:(model|ui|server)|shared:[a-z-]+)"\)'; then
    echo "  [ERROR] iosApp/build.gradle.kts may depend only on :core:model, :core:ui, :core:server and :shared:*!"
    FAILED=1
else
    echo "  [OK] iosApp depends only on shared modules."
fi

# School journal is removable (ADR 0017): no core module may know about it.
if grep -rniE 'school-?journal' core --include='*.kt' --include='*.kts' --include='*.xml' \
    --exclude-dir=build 2>/dev/null; then
    echo "  [ERROR] core/ must not mention school-journal (ADR 0017: the module stays removable)!"
    FAILED=1
else
    echo "  [OK] core/ does not mention school-journal."
fi

# 3. Check AGENTS.md existence and line count (< 80 lines for modular docs)
echo "3. Checking module AGENTS.md documentation..."
MODULES=(
    "core/model"
    "core/ui"
    "core/database"
    "core/network"
    "core/server"
    "feature/shopping"
    "feature/events"
    "feature/school"
    "feature/family"
    "feature/wall"
    "feature/frame"
    "feature/timeline"
    "feature/map"
    "app"
    "iosApp"
)
# Optional modules (ADR 0017): checked only while they exist, so removing one keeps this green.
for optional in "feature/school-journal"; do
    if [ -d "$optional" ]; then
        MODULES+=("$optional")
    fi
done

# Not every folder there is a module: Gradle also makes shared/build.
for build_file in shared/*/build.gradle.kts; do
    [ -f "$build_file" ] || continue
    MODULES+=("$(dirname "$build_file")")
done

for mod in "${MODULES[@]}"; do
    AGENTS_FILE="$mod/AGENTS.md"
    if [ ! -f "$AGENTS_FILE" ]; then
        echo "  [ERROR] Missing $AGENTS_FILE"
        FAILED=1
    else
        LINES=$(wc -l < "$AGENTS_FILE" | tr -d ' ')
        if [ "$LINES" -gt 80 ]; then
            echo "  [WARN] $AGENTS_FILE is $LINES lines (recommended < 80 lines for agent context)"
        else
            echo "  [OK] $AGENTS_FILE exists ($LINES lines)."
        fi
    fi
done

if [ "$FAILED" -ne 0 ]; then
    echo "=== Modular boundaries check FAILED ==="
    exit 1
fi

echo "=== All modular boundaries checks PASSED ==="
