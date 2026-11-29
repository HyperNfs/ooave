package io.github.artcraftandroid.capcraft.ai.edits

import org.json.JSONObject

/**
 * Discoverable catalogue of everything the AI registry can call.
 *
 * Native entries map to a validated `concat-project` Command op. Convenience
 * entries compile to one or more native commands. `native_command` is the
 * escape hatch for the full command enum: its op is still allow-listed here,
 * and the native engine remains the final validator.
 */
object EditorCapabilityCatalog {
    data class Param(val name: String, val type: String = "any", val required: Boolean = false, val note: String = "")

    data class Capability(
        val name: String,
        val category: String,
        val description: String,
        val params: List<Param> = emptyList(),
        val nativeOp: String? = null,
        val destructive: Boolean = false,
        val note: String = "",
    ) {
        fun schema(): JSONObject = JSONObject()
            .put("name", name)
            .put("category", category)
            .put("description", description)
            .put("native_op", nativeOp ?: JSONObject.NULL)
            .put("destructive", destructive)
            .put("note", note)
            .put("parameters", org.json.JSONArray(params.map { p ->
                JSONObject().put("name", p.name).put("type", p.type).put("required", p.required).put("note", p.note)
            }))
    }

    private fun cap(
        name: String,
        category: String,
        description: String,
        vararg params: Param,
        nativeOp: String? = name,
        destructive: Boolean = false,
        note: String = "",
    ) = Capability(name, category, description, params.toList(), nativeOp, destructive, note)

    private fun p(name: String, type: String = "any", required: Boolean = false, note: String = "") = Param(name, type, required, note)

    val capabilities: List<Capability> = listOf(
        // Discovery and planning
        cap("list_capabilities", "discovery", "Lists every AI action and native op with parameters.", nativeOp = null),
        cap("describe_capability", "discovery", "Describes one action in detail.", p("name", "string", true), nativeOp = null),
        cap("explain", "discovery", "Returns a message to the user without editing.", p("message", "string", true), nativeOp = null),
        cap("batch", "planning", "Runs several actions atomically through one native undo step.", p("calls", "array", true), nativeOp = null),
        cap("native_command", "planning", "Runs an allow-listed native Command op; the engine validates all fields.", p("op", "string", true), p("args", "object"), nativeOp = null, note = "No raw project JSON, no MatchClip or Batch. Use batch for atomic AI actions."),
        cap("list_editing_topics", "knowledge", "Lists built-in editing knowledge topics.", nativeOp = null),
        cap("search_editing_knowledge", "knowledge", "Searches editing techniques and workflows by keyword.", p("query", "string", true), p("limit", "integer"), nativeOp = null),
        cap("get_editing_article", "knowledge", "Returns one full editing knowledge article.", p("id", "string", true), nativeOp = null),
        cap("mcp_call", "mcp", "Calls a discovered read-only tool on a user-configured MCP server.", p("server_id", "string", true), p("tool", "string", true), p("arguments", "object"), nativeOp = null),
        cap("inspect_timeline", "inspection", "Summarises clips, tracks, selection and playhead.", nativeOp = null),
        cap("analyze_timeline", "inspection", "Returns read-only timing analysis: overlaps, empty spans, empty tracks, selection info, audio relationships and timeline bounds.", nativeOp = null),
        cap("inspect_footage", "inspection", "Checks local frames/audio peaks, or when window_seconds is set returns brightness and large-change hints from a local filmstrip; no frames are sent to the AI.", p("clip_id", "string"), p("at_seconds", "number"), p("window_seconds", "number"), p("frames", "integer"), nativeOp = null),
        cap("select_clip", "inspection", "Resolves a clip by id, name, visible text or selection.", p("clip_id", "string", true), nativeOp = null),
        cap("inspect_project", "inspection", "Returns native project document metadata: timelines, tracks, media bin and app extras; no raw project edits.", nativeOp = null),

        // Keyframes and animation (highest priority)
        cap("set_clip_key", "keyframes", "Sets a key on a clip property at a timeline second with easing.", p("clip_id", "string"), p("property", "string", true), p("at_seconds", "number", true), p("value", "number", true), p("ease", "string|array"), nativeOp = "setClipKey"),
        cap("set_keyframe_sequence", "keyframes", "Creates a named multi-step native keyframe animation with per-key easing.", p("clip_id", "string"), p("property", "string", true), p("keys", "array", true, "[{at_seconds,value,ease}]"), p("clear_existing", "boolean"), nativeOp = "setClipKey"),
        cap("move_clip_key", "keyframes", "Moves one key to a different timeline second.", p("clip_id", "string"), p("property", "string", true), p("from_seconds", "number", true), p("to_seconds", "number", true), p("value", "number"), p("ease", "string|array"), nativeOp = "setClipKey"),
        cap("clear_clip_key", "keyframes", "Removes one clip key.", p("clip_id", "string"), p("property", "string", true), p("at_seconds", "number", true), nativeOp = "clearClipKey"),
        cap("clear_clip_keys", "keyframes", "Removes every key from one clip property.", p("clip_id", "string"), p("property", "string", true), nativeOp = "clearClipKeys", destructive = true),
        cap("set_effect_key", "keyframes", "Keys an effect parameter at a timeline second.", p("clip_id", "string"), p("effect_id", "string"), p("entry", "integer"), p("key", "string", true), p("at_seconds", "number", true), p("value", "number", true), p("ease", "string|array"), nativeOp = "setEffectKey"),
        cap("clear_effect_key", "keyframes", "Removes one effect-parameter key.", p("clip_id", "string"), p("effect_id", "string"), p("entry", "integer"), p("key", "string", true), p("at_seconds", "number", true), nativeOp = "clearEffectKey"),
        cap("clear_effect_keys", "keyframes", "Removes all keys from an effect parameter.", p("clip_id", "string"), p("effect_id", "string"), p("entry", "integer"), p("key", "string", true), nativeOp = "clearEffectKeys", destructive = true),
        cap("set_speed_ramp", "keyframes", "Creates or clears a speed curve.", p("clip_id", "string"), p("points", "array", true, "[{at,speed,slope}], at is 0..1"), p("ripple"), nativeOp = "setClipSpeedCurve"),
        cap("list_animations", "animation", "Lists real Animation tab presets with parts, categories and animated properties.", p("part", "string", false, "in|out|combo|loop"), nativeOp = null),
        cap("set_clip_animation", "animation", "Applies a real native Animation tab preset, rebuilding its editable keys.", p("clip_id", "string"), p("part", "string", true, "in|out|combo|loop"), p("name", "string", true), p("duration_seconds"), nativeOp = "setClipKey"),
        cap("set_animation_duration", "animation", "Changes an applied animation's duration and rebuilds its keys.", p("clip_id", "string"), p("part", "string", true), p("duration_seconds", "number", true), nativeOp = "setClipKey"),
        cap("remove_clip_animation", "animation", "Removes an animation and its keys without deleting the clip.", p("clip_id", "string"), p("part", "string", false), nativeOp = "clearClipKeys"),

        // Effects and compositing
        cap("list_effect_packages", "effects", "Lists real native effect/filter/audio/transition/generator packages and parameter ranges.", p("kind", "string", true, "effect|filter|audio|transition|generator"), nativeOp = null),
        cap("set_video_effects", "effects", "Replaces a clip's whole video-effect chain.", p("clip_id", "string"), p("effects", "array", true), nativeOp = "updateClip"),
        cap("add_video_effect", "effects", "Adds or configures one native effect package by id.", p("clip_id", "string"), p("effect_id", "string", true), p("params", "object"), nativeOp = "updateClip"),
        cap("remove_video_effect", "effects", "Removes an effect by id or chain index.", p("clip_id", "string"), p("effect_id", "string"), p("index", "integer"), nativeOp = "updateClip"),
        cap("reorder_video_effect", "effects", "Moves an effect inside the chain.", p("clip_id", "string"), p("from", "integer", true), p("to", "integer", true), nativeOp = "updateClip"),
        cap("set_effect_param", "effects", "Sets one native effect parameter by value, delta, or percent of its native range.", p("clip_id"), p("effect_id"), p("key", "string", true), p("value", "number"), p("delta", "number"), p("percent", "number"), nativeOp = "updateClip"),
        cap("add_effect_layer", "effects", "Adds an adjustable effect layer over everything below it.", p("effect_id", "string", true), p("name", "string"), p("start_seconds"), p("duration_seconds"), nativeOp = "addLayerClip"),
        cap("set_audio_filters", "audio", "Replaces a clip's audio filter chain.", p("clip_id", "string"), p("filters", "array", true), nativeOp = "updateClip"),
        cap("add_audio_filter", "audio", "Adds or configures one audio package.", p("clip_id", "string"), p("effect_id", "string", true), p("params", "object"), nativeOp = "updateClip"),
        cap("remove_audio_filter", "audio", "Removes an audio filter by id or index.", p("clip_id", "string"), p("effect_id", "string"), p("index", "integer"), nativeOp = "updateClip"),
        cap("set_transition", "transitions", "Sets or clears the cut-in transition.", p("clip_id", "string"), p("transition_id", "string"), p("duration_seconds"), p("params", "object"), nativeOp = "updateClip"),
        cap("set_blend_mode", "compositing", "Sets a clip's blend mode name.", p("clip_id", "string"), p("blend", "string", true), nativeOp = "updateClip"),
        cap("set_opacity", "compositing", "Sets clip opacity in 0..1.", p("clip_id", "string"), p("opacity", "number", true), nativeOp = "updateClip"),
        cap("set_mask", "masks", "Sets a shape mask with feathering and animation-friendly fields. Animate with maskX/maskY/... keys.", p("clip_id", "string"), p("shape", "string"), p("x"), p("y"), p("width"), p("height"), p("rotation"), p("roundness"), p("feather"), p("invert"), nativeOp = "updateClip"),
        cap("clear_mask", "masks", "Removes a clip mask.", p("clip_id", "string"), nativeOp = "updateClip"),

        // Timeline and clips
        cap("add_clip", "timeline", "Adds a bin media item to a track or the first free lane.", p("media_id", "string", true), p("track_id"), p("start"), p("ripple"), nativeOp = "addClip"),
        cap("add_clips_in_sequence", "timeline", "Adds several bin media items back-to-back on one lane.", p("media_ids", "array", true), p("track_id"), p("start"), p("ripple"), nativeOp = "addClipsInSequence"),
        cap("add_media", "timeline", "Imports a local file into the project bin.", p("path", "string", true), p("name"), p("duration"), p("width"), p("height"), p("kind"), p("fps"), p("video_codec"), p("audio_codec"), p("has_audio"), nativeOp = "addMedia", note = "Native NewMedia item; host probing is not performed by the registry."),
        cap("add_text", "text", "Adds editable text at a second.", p("text", "string", true), p("at_seconds"), p("duration_seconds"), p("color"), p("font_size"), p("font_family"), p("font_weight"), p("track_id"), p("offset_y"), nativeOp = "addTextClip"),
        cap("add_shape", "shapes", "Adds an editable shape.", p("shape", "string"), p("start_seconds"), p("duration_seconds"), p("color"), p("size"), p("stroke"), p("stroke_width"), p("track_id"), nativeOp = "addShapeClip"),
        cap("add_flash", "overlays", "Adds a solid-colour full-frame flash without an external image.", p("color"), p("at_seconds"), p("duration_seconds"), nativeOp = "addShapeClip"),
        cap("add_image_overlay", "overlays", "Places a bin image as an overlay or PiP.", p("media_id", "string", true), p("at_seconds"), p("track_id"), p("ripple"), nativeOp = "addClip"),
        cap("add_video_overlay", "overlays", "Places a bin video as an overlay or PiP.", p("media_id", "string", true), p("at_seconds"), p("track_id"), p("ripple"), nativeOp = "addClip"),
        cap("move_clips", "timeline", "Moves clips in time and between tracks.", p("clips", "array"), p("delta_seconds"), p("start_seconds"), p("track"), nativeOp = "moveClips"),
        cap("set_clip_transform", "timeline", "Changes visual position, scale, rotation or stretch; not timeline duration.", p("clip_id", "string"), p("scale"), p("offset_x"), p("offset_y"), p("rotation"), p("stretch_x"), p("stretch_y"), nativeOp = "setClipTransform"),
        cap("trim_clip", "timeline", "Trims a clip edge.", p("clip_id"), p("edge"), p("delta_seconds"), p("ripple"), nativeOp = "trimClip"),
        cap("split_clips", "timeline", "Splits clips at a timeline second.", p("clips", "array"), p("at_seconds"), nativeOp = "splitClips"),
        cap("remove_clips", "timeline", "Deletes clips; proposal is the confirmation step.", p("clips", "array"), p("ripple"), nativeOp = "removeClips", destructive = true),
        cap("set_volume", "audio", "Sets clip volume.", p("clip_id"), p("volume"), nativeOp = "updateClip"),
        cap("duck_volume", "audio", "Keys a volume dip on a clip at a known time; not automatic sidechain detection.", p("clip_id"), p("at_seconds", "number", true), p("duration_seconds", "number", true), p("fade_seconds"), p("level"), p("restore_level"), p("clear_existing"), nativeOp = "setClipKey"),
        cap("set_fade", "audio", "Sets fade in or out.", p("clip_id"), p("edge"), p("seconds"), nativeOp = "updateClip"),
        cap("set_clip_speed", "timeline", "Changes playback speed.", p("clip_id"), p("speed"), p("ripple"), nativeOp = "setClipSpeed"),
        cap("replace_clip_media", "timeline", "Repoints a clip at already-probed media while keeping its placement.", p("clip_id", "string", true), p("media_id", "string", true), p("source_start"), p("enhanced"), p("offset"), nativeOp = "replaceClipMedia"),
        cap("frame_clip", "timeline", "Fits or fills a picture to the frame.", p("clip_id"), p("framing"), nativeOp = "frameClip"),
        cap("merge_clips", "timeline", "Rejoins source-continuous clip pieces.", p("clip_ids", "array", true), nativeOp = "mergeClips"),
        cap("freeze_frame", "timeline", "Freezes a frame at a time through the native freeze helper.", p("clip_id"), p("at_seconds"), nativeOp = null),
        cap("duplicate_clip", "timeline", "Duplicates a clip through the native duplicate helper, including its look.", p("clip_id"), nativeOp = null),
        cap("detach_audio", "audio", "Moves a video's sound to its own clip.", p("clip_id"), nativeOp = "detachAudio"),
        cap("reattach_audio", "audio", "Moves detached sound back into its video.", p("clip_id"), nativeOp = "reattachAudio"),
        cap("set_beats", "audio", "Stores beat marks for music synchronisation.", p("media_id", "string", true), p("marks", "array", true), nativeOp = "setTimelineExtra"),
        cap("detect_beats", "audio", "Runs native onset detection on a clip and stores beat marks; use dense=true for more hits.", p("clip_id", "string"), p("dense", "boolean"), nativeOp = null),
        cap("at_beat", "planning", "Returns at_seconds from stored beat marks; use in a batch after detect_beats.", p("clip_id", "string"), p("index", "integer", true), nativeOp = null),
        cap("match_loudness", "audio", "Brings other clips' sound to the selected clip's native measured loudness.", p("clip_id", "string"), p("on", "boolean"), nativeOp = null),
        cap("track_object", "tracking", "Makes an overlay follow a point in the native footage; x/y are fractions 0..1. Uses native patch tracking, not generic object detection.", p("clip_id", "string"), p("x", "number"), p("y", "number"), nativeOp = null),
        cap("track_camera", "tracking", "Native camera tracking keeps a point centred by moving and zooming the video; x/y fractions 0..1, zoom>=1.", p("clip_id", "string"), p("x", "number"), p("y", "number"), p("zoom", "number"), nativeOp = null),
        cap("list_speech_models", "audio", "Lists native caption and voice models/voices with download state.", p("kind", "string", false, "caption|voice|both"), p("voices", "boolean"), nativeOp = null),
        cap("run_speech_job", "audio", "Starts a native background speech/tracking job; downloads/runs asynchronously.", p("job", "string", true, "auto_captions|auto_lyrics|text_to_speech|speak_text|isolate_voice|track_object|track_camera"), p("clip_id", "string"), p("model_id", "string"), p("voice", "integer"), p("text", "string"), p("at_seconds", "number"), p("replace", "boolean"), p("on", "boolean"), p("x", "number"), p("y", "number"), p("zoom", "number"), nativeOp = null),
        cap("set_timeline_background", "project", "Stores the frame background for the editor to read.", p("background", "object", true), p("value"), nativeOp = "setTimelineExtra", note = "Uses the app's active-timeline extra key so no timeline id is needed."),
        cap("set_timeline_linkage", "project", "Turns magnetic linkage on or off.", p("value", "boolean", true), nativeOp = "setTimelineExtra", note = "Uses the app's active-timeline extra key."),
        cap("set_clip_name", "timeline", "Renames a clip without changing its content.", p("clip_id"), p("value", "string", true), nativeOp = "updateClip"),
        cap("set_clip_crop", "timeline", "Sets or clears a clip crop; fractions 0..1.", p("clip_id"), p("crop", "object"), p("clear"), nativeOp = "updateClip"),
        cap("set_muted", "audio", "Mutes or unmutes a single clip.", p("clip_id"), p("value", "boolean", true), nativeOp = "updateClip"),
        cap("set_preserve_pitch", "audio", "Sets pitch preservation for speed changes.", p("clip_id"), p("value", "boolean", true), nativeOp = "updateClip"),
        cap("set_flip", "timeline", "Mirrors a clip horizontally or vertically.", p("clip_id"), p("horizontal"), p("vertical"), nativeOp = "updateClip"),
        cap("set_audio_stream", "audio", "Picks which audio stream a clip plays, or resets to the first.", p("clip_id"), p("stream", "integer"), p("reset"), nativeOp = "updateClip"),
        cap("set_text_style", "text", "Patches a title's editable style.", p("clip_id"), p("style", "object", true), p("merge"), nativeOp = "updateClip"),
        cap("clear_text", "text", "Clears a clip's title styling without deleting the clip.", p("clip_id"), nativeOp = "updateClip"),
        cap("style_text_range", "text", "Styles a character range of a title.", p("clip_id"), p("start"), p("end"), p("patch"), nativeOp = "styleTextRange"),
        cap("clear_text_styles", "text", "Clears word-level styling.", p("clip_id"), p("start"), p("end"), nativeOp = "clearTextStyles"),
        cap("set_clip_cutout", "masks", "Sets or clears automatic cutout.", p("clip_id"), p("cutout", "object"), nativeOp = "setClipCutout"),
        cap("set_clip_stabilize", "masks", "Sets or clears stabilisation.", p("clip_id"), p("stabilize", "object"), nativeOp = "setClipStabilize"),
        cap("add_cutout_stroke", "masks", "Paints a brush correction stroke.", p("clip_id"), p("stroke", "object", true), nativeOp = "addCutoutStroke"),
        cap("set_canvas", "project", "Sets output frame size; needs timeline_id from the project document.", p("timeline_id", "string", true), p("width", "integer", true), p("height", "integer", true), p("fps"), nativeOp = "setTimelineVideo"),

        // Remaining native Command ops exposed through native_command
        cap("removeMedia", "native", "Removes a bin item and its clips.", p("mediaId", "string", true), destructive = true),
        cap("mergeClips", "native", "Rejoins continuous clip pieces.", p("clipIds", "array", true)),
        cap("consolidateClips", "native", "Replaces rendered clips with a media item.", p("clipIds", "array", true), p("item", "object", true)),
        cap("setMediaPlaceholder", "native", "Marks a bin item as a template slot.", p("mediaId"), p("placeholder")),
        cap("fillSlot", "native", "Fills a template slot with a file.", p("mediaId"), p("item")),
        cap("addClipAtFirstFree", "native", "Adds media to the first free lane.", p("mediaId"), p("start")),
        cap("addClipsInSequence", "native", "Adds several media items in order.", p("mediaIds"), p("trackId"), p("start"), p("ripple")),
        cap("addLayerClip", "native", "Adds a picture or sound layer.", p("trackId"), p("start"), p("duration"), p("effectId"), p("name"), p("sound")),
        cap("replaceClipMedia", "native", "Repoints a clip at probed media.", p("clipId"), p("item"), p("sourceStart"), p("enhanced"), p("offset")),
        cap("setClipEnhanced", "native", "Shows an enhanced copy or the original.", p("clipId"), p("on")),
        cap("updateClip", "native", "Applies a validated native ClipPatch.", p("clipId"), p("patch")),
        cap("addTrack", "native", "Adds a track.", p("bottom")),
        cap("removeTrack", "native", "Removes a track and its clips.", p("trackId"), destructive = true),
        cap("setTrackFlag", "native", "Sets visible or muted.", p("trackId"), p("flag"), p("value")),
        cap("insertTrack", "native", "Inserts a track at an index.", p("index")),
        cap("moveTrack", "native", "Moves a track.", p("trackId"), p("index")),
        cap("setTimelineExtra", "native", "Stores app data on the timeline.", p("key"), p("value")),
        cap("addTimeline", "native", "Adds a timeline."),
        cap("removeTimeline", "native", "Deletes a timeline.", p("timelineId"), destructive = true),
        cap("setTimelineVideo", "native", "Sets canvas and frame rate.", p("timelineId"), p("video")),
        cap("renameTimeline", "native", "Renames a timeline.", p("timelineId"), p("name")),
        cap("selectTimeline", "native", "Makes a timeline active.", p("timelineId")),
        cap("moveTimeline", "native", "Reorders timeline tabs without changing the active one.", p("timelineId", "string", true), p("index", "integer", true)),
        cap("addFont", "native", "Registers a font family for titles.", p("family", "string", true), p("path", "string", true)),
        cap("removeFont", "native", "Unregisters a font family; existing clips keep its name.", p("family", "string", true), destructive = true),
        cap("updateMediaPath", "native", "Relinks a bin item to a new absolute file path.", p("mediaId", "string", true), p("newPath", "string", true)),
        cap("setMediaColorRange", "native", "Sets a media item's colour range to limited, full, or source.", p("mediaId", "string", true), p("range", "string", true, "limited|full|null")),
    )

    private val byName = capabilities.associateBy { it.name.lowercase() } + capabilities
        .filter { it.name.contains('_') }
        .associateBy {
            it.name.split('_').joinToString("") { part -> part.replaceFirstChar { c -> c.uppercase() } }
                .lowercase()
        }

    val actions: List<String> = capabilities.map { it.name }

    /** Native Command ops the generic bridge may emit, derived from the catalogue. */
    val nativeOps: Set<String> = capabilities.filter { it.category == "native" }.mapNotNull { it.nativeOp }.toSet() + setOf(
        "addMedia", "addClip", "addTextClip", "addShapeClip", "addLayerClip",
        "setClipSpeedCurve", "setClipKey", "clearClipKey", "clearClipKeys", "setEffectKey",
        "clearEffectKey", "clearEffectKeys", "setClipCutout", "setClipStabilize",
        "addCutoutStroke", "moveClips", "trimClip", "splitClips", "replaceClipMedia",
        "setClipEnhanced", "freezeFrame", "mergeClips", "consolidateClips", "removeClips",
        "updateClip", "styleTextRange", "clearTextStyles", "setClipSpeed", "setClipTransform",
        "frameClip", "detachAudio", "reattachAudio", "addTrack", "removeTrack", "setTrackFlag",
        "insertTrack", "moveTrack", "setTimelineExtra", "addTimeline", "removeTimeline",
        "setTimelineVideo", "setTimelineBackground", "setTimelineLinkage", "renameTimeline",
        "selectTimeline", "moveTimeline", "addFont", "removeFont", "updateMediaPath", "setMediaColorRange",
    )

    fun find(name: String): Capability? = byName[name.lowercase()] ?: capabilities.firstOrNull {
        it.name.equals(name, true) || it.nativeOp?.equals(name, true) == true
    }

    fun catalogueJson(): org.json.JSONArray = org.json.JSONArray(capabilities.map { it.schema() })

    /** Compact enough for an AI system prompt while still being truthful and complete. */
    fun promptSummary(): String = capabilities.joinToString("\n") { c ->
        val args = c.params.joinToString(", ") { p ->
            if (p.required) "${p.name}:${p.type}" else "${p.name}?:${p.type}"
        }
        "- ${c.name}($args): ${c.description}${if (c.destructive) " [confirms before apply]" else ""}"
    }
}
