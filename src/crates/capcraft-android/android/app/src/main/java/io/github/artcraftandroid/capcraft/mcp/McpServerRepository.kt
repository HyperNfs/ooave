package io.github.artcraftandroid.capcraft.mcp

import android.content.Context
import org.json.JSONArray
import io.github.artcraftandroid.capcraft.settings.SecretStore

/** User-controlled MCP server list. URLs and names are local; optional bearer tokens use the Keystore. */
class McpServerRepository(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val secrets = SecretStore(app)

    fun list(): List<McpServerConfig> {
        val raw = prefs.getString(KEY_SERVERS, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            runCatching { McpServerConfig.from(array.getJSONObject(i)) }.getOrNull()
        }
    }

    fun save(servers: List<McpServerConfig>) {
        val array = JSONArray()
        servers.forEach { array.put(it.toJson()) }
        prefs.edit().putString(KEY_SERVERS, array.toString()).apply()
        // Secrets are removed explicitly by remove(); stale entries do not leak into the list.
    }

    fun token(id: String): String = secrets.load(SECRET_PREFIX + id)

    fun saveToken(id: String, token: String) = secrets.save(SECRET_PREFIX + id, token)

    fun remove(id: String) {
        secrets.delete(SECRET_PREFIX + id)
        save(list().filterNot { it.id == id })
    }

    fun enabled(): List<McpServerConfig> = list().filter { it.enabled && it.url.startsWith("http") }

    /** Tool names cached from the last successful tools/list, for the AI prompt. */
    fun cachedTools(): List<McpTool> = enabled().flatMap { server ->
        runCatching { JSONArray(server.toolsCache) }.getOrNull()?.let { array ->
            (0 until array.length()).mapNotNull { i -> runCatching { McpTool.from(array.getJSONObject(i)) }.getOrNull() }
        }.orEmpty()
    }

    fun cacheTools(serverId: String, tools: List<McpTool>) {
        val array = JSONArray()
        tools.forEach { array.put(it.toJson()) }
        save(list().map { if (it.id == serverId) it.copy(toolsCache = array.toString()) else it })
    }

    companion object {
        const val PREFS = "ooave-mcp"
        const val KEY_SERVERS = "servers"
        const val SECRET_PREFIX = "mcp-"
        fun newId() = "s-" + java.util.UUID.randomUUID().toString().take(8)
    }
}
