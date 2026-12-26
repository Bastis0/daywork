# DayWork – Versionsgeschichte

Neueste Version oben. Jede Version gibt es für Android (Handy und Tablet), Linux (AppImage) und Windows (portabel).

---

## 1.5.0 – 26. Dezember 2026

**Freie Software**
- DayWork ist jetzt freie Software unter der GNU AGPL 3 (vorher „frei für private Nutzung“); der Quelltext liegt auf GitHub:
  https://github.com/Bastis0/daywork
- Einstellungen → Über nennt Urheber, Lizenz und den Link zum Quelltext

**Updates aus der App**
- DayWork sucht beim Start und einmal am Tag nach einer neuen Version (abschaltbar unter Einstellungen → Über)
- Linux und Windows spielen das Update auf Wunsch selbst ein und starten neu; die Daten bleiben unberührt
- Android zeigt die neue Version mit Link zur APK
- Nur vom Entwickler signierte Updates werden angenommen

**Verschlüsselte Synchronisation**
- Auf Wunsch liegen die Dateien auf dem Sync-Ziel verschlüsselt (eigenes Sync-Passwort für alle Geräte, unter Einstellungen → Synchronisation)
- Die Daten auf den Geräten selbst sind nicht verschlüsselt; Dateinamen und -größen bleiben auf dem Sync-Ziel sichtbar
- Vorher alle Geräte aktualisieren: Ältere Versionen (1.4.x) können die verschlüsselten Daten nicht lesen
- Ausschalten muss auf jedem anderen Gerät bestätigt werden

**CSV mit Passwort**
- Der CSV-Export lässt sich als verschlüsseltes ZIP speichern (Passwort ohne Umlaute und Akzente; zum Öffnen z. B. 7-Zip)

## 1.4.2 – 2. Dezember 2026

**Lizenz**
- DayWork ist frei für private Nutzung; der Lizenztext liegt jedem Paket bei (`LICENSE.txt`)
- Alle eingebauten Komponenten Dritter mit Version und Lizenz in `THIRD-PARTY-NOTICES.txt`
- In der App unter Einstellungen → Über: „Lizenz“ und „Drittanbieter-Hinweise“

## 1.4.1 – 28. November 2026

**Aufgeräumt und einfacher**
- „Erfassen“ statt „Nachtragen“: ein Menü für Arbeitszeit, Fokuszeit und Abwesenheiten
- Beim Erfassen von Fokuszeit erscheinen die Aufgaben des gewählten Tages, nach Thema sortiert, und lassen sich mit einem Klick
  übernehmen
- „Planen“ zeigt immer die ganze Woche von Montag bis Sonntag, die Pfeile blättern wochenweise; auch schmale Spalten bleiben
  lesbar
- Cockpit neu sortiert in Überblick, Zeit und Aufgaben, ohne doppelte Einträge
- Das Design „Tagesband“ heißt jetzt **River**; am Handy startet der Knopf in der Mitte die Arbeit und fragt nach Büro oder
  Homeoffice
- „Jetzt und als Nächstes“ zeigt Wochentag und Datum, z. B. „Fr 4.12. 08:30“

**Rückblick und Sync**
- Stunden stehen direkt über den Balken im Rückblick
- Wochenrückblick der Themen: pro Aufgabe geplante gegenüber tatsächlich erfasster Zeit
- Ein Klick auf „Synchronisiert“ gleicht sofort ab

**Handbuch**
- Das Handbuch ist jetzt in der App eingebaut (⋯ → Handbuch) und liegt unter Windows als HTML-Datei bei

## 1.4.0 – 28. November 2026

**Drei Designs zur Wahl**
- Neue Einstellung „Design“: **Klassisch** (wie bisher), **River** (der Tag als waagrechter Verlauf mit „Jetzt und als
  Nächstes“) und **Cockpit** (Dashboard mit Tagesring, Wochenbalken, Fokus, Monat und Abwesenheiten)
- Jedes Design auch am Handy, mit eigener unterer Leiste

**Rückblick**
- Neue Jahresübersicht: zwölf Monate auf einen Blick, grün erreicht, rot verfehlt

## 1.3.0 – 27. November 2026

**Neuer Look**
- Neue Farben: hell in Creme und Tannengrün, dunkel in Anthrazit und Graugrün
- Stil wählbar: „Weich“ mit runden Karten oder „Ruhig“, schlicht und mit Serifenschrift
- Neues grünes App-Symbol
- Kacheln für Woche und Monat auf der Arbeitszeit-Karte: Ist, Soll und Stand bis heute
- Menü „Nachtragen“ für Arbeitszeit und Abwesenheiten an einem Ort

## 1.2.0 – 26. November 2026

**Google Drive**
- Abgleich über Google Drive als weiteres Sync-Ziel; DayWork sieht dort nur seine eigenen Dateien
- Anmeldung direkt aus den Einstellungen, auf dem Desktop über den Browser

## 1.1.1 – 26. November 2026

**Erinnerungen und Fokus**
- Erinnerungen wecken das Handy und erscheinen auch auf dem Sperrbildschirm
- „Fokus starten“ direkt aus der Erinnerung, am Handy wie am Desktop
- Neues Handy-Widget „DayWork Fokus“: die Aufgaben des Tages mit Start, Pause und Stopp

## 1.1.0 – 25. November 2026

**Mehr Freiheit beim Sync**
- Sync-Ziel als Auswahl, mit Übernahme der Daten beim Wechsel; am alten Ziel wird nichts gelöscht
- Neu: Abgleich über eine SMB-Freigabe im Heimnetz (z. B. NAS)

**Aufgaben**
- Aufgaben mit Uhrzeit und Erinnerung (10, 15 oder 30 Minuten oder 1 Stunde vorher)
- Aufgaben ordnen nach Thema, Projekt oder Mission – die Bezeichnung ist wählbar; erfasste Zeit heißt „Fokuszeit“
- „Arbeit nachtragen“ direkt auf der Arbeitszeit-Karte

**Kleinigkeiten**
- „Nicht stören“ während eines Fokus: unter Linux (KDE Plasma) automatisch, unter Windows per Glocken-Knopf
- Das Handy-Widget füllt seinen Platz besser aus

## 1.0.1 – 24. November 2026

- Linux: Zugangsdaten werden pro Datenordner getrennt gespeichert

## 1.0.0 – 24. November 2026

**Die erste Version**
- Arbeitszeit mit Start und Stopp, Ort (Büro, Homeoffice), Ist und Soll pro Tag, Woche und Monat
- Soll-Regeln mit „gilt ab“, Feiertage (NRW) automatisch
- Urlaub, Krankheit, Kind krank und Überstunden-Ausgleich
- Korrekturen mit Verlauf, nichts wird stillschweigend überschrieben
- Themen und Aufgaben mit Wiederholungen, Wochenplan, Kalender, Fokus-Timer und Mini-Fenster am Desktop
- Rückblick auf Arbeitszeit und Fokuszeit
- Tastenkürzel und Befehlssuche am Desktop
- Abgleich über Nextcloud bzw. WebDAV, offline-fähig, Konflikte werden angezeigt
- Übernahme alter Daten per CSV (z. B. aus Toggl Track), Export als CSV und PDF
- Deutsch, Englisch und Tschechisch
- Android mit Widget und Benachrichtigung, Linux als AppImage, Windows portabel ohne Installation
