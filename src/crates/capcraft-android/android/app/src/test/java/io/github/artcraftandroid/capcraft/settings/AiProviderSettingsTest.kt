package io.github.artcraftandroid.capcraft.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for provider defaults, migration and endpoint validation. */
class AiProviderSettingsTest {
    @Test
    fun openRouterPresetHasRealEndpointAndModel() {
        assertEquals(AiProviderSettings.OPENROUTER_ENDPOINT, AiProviderSettings.defaultEndpoint(AiProviderSettings.PRESET_OPENROUTER))
        assertEquals(AiProviderSettings.OPENROUTER_MODEL, AiProviderSettings.defaultModel(AiProviderSettings.PRESET_OPENROUTER))
    }

    @Test
    fun legacyOpenRouterConfigIsPreservedWithoutReentry() {
        val endpoint = "https://openrouter.ai/api/v1/chat/completions"
        val model = "anthropic/claude-3.7-sonnet"
        val key = "sk-or-v1-legacy-key"
        val migrated = AiProviderSettings.migratedConfig(endpoint, model, key)
        assertEquals(endpoint, migrated.endpoint)
        assertEquals(model, migrated.model)
        assertEquals(key, migrated.apiKey)
        assertEquals(AiProviderSettings.PRESET_OPENROUTER, migrated.preset)
    }

    @Test
    fun customEndpointKeepsItsValues() {
        val migrated = AiProviderSettings.migratedConfig("http://192.168.1.5:1234/v1/chat/completions", "local-model", "secret")
        assertEquals(AiProviderSettings.PRESET_CUSTOM, migrated.preset)
        assertEquals("local-model", migrated.model)
        assertEquals("secret", migrated.apiKey)
    }

    @Test
    fun endpointValidationRejectsUnsafeSchemes() {
        assertTrue(AiProviderSettings.isValidEndpoint("https://openrouter.ai/api/v1/chat/completions"))
        assertFalse(AiProviderSettings.isValidEndpoint("file:///etc/passwd"))
        assertFalse(AiProviderSettings.isValidEndpoint("not a url"))
    }

    @Test
    fun secretIsNeverReportedInKeyLabel() {
        assertFalse(AiProviderSettings.keyLabel("sk-very-secret").contains("secret"))
        assertEquals("Not set", AiProviderSettings.keyLabel(""))
    }
}
