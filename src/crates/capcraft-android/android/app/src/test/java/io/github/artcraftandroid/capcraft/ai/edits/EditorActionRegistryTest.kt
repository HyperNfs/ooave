package io.github.artcraftandroid.capcraft.ai.edits

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorActionRegistryTest {
    private val text = AiEditPlanner.ClipInfo("c1", "Title", "TARGET ACQUIRED", "text", "t1", 5.0, 3.0, 0.0, 0.4)
    private val video = AiEditPlanner.ClipInfo("c2", "Clip", "", "video", "t1", 8.0, 2.0)
    private val overlay = AiEditPlanner.ClipInfo("c3", "Overlay", "", "image", "t2", 8.0, 1.0)
    private val context = EditorActionRegistry.Context(
        clips = listOf(text, video, overlay),
        tracks = listOf(
            AiEditPlanner.TrackInfo("t1", "main", 0),
            AiEditPlanner.TrackInfo("t2", "text", 1),
        ),
        selectedId = "c3",
        playheadSeconds = 5.0,
    )

    @Test
    fun actionsProduceOnlyValidatedNativeCommands() {
        val cases = listOf(
            JSONObject().put("action", "add_text").put("arguments", JSONObject().put("text", "HELLO").put("at_seconds", 5)),
            JSONObject().put("action", "add_shape").put("arguments", JSONObject().put("shape", "circle")),
            JSONObject().put("action", "move_clips").put("arguments", JSONObject().put("clips", JSONArray().put("this")).put("delta_seconds", 5)),
            JSONObject().put("action", "set_clip_transform").put("arguments", JSONObject().put("clip_id", "this").put("center", true).put("scale", 0.5)),
            JSONObject().put("action", "trim_clip").put("arguments", JSONObject().put("clip_id", "c2").put("edge", "end").put("delta_seconds", -0.5)),
            JSONObject().put("action", "split_clips").put("arguments", JSONObject().put("clips", JSONArray().put("c2")).put("at_seconds", 9)),
            JSONObject().put("action", "remove_clips").put("arguments", JSONObject().put("clips", JSONArray().put("c1"))),
            JSONObject().put("action", "add_track").put("arguments", JSONObject()),
            JSONObject().put("action", "move_track").put("arguments", JSONObject().put("track_id", "t2").put("index", 0)),
            JSONObject().put("action", "remove_track").put("arguments", JSONObject().put("track_id", "t2")),
            JSONObject().put("action", "set_track_flag").put("arguments", JSONObject().put("track_id", "t2").put("flag", "muted").put("value", true)),
            JSONObject().put("action", "set_volume").put("arguments", JSONObject().put("clip_id", "c2").put("volume", 0.8)),
            JSONObject().put("action", "set_fade").put("arguments", JSONObject().put("clip_id", "c2").put("edge", "in").put("seconds", 0.2)),
        )
        cases.forEach { call ->
            val result = EditorActionRegistry.execute(call.getString("action"), call.getJSONObject("arguments"), context)
            assertTrue("${call.getString("action")} failed: ${result.error}", result.ok)
            assertTrue("${call.getString("action")} produced no commands", result.commands.isNotEmpty())
        }
    }

    @Test
    fun videoScaleAnimationUsesAttachedClipAndNativeScaleKeys() {
        val attached = context.copy(selectedId = "c3", attachedId = "c2")
        val call = JSONObject().put("action", "set_keyframe_sequence").put("arguments", JSONObject()
            .put("clip_id", "this").put("property", "scale")
            .put("keys", JSONArray()
                .put(JSONObject().put("at_seconds", 8.0).put("value", 1.0))
                .put(JSONObject().put("at_seconds", 9.5).put("value", 1.3))))
        val result = EditorActionRegistry.execute("set_keyframe_sequence", call.getJSONObject("arguments"), attached)
        assertTrue(result.error, result.ok)
        assertEquals(2, result.commands.size)
        result.commands.forEach { command ->
            assertEquals("setClipKey", command.getString("op"))
            assertEquals("c2", command.getString("clipId"))
            assertEquals("scale", command.getString("property"))
        }
        assertEquals(1.0, result.commands[0].getDouble("value"), 0.0001)
        assertEquals(1.3, result.commands[1].getDouble("value"), 0.0001)
    }

    @Test
    fun batchIsValidatedAtomically() {
        val batch = JSONArray()
            .put(JSONObject().put("action", "move_clips").put("arguments", JSONObject().put("clips", JSONArray().put("c2")).put("delta_seconds", 1)))
            .put(JSONObject().put("action", "remove_clips").put("arguments", JSONObject().put("clips", JSONArray().put("c1"))))
        val result = EditorActionRegistry.executeBatch(batch, context)
        assertTrue(result.ok)
        assertEquals(2, result.commands.size)
        assertEquals("moveClips", result.commands[0].getString("op"))
        assertEquals("removeClips", result.commands[1].getString("op"))
    }

    @Test
    fun invalidBatchIsRejectedBeforeAnyNativeCommand() {
        val batch = JSONArray()
            .put(JSONObject().put("action", "add_text").put("arguments", JSONObject().put("text", "OK")))
            .put(JSONObject().put("action", "remove_track").put("arguments", JSONObject().put("track_id", "missing")))
        val result = EditorActionRegistry.executeBatch(batch, context)
        assertFalse(result.ok)
        assertTrue(result.commands.isEmpty())
        assertTrue(result.error.orEmpty().contains("Action 2"))
    }

    @Test
    fun rejectsUnsafeArguments() {
        val badColour = EditorActionRegistry.execute("add_text", JSONObject().put("text", "HI").put("color", "javascript:alert(1)"), context)
        assertFalse(badColour.ok)
        val badShape = EditorActionRegistry.execute("add_shape", JSONObject().put("shape", "../../secret"), context)
        assertFalse(badShape.ok)
        val unknown = EditorActionRegistry.execute("write_raw_project", JSONObject(), context)
        assertFalse(unknown.ok)
        val ambiguous = EditorActionRegistry.execute("remove_clips", JSONObject().put("clips", JSONArray().put("nope")), context)
        assertFalse(ambiguous.ok)
    }

    @Test
    fun matchLoudnessIsDeferred() {
        val result = EditorActionRegistry.execute("match_loudness", JSONObject().put("clip_id", "c2").put("on", true), context)
        assertTrue(result.ok)
        assertEquals(EditorActionRegistry.Deferred.Kind.LOUDNESS, result.deferred?.kind)
        assertEquals("c2", result.deferred?.call?.optString("clip_id"))
    }

    @Test
    fun selectionIsReportedSeparately() {
        assertEquals("c1", EditorActionRegistry.selectionOf("select_clip", JSONObject().put("clip_id", "c1")))
        assertEquals(null, EditorActionRegistry.selectionOf("move_clips", JSONObject()))
    }
}
