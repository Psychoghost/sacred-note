#!/usr/bin/env bash
# Release build for Sacred Note. Password lives in signing/signing-pass.txt.
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="$HOME/tools/jdk21"
export ANDROID_HOME="$HOME/tools/android-sdk"
export STORE_PASSWORD="$(cat signing/signing-pass.txt)"
export KEY_PASSWORD="$STORE_PASSWORD"
./gradlew assembleRelease --no-daemon -q
echo "APK: app/build/outputs/apk/release/app-release.apk"