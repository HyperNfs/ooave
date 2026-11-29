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

    /** Kept for API symmetry; callers only need the JSON pack. */
    fun bitmap(path: String, atUs: Long, width: Int): Bitmap? =
        runCatching { still(path, atUs, width.toUInt()).toBitmap() }.getOrNull()
}
