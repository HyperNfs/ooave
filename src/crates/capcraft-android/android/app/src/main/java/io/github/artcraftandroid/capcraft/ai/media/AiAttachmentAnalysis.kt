package io.github.artcraftandroid.capcraft.ai.media

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Result of making a picked URI durable enough to decode and returning timecoded evidence. */
data class AttachmentAnalysis(
    val analysis: JSONObject,
    val frameCount: Int,
    val copiedPath: String?,
) {
    fun isUsable(): Boolean = frameCount > 0 && !analysis.optBoolean("analysis_failed", false)
}

/** Copies a picker result into app cache, analyzes it, and reports decoding failures explicitly. */
object AiAttachmentAnalysis {
    fun analyze(context: Context, uri: Uri, durationMs: Long, projectPath: String): AttachmentAnalysis {
        val dir = File(context.cacheDir, "ai-reference-media").also { it.mkdirs() }
        val file = File(dir, "ref-${System.currentTimeMillis()}-${uri.hashCode()}.bin")
        val analysis = JSONObject()
            .put("attachment_uri", uri.toString())
            .put("duration_seconds", durationMs / 1000.0)
        try {
            val opened = context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { input.copyTo(it, 1 shl 16) }
            } != null
            val copied = opened && file.length() > 0
            if (!copied) {
                analysis.put("analysis_failed", true)
                analysis.put("error", "Media could not be opened from the Android picker URI")
                return AttachmentAnalysis(analysis, 0, null)
            }
            val durationUs = if (durationMs > 0) durationMs * 1_000L else 0L
            val media = AiMediaAnalysis.analyze(file.absolutePath, projectPath, durationUs)
            val frameCount = media.optJSONArray("sections")?.let { sections ->
                (0 until sections.length()).sumOf { sections.optJSONObject(it)?.optInt("frames_extracted", 0) ?: 0 }
            } ?: 0
            analysis.put("media", media)
            analysis.put("frames_extracted", frameCount)
            analysis.put("analysis_failed", frameCount == 0 && durationUs > 0)
            if (frameCount == 0 && durationUs > 0) {
                analysis.put("error", "Video decoding failed; no frames could be extracted")
            }
            return AttachmentAnalysis(analysis, frameCount, file.absolutePath)
        } catch (e: Exception) {
            analysis.put("analysis_failed", true)
            analysis.put("error", e.message ?: "Media analysis failed")
            return AttachmentAnalysis(analysis, 0, if (file.exists()) file.absolutePath else null)
        }
    }

    /** Bundles extracted low-resolution frames as data URLs for a vision-capable model. */
    fun visualFrameDataUrls(
        context: Context,
        uri: Uri,
        durationMs: Long,
        count: Int = 4,
    ): List<String> {
        val dir = File(context.cacheDir, "ai-reference-media").also { it.mkdirs() }
        val file = File(dir, "frames-${System.currentTimeMillis()}-${uri.hashCode()}.bin")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { input.copyTo(it, 1 shl 16) }
            } ?: return emptyList()
            val durationUs = durationMs * 1_000L
            if (file.length() == 0L || durationUs <= 0L) return emptyList()
            val frames = AiMediaAnalysis.frames(file.absolutePath, 0, durationUs, count, 160)
            frames.map(io.github.artcraftandroid.capcraft.ai.providers.OpenAiCompatibleProvider::dataUrl)
        } catch (_: Exception) {
            emptyList()
        } finally {
            runCatching { file.delete() }
        }
    }
}
