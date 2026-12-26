# DayWork: Projektanleitung (für Menschen und KI-Agenten)

Mit dieser Datei soll man ohne weitere Vorkenntnisse am Projekt weiterarbeiten können. KI-Agenten: zuerst ganz lesen.

## Was es ist

Arbeitszeiterfassung (Ist/Soll, Abwesenheiten) und Tagesplanung (Themen, Aufgaben, Fokuszeit) für Android (Handy, Tablet),
Linux (AppImage) und Windows (portabel). Kotlin + Compose Multiplatform. Daten liegen lokal; abgeglichen wird über ein
selbst gewähltes Ziel (Nextcloud/WebDAV, SMB, Google Drive), auf Wunsch verschlüsselt. Kein Server des Entwicklers.

## Aufbau

| Ort | Inhalt |
|---|---|
| `core/src/commonMain` | Ereignisse (`event/`), Befehle (`command/`), Auswertung (`projection/`, `report/`), Speicher (`store/`), Sync (`sync/`), Export/Import. Reines Kotlin |
| `core/src/jvmCommonMain` | JVM und Android: Verschlüsselung (`sync/crypto/`), Updates (`update/`), Google-Anmeldung, AES-ZIP |
| `app/src/commonMain` | Oberfläche (`ui/`), Zustand (`state/AppState.kt`), Einstellungen, Texte (`composeResources/`) |
| `app/src/jvmMain`, `androidMain` | Plattformteile: Dateien, Passwortspeicher (Android-Keystore, DPAPI, Secret Service), Tray, Biometrie |
| `androidApp` | Activity, Widgets, Benachrichtigungen, Hintergrund-Sync (WorkManager) |
| `packaging/` | AppImage, Windows, Android-Signatur, Update-Manifest, Lizenzliste |
| `docs/handbuch` | Benutzerhandbuch, wird in die App eingebaut (einzige Kopie) |

Versionen der Werkzeuge und Bibliotheken: `gradle/libs.versions.toml` (dort auch die App-Version `daywork`;
`versionCode` in `androidApp/build.gradle.kts`).

## Arbeiten

Voraussetzungen: **JDK 17** (neuere Standard-JDKs über `JAVA_HOME` umstellen), Android-SDK (`ANDROID_HOME`), `python3`;
für das AppImage Linux, für das Windows-ZIP Windows.

```bash
./gradlew :core:jvmTest :app:jvmTest        # alle Tests
./gradlew :core:compileAndroidMain          # schneller Android-Übersetzungstest
./gradlew :androidApp:assembleDebug         # Android-App
./gradlew :app:run                          # Desktop; Daten in app/build/dev-data
./gradlew :app:packageLinuxAppImage         # Linux
./gradlew :app:packagePortableZip           # Windows (dort ausführen)
```

Zum Ausprobieren eines gebauten Programms immer einen eigenen Datenordner setzen (`DAYWORK_DATA_DIR=/tmp/daywork-test`),
nie den echten, und ein eigenes Sync-Testziel verwenden.

## Regeln, die nicht verletzt werden dürfen

1. **Arbeitszeitdaten werden nie gelöscht.** Korrekturen sind neue Ereignisse mit Verlauf.
2. **Ereignisse sind die Wahrheit** (`devices/<Gerät>/events/<Tag>.jsonl`), alles andere wird daraus berechnet. Ein Gerät
   schreibt nur seine eigenen Ereignisse. Neue Ereignisarten nur mit höherer Schema-Version (`schemaOf` in `event/Event.kt`).
3. **Sync überschreibt nichts still.** Eine Datei auf dem Ziel wird nur ersetzt, wenn die lokale Kopie nachweislich jede
   vollständige Zeile genau dieser Fassung enthält (ETag-Prüfung).
4. **Verschlüsselung:** Ist der Schutz an, wird nie Klartext hochgeladen. Keine Datei auf dem Ziel kann ein Gerät allein auf
   Klartext umstellen (Ausschalten wird am Gerät bestätigt). Passwörter und Schlüssel nie in Logs, Meldungen oder Dateien.
   Format: `DWENC1`, AES-256-GCM je Datei, Schlüssel per Argon2id, Kenndatei `encryption.json`.
5. **Texte in drei Sprachen:** `values` (Deutsch), `values-en`, `values-cs`; `values-de-rQO` ist optional. Außerhalb von
   Composables über `format/Texts.kt`.
6. Neue Abhängigkeiten nur mit AGPL-verträglicher Lizenz; danach `packaging/licenses/generate.py` (läuft unter Linux beim Bau).
7. Kleinste vollständige Lösung; nie auf Kosten von Datensicherheit, Fehlerbehandlung oder Barrierefreiheit
   (Ziele ≥ 48 dp, beschriftet).

Vorgehen: Fehler zuerst mit einem Test nachstellen, Oberfläche im Programm bzw. Emulator ansehen, Ergebnisse ehrlich melden.
Code, Bezeichner und Commit-Meldungen auf Englisch.

## Bekannte Grenzen der Verschlüsselung

Lokale Daten sind unverschlüsselt; Dateinamen und -größen bleiben auf dem Ziel sichtbar. Ein Gerät, das den Schutz nie
gesehen hat, vertraut dem ersten Stand. Wer auf das Ziel schreiben kann, kann den Sync anhalten oder eine veraltete
„Ausschalten?“-Frage auslösen. Nach einem Zurücksetzen können Dateien ausgemusterter Geräte dort unlesbar bleiben.

## Eigene Version bauen (Fork)

- **Updates unbedingt umstellen:** Die App fragt `UPDATE_BASE` (`core/.../update/UpdateManifest.kt`, zeigt auf
  `www.mertinkat.de`) und nimmt nur Pakete an, die zum Schlüssel in `packaging/release/update-public-key.txt` passen. Ein
  unveränderter Eigenbau bekommt also die offiziellen Versionen angeboten. Eigene Adresse eintragen und mit
  `packaging/release/update-schluessel.sh` einen eigenen Schlüssel anlegen; `manifest.py` erzeugt `latest.json` samt Signatur.
- **Android-Signatur:** `packaging/android/schluessel.sh`, dann `apk.sh`. Schlüssel und Passwort sichern: Ohne sie lässt sich
  eine installierte App nicht mehr aktualisieren. Schlüssel nie ins Repo.
- **Google Drive** selbst einrichten, siehe unten.

## Google Drive im Eigenbau

Die Google-Anbindung der offiziellen Pakete gehört zum Google-Projekt des Entwicklers und liegt **nicht** im Repo. Wer
selbst baut und Google Drive nutzen will, richtet sie selbst ein:

1. In der Google Cloud Console ein Projekt anlegen und die **Google Drive API** aktivieren.
2. OAuth-Zustimmungsbildschirm einrichten, Berechtigung nur `drive.file`. Im Status „Testen“ eigene Konten als Testnutzer
   eintragen (die Anmeldung läuft dann nach 7 Tagen ab); dauerhaft erst „In Produktion“.
3. **Desktop:** OAuth-Client vom Typ „Desktop-App“, JSON herunterladen und als
   `~/.local/share/daywork-google/desktop-client.json` (Linux) bzw. `google-desktop-client.json` eine Ebene über dem
   Projektordner ablegen, oder mit `-Pdaywork.googleClient=<Pfad>` bauen. Ohne Datei bietet der Desktop Google Drive nicht an.
4. **Android:** OAuth-Client vom Typ „Android“ mit dem Paketnamen (`de.daywork.app`, für eine eigene Verteilung ändern) und
   dem SHA-1 des eigenen Signaturschlüssels (`keytool -list -v -keystore …`; Debug-Bauten haben einen anderen als
   Release-Bauten). Ohne passenden Client schlägt die Anmeldung fehl.

Nextcloud/WebDAV und SMB brauchen nichts davon.
