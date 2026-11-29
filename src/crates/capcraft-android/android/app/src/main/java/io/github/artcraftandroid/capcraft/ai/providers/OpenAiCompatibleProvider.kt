package io.github.artcraftandroid.capcraft.ai.providers

import android.util.Base64
import io.github.artcraftandroid.capcraft.settings.AiProviderConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One chat turn. Images are sent as base64 data URLs when the configured model accepts them. */
data class ChatMessage(
    val role: String,
    val content: String,
    val images: List<String> = emptyList(),
)

/** OpenAI-compatible chat provider. Used by OpenRouter and OpenAI configs. */
object OpenAiCompatibleProvider {
    fun chat(config: AiProviderConfig, system: String, user: String): String =
        chat(config, listOf(ChatMessage("system", system), ChatMessage("user", user)))

    /** Provider-independent multi-turn chat with optional image parts and a caller-chosen temperature. */
    fun chat(config: AiProviderConfig, messages: List<ChatMessage>, temperature: Double = 0.0): String {
        require(AiProviderSettingsValidation.validEndpoint(config.endpoint)) { "Endpoint must be http(s)" }
        require(config.model.isNotBlank()) { "Set a model in AI settings" }
        val array = JSONArray()
        messages.forEach { message ->
            val content = if (message.images.isEmpty()) message.content else JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", message.content))
                message.images.take(4).forEach { bytes ->
                    put(JSONObject().put("type", "image_url").put(
                        "image_url", JSONObject().put("url", "data:image/jpeg;base64,$bytes"),
                    ))
                }
            }
            array.put(JSONObject().put("role", message.role).put("content", content))
        }
        val body = JSONObject()
            .put("model", config.model)
            .put("messages", array)
            .put("temperature", temperature.coerceIn(0.0, 2.0))
            .toString()
        val connection = URL(config.endpoint).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 15_000
        connection.readTimeout = 120_000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        if (config.apiKey.isNotBlank()) connection.setRequestProperty("Authorization", "Bearer ${config.apiKey}")
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val raw = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) {
            val detail = runCatching { JSONObject(raw).optJSONObject("error")?.optString("message") }.getOrNull()
            throw IllegalStateException("AI request failed ($code)${detail?.let { ": $it" }.orEmpty()}")
        }
        val choices = JSONObject(raw).optJSONArray("choices")
        val content = if (choices != null && choices.length() > 0) {
            val message = choices.getJSONObject(0).optJSONObject("message")
            message?.optString("content").orEmpty().ifBlank { message?.optString("reasoning_content").orEmpty() }
        } else {
            raw
        }
        return content.trim().removePrefix("```json").removePrefix("```").substringBeforeLast("```").trim()
            .ifEmpty { throw IllegalStateException("Empty AI reply") }
    }

    fun dataUrl(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
}

internal object AiProviderSettingsValidation {
    fun validEndpoint(endpoint: String): Boolean {
        val value = endpoint.trim()
        return (value.startsWith("http://") || value.startsWith("https://")) && runCatching { URL(value) }.isSuccess
    }
}
