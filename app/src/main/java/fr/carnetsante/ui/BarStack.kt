package fr.carnetsante.ui

/** Pages registered in the top bar, oldest first; the bar shows [top]. Immutable: each change returns a new stack. */
data class BarStack<T>(val entries: List<Pair<Any, T>> = emptyList()) {
    val top: T? get() = entries.lastOrNull()?.second

    /** Replaces the value in place when [owner] is already present (compared with ===), else appends. */
    fun put(owner: Any, value: T): BarStack<T> {
        val i = entries.indexOfFirst { it.first === owner }
        return if (i < 0) BarStack(entries + (owner to value))
        else BarStack(entries.toMutableList().also { it[i] = owner to value })
    }

    /** Drops [owner]'s entry (compared with ===); returns this when absent. */
    fun remove(owner: Any): BarStack<T> =
        if (entries.none { it.first === owner }) this else BarStack(entries.filterNot { it.first === owner })
}
