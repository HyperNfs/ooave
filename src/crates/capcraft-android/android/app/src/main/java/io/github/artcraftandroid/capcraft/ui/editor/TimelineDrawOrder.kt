package io.github.artcraftandroid.capcraft.ui.editor

/** Draws the selected clip last, in one pass, without allocating a sorted copy each frame. */
internal fun <T> selectedLast(items: List<T>, selectedId: String?, id: (T) -> String): Sequence<T> = sequence {
    items.forEach { if (id(it) != selectedId) yield(it) }
    items.forEach { if (id(it) == selectedId) yield(it) }
}
