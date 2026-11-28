package io.github.artcraftandroid.capcraft.ai.edits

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
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("ok", ok)
            .put("commands", JSONArray(commands))
            .put("feedback", feedback)
            .put("error", error ?: JSONObject.NULL)
    }

    data class Context(
        val clips: List<AiEditPlanner.ClipInfo> = emptyList(),
        val tracks: List<AiEditPlanner.TrackInfo> = emptyList(),
        val selectedId: String? = null,
        val selectedIds: List<String> = emptyList(),
        val playheadSeconds: Double = 0.0,
    )

    val actions: List<String> = listOf(
        "inspect_timeline", "select_clip", "add_text", "add_shape",
        "move_clips", "set_clip_transform", "trim_clip", "split_clips", "remove_clips",
        "add_track", "move_track", "remove_track", "set_track_flag",
        "set_volume", "set_fade",
    )

    fun execute(action: String, args: JSONObject, context: Context): Result = try {
        when (action) {
            "inspect_timeline" -> Result(true, feedback = describeTimeline(context))
            "select_clip" -> selectClip(args, context)
            "add_text" -> addText(args, context)
            "add_shape" -> addShape(args)
            "move_clips" -> moveClips(args, context)
            "set_clip_transform" -> setClipTransform(args, context)
            "trim_clip" -> trimClip(args, context)
            "split_clips" -> splitClips(args, context)
            "remove_clips" -> removeClips(args, context)
            "add_track" -> Result(true, listOf(cmd("addTrack")), "Adds a new track.")
            "move_track" -> moveTrack(args, context)
            "remove_track" -> removeTrack(args, context)
            "set_track_flag" -> setTrackFlag(args, context)
            "set_volume" -> setVolume(args, context)
            "set_fade" -> setFade(args, context)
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
        for (i in 0 until calls.length()) {
            val call = calls.getJSONObject(i)
            val result = execute(call.optString("action"), call.optJSONObject("arguments") ?: JSONObject(), context)
            if (!result.ok) return Result(false, error = "Action ${i + 1}: ${result.error}")
            if (result.commands.isEmpty() && actionIsSideEffect(call.optString("action"))) {
                return Result(false, error = "Action ${i + 1} produced no edit")
            }
            commands.addAll(result.commands)
            feedback.add(result.feedback)
        }
        return Result(true, commands, feedback.joinToString(" "))
    }

    /** Selection is UI state, not a native command; executed only after all edits commit. */
    fun selectionOf(action: String, args: JSONObject): String? =
        if (action == "select_clip") args.optionalString("clip_id") else null

    private fun actionIsSideEffect(action: String) = action !in setOf("inspect_timeline", "select_clip")

    private fun cmd(op: String) = JSONObject().put("op", op)

    private fun describeTimeline(context: Context): String {
        val clips = context.clips.joinToString(", ") { "${it.id} (${AiEditPlanner.run { it.label() }}) ${fmt(it.startSeconds)}s" }
        val tracks = context.tracks.joinToString(", ") { "${it.id}:${it.kind}" }
        return "Tracks: $tracks. Clips: ${clips.ifEmpty { "none" }}. Playhead ${fmt(context.playheadSeconds)}s."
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
            .put("fontFamily", args.optionalString("font_family") ?: "Inter")
            .put("fontSize", args.number("font_size", 0.06).coerceIn(0.01, 0.5))
            .put("fontWeight", args.number("font_weight", 700.0).coerceIn(100.0, 900.0))
            .put("color", colour(args.optionalString("color") ?: "#ffffff"))
        val command = cmd("addTextClip")
            .put("trackId", JSONObject.NULL)
            .put("above", true)
            .put("start", at)
            .put("style", style)
            .put("duration", duration)
        return Result(true, listOf(command), "Adds editable text “${text.take(40)}” at ${fmt(at)}s.")
    }

    private fun addShape(args: JSONObject): Result {
        val kind = (args.optionalString("shape") ?: "square").lowercase()
        require(kind in setOf("square", "rect", "circle", "triangle", "parallelogram", "trapezoid", "line", "arrow", "star", "heart", "hexagon", "diamond")) { "Unsupported shape: $kind" }
        val start = args.number("start_seconds", 0.0)
        require(start in 0.0..86_400.0) { "start_seconds must be between 0 and 86400" }
        val duration = args.number("duration_seconds", 3.0)
        require(duration in 0.1..3_600.0) { "duration_seconds must be between 0.1 and 3600" }
        val style = JSONObject().put("kind", kind).put("fill", colour(args.optionalString("color") ?: "#ffffff"))
        val command = cmd("addShapeClip")
            .put("trackId", JSONObject.NULL)
            .put("above", true)
            .put("start", start)
            .put("style", style)
            .put("duration", duration)
            .put("name", args.optionalString("name") ?: kind.replaceFirstChar { it.uppercase() })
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
}
