#!/bin/sh
# Optional Android-only test of the actual Kotlin GLES API, without installation or ADB.
set -eu
cd -- "$(dirname -- "$0")/.."
stereo_apk=${1:-sample/build/outputs/apk/debug/sample-debug.apk}
case "$stereo_apk" in /*) ;; *) stereo_apk="$PWD/$stereo_apk" ;; esac
stereo_runtime=${INFINIFX_APP_PROCESS:-/system/bin/app_process}
if [ ! -f "$stereo_apk" ] || [ ! -x "$stereo_runtime" ]; then
    echo 'Build the debug sample and run this test on Android with app_process available.' >&2
    exit 2
fi
# Android rejects writable DEX containers. Use a disposable read-only copy, keeping
# the Gradle output writable for subsequent builds.
mkdir -p build/stereo
stereo_run=$(mktemp -d "$PWD/build/stereo/android-run-XXXXXX")
trap 'rm -f "$stereo_run/sample.apk"; rmdir "$stereo_run"' EXIT HUP INT TERM
cp "$stereo_apk" "$stereo_run/sample.apk"
chmod 400 "$stereo_run/sample.apk"
env CLASSPATH="$stereo_run/sample.apk" "$stereo_runtime" /system/bin org.infiniforge.fx.sample.StereoGpuSelfTest
