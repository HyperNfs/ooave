package io.github.artcraftandroid.capcraft.ai.knowledge

/** Small, searchable editing knowledge base. Native capability truth stays in EditorCapabilityCatalog. */
object AiKnowledge {
    data class Article(val id: String, val title: String, val tags: List<String>, val body: String)

    private val articles = listOf(
        Article(
            "animation-presets", "Native animation presets", listOf("animation", "entrance", "exit", "bounce", "slide", "fade", "zoom"),
            """Use list_animations to discover the real in, out, combo and loop presets from the editor's Animation tab, then set_clip_animation with the exact part and name. set_animation_duration changes timing without deleting the clip. remove_clip_animation removes its keys only. Presets are editable native keys, not baked video.""".trimIndent(),
        ),
        Article(
            "keyframe-sequences", "Keyframe workflow", listOf("keyframe", "keyframes", "ease", "interpolation", "position", "scale", "rotation", "opacity"),
            """For custom motion use set_keyframe_sequence with absolute at_seconds and exact values. set_clip_key adds one key; move_clip_key and clear_clip_key repair timing; clear_clip_keys removes a property. Use multiple properties in one batch for position plus opacity plus rotation. Keys remain editable and participate in undo/redo.""".trimIndent(),
        ),
        Article(
            "effects", "Effect chains", listOf("effect", "effects", "filter", "parameter", "camera", "shake", "blur", "glow"),
            """Always call list_effect_packages with kind effect, filter or audio before choosing an id. add_video_effect adds one validated package; set_effect_param changes a parameter; reorder_video_effect changes stack order; remove_video_effect removes one entry. Animate effect parameters with set_effect_key only after confirming the package exposes that key.""".trimIndent(),
        ),
        Article(
            "overlays", "Flashes and overlays", listOf("flash", "overlay", "white", "red", "shape", "pip", "blend", "opacity"),
            """add_flash creates a native editable shape clip for a full-frame colour flash. For picture-in-picture use import media, then add_image_overlay or add_video_overlay on a higher track. set_blend_mode, set_opacity and set_clip_transform control compositing; set_keyframe_sequence animates them. Never flatten overlays into the source clip.""".trimIndent(),
        ),
        Article(
            "timeline", "Timeline references and batches", listOf("timeline", "clip", "track", "selection", "batch", "trim", "split", "move"),
            """Resolve clips by exact id, visible title, text or selected reference before editing. inspect_timeline reports clip times, tracks, selection and playhead. Use batch for several dependent operations; the registry validates the whole batch before one native undo step. Destructive removals are shown as proposals for user approval.""".trimIndent(),
        ),
        Article(
            "audio", "Audio, beats and captions", listOf("audio", "music", "beat", "beats", "caption", "speech", "tts", "volume", "fade"),
            """detect_beats runs the native onset detector on a clip and stores marks; set_beats stores user-supplied marks. Use set_volume, set_fade and keyframes on volume for ducking. Native auto captions, lyrics and text to speech are real editor features: call list_speech_models then run_speech_job. They download models and run in the background; confirm that the project updated when complete.""".trimIndent(),
        ),
        Article(
            "timing", "Comedic timing and pacing", listOf("timing", "pacing", "comedy", "funny", "beat", "flash", "retention"),
            """Short flashes around 0.1-0.3 seconds read as impacts; longer flashes hide transitions. Place highlights on detected beats or spoken pauses, then vary intensity so repeated effects do not feel mechanical. Let cinematic shots breathe; reserve fast cuts and meme sounds for surprises and punchlines.""".trimIndent(),
        ),
        Article(
            "verification", "Verification stages", listOf("test", "preview", "save", "reopen", "export", "verify"),
            """A catalog entry is not an executed edit. Verify separately that an action validates, dispatches a native command, renders in preview, survives save/reopen and exports correctly. Only then claim that it works. Keep original media untouched and preserve undo/redo.""".trimIndent(),
        ),
    )

    fun topics(): String = articles.joinToString("\n") { "- ${it.id}: ${it.title}" }

    fun article(id: String): String = articles.firstOrNull { it.id.equals(id, true) }?.let { render(it, 1) }
        ?: "No knowledge article named $id"

    fun search(query: String, limit: Int = 3): String {
        val terms = tokenize(query)
        if (terms.isEmpty()) return "No search terms. Try animation, effect, flash, keyframe, audio, overlay, timing or verification."
        val matches = articles.map { article ->
            val haystack = "${article.id} ${article.title} ${article.tags.joinToString(" ")} ${article.body}".lowercase()
            val score = terms.sumOf { term ->
                val weight = if (article.title.lowercase().contains(term) || article.tags.any { it.contains(term) }) 3 else 1
                Regex.escape(term).toRegex().findAll(haystack).count() * weight
            }
            article to score
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(limit.coerceIn(1, 5))
        if (matches.isEmpty()) return "No editing knowledge matched: ${terms.joinToString(", ")}"
        return matches.joinToString("\n\n") { (article, score) -> render(article, score) }
    }

    private fun render(article: Article, score: Int) = "# ${article.title} (${article.id}, relevance $score)\n${article.body}"

    private fun tokenize(query: String): List<String> = query.lowercase()
        .split(Regex("[^a-z0-9]+"))
        .filter { it.length >= 3 }
        .distinct()
}
