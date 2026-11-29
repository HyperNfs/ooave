package io.github.artcraftandroid.capcraft.ai

import io.github.artcraftandroid.capcraft.ai.media.AiAttachment
import io.github.artcraftandroid.capcraft.settings.AiMode
import org.json.JSONArray
import org.json.JSONObject

/** Pure scope/diagnosis helpers shared by the AI panel and its JVM regression tests. */
object AiWorkflows {
    data class ClipRef(
        val id: String,
        val trackId: String,
        val kind: String,
        val path: String,
        val durationUs: Long,
        val sourceStartUs: Long,
    )

    enum class Scope { SELECTED, TRACK, ALL }

    const val YOUTUBE_LIMITATION = "YouTube URLs alone cannot be watched in this build. Attach a local video for frame and audio analysis."

    fun trackIdOf(clips: List<ClipRef>, attachedId: String?, selectedId: String?): String? =
        attachedId?.let { id -> clips.firstOrNull { it.id == id }?.trackId }
            ?: selectedId?.let { id -> clips.firstOrNull { it.id == id }?.trackId }

    fun requestedClipIds(
        prompt: String,
        mode: AiMode,
        clips: List<ClipRef>,
        trackId: String?,
        hasVideoAttachment: Boolean,
    ): List<String> {
        val explicitTrack = prompt.contains("track", true)
        val allVideos = prompt.contains("entire video", true) || prompt.contains("whole video", true) ||
            prompt.contains("all footage", true) || prompt.contains("every video", true) ||
            prompt.contains("all videos", true) || prompt.contains("every clip", true)
        val scope = when {
            explicitTrack && trackId != null -> Scope.TRACK
            explicitTrack -> Scope.ALL
            allVideos || mode == AiMode.LARGE || hasVideoAttachment -> Scope.ALL
            else -> Scope.SELECTED
        }
        return when (scope) {
            Scope.TRACK -> trackClips(clips, trackId).map { it.id }
            Scope.ALL -> clips.filter { it.kind.equals("video", true) }.map { it.id }
            Scope.SELECTED -> emptyList()
        }
    }

    /** Per-clip analysis pack with resolved file paths and explicit per-clip failures. */
    fun analyzeClips(
        clips: List<ClipRef>,
        ids: List<String>,
        analyze: (path: String, durationUs: Long) -> JSONObject,
    ): JSONObject {
        val byId = clips.associateBy { it.id }
        val results = JSONArray()
        ids.forEach { id ->
            val clip = byId[id]
            if (clip == null) {
                results.put(JSONObject().put("clip_id", id).put("analysis_failed", true)
                    .put("error", "Clip id $id not found on the timeline"))
                return@forEach
            }
            val path = clip.path
            if (path.isBlank()) {
                results.put(JSONObject().put("clip_id", id).put("track_id", clip.trackId)
                    .put("analysis_failed", true).put("error", "Clip has no readable media path"))
                return@forEach
            }
            val media = runCatching { analyze(path, clip.durationUs.coerceAtLeast(1L)) }
                .getOrElse { JSONObject().put("analysis_failed", true).put("error", it.message ?: "Analyzer threw") }
            val frames = media.optJSONArray("sections")?.let { sections ->
                (0 until sections.length()).sumOf { sections.optJSONObject(it)?.optInt("frames_extracted", 0) ?: 0 }
            } ?: 0
            val failed = frames == 0 || media.optBoolean("analysis_failed", false)
            val error = when {
                failed && media.optString("error", "").isNotBlank() -> media.optString("error")
                frames == 0 -> "No frames decoded from clip"
                media.optBoolean("analysis_failed", false) -> "Analyzer reported failure with no details"
                else -> ""
            }
            results.put(JSONObject().put("clip_id", id).put("track_id", clip.trackId)
                .put("name", clip.nameOrId()).put("media_path", path)
                .put("frames_extracted", frames)
                .put("analysis_failed", failed)
                .put("error", error.ifBlank { JSONObject.NULL })
                .put("analysis", media))
        }
        val decoded = (0 until results.length()).sumOf { results.optJSONObject(it)?.optInt("frames_extracted", 0) ?: 0 }
        val clipErrors = (0 until results.length()).mapNotNull { results.optJSONObject(it)?.optString("error", "")?.takeIf { e -> e.isNotBlank() } }
        val failed = ids.isNotEmpty() && decoded == 0
        val error = when {
            failed && clipErrors.isNotEmpty() -> clipErrors.first()
            failed -> "No video frames could be decoded from any requested clip"
            else -> ""
        }
        return JSONObject()
            .put("scope", if (ids.size == 1) "selected" else if (ids.isEmpty()) "none" else "multi_clip")
            .put("requested_clip_count", ids.size)
            .put("analyzed_clip_count", (0 until results.length()).count { results.optJSONObject(it)?.optBoolean("analysis_failed", true) == false })
            .put("decoded_frame_count", decoded)
            .put("clips", results)
            .put("analysis_failed", failed)
            .put("error", error.ifBlank { JSONObject.NULL })
    }

    private fun ClipRef.nameOrId(): String = id

    fun scope(prompt: String, mode: AiMode, hasVideoAttachment: Boolean): Scope = when {
        prompt.contains("track", true) -> Scope.TRACK
        prompt.contains("entire video", true) || prompt.contains("whole video", true) ||
            prompt.contains("all footage", true) || prompt.contains("every video", true) ||
            prompt.contains("all videos", true) || mode == AiMode.LARGE -> Scope.ALL
        hasVideoAttachment -> Scope.ALL
        else -> Scope.SELECTED
    }

    fun trackClips(clips: List<ClipRef>, trackId: String?): List<ClipRef> =
        if (trackId == null) emptyList() else clips.filter {
            it.trackId == trackId && it.kind.equals("video", ignoreCase = true)
        }

    fun youtubeUrls(text: String): List<String> = Regex("""https?://\S+""").findAll(text)
        .map { it.value.trim(')', ',', '.', '"', '\'') }
        .filter { it.contains("youtu.be", true) || it.contains("youtube.com", true) }
        .toList()

    /** Deterministic reference handling: never claim a URL was watched without actual media access. */
    fun youtubeReference(urls: List<String>, hasAttachedVideo: Boolean): JSONObject {
        val first = urls.firstOrNull().orEmpty()
        if (urls.isEmpty()) return JSONObject().put("kind", "youtube_reference").put("detected", false)
        return JSONObject()
            .put("kind", "youtube_reference")
            .put("detected", true)
            .put("url", first)
            .put("urls", JSONArray(urls))
            .put("accessible", false)
            .put("has_attached_video", hasAttachedVideo)
            .put("status", if (hasAttachedVideo) "ATTACHED_ALTERNATIVE" else "MEDIA_INACCESSIBLE")
            .put(
                "message",
                if (hasAttachedVideo) {
                    "YouTube URL detected as a reference. Direct streaming is unavailable; the attached video will be analyzed instead."
                } else {
                    "YouTube URL detected as a reference video. This build cannot access YouTube media streams, so the video was not watched. Attach the video file to analyze its real frames, audio and pacing."
                },
            )
            .put(
                "limitation",
                "No compliant accessible YouTube media source is configured. Title, thumbnail, comments or metadata are not a substitute for watching the video.",
            )
    }

    /** Evenly spaced frame timestamps actually attached to the model request. */
    fun frameTimes(durationUs: Long, count: Int): JSONArray {
        val n = count.coerceIn(1, 12).toDouble()
        val duration = durationUs.coerceAtLeast(0) / 1_000_000.0
        return JSONArray().also { out ->
            for (i in 0 until n.toInt()) out.put(duration * (i + 0.5) / n)
        }
    }

    fun requestJson(prompt: String, analysis: JSONObject?, attachments: List<AiAttachment>, urls: List<String>): JSONObject =
        JSONObject()
            .put("request", prompt)
            .put("analysis", analysis ?: JSONObject.NULL)
            .put("attachments", JSONArray(attachments.map { it.json() }))
            .put("youtube_urls", JSONArray(urls))
            .put("has_youtube_url", urls.isNotEmpty())
            .put("attachment_ids", JSONArray(attachments.map { it.id }))

    fun visibleFailure(error: String?): String = error?.takeIf { it.isNotBlank() }?.let { "Analysis failed: $it" }
        ?: "Analysis failed: no usable result. Check media access, decoding and provider availability."

    /** Small Mode zoom regression: native keyframe sequence on the attached/selected clip. */
    fun smallModeZoomCall(clipId: String, atSeconds: Double = 1.0, endSeconds: Double = 2.5): JSONObject =
        JSONObject().put("action", "set_keyframe_sequence").put("arguments", JSONObject()
            .put("clip_id", clipId).put("property", "scale")
            .put("keys", JSONArray()
                .put(JSONObject().put("at_seconds", atSeconds).put("value", 1.0))
                .put(JSONObject().put("at_seconds", endSeconds).put("value", 1.3))))
}
