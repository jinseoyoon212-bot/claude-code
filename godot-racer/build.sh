#!/usr/bin/env bash
# Rebuilds RealRacer.exe (Windows) and RealRacer.apk (Android) with Godot 4.7.1.
# Needs: Godot 4.7.1 editor + export templates, Android SDK (build-tools 35), JDK 17+.
# Release signing key for Android: set GODOT_ANDROID_KEYSTORE_RELEASE_PATH / _USER / _PASSWORD.
set -euo pipefail
GODOT="${GODOT:-godot}"
cd "$(dirname "$0")"
mkdir -p ../build
"$GODOT" --headless --import
"$GODOT" --headless --export-release "Windows Desktop" ../build/RealRacer.exe
"$GODOT" --headless --export-release "Android" ../build/RealRacer.apk
echo "Done: ../build/RealRacer.exe and ../build/RealRacer.apk"
