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
    data class ToolCall(val name: String, val args: String)
    data class VerificationResult(val operationId: String, val passed: Boolean, val details: String)

    fun interface ChatSender {
        suspend fun send(messages: List<Message>): String
    }

    data class Outcome(
        val calls: JSONArray = JSONArray(),
        val messages: List<Message> = emptyList(),
        val error: String? = null,
        val plan: EditingPlan? = null,
        val finalOutcome: Outcome? = null,
    )

    suspend fun plan(
        sender: ChatSender,
        system: String,
        prompt: String,
        validate: suspend (JSONArray) -> EditorActionRegistry.Result,
        maxRetries: Int = 2,
    ): Outcome = withContext(Dispatchers.Default) {
        val conversation = mutableListOf(Message("system", system), Message("user", prompt))
        for (attempt in 0..maxRetries) {
            val reply = sender.send(conversation.toList())
            val plan = EditingPlan.from(reply)
            if (plan != null) {
                val calls = JSONArray(plan.operations.map { it.action })
                val validation = validate(calls)
                if (validation.ok) return@withContext Outcome(messages = conversation, plan = plan)
                conversation += Message("assistant", reply)
                conversation += Message("user", "Plan rejected: ${validation.error ?: validation.feedback}. Return corrected native actions.")
                continue
            }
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

    /** Continues a model/tool loop until the model stops asking for evidence or is bounded. */
    suspend fun runToolLoop(
        sender: ChatSender,
        system: String,
        prompt: String,
        callTool: suspend (ToolCall) -> String,
        maxRounds: Int = 8,
        onFinalReply: (String) -> Outcome? = { null },
    ): Outcome = withContext(Dispatchers.Default) {
        val conversation = mutableListOf(Message("system", system), Message("user", prompt))
        var finalReply = ""
        repeat(maxRounds) { round ->
            val reply = sender.send(conversation.toList())
            finalReply = reply
            val call = runCatching { JSONObject(reply) }.getOrNull()
            val toolName = call?.optString("tool").orEmpty().ifBlank { call?.optString("action").orEmpty() }
            if (toolName.isBlank() || toolName == "clarify" || toolName == "done") {
                return@withContext Outcome(messages = conversation, finalOutcome = runCatching { onFinalReply(reply) }.getOrNull())
            }
            val args = call?.optJSONObject("arguments") ?: call?.optJSONObject("args") ?: JSONObject()
            val output = runCatching { callTool(ToolCall(toolName, args.toString())) }
                .getOrElse { "Tool failed: ${it.message ?: "unknown error"}" }
            val step = round + 1
            conversation += Message("assistant", reply)
            conversation += Message("user", "Tool $step ($toolName) returned:\n${output.take(12_000)}\nContinue with a final native action or plan, or respond with {\"tool\":\"done\"}.")
        }
        Outcome(messages = conversation, error = "AI tool loop stopped after $maxRounds rounds: ${finalReply.take(200)}")
    }

    /** Asks the model to compare a compact before/after snapshot with the operation's goal. */
    suspend fun verify(
        sender: ChatSender,
        operation: EditOperation,
        before: String,
        after: String,
    ): VerificationResult = withContext(Dispatchers.Default) {
        val instruction = """
            Verify one native edit. Return ONLY JSON: {"passed":true|false,"details":"what changed"}.
            Operation: ${operation.id} — ${operation.description}
            Goal: ${operation.verification}
            Before: ${before.take(6_000)}
            After: ${after.take(6_000)}
        """.trimIndent()
        val raw = sender.send(listOf(Message("system", "You check native editor state, not claims. Do not invent changes."), Message("user", instruction)))
        val parsed = runCatching { JSONObject(raw) }.getOrNull()
        VerificationResult(
            operation.id,
            parsed?.optBoolean("passed", false) == true,
            parsed?.optString("details").orEmpty().ifBlank { raw.take(300) },
        )
    }
}
