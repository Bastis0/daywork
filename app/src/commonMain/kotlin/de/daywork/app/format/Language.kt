package de.daywork.app.format

/** Languages of the app; [tag] is the resource qualifier and BCP 47 language. */
enum class Language(val tag: String) {
    DE("de"), EN("en"), CS("cs"),

    /** Upper Palatine dialect (Tirschenreuth): only chosen by hand; dates, exports and missing texts are German. */
    BAR("bar");

    /**
     * Locale the string resources are looked up with. The dialect is a variety of German (QO is a code free for own
     * use): Compose knows no plural rules for "bar" and would crash on every plural text.
     */
    val localeTag: String get() = if (this == BAR) "de-QO" else tag

    /** Language of exported documents. */
    val documentTag: String get() = if (this == BAR) DE.tag else tag
}

/** The chosen language, or the device's; a device language the app does not know gives English. */
fun resolveLanguage(setting: Language?, deviceTag: String): Language =
    setting ?: deviceTag.substringBefore('-').substringBefore('_').lowercase().let { t -> Language.entries.firstOrNull { it != Language.BAR && it.tag == t } } ?: Language.EN
