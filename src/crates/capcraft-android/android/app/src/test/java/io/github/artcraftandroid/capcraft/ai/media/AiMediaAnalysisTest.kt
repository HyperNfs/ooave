package io.github.artcraftandroid.capcraft.ai.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM checks for analysis helpers that do not need native decoding. */
class AiMediaAnalysisTest {
    @Test
    fun samplingDefaultsStayBounded() {
        val sampling = AiMediaAnalysis.Sampling()
        assertEquals(30.0, sampling.seconds, 0.0)
        assertEquals(8, sampling.frames)
        assertEquals(160, sampling.width)
    }

    @Test
    fun attachmentMetadataSeparatesFootageFromReference() {
        val attachment = AiAttachment("a1", android.net.Uri.EMPTY, name = "clip.mp4", isVideo = true, durationMs = 30_000,
            AiAttachment.Role.REFERENCE_VIDEO)
        val json = attachment.json()
        assertEquals("a1", json.getString("id"))
        assertEquals("REFERENCE_VIDEO", json.getString("role"))
        assertTrue(json.getBoolean("attached_context"))
        assertEquals(30.0, json.getDouble("duration_seconds"), 0.0)
    }
}
