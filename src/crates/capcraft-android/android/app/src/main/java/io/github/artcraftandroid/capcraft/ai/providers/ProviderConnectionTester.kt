package io.github.artcraftandroid.capcraft.ai.providers

import io.github.artcraftandroid.capcraft.settings.AiProviderConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Tests an endpoint with one minimal chat request. Never echoes the key or response body. */
object ProviderConnectionTester {
    suspend fun test(config: AiProviderConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val reply = OpenAiCompatibleProvider.chat(
                config.copy(model = config.model.ifBlank { "test" }),
                "Reply with OK only.",
                "Connection test",
            )
            if (reply.isEmpty()) throw IllegalStateException("Empty reply")
            "Connected"
        }
    }
}

/** Extracts a safe, readable message for UI; the response itself is never shown. */
fun connectionError(error: Throwable): String = error.message?.take(160) ?: "Connection failed"
