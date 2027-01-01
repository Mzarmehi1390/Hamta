#!/usr/bin/env bash
# Build golib.aar from the Go source in ./golib.
# Requires Go 1.26+, Android SDK/NDK, gomobile.
set -euo pipefail
cd "$(dirname "$0")/../golib"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/27.0.12077973}"
go mod tidy
gomobile bind -target android/arm64 -androidapi 24 -o ../app/libs/golib.aar -javapkg "" ./golib
echo "Built ../app/libs/golib.aar"
