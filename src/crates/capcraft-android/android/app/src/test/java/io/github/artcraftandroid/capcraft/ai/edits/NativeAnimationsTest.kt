package io.github.artcraftandroid.capcraft.ai.edits

import io.github.artcraftandroid.capcraft.engine.NativeAnimations
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeAnimationsTest {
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
