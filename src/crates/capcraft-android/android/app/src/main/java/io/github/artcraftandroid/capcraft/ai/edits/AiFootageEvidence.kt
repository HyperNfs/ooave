package io.github.artcraftandroid.capcraft.ai.edits

import android.graphics.Bitmap
import io.github.artcraftandroid.capcraft.core.filmstrip
import io.github.artcraftandroid.capcraft.core.still
import io.github.artcraftandroid.capcraft.core.waveform
import io.github.artcraftandroid.capcraft.engine.toBitmap
import org.json.JSONArray
import org.json.JSONObject

/** Tiny local evidence pack for footage: one strip + one waveform peak summary. No frames go to the AI. */
object AiFootageEvidence {
    fun pack(path: String, projectPath: String, atUs: Long, width: Int = 320): JSONObject {
        val endUs = atUs + 1_000_000L
        val strip = runCatching { filmstrip(path, atUs, endUs, 4u, 80u).toBitmap() }
        val wave = runCatching { waveform(path, projectPath, atUs, endUs, 64u) }
        val peaks = wave.getOrNull()
        return JSONObject()
            .put("path", path)
            .put("at_seconds", atUs / 1_000_000.0)
            .put("filmstrip_available", strip.isSuccess)
            .put("filmstrip_width", strip.getOrNull()?.width ?: 0)
            .put("filmstrip_height", strip.getOrNull()?.height ?: 0)
            .put("waveform_available", peaks != null)
            .put("waveform_peak_count", peaks?.size ?: 0)
            .put("peak_summary", JSONArray().also { out ->
                peaks?.let { p -> (0 until 8).forEach { i -> out.put(p[i * p.size / 8]) } }
            })
    }

    /** Mean brightness by tile of a local filmstrip, plus huge-change candidates. Still no visual content is sent. */
    fun sceneHints(path: String, fromUs: Long, toUs: Long, count: Int = 12): JSONObject {
        val frames = count.coerceIn(2, 60)
        val picture = runCatching { filmstrip(path, fromUs, toUs, frames.toUInt(), 80u).toBitmap() }.getOrNull()
            ?: return JSONObject().put("available", false)
        val tileWidth = picture.width / frames
        val brightness = ArrayList<Double>(frames)
        val bitmap = picture.copy(Bitmap.Config.ARGB_8888, false)
        for (i in 0 until frames) {
            var sum = 0L
            var samples = 0
            for (y in 0 until picture.height step 4) {
                for (x in (i * tileWidth) until ((i + 1) * tileWidth) step 4) {
                    val c = bitmap.getPixel(x, y)
                    sum += ((c shr 16) and 0xff) + ((c shr 8) and 0xff) + (c and 0xff)
                    samples += 3
                }
            }
            brightness.add(if (samples == 0) 0.0 else sum.toDouble() / samples)
        }
        val scores = FloatArray(frames - 1) { i -> kotlin.math.abs(brightness[i + 1] - brightness[i]).toFloat() }
        return JSONObject()
            .put("available", true)
            .put("frame_count", frames)
            .put("brightness", JSONArray().also { a -> brightness.forEach { a.put(it) } })
            .put("change_candidates", JSONArray().also { a -> AiSceneChanges.candidates(scores).forEach { a.put(it) } })
    }

    /** Kept for API symmetry; callers only need the JSON pack. */
    fun bitmap(path: String, atUs: Long, width: Int): Bitmap? =
        runCatching { still(path, atUs, width.toUInt()).toBitmap() }.getOrNull()
}
