package de.daywork.app.desktop.quiet

/** FULL: DayWork switches it itself. MANUAL: it can only lead the user there. */
enum class QuietSupport { FULL, MANUAL, NONE }

/** The system's "do not disturb". [on] and [off] may throw. */
interface QuietMode : AutoCloseable {
    val support: QuietSupport
    fun on()
    fun off()
}

object NoQuietMode : QuietMode {
    override val support = QuietSupport.NONE
    override fun on() = Unit
    override fun off() = Unit
    override fun close() = Unit
}

/**
 * Holds notifications back while the mini window is shown and its timer runs; pause, stop, closing the mini window or
 * quitting ends it. A failure is reported once ([onFailure]) and never disturbs the timer.
 */
class QuietController(private val mode: QuietMode, private val onFailure: () -> Unit = {}) {
    private var active = false
    private var failed = false
    private var closed = false

    @Synchronized
    fun update(miniShown: Boolean, running: Boolean, enabled: Boolean) {
        if (closed || mode.support != QuietSupport.FULL) return
        set(miniShown && running && enabled)
    }

    private fun set(want: Boolean) {
        if (want == active) return
        active = want
        try {
            if (want) mode.on() else mode.off()
        } catch (e: Exception) {
            System.err.println("DayWork: do not disturb: ${e::class.simpleName}: ${e.message}")
            if (!failed) onFailure()
            failed = true
        }
    }

    @Synchronized
    fun close() {
        if (closed) return
        set(false)
        closed = true
        runCatching { mode.close() }
    }
}
