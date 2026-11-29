package io.github.artcraftandroid.capcraft.settings

import android.content.Context
import androidx.core.content.edit

private const val PREFS = "ooave-ai-modes"
private const val KEY_MODE = "mode"
private const val KEY_SMALL_PROVIDER = "small_provider_id"
private const val KEY_LARGE_PROVIDER = "large_provider_id"
private const val KEY_AUTO_APPLY = "auto_apply"
private const val KEY_SMALL_TEMP = "small_temperature"
private const val KEY_LARGE_TEMP = "large_temperature"

enum class AiMode { SMALL, LARGE }

data class AiModeConfig(
    val mode: AiMode = AiMode.SMALL,
    val smallProviderId: String? = null,
    val largeProviderId: String? = null,
    val autoApply: Boolean = false,
    val smallTemperature: Double = 0.0,
    val largeTemperature: Double = 0.2,
)

/** Lightweight per-mode model selection and proposal-approval setting. */
class AiModeSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): AiModeConfig = AiModeConfig(
        mode = AiMode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) } ?: AiMode.SMALL,
        smallProviderId = prefs.getString(KEY_SMALL_PROVIDER, null),
        largeProviderId = prefs.getString(KEY_LARGE_PROVIDER, null),
        autoApply = prefs.getBoolean(KEY_AUTO_APPLY, false),
        smallTemperature = runCatching { prefs.getString(KEY_SMALL_TEMP, null)?.toDouble() }.getOrNull() ?: 0.0,
        largeTemperature = runCatching { prefs.getString(KEY_LARGE_TEMP, null)?.toDouble() }.getOrNull() ?: 0.2,
    )

    fun save(config: AiModeConfig) = prefs.edit {
        putString(KEY_MODE, config.mode.name)
        putString(KEY_SMALL_PROVIDER, config.smallProviderId)
        putString(KEY_LARGE_PROVIDER, config.largeProviderId)
        putBoolean(KEY_AUTO_APPLY, config.autoApply)
        putString(KEY_SMALL_TEMP, config.smallTemperature.toString())
        putString(KEY_LARGE_TEMP, config.largeTemperature.toString())
    }

    fun providerFor(config: AiModeConfig, mode: AiMode, providers: List<AiProviderConfig>): AiProviderConfig? {
        val selected = if (mode == AiMode.SMALL) config.smallProviderId else config.largeProviderId
        return providers.firstOrNull { it.id == selected } ?: providers.firstOrNull()
    }
}
