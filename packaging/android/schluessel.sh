#!/usr/bin/env bash
# Creates the signing key of the Android app, once. keytool asks for the password; it is stored nowhere.
set -euo pipefail
ks="${DAYWORK_KEYSTORE:-$HOME/.local/share/daywork-signing/daywork.p12}"
keytool="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk}/bin/keytool"
if [ -e "$ks" ]; then
  echo "Es gibt schon einen Schluessel: $ks (wird nicht ueberschrieben)." >&2
  exit 1
fi
umask 077
mkdir -p "$(dirname "$ks")"
echo "Bitte ein Passwort festlegen (mindestens 6 Zeichen, zweimal eingeben, die Eingabe bleibt unsichtbar)."
# Written next to the target first: a cancelled run leaves no half key under the real name.
tmp="$ks.neu"
rm -f "$tmp"
trap 'rm -f "$tmp"' EXIT
"$keytool" -genkeypair -storetype PKCS12 -keystore "$tmp" -alias daywork -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=DayWork"
mv -n "$tmp" "$ks"
echo
echo "Fertig: $ks"
echo "Jetzt diese Datei UND das Passwort an einem zweiten Ort sichern (z. B. Passwortmanager)."
echo "Ohne beides nimmt Android spaeter keine Updates mehr an."
