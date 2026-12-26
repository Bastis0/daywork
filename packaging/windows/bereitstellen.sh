#!/usr/bin/env bash
# Puts everything needed to build the Windows app on the exFAT drive (Windows cannot read btrfs).
# One way, committed files only. Usage: packaging/windows/bereitstellen.sh [target]
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
target="${1:-$repo/../daywork-windows}"
jdk_name="OpenJDK17U-jdk_x64_windows_hotspot_17.0.21.1_2.zip"
jdk_url="https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/$jdk_name"
jdk_sha="eafba0944f777abdc74d5aad16049c9b5a1275b6ce99e2939ba9f7f3e6f08c87"

cd "$repo"
if [ -n "$(git status --porcelain)" ]; then
  echo "Es gibt nicht eingecheckte Aenderungen. Bitte erst committen." >&2
  exit 1
fi
if [ ! -d "$(dirname "$target")" ]; then
  echo "Laufwerk nicht eingehaengt? $(dirname "$target") fehlt." >&2
  exit 1
fi
mkdir -p "$target/fertig" "$target/werkzeuge"

# Source: exactly the committed files; Gradle's own folders on the drive stay (faster next build).
stage="$(mktemp -d)"
trap 'rm -rf "$stage"' EXIT
mkdir "$stage/quelle"
git archive HEAD | tar -x -C "$stage/quelle"
rsync -rt --delete --modify-window=2 --exclude='build/' --exclude='.gradle/' --exclude='.kotlin/' "$stage/quelle/" "$target/quelle/"

# Portable JDK 17, once.
if [ ! -x "$target/werkzeuge/jdk/bin/java.exe" ] && [ ! -f "$target/werkzeuge/jdk/bin/java.exe" ]; then
  mkdir "$stage/jdk"
  curl -fL --retry 3 -o "$stage/$jdk_name" "$jdk_url"
  echo "$jdk_sha  $stage/$jdk_name" | sha256sum -c -
  bsdtar -xf "$stage/$jdk_name" -C "$stage/jdk"
  rm -rf "$target/werkzeuge/jdk.neu"
  cp -r "$stage/jdk/"jdk-17* "$target/werkzeuge/jdk.neu"
  rm -rf "$target/werkzeuge/jdk"
  mv "$target/werkzeuge/jdk.neu" "$target/werkzeuge/jdk"
fi

# Google desktop client (plan 9.9): next to "quelle", never in git; without it the Windows build has no Google Drive.
if [ -f "$HOME/.local/share/daywork-google/desktop-client.json" ]; then
  cp "$HOME/.local/share/daywork-google/desktop-client.json" "$target/google-desktop-client.json"
else
  echo "Hinweis: kein Google-Client (~/.local/share/daywork-google/desktop-client.json), Windows-Bau ohne Google Drive." >&2
fi

# Batch and text files for Windows: CRLF.
for f in bauen.bat testen.bat LIESMICH.txt; do sed 's/\r$//; s/$/\r/' "packaging/windows/$f" > "$target/$f"; done
printf 'Stand: %s\r\nCommit: %s\r\nBereitgestellt: %s\r\n' "$(git log -1 --format=%cd --date=format:'%d.%m.%Y %H:%M')" "$(git rev-parse --short HEAD)" "$(date '+%d.%m.%Y %H:%M')" > "$target/STAND.txt"
sync
echo "Bereit: $target"
