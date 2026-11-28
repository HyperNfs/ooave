package io.github.artcraftandroid.capcraft.ai.providers

import io.github.artcraftandroid.capcraft.settings.AiProviderConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Provider code must not depend on editor classes and must reject bad configuration. */
class OpenAiCompatibleProviderTest {
    @Test
    fun providerAcceptsOpenRouterConfig() {
        val config = AiProviderConfig("p1", "OpenRouter", "openrouter",
            "https://openrouter.ai/api/v1/chat/completions", "openai/gpt-4o-mini", "key")
        assertEquals("openrouter", config.preset)
        assertTrue(config.endpoint.startsWith("https://"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidEndpointFailsBeforeNetwork() {
        OpenAiCompatibleProvider.chat(
            AiProviderConfig("p2", "Bad", "custom", "file:///etc/passwd", "model", ""),
            "system", "user",
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankModelFailsBeforeNetwork() {
        OpenAiCompatibleProvider.chat(
            AiProviderConfig("p3", "Bad", "custom", "https://example.com/v1/chat/completions", "", ""),
            "system", "user",
        )
    }
}
