package io.github.artcraftandroid.capcraft.mcp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Minimal MCP Streamable HTTP client: initialize, tools/list, tools/call, notifications/initialized. */
class McpClient(private val server: McpServerConfig, private val bearer: String) {
    private var session: String? = null
    private var nextId = 1
    private val endpoint: URL get() = URL(server.url)

    suspend fun initialize(): String = withContext(Dispatchers.IO) {
        val result = request("initialize", JSONObject()
            .put("protocolVersion", PROTOCOL)
            .put("capabilities", JSONObject())
            .put("clientInfo", JSONObject().put("name", "ooave").put("version", "1")), notify = false)
        session = result.sessionId
        notification("notifications/initialized", JSONObject())
        result.body.optJSONObject("result")?.optString("protocolVersion")?.takeIf { it.isNotBlank() } ?: PROTOCOL
    }

    suspend fun tools(): List<McpTool> = withContext(Dispatchers.IO) {
        val body = request("tools/list", JSONObject(), false).body
        val array = body.optJSONObject("result")?.optJSONArray("tools") ?: JSONArray()
        (0 until array.length()).mapNotNull { i ->
            runCatching { McpTool.from(array.getJSONObject(i)) }.getOrNull()
        }
    }

    /** Returns the tool result content text; MCP errors become exceptions with the server message. */
    suspend fun call(name: String, arguments: JSONObject): String = withContext(Dispatchers.IO) {
        val body = request("tools/call", JSONObject().put("name", name).put("arguments", arguments), false).body
        val result = body.optJSONObject("result")
            ?: throw IllegalStateException(body.optJSONObject("error")?.optString("message")?.ifBlank { "MCP error" } ?: "MCP error")
        if (result.optBoolean("isError", false)) {
            throw IllegalStateException(result.optJSONArray("content")?.text() ?: "Tool failed")
        }
        val text = result.optJSONArray("content")?.text().orEmpty()
        text.ifBlank { result.toString() }
    }

    private fun JSONArray.text(): String = (0 until length()).joinToString("\n") { i ->
        val item = optJSONObject(i) ?: return@joinToString optString(i)
        if (item.optString("type").equals("text", true)) item.optString("text") else item.toString()
    }

    private fun notification(method: String, params: JSONObject) {
        post(JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params))
    }

    private fun request(method: String, params: JSONObject, notify: Boolean): McpHttpResult {
        val message = JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params)
        if (!notify) message.put("id", nextId++)
        return post(message)
    }

    private fun post(message: JSONObject): McpHttpResult {
        val connection = endpoint.openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Accept", "application/json, text/event-stream")
        connection.setRequestProperty("MCP-Protocol-Version", PROTOCOL)
        session?.let { connection.setRequestProperty("Mcp-Session-Id", it) }
        if (bearer.isNotBlank()) connection.setRequestProperty("Authorization", "Bearer $bearer")
        connection.outputStream.use { it.write(message.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        connection.headerFields["Mcp-Session-Id"]?.firstOrNull()?.let { session = it }
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("MCP server returned $code")
        // Streamable HTTP may return a data: line for each event; take the first JSON-RPC result.
        val json = raw.lineSequence().firstNotNullOfOrNull { line ->
            val payload = line.removePrefix("data:").trim()
            if (payload.startsWith("{")) runCatching { JSONObject(payload) }.getOrNull() else null
        } ?: throw IllegalStateException("MCP server returned no JSON")
        if (json.has("error")) throw IllegalStateException(json.getJSONObject("error").optString("message"))
        return McpHttpResult(code, json, connection.headerFields["Mcp-Session-Id"]?.firstOrNull())
    }

    private companion object {
        const val PROTOCOL = "2026-07-28"
    }
}
