package de.daywork.core

import de.daywork.core.importer.Csv
import de.daywork.core.importer.ImportMappings
import de.daywork.core.importer.ImportPlanner
import de.daywork.core.importer.Outcome
import de.daywork.core.projection.Projection
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock

/**
 * Local check of the import against real CSV files: DAYWORK_IMPORT_CSV=<folder>. Reads only, writes nothing, prints
 * counts and hours per year, no entries.
 */
class ImportInterfaceCheck {
    @Test
    fun realFilesArePlannedCompletely() {
        val files = System.getenv("DAYWORK_IMPORT_CSV")?.let { File(it) }?.listFiles { f -> f.name.startsWith("Toggl_time_entries") && f.extension == "csv" }
            ?.sortedBy { it.name } ?: return
        val tables = files.map { Csv.read(it.name, it.readBytes()) }
        val m = ImportMappings.detect(tables.first(), "Europe/Berlin")
        assertTrue(m.isComplete())
        val p = ImportPlanner.plan(tables, m, emptyMap(), Projection.EMPTY, Clock.System.now())
        println("CHECK files ${files.size}, rows ${tables.map { it.rows.size }}, outcomes ${Outcome.entries.associateWith { p.count(it) }}")
        println("CHECK issues ${p.items.flatMap { it.issues }.groupingBy { it }.eachCount()}")
        p.sums().forEach { println("CHECK $it") }
        assertEquals(tables.sumOf { it.rows.size }, p.items.size)
    }
}
