package io.github.artcraftandroid.capcraft.ai

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiVisualUnderstandingTest {
    private fun batch(id: String) = AiVisualUnderstanding.ClipFrames(
        clipId = id, atSeconds = listOf(0.5, 1.5), images = listOf("img1", "img2"), context = "gameplay clip",
    )

    @Test
    fun frameTimesStayInsideDurationAndAreTimecoded() {
        val times = AiVisualUnderstanding.frameTimes(10_000_000L, 4)
        assertEquals(4, times.size)
        assertTrue(times.zipWithNext().all { (a, b) -> a < b })
        assertTrue(times.all { it in 0.0..10.0 })
    }

    @Test
    fun promptCarriesInstructionFramesAndClipIdentity() {
        val text = AiVisualUnderstanding.prompt(batch("clip-1"), "Describe the gameplay")
        val request = JSONObject(text)
        assertEquals("clip-1", request.getString("clip_id"))
        assertEquals(2, request.getJSONArray("frames").length())
        assertEquals(0.5, request.getJSONArray("frames").getJSONObject(0).getDouble("at_seconds"), 0.0)
        assertEquals(1, request.getJSONArray("frames").getJSONObject(1).getInt("image_index"))
    }

    @Test
    fun malformedOrUnseenObservationsAreRejected() {
        val bad = AiVisualUnderstanding.parse(
            """{"observations":[{"clip_id":"other","at_seconds":1.0,"observation":"not this clip"},{"clip_id":"clip-1","at_seconds":0.5,"observation":""}]}""",
            setOf("clip-1"),
        )
        assertEquals(0, bad.getJSONArray("observations").length())
        assertEquals(2, bad.getJSONArray("errors").length())
        val invalid = AiVisualUnderstanding.parse("not-json", setOf("clip-1"))
        assertTrue(invalid.getJSONArray("errors").getString(0).contains("not JSON"))
    }

    @Test
    fun validObservationsAreGroupedWithTimestamps() = runBlocking {
        val reply = """
            {"observations":[
              {"clip_id":"c1","at_seconds":0.5,"observation":"A player character stands in a bright corridor","confidence":0.82},
              {"clip_id":"c1","at_seconds":1.5,"observation":"The character moves behind a doorway","confidence":0.7}
            ]}
        """.trimIndent()
        val out = AiVisualUnderstanding.observe(
            listOf(batch("c1"), batch("c2")), "Describe both clips", maxClips = 4,
        ) { if (it.clipId == "c1") reply else reply.replace("c1", "c2") }
        assertFalse(out.getBoolean("analysis_failed"))
        assertEquals(2, out.getInt("vision_clip_count"))
        assertEquals(4, out.getInt("frame_count"))
        val clips = out.getJSONArray("clips")
        assertEquals(2, clips.length())
        val observations = clips.getJSONObject(0).getJSONArray("observations")
        assertEquals(0.5, observations.getJSONObject(0).getDouble("at_seconds"), 0.0)
        assertTrue(out.getString("claim_scope").contains("Only the supplied frames"))
    }

    @Test
    fun failedVisionRequestIsVisibleAndNoObservationIsInvented() = runBlocking {
        val out = AiVisualUnderstanding.observe(listOf(batch("c1")), "Describe", maxClips = 2) {
            throw IllegalStateException("provider offline")
        }
        assertTrue(out.getBoolean("analysis_failed"))
        assertEquals(0, out.getInt("vision_clip_count"))
        val clip = out.getJSONArray("clips").getJSONObject(0)
        assertEquals(0, clip.getJSONArray("observations").length())
        assertTrue(clip.getJSONArray("errors").length() > 0)
    }
}
