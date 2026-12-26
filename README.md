# DayWork

Arbeitszeit erfassen, den Tag nach Themen planen und alles auf Android (Handy, Tablet), Linux und Windows gleich halten.
*Track your working time, plan your day by topic and keep it in step on Android, Linux and Windows.*

![DayWork im Design Cockpit](docs/website/screenshots/desktop-2-cockpit-dunkel.png)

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

> **Achtung, Google Drive:** Die Google-Anbindung der fertigen Pakete ist **nicht** im Repo. Wer selbst baut und Google Drive
> nutzen will, muss sie selbst einrichten (eigenes Google-Cloud-Projekt mit OAuth-Clients für Desktop und Android), siehe
> [AGENTS.md](AGENTS.md#google-drive-im-eigenbau). Nextcloud/WebDAV und SMB gehen ohne Weiteres.
> *Google Drive does not work in self-built versions until you register your own OAuth clients.*

Wer selbst baut, stellt außerdem die Update-Adresse um, sonst bietet der Eigenbau die offiziellen Versionen an.
Projektanleitung zum Weiterarbeiten (für Menschen und KI): [AGENTS.md](AGENTS.md).

## Entstehung und Haftung

DayWork wurde mit Unterstützung von KI (Claude von Anthropic) programmiert und geprüft. Idee, Anforderungen und Entscheidungen
stammen von Bastian Mertinkat, der Code entstand mit der KI. Ich bin kein Programmierer und übernehme keine Haftung für Fehler
oder Datenverlust.

*DayWork was developed with the help of AI (Claude by Anthropic). No warranty.*

## Lizenz

Freie Software unter der **GNU AGPL 3** (`AGPL-3.0-only`) mit einer Ausnahme für die Google-Play-Dienste, siehe [`LICENSE.txt`](LICENSE.txt).
Komponenten Dritter: [`THIRD-PARTY-NOTICES.txt`](THIRD-PARTY-NOTICES.txt). © 2026 Bastian Mertinkat
