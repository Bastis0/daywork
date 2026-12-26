package de.daywork.app.ui.calendar

/** An entry placed in a day column: [lane] of [lanes] side by side (overlapping entries do not cover each other). */
data class Placed<T>(val id: T, val from: Int, val to: Int, val lane: Int, val lanes: Int)

/** Greedy lanes per cluster of overlapping entries (touching ends do not overlap). Input: id to (from, to) minutes. */
fun <T> layoutEntries(entries: List<Pair<T, Pair<Int, Int>>>): List<Placed<T>> {
    val sorted = entries.sortedWith(compareBy({ it.second.first }, { -it.second.second }))
    val result = mutableListOf<Placed<T>>()
    var cluster = mutableListOf<Placed<T>>()
    var clusterEnd = Int.MIN_VALUE
    fun flush() {
        val lanes = (cluster.maxOfOrNull { it.lane } ?: -1) + 1
        result += cluster.map { it.copy(lanes = lanes) }
        cluster = mutableListOf()
    }
    for ((id, range) in sorted) {
        val (from, to) = range
        if (cluster.isNotEmpty() && from >= clusterEnd) flush()
        clusterEnd = if (cluster.isEmpty()) to else maxOf(clusterEnd, to)
        val busy = cluster.filter { it.to > from }.map { it.lane }.toSet()
        val lane = generateSequence(0) { it + 1 }.first { it !in busy }
        cluster += Placed(id, from, to, lane, 0)
    }
    if (cluster.isNotEmpty()) flush()
    return result
}
