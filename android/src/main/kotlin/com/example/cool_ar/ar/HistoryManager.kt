package com.example.cool_ar.ar

/** Moves the history cursor only after a snapshot is applied successfully. */
internal class HistoryManager {
    private val snapshots = mutableListOf(SceneSnapshot())
    private var index = 0
    val current get() = snapshots[index]
    val canUndo get() = index > 0
    val canRedo get() = index < snapshots.lastIndex

    fun snapshot(offset: Int) = snapshots.getOrNull(index + offset)

    fun record(snapshot: SceneSnapshot) {
        if (snapshot == current) return
        snapshots.subList(index + 1, snapshots.size).clear()
        snapshots.add(snapshot)
        if (snapshots.size > 51) snapshots.removeAt(0)
        index = snapshots.lastIndex
    }

    fun advance(offset: Int) { index += offset }
}
