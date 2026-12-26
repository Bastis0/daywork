#!/usr/bin/env bash
# Builds the signed APK. apksigner asks for the key's password; it is stored nowhere.
set -euo pipefail
cd "$(dirname "$0")/../.."
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk}"
export PATH="$JAVA_HOME/bin:$PATH"
ks="${DAYWORK_KEYSTORE:-$HOME/.local/share/daywork-signing/daywork.p12}"
sdk="${ANDROID_HOME:-$HOME/Android/Sdk}"
if [ ! -f "$ks" ]; then
  echo "Es gibt noch keinen Schluessel. Zuerst packaging/android/schluessel.sh ausfuehren." >&2
  exit 1
fi
tools="$(find "$sdk/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)"
version="$(sed -n 's/^daywork = "\(.*\)"/\1/p' gradle/libs.versions.toml)"
./gradlew -q :androidApp:assembleRelease
out="androidApp/build/outputs/DayWork-$version.apk"
tmp="$out.neu"
trap 'rm -f "$tmp" "$tmp.idsig"' EXIT
"$tools/zipalign" -f -P 16 4 androidApp/build/outputs/apk/release/androidApp-release-unsigned.apk "$tmp"
"$tools/apksigner" sign --v4-signing-enabled false --ks "$ks" --ks-key-alias daywork "$@" "$tmp"
"$tools/apksigner" verify "$tmp"
mv -f "$tmp" "$out"
echo "Fertig: $PWD/$out"
