package io.github.artcraftandroid.capcraft.mcp

import org.json.JSONObject

/** One user-controlled MCP server. Only remote Streamable HTTP is supported. */
data class McpServerConfig(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val toolsCache: String = "[]",
) {
    fun toJson() = JSONObject()
        .put("id", id).put("name", name).put("url", url)
        .put("enabled", enabled).put("toolsCache", toolsCache)

    companion object {
        fun from(json: JSONObject) = McpServerConfig(
            id = json.optString("id"),
            name = json.optString("name", "Server"),
            url = json.optString("url"),
            enabled = json.optBoolean("enabled", true),
            toolsCache = json.optString("toolsCache", "[]"),
        )
    }
}

/** A tool definition returned by tools/list. */
data class McpTool(
    val name: String,
    val description: String,
    val readOnly: Boolean,
    val schema: JSONObject,
) {
    fun toJson() = schema

    companion object {
        fun from(json: JSONObject): McpTool {
            val annotations = json.optJSONObject("annotations")
            val declared = annotations?.optBoolean("readOnlyHint", false) ?: false
            return McpTool(
                name = json.optString("name"),
                description = json.optString("description"),
                readOnly = declared || READ_PREFIXES.any { json.optString("name").startsWith(it) },
                schema = json,
            )
        }

        private val READ_PREFIXES = listOf("list_", "get_", "search_", "inspect_", "describe_", "find_", "read_", "fetch_")
    }
}

data class McpHttpResult(val code: Int, val body: JSONObject, val sessionId: String?)
