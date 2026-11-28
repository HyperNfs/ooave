package io.github.artcraftandroid.capcraft.settings

/** Provider metadata and migration rules. Provider code never imports editor code. */
data class AiProviderConfig(
    val id: String,
    val name: String,
    val preset: String,
    val endpoint: String,
    val model: String,
    val apiKey: String = "",
)

object AiProviderSettings {
    const val LEGACY_PREFS = "capcraft-ai"
    const val PREFS = "ooave-ai-providers"
    const val PRESET_OPENROUTER = "openrouter"
    const val PRESET_OPENAI = "openai"
    const val PRESET_CUSTOM = "custom"

    const val OPENROUTER_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
    const val OPENAI_ENDPOINT = "https://api.openai.com/v1/chat/completions"
    const val OPENROUTER_MODEL = "openai/gpt-4o-mini"
    const val OPENAI_MODEL = "gpt-4o-mini"

    fun newId(): String = "p-" + java.util.UUID.randomUUID().toString().take(8)

    fun presetForEndpoint(endpoint: String): String = when {
        endpoint.contains("openrouter", ignoreCase = true) -> PRESET_OPENROUTER
        endpoint.contains("api.openai.com", ignoreCase = true) -> PRESET_OPENAI
        else -> PRESET_CUSTOM
    }

    fun defaultEndpoint(preset: String): String = when (preset) {
        PRESET_OPENROUTER -> OPENROUTER_ENDPOINT
        PRESET_OPENAI -> OPENAI_ENDPOINT
        else -> ""
    }

    fun defaultModel(preset: String): String = when (preset) {
        PRESET_OPENROUTER -> OPENROUTER_MODEL
        PRESET_OPENAI -> OPENAI_MODEL
        else -> ""
    }

    fun newProvider(preset: String): AiProviderConfig {
        val title = when (preset) {
            PRESET_OPENROUTER -> "OpenRouter"
            PRESET_OPENAI -> "OpenAI"
            else -> "Custom provider"
        }
        return AiProviderConfig(newId(), title, preset, defaultEndpoint(preset), defaultModel(preset))
    }

    /** Turns the old panel-only settings into a named provider without changing endpoint/model/key. */
    fun migratedConfig(endpoint: String, model: String, apiKey: String): AiProviderConfig {
        val trimmed = endpoint.trim()
        val preset = presetForEndpoint(trimmed)
        val title = if (preset == PRESET_OPENROUTER) "OpenRouter (migrated)" else "OpenAI-compatible (migrated)"
        return AiProviderConfig(
            id = newId(),
            name = title,
            preset = preset,
            endpoint = if (trimmed.isEmpty()) defaultEndpoint(preset) else trimmed,
            model = model.trim().ifEmpty { defaultModel(preset) },
            apiKey = apiKey.trim(),
        )
    }

    fun isValidEndpoint(endpoint: String): Boolean {
        val value = endpoint.trim()
        return (value.startsWith("http://") || value.startsWith("https://")) &&
            runCatching { java.net.URL(value) }.isSuccess
    }

    /** No key fragment is shown in the UI; this only says whether one exists. */
    fun keyLabel(apiKey: String): String = if (apiKey.isBlank()) "Not set" else "Saved"
}
