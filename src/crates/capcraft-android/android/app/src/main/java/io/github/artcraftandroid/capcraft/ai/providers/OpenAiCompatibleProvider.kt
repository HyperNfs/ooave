package io.github.artcraftandroid.capcraft.ai.providers

import io.github.artcraftandroid.capcraft.settings.AiProviderConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** OpenAI-compatible chat provider. Used by OpenRouter and OpenAI configs. */
object OpenAiCompatibleProvider {
    fun chat(config: AiProviderConfig, system: String, user: String): String {
        require(AiProviderSettingsValidation.validEndpoint(config.endpoint)) { "Endpoint must be http(s)" }
        require(config.model.isNotBlank()) { "Set a model in AI settings" }
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", user))
        val body = JSONObject()
            .put("model", config.model)
            .put("messages", messages)
            .put("temperature", 0)
            .toString()
        val connection = URL(config.endpoint).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        if (config.apiKey.isNotBlank()) connection.setRequestProperty("Authorization", "Bearer ${config.apiKey}")
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val raw = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) throw IllegalStateException("AI request failed ($code)")
        val choices = JSONObject(raw).optJSONArray("choices")
        val content = if (choices != null && choices.length() > 0) {
            choices.getJSONObject(0).optJSONObject("message")?.optString("content").orEmpty()
        } else {
            raw
        }
        return content.trim().removePrefix("```json").removeSuffix("```").trim().ifEmpty { throw IllegalStateException("Empty AI reply") }
    }
}

internal object AiProviderSettingsValidation {
    fun validEndpoint(endpoint: String): Boolean {
        val value = endpoint.trim()
        return (value.startsWith("http://") || value.startsWith("https://")) && runCatching { URL(value) }.isSuccess
    }
}
