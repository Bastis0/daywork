# DayWork

Arbeitszeit erfassen, den Tag nach Themen planen und alles auf Android (Handy, Tablet), Linux und Windows gleich halten.
*Track your working time, plan your day by topic and keep it in step on Android, Linux and Windows.*

![DayWork](docs/website/screenshots/desktop-1-klassisch-heute.png)

## Funktionen

- Arbeitszeit mit Ist und Soll je Tag, Woche und Monat, Urlaub und Krankheit, Berichte als CSV und PDF
- Themen, Aufgaben, Wiederholungen, Wochenplan, Kalender und Fokuszeit
- Synchronisation über ein eigenes Ziel: Nextcloud/WebDAV, SMB oder Google Drive, auf Wunsch verschlüsselt
- Updates aus der App (signiert), Oberfläche in Deutsch, Englisch und Tschechisch
- Kein Server des Entwicklers, keine Werbung, kein Tracking

Handbuch: [`docs/handbuch`](docs/handbuch/DayWork-Handbuch.html) · Versionen: [`docs/website/versionen.md`](docs/website/versionen.md) ·
[Datenschutz](https://bastis0.github.io/daywork/datenschutz.html)

## Bauen / Building

JDK 17 und das Android-SDK (`ANDROID_HOME` oder `local.properties` mit `sdk.dir=…`), dazu `python3`.

```bash
./gradlew :core:jvmTest :app:jvmTest        # Tests
./gradlew :app:run                          # Desktop-App starten
./gradlew :app:packageLinuxAppImage         # Linux-AppImage
./gradlew :app:packagePortableZip           # Windows, portables ZIP (unter Windows ausführen)
./gradlew :androidApp:assembleDebug         # Android
```

Google Drive braucht eine eigene OAuth-Client-Datei (nicht im Repo); ohne sie wird ohne Google Drive gebaut.

## Lizenz

Freie Software unter der **GNU AGPL 3** (`AGPL-3.0-only`) mit einer Ausnahme für die Google-Play-Dienste, siehe [`LICENSE.txt`](LICENSE.txt).
Komponenten Dritter: [`THIRD-PARTY-NOTICES.txt`](THIRD-PARTY-NOTICES.txt). © 2026 Bastian Mertinkat
