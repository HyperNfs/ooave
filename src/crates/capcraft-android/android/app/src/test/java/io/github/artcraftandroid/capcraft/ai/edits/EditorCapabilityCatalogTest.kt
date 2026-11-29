package io.github.artcraftandroid.capcraft.ai.edits

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorCapabilityCatalogTest {
    init {
        EditorActionRegistry.packagesOverride = { emptyList() }
    }

    private val text = AiEditPlanner.ClipInfo("c1", "Title", "TARGET ACQUIRED", "text", "t1", 5.0, 3.0, 0.0, 0.4)
    private val context = EditorActionRegistry.Context(
        clips = listOf(text),
        tracks = listOf(AiEditPlanner.TrackInfo("t1", "main", 0), AiEditPlanner.TrackInfo("t2", "audio", 1)),
        selectedId = "c1",
        playheadSeconds = 6.0,
        clipJson = mapOf("c1" to JSONObject().put("videoEffects", JSONArray().put(JSONObject().put("id", "capcraft.glitch")))),
    )

    @Test
    fun catalogCoversAllRegistryActions() {
        val actions = EditorCapabilityCatalog.actions
        assertEquals(actions.size, actions.toSet().size)
        assertTrue(actions.containsAll(listOf(
            "set_clip_key", "set_effect_key", "set_speed_ramp", "add_flash", "add_video_effect",
            "remove_video_effect", "reorder_video_effect", "set_effect_param", "set_mask",
            "add_media", "merge_clips", "detach_audio", "set_text_style", "native_command",
            "search_editing_knowledge", "get_editing_article", "mcp_call",
            "list_speech_models", "run_speech_job", "inspect_footage", "inspect_project", "match_loudness", "track_object", "track_camera",
            "add_clips_in_sequence", "replace_clip_media", "at_beat", "duck_volume",
            "set_clip_name", "set_clip_crop", "set_muted", "set_preserve_pitch", "set_flip", "set_audio_stream", "clear_text",
            "analyze_timeline", "duplicate_clip",
        )))
        assertTrue(EditorCapabilityCatalog.find("setclipkey")?.name == "set_clip_key")
        assertFalse(EditorCapabilityCatalog.nativeOps.contains("matchClip"))
        assertFalse(EditorCapabilityCatalog.nativeOps.contains("batch"))
        assertTrue(EditorCapabilityCatalog.nativeOps.containsAll(listOf("moveTimeline", "addFont", "updateMediaPath", "setMediaColorRange")))
    }

    @Test
    fun inspectProjectSummarisesDocumentWithoutEditing() {
        EditorActionRegistry.documentOverride = {
            """{"activeTimelineId":"t2","timelines":[{"id":"t1","name":"A","tracks":[],"clips":[]},{"id":"t2","name":"B","tracks":[{}],"clips":[{},{}]}],"media":[{}]}"""
        }
        val result = EditorActionRegistry.execute("inspect_project", JSONObject(), context)
        assertTrue(result.ok)
        assertTrue(result.commands.isEmpty())
        assertTrue(result.feedback.contains("t2"))
        assertTrue(result.feedback.contains("\"clip_count\":2"))
        EditorActionRegistry.documentOverride = null
    }

    @Test
    fun timelineAnalysisFindsOverlapsAndGaps() {
        val analysisContext = context.copy(clips = listOf(
            AiEditPlanner.ClipInfo("c1", "A", "", "video", "t1", 0.0, 3.0),
            AiEditPlanner.ClipInfo("c2", "B", "", "video", "t1", 2.0, 2.0),
            AiEditPlanner.ClipInfo("c3", "C", "", "video", "t1", 6.0, 1.0),
        ))
        val result = EditorActionRegistry.execute("analyze_timeline", JSONObject(), analysisContext)
        assertTrue(result.ok)
        val analysis = JSONObject(result.feedback)
        assertEquals(3, analysis.getInt("clip_count"))
        assertEquals(1, analysis.getJSONArray("overlaps").length())
        assertTrue(analysis.getJSONArray("gaps").length() > 0)
        assertEquals(1, analysis.getJSONArray("empty_tracks").length())
        assertEquals("t2", analysis.getJSONArray("empty_tracks").getString(0))
    }

    @Test
    fun additionalClipPatchActionsEmitNativeCommands() {
        val cases = listOf(
            JSONObject().put("action", "set_clip_name").put("arguments", JSONObject().put("value", "Renamed")),
            JSONObject().put("action", "set_clip_crop").put("arguments", JSONObject().put("crop", JSONObject().put("left", 0.1))),
            JSONObject().put("action", "set_muted").put("arguments", JSONObject().put("value", true)),
            JSONObject().put("action", "set_preserve_pitch").put("arguments", JSONObject().put("value", false)),
            JSONObject().put("action", "set_flip").put("arguments", JSONObject().put("horizontal", true)),
            JSONObject().put("action", "set_audio_stream").put("arguments", JSONObject().put("stream", 1)),
            JSONObject().put("action", "clear_text").put("arguments", JSONObject()),
        )
        cases.forEach { call ->
            val result = EditorActionRegistry.execute(call.getString("action"), call.getJSONObject("arguments"), context)
            assertTrue(call.toString(), result.ok)
            assertEquals("updateClip", result.commands.single().getString("op"))
        }
    }

    @Test
    fun effectParameterSupportsValueDeltaAndPercent() {
        EditorActionRegistry.packagesOverride = { listOf(
            EditorActionRegistry.Package("capcraft.glitch", "Glitch", "effect", "Glitch", emptyList(), "0.5",
                listOf(EditorActionRegistry.Param("amount", "Amount", 0.0, 100.0, 50.0, 1.0, "%")))
        ) }
        val clipJson = mapOf("c1" to JSONObject().put("videoEffects", JSONArray().put(
            JSONObject().put("id", "capcraft.glitch").put("params", JSONObject().put("amount", 40.0)))))
        val local = context.copy(clipJson = clipJson)
        val byValue = EditorActionRegistry.execute("set_effect_param", JSONObject()
            .put("key", "amount").put("value", 70.0), local)
        assertTrue(byValue.error, byValue.ok)
        val byDelta = EditorActionRegistry.execute("set_effect_param", JSONObject()
            .put("key", "amount").put("delta", 20.0), local)
        assertTrue(byDelta.error, byDelta.ok)
        val byPercent = EditorActionRegistry.execute("set_effect_param", JSONObject()
            .put("key", "amount").put("percent", 100.0), local)
        assertTrue(byPercent.error, byPercent.ok)
        val params = byPercent.commands.single().getJSONObject("patch").getJSONArray("videoEffects")
            .getJSONObject(0).getJSONObject("params")
        assertEquals(100.0, params.getDouble("amount"), 0.001)
        assertTrue(EditorActionRegistry.execute("set_effect_param", JSONObject()
            .put("key", "amount").put("value", 120.0), local).error.isNullOrEmpty().not())
        EditorActionRegistry.packagesOverride = { emptyList() }
    }

    @Test
    fun textAndShapeAdditionsUseNativeStyleFields() {
        val text = EditorActionRegistry.execute("add_text", JSONObject()
            .put("text", "TARGET ACQUIRED").put("at_seconds", 5.0)
            .put("font_family", "Hanken Grotesk").put("offset_y", -0.2), context)
        assertTrue(text.error, text.ok)
        val addText = text.commands.single()
        assertEquals("Hanken Grotesk", addText.getJSONObject("style").getString("fontFamily"))
        assertEquals(-0.2, addText.getDouble("offsetY"), 0.001)
        val shape = EditorActionRegistry.execute("add_shape", JSONObject()
            .put("shape", "circle").put("size", 0.4).put("stroke", "#ff0000"), context)
        assertTrue(shape.error, shape.ok)
        assertEquals(0.4, shape.commands.single().getJSONObject("style").getDouble("size"), 0.001)
    }

    @Test
    fun duckVolumeCreatesNativeVolumeKeys() {
        val result = EditorActionRegistry.execute("duck_volume", JSONObject()
            .put("clip_id", "c1").put("at_seconds", 6.0).put("duration_seconds", 1.0), context)
        assertTrue(result.ok)
        assertTrue(result.commands.size >= 2)
        assertTrue(result.commands.all { it.optString("op") == "setClipKey" && it.optString("property") == "volume" })
    }

    @Test
    fun highLevelMediaActionsEmitNativeCommands() {
        val seq = EditorActionRegistry.execute("add_clips_in_sequence", JSONObject()
            .put("media_ids", JSONArray(listOf("m1", "m2"))).put("start_seconds", 2.0), context)
        assertTrue(seq.ok)
        assertEquals("addClipsInSequence", seq.commands.single().optString("op"))
        val replace = EditorActionRegistry.execute("replace_clip_media", JSONObject()
            .put("clip_id", "c1").put("media_id", "m9"), context)
        assertTrue(replace.ok)
        assertEquals("replaceClipMedia", replace.commands.single().optString("op"))
    }

    @Test
    fun deferredClipActionsResolveAndValidate() {
        val duplicate = EditorActionRegistry.execute("duplicate_clip", JSONObject().put("clip_id", "c1"), context)
        assertTrue(duplicate.ok)
        assertTrue(duplicate.commands.isEmpty())
        assertEquals(EditorActionRegistry.Deferred.Kind.DUPLICATE, duplicate.deferred?.kind)
        assertEquals("c1", duplicate.deferred?.call?.optString("clip_id"))
        val freeze = EditorActionRegistry.execute("freeze_frame", JSONObject()
            .put("clip_id", "c1").put("at_seconds", 6.0), context)
        assertTrue(freeze.ok)
        assertEquals(EditorActionRegistry.Deferred.Kind.FREEZE, freeze.deferred?.kind)
        assertEquals(6_000_000L, freeze.deferred?.call?.optLong("at_us"))
    }

    @Test
    fun atBeatReturnsStoredMark() {
        val withBeats = context.copy(
            clipDetails = mapOf("c1" to EditorActionRegistry.ClipDetails(mediaId = "m1", path = "/tmp/a.mp4")),
            timelineExtra = JSONObject().put("capcraftBeats", JSONObject().put("m1", JSONArray(listOf(0.5, 1.25)))),
        )
        val result = EditorActionRegistry.execute("at_beat", JSONObject().put("index", 1), withBeats)
        assertTrue(result.ok)
        assertTrue(result.feedback.contains("1.25"))
    }

    @Test
    fun batchReportsEachFailingAction() {
        val calls = JSONArray()
            .put(JSONObject().put("action", "inspect_timeline").put("arguments", JSONObject()))
            .put(JSONObject().put("action", "not_a_real_action").put("arguments", JSONObject()))
        val result = EditorActionRegistry.executeBatch(calls, context)
        assertFalse(result.ok)
        assertTrue(result.error!!.contains("Action 2"))
        assertTrue(result.error!!.contains("not_a_real_action"))
    }

    @Test
    fun keyframesUseNativePropertiesAndEasing() {
        val key = EditorActionRegistry.execute("set_clip_key", JSONObject()
            .put("clip_id", "c1").put("property", "opacity").put("at_seconds", 6.0)
            .put("value", 0.5).put("ease", "inout"), context)
        assertTrue(key.error, key.ok)
        assertEquals("setClipKey", key.commands[0].getString("op"))
        assertEquals("opacity", key.commands[0].getString("property"))
        assertEquals(0.3333333333333333, key.commands[0].getDouble("at"), 0.001)
        assertEquals(4, key.commands[0].getJSONArray("ease").length())

        val effectKey = EditorActionRegistry.execute("set_effect_key", JSONObject()
            .put("clip_id", "c1").put("effect_id", "capcraft.glitch").put("key", "amount")
            .put("at_seconds", 5.5).put("value", 0.7).put("ease", JSONArray(listOf(0.0, 0.0, 1.0, 1.0))), context)
        assertTrue(effectKey.error, effectKey.ok)
        assertEquals("setEffectKey", effectKey.commands[0].getString("op"))
        assertEquals(0, effectKey.commands[0].getInt("entry"))

        val outside = EditorActionRegistry.execute("set_clip_key", JSONObject()
            .put("clip_id", "c1").put("property", "x").put("at_seconds", 100.0).put("value", 0.0), context)
        assertFalse(outside.ok)
    }

    @Test
    fun effectsOverlaysAndBatchUseNativeCommands() {
        val addEffect = EditorActionRegistry.execute("add_video_effect", JSONObject().put("clip_id", "c1").put("effect_id", "capcraft.glitch"), context)
        assertTrue(addEffect.error, addEffect.ok)
        assertTrue(EditorActionRegistry.execute("add_flash", JSONObject().put("color", "#ff0000").put("at_seconds", 5.2), context).ok)
        val batch = JSONArray()
            .put(JSONObject().put("action", "add_flash").put("arguments", JSONObject().put("color", "#ff0000")))
            .put(JSONObject().put("action", "set_clip_key").put("arguments", JSONObject()
                .put("clip_id", "c1").put("property", "scale").put("at_seconds", 5.5).put("value", 1.5)))
        val result = EditorActionRegistry.executeBatch(batch, context)
        assertTrue(result.error, result.ok)
        assertEquals(2, result.commands.size)
        assertEquals("addShapeClip", result.commands[0].getString("op"))
        assertEquals("setClipKey", result.commands[1].getString("op"))

        val raw = EditorActionRegistry.execute("write_raw_project", JSONObject(), context)
        assertFalse(raw.ok)
        val knowledge = EditorActionRegistry.execute("search_editing_knowledge", JSONObject().put("query", "effect chain"), context)
        assertTrue(knowledge.ok)
        assertTrue(knowledge.feedback.contains("Effect chains"))
        val native = EditorActionRegistry.execute("native_command", JSONObject()
            .put("op", "removeMedia").put("args", JSONObject().put("mediaId", "m1")), context)
        assertTrue(native.ok)
        assertEquals("removeMedia", native.commands[0].getString("op"))

        val chained = EditorActionRegistry.execute("batch", JSONObject().put("calls", batch), context)
        assertTrue(chained.error, chained.ok)
        assertEquals(2, chained.commands.size)

        val overlay = EditorActionRegistry.execute("add_image_overlay", JSONObject()
            .put("media_id", "m2").put("at_seconds", 5.0), context)
        assertTrue(overlay.error, overlay.ok)
        assertEquals("addClipAtFirstFree", overlay.commands[0].getString("op"))
    }
}
