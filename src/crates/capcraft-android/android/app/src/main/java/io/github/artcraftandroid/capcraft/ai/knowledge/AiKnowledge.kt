package io.github.artcraftandroid.capcraft.ai.knowledge

/** Searchable editing knowledge. Native capability truth stays in EditorCapabilityCatalog. */
object AiKnowledge {
    data class Article(val id: String, val title: String, val tags: List<String>, val body: String)

    data class Recipe(
        val id: String,
        val title: String,
        val tags: List<String>,
        val goal: String,
        val steps: List<String>,
        val verification: String,
        val cautions: String,
    )

    private val articles = listOf(
        Article(
            "animation-presets", "Native animation presets", listOf("animation", "entrance", "exit", "bounce", "slide", "fade", "zoom"),
            """Use list_animations to discover real in, out, combo and loop presets, then set_clip_animation with the exact part and name. set_animation_duration changes timing without deleting the clip. remove_clip_animation removes its keys only. Presets are editable native keys, not baked video.""".trimIndent(),
        ),
        Article(
            "keyframe-sequences", "Keyframe workflow", listOf("keyframe", "keyframes", "ease", "interpolation", "position", "scale", "rotation", "opacity"),
            """For custom motion use set_keyframe_sequence with absolute at_seconds and exact values. Keys need a starting value and an ending value; key positions set duration, and ease controls acceleration. Multiple properties in one batch keep position, scale and opacity in sync. move_clip_key and clear_clip_key repair timing; clear_clip_keys removes a property. Keys remain editable and participate in undo/redo. The Graph panel edits the curves between adjacent keys on selected video, image, text and shape clips.""".trimIndent(),
        ),
        Article(
            "effects", "Effect chains", listOf("effect", "effects", "filter", "parameter", "camera", "shake", "blur", "glow"),
            """Always call list_effect_packages with kind effect or audio before choosing an id. add_video_effect adds one validated package with native defaults; set_effect_param changes a parameter by value, delta or percent of its native range; reorder_video_effect changes stack order; remove_video_effect removes one entry. Animate effect parameters with set_effect_key only after confirming the package exposes that key.""".trimIndent(),
        ),
        Article(
            "overlays", "Flashes and overlays", listOf("flash", "overlay", "white", "red", "shape", "pip", "blend", "opacity"),
            """add_flash creates a native editable shape clip for a full-frame colour flash. For picture-in-picture import media, then add_image_overlay or add_video_overlay on a higher track. set_blend_mode, set_opacity and set_clip_transform control compositing; set_keyframe_sequence animates them. Never flatten overlays into the source clip.""".trimIndent(),
        ),
        Article(
            "timeline", "Timeline references and batches", listOf("timeline", "clip", "track", "selection", "batch", "trim", "split", "move"),
            """Resolve clips by exact id, visible title, text or selected reference before editing. inspect_timeline reports clip times, tracks, selection and playhead; analyze_timeline reports overlaps, gaps, empty tracks and timeline bounds. Use batch for dependent operations; the registry validates the whole batch before one native undo step. Destructive removals are shown as proposals for user approval.""".trimIndent(),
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

    /** Executable plans. They name actions and argument shapes, never proprietary assets. */
    private val recipes = listOf(
        Recipe("recipe-cinematic-zoom", "Smooth cinematic zoom", listOf("cinematic", "zoom", "smooth", "scale", "motion blur"),
            "A slow push-in that accelerates gently and settles.",
            listOf(
                "inspect_timeline to resolve the clip and its exact start_seconds/duration_seconds.",
                "batch: set_keyframe_sequence on the clip with property=scale, keys=[{at_seconds:start, value:current_or_1.0, ease:[0.42,0,0.58,1]}, {at_seconds:end, value:1.08..1.18}] and clear_existing=false.",
                "For motion, list_effect_packages(kind=effect), add_video_effect with a real blur id, then set_effect_param by percent only after checking the native range.",
                "Play the range and adjust end scale or key spacing; do not jump straight to a large scale.",
            ),
            "Two scale keys exist, the curve is eased, preview shows gradual movement, undo restores both keys.",
            "Never zoom VR footage heavily; prefer a subtle 1.02..1.06 push and preserve context."),
        Recipe("recipe-animated-text", "Animated text with entrance and exit", listOf("text", "title", "entrance", "exit", "animation"),
            "Editable text that arrives and leaves cleanly.",
            listOf(
                "add_text with text, at_seconds, duration_seconds and font_family from native defaults unless specified.",
                "list_animations(part=in) and list_animations(part=out); choose exact preset names.",
                "batch: set_clip_animation(part=in, name=...) and set_clip_animation(part=out, name=...).",
                "set_animation_duration if the preset timing is too fast or slow; check overlap with speech.",
            ),
            "Text clip remains editable, both animation key groups exist, preview shows entrance and exit, save/reopen preserves them.",
            "Do not stack a custom key on a preset property without inspecting its existing keys."),
        Recipe("recipe-camera-shake", "Camera shake with motion blur", listOf("shake", "camera", "impact", "motion blur", "offset"),
            "A short kinetic shake, not continuous drift.",
            listOf(
                "inspect_timeline to confirm the impact second and clip bounds.",
                "batch: set_keyframe_sequence on offsetX and on offsetY with 4..8 alternating small values around 0 (+/-0.005..0.02) inside 0.2..0.5s.",
                "list_effect_packages(kind=effect), add_video_effect with a real motion-blur id, set_effect_param by native range.",
                "End both offsets at 0 so the frame settles; verify the shake does not expose edges.",
            ),
            "Offset keys return to centre, blur is active only on the shake clip, preview is readable.",
            "Avoid large offsets and rapid shakes in VR or long cinematic shots."),
        Recipe("recipe-beat-flashes", "Beat-synchronised flashes", listOf("beat", "flash", "rhythm", "impact", "sync"),
            "Flashes placed on real detected beats.",
            listOf(
                "detect_beats on the music clip, then at_beat with chosen indices to get concrete at_seconds values.",
                "Use those numbers in add_flash calls; do not pass beat indices as seconds.",
                "Vary duration 0.1..0.3s and colour; batch several flashes once times are known.",
                "Play with sound and remove flashes that fight the beat or repeat mechanically.",
            ),
            "Flash clip starts match stored beat times, preview/audio sync is audible, undo removes the batch.",
            "detect_beats is onset detection, not guaranteed musical bar detection."),
        Recipe("recipe-transitions", "Professional transitions", listOf("transition", "dissolve", "cut", "polish"),
            "A deliberate cut-in transition with audio continuity.",
            listOf(
                "inspect_timeline to identify the incoming clip and outgoing neighbour.",
                "list_effect_packages(kind=transition), then set_transition with an exact id and a short duration_seconds.",
                "Use set_fade on the outgoing audio when needed; match_loudness keeps dialogue/ambience consistent.",
                "Preview the junction; if it stalls, shorten the transition rather than stacking more effects.",
            ),
            "Transition id exists in the native catalogue, junction renders, audio does not clip.",
            "Transitions are clip cut-in properties; they are not generic global effects."),
        Recipe("recipe-animated-overlay", "Animated overlay", listOf("overlay", "pip", "sticker", "opacity", "scale"),
            "A picture-in-picture or sticker that enters, holds and exits.",
            listOf(
                "Import media first if needed, then add_image_overlay or add_video_overlay at a concrete second on a higher track.",
                "set_clip_transform for placement/scale, set_blend_mode and set_opacity for compositing.",
                "batch set_keyframe_sequence on opacity (0->1->1->0) and on scale if a pop-in is wanted.",
                "set_clip_animation(part=combo) may replace hand keys; do not use both blindly.",
            ),
            "Overlay is a separate editable clip, no flattened pixels, preview shows entrance and exit.",
            "Check that the overlay does not cover important gameplay context."),
        Recipe("recipe-multitrack", "Complex multi-track edit", listOf("multi-track", "tracks", "rearrange", "overlay", "timeline"),
            "Safe rearrangement across tracks.",
            listOf(
                "analyze_timeline first; read overlaps, gaps, empty tracks and audio relationships.",
                "Use batch with move_clips using clip ids and exact track names/ids, then trim_clip or split_clips as needed.",
                "addTrack or setTrackFlag only when a new lane or visibility/mute state is actually required.",
                "analyze_timeline again after apply to confirm the intended gaps/overlaps changed.",
            ),
            "No unintended overlaps, clips sit on expected tracks, undo/redo returns the previous arrangement.",
            "Do not remove tracks or clips without user approval."),
        Recipe("recipe-color-grade", "Color grading workflow", listOf("color", "grade", "filter", "look", "adjust"),
            "A restrained native grade rather than a stack of random filters.",
            listOf(
                "list_effect_packages(kind=filter) for color packages; choose one look.",
                "add_video_effect with that id and its native defaults, then set_effect_param by percent for 1..3 meaningful controls.",
                "Use reorder_video_effect only if stacking is intentional; remove conflicting looks.",
                "Check a bright and a dark part of the clip in preview; keep skin/game UI readable.",
            ),
            "One coherent look chain, parameter values inside native ranges, preview exposure is usable.",
            "Do not promise a LUT or curve that the native package does not expose."),
        Recipe("recipe-audio-mix", "Audio mixing and ducking", listOf("duck", "ducking", "mix", "loudness", "fade", "audio"),
            "Dialogue/game audio stays clear under music.",
            listOf(
                "detect_beats or inspect the timeline to find the exact duck point.",
                "duck_volume on the music clip with at_seconds, duration_seconds, fade_seconds and level around 0.2..0.35.",
                "set_fade on music in/out; match_loudness for comparable clips; set_volume for broad level fixes.",
                "Play the passage; reduce depth if it pumps, and keep original levels recoverable by undo.",
            ),
            "Volume keys dip and restore, no clipping, undo returns prior audio state.",
            "duck_volume is deterministic keyframe ducking, not automatic sidechain detection."),
        Recipe("recipe-mask-tracking", "Masking and native tracking", listOf("mask", "tracking", "cutout", "overlay", "segmentation"),
            "Use native mask/patch tracking without claiming semantic recognition.",
            listOf(
                "inspect_timeline to choose the overlay and the footage below it.",
                "add_image_overlay or add_video_overlay, then set_mask with fraction x/y/width/height; animate maskX/maskY/maskWidth/maskHeight if needed.",
                "run_speech_job(job=track_object, x, y) for a selected overlay to follow a fixed point, or job=track_camera for a video.",
                "Check the tracked result; adjust point/mask and re-run rather than adding unrelated effects.",
            ),
            "Mask stays editable, tracker job completes, overlay follows the point in preview.",
            "Native trackers follow points/patches; they do not recognise named people or objects."),
    )

    fun topics(): String = (articles.map { "- ${it.id}: ${it.title}" } + recipes.map { "- ${it.id}: ${it.title}" }).joinToString("\n")

    fun article(id: String): String =
        articles.firstOrNull { it.id.equals(id, true) }?.let { render(it, 1) }
            ?: recipes.firstOrNull { it.id.equals(id, true) }?.let(::render)
            ?: "No knowledge article named $id"

    fun search(query: String, limit: Int = 3): String {
        val terms = tokenize(query)
        if (terms.isEmpty()) return "No search terms. Try animation, effect, flash, keyframe, zoom, audio, overlay, timing or verification."
        val scored = (articles.map { article ->
            val haystack = "${article.id} ${article.title} ${article.tags.joinToString(" ")} ${article.body}".lowercase()
            article to score(terms, haystack, article.title, article.tags)
        } + recipes.map { recipe ->
            val haystack = "${recipe.id} ${recipe.title} ${recipe.tags.joinToString(" ")} ${recipe.goal} ${recipe.steps.joinToString(" ")} ${recipe.cautions}".lowercase()
            recipe to score(terms, haystack, recipe.title, recipe.tags)
        }).filter { it.second > 0 }.sortedByDescending { it.second }.take(limit.coerceIn(1, 5))
        if (scored.isEmpty()) return "No editing knowledge matched: ${terms.joinToString(", ")}"
        return scored.joinToString("\n\n") { (item, score) ->
            when (item) {
                is Article -> render(item, score)
                is Recipe -> render(item)
                else -> ""
            }
        }
    }

    private fun score(terms: List<String>, haystack: String, title: String, tags: List<String>): Int =
        terms.sumOf { term ->
            val weight = if (title.lowercase().contains(term) || tags.any { it.contains(term) }) 3 else 1
            Regex.escape(term).toRegex().findAll(haystack).count() * weight
        }

    private fun render(article: Article, score: Int) = "# ${article.title} (${article.id}, relevance $score)\n${article.body}"

    private fun render(recipe: Recipe) = """
        # ${recipe.title} (${recipe.id}, executable recipe)
        Goal: ${recipe.goal}
        Steps:
        ${recipe.steps.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n")}
        Verify: ${recipe.verification}
        Cautions: ${recipe.cautions}
    """.trimIndent()

    private fun tokenize(query: String): List<String> = query.lowercase()
        .split(Regex("[^a-z0-9]+"))
        .filter { it.length >= 3 }
        .distinct()
}
