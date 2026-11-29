package io.github.artcraftandroid.capcraft.ai

import io.github.artcraftandroid.capcraft.ai.AgentEngine.VerificationResult
import io.github.artcraftandroid.capcraft.ai.edits.AiActionCodec
import io.github.artcraftandroid.capcraft.ai.edits.EditorActionRegistry
import io.github.artcraftandroid.capcraft.ui.editor.EditorViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Large Mode execution queue. Operations run only after dependencies complete. */
object AgentQueue {
    data class Item(
        val operation: EditOperation,
        val commands: JSONArray,
        val report: String? = null,
    ) {
        fun json(): JSONObject = operation.json().put("report", report ?: JSONObject.NULL)
    }

    /** Prepares a visible queue by validating each operation without touching the project. */
    fun build(plan: EditingPlan, vm: EditorViewModel): List<Item> = plan.operations.map { operation ->
        val commands = AiActionCodec.callsOf(operation.action)
        val result = if (commands.length() == 0) EditorActionRegistry.Result(false, error = "Empty operation")
        else vm.validateEditorActions(commands)
        val status = if (result.ok) EditOperation.Status.READY else EditOperation.Status.FAILED
        Item(operation.copy(status = status, error = result.error), commands, result.feedback)
    }

    /** Applies all runnable operations in dependency order; failures skip their dependants. */
    suspend fun executeAll(
        items: List<Item>,
        vm: EditorViewModel,
        onProgress: (List<Item>) -> Unit,
        isCancelled: () -> Boolean = { false },
        onFinished: () -> Unit = {},
        verifier: suspend (Item, String, String) -> VerificationResult = { item, _, _ -> VerificationResult(item.operation.id, true, "") },
        verifierEnabled: () -> Boolean = { false },
    ): List<Item> {
        val state = items.toMutableList()
        val completed = mutableSetOf<String>()
        while (true) {
            if (isCancelled()) {
                state.indices.forEach { i ->
                    val item = state[i]
                    if (item.operation.status == EditOperation.Status.READY || item.operation.status == EditOperation.Status.RUNNING) {
                        state[i] = item.copy(operation = item.operation.copy(status = EditOperation.Status.CANCELLED, error = "Cancelled"))
                    }
                }
                onProgress(state.toList())
                break
            }
            val index = state.indices.firstOrNull { i ->
                val item = state[i]
                item.operation.status == EditOperation.Status.READY && item.operation.dependsOn.all { it in completed }
            } ?: break
            val item = state[index]
            state[index] = item.copy(operation = item.operation.copy(status = EditOperation.Status.RUNNING))
            onProgress(state.toList())
            if (isCancelled()) {
                state[index] = item.copy(operation = item.operation.copy(status = EditOperation.Status.CANCELLED, error = "Cancelled"))
                break
            }
            val before = withContext(Dispatchers.Main.immediate) { vm.timelineVersion }
            val result = withContext(Dispatchers.Main.immediate) {
                var last = EditorActionRegistry.Result(false, error = "No native commands")
                for (i in 0 until item.commands.length()) {
                    val call = item.commands.getJSONObject(i)
                    if (AiActionCodec.isMcp(call)) continue
                    val outcome = CompletableDeferred<EditorActionRegistry.Result>()
                    vm.runEditorActions(JSONArray().put(call)) { outcome.complete(it) }
                    last = outcome.await()
                    if (!last.ok) break
                }
                last
            }
            val after = withContext(Dispatchers.Main.immediate) { vm.timelineVersion }
            var verificationPassed = true
            var verificationDetails = "read-only or untracked operation"
            if (result.ok && verifierEnabled()) {
                val check = runCatching { verifier(item, before.toString(), after.toString()) }.getOrNull()
                val changesState = item.commands.length() > 0 && item.commands.getJSONObject(0).optString("action") !in readOnly
                verificationPassed = check?.passed == true && (!changesState || after > before)
                verificationDetails = check?.details?.take(500) ?: "verification unavailable (revision $before -> $after)"
            } else if (result.ok && item.commands.length() > 0 && item.commands.getJSONObject(0).optString("action") !in readOnly) {
                verificationPassed = after > before
                verificationDetails = "timeline revision $before -> $after"
            }
            val next = if (result.ok && verificationPassed) EditOperation.Status.COMPLETED else EditOperation.Status.FAILED
            state[index] = item.copy(
                operation = item.operation.copy(status = next, error = if (verificationPassed) result.error else "Verification failed: $verificationDetails"),
                report = "${result.feedback.ifBlank { result.error ?: "" }} — $verificationDetails",
            )
            if (result.ok) completed += item.operation.id
            onProgress(state.toList())
        }
        state.indices.forEach { i ->
            val item = state[i]
            if (item.operation.status == EditOperation.Status.READY) {
                state[i] = item.copy(operation = item.operation.copy(status = EditOperation.Status.SKIPPED,
                    error = "Dependency failed or cancelled"))
            }
        }
        onProgress(state.toList())
        onFinished()
        return state
    }

    private val readOnly = setOf(
        "inspect_timeline", "analyze_timeline", "inspect_project", "inspect_footage",
        "list_capabilities", "describe_capability", "explain", "search_editing_knowledge",
        "get_editing_article", "list_editing_topics", "list_animations", "list_effect_packages",
        "list_speech_models", "at_beat", "mcp_call",
    )
}
