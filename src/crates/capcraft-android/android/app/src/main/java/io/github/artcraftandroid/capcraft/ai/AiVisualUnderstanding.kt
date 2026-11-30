package io.github.artcraftandroid.capcraft.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Hierarchical visual observations. Local sampling chooses a few real frames; a vision-capable
 * model describes only those frames with timestamps. Nothing here infers unseen content.
 */
object AiVisualUnderstanding {
    const val SYSTEM = """
        You inspect gameplay/video frames supplied by the user. Describe only what is visibly present in the exact timestamped frame.
        Reply with ONLY JSON: {"observations":[{"clip_id":"...","at_seconds":1.5,"observation":"...","confidence":0.0}]}.
        Name visible scenes, people, objects, actions, movement, UI text, and notable changes when they are actually visible.
        Never claim audio, speech, events between frames, emotions, genre, or editing style unless the frames show direct evidence.
        If a frame is unreadable, say so. Use confidence 0..1. Do not copy copyrighted characters/art into new assets.
    """

    data class ClipFrames(
        val clipId: String,
        val atSeconds: List<Double>,
        val images: List<String>,
        val context: String = "timeline clip",
    )

    fun frameTimes(durationUs: Long, count: Int): List<Double> {
        val n = count.coerceIn(1, 4)
        val duration = durationUs.coerceAtLeast(0) / 1_000_000.0
        return (0 until n).map { duration * (it + 0.5) / n }
    }

    fun prompt(batch: ClipFrames, instruction: String): String = JSONObject()
        .put("instruction", instruction.ifBlank { "Describe the supplied frames with exact timestamps." })
        .put("clip_id", batch.clipId)
        .put("context", batch.context)
        .put("frames", JSONArray().also { frames ->
            batch.atSeconds.take(batch.images.size).forEachIndexed { i, at ->
                frames.put(JSONObject().put("index", i).put("at_seconds", at).put("image_index", i))
            }
        })
        .toString(2)

    /** Strict parser: malformed replies become explicit errors instead of invented observations. */
    fun parse(reply: String, allowedClipIds: Set<String>): JSONObject {
        val errors = JSONArray()
        val observations = JSONArray()
        val root = runCatching { JSONObject(reply) }.getOrElse { e ->
            errors.put("Vision reply was not JSON: ${e.message ?: "parse error"}")
            return JSONObject().put("observations", observations).put("errors", errors)
        }
        val raw = root.optJSONArray("observations")
        if (raw == null || raw.length() == 0) {
            errors.put("Vision reply contained no observations")
            return JSONObject().put("observations", observations).put("errors", errors)
        }
        (0 until raw.length()).forEach { i ->
            val item = raw.optJSONObject(i) ?: return@forEach
            val clipId = item.optString("clip_id")
            val text = item.optString("observation").trim()
            val at = item.optDouble("at_seconds", -1.0)
            val confidence = item.optDouble("confidence", -1.0).coerceIn(0.0, 1.0)
            when {
                clipId !in allowedClipIds -> errors.put("Observation $i references unknown clip $clipId")
                text.isBlank() -> errors.put("Observation $i has empty text")
                at < 0.0 -> errors.put("Observation $i has no timestamp")
                else -> observations.put(JSONObject()
                    .put("clip_id", clipId)
                    .put("at_seconds", at)
                    .put("observation", text.take(1200))
                    .put("confidence", confidence))
            }
        }
        if (observations.length() == 0 && errors.length() == 0) errors.put("No valid observations were returned")
        return JSONObject().put("observations", observations).put("errors", errors)
    }

    /** Groups model observations into a timecoded, clip-ordered summary without adding claims. */
    fun summary(batches: List<ClipFrames>, parsed: List<JSONObject>): JSONObject {
        val byClip = JSONArray()
        batches.forEachIndexed { index, batch ->
            val result = parsed.getOrNull(index)
            val clipObservations = result?.optJSONArray("observations") ?: JSONArray()
            val entries = JSONArray()
            (0 until clipObservations.length()).forEach { i ->
                val item = clipObservations.optJSONObject(i) ?: return@forEach
                entries.put(JSONObject()
                    .put("clip_id", batch.clipId)
                    .put("at_seconds", item.optDouble("at_seconds", 0.0))
                    .put("observation", item.optString("observation"))
                    .put("confidence", item.optDouble("confidence", 0.0)))
            }
            byClip.put(JSONObject()
                .put("clip_id", batch.clipId)
                .put("context", batch.context)
                .put("frame_times_seconds", JSONArray().also { a -> batch.atSeconds.forEach { a.put(it) } })
                .put("analysis_failed", result?.optBoolean("analysis_failed", false) == true)
                .put("errors", result?.optJSONArray("errors") ?: JSONArray())
                .put("observations", entries))
        }
        return JSONObject()
            .put("method", "vision_model_on_sampled_frames")
            .put("claim_scope", "Only the supplied frames were inspected; events between frames were not watched.")
            .put("clips", byClip)
    }

    /**
     * One vision call per clip keeps each request within the provider image limit and preserves
     * clip identity. Failures are recorded per clip; no observation is fabricated as a fallback.
     */
    suspend fun observe(
        batches: List<ClipFrames>,
        instruction: String,
        maxClips: Int = 8,
        responder: (ClipFrames) -> String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val limited = batches.take(maxClips.coerceAtLeast(0))
        val results = JSONArray()
        var failed = 0
        var frameCount = 0
        limited.forEach { batch ->
            frameCount += batch.images.size
            val outcome = runCatching { responder(batch) }.getOrElse { e ->
                failed++
                val message = e.message ?: "Vision request failed"
                results.put(JSONObject()
                    .put("clip_id", batch.clipId)
                    .put("analysis_failed", true)
                    .put("errors", JSONArray().put(message))
                    .put("error", message))
                return@forEach
            }
            val parsed = parse(outcome, setOf(batch.clipId))
            val errors = parsed.optJSONArray("errors") ?: JSONArray()
            val ok = (parsed.optJSONArray("observations")?.length() ?: 0) > 0 && errors.length() == 0
            if (!ok) failed++
            results.put(JSONObject()
                .put("clip_id", batch.clipId)
                .put("analysis_failed", !ok)
                .put("errors", errors)
                .put("observations", parsed.optJSONArray("observations") ?: JSONArray()))
        }
        val successes = results.length() - failed
        val summary = summary(limited, (0 until results.length()).mapNotNull { results.optJSONObject(it) })
        summary.put("requested_clip_count", batches.size)
        summary.put("analyzed_clip_count", limited.size)
        summary.put("vision_clip_count", successes)
        summary.put("frame_count", frameCount)
        summary.put("analysis_failed", limited.isNotEmpty() && successes == 0)
        summary.put("truncated", limited.size < batches.size)
        if (limited.isEmpty() && batches.isNotEmpty()) {
            summary.put("error", "No decodable frames were available for visual observation")
        } else if (successes == 0 && limited.isNotEmpty()) {
            summary.put("error", "Vision analysis failed for every requested clip; no visual observations were used")
        }
        summary
    }
}
