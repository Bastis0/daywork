package de.daywork.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.daywork.app.format.Format
import de.daywork.app.platform.FilePort
import de.daywork.core.importer.Csv
import de.daywork.core.importer.CsvException
import de.daywork.core.importer.CsvProblem
import de.daywork.core.importer.CsvTable
import de.daywork.core.importer.Decision
import de.daywork.core.importer.ImportMapping
import de.daywork.core.importer.ImportMappings
import de.daywork.core.importer.ImportPlan
import de.daywork.core.importer.Outcome
import de.daywork.core.model.EntityId
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ImportStep { FILES, MAPPING, PREVIEW, RESULT }

enum class ImportErrorKind { EMPTY, TOO_LARGE, UNCLOSED_QUOTE, HEADER_DIFFERS, READ_FAILED }

data class ImportError(val file: String, val kind: ImportErrorKind)

/**
 * State of the import dialog. Lives in [AppState] so that rotating the device or the system file dialog does not lose
 * decisions. Public functions are called from the UI thread; results of background work of an earlier import
 * ([generation]) are dropped.
 */
class ImportController(private val state: AppState, private val scope: CoroutineScope) {
    var open by mutableStateOf(false)
        private set
    var step by mutableStateOf(ImportStep.FILES)
        private set
    var error by mutableStateOf<ImportError?>(null)
        private set
    /** Picking, planning or writing. */
    var busy by mutableStateOf(false)
        private set
    var fileNames by mutableStateOf<List<String>>(emptyList())
        private set
    /** All rows under the common header, for the mapping step. */
    var table by mutableStateOf<CsvTable?>(null)
        private set
    var mapping by mutableStateOf<ImportMapping?>(null)
        private set
    var decisions by mutableStateOf<Map<EntityId, Decision>>(emptyMap())
        private set
    var plan by mutableStateOf<ImportPlan?>(null)
        private set
    /** Rows that need a decision because the data changed since the preview; null otherwise. */
    var changed by mutableStateOf<Int?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    var imported by mutableStateOf<Int?>(null)
        private set

    /** The import is being written: nothing can be changed or closed until it is done. */
    var writing by mutableStateOf(false)
        private set

    private var planJob: Job? = null
    private var generation = 0

    /** Closing would lose the user's work. */
    val unsaved: Boolean get() = step == ImportStep.MAPPING || step == ImportStep.PREVIEW

    fun start() {
        reset()
        open = true
    }

    fun close() {
        if (writing) return
        open = false
        reset()
    }

    private fun reset() {
        generation++
        planJob?.cancel()
        step = ImportStep.FILES
        error = null; busy = false; fileNames = emptyList(); table = null; mapping = null; decisions = emptyMap(); plan = null
        changed = null; failed = false; imported = null
    }

    fun pick(files: FilePort) {
        if (busy) return
        busy = true
        error = null
        val mine = generation
        scope.launch {
            try {
                val picked = files.openCsv()
                if (picked.isEmpty() || mine != generation) return@launch
                val tables = withContext(Dispatchers.Default) { picked.map { it.name to Csv.read(it.name, it.bytes) } }
                if (mine != generation) return@launch
                val header = tables.first().second.header
                tables.firstOrNull { it.second.header != header }?.let {
                    error = ImportError(it.first, ImportErrorKind.HEADER_DIFFERS)
                    return@launch
                }
                val all = CsvTable(header, tables.flatMap { it.second.rows })
                val m = ImportMappings.detect(all, state.ui.value.zone.id, Format.absenceKindNames)
                fileNames = tables.map { it.first }
                table = all
                mapping = m
                if (ImportMappings.isToggl(header) && m.isComplete()) toPreview() else step = ImportStep.MAPPING
            } catch (e: CancellationException) {
                throw e
            } catch (e: CsvException) {
                if (mine == generation) error = ImportError(e.file, when (e.problem) {
                    CsvProblem.EMPTY -> ImportErrorKind.EMPTY
                    CsvProblem.TOO_LARGE -> ImportErrorKind.TOO_LARGE
                    CsvProblem.UNCLOSED_QUOTE -> ImportErrorKind.UNCLOSED_QUOTE
                })
            } catch (e: Exception) {
                if (mine == generation) error = ImportError("", ImportErrorKind.READ_FAILED)
            } finally {
                if (mine == generation && planJob?.isActive != true) busy = false
            }
        }
    }

    /** Decisions were made on times as they were read; another reading drops them. */
    fun map(m: ImportMapping) {
        val old = mapping
        if (old != null && (old.columns != m.columns || old.dateOrder != m.dateOrder || old.zoneId != m.zoneId)) decisions = emptyMap()
        mapping = m
    }

    fun toMapping() { if (!writing) step = ImportStep.MAPPING }

    fun toPreview() {
        step = ImportStep.PREVIEW
        replan()
    }

    /** null takes a decision back. */
    fun decide(key: EntityId, d: Decision?) {
        if (writing) return
        decisions = if (d == null) decisions - key else decisions + (key to d)
        replan()
    }

    fun skipAllOpen() {
        if (writing) return
        val open = plan?.items.orEmpty().filter { it.outcome == Outcome.OPEN }
        decisions = decisions + open.associate { it.key to Decision.Skip }
        replan()
    }

    private fun replan() {
        val t = table ?: return
        val m = mapping ?: return
        val d = decisions
        changed = null
        failed = false
        busy = true
        planJob?.cancel()
        val mine = generation
        planJob = scope.launch {
            val p = state.planImport(listOf(t), m, d)
            if (mine == generation && d === decisions) {
                plan = p
                busy = false
            }
        }
    }

    fun run() {
        val t = table ?: return
        val m = mapping ?: return
        if (busy || plan?.open != 0) return
        busy = true
        writing = true
        failed = false
        val d = decisions
        scope.launch {
            try {
                when (val r = state.importCsv(listOf(t), m, d)) {
                    is ImportResult.Done -> { imported = r.imported; step = ImportStep.RESULT }
                    is ImportResult.Changed -> { plan = state.planImport(listOf(t), m, d); changed = r.open }
                    ImportResult.Failed -> failed = true
                }
            } finally {
                writing = false
                busy = false
            }
        }
    }
}
