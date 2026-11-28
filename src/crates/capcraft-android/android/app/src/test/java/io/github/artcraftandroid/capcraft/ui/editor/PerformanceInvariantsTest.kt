package io.github.artcraftandroid.capcraft.ui.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Small deterministic tests for the timeline/cache changes made in the performance workstream. */
class PerformanceInvariantsTest {
    data class Item(val id: String)

    @Test
    fun selectedClipIsDrawnLastWithoutReorderingTheRest() {
        val clips = listOf(Item("a"), Item("b"), Item("selected"), Item("c"))
        assertEquals(
            listOf("a", "b", "c", "selected"),
            selectedLast(clips, "selected") { it.id }.map { it.id }.toList(),
        )
    }

    @Test
    fun waveformCacheKeyIncludesProject() {
        val a = ThumbsCacheKeys.wave("clip.mp4", "project-a", 0L, 1_000_000L, 64)
        val b = ThumbsCacheKeys.wave("clip.mp4", "project-b", 0L, 1_000_000L, 64)
        assertNotEquals(a, b)
    }

    @Test
    fun waveformCacheKeyIsStable() {
        assertEquals(
            ThumbsCacheKeys.wave("clip.mp4", "project-a", 0L, 1_000_000L, 64),
            ThumbsCacheKeys.wave("clip.mp4", "project-a", 0L, 1_000_000L, 64),
        )
    }
}
