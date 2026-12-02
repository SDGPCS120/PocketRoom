package com.example.cool_ar.ar

/** Owns selection on the native render thread. */
internal class SelectionManager(private val events: ArEventEmitter) {
    var id: String? = null
        private set

    fun select(next: String?) {
        if (id == next) return
        id = next
        events.emitSelectionChanged(next)
    }
}
