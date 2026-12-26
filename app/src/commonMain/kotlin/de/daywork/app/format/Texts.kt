package de.daywork.app.format

import de.daywork.core.model.Place

/** Texts needed outside composables (status, notification, tray, secret stores), by [Format.language]. */
object Texts {
    private fun pick(de: String, en: String, cs: String, bar: String = de) = when (Format.language) {
        Language.DE -> de
        Language.EN -> en
        Language.CS -> cs
        Language.BAR -> bar
    }

    val today get() = pick("Heute", "Today", "Dnes", "Heit")
    val week get() = pick("Woche", "Week", "Týden", "Wochn")
    val work get() = pick("Arbeit", "Work", "Práce", "Arwat")
    val workStopped get() = pick("Arbeitszeit gestoppt", "Work time stopped", "Pracovní doba zastavena", "D Arwat steht")
    val workRunning get() = pick("Arbeit läuft", "Work is running", "Práce běží", "D Arwat lafft")

    /** Shown by the system as the reason for "do not disturb". */
    val workFocused get() = pick("DayWork: Fokuszeit läuft", "DayWork: focus time is running", "DayWork: běží čas soustředění")

    fun start(p: Place) = "▶ " + Format.place(p)
    val stop get() = "■ " + pick("Stopp", "Stop", "Stop", "Afhäian")
    // Focus widget (Android)
    val focusTitle get() = pick("Fokus heute", "Focus today", "Soustředění dnes")
    val focusOther get() = pick("Sonstiges", "Other", "Ostatní")
    val focusPause get() = "❚❚ " + pick("Pausieren", "Pause", "Pozastavit")
    val focusResume get() = "▶ " + pick("Fortsetzen", "Resume", "Pokračovat")
    val focusPaused get() = pick("pausiert", "paused", "pozastaveno")
    val focusEmpty get() = pick("Heute ist nichts offen.", "Nothing open today.", "Dnes není nic otevřené.")
    fun focusStart(title: String) = pick("Fokus starten: ", "Start focus: ", "Spustit soustředění: ") + title
    val focusStopDesc get() = pick("Fokuszeit stoppen", "Stop the focus time", "Zastavit čas soustředění")

    // Page in the browser after "Mit Google anmelden" (desktop).
    val googleSignedInPage get() = pick("Angemeldet. Du kannst dieses Fenster schließen und zu DayWork zurückkehren.",
        "Signed in. You can close this window and return to DayWork.", "Přihlášeno. Toto okno můžeš zavřít a vrátit se do DayWork.")
    val googleNotSignedInPage get() = pick("Nicht angemeldet. Du kannst dieses Fenster schließen; in DayWork kannst du es noch einmal versuchen.",
        "Not signed in. You can close this window and try again in DayWork.", "Nepřihlášeno. Toto okno můžeš zavřít a v DayWork to zkusit znovu.")

    val googleUnavailable get() = pick("Google Drive ist auf diesem Gerät nicht verfügbar (siehe Sync-Ziel).",
        "Google Drive is not available on this device (see sync target).", "Google Drive na tomto zařízení není k dispozici (viz cíl synchronizace).")

    val syncNow get() = pick("Jetzt synchronisieren", "Sync now", "Synchronizovat", "Öitz ogleichn")
    val open get() = pick("Öffnen", "Open", "Otevřít", "Afmachn")
    val close get() = pick("Schließen", "Close", "Zavřít", "Zoumachn")
    val quit get() = pick("Beenden", "Quit", "Ukončit", "Assmachn")

    /** Key names as printed on the keyboard. */
    val ctrl get() = pick("Strg", "Ctrl", "Ctrl")
    val space get() = pick("Leer", "Space", "Mezerník")

    val secretToolMissing get() = pick("secret-tool nicht verfügbar", "secret-tool is not available", "secret-tool není k dispozici")
    fun keyringSilent(code: Int?) = pick("Schlüsselbund antwortet nicht", "The keyring does not respond", "Klíčenka neodpovídá") +
        (code?.let { pick(" (Code $it)", " (code $it)", " (kód $it)") } ?: "")
    val passwordNeeded get() = pick("Passwort nötig", "Password needed", "Je potřeba heslo")
    val syncStopped get() = pick("Sync angehalten", "Sync stopped", "Synchronizace zastavena")
    val protectionConfirm get() = pick("Schutz: Bestätigung nötig", "Protection: please confirm", "Ochrana: potvrďte")
    val keyringProtectionLabel get() = pick("DayWork Verschlüsselung", "DayWork encryption", "DayWork šifrování")
    val keyringDamaged get() = pick("Eintrag im Schlüsselbund ist beschädigt", "The keyring entry is damaged", "Záznam v klíčence je poškozený")
    fun keyringSaveFailed(code: Int) = pick("Speichern im Schlüsselbund fehlgeschlagen (Code $code)", "Saving to the keyring failed (code $code)",
        "Uložení do klíčenky selhalo (kód $code)")
    val credentialsUnreadable get() = pick("Gespeicherte Zugangsdaten sind nicht lesbar", "The saved credentials cannot be read",
        "Uložené přihlašovací údaje nelze přečíst")
    val credentialsNewer get() = pick("Das gespeicherte Sync-Ziel kennt diese DayWork-Version nicht. Bitte aktualisieren oder neu einrichten.",
        "This DayWork version does not know the saved sync target. Please update or set it up again.",
        "Tato verze DayWork uložený cíl synchronizace nezná. Aktualizuj ji nebo cíl nastav znovu.")
    val credentialsUnreadableWindows get() = credentialsUnreadable + pick(" (anderes Windows-Konto?)", " (different Windows account?)", " (jiný účet Windows?)")
    val credentialsUnreadableAndroid get() = credentialsUnreadable + pick(" (z. B. nach einer Wiederherstellung)", " (e.g. after a restore)",
        " (např. po obnovení zálohy)")
    val credentialsNotSaved get() = pick("Zugangsdaten konnten nicht gespeichert werden", "The credentials could not be saved",
        "Přihlašovací údaje se nepodařilo uložit")
    val credentialsNotEncrypted get() = pick("Zugangsdaten konnten nicht verschlüsselt werden", "The credentials could not be encrypted",
        "Přihlašovací údaje se nepodařilo zašifrovat")
}
