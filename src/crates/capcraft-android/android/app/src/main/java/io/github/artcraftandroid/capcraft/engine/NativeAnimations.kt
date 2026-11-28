package io.github.artcraftandroid.capcraft.engine

import org.json.JSONArray
import org.json.JSONObject

/**
 * The Animation tab's real presets, shared by the UI and the AI registry.
 * This is a pure Kotlin model so tests can exercise the same plan the editor applies.
 */
object NativeAnimations {
    data class Anim(val name: String, val category: String, val keys: (base: Base) -> List<Triple<String, Double, Double>>)
    data class Base(val scale: Double, val x: Double, val y: Double, val rotation: Double, val opacity: Double)
    data class Chosen(val name: String, val seconds: Float)
    data class Plan(val commands: List<JSONObject>, val extras: JSONObject?, val feedback: String)

    const val ANIMATIONS_KEY = "capcraftAnimations"
    const val WORDS = "capcraft.word-reveal"
    private const val WORD_IN = "Typewriter"
    private const val WORD_KARAOKE = "Karaoke"

    fun run(property: String, vararg stops: Pair<Double, Double>) = stops.map { (at, v) -> Triple(property, at, v) }

    private fun backwards(name: String, of: Anim) = Anim(name, of.category) { b -> of.keys(b).map { (p, at, v) -> Triple(p, 1.0 - at, v) } }

    val IN = listOf(
        Anim("Fade in", "Basic") { b -> run("opacity", 0.0 to 0.0, 1.0 to b.opacity) },
        Anim("Zoom in", "Basic") { b -> run("scale", 0.0 to b.scale * 0.6, 1.0 to b.scale) + run("opacity", 0.0 to 0.0, 0.5 to b.opacity) },
        Anim("Zoom out", "Basic") { b -> run("scale", 0.0 to b.scale * 1.5, 1.0 to b.scale) },
        Anim("Rise", "Basic") { b -> run("offsetY", 0.0 to b.y + 0.3, 1.0 to b.y) + run("opacity", 0.0 to 0.0, 0.6 to b.opacity) },
        Anim("Pop", "Basic") { b -> run("scale", 0.0 to b.scale * 0.3, 0.6 to b.scale * 1.12, 1.0 to b.scale) + run("opacity", 0.0 to 0.0, 0.3 to b.opacity) },
        Anim("Slide right", "Slide") { b -> run("offsetX", 0.0 to b.x - 1.0, 1.0 to b.x) },
        Anim("Slide left", "Slide") { b -> run("offsetX", 0.0 to b.x + 1.0, 1.0 to b.x) },
        Anim("Slide up", "Slide") { b -> run("offsetY", 0.0 to b.y + 1.0, 1.0 to b.y) },
        Anim("Slide down", "Slide") { b -> run("offsetY", 0.0 to b.y - 1.0, 1.0 to b.y) },
        Anim("Swipe in", "Slide") { b -> run("offsetX", 0.0 to b.x - 1.0, 1.0 to b.x) + run("rotation", 0.0 to b.rotation - 20, 1.0 to b.rotation) },
        Anim("Rotate", "Spin") { b -> run("rotation", 0.0 to b.rotation - 90, 1.0 to b.rotation) + run("opacity", 0.0 to 0.0, 0.6 to b.opacity) },
        Anim("Spin in", "Spin") { b -> run("rotation", 0.0 to b.rotation - 360, 1.0 to b.rotation) + run("scale", 0.0 to b.scale * 0.2, 1.0 to b.scale) },
        Anim("Twist", "Spin") { b -> run("rotation", 0.0 to b.rotation - 30, 1.0 to b.rotation) + run("scale", 0.0 to b.scale * 1.3, 1.0 to b.scale) + run("opacity", 0.0 to 0.0, 0.4 to b.opacity) },
        Anim("Bounce in", "Bounce") { b -> run("scale", 0.0 to 0.0, 0.5 to b.scale * 1.2, 0.7 to b.scale * 0.9, 0.85 to b.scale * 1.05, 1.0 to b.scale) },
        Anim("Drop", "Bounce") { b -> run("offsetY", 0.0 to b.y - 1.0, 0.6 to b.y + 0.06, 0.8 to b.y - 0.03, 1.0 to b.y) },
        Anim("Spring", "Bounce") { b -> run("offsetX", 0.0 to b.x - 1.0, 0.6 to b.x + 0.08, 0.8 to b.x - 0.04, 1.0 to b.x) },
        Anim("Shake in", "Shake") { b ->
            (0..10).map { i -> Triple("offsetX", i / 10.0, b.x + (if (i % 2 == 0) 1 else -1) * 0.05 * (1.0 - i / 10.0)) } + run("opacity", 0.0 to 0.0, 0.3 to b.opacity)
        },
        Anim("Rock in", "Shake") { b -> run("rotation", 0.0 to b.rotation - 15, 0.25 to b.rotation + 12, 0.5 to b.rotation - 8, 0.75 to b.rotation + 4, 1.0 to b.rotation) },
        Anim("Fade up", "Basic") { b -> run("offsetY", 0.0 to b.y + 0.06, 1.0 to b.y) + run("opacity", 0.0 to 0.0, 1.0 to b.opacity) },
        Anim("Grow", "Basic") { b -> run("scale", 0.0 to b.scale * 0.85, 1.0 to b.scale) + run("opacity", 0.0 to 0.0, 0.7 to b.opacity) },
        Anim("Shrink in", "Basic") { b -> run("scale", 0.0 to b.scale * 1.25, 1.0 to b.scale) + run("opacity", 0.0 to 0.0, 0.7 to b.opacity) },
        Anim("Float in", "Basic") { b -> run("offsetY", 0.0 to b.y + 0.12, 0.7 to b.y - 0.01, 1.0 to b.y) + run("opacity", 0.0 to 0.0, 0.5 to b.opacity) },
        Anim("Glide", "Slide") { b -> run("offsetX", 0.0 to b.x - 0.3, 1.0 to b.x) + run("opacity", 0.0 to 0.0, 0.6 to b.opacity) },
        Anim("Slide in corner", "Slide") { b -> run("offsetX", 0.0 to b.x - 0.7, 1.0 to b.x) + run("offsetY", 0.0 to b.y + 0.7, 1.0 to b.y) },
        Anim("Zoom spin", "Spin") { b -> run("scale", 0.0 to b.scale * 2.0, 1.0 to b.scale) + run("rotation", 0.0 to b.rotation + 90, 1.0 to b.rotation) + run("opacity", 0.0 to 0.0, 0.5 to b.opacity) },
        Anim("Tumble", "Spin") { b -> run("rotation", 0.0 to b.rotation + 720, 1.0 to b.rotation) + run("scale", 0.0 to 0.0, 1.0 to b.scale) },
        Anim("Swing in", "Spin") { b -> run("rotation", 0.0 to b.rotation - 45, 0.55 to b.rotation + 10, 0.8 to b.rotation - 4, 1.0 to b.rotation) + run("opacity", 0.0 to 0.0, 0.4 to b.opacity) },
        Anim("Elastic", "Bounce") { b -> run("scale", 0.0 to 0.0, 0.35 to b.scale * 1.25, 0.55 to b.scale * 0.85, 0.75 to b.scale * 1.08, 0.9 to b.scale * 0.97, 1.0 to b.scale) },
        Anim("Pop up", "Bounce") { b -> run("offsetY", 0.0 to b.y + 0.3, 0.6 to b.y - 0.04, 1.0 to b.y) + run("scale", 0.0 to b.scale * 0.6, 0.6 to b.scale * 1.05, 1.0 to b.scale) },
        Anim("Wiggle in", "Shake") { b ->
            run("rotation", 0.0 to b.rotation - 10, 0.2 to b.rotation + 8, 0.4 to b.rotation - 6, 0.6 to b.rotation + 4, 0.8 to b.rotation - 2, 1.0 to b.rotation) +
                run("scale", 0.0 to b.scale * 0.8, 1.0 to b.scale)
        },
    )

    private fun inNamed(name: String) = IN.first { it.name == name }

    val OUT = listOf(
        backwards("Fade out", inNamed("Fade in")),
        backwards("Zoom in", inNamed("Zoom out")),
        backwards("Zoom out", inNamed("Zoom in")),
        backwards("Sink", inNamed("Rise")),
        backwards("Pop out", inNamed("Pop")),
        backwards("Slide right", inNamed("Slide left")),
        backwards("Slide left", inNamed("Slide right")),
        backwards("Slide up", inNamed("Slide down")),
        backwards("Slide down", inNamed("Slide up")),
        backwards("Swipe out", inNamed("Swipe in")),
        backwards("Rotate", inNamed("Rotate")),
        backwards("Spin out", inNamed("Spin in")),
        backwards("Twist out", inNamed("Twist")),
        backwards("Bounce out", inNamed("Bounce in")),
        backwards("Fly up", inNamed("Drop")),
        backwards("Spring out", inNamed("Spring")),
        backwards("Shake out", inNamed("Shake in")),
        backwards("Rock out", inNamed("Rock in")),
        backwards("Fade down", inNamed("Fade up")),
        backwards("Shrink", inNamed("Grow")),
        backwards("Grow out", inNamed("Shrink in")),
        backwards("Float out", inNamed("Float in")),
        backwards("Glide out", inNamed("Glide")),
        backwards("Slide out corner", inNamed("Slide in corner")),
        backwards("Zoom spin out", inNamed("Zoom spin")),
        backwards("Tumble out", inNamed("Tumble")),
        backwards("Swing out", inNamed("Swing in")),
        backwards("Elastic out", inNamed("Elastic")),
        backwards("Pop down", inNamed("Pop up")),
        backwards("Wiggle out", inNamed("Wiggle in")),
    )

    val COMBO = listOf(
        Anim("Drift", "Basic") { b -> run("scale", 0.0 to b.scale, 1.0 to b.scale * 1.15) },
        Anim("Float", "Basic") { b -> run("offsetY", 0.0 to b.y, 0.25 to b.y - 0.03, 0.5 to b.y, 0.75 to b.y + 0.03, 1.0 to b.y) },
        Anim("Pulse", "Basic") { b -> run("scale", 0.0 to b.scale, 0.25 to b.scale * 1.08, 0.5 to b.scale, 0.75 to b.scale * 1.08, 1.0 to b.scale) },
        Anim("Heartbeat", "Basic") { b -> (0..8).map { i -> Triple("scale", i / 8.0, b.scale * if (i % 2 == 1) 1.12 else 1.0) } },
        Anim("Swing", "Motion") { b -> run("rotation", 0.0 to b.rotation - 8, 0.25 to b.rotation + 8, 0.5 to b.rotation - 8, 0.75 to b.rotation + 8, 1.0 to b.rotation) },
        Anim("Wobble", "Motion") { b ->
            run("rotation", 0.0 to b.rotation, 0.25 to b.rotation + 5, 0.5 to b.rotation - 5, 0.75 to b.rotation + 5, 1.0 to b.rotation) +
                run("scale", 0.0 to b.scale, 0.25 to b.scale * 1.04, 0.5 to b.scale, 0.75 to b.scale * 1.04, 1.0 to b.scale)
        },
        Anim("Bounce", "Motion") { b -> (0..8).map { i -> Triple("offsetY", i / 8.0, b.y - if (i % 2 == 1) 0.06 else 0.0) } },
        Anim("Shake", "Motion") { b -> (0..10).map { i -> Triple("offsetX", i / 10.0, b.x + if (i % 2 == 0) 0.0 else if (i % 4 == 1) 0.015 else -0.015) } },
        Anim("Spin", "Motion") { b -> run("rotation", 0.0 to b.rotation, 1.0 to b.rotation + 360) },
        Anim("Sway", "Motion") { b -> run("offsetX", 0.0 to b.x, 0.25 to b.x - 0.02, 0.5 to b.x, 0.75 to b.x + 0.02, 1.0 to b.x) },
        Anim("Tilt", "Motion") { b -> run("rotation", 0.0 to b.rotation, 0.25 to b.rotation - 4, 0.5 to b.rotation, 0.75 to b.rotation + 4, 1.0 to b.rotation) },
        Anim("Orbit", "Motion") { b ->
            (0..8).map { i -> Triple("offsetX", i / 8.0, b.x + 0.02 * kotlin.math.cos(i / 8.0 * 2 * Math.PI)) } +
                (0..8).map { i -> Triple("offsetY", i / 8.0, b.y + 0.02 * kotlin.math.sin(i / 8.0 * 2 * Math.PI)) }
        },
        Anim("Zoom pulse", "Basic") { b -> run("scale", 0.0 to b.scale, 0.5 to b.scale * 1.15, 1.0 to b.scale) },
        Anim("Jump", "Motion") { b ->
            run("offsetY", 0.0 to b.y, 0.2 to b.y - 0.08, 0.4 to b.y, 0.5 to b.y, 0.7 to b.y - 0.08, 0.9 to b.y, 1.0 to b.y)
        },
    )

    val LOOP: List<Anim> = COMBO.filter { it.name != "Drift" } + listOf(
        Anim("Blink", "Basic") { b -> run("opacity", 0.0 to b.opacity, 0.5 to b.opacity * 0.2, 1.0 to b.opacity) },
        Anim("Breathe", "Basic") { b -> run("scale", 0.0 to b.scale, 0.5 to b.scale * 0.92, 1.0 to b.scale) + run("opacity", 0.0 to b.opacity, 0.5 to b.opacity * 0.7, 1.0 to b.opacity) },
    )

    val WORD_INS = listOf(
        Anim(WORD_IN, "Words") { _ -> emptyList() },
        Anim(WORD_KARAOKE, "Words") { _ -> emptyList() },
    )
    val WORD_NAMES = WORD_INS.map { it.name }.toSet()

    fun shelf(part: String, isText: Boolean): List<Anim> = when (part) {
        "in" -> if (isText) IN + WORD_INS else IN
        "out" -> OUT
        "combo" -> if (isText) LOOP else COMBO
        "loop" -> LOOP
        else -> emptyList()
    }

    fun find(part: String, name: String, isText: Boolean): Anim? = shelf(part, isText).firstOrNull { it.name.equals(name, true) }

    fun catalogJson(): JSONArray {
        val all = JSONArray()
        for (part in listOf("in", "out", "combo", "loop")) {
            for (anim in shelf(part, isText = true)) {
                val props = LinkedHashSet<String>()
                val sample = Base(1.0, 0.0, 0.0, 0.0, 1.0)
                anim.keys(sample).forEach { props.add(it.first) }
                if (part == "in" && anim.name in WORD_NAMES) props.add("wordReveal")
                all.put(JSONObject()
                    .put("part", part)
                    .put("name", anim.name)
                    .put("category", anim.category)
                    .put("properties", JSONArray(props.toList())))
            }
        }
        return all
    }

    /** Mirrors AnimationPanel.apply(): the same keys, word reveal and saved selection. */
    fun plan(
        clipId: String,
        clip: JSONObject,
        existing: JSONObject,
        chosen: Map<String, Chosen?>,
        maxSeconds: Double,
        isText: Boolean,
    ): Plan {
        val base = Base(
            clip.optDouble("scale", 1.0), clip.optDouble("offsetX", 0.0), clip.optDouble("offsetY", 0.0),
            clip.optDouble("rotation", 0.0), clip.optDouble("opacity", 1.0),
        )
        val commands = mutableListOf<JSONObject>()
        for (property in listOf("opacity", "scale", "offsetX", "offsetY", "rotation")) {
            commands += JSONObject().put("op", "clearClipKeys").put("clipId", clipId).put("property", property)
        }

        fun lay(anim: Anim, from: Double, span: Double) {
            anim.keys(base).forEach { (property, at, value) ->
                commands += JSONObject().put("op", "setClipKey").put("clipId", clipId).put("property", property)
                    .put("at", (from + at * span).coerceIn(0.0, 1.0)).put("value", value)
                    .put("ease", JSONArray(listOf(0.42, 0.0, 0.58, 1.0)))
            }
        }

        val combo = chosen["combo"]?.let { find("combo", it.name, isText) }
        val loop = chosen["loop"]?.let { find("loop", it.name, isText) }
        val span = maxSeconds.coerceAtLeast(0.1)
        if (loop != null) {
            val rounds = (span / chosen.getValue("loop")!!.seconds.toDouble().coerceAtLeast(0.1)).toInt().coerceIn(1, 60)
            for (i in 0 until rounds) lay(loop, i.toDouble() / rounds, 1.0 / rounds)
        } else if (combo != null) {
            lay(combo, 0.0, 1.0)
        } else {
            var spanIn = chosen["in"]?.let { it.seconds / span } ?: 0.0
            var spanOut = chosen["out"]?.let { it.seconds / span } ?: 0.0
            if (spanIn + spanOut > 1.0) {
                val k = 1.0 / (spanIn + spanOut)
                spanIn *= k
                spanOut *= k
            }
            chosen["in"]?.let { find("in", it.name, isText) }?.let { lay(it, 0.0, spanIn.coerceAtLeast(0.01)) }
            chosen["out"]?.let { find("out", it.name, isText) }?.let { lay(it, 1.0 - spanOut, spanOut.coerceAtLeast(0.01)) }
        }

        val words = chosen["in"]?.name?.takeIf { it in WORD_NAMES }
        val chain = existing.optJSONArray("videoEffects") ?: JSONArray()
        val hadWords = (0 until chain.length()).any { chain.optJSONObject(it)?.optString("id") == WORDS }
        if (words != null || hadWords) {
            val next = JSONArray()
            if (words != null) {
                next.put(JSONObject().put("id", WORDS).put("params", JSONObject()
                    .put("span", chosen.getValue("in")!!.seconds.toDouble()).put("karaoke", if (words == WORD_KARAOKE) 1 else 0)))
            }
            val copy = JSONArray()
            for (i in 0 until chain.length()) {
                val entry = chain.optJSONObject(i) ?: continue
                if (entry.optString("id") != WORDS) copy.put(entry)
            }
            for (i in 0 until copy.length()) next.put(copy.opt(i))
            commands += JSONObject().put("op", "updateClip").put("clipId", clipId)
                .put("patch", JSONObject().put("videoEffects", next))
        }

        val all = JSONObject(existing.toString())
        val mine = JSONObject()
        fun keep(part: String) = chosen[part]?.let {
            mine.put(part, JSONObject().put("name", it.name).put("seconds", it.seconds))
        }
        listOf("in", "out", "combo", "loop").forEach(::keep)
        if (mine.length() == 0) all.remove(clipId) else all.put(clipId, mine)
        commands += JSONObject().put("op", "setTimelineExtra").put("key", ANIMATIONS_KEY)
            .put("value", if (all.length() == 0) JSONObject.NULL else all)
        return Plan(commands, all, "Applied native animation on $clipId.")
    }
}
