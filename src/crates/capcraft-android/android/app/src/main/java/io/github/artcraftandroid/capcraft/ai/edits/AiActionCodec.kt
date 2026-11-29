package io.github.artcraftandroid.capcraft.ai.edits

import org.json.JSONArray
import org.json.JSONObject

/** Shared model-output codec so the panel and the autonomous agent parse actions identically. */
object AiActionCodec {
    fun parse(raw: String): JSONObject {
        var text = raw.trim()
        if (text.startsWith("```")) text = text.removePrefix("```json").removePrefix("```").substringBeforeLast("```").trim()
        val root = JSONObject(text)
        val action = root.optString("action").ifBlank { root.optString("tool") }
        if (action.equals("clarify", true)) {
            throw IllegalArgumentException(root.optString("question").ifBlank { "Which element do you mean?" })
        }
        require(action.isNotBlank()) { "AI did not name an action" }
        val args = root.optJSONObject("arguments") ?: root.optJSONObject("args") ?: JSONObject(root.toString()).apply {
            remove("action"); remove("tool"); remove("args"); remove("arguments"); remove("question")
        }
        return JSONObject().put("action", normalize(action)).put("arguments", args)
    }

    fun callsOf(call: JSONObject): JSONArray = when (val action = call.optString("action")) {
        "batch" -> call.optJSONObject("arguments")?.optJSONArray("calls") ?: JSONArray()
        else -> JSONArray().put(call)
    }

    fun isMcp(call: JSONObject): Boolean = call.optString("action") == "mcp_call"

    private fun normalize(name: String): String = when (name.lowercase()) {
        "add_text", "set_clip_transform" -> name.lowercase()
        else -> name.lowercase()
    }
}
