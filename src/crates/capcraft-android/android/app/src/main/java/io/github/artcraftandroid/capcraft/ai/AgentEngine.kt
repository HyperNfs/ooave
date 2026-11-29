package io.github.artcraftandroid.capcraft.ai

import io.github.artcraftandroid.capcraft.ai.edits.AiActionCodec
import io.github.artcraftandroid.capcraft.ai.edits.EditorActionRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Provider-independent orchestration: planning and bounded tool-feedback retries. */
object AgentEngine {
    data class Message(val role: String, val content: String)

    fun interface ChatSender {
        suspend fun send(messages: List<Message>): String
    }

    data class Outcome(
        val calls: JSONArray = JSONArray(),
        val messages: List<Message> = emptyList(),
        val error: String? = null,
        val plan: EditingPlan? = null,
    )

    suspend fun plan(
        sender: ChatSender,
        system: String,
        prompt: String,
        validate: suspend (JSONArray) -> EditorActionRegistry.Result,
        maxRetries: Int = 2,
    ): Outcome = withContext(Dispatchers.Default) {
        val conversation = mutableListOf(Message("system", system), Message("user", prompt))
        repeat(maxRetries + 1) {
            val reply = sender.send(conversation.toList())
            val plan = EditingPlan.from(reply)
            if (plan != null) return@withContext Outcome(messages = conversation, plan = plan)
            val call = runCatching { AiActionCodec.parse(reply) }.getOrNull()
            if (call == null) {
                val reason = runCatching { JSONObject(reply).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
                return@withContext Outcome(messages = conversation, error = reason ?: "AI did not return an executable edit")
            }
            if (AiActionCodec.isMcp(call)) {
                val mcpResult = validate(JSONArray().put(call))
                if (mcpResult.ok) return@withContext Outcome(JSONArray().put(call), conversation)
                conversation += Message("assistant", reply)
                conversation += Message("user", "MCP call rejected: ${mcpResult.error ?: mcpResult.feedback}. Correct it or use native actions.")
            } else {
                val calls = AiActionCodec.callsOf(call)
                val validation = if (calls.length() == 0) EditorActionRegistry.Result(false, error = "Empty action batch")
                else validate(calls)
                if (validation.ok) return@withContext Outcome(calls, conversation)
                conversation += Message("assistant", reply)
                conversation += Message("user", "Previous plan was rejected: ${validation.error ?: validation.feedback}. Return only corrected native actions.")
            }
        }
        Outcome(messages = conversation, error = "AI could not produce a valid edit after $maxRetries retries")
    }
}
