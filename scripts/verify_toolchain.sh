#!/usr/bin/env bash
# Verify Android SDK / NDK / CMake / Gradle versions and APK release asset
# naming are consistent between Gradle, CMake, and the CI workflow.
#
# The CI workflow passes the expected versions through FLIP_* environment
# variables (defined once at workflow top level and reused for installation);
# local runs fall back to the same defaults.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"

expected_compile_sdk="${FLIP_COMPILE_SDK:-35}"
expected_ndk="${FLIP_NDK_VERSION:-28.2.13676358}"
expected_cmake="${FLIP_CMAKE_VERSION:-3.22.1}"
expected_build_tools="${FLIP_BUILD_TOOLS:-35.0.0}"
expected_gradle="${FLIP_GRADLE_VERSION:-8.14.3}"

gradle_file="android/app/build.gradle.kts"
cmake_file="android/app/src/main/cpp/CMakeLists.txt"
wrapper_file="android/gradle/wrapper/gradle-wrapper.properties"
workflow_file=".github/workflows/android-build.yml"

fail() {
  echo "verify_toolchain: ERROR: $*" >&2
  exit 1
}

strip() {
  tr -d ' \t\r"'
}

[ -f "$gradle_file" ] || fail "missing $gradle_file"
[ -f "$cmake_file" ] || fail "missing $cmake_file"

compile_sdk="$(grep -E '^[[:space:]]*compileSdk[[:space:]]*=' "$gradle_file" | head -1 | sed -E 's/.*=//' | strip)"
target_sdk="$(grep -E '^[[:space:]]*targetSdk[[:space:]]*=' "$gradle_file" | head -1 | sed -E 's/.*=//' | strip)"
ndk_version="$(grep -E '^[[:space:]]*ndkVersion[[:space:]]*=' "$gradle_file" | head -1 | sed -E 's/.*=[[:space:]]*"([^"]+)".*/\1/' | strip)"
cmake_min="$(grep -E '^[[:space:]]*cmake_minimum_required\(VERSION[[:space:]]' "$cmake_file" | head -1 | sed -E 's/.*VERSION[[:space:]]+([0-9.]+).*/\1/' | strip)"

[ "$compile_sdk" = "$expected_compile_sdk" ] || fail "compileSdk=$compile_sdk, expected $expected_compile_sdk"
[ "$target_sdk" = "$expected_compile_sdk" ] || fail "targetSdk=$target_sdk, expected $expected_compile_sdk"
[ "$ndk_version" = "$expected_ndk" ] || fail "ndkVersion=$ndk_version, expected $expected_ndk"
[ "$cmake_min" = "$expected_cmake" ] || fail "CMakeLists cmake_minimum_required=$cmake_min, expected $expected_cmake"

if [ -f "$wrapper_file" ]; then
  grep -q "gradle-${expected_gradle}-bin.zip" "$wrapper_file" \
    || fail "Gradle wrapper distribution does not match $expected_gradle in $wrapper_file"
fi

# The workflow must install the exact toolchain declared by Gradle/CMake.
grep -q 'FLIP_NDK_VERSION' "$workflow_file" || fail "$workflow_file does not reference FLIP_NDK_VERSION"
grep -q 'FLIP_CMAKE_VERSION' "$workflow_file" || fail "$workflow_file does not reference FLIP_CMAKE_VERSION"
grep -q 'FLIP_BUILD_TOOLS' "$workflow_file" || fail "$workflow_file does not reference FLIP_BUILD_TOOLS"
grep -q 'FLIP_GRADLE_VERSION' "$workflow_file" || fail "$workflow_file does not reference FLIP_GRADLE_VERSION"

# Release asset naming: Gradle emits flip-native.<versionName>.apk and the
# workflow uploads/publishes that exact pattern.
grep -q 'outputFileName = "flip-native.${vName}.apk"' "$gradle_file" \
  || fail "Gradle APK outputFileName no longer matches flip-native.<versionName>.apk"
grep -q 'android/app/build/outputs/apk/debug/flip-native.\*.apk' "$workflow_file" \
  || fail "$workflow_file does not upload/publish flip-native.<version>.apk"
grep -q 'flip-native.\${VERSION_NAME}.apk' "$workflow_file" \
  || fail "$workflow_file APK verification step does not check flip-native.<versionName>.apk"

echo "OK: toolchain consistent (compileSdk=$compile_sdk, NDK=$ndk_version, CMake=$cmake_min, build-tools=$expected_build_tools, Gradle=$expected_gradle)"
echo "OK: APK release asset naming consistent (flip-native.<versionName>.apk)"
