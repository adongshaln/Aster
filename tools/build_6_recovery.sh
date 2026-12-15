#!/usr/bin/env bash
# Build the offline, forward-installable 5.3.1 rescue with the Oreo Liquid fix.
# Never tag, publish or offer this file via the updater.
set -euo pipefail
cd "$(dirname "$0")/.."
root="$PWD"
base=0dd85250435abbd587ec6c2e48bea755d0233f34
test "$(git rev-parse 'v5.3.1^{commit}')" = "$base"
test -f keystore.properties && test -d keystore || { echo "Release signing files are required" >&2; exit 1; }
tools="${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/36.0.0"
output="$root/artifacts/aster-6.0.0/rollback"
mkdir -p "$output"
name=Aster-recovery-5.3.1-98.apk
test ! -e "$output/$name" || { echo "Recovery APK already exists. Verify or move it before rebuilding." >&2; exit 1; }
temp="$(mktemp -d "${TMPDIR:-/tmp}/aster-recovery.XXXXXXXX")"
trap 'rm -rf -- "$temp"' EXIT
# 5.3.1 can crash at startup when a user has selected Liquid on Oreo. Backport
# exactly one verified drawing file; do not pull other 6.0 behavior into a rescue.
fix=c02618df6f755f1823872d9d3f371ed1e5cd89c9
glass=app/src/main/java/com/adong/adchat/ui/theme/AsterGlass.kt
test "$(git diff --name-only "$fix^" "$fix")" = "$glass"
test "$(git rev-parse "$base:$glass")" = "$(git rev-parse "$fix^:$glass")"
test "$(git rev-parse "$fix:$glass")" = 610ae4b3623366efaa9314645cd20b3c2db9a7c8
git archive "$base" | tar -xf - -C "$temp"
git show "$fix:$glass" > "$temp/$glass"
test "$(git hash-object "$temp/$glass")" = "$(git rev-parse "$fix:$glass")"
echo "Recovery base $base with Liquid compatibility fix $fix"
cd "$temp"
ln -s "$root/keystore.properties" keystore.properties
ln -s "$root/keystore" keystore
python3 - <<'PY'
from pathlib import Path
p = Path("app/build.gradle.kts")
s = p.read_text()
assert s.count("versionCode = 96") == s.count('versionName = "5.3.1"') == 1
p.write_text(s.replace("versionCode = 96", "versionCode = 98")
              .replace('versionName = "5.3.1"', 'versionName = "5.3.1-recovery.98"'))
PY
./gradlew --offline --console=plain :app:assembleRelease
apk=app/build/outputs/apk/release/app-release.apk
cert=$("$tools/apksigner" verify --print-certs "$apk" | awk '/certificate SHA-256 digest:/{print $NF}')
test "$cert" = "3e4da1d062819d9f1065f85654de71ae5f0ad93aa10c52fc85faad0338a4e3b1"
"$tools/aapt2" dump badging "$apk" | grep -F "package: name='com.adong.adchat' versionCode='98' versionName='5.3.1-recovery.98'"
cp -n "$apk" "$output/$name"
cd "$output"
shasum -a 256 "$name" > "$name.sha256"
shasum -a 256 -c "$name.sha256"
