package de.daywork.app.platform

class PickedFile(val name: String, val bytes: ByteArray)

enum class SaveResult { SAVED, CANCELLED, FAILED }

/** System file dialogs. */
interface FilePort {
    /** One or more CSV files; empty if cancelled. Throws if a file cannot be read. */
    suspend fun openCsv(): List<PickedFile>

    /** Asks where to save; [name] is a suggestion. */
    suspend fun save(name: String, mime: String, bytes: ByteArray): SaveResult
}
