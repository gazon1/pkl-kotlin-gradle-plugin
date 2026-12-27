#!/usr/bin/env bash
set -euo pipefail

version=${1:-}
if [[ $# != 1 || "$version" == *SNAPSHOT* ]] ||
   [[ ! "$version" =~ ^([[:xdigit:]]{40}|v?[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?)$ ]]; then
    echo "Usage: $0 <immutable SemVer tag or full Git commit SHA>" >&2
    exit 2
fi

repo=$(cd "$(dirname "$0")/.." && pwd)
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
mkdir -p "$temp/consumer"
cp "$repo/samples/jitpack-consumer/"*.gradle.kts "$temp/consumer/"
cp -R "$repo/samples/jitpack-consumer/config" "$repo/samples/jitpack-consumer/src" "$temp/consumer/"

"$repo/gradlew" --project-dir "$temp/consumer" --gradle-user-home "$temp/gradle" \
    --no-daemon --no-build-cache --refresh-dependencies --console=plain \
    -Dorg.gradle.internal.http.connectionTimeout=300000 \
    -Dorg.gradle.internal.http.socketTimeout=300000 \
    -PjitpackVersion="$version" clean compileKotlinJvm
