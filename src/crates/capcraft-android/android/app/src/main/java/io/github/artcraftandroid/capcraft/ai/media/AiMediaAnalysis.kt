package io.github.artcraftandroid.capcraft.ai.media

import io.github.artcraftandroid.capcraft.ai.edits.AiFootageEvidence
import io.github.artcraftandroid.capcraft.core.filmstrip
import io.github.artcraftandroid.capcraft.core.waveform
import io.github.artcraftandroid.capcraft.engine.toBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/**
 * Local, timecoded media understanding. Sampling, scene hints and audio peaks stay on the device;
 * only explicitly selected frames are sent to a vision-capable model, never guessed.
 */
object AiMediaAnalysis {
    data class Sampling(val seconds: Double = 30.0, val frames: Int = 8, val width: Int = 160)

    /** Hierarchical clip summary: structure, evenly sampled scene hints and audio peaks. */
    fun analyze(path: String, projectPath: String, durationUs: Long, sampling: Sampling = Sampling()): JSONObject {
        val duration = durationUs.coerceAtLeast(0)
        val sectionCount = maxOf(1, (duration / 1_000_000L / sampling.seconds.coerceAtLeast(1.0)).toInt())
        val sections = JSONArray()
        for (i in 0 until sectionCount) {
            val from = duration * i / sectionCount
            val to = duration * (i + 1) / sectionCount
            val hints = runCatching { AiFootageEvidence.sceneHints(path, from, to, sampling.frames.coerceIn(2, 60)) }
                .getOrNull() ?: JSONObject().put("available", false)
            val peaks = runCatching { waveform(path, projectPath, from, to, 32u) }.getOrNull()
            sections.put(JSONObject()
                .put("index", i)
                .put("start_seconds", from / 1_000_000.0)
                .put("end_seconds", to / 1_000_000.0)
                .put("scene_hints", hints)
                .put("sample_frame_times_seconds", JSONArray().also { a ->
                    val n = sampling.frames.coerceIn(2, 60)
                    for (i in 0 until n) a.put((i + 0.5) * (to - from) / n / 1_000_000.0 + from / 1_000_000.0)
                })
                .put("frames_extracted", runCatching { frames(path, from, to, 3, 160).size }.getOrDefault(0))
                .put("audio_peaks", JSONArray().also { array ->
                    peaks?.let { p -> (0 until 8).forEach { k -> array.put(p[k * p.size / 8]) } }
                })
                .put("silence_certain", peaks != null && peaks.maxOrNull()?.let { it < 0.01f } == true)
            )
        }
        return JSONObject()
            .put("path", path)
            .put("duration_seconds", duration / 1_000_000.0)
            .put("file_bytes", runCatching { File(path).length() }.getOrDefault(0L))
            .put("section_count", sectionCount)
            .put("sections", sections)
            .put("visual_frames_available", runCatching { frames(path, 0, duration, 4, 160).isNotEmpty() }.getOrDefault(false))
            .put("limitations", "Brightness and waveform peaks are local signals, not visual recognition, speech recognition or beat detection. Visual frames are extracted when decoding succeeds and are only sent to a vision-capable model when explicitly attached.")
    }

    /** Extracts small JPEG frames from a decoded video for an explicitly vision-capable model. */
    fun frames(path: String, fromUs: Long, toUs: Long, count: Int, width: Int = 320): List<ByteArray> {
        val n = count.coerceIn(1, 12)
        val strip = runCatching { filmstrip(path, fromUs, toUs, n.toUInt(), width.coerceIn(80, 640).toUInt()).toBitmap() }.getOrNull()
            ?: return emptyList()
        val tile = strip.width / n
        return (0 until n).mapNotNull { i ->
            val bitmap = android.graphics.Bitmap.createBitmap(strip, i * tile, 0, tile, strip.height)
            val stream = java.io.ByteArrayOutputStream()
            if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, stream)) null else stream.toByteArray()
        }
    }

    /** Coarse motion score between adjacent sampled frames; not object or action recognition. */
    fun motion(path: String, fromUs: Long, toUs: Long, frames: Int = 12): JSONObject {
        val bitmaps = (0 until frames.coerceIn(2, 30)).map { i ->
            val at = fromUs + (toUs - fromUs) * i / frames
            runCatching { filmstrip(path, at, at + 40_000L, 1u, 64u).toBitmap() }.getOrNull()
        }
        val scores = JSONArray()
        for (i in 1 until bitmaps.size) {
            val a = bitmaps[i - 1] ?: continue
            val b = bitmaps[i] ?: continue
            var diff = 0L
            var samples = 0
            for (y in 0 until minOf(a.height, b.height) step 4) {
                for (x in 0 until minOf(a.width, b.width) step 4) {
                    diff += abs((a.getPixel(x, y) and 0xffffff) - (b.getPixel(x, y) and 0xffffff))
                    samples++
                }
            }
            scores.put(if (samples == 0) 0.0 else diff.toDouble() / samples)
        }
        return JSONObject().put("start_seconds", fromUs / 1_000_000.0).put("motion_scores", scores)
    }
}
