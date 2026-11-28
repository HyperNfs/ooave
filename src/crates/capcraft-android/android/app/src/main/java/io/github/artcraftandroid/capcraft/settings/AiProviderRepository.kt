package io.github.artcraftandroid.capcraft.settings

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Provider configurations. Secrets live in [SecretStore], never in these JSON records. */
class AiProviderRepository(context: Context) {
    private val app = context.applicationContext
    private val prefs: SharedPreferences = app.getSharedPreferences(AiProviderSettings.PREFS, Context.MODE_PRIVATE)
    private val secrets = SecretStore(app)

    init { migrate() }

    fun list(): List<AiProviderConfig> {
        val raw = prefs.getString(KEY_PROVIDERS, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id")
            if (id.isBlank()) return@mapNotNull null
            AiProviderConfig(
                id = id,
                name = item.optString("name", "Provider"),
                preset = item.optString("preset", AiProviderSettings.PRESET_CUSTOM),
                endpoint = item.optString("endpoint", ""),
                model = item.optString("model", ""),
                apiKey = secrets.load(id),
            )
        }
    }

    fun save(providers: List<AiProviderConfig>) {
        val array = JSONArray()
        providers.forEach { p ->
            array.put(JSONObject()
                .put("id", p.id).put("name", p.name).put("preset", p.preset)
                .put("endpoint", p.endpoint).put("model", p.model))
            secrets.save(p.id, p.apiKey)
        }
        prefs.edit().putString(KEY_PROVIDERS, array.toString()).apply()
    }

    fun active(): AiProviderConfig? {
        val id = prefs.getString(KEY_ACTIVE, null)
        return list().firstOrNull { it.id == id } ?: list().firstOrNull()
    }

    fun setActive(id: String) = prefs.edit().putString(KEY_ACTIVE, id).apply()

    fun remove(id: String) {
        secrets.delete(id)
        save(list().filter { it.id != id })
        if (prefs.getString(KEY_ACTIVE, null) == id) prefs.edit().remove(KEY_ACTIVE).apply()
    }

    /** One-time import of the old panel fields, with the key moved into the Keystore. */
    private fun migrate() {
        if (prefs.getBoolean(KEY_MIGRATED, false)) return
        val old = app.getSharedPreferences(AiProviderSettings.LEGACY_PREFS, Context.MODE_PRIVATE)
        val endpoint = old.getString("endpoint", "").orEmpty()
        val model = old.getString("model", "").orEmpty()
        val key = old.getString("apiKey", "").orEmpty()
        val existing = list()
        if (endpoint.isNotBlank() || model.isNotBlank() || key.isNotBlank()) {
            val config = AiProviderSettings.migratedConfig(endpoint, model, key)
            save(existing + config)
            setActive(config.id)
        }
        prefs.edit().putBoolean(KEY_MIGRATED, true).apply()
    }

    private companion object {
        const val KEY_PROVIDERS = "providers"
        const val KEY_ACTIVE = "active"
        const val KEY_MIGRATED = "migrated-v1"
    }
}
