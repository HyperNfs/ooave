package io.github.artcraftandroid.capcraft.ai.media

import android.graphics.Bitmap
import android.net.Uri
import org.json.JSONObject

/** A device media attachment kept out of the project until the user asks to import it. */
data class AiAttachment(
    val id: String,
    val uri: Uri?,
    val name: String = "",
    val isVideo: Boolean,
    val durationMs: Long = 0,
    val role: Role = Role.PROJECT_FOOTAGE,
    val thumbnail: Bitmap? = null,
    val imageBytes: ByteArray? = null,
) {
    enum class Role { PROJECT_FOOTAGE, REFERENCE_VIDEO, REFERENCE_IMAGE, SCREENSHOT, OTHER }

    fun json(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("kind", if (isVideo) "video" else "image")
        .put("duration_seconds", durationMs / 1000.0).put("role", role.name)
        .put("attached_context", true)
        .put("has_local_file", uri != null)
}
