#!/usr/bin/env bash
# Build the last pre-6 application as an offline, forward-installable rescue APK.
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
git archive "$base" | tar -xf - -C "$temp"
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
