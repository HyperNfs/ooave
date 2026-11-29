package io.github.artcraftandroid.capcraft.ai.edits

import io.github.artcraftandroid.capcraft.core.packages
import io.github.artcraftandroid.capcraft.engine.NativeAnimations
import org.json.JSONArray
import org.json.JSONObject

/**
 * Safe bridge from AI/MCP callers to CapCraft's validated native commands.
 * The registry validates every parameter and returns JSON. It never writes
 * project files: callers execute [commands] through MobileSession.apply/applyBatch.
 */
object EditorActionRegistry {
    data class Result(
        val ok: Boolean,
        val commands: List<JSONObject> = emptyList(),
        val feedback: String = "",
        val error: String? = null,
        val deferred: Deferred? = null,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("ok", ok)
            .put("commands", JSONArray(commands))
            .put("feedback", feedback)
            .put("error", error ?: JSONObject.NULL)
    }

    /** Work that cannot be expressed as a native command; the panel dispatches it and reports completion. */
    data class Deferred(val kind: Kind, val call: JSONObject) {
        enum class Kind { AI_JOB, LOUDNESS, DUPLICATE, FREEZE }
    }

    data class Context(
        val clips: List<AiEditPlanner.ClipInfo> = emptyList(),
        val tracks: List<AiEditPlanner.TrackInfo> = emptyList(),
        val selectedId: String? = null,
        val selectedIds: List<String> = emptyList(),
        /** Object explicitly attached to the AI panel; takes precedence for “this/it/attached”. */
        val attachedId: String? = null,
        val playheadSeconds: Double = 0.0,
        val clipJson: Map<String, JSONObject> = emptyMap(),
        val timelineExtra: JSONObject = JSONObject(),
        val timelineId: String? = null,
        val rowFlags: List<RowFlags> = emptyList(),
        val clipDetails: Map<String, ClipDetails> = emptyMap(),
        val projectPath: String = "",
        val beatDetector: ((String, String, Long, Long, Boolean) -> List<Long>)? = null,
        val matchLoudness: ((String, Boolean) -> Unit)? = null,
    )

    data class RowFlags(val muted: Boolean = false, val visible: Boolean = true, val allVideos: Boolean = false)
    data class ClipDetails(
        val mediaId: String = "", val path: String = "", val sourceStartSeconds: Double = 0.0,
        val mediaDurationSeconds: Double = 0.0, val speed: Double = 1.0, val volume: Double = 1.0,
        val fadeInSeconds: Double = 0.0, val fadeOutSeconds: Double = 0.0, val audible: Boolean = true,
        val muted: Boolean = false, val effectId: String = "", val transitionId: String = "",
        val transitionSeconds: Double = 0.0, val keysSeconds: List<Double> = emptyList(),
    )

    val actions: List<String> = EditorCapabilityCatalog.actions

    /** Native clip properties that accept editable keys; kept in sync with canonicalProperty. */
    val animatableProperties: List<String> = listOf(
        "scale", "offsetX", "offsetY", "rotation", "opacity", "volume",
        "maskX", "maskY", "maskWidth", "maskHeight", "maskRotation", "maskRoundness", "maskFeather",
    )

    /** JVM unit tests have no loaded JNI library; inject package metadata there. */
    internal data class Param(val key: String, val label: String, val min: Double, val max: Double, val default: Double, val step: Double, val unit: String)
    internal data class Package(val id: String, val name: String, val kind: String, val category: String,
        val shelves: List<String>, val intensity: String, val params: List<Param>)
    internal var packagesOverride: ((String) -> List<Package>)? = null
    internal var documentOverride: (() -> String)? = null

    private fun nativePackages(kind: String): List<Package> = packagesOverride?.invoke(kind) ?: packages(kind).map { p ->
        Package(p.id, p.name, p.kind, p.category, p.shelves, p.intensity,
            p.params.map { Param(it.key, it.label, it.min, it.max, it.default, it.step, it.unit) })
    }

    fun execute(action: String, args: JSONObject, context: Context): Result = try {
        when (action) {
            "mcp_call" -> throw IllegalArgumentException("mcp_call must be executed by the AI panel")
            "list_capabilities" -> Result(true, feedback = EditorCapabilityCatalog.catalogueJson().toString())
            "describe_capability" -> {
                val name = args.optionalString("name") ?: throw IllegalArgumentException("name is required")
                val found = EditorCapabilityCatalog.find(name)
                    ?: throw IllegalArgumentException("Unknown capability: $name")
                Result(true, feedback = found.schema().toString())
            }
            "explain" -> Result(true, feedback = args.optionalString("message") ?: "")
            "list_editing_topics" -> Result(true, feedback = io.github.artcraftandroid.capcraft.ai.knowledge.AiKnowledge.topics())
            "search_editing_knowledge" -> Result(true, feedback = io.github.artcraftandroid.capcraft.ai.knowledge.AiKnowledge.search(
                args.optionalString("query") ?: throw IllegalArgumentException("query is required"),
                args.optInt("limit", 3)))
            "get_editing_article" -> Result(true, feedback = io.github.artcraftandroid.capcraft.ai.knowledge.AiKnowledge.article(
                args.optionalString("id") ?: throw IllegalArgumentException("id is required")))
            "batch" -> executeBatch(args.optJSONArray("calls") ?: throw IllegalArgumentException("calls is required"), context)
            "native_command" -> nativeCommand(args)
            action if action in EditorCapabilityCatalog.nativeOps -> nativeCommand(
                JSONObject().put("op", action).put("args", args)
            )
            "set_clip_key" -> keyCommand("setClipKey", args, context, withAt = true, withValue = true, withEase = true)
            "set_keyframe_sequence" -> setKeyframeSequence(args, context)
            "move_clip_key" -> moveClipKey(args, context)
            "clear_clip_key" -> keyCommand("clearClipKey", args, context, withAt = true)
            "clear_clip_keys" -> keyCommand("clearClipKeys", args, context)
            "set_effect_key" -> effectKeyCommand("setEffectKey", args, context, withAt = true, withValue = true, withEase = true)
            "clear_effect_key" -> effectKeyCommand("clearEffectKey", args, context, withAt = true)
            "clear_effect_keys" -> effectKeyCommand("clearEffectKeys", args, context)
            "set_speed_ramp" -> setSpeedRamp(args, context)
            "list_animations" -> listAnimations(args)
            "set_clip_animation" -> setClipAnimation(args, context)
            "set_animation_duration" -> setAnimationDuration(args, context)
            "remove_clip_animation" -> removeClipAnimation(args, context)
            "list_effect_packages" -> listEffectPackages(args)
            "set_video_effects" -> patchArray("videoEffects", args, context, "video effects", "effects")
            "set_audio_filters" -> patchArray("filters", args, context, "audio filters", "filters")
            "add_video_effect" -> addFilter(args, context, "videoEffects")
            "add_audio_filter" -> addFilter(args, context, "filters")
            "remove_video_effect" -> removeFilter(args, context, "videoEffects")
            "remove_audio_filter" -> removeFilter(args, context, "filters")
            "reorder_video_effect" -> reorderFilter(args, context)
            "set_effect_param" -> setEffectParam(args, context)
            "add_effect_layer" -> addEffectLayer(args)
            "set_transition" -> setTransition(args, context)
            "set_blend_mode" -> patchText("blend", args, context)
            "set_opacity" -> patchNumber("opacity", args, context, 0.0..1.0)
            "set_mask" -> setMask(args, context)
            "clear_mask" -> Result(true, listOf(cmd("updateClip").put("clipId", resolve(args.optionalString("clip_id") ?: "selected", context).id).put("patch", JSONObject().put("mask", JSONObject.NULL))), "Clears the mask.")
            "add_clip" -> addClip(args)
            "add_media" -> addMedia(args)
            "add_image_overlay", "add_video_overlay" -> addClip(args)
            "add_flash" -> addFlash(args)
            "set_clip_speed" -> setSpeed(args, context)
            "frame_clip" -> frameClip(args, context)
            "merge_clips" -> mergeClips(args, context)
            "add_track" -> Result(true, listOf(cmd("addTrack").put("bottom", args.optBoolean("bottom", false))), "Adds a new track.")
            "detach_audio" -> idCommand("detachAudio", args, context, "Detaches audio.")
            "reattach_audio" -> idCommand("reattachAudio", args, context, "Reattaches audio.")
            "set_beats" -> setBeats(args, context)
            "detect_beats" -> detectBeats(args, context)
            "at_beat" -> atBeat(args, context)
            "add_clips_in_sequence" -> addClipsInSequence(args)
            "replace_clip_media" -> replaceClipMedia(args, context)
            "match_loudness" -> {
                val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
                Result(true, feedback = "Matching other clips to ${clip.id}...",
                    deferred = Deferred(Deferred.Kind.LOUDNESS, JSONObject().put("clip_id", clip.id).put("on", args.optBoolean("on", true))))
            }
            "list_speech_models" -> listSpeechModels(args)
            "run_speech_job" -> Result(true, feedback = "The AI panel will start this native speech job in the background.",
                deferred = Deferred(Deferred.Kind.AI_JOB, args))
            "set_timeline_background" -> setTimelineBackground(args)
            "set_timeline_linkage" -> setTimelineLinkage(args)
            "set_canvas" -> setCanvas(args, context)
            "set_text_style" -> setTextStyle(args, context)
            "set_clip_name" -> patchText("name", args, context)
            "set_clip_crop" -> setClipCrop(args, context)
            "set_preserve_pitch" -> patchBoolean("preservePitch", args, context)
            "set_muted" -> patchBoolean("muted", args, context)
            "set_flip" -> setFlip(args, context)
            "set_audio_stream" -> setAudioStream(args, context)
            "clear_text" -> clearText(args, context)
            "style_text_range" -> styleTextRange(args, context)
            "clear_text_styles" -> clearTextStyles(args, context)
            "set_clip_cutout" -> setCutout(args, context)
            "set_clip_stabilize" -> setStabilize(args, context)
            "add_cutout_stroke" -> addCutoutStroke(args, context)
            "inspect_timeline" -> Result(true, feedback = describeTimeline(context))
            "analyze_timeline" -> Result(true, feedback = analyzeTimeline(context).toString())
            "inspect_project" -> Result(true, feedback = inspectProject())
            "inspect_footage" -> inspectFootage(args, context)
            "select_clip" -> selectClip(args, context)
            "add_text" -> addText(args, context)
            "add_shape" -> addShape(args)
            "move_clips" -> moveClips(args, context)
            "set_clip_transform" -> setClipTransform(args, context)
            "trim_clip" -> trimClip(args, context)
            "split_clips" -> splitClips(args, context)
            "remove_clips" -> removeClips(args, context)
            "move_track" -> moveTrack(args, context)
            "remove_track" -> removeTrack(args, context)
            "set_track_flag" -> setTrackFlag(args, context)
            "set_volume" -> setVolume(args, context)
            "set_fade" -> setFade(args, context)
            "duck_volume" -> duckVolume(args, context)
            "duplicate_clip" -> {
                val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
                Result(true, feedback = "Duplicating ${clip.id}...", deferred = Deferred(Deferred.Kind.DUPLICATE, JSONObject().put("clip_id", clip.id)))
            }
            "freeze_frame" -> {
                val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
                val at = (args.number("at_seconds", clip.startSeconds + clip.durationSeconds / 2.0) * 1_000_000.0).toLong()
                Result(true, feedback = "Freezing a frame of ${clip.id}...", deferred = Deferred(Deferred.Kind.FREEZE, JSONObject().put("clip_id", clip.id).put("at_us", at)))
            }
            else -> Result(false, error = "Unsupported action: $action")
        }
    } catch (e: IllegalArgumentException) {
        Result(false, error = e.message ?: "Invalid action arguments")
    } catch (e: Exception) {
        Result(false, error = "Could not read action arguments: ${e.message}")
    }

    fun executeBatch(calls: JSONArray, context: Context): Result {
        if (calls.length() == 0) return Result(false, error = "No actions supplied")
        if (calls.length() > 50) return Result(false, error = "At most 50 actions per batch")
        val commands = mutableListOf<JSONObject>()
        val feedback = mutableListOf<String>()
        var deferred: Deferred? = null
        for (i in 0 until calls.length()) {
            val call = calls.getJSONObject(i)
            val result = execute(call.optString("action"), call.optJSONObject("arguments") ?: JSONObject(), context)
            if (!result.ok) return Result(false, error = "Action ${i + 1}: ${result.error}")
            if (result.commands.isEmpty() && actionIsSideEffect(call.optString("action"))) {
                return Result(false, error = "Action ${i + 1} produced no edit")
            }
            commands.addAll(result.commands)
            feedback.add(result.feedback)
            result.deferred?.let { deferred = it }
        }
        return Result(true, commands, feedback.joinToString(" "), deferred = deferred)
    }

    /** Selection is UI state, not a native command; executed only after all edits commit. */
    fun selectionOf(action: String, args: JSONObject): String? =
        if (action == "select_clip") args.optionalString("clip_id") else null

    private fun actionIsSideEffect(action: String) = action !in setOf(
        "inspect_timeline", "analyze_timeline", "select_clip", "list_capabilities", "describe_capability", "explain",
        "list_editing_topics", "search_editing_knowledge", "get_editing_article",
        "list_animations", "list_effect_packages", "mcp_call",
        "list_speech_models", "run_speech_job", "inspect_footage", "inspect_project", "match_loudness", "at_beat",
        "track_object", "track_camera", "duplicate_clip", "freeze_frame",
    )

    private fun inspectProject(): String {
        val raw = documentOverride?.invoke() ?: return "Project document is unavailable."
        val doc = runCatching { JSONObject(raw) }.getOrNull() ?: return "Project document could not be read."
        val out = JSONObject()
        val active = doc.optString("activeTimelineId")
        out.put("active_timeline_id", active)
        val timelines = doc.optJSONArray("timelines") ?: JSONArray()
        out.put("timelines", JSONArray().also { list ->
            for (i in 0 until timelines.length()) {
                val t = timelines.optJSONObject(i) ?: continue
                list.put(JSONObject().put("id", t.optString("id"))
                    .put("name", t.optString("name", t.optString("id")))
                    .put("active", t.optString("id") == active)
                    .put("track_count", t.optJSONArray("tracks")?.length() ?: 0)
                    .put("clip_count", t.optJSONArray("clips")?.length() ?: 0))
            }
        })
        out.put("media_count", (doc.optJSONArray("media") ?: JSONArray()).length())
        out.put("has_extra", doc.has("extra"))
        return out.toString()
    }

    private const val BEATS_KEY = "capcraftBeats"

    private fun cmd(op: String) = JSONObject().put("op", op)

    private fun listAnimations(args: JSONObject): Result {
        val all = NativeAnimations.catalogJson()
        val part = args.optionalString("part")
        if (part == null) return Result(true, feedback = all.toString())
        val filtered = JSONArray()
        for (i in 0 until all.length()) {
            val a = all.getJSONObject(i)
            if (a.optString("part") == part) filtered.put(a)
        }
        return Result(true, feedback = filtered.toString())
    }

    private fun animationParts(context: Context, args: JSONObject, clipId: String): Set<String> {
        val part = args.optionalString("part")
        if (part != null) return setOf(part)
        val json = context.timelineExtra.optJSONObject(NativeAnimations.ANIMATIONS_KEY)?.optJSONObject(clipId)
            ?: return setOf("combo")
        return json.keys().asSequence().toSet()
    }

    private fun clipIdIsText(context: Context, clipId: String) =
        context.clips.firstOrNull { it.id == clipId }?.kind?.equals("text", true) == true ||
            context.clipJson[clipId]?.has("text") == true

    private fun currentAnimations(context: Context): JSONObject =
        context.timelineExtra.optJSONObject(NativeAnimations.ANIMATIONS_KEY) ?: JSONObject()

    private fun setClipAnimation(args: JSONObject, context: Context): Result {
        val clipId = resolve(args.optionalString("clip_id") ?: "selected", context).id
        val part = args.optionalString("part") ?: throw IllegalArgumentException("part is required")
        val name = args.optionalString("name") ?: throw IllegalArgumentException("name is required")
        val isText = clipIdIsText(context, clipId)
        val anim = NativeAnimations.find(part, name, isText)
            ?: throw IllegalArgumentException("Unknown $part animation: $name")
        val maxSeconds = (context.clips.firstOrNull { it.id == clipId }?.durationSeconds ?: 3.0).coerceAtLeast(0.1)
        val default = when (part) {
            "combo" -> maxSeconds
            "loop" -> minOf(1.0, maxSeconds)
            else -> minOf(0.5, maxSeconds)
        }
        val seconds = args.optionalDouble("duration_seconds") ?: default
        require(seconds in 0.1..maxSeconds) { "duration_seconds must be 0.1..$maxSeconds" }
        val chosen = NativeAnimations.Chosen(anim.name, seconds.toFloat())
        val parts = mutableMapOf<String, NativeAnimations.Chosen?>("in" to null, "out" to null, "combo" to null, "loop" to null)
        val current = currentAnimations(context).optJSONObject(clipId)
        for (p in parts.keys) {
            current?.optJSONObject(p)?.let { old ->
                parts[p] = NativeAnimations.Chosen(old.optString("name"), old.optDouble("seconds", 0.5).toFloat())
            }
        }
        parts[part] = chosen
        if (part == "in" || part == "out") { parts["combo"] = null; parts["loop"] = null }
        if (part == "combo" || part == "loop") { parts["in"] = null; parts["out"] = null }
        val plan = NativeAnimations.plan(clipId, context.clipJson[clipId] ?: JSONObject(), currentAnimations(context), parts, maxSeconds, isText)
        return Result(true, plan.commands, plan.feedback)
    }

    private fun setAnimationDuration(args: JSONObject, context: Context): Result {
        val clipId = resolve(args.optionalString("clip_id") ?: "selected", context).id
        val parts = animationParts(context, args, clipId)
        if (parts.isEmpty()) return Result(false, error = "This clip has no applied animation")
        val maxSeconds = (context.clips.firstOrNull { it.id == clipId }?.durationSeconds ?: 3.0).coerceAtLeast(0.1)
        val seconds = args.number("duration_seconds", 0.5)
        require(seconds in 0.1..maxSeconds) { "duration_seconds must be 0.1..$maxSeconds" }
        val current = currentAnimations(context)
        val mine = current.optJSONObject(clipId) ?: JSONObject()
        val chosen = mutableMapOf<String, NativeAnimations.Chosen?>()
        for (part in listOf("in", "out", "combo", "loop")) {
            val old = mine.optJSONObject(part) ?: continue
            chosen[part] = NativeAnimations.Chosen(old.optString("name"), seconds.toFloat())
        }
        for (part in parts) chosen[part]?.let { chosen[part] = it.copy(seconds = seconds.toFloat()) }
        val plan = NativeAnimations.plan(clipId, context.clipJson[clipId] ?: JSONObject(), current, chosen, maxSeconds, clipIdIsText(context, clipId))
        return Result(true, plan.commands, plan.feedback)
    }

    private fun removeClipAnimation(args: JSONObject, context: Context): Result {
        val clipId = resolve(args.optionalString("clip_id") ?: "selected", context).id
        val parts = animationParts(context, args, clipId)
        val current = currentAnimations(context)
        val mine = current.optJSONObject(clipId) ?: JSONObject()
        for (part in parts) mine.remove(part)
        if (mine.length() == 0) current.remove(clipId) else current.put(clipId, mine)
        val commands = mutableListOf<JSONObject>()
        for (property in listOf("opacity", "scale", "offsetX", "offsetY", "rotation")) {
            commands += cmd("clearClipKeys").put("clipId", clipId).put("property", property)
        }
        commands += cmd("setTimelineExtra").put("key", NativeAnimations.ANIMATIONS_KEY)
            .put("value", if (current.length() == 0) JSONObject.NULL else current)
        return Result(true, commands, "Removed animation from $clipId.")
    }

    private fun listEffectPackages(args: JSONObject): Result {
        val kind = (args.optionalString("kind") ?: "effect").lowercase()
        require(kind in setOf("effect", "filter", "audio", "transition", "generator")) {
            "kind must be effect|filter|audio|transition|generator"
        }
        val out = JSONArray()
        for (p in nativePackages(kind)) {
            val params = JSONArray()
            for (param in p.params) params.put(JSONObject().put("key", param.key).put("label", param.label)
                .put("min", param.min).put("max", param.max).put("default", param.default)
                .put("step", param.step).put("unit", param.unit))
            out.put(JSONObject().put("id", p.id).put("name", p.name).put("kind", p.kind)
                .put("category", p.category).put("shelves", p.shelves).put("intensity", p.intensity)
                .put("params", params))
        }
        return Result(true, feedback = out.toString())
    }

    private fun describeTimeline(context: Context): String {
        val clips = context.clips.joinToString(", ") { clip ->
            val d = context.clipDetails[clip.id]
            val flags = listOfNotNull(
                d?.takeIf { it.muted }?.let { "muted" },
                d?.takeIf { it.volume != 1.0 }?.let { "volume=${fmt(it.volume)}" },
                d?.effectId?.takeIf { it.isNotBlank() }?.let { "effect=$it" },
                d?.transitionId?.takeIf { it.isNotBlank() }?.let { "transition=$it" },
                d?.keysSeconds?.takeIf { it.isNotEmpty() }?.let { "keys=${it.size}" },
            ).joinToString(" ").ifBlank { null }
            "${clip.id} (${AiEditPlanner.run { clip.label() }}) ${fmt(clip.startSeconds)}-${fmt(clip.startSeconds + clip.durationSeconds)}s" +
                (flags?.let { " [$it]" } ?: "")
        }
        val tracks = context.tracks.mapIndexed { i, track ->
            val f = context.rowFlags.getOrNull(i)
            "${track.id}:${track.kind}" + if (f == null) "" else
                "(" + listOfNotNull(if (f.muted) "muted" else null, if (!f.visible) "hidden" else null,
                    if (f.allVideos) "allVideos" else null).joinToString(",") + ")"
        }.joinToString(", ")
        val selected = listOfNotNull(context.selectedId, *context.selectedIds.toTypedArray()).distinct().joinToString(", ")
        return "Tracks: $tracks. Clips: ${clips.ifEmpty { "none" }}. Selected: ${selected.ifEmpty { "none" }}. Playhead ${fmt(context.playheadSeconds)}s."
    }

    /** Read-only overlap/empty-span map; seconds only, no guessed frames. */
    private fun analyzeTimeline(context: Context): JSONObject {
        val overlaps = JSONArray()
        val gaps = JSONArray()
        val groups = context.clips.groupBy { it.trackId }
        for ((trackId, clips) in groups) {
            val ordered = clips.sortedBy { it.startSeconds }
            for (i in 1 until ordered.size) {
                val prev = ordered[i - 1]
                val next = ordered[i]
                val prevEnd = prev.startSeconds + prev.durationSeconds
                if (next.startSeconds < prevEnd - 1e-6) overlaps.put(JSONObject()
                    .put("track_id", trackId).put("a", prev.id).put("b", next.id)
                    .put("from", fmt(next.startSeconds)).put("to", fmt(prevEnd)))
                else if (next.startSeconds > prevEnd + 1e-6) gaps.put(JSONObject()
                    .put("track_id", trackId).put("from", fmt(prevEnd)).put("to", fmt(next.startSeconds)))
            }
            if (ordered.isEmpty()) gaps.put(JSONObject().put("track_id", trackId).put("from", 0.0).put("to", 0.0))
        }
        val selectedClips = context.clips.filter { it.id == context.selectedId || context.selectedIds.contains(it.id) }
        val selectionInfo = selectedClips.map { clip -> JSONObject()
            .put("id", clip.id).put("track_id", clip.trackId)
            .put("start", clip.startSeconds).put("end", clip.startSeconds + clip.durationSeconds)
            .put("kind", clip.kind).put("text", clip.text) }
        val audioRelationships = JSONArray()
        for (video in context.clips.filter { it.kind.equals("video", true) }) {
            val audio = context.clips.filter { it.kind.equals("audio", true) &&
                it.startSeconds >= video.startSeconds - 1e-6 &&
                it.startSeconds < video.startSeconds + video.durationSeconds }
            if (audio.isNotEmpty()) audioRelationships.put(JSONObject()
                .put("video", video.id).put("audio", JSONArray(audio.map { it.id })))
        }
        val emptyTracks = context.tracks.filter { !groups.containsKey(it.id) }.map { it.id }
        val main = context.tracks.firstOrNull { it.kind.equals("main", true) }?.id
        val mainStart = main?.let { groups[it]?.minOfOrNull { clip -> clip.startSeconds } }
        val mainEnd = main?.let { groups[it]?.maxOfOrNull { clip -> clip.startSeconds + clip.durationSeconds } }
        if (mainStart != null && mainStart > 1e-6) gaps.put(JSONObject().put("track_id", main).put("from", 0.0).put("to", fmt(mainStart)))
        return JSONObject()
            .put("track_count", context.tracks.size)
            .put("clip_count", context.clips.size)
            .put("selected", JSONArray(context.selectedIds.ifEmpty { listOfNotNull(context.selectedId) }))
            .put("playhead_seconds", context.playheadSeconds)
            .put("timeline_start_seconds", mainStart ?: 0.0)
            .put("timeline_end_seconds", mainEnd ?: 0.0)
            .put("overlaps", overlaps)
            .put("gaps", gaps)
            .put("empty_tracks", JSONArray(emptyTracks))
            .put("selection_info", JSONArray(selectionInfo))
            .put("audio_relationships", audioRelationships)
    }

    private fun selectClip(args: JSONObject, context: Context): Result {
        val reference = args.optionalString("clip_id") ?: throw IllegalArgumentException("clip_id is required")
        return when (val selection = AiEditPlanner.select(plannerContext(context), reference)) {
            is AiEditPlanner.Selection.Found -> Result(true, feedback = "Selected ${selection.clip.id}.")
            is AiEditPlanner.Selection.NeedClarification -> Result(false, error = selection.question)
        }
    }

    private fun addText(args: JSONObject, context: Context): Result {
        val text = args.optionalString("text") ?: throw IllegalArgumentException("text is required")
        require(text.length <= 500) { "Text must be 500 characters or fewer" }
        val at = args.number("at_seconds", context.playheadSeconds)
        require(at in 0.0..86_400.0) { "at_seconds must be between 0 and 86400" }
        val duration = args.number("duration_seconds", 3.0)
        require(duration in 0.1..3_600.0) { "duration_seconds must be between 0.1 and 3600" }
        val style = JSONObject()
            .put("content", text)
            .put("fontFamily", args.optionalString("font_family") ?: "Hanken Grotesk")
            .put("fontSize", args.number("font_size", 0.09).coerceIn(0.01, 1.0))
            .put("fontWeight", args.number("font_weight", 700.0).coerceIn(100.0, 900.0))
            .put("color", colour(args.optionalString("color") ?: "#ffffff"))
        val command = cmd("addTextClip")
            .put("trackId", JSONObject.NULL)
            .put("above", true)
            .put("start", at)
            .put("style", style)
            .put("duration", duration)
        args.optionalString("track_id")?.let { command.put("trackId", it) }
        args.optionalDouble("offset_y")?.let { command.put("offsetY", it.coerceIn(-1.0, 1.0)) }
        return Result(true, listOf(command), "Adds editable text “${text.take(40)}” at ${fmt(at)}s.")
    }

    private fun addShape(args: JSONObject): Result {
        val kind = (args.optionalString("shape") ?: "square").lowercase()
        require(kind in setOf("square", "rect", "circle", "triangle", "parallelogram", "trapezoid", "line", "arrow", "star", "heart", "hexagon", "diamond")) { "Unsupported shape: $kind" }
        val start = args.number("start_seconds", 0.0)
        require(start in 0.0..86_400.0) { "start_seconds must be between 0 and 86400" }
        val duration = args.number("duration_seconds", 3.0)
        require(duration in 0.1..3_600.0) { "duration_seconds must be between 0.1 and 3600" }
        val style = JSONObject()
            .put("kind", kind)
            .put("fill", colour(args.optionalString("color") ?: "#ffffff"))
            .put("size", args.number("size", 0.35).coerceIn(0.01, 2.0))
            .put("stroke", args.optionalString("stroke")?.let(::colour) ?: "")
            .put("strokeWidth", args.number("stroke_width", 0.012).coerceIn(0.0, 0.5))
        val command = cmd("addShapeClip")
            .put("trackId", JSONObject.NULL)
            .put("above", true)
            .put("start", start)
            .put("style", style)
            .put("duration", duration)
            .put("name", args.optionalString("name") ?: kind.replaceFirstChar { it.uppercase() })
        args.optionalString("track_id")?.let { command.put("trackId", it) }
        return Result(true, listOf(command), "Adds an editable $kind shape at ${fmt(start)}s.")
    }

    private fun moveClips(args: JSONObject, context: Context): Result {
        val refs = (args.optJSONArray("clips")?.stringList() ?: emptyList()).ifEmpty { listOf("selected") }
        val planned = AiEditPlanner.planMove(
            context = plannerContext(context),
            references = refs,
            startSeconds = args.optionalDouble("start_seconds"),
            deltaSeconds = args.optionalDouble("delta_seconds"),
            trackReference = args.optionalString("track"),
            beforeReference = args.optionalString("before"),
            afterReference = args.optionalString("after"),
        )
        return when (planned) {
            is AiEditPlanner.Result.NeedClarification -> Result(false, error = planned.question)
            is AiEditPlanner.Result.Edit -> {
                val edit = planned.edit as AiEdit.MoveClips
                val moves = JSONArray()
                edit.moves.forEach { move ->
                    val track = move.trackId
                        ?: context.clips.firstOrNull { it.id == move.clipId }?.trackId
                        ?: throw IllegalArgumentException("Unknown clip: ${move.clipId}")
                    moves.put(
                        JSONObject().put("clipId", move.clipId)
                            .put("start", move.startSeconds.coerceIn(0.0, 86_400.0))
                            .put("trackId", track),
                    )
                }
                Result(true, listOf(cmd("moveClips").put("moves", moves)), edit.describe())
            }
        }
    }

    private fun setClipTransform(args: JSONObject, context: Context): Result {
        val planned = AiEditPlanner.planTransform(
            context = plannerContext(context),
            reference = args.optionalString("clip_id") ?: "selected",
            center = args.optBoolean("center", false),
            offsetX = args.optionalDouble("offset_x"),
            offsetY = args.optionalDouble("offset_y"),
            scale = args.optionalDouble("scale"),
            rotation = args.optionalDouble("rotation"),
            deltaX = args.optionalDouble("delta_x"),
            deltaY = args.optionalDouble("delta_y"),
            deltaScale = args.optionalDouble("delta_scale"),
            deltaRotation = args.optionalDouble("delta_rotation"),
        )
        return when (planned) {
            is AiEditPlanner.Result.NeedClarification -> Result(false, error = planned.question)
            is AiEditPlanner.Result.Edit -> {
                val edit = planned.edit as AiEdit.SetClipTransform
                val command = cmd("setClipTransform").put("clipId", edit.clipId)
                edit.offsetX?.let { command.put("offsetX", it) }
                edit.offsetY?.let { command.put("offsetY", it) }
                edit.scale?.let { command.put("scale", it) }
                edit.rotation?.let { command.put("rotation", it) }
                args.optionalDouble("stretch_x")?.let { command.put("stretchX", it) }
                args.optionalDouble("stretch_y")?.let { command.put("stretchY", it) }
                Result(true, listOf(command), edit.describe())
            }
        }
    }

    private fun trimClip(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val edge = (args.optionalString("edge") ?: "end").lowercase()
        require(edge in setOf("start", "head", "end", "tail")) { "edge must be start or end" }
        val delta = args.number("delta_seconds", 0.0)
        require(delta.isFinite() && kotlin.math.abs(delta) <= 3_600.0) { "delta_seconds is out of range" }
        val command = cmd("trimClip")
            .put("clipId", clip.id)
            .put("edge", if (edge == "start" || edge == "head") "start" else "end")
            .put("delta", delta)
            .put("ripple", args.optBoolean("ripple", false))
        return Result(true, listOf(command), "Trims ${clip.id}’s $edge by ${fmt(delta)}s.")
    }

    private fun splitClips(args: JSONObject, context: Context): Result {
        val refs = args.optJSONArray("clips")?.stringList()?.ifEmpty { listOf("selected") } ?: listOf("selected")
        val ids = JSONArray()
        refs.forEach { ids.put(resolve(it, context).id) }
        val time = args.number("at_seconds", context.playheadSeconds)
        require(time in 0.0..86_400.0) { "at_seconds is out of range" }
        return Result(true, listOf(cmd("splitClips").put("clipIds", ids).put("time", time)), "Splits ${ids.length()} clip(s) at ${fmt(time)}s.")
    }

    private fun removeClips(args: JSONObject, context: Context): Result {
        val refs = args.optJSONArray("clips")?.stringList()?.ifEmpty { listOf("selected") } ?: listOf("selected")
        val ids = JSONArray()
        refs.forEach { ids.put(resolve(it, context).id) }
        val command = cmd("removeClips").put("clipIds", ids).put("ripple", args.optBoolean("ripple", false))
        return Result(true, listOf(command), "Removes ${ids.length()} clip(s).")
    }

    private fun moveTrack(args: JSONObject, context: Context): Result {
        val reference = args.optionalString("track_id") ?: throw IllegalArgumentException("track_id is required")
        val track = context.tracks.firstOrNull { it.id.equals(reference, true) }
            ?: throw IllegalArgumentException("I could not find track $reference")
        val index = args.number("index", track.index.toDouble()).toInt()
        require(index in 0..maxOf(0, context.tracks.lastIndex)) { "index is out of range" }
        return Result(true, listOf(cmd("moveTrack").put("trackId", track.id).put("index", index)), "Moves track ${track.id}.")
    }

    private fun removeTrack(args: JSONObject, context: Context): Result {
        require(context.tracks.size > 1) { "A timeline needs at least one track" }
        val reference = args.optionalString("track_id") ?: throw IllegalArgumentException("track_id is required")
        val track = context.tracks.firstOrNull { it.id.equals(reference, true) }
            ?: throw IllegalArgumentException("I could not find track $reference")
        return Result(true, listOf(cmd("removeTrack").put("trackId", track.id)), "Removes track ${track.id} and its clips.")
    }

    private fun setTrackFlag(args: JSONObject, context: Context): Result {
        val reference = args.optionalString("track_id") ?: throw IllegalArgumentException("track_id is required")
        val track = context.tracks.firstOrNull { it.id.equals(reference, true) }
            ?: throw IllegalArgumentException("I could not find track $reference")
        val flag = (args.optionalString("flag") ?: "visible").lowercase()
        require(flag in setOf("visible", "muted")) { "flag must be visible or muted" }
        require(args.has("value")) { "value is required" }
        val value = args.getBoolean("value")
        return Result(true, listOf(cmd("setTrackFlag").put("trackId", track.id).put("flag", flag).put("value", value)), "Sets $flag on ${track.id}.")
    }

    private fun setVolume(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val volume = args.number("volume", 1.0)
        require(volume in 0.0..10.0) { "volume must be between 0 and 10" }
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", JSONObject().put("volume", volume))), "Sets ${clip.id} volume to $volume.")
    }

    private fun setFade(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val edge = (args.optionalString("edge") ?: "in").lowercase()
        require(edge in setOf("in", "out")) { "edge must be in or out" }
        val seconds = args.number("seconds", 0.3)
        require(seconds in 0.0..60.0) { "seconds must be between 0 and 60" }
        val patch = JSONObject().put(if (edge == "in") "fadeIn" else "fadeOut", seconds)
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", patch)), "Sets ${clip.id} fade-$edge to ${fmt(seconds)}s.")
    }

    /** Keyframe-based ducking; this is not real-time sidechain analysis. */
    private fun duckVolume(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val start = args.number("at_seconds", context.playheadSeconds)
        val duration = args.number("duration_seconds", 1.0)
        val fade = args.number("fade_seconds", 0.15)
        val level = args.number("level", 0.25)
        val restore = args.number("restore_level", context.clipJson[clip.id]?.optDouble("volume", 1.0) ?: 1.0)
        require(duration in 0.1..3600.0) { "duration_seconds must be 0.1..3600" }
        require(fade in 0.0..(duration / 2)) { "fade_seconds must be 0..duration/2" }
        require(level in 0.0..10.0 && restore in 0.0..10.0) { "volume levels must be 0..10" }
        val end = clip.startSeconds + clip.durationSeconds
        require(start in clip.startSeconds..end) { "at_seconds must be inside ${clip.id}" }
        fun at(seconds: Double) = fractionAt(JSONObject().put("at_seconds", seconds), context, clip)
        val down = start.coerceIn(clip.startSeconds, end)
        val up = (start + duration).coerceIn(clip.startSeconds, end)
        val command = { seconds: Double, value: Double ->
            cmd("setClipKey").put("clipId", clip.id).put("property", "volume")
                .put("at", at(seconds)).put("value", value)
        }
        val commands = mutableListOf<JSONObject>()
        if (args.optBoolean("clear_existing", false)) {
            commands += cmd("clearClipKeys").put("clipId", clip.id).put("property", "volume")
        }
        val before = (down - fade).coerceIn(clip.startSeconds, end)
        val after = (up + fade).coerceIn(clip.startSeconds, end)
        if (before < down) commands += command(before, restore)
        commands += listOf(command(down, level), command(up, level))
        if (after > up) commands += command(after, restore)
        return Result(true, commands, "Adds ${commands.size} native volume keys to duck ${clip.id} at ${fmt(start)}s.")
    }

    // Phase 4: native op bridge and high-level converters. Everything below emits only
    // commands from concat-project::Command; the engine stays the final validator.

    private fun nativeCommand(args: JSONObject): Result {
        val op = args.optionalString("op") ?: throw IllegalArgumentException("op is required")
        require(op in EditorCapabilityCatalog.nativeOps) { "Native op $op is not exposed to AI" }
        val payload = args.optJSONObject("args") ?: JSONObject()
        val command = JSONObject().put("op", op)
        payload.keys().forEach { command.put(it, payload.get(it)) }
        return Result(true, listOf(command), "Runs native $op with engine validation.")
    }

    private fun keyCommand(
        op: String,
        args: JSONObject,
        context: Context,
        withAt: Boolean = false,
        withValue: Boolean = false,
        withEase: Boolean = false,
    ): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val property = canonicalProperty(args.optionalString("property") ?: throw IllegalArgumentException("property is required"))
        val command = cmd(op).put("clipId", clip.id).put("property", property)
        if (withAt) command.put("at", fractionAt(args, context, clip))
        if (withValue) command.put("value", args.number("value", 0.0))
        if (withEase && args.has("ease")) command.put("ease", ease(args.opt("ease")))
        return Result(true, listOf(command), "$op on ${clip.id} at ${property}.")
    }

    private fun setKeyframeSequence(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val property = canonicalProperty(args.optionalString("property") ?: throw IllegalArgumentException("property is required"))
        val keys = args.optJSONArray("keys") ?: throw IllegalArgumentException("keys is required")
        require(keys.length() in 1..200) { "keys must contain 1..200 entries" }
        val commands = mutableListOf<JSONObject>()
        if (args.optBoolean("clear_existing", false)) {
            commands += cmd("clearClipKeys").put("clipId", clip.id).put("property", property)
        }
        for (i in 0 until keys.length()) {
            val key = keys.getJSONObject(i)
            val at = fractionAt(JSONObject().put("at_seconds", key.number("at_seconds", 0.0)), context, clip)
            val command = cmd("setClipKey").put("clipId", clip.id).put("property", property)
                .put("at", at).put("value", key.number("value", 0.0))
            if (key.has("ease")) command.put("ease", ease(key.opt("ease")))
            commands += command
        }
        return Result(true, commands, "Creates ${keys.length()} native ${property} keys on ${clip.id}.")
    }

    private fun moveClipKey(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val property = canonicalProperty(args.optionalString("property") ?: throw IllegalArgumentException("property is required"))
        val from = fractionAt(JSONObject().put("at_seconds", args.number("from_seconds", 0.0)), context, clip)
        val to = fractionAt(JSONObject().put("at_seconds", args.number("to_seconds", 0.0)), context, clip)
        val old = context.clipJson[clip.id]?.optJSONObject("keys")?.optJSONArray(property)
        val existing = (0 until (old?.length() ?: 0)).mapNotNull { i ->
            val k = old?.optJSONObject(i) ?: return@mapNotNull null
            k.takeIf { it.optDouble("at", -1.0) == from }?.let {
                k.optDouble("value", context.clipJson[clip.id]?.optDouble(property, 0.0) ?: 0.0) to k.opt("ease")
            }
        }.firstOrNull() ?: (context.clipJson[clip.id]?.optDouble(property, 0.0) ?: 0.0) to null
        val command = cmd("setClipKey").put("clipId", clip.id).put("property", property)
            .put("at", to).put("value", args.optionalDouble("value") ?: existing.first)
        val eased = if (args.has("ease")) args.opt("ease") else existing.second
        if (eased != null) command.put("ease", ease(eased))
        val commands = if (from == to) listOf(command) else listOf(
            cmd("clearClipKey").put("clipId", clip.id).put("property", property).put("at", from),
            command,
        )
        return Result(true, commands, "Moves a ${property} key from ${fmt(from)} to ${fmt(to)} on ${clip.id}.")
    }

    private fun effectKeyCommand(
        op: String,
        args: JSONObject,
        context: Context,
        withAt: Boolean = false,
        withValue: Boolean = false,
        withEase: Boolean = false,
    ): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val chain = chain(args, context, clip, "videoEffects")
        val entry = effectEntry(args, chain)
        val command = cmd(op).put("clipId", clip.id).put("entry", entry)
            .put("key", args.optionalString("key") ?: throw IllegalArgumentException("key is required"))
        if (withAt) command.put("at", fractionAt(args, context, clip))
        if (withValue) command.put("value", args.number("value", 0.0))
        if (withEase && args.has("ease")) command.put("ease", ease(args.opt("ease")))
        return Result(true, listOf(command), "$op on ${clip.id}.")
    }

    private fun canonicalProperty(name: String): String {
        val normalised = when (name.lowercase()) {
            "x", "offsetx" -> "offsetX"
            "y", "offsety" -> "offsetY"
            "scale" -> "scale"
            "rotation", "rotate" -> "rotation"
            "opacity" -> "opacity"
            "volume" -> "volume"
            "maskx" -> "maskX"
            "masky" -> "maskY"
            "maskwidth" -> "maskWidth"
            "maskheight" -> "maskHeight"
            "maskrotation" -> "maskRotation"
            "maskroundness" -> "maskRoundness"
            "maskfeather" -> "maskFeather"
            "scale_x", "scalex" -> "scale"
            "scale_y", "scaley" -> "scale"
            else -> throw IllegalArgumentException("Unsupported key property: $name")
        }
        require(normalised in animatableProperties)
        return normalised
    }

    private fun fractionAt(args: JSONObject, context: Context, clip: AiEditPlanner.ClipInfo): Double {
        val at = args.number("at_seconds", context.playheadSeconds)
        val local = (at - clip.startSeconds) / clip.durationSeconds.coerceAtLeast(0.000001)
        require(local in -0.002..1.002) { "Key time must be inside the clip" }
        return local.coerceIn(0.0, 1.0)
    }

    private fun ease(value: Any?): Any = when (value) {
        is org.json.JSONArray -> {
            require(value.length() == 4) { "ease array needs four control points" }
            val points = JSONArray()
            for (i in 0 until 4) points.put(value.optDouble(i).also { require(it.isFinite()) { "ease values must be finite" } })
            points
        }
        is String -> when (value.lowercase()) {
            "linear" -> JSONArray(listOf(0.0, 0.0, 1.0, 1.0))
            "in", "easein" -> JSONArray(listOf(0.42, 0.0, 1.0, 1.0))
            "out", "easeout" -> JSONArray(listOf(0.0, 0.0, 0.58, 1.0))
            "inout", "in_out", "easeinout" -> JSONArray(listOf(0.42, 0.0, 0.58, 1.0))
            else -> throw IllegalArgumentException("Unknown easing: $value")
        }
        else -> throw IllegalArgumentException("ease must be a name or four control points")
    }

    private fun setSpeedRamp(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val points = args.optJSONArray("points") ?: throw IllegalArgumentException("points is required; send [] to clear")
        val curve = JSONArray()
        for (i in 0 until points.length()) {
            val p = points.getJSONObject(i)
            val at = p.number("at", 0.0); val speed = p.number("speed", 1.0)
            require(at in 0.0..1.0) { "at must be 0..1" }
            require(speed in 0.0625..16.0) { "speed must be 0.0625..16" }
            val out = JSONObject().put("at", at).put("speed", speed)
            if (p.has("slope")) out.put("slope", p.number("slope", 0.0))
            curve.put(out)
        }
        val command = cmd("setClipSpeedCurve").put("clipId", clip.id)
            .put("curve", if (curve.length() == 0) JSONObject.NULL else curve)
            .put("ripple", args.optBoolean("ripple", false))
        return Result(true, listOf(command), "Sets a ${curve.length()}-point speed curve on ${clip.id}.")
    }

    private fun chain(args: JSONObject, context: Context, clip: AiEditPlanner.ClipInfo, key: String): JSONArray =
        args.optJSONArray(key) ?: context.clipJson[clip.id]?.optJSONArray(key) ?: JSONArray()

    private fun effectEntry(args: JSONObject, chain: JSONArray): Int {
        val id = args.optionalString("effect_id")
        val indexed = args.optInt("entry", args.optInt("index", -1))
        when {
            indexed in 0 until chain.length() -> return indexed
            id != null -> for (i in 0 until chain.length()) {
                if (chain.optJSONObject(i)?.optString("id") == id) return i
            }
            chain.length() == 1 -> return 0
        }
        throw IllegalArgumentException("Effect not found on the clip. Add it first.")
    }

    private fun patchChain(clipId: String, key: String, chain: JSONArray, note: String) =
        Result(true, listOf(cmd("updateClip").put("clipId", clipId).put("patch", JSONObject().put(key, chain))), note)

    private fun patchArray(key: String, args: JSONObject, context: Context, label: String, alias: String = key): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val chain = args.optJSONArray(alias) ?: args.optJSONArray(key) ?: throw IllegalArgumentException("$alias is required")
        return patchChain(clip.id, key, chain, "Replaces $label on ${clip.id}.")
    }

    private fun addFilter(args: JSONObject, context: Context, defaultKey: String): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val id = args.optionalString("effect_id") ?: throw IllegalArgumentException("effect_id is required")
        require(id.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid effect id" }
        val key = args.optionalString("chain") ?: defaultKey
        require(key in setOf("filters", "videoEffects")) { "chain must be filters or videoEffects" }
        val chain = chain(args, context, clip, key)
        val params = args.optJSONObject("params") ?: JSONObject()
        val packageItem = nativePackages(if (key == "filters") "audio" else "effect").firstOrNull { it.id == id }
        if (packageItem != null) {
            for (param in packageItem.params) {
                if (!params.has(param.key)) params.put(param.key, param.default)
            }
        }
        val entry = JSONObject().put("id", id).put("params", params)
        val next = copy(chain)
        if (args.optBoolean("replace")) {
            for (i in next.length() - 1 downTo 0) if (next.optJSONObject(i)?.optString("id") == id) next.remove(i)
        }
        next.put(entry)
        return patchChain(clip.id, key, next, "Adds $id to ${clip.id}.")
    }

    private fun removeFilter(args: JSONObject, context: Context, key: String): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val chain = chain(args, context, clip, key)
        val entry = effectEntry(args, chain)
        val next = copy(chain); next.remove(entry)
        return patchChain(clip.id, key, next, "Removes effect $entry from ${clip.id}.")
    }

    private fun reorderFilter(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val chain = chain(args, context, clip, "videoEffects")
        val from = args.number("from", -1.0).toInt(); val to = args.number("to", -1.0).toInt()
        require(from in 0 until chain.length() && to in 0 until chain.length()) { "Effect indexes are out of range" }
        val next = copy(chain)
        val moving = next.get(from); next.remove(from); next.put(to, moving)
        return patchChain(clip.id, "videoEffects", next, "Reorders effects on ${clip.id}.")
    }

    private fun setEffectParam(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val key = args.optionalString("chain") ?: "videoEffects"
        val chain = copy(chain(args, context, clip, key))
        val entry = effectEntry(args, chain)
        val item = chain.getJSONObject(entry)
        val params = JSONObject(item.optJSONObject("params")?.toString() ?: "{}")
        val param = args.optionalString("param") ?: args.optionalString("key") ?: throw IllegalArgumentException("key is required")
        val packageItem = nativePackages(if (key == "filters") "audio" else "effect").firstOrNull { it.id == item.optString("id") }
        val descriptor = packageItem?.params?.firstOrNull { it.key == param }
        if (args.has("value")) {
            val value = args.number("value", 0.0)
            descriptor?.let { require(value in it.min..it.max) { "$param must be ${it.min}..${it.max}" } }
            params.put(param, value)
        } else if (args.has("delta")) {
            val current = (params.opt(param) as? Number)?.toDouble() ?: descriptor?.default ?: 0.0
            val next = (current + args.number("delta", 0.0)).coerceIn(
                descriptor?.min ?: Double.MIN_VALUE, descriptor?.max ?: Double.MAX_VALUE)
            params.put(param, next)
        } else if (args.has("percent")) {
            require(descriptor != null) { "percent needs a native parameter with a known range" }
            val percent = args.number("percent", 0.0)
            require(percent in 0.0..100.0) { "percent must be 0..100" }
            val fraction = percent / 100.0
            params.put(param, descriptor.min + (descriptor.max - descriptor.min) * fraction)
        } else throw IllegalArgumentException("value, delta or percent is required")
        item.put("params", params); chain.put(entry, item)
        return patchChain(clip.id, key, chain, "Sets an effect parameter on ${clip.id}.")
    }

    private fun addEffectLayer(args: JSONObject): Result {
        val id = args.optionalString("effect_id") ?: throw IllegalArgumentException("effect_id is required")
        require(id.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid effect id" }
        val command = cmd("addLayerClip").put("trackId", JSONObject.NULL)
            .put("start", args.number("start_seconds", 0.0))
            .put("duration", args.number("duration_seconds", 5.0))
            .put("effectId", id).put("name", args.optionalString("name") ?: id).put("sound", false)
        return Result(true, listOf(command), "Adds an effect layer.")
    }

    private fun setTransition(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val id = args.optionalString("transition_id")
        val value = if (id == null) JSONObject.NULL else JSONObject().put("id", id)
            .put("duration", args.number("duration_seconds", 0.5))
            .put("params", args.optJSONObject("params") ?: JSONObject())
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", JSONObject().put("transitionIn", value))), "Sets the transition on ${clip.id}.")
    }

    private fun patchText(field: String, args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val value = args.optionalString(field) ?: args.optionalString("value")
            ?: throw IllegalArgumentException("$field is required")
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", JSONObject().put(field, value))), "Sets ${clip.id} $field.")
    }

    private fun patchNumber(field: String, args: JSONObject, context: Context, range: ClosedFloatingPointRange<Double>): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val value = args.number(field, 1.0)
        require(value in range) { "$field must be ${range.start}..${range.endInclusive}" }
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", JSONObject().put(field, value))), "Sets ${clip.id} $field.")
    }

    private fun setMask(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val shape = (args.optionalString("shape") ?: "circle").lowercase()
        require(shape in setOf("linear", "mirror", "rectangle", "circle", "heart", "star")) { "Unsupported mask shape" }
        val mask = JSONObject().put("shape", shape)
        for (field in listOf("x", "y", "width", "height", "rotation", "roundness", "feather")) {
            if (args.has(field)) mask.put(field, args.number(field, 0.0))
        }
        if (args.has("invert")) mask.put("invert", args.getBoolean("invert"))
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", JSONObject().put("mask", mask))), "Sets a $shape mask on ${clip.id}.")
    }

    private fun addFlash(args: JSONObject): Result {
        val start = args.number("at_seconds", 0.0)
        require(start in 0.0..86_400.0) { "at_seconds is out of range" }
        val duration = args.number("duration_seconds", 0.25)
        require(duration in 0.05..60.0) { "duration_seconds must be 0.05..60" }
        val colour = colour(args.optionalString("color") ?: "#ffffff")
        val style = JSONObject().put("kind", "square").put("fill", colour)
            .put("size", 2.0).put("stroke", "").put("strokeWidth", 0.0)
        val command = cmd("addShapeClip").put("trackId", JSONObject.NULL).put("above", true)
            .put("start", start).put("style", style).put("duration", duration).put("name", "Flash")
        return Result(true, listOf(command), "Adds a solid $colour flash at ${fmt(start)}s.")
    }

    private fun addClip(args: JSONObject): Result {
        val mediaId = args.optionalString("media_id") ?: throw IllegalArgumentException("media_id is required")
        val trackId = args.optionalString("track_id")
        val command = if (trackId == null) cmd("addClipAtFirstFree").put("mediaId", mediaId) else cmd("addClip").put("mediaId", mediaId).put("trackId", trackId)
        command.put("start", args.optionalDouble("start_seconds") ?: args.optionalDouble("start") ?: 0.0)
            .put("ripple", args.optBoolean("ripple", false))
        return Result(true, listOf(command), "Adds media $mediaId.")
    }

    private fun addClipsInSequence(args: JSONObject): Result {
        val ids = args.optJSONArray("media_ids")?.stringList()
            ?: throw IllegalArgumentException("media_ids is required")
        require(ids.isNotEmpty()) { "media_ids is required" }
        val mediaIds = JSONArray(ids)
        val command = cmd("addClipsInSequence")
            .put("mediaIds", mediaIds)
            .put("start", args.optionalDouble("start_seconds") ?: args.optionalDouble("start") ?: 0.0)
            .put("ripple", args.optBoolean("ripple", false))
        args.optionalString("track_id")?.let { command.put("trackId", it) }
        return Result(true, listOf(command), "Adds ${mediaIds.length()} media items in sequence.")
    }

    private fun replaceClipMedia(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val mediaId = args.optionalString("media_id") ?: throw IllegalArgumentException("media_id is required")
        val item = args.optJSONObject("item") ?: JSONObject().put("id", mediaId)
        val command = cmd("replaceClipMedia")
            .put("clipId", clip.id)
            .put("item", item.put("id", mediaId))
            .put("sourceStart", args.optionalDouble("source_start") ?: 0.0)
            .put("enhanced", args.optBoolean("enhanced", false))
            .put("offset", args.optionalDouble("offset") ?: 0.0)
        return Result(true, listOf(command), "Replaces ${clip.id} media with $mediaId.")
    }

    private fun addMedia(args: JSONObject): Result {
        val path = args.optionalString("path") ?: throw IllegalArgumentException("path is required")
        val kind = (args.optionalString("kind") ?: "video").lowercase()
        require(kind in setOf("video", "audio", "image")) { "kind must be video, audio or image" }
        val item = JSONObject().put("path", path).put("name", args.optionalString("name") ?: path.substringAfterLast('/'))
            .put("duration", args.optionalDouble("duration")?.let { if (it > 0) it else JSONObject.NULL } ?: JSONObject.NULL)
            .put("kind", kind)
            .put("width", args.optInt("width", 0).takeIf { it > 0 } ?: JSONObject.NULL)
            .put("height", args.optInt("height", 0).takeIf { it > 0 } ?: JSONObject.NULL)
            .put("frameRate", args.optionalDouble("fps")?.let { if (it > 0) it else JSONObject.NULL } ?: JSONObject.NULL)
            .put("videoCodec", args.optionalString("video_codec") ?: JSONObject.NULL)
            .put("audioCodec", args.optionalString("audio_codec") ?: JSONObject.NULL)
            .put("hasAudio", args.optBoolean("has_audio", true))
        return Result(true, listOf(cmd("addMedia").put("item", item)), "Imports $path into the bin.")
    }

    private fun setSpeed(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val speed = args.number("speed", 1.0)
        require(speed in 0.0625..16.0) { "speed must be 0.0625..16" }
        return Result(true, listOf(cmd("setClipSpeed").put("clipId", clip.id).put("speed", speed).put("ripple", args.optBoolean("ripple", false))), "Sets ${clip.id} speed to $speed.")
    }

    private fun frameClip(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val framing = (args.optionalString("framing") ?: "fit").lowercase()
        require(framing in setOf("fit", "fill")) { "framing must be fit or fill" }
        return Result(true, listOf(cmd("frameClip").put("clipId", clip.id).put("framing", framing).put("at", args.number("at_seconds", context.playheadSeconds))), "Sets ${clip.id} framing.")
    }

    private fun mergeClips(args: JSONObject, context: Context): Result {
        val ids = JSONArray()
        (args.optJSONArray("clip_ids")?.stringList() ?: emptyList()).forEach { ids.put(resolve(it, context).id) }
        require(ids.length() >= 2) { "Select at least two pieces" }
        return Result(true, listOf(cmd("mergeClips").put("clipIds", ids)), "Merges ${ids.length()} pieces.")
    }

    private fun idCommand(op: String, args: JSONObject, context: Context, note: String): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        return Result(true, listOf(cmd(op).put("clipId", clip.id)), note)
    }

    private fun setBeats(args: JSONObject, context: Context): Result {
        val mediaId = args.optionalString("media_id") ?: throw IllegalArgumentException("media_id is required")
        val marks = args.optJSONArray("marks") ?: throw IllegalArgumentException("marks is required")
        val array = copy(marks)
        val existing = context.timelineExtra.optJSONObject(BEATS_KEY)
        val all = if (existing == null) JSONObject() else JSONObject(existing.toString())
        all.put(mediaId, array)
        return Result(true, listOf(cmd("setTimelineExtra").put("key", BEATS_KEY).put("value", all)), "Stores ${marks.length()} beat marks for $mediaId.")
    }

    private fun inspectFootage(args: JSONObject, context: Context): Result {
        val clipId = args.optionalString("clip_id")
        val clip = clipId?.let { id -> context.clips.firstOrNull { it.id == id } }
            ?: context.clips.firstOrNull { it.id == context.selectedId }
            ?: throw IllegalArgumentException("Select a clip to inspect")
        val details = context.clipDetails[clip.id]
        val path = details?.path ?: throw IllegalArgumentException("${clip.id} has no source file")
        val atUs = (args.optDouble("at_seconds", clip.startSeconds) * 1_000_000.0).toLong().coerceAtLeast(0L)
        val windowUs = (args.optDouble("window_seconds", 0.0) * 1_000_000.0).toLong()
        val pack = if (windowUs > 0) {
            val half = windowUs / 2
            AiFootageEvidence.sceneHints(path, (atUs - half).coerceAtLeast(0L), atUs + half,
                args.optInt("frames", 12))
        } else AiFootageEvidence.pack(path, context.projectPath, atUs)
        return Result(true, feedback = pack.toString())
    }

    private fun atBeat(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val details = context.clipDetails[clip.id] ?: throw IllegalArgumentException("No media metadata for ${clip.id}")
        val marks = context.timelineExtra.optJSONArray(BEATS_KEY)?.optJSONArray(0)
            ?: context.timelineExtra.optJSONObject(BEATS_KEY)?.optJSONArray(details.mediaId)
            ?: throw IllegalArgumentException("No beat marks for ${clip.id}; run detect_beats first")
        val index = args.optInt("index", -1)
        require(index in 0 until marks.length()) { "beat index must be 0..${marks.length() - 1}" }
        val seconds = marks.getDouble(index)
        return Result(true, feedback = JSONObject().put("at_seconds", seconds)
            .put("beat_index", index).put("clip_id", clip.id).toString())
    }

    private fun listSpeechModels(args: JSONObject): Result {
        val kind = (args.optionalString("kind") ?: "both").lowercase()
        val voices = args.optBoolean("voices")
        val captionModels = runCatching {
            if (kind == "both" || kind == "caption") io.github.artcraftandroid.capcraft.core.captionModels() else emptyList()
        }.getOrElse { throw IllegalArgumentException("Could not list caption models: ${it.message}") }
        val speechModels = runCatching {
            if (kind == "both" || kind == "voice") io.github.artcraftandroid.capcraft.core.voiceModels() else emptyList()
        }.getOrElse { throw IllegalArgumentException("Could not list voice models: ${it.message}") }
        val availableVoices = if (voices == true) runCatching { io.github.artcraftandroid.capcraft.core.voices() }
            .getOrElse { throw IllegalArgumentException("Could not list voices: ${it.message}") } else emptyList()
        val out = JSONObject()
        val captionArray = JSONArray()
        captionModels.forEach { captionArray.put(JSONObject().put("id", it.id).put("label", it.label)
            .put("family", it.family).put("downloaded", it.downloaded).put("size_bytes", it.sizeBytes)) }
        val voiceArray = JSONArray()
        speechModels.forEach { voiceArray.put(JSONObject().put("id", it.id).put("label", it.label)
            .put("family", it.family).put("downloaded", it.downloaded).put("size_bytes", it.sizeBytes)) }
        val voiceList = JSONArray()
        availableVoices.forEach { voiceList.put(JSONObject().put("id", it.id).put("name", it.name).put("family", it.family)) }
        return Result(true, feedback = out.put("caption_models", captionArray).put("voice_models", voiceArray)
            .put("voices", voiceList).toString())
    }

    private fun detectBeats(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val details = context.clipDetails[clip.id] ?: throw IllegalArgumentException("No media metadata for ${clip.id}")
        val detector = context.beatDetector ?: throw IllegalArgumentException("Beat detection is unavailable")
        require(details.path.isNotBlank()) { "${clip.id} has no source file" }
        val speed = details.speed.takeIf { it > 0 } ?: 1.0
        val endUs = if (details.mediaDurationSeconds > 0) (details.mediaDurationSeconds * 1_000_000).toLong() else
            ((details.sourceStartSeconds + clip.durationSeconds * speed) * 1_000_000).toLong()
        val detected = runCatching { detector(details.path, context.projectPath, 0L, endUs, args.optBoolean("dense")) }
            .getOrElse { throw IllegalArgumentException("Could not read the sound: ${it.message}") }
        require(detected.isNotEmpty()) { "No beats found" }
        val marks = JSONArray(detected.sorted().map { it / 1_000_000.0 })
        val all = JSONObject(context.timelineExtra.optJSONObject(BEATS_KEY)?.toString() ?: "{}")
        all.put(details.mediaId, marks)
        return Result(true, listOf(cmd("setTimelineExtra").put("key", BEATS_KEY).put("value", all)),
            "Detected ${detected.size} beats in ${clip.id}.")
    }

    private fun setTimelineBackground(args: JSONObject): Result {
        val background = args.optJSONObject("background") ?: throw IllegalArgumentException("background is required")
        val value = args.optionalString("value")
        if (value != null) {
            require(value in setOf("none", "blur")) { "value must be none or blur" }
            background.put("type", value)
        }
        return Result(true, listOf(cmd("setTimelineExtra").put("key", "background").put("value", background)), "Stores the canvas background on the active timeline.")
    }

    private fun setTimelineLinkage(args: JSONObject): Result {
        require(args.has("value")) { "value is required" }
        return Result(true, listOf(cmd("setTimelineExtra").put("key", "linkage").put("value", args.getBoolean("value"))), "Sets timeline linkage.")
    }

    private fun setCanvas(args: JSONObject, context: Context): Result {
        val width = args.number("width", 0.0).toInt(); val height = args.number("height", 0.0).toInt()
        require(width > 0 && height > 0) { "width and height must be positive" }
        val timelineId = args.optionalString("timeline_id") ?: context.timelineId
            ?: return Result(false, error = "set_canvas needs a timeline_id; read it from the project document.")
        val video = JSONObject().put("width", width).put("height", height)
        val fps = if (args.has("fps")) args.number("fps", 30.0) else 30.0
        require(fps > 0.0 && fps.isFinite()) { "fps must be positive" }
        val den = 1000L
        video.put("rateNum", (fps * den).toLong()).put("rateDen", den)
        return Result(true, listOf(cmd("setTimelineVideo").put("timelineId", timelineId).put("video", video)), "Sets the canvas to ${width}x${height}.")
    }

    private fun setClipCrop(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val value = if (args.optBoolean("clear") || args.has("crop") && args.isNull("crop")) JSONObject.NULL
        else {
            val crop = args.optJSONObject("crop") ?: args
            val result = JSONObject()
            for (field in listOf("left", "top", "right", "bottom")) {
                if (crop.has(field)) result.put(field, crop.number(field, 0.0).coerceIn(0.0, 1.0))
            }
            result
        }
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", JSONObject().put("crop", value))), "Sets ${clip.id} crop.")
    }

    private fun patchBoolean(field: String, args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        require(args.has("value")) { "value is required" }
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", JSONObject().put(field, args.getBoolean("value")))), "Sets ${clip.id} $field.")
    }

    private fun setFlip(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val patch = JSONObject()
        if (args.has("horizontal")) patch.put("flipH", args.getBoolean("horizontal"))
        if (args.has("vertical")) patch.put("flipV", args.getBoolean("vertical"))
        require(patch.length() > 0) { "horizontal or vertical is required" }
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", patch)), "Sets ${clip.id} flip.")
    }

    private fun setAudioStream(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val value = if (args.optBoolean("reset")) JSONObject.NULL else args.opt("stream")
            ?: throw IllegalArgumentException("stream or reset is required")
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", JSONObject().put("audioStream", value))), "Sets ${clip.id} audio stream.")
    }

    private fun clearText(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", JSONObject().put("text", JSONObject.NULL))), "Clears ${clip.id} text style.")
    }

    private fun setTextStyle(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val style = args.optJSONObject("style") ?: throw IllegalArgumentException("style is required")
        val patch = if (args.optBoolean("merge")) {
            val current = context.clipJson[clip.id]?.optJSONObject("text") ?: JSONObject()
            val merged = JSONObject(current.toString()); style.keys().forEach { merged.put(it, style.get(it)) }; merged
        } else style
        return Result(true, listOf(cmd("updateClip").put("clipId", clip.id).put("patch", JSONObject().put("text", patch))), "Updates ${clip.id} text style.")
    }

    private fun styleTextRange(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val patch = args.optJSONObject("patch") ?: throw IllegalArgumentException("patch is required")
        val command = cmd("styleTextRange").put("clipId", clip.id)
            .put("start", args.number("start", 0.0).toInt()).put("end", args.number("end", 0.0).toInt())
            .put("patch", patch)
        return Result(true, listOf(command), "Styles part of ${clip.id}.")
    }

    private fun clearTextStyles(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val command = cmd("clearTextStyles").put("clipId", clip.id)
        if (args.has("start")) command.put("start", args.number("start", 0.0).toInt())
        if (args.has("end")) command.put("end", args.number("end", 0.0).toInt())
        return Result(true, listOf(command), "Clears word styling on ${clip.id}.")
    }

    private fun setCutout(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val value = if (args.has("cutout")) args.opt("cutout") ?: JSONObject.NULL else JSONObject.NULL
        return Result(true, listOf(cmd("setClipCutout").put("clipId", clip.id).put("cutout", value)), "Sets ${clip.id} cutout.")
    }

    private fun setStabilize(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val value = if (args.has("stabilize")) args.opt("stabilize") ?: JSONObject.NULL else JSONObject.NULL
        return Result(true, listOf(cmd("setClipStabilize").put("clipId", clip.id).put("stabilize", value)), "Sets ${clip.id} stabilization.")
    }

    private fun addCutoutStroke(args: JSONObject, context: Context): Result {
        val clip = resolve(args.optionalString("clip_id") ?: "selected", context)
        val stroke = args.optJSONObject("stroke") ?: throw IllegalArgumentException("stroke is required")
        return Result(true, listOf(cmd("addCutoutStroke").put("clipId", clip.id).put("stroke", stroke)), "Adds a cutout stroke to ${clip.id}.")
    }

    private fun resolve(reference: String, context: Context): AiEditPlanner.ClipInfo =
        when (val selection = AiEditPlanner.select(plannerContext(context), reference)) {
            is AiEditPlanner.Selection.Found -> selection.clip
            is AiEditPlanner.Selection.NeedClarification -> throw IllegalArgumentException(selection.question)
        }

    private fun plannerContext(context: Context) = AiEditPlanner.Context(
        clips = context.clips,
        tracks = context.tracks,
        selectedId = context.selectedId,
        selectedIds = context.selectedIds,
        attachedId = context.attachedId,
    )

    private fun colour(value: String): String {
        require(Regex("^#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$").matches(value)) { "color must be #rrggbb or #rrggbbaa" }
        return value
    }

    private fun fmt(value: Double): String = String.format(java.util.Locale.US, "%.2f", value)

    private fun JSONObject.optionalString(name: String): String? =
        if (has(name) && !isNull(name)) optString(name).takeIf { it.isNotBlank() } else null

    private fun JSONObject.optionalDouble(name: String): Double? =
        if (has(name) && !isNull(name)) optString(name).toDoubleOrNull() else null

    private fun JSONObject.number(name: String, default: Double): Double {
        val value = if (has(name) && !isNull(name)) optString(name).toDoubleOrNull() ?: throw IllegalArgumentException("$name must be a number") else default
        require(value.isFinite()) { "$name must be finite" }
        return value
    }

    private fun JSONArray.stringList(): List<String> = (0 until length()).mapNotNull { optString(it).takeIf { it.isNotBlank() } }

    /** org.json's array copy constructor rejects a JSONArray on newer releases. */
    private fun copy(array: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until array.length()) out.put(array.opt(i))
        return out
    }
}
