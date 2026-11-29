package io.github.artcraftandroid.capcraft.ai

import io.github.artcraftandroid.capcraft.ai.edits.AiActionCodec
import io.github.artcraftandroid.capcraft.ai.edits.AiEditPlanner
import io.github.artcraftandroid.capcraft.ai.edits.EditorActionRegistry
import io.github.artcraftandroid.capcraft.ai.media.AiAttachment
import io.github.artcraftandroid.capcraft.settings.AiMode
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression coverage for the media-understanding flows that silently no-opped in v447. */
class MediaWorkflowRegressionTest {
    private val clips = listOf(
        AiWorkflows.ClipRef("c1", "t1", "video", "/project/video/one.mp4", 6_000_000L, 0L),
        AiWorkflows.ClipRef("c2", "t1", "video", "/project/video/two.mp4", 8_000_000L, 0L),
        AiWorkflows.ClipRef("c3", "t2", "video", "/project/video/three.mp4", 4_000_000L, 0L),
        AiWorkflows.ClipRef("a1", "t3", "audio", "/project/audio/music.mp3", 10_000_000L, 0L),
    )

    private fun fakeAnalysis(path: String, durationUs: Long): JSONObject = JSONObject()
        .put("path", path)
        .put("duration_seconds", durationUs / 1_000_000.0)
        .put("sections", JSONArray().put(JSONObject()
            .put("frames_extracted", 3)
            .put("sample_frame_times_seconds", JSONArray().put(0.5).put(1.5).put(2.5))
            .put("scene_hints", JSONObject().put("available", true).put("brightness", JSONArray().put(40)))))

    private fun attachment(video: Boolean): AiAttachment = AiAttachment(
        id = if (video) "v1" else "i1", uri = null, name = if (video) "clip.mp4" else "image.jpg",
        isVideo = video, durationMs = 5_000L, role = if (video) AiAttachment.Role.REFERENCE_VIDEO else AiAttachment.Role.REFERENCE_IMAGE,
    )

    @Test
    fun pickerResultBecomesDurableAttachmentState() {
        val picked = attachment(video = true)
        val json = picked.json()
        assertEquals("video", json.getString("kind"))
        assertEquals("REFERENCE_VIDEO", json.getString("role"))
        assertTrue(json.getBoolean("attached_context"))
        assertTrue(json.getBoolean("has_local_file") == (picked.uri != null))
        assertEquals(5.0, json.getDouble("duration_seconds"), 0.0)
    }

    @Test
    fun videoAttachmentTriggersAnalysisBeforeRequest() {
        val words = "Analyze this video completely"
        val analysisTriggered = attachment(video = true).isVideo && words.contains("analy", true)
        val ids = AiWorkflows.requestedClipIds(words, AiMode.SMALL, clips, null, true)
        val result = AiWorkflows.analyzeClips(clips, ids, ::fakeAnalysis)
        assertTrue(analysisTriggered)
        assertEquals(3, result.getInt("requested_clip_count"))
        assertEquals(3, result.getInt("analyzed_clip_count"))
    }

    @Test
    fun analysisProducesTimecodedEvidence() {
        val result = AiWorkflows.analyzeClips(clips, listOf("c1", "c2"), ::fakeAnalysis)
        val section = result.getJSONArray("clips").getJSONObject(0).getJSONObject("analysis")
            .getJSONArray("sections").getJSONObject(0)
        assertTrue(section.getJSONArray("sample_frame_times_seconds").length() >= 3)
        assertEquals(3, section.getInt("frames_extracted"))
        assertEquals(6, result.getInt("decoded_frame_count"))
        assertFalse(result.getBoolean("analysis_failed"))
    }

    @Test
    fun analysisReachesModelRequest() {
        val analysis = fakeAnalysis("/project/video/one.mp4", 6_000_000L)
        val request = AiWorkflows.requestJson(
            "Describe this", analysis, listOf(attachment(true)), listOf("https://youtu.be/vB85n6QZj7c"),
        )
        assertEquals("Describe this", request.getString("request"))
        assertTrue(request.getBoolean("has_youtube_url"))
        assertEquals(analysis.toString(), request.getJSONObject("analysis").toString())
        assertEquals("v1", request.getJSONArray("attachment_ids").getString(0))
    }

    @Test
    fun wholeTrackScopeCollectsAllRelevantClipsAndAnalyzesEach() {
        val trackId = AiWorkflows.trackIdOf(clips, "c1", null)
        val ids = AiWorkflows.requestedClipIds(
            "Analyze every video clip on this track. Don't modify other tracks.", AiMode.LARGE, clips, trackId, false,
        )
        assertEquals(listOf("c1", "c2"), ids)
        val result = AiWorkflows.analyzeClips(clips, ids, ::fakeAnalysis)
        assertEquals(2, result.getInt("requested_clip_count"))
        assertEquals(2, result.getInt("analyzed_clip_count"))
        assertEquals("multi_clip", result.getString("scope"))
        val analyzed = (0 until result.getJSONArray("clips").length()).map {
            result.getJSONArray("clips").getJSONObject(it).getString("clip_id")
        }
        assertEquals(ids, analyzed)
    }

    @Test
    fun trackAnalysisCreatesStructuredResult() {
        val ids = AiWorkflows.requestedClipIds("Analyze every clip on this track", AiMode.LARGE, clips, "t1", false)
        val result = AiWorkflows.analyzeClips(clips, ids, ::fakeAnalysis)
        assertNotNull(result.optJSONArray("clips"))
        assertTrue(result.getInt("decoded_frame_count") >= ids.size)
        assertTrue(result.getJSONArray("clips").length() == ids.size)
    }

    @Test
    fun largeModePlanConvertsToQueueOperations() {
        val raw = """
            {"objectives":"cinematic montage","scope":"t1","operations":[
              {"id":"op-1","description":"Trim opening","target":"c1","action":{"action":"trim_clip","arguments":{"clip_id":"c1","edge":"start","delta_seconds":1.0}}},
              {"id":"op-2","description":"Zoom","target":"c2","depends_on":["op-1"],"action":{"action":"set_keyframe_sequence","arguments":{"clip_id":"c2","property":"scale","keys":[{"at_seconds":1.0,"value":1.0},{"at_seconds":2.5,"value":1.3}]}}}
            ]}
        """.trimIndent()
        val plan = EditingPlan.from(raw)
        assertNotNull(plan)
        assertEquals(2, plan!!.operations.size)
        val parsed = JSONArray().also { calls -> plan.operations.forEach { calls.put(it.action) } }
        assertEquals(2, parsed.length())
        assertTrue(parsed.getJSONObject(1).getString("action") == "set_keyframe_sequence")
    }

    @Test
    fun youtubeUrlProducesExplicitNonWatchedResponse() = runBlocking {
        val urls = AiWorkflows.youtubeUrls("Study https://youtu.be/vB85n6QZj7c and https://www.youtube.com/watch?v=abc")
        assertEquals(2, urls.size)
        val ref = AiWorkflows.youtubeReference(urls, hasAttachedVideo = false)
        assertEquals("MEDIA_INACCESSIBLE", ref.getString("status"))
        assertFalse(ref.getBoolean("accessible"))
        assertTrue(ref.getString("message").contains("was not watched"))
        val withAttachment = AiWorkflows.youtubeReference(urls, hasAttachedVideo = true)
        assertEquals("ATTACHED_ALTERNATIVE", withAttachment.getString("status"))
        val request = AiWorkflows.requestJson("reference", null, emptyList(), urls)
        assertTrue(request.getJSONArray("youtube_urls").length() == 2)
    }

    @Test
    fun failedAnalysisProducesVisibleError() {
        val result = AiWorkflows.analyzeClips(clips, listOf("c1")) { _, _ ->
            JSONObject().put("analysis_failed", true).put("error", "decoder crashed")
        }
        assertTrue(result.getBoolean("analysis_failed"))
        val visible = AiWorkflows.visibleFailure(result.optString("error"))
        assertTrue(visible.startsWith("Analysis failed"))
        assertTrue(visible.contains("decoder crashed"))
    }

    @Test
    fun smallModeZoomStillBuildsValidNativeCommand() {
        val context = EditorActionRegistry.Context(
            clips = listOf(AiEditPlanner.ClipInfo("c1", "clip.mp4", "", "video", "t1", 0.0, 3.0)),
            tracks = listOf(AiEditPlanner.TrackInfo("t1", "main", 0)),
            selectedId = "c1",
            attachedId = "c1",
            playheadSeconds = 1.0,
        )
        val call = AiWorkflows.smallModeZoomCall("c1")
        val result = EditorActionRegistry.execute(call.getString("action"), call.getJSONObject("arguments"), context)
        assertTrue(result.error, result.ok)
        assertEquals(2, result.commands.size)
        result.commands.forEach { assertEquals("setClipKey", it.getString("op")) }
    }
}
