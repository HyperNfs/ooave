package io.github.artcraftandroid.capcraft.ai.edits

import io.github.artcraftandroid.capcraft.engine.NativeAnimations
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeAnimationsTest {
    init {
        EditorActionRegistry.packagesOverride = { kind ->
            if (kind == "effect") listOf(EditorActionRegistry.Package(
                id = "test.effect", name = "Test Effect", kind = "effect", category = "Motion",
                shelves = listOf("Adjust"), intensity = "amount",
                params = listOf(EditorActionRegistry.Param("amount", "Amount", 0.0, 1.0, 0.5, 0.01, "")),
            )) else emptyList()
        }
    }

    private val clip = JSONObject().put("scale", 1.0).put("offsetX", 0.0).put("offsetY", 0.0)
        .put("rotation", 0.0).put("opacity", 1.0)
    private val text = AiEditPlanner.ClipInfo("c1", "Title", "HELLO", "text", "t1", 0.0, 3.0)
    private fun context(extra: JSONObject = JSONObject()) = EditorActionRegistry.Context(
        clips = listOf(text),
        tracks = listOf(AiEditPlanner.TrackInfo("t1", "text", 0)),
        selectedId = "c1",
        clipJson = mapOf("c1" to clip),
        timelineExtra = extra,
    )

    @Test
    fun tabPresetsAreDiscoverable() {
        val names = NativeAnimations.catalogJson()
        assertTrue(names.length() > 50)
        assertTrue(NativeAnimations.find("in", "Bounce in", true) != null)
        assertTrue(NativeAnimations.find("out", "Fade out", true) != null)
        assertTrue(NativeAnimations.find("combo", "Drift", false) != null)
        assertTrue(NativeAnimations.find("loop", "Breathe", true) != null)
        assertFalse(NativeAnimations.find("in", "Missing", true) != null)
    }

    @Test
    fun applyingBounceCreatesNativeKeysAndSavedChoice() {
        val applied = EditorActionRegistry.execute("set_clip_animation", JSONObject()
            .put("clip_id", "c1").put("part", "in").put("name", "Bounce in")
            .put("duration_seconds", 0.5), context())
        assertTrue(applied.error, applied.ok)
        assertTrue(applied.commands.size > 5)
        val keys = applied.commands.filter { it.optString("op") == "setClipKey" }
        assertTrue(keys.isNotEmpty())
        assertTrue(keys.all { it.getString("property") == "scale" })
        assertTrue(keys.any { it.getDouble("at") == 0.0 })
        assertTrue(keys.any { it.getDouble("at") > 0.1 && it.getDouble("at") < 0.2 })
        val saved = applied.commands.last { it.optString("op") == "setTimelineExtra" }
        assertEquals(NativeAnimations.ANIMATIONS_KEY, saved.getString("key"))
        assertTrue(saved.getJSONObject("value").getJSONObject("c1").getJSONObject("in").getString("name") == "Bounce in")
    }

    @Test
    fun changingDurationRebuildsKeysAndRemovalKeepsClip() {
        val first = EditorActionRegistry.execute("set_clip_animation", JSONObject()
            .put("clip_id", "c1").put("part", "in").put("name", "Slide left")
            .put("duration_seconds", 0.5), context())
        assertTrue(first.error, first.ok)
        val extra = first.commands.last { it.optString("op") == "setTimelineExtra" }.getJSONObject("value")
        val changed = EditorActionRegistry.execute("set_animation_duration", JSONObject()
            .put("clip_id", "c1").put("part", "in").put("duration_seconds", 1.0), context(extra))
        assertTrue(changed.error, changed.ok)
        assertEquals(0.5, extra.getJSONObject("c1").getJSONObject("in").getDouble("seconds"), 0.001)
        val removed = EditorActionRegistry.execute("remove_clip_animation", JSONObject()
            .put("clip_id", "c1").put("part", "in"), context(extra))
        assertTrue(removed.error, removed.ok)
        assertTrue(removed.commands.any { it.optString("op") == "clearClipKeys" })
        assertFalse(removed.commands.any { it.optString("op") == "removeClips" })
    }

    @Test
    fun keyframeSequenceAndMoveUseNativeKeys() {
        val base = context()
        val sequence = EditorActionRegistry.execute("set_keyframe_sequence", JSONObject()
            .put("clip_id", "c1").put("property", "scale").put("clear_existing", true)
            .put("keys", JSONArray().put(JSONObject().put("at_seconds", 0.0).put("value", 0.2))
                .put(JSONObject().put("at_seconds", 0.3).put("value", 1.2).put("ease", "out"))
                .put(JSONObject().put("at_seconds", 2.3).put("value", 1.0))), base)
        assertTrue(sequence.error, sequence.ok)
        val keys = sequence.commands.filter { it.optString("op") == "setClipKey" }
        assertEquals(3, keys.size)
        assertEquals(0.0, keys[0].getDouble("at"), 0.001)
        assertEquals(0.1, keys[1].getDouble("at"), 0.001)
        assertEquals(0.7667, keys[2].getDouble("at"), 0.001)
        assertEquals("scale", keys[0].getString("property"))
        val moved = EditorActionRegistry.execute("move_clip_key", JSONObject()
            .put("clip_id", "c1").put("property", "opacity").put("from_seconds", 0.0)
            .put("to_seconds", 1.0).put("value", 0.4), base)
        assertTrue(moved.error, moved.ok)
        assertEquals("clearClipKey", moved.commands.first().getString("op"))
        assertEquals("setClipKey", moved.commands.last().getString("op"))
        assertEquals(0.4, moved.commands.last().getDouble("value"), 0.001)
    }

    @Test
    fun effectsAreDiscoveredAndParameterChecked() {
        val available = EditorActionRegistry.execute("list_effect_packages", JSONObject().put("kind", "effect"), context())
        assertTrue(available.error, available.ok)
        val listed = JSONArray(available.feedback)
        assertTrue(listed.length() > 0)
        val chosen = (0 until listed.length()).map { listed.getJSONObject(it) }
            .first { it.getJSONArray("params").length() > 0 }
        val added = EditorActionRegistry.execute("add_video_effect", JSONObject()
            .put("clip_id", "c1").put("effect_id", chosen.getString("id")), context())
        assertTrue(added.error, added.ok)
        val params = added.commands.first().getJSONObject("patch").getJSONArray("videoEffects")
            .getJSONObject(0).getJSONObject("params")
        val param = chosen.getJSONArray("params").getJSONObject(0)
        assertEquals(param.getDouble("default"), params.getDouble(param.getString("key")), 0.001)
        val paramName = param.getString("key")
        val tooHigh = param.getDouble("max") + (param.getDouble("max") - param.getDouble("min")).coerceAtLeast(1.0)
        val withEffect = EditorActionRegistry.Context(
            clips = listOf(text),
            tracks = listOf(AiEditPlanner.TrackInfo("t1", "text", 0)),
            selectedId = "c1",
            clipJson = mapOf("c1" to JSONObject().put("videoEffects", JSONArray().put(
                JSONObject().put("id", chosen.getString("id")).put("params", JSONObject())
            ))),
        )
        val rejected = EditorActionRegistry.execute("set_effect_param", JSONObject()
            .put("clip_id", "c1").put("effect_id", chosen.getString("id"))
            .put("key", paramName).put("value", tooHigh), withEffect)
        assertFalse(rejected.ok)
        assertTrue(rejected.error.orEmpty().contains(paramName))
    }

    @Test
    fun nativeBeatDetectorStoresMarks() {
        val withMusic = context().copy(
            clipDetails = mapOf("c1" to EditorActionRegistry.ClipDetails(
                mediaId = "m1", path = "/tmp/music.mp3", mediaDurationSeconds = 10.0,
            )),
        )
        val found = EditorActionRegistry.execute("detect_beats", JSONObject().put("clip_id", "c1"),
            withMusic.copy(beatDetector = { _, _, _, _, _ -> listOf(500_000L, 1_500_000L) }))
        assertTrue(found.error, found.ok)
        assertEquals("setTimelineExtra", found.commands.single().getString("op"))
        assertEquals(2, found.commands.single().getJSONObject("value").getJSONArray("m1").length())
        val empty = EditorActionRegistry.execute("detect_beats", JSONObject().put("clip_id", "c1"),
            withMusic.copy(beatDetector = { _, _, _, _, _ -> emptyList() }))
        assertFalse(empty.ok)
    }

    @Test
    fun wordRevealUsesNativeEffectPackage() {
        val applied = EditorActionRegistry.execute("set_clip_animation", JSONObject()
            .put("clip_id", "c1").put("part", "in").put("name", "Karaoke")
            .put("duration_seconds", 2.0), context())
        assertTrue(applied.error, applied.ok)
        val patch = applied.commands.first { it.optString("op") == "updateClip" }.getJSONObject("patch")
        val entry = patch.getJSONArray("videoEffects").getJSONObject(0)
        assertEquals(NativeAnimations.WORDS, entry.getString("id"))
        assertEquals(1, entry.getJSONObject("params").getInt("karaoke"))
    }
}
