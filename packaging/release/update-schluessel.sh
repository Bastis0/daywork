#!/usr/bin/env bash
# Creates the Ed25519 key that signs DayWork updates (latest.json), once.
# Private key: ~/.local/share/daywork-update-key/update-key.pem (password protected, never in the repo).
# Public key:  packaging/release/update-public-key.txt (Base64 of the 32 raw bytes, committed; built into the app).
set -euo pipefail
cd "$(dirname "$0")"
key="${DAYWORK_UPDATE_KEY:-$HOME/.local/share/daywork-update-key/update-key.pem}"
pub="${DAYWORK_UPDATE_PUB:-$PWD/update-public-key.txt}"
if [ -e "$key" ]; then
  echo "Es gibt schon einen Update-Schluessel: $key (wird nicht ueberschrieben)." >&2
  exit 1
fi
umask 077
mkdir -p "$(dirname "$key")"
# The password is asked once and handed to openssl through the environment (never written anywhere).
# Automated tests set DAYWORK_UPDATE_KEY_PASS themselves.
if [ -z "${DAYWORK_UPDATE_KEY_PASS:-}" ]; then
  while true; do
    read -rsp "Neues Passwort fuer den Update-Schluessel (mindestens 8 Zeichen, unsichtbar): " p1; echo
    read -rsp "Passwort wiederholen: " p2; echo
    if [ "$p1" != "$p2" ]; then echo "Die beiden Eingaben sind verschieden, bitte noch einmal."; continue; fi
    if [ "${#p1}" -lt 8 ]; then echo "Zu kurz, bitte mindestens 8 Zeichen."; continue; fi
    break
  done
  DAYWORK_UPDATE_KEY_PASS="$p1"; unset p1 p2
fi
export DAYWORK_UPDATE_KEY_PASS
tmp="$key.neu"
rm -f "$tmp"
trap 'rm -f "$tmp"' EXIT
openssl genpkey -algorithm ed25519 -aes256 -pass env:DAYWORK_UPDATE_KEY_PASS -out "$tmp"
raw=$(openssl pkey -in "$tmp" -passin env:DAYWORK_UPDATE_KEY_PASS -pubout -outform DER | tail -c 32 | base64 -w0)
[ "$(printf '%s' "$raw" | base64 -d | wc -c)" -eq 32 ] || { echo "Oeffentlicher Schluessel unerwartet, abgebrochen." >&2; exit 1; }
mv -n "$tmp" "$key"
chmod 600 "$key"
printf '%s\n' "$raw" > "$pub"
echo
echo "Fertig."
echo "  Privater Schluessel: $key"
echo "  Oeffentlicher Schluessel: $pub (bitte Claude Bescheid geben, er committet ihn)"
echo "Jetzt die Datei $key UND das Passwort an einem zweiten Ort sichern (z. B. Passwortmanager)."
echo "Ohne beides nehmen installierte DayWork-Versionen keine automatischen Updates mehr an."
