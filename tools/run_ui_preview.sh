#!/usr/bin/env bash
set -uo pipefail

if [[ $# -eq 0 && -n "${ASTER_UI_TEST_CLASS:-}" ]]; then
  set -- "$ASTER_UI_TEST_CLASS"
fi

if [[ $# -eq 0 && "${GITHUB_REF:-}" == "refs/heads/design/thought-sections-fix" ]]; then
  set -- 'com.adong.adchat.SharedUiInteractionTest#proseThoughtSectionsAreIndependent,com.adong.adchat.SharedUiInteractionTest#proseUsesNativeSectionsAndRetainsPlanning'
fi

if [[ $# -eq 0 && "${GITHUB_REF:-}" == "refs/heads/design/tavern-content-editor" ]]; then
  set -- 'com.adong.adchat.SharedUiInteractionTest#tavernPromptContentCanBeSavedDiscardedAndRestored,com.adong.adchat.SharedUiInteractionTest#tavernPresetConfigurationExposesDefaultsAndChoices'
fi

if [[ $# -eq 0 && "${GITHUB_REF:-}" == "refs/heads/design/rp-native-prose" ]]; then
  set -- 'com.adong.adchat.SharedUiInteractionTest#proseUsesNativeSectionsAndRetainsPlanning,com.adong.adchat.SharedUiInteractionTest#tavernMacrosCompileAndExpandOnAndroid'
fi

# This hotfix exercises the native ICU engine and the affected HTML lifecycle.
# Keep unrelated historical settings/keyboard scenarios out of this regression run.
if [[ $# -eq 0 && "${GITHUB_REF:-}" == "refs/heads/design/regex-crash-hotfix" ]]; then
  set -- 'com.adong.adchat.SharedUiInteractionTest#builtinRegexProseRendersAndSurvivesUpdates,com.adong.adchat.SharedUiInteractionTest#tavernMacrosCompileAndExpandOnAndroid,com.adong.adchat.SharedUiInteractionTest#htmlPreviewWaitsForCompletionRunsOfflineAndOpensFullscreen'
fi

if [[ $# -eq 0 && ( "${GITHUB_REF:-}" == "refs/heads/feature/skills-runtime" || "${GITHUB_REF:-}" == "refs/heads/feature/tavern-presets" ) ]]; then
  set -- com.adong.adchat.SharedUiInteractionTest
fi

# Resolve once. Gradle and adb must both target the selected device and the
# isolated preview package, even when a release is already installed.
serial=$(adb get-serialno) || exit 1
if [[ -z "$serial" || "$serial" == unknown || "${ANDROID_SERIAL:-$serial}" != "$serial" ]]; then
  echo "Select a test device with ANDROID_SERIAL." >&2
  exit 1
fi
preview_adb() { adb -s "$serial" "$@"; }
is_emulator=$(preview_adb shell getprop ro.kernel.qemu | tr -d '\r') || exit 1
if [[ "$is_emulator" != 1 && "${ANDROID_SERIAL:-}" != "$serial" ]]; then
  echo "For a physical test device, set ANDROID_SERIAL explicitly." >&2
  exit 1
fi
export ANDROID_SERIAL="$serial"
if [[ "$is_emulator" == 1 ]]; then
  dimensions=$(preview_adb shell wm size | tr -d '\r') || exit 1
  old_size=$(printf '%s\n' "$dimensions" | sed -n 's/^Override size: //p')
  old_density=$(preview_adb shell wm density | tr -d '\r' | sed -n 's/^Override density: //p') || exit 1
  old_ime=$(preview_adb shell settings get secure show_ime_with_hard_keyboard | tr -d '\r') || exit 1
  # Oreo's SurfaceFlinger refuses captures larger than the physical display.
  # Scale both pixel dimensions and density to retain the exact 360 x 800 dp layout.
  preview_density=480
  sdk=$(preview_adb shell getprop ro.build.version.sdk | tr -d '\r') || exit 1
  [[ "$sdk" =~ ^[0-9]+$ ]] || exit 1
  if (( sdk < 29 )); then
    physical=$(printf '%s\n' "$dimensions" | sed -n 's/^Physical size: //p')
    [[ "$physical" =~ ^([0-9]+)x([0-9]+)$ ]] || exit 1
    max_width_density=$(( BASH_REMATCH[1] * 4 / 9 ))
    max_height_density=$(( BASH_REMATCH[2] / 5 ))
    if (( max_width_density < preview_density )); then preview_density=$max_width_density; fi
    if (( max_height_density < preview_density )); then preview_density=$max_height_density; fi
    preview_density=$(( preview_density / 4 * 4 ))
    (( preview_density >= 72 )) || exit 1
  fi
  preview_size="$(( preview_density * 9 / 4 ))x$(( preview_density * 5 ))"
  restore_preview_display() {
    preview_adb shell wm size "${old_size:-reset}"
    preview_adb shell wm density "${old_density:-reset}"
    if [[ "$old_ime" == null || -z "$old_ime" ]]; then
      preview_adb shell settings delete secure show_ime_with_hard_keyboard
    else
      preview_adb shell settings put secure show_ime_with_hard_keyboard "$old_ime"
    fi
  }
  trap restore_preview_display EXIT
  # A cold emulator launcher can steal focus during IME assertions.
  if [[ "${GITHUB_ACTIONS:-}" == true ]]; then
    preview_adb shell am force-stop com.google.android.apps.nexuslauncher
  fi
  preview_adb shell wm size "$preview_size" || exit 1
  preview_adb shell wm density "$preview_density" || exit 1
  preview_adb shell settings put secure show_ime_with_hard_keyboard 1 || exit 1
fi
# Keep the test-only package. Uninstalling it also removes private screenshots
# before adb can collect them, including all smoke-test captures on Oreo.
preview_args=(--no-daemon -PasterPreview=true -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true connectedDebugAndroidTest)
if [[ -n "${1:-}" ]]; then
  preview_args+=("-Pandroid.testInstrumentationRunnerArguments.class=$1")
fi
./gradlew "${preview_args[@]}"
test_result=$?
if [[ $test_result -ne 0 ]]; then
  python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
for report in Path('app/build/outputs/androidTest-results').rglob('*.xml'):
    try:
        for failure in ET.parse(report).getroot().iter('failure'):
            print(failure.get('message', ''), failure.text or '')
    except ET.ParseError:
        pass
PY
fi
mkdir -p ui-preview
for folder in /sdcard/Android/data/com.adong.adchat.preview/files/ui-preview /sdcard/Download/aster-ui-preview; do
  if preview_adb shell test -d "$folder"; then
    preview_adb pull "$folder" ui-preview || test_result=1
  fi
done
exit "$test_result"
