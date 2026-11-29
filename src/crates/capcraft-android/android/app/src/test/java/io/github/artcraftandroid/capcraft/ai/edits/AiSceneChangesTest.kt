package io.github.artcraftandroid.capcraft.ai.edits

import org.junit.Assert.assertEquals
import org.junit.Test

class AiSceneChangesTest {
    @Test
    fun detectsABrightCut() {
        val frames = ByteArray(3 * 2 * 2 * 4) { if (it >= 2 * 2 * 2 * 4) 255.toByte() else 0 }
        val scores = AiSceneChanges.scores(frames, 2, 2, 3)
        assertEquals(2, scores.size)
        assertEquals(0f, scores[0], 0.01f)
        assertEquals(255f, scores[1], 0.01f)
        assertEquals(listOf(2), AiSceneChanges.candidates(scores))
    }

    @Test
    fun rejectsShortOrMalformedInput() {
        assertEquals(0, AiSceneChanges.scores(ByteArray(4), 2, 2, 1).size)
        assertEquals(emptyList<Int>(), AiSceneChanges.candidates(FloatArray(0)))
    }
}
