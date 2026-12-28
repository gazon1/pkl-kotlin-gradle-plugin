#!/usr/bin/env bash
set -euo pipefail

version=${1:-}
if [[ $# != 1 || "$version" == *SNAPSHOT* ]] ||
   [[ ! "$version" =~ ^([[:xdigit:]]{40}|v?[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?)$ ]]; then
    echo "Usage: $0 <immutable SemVer tag or full Git commit SHA>" >&2
    exit 2
fi

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [[ -z "$sdk" || ! -f "$sdk/platforms/android-36/android.jar" || ! -d "$sdk/build-tools/36.0.0" ]]; then
    echo "Set ANDROID_HOME to an Android SDK with platforms;android-36 and build-tools;36.0.0 installed." >&2
    exit 2
fi
export PKL_JITPACK_CONSUMER_ID=

repo=$(cd "$(dirname "$0")/.." && pwd)
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
mkdir -p "$temp/consumer"
cp "$repo/samples/jitpack-consumer/"*.gradle.kts "$temp/consumer/"
cp -R "$repo/samples/jitpack-consumer/config" "$repo/samples/jitpack-consumer/src" "$temp/consumer/"

run_consumer() {
    "$repo/gradlew" --project-dir "$temp/consumer" --gradle-user-home "$temp/gradle" \
        --no-daemon --build-cache --configuration-cache --console=plain \
        -Dorg.gradle.internal.http.connectionTimeout=300000 \
        -Dorg.gradle.internal.http.socketTimeout=300000 \
        -PjitpackVersion="$version" "$@"
}

run_consumer --refresh-dependencies compileAndroidMain | tee "$temp/android.log"
grep -Fxq '> Task :compileAndroidMain' "$temp/android.log"
test -f "$temp/consumer/build/generated/pkl/appConfig/AppConfig.json"
test ! -e "$temp/consumer/build/generated/pkl/desktopConfig"

run_consumer verifyConsumer | tee "$temp/first.log"
grep -Fxq '> Task :compileKotlinJvm' "$temp/first.log"
grep -Fxq 'generated-config-ok' "$temp/first.log"

run_consumer verifyConsumer | tee "$temp/repeat.log"
grep -Fxq 'Configuration cache entry reused.' "$temp/repeat.log"
grep -Fxq '> Task :generateAppConfig UP-TO-DATE' "$temp/repeat.log"
grep -Fxq '> Task :generateDesktopConfig UP-TO-DATE' "$temp/repeat.log"

run_consumer clean
run_consumer verifyConsumer | tee "$temp/restored.log"
grep -Fxq '> Task :buildAppConfigPklBundle FROM-CACHE' "$temp/restored.log"
grep -Fxq '> Task :buildDesktopConfigPklBundle FROM-CACHE' "$temp/restored.log"
grep -Fxq 'generated-config-ok' "$temp/restored.log"
