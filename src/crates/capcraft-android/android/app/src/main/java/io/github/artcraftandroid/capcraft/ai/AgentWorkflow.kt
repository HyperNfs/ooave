package io.github.artcraftandroid.capcraft.ai

import org.json.JSONArray
import org.json.JSONObject

/** Edit operations tracked by Large Mode. */
data class EditOperation(
    val id: String,
    val description: String,
    val target: String,
    val action: JSONObject,
    val dependsOn: List<String> = emptyList(),
    val verification: String = "",
    val status: Status = Status.READY,
    val error: String? = null,
) {
    enum class Status { WAITING, READY, RUNNING, COMPLETED, FAILED, SKIPPED, CANCELLED }

    fun json(): JSONObject = JSONObject()
        .put("id", id).put("description", description).put("target", target)
        .put("action", action).put("depends_on", JSONArray(dependsOn))
        .put("verification", verification).put("status", status.name)
        .put("error", error ?: JSONObject.NULL)
}

/** Structured Large Mode result, kept separate from native editor state. */
data class EditingPlan(
    val objectives: String = "",
    val scope: String = "",
    val operations: List<EditOperation> = emptyList(),
    val verificationNotes: String = "",
) {
    companion object {
        /** Reads a model-supplied plan; operations may carry one action or a nested batch. */
        fun from(raw: String): EditingPlan? {
            val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
            val source = root.optJSONObject("plan") ?: root
            val array = source.optJSONArray("operations") ?: return null
            val operations = (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                val action = item.optJSONObject("action")
                    ?: item.optJSONObject("call")
                    ?: JSONObject().put("action", item.optString("action")).put("arguments", item.optJSONObject("arguments") ?: JSONObject())
                if (action.optString("action").isBlank()) return@mapNotNull null
                EditOperation(
                    id = item.optString("id").ifBlank { "op-$i" },
                    description = item.optString("description").ifBlank { action.optString("action") },
                    target = item.optString("target"),
                    action = action,
                    dependsOn = item.optJSONArray("depends_on")?.let { deps ->
                        (0 until deps.length()).mapNotNull { deps.optString(it).takeIf { s -> s.isNotBlank() } }
                    }.orEmpty(),
                    verification = item.optString("verification"),
                    status = EditOperation.Status.READY,
                )
            }
            return if (operations.isEmpty()) null else EditingPlan(
                objectives = source.optString("objectives"),
                scope = source.optString("scope"),
                operations = operations,
                verificationNotes = source.optString("verification_notes"),
            )
        }
    }

    fun json(): JSONObject = JSONObject()
        .put("objectives", objectives).put("scope", scope)
        .put("operations", JSONArray(operations.map { it.json() }))
        .put("verification_notes", verificationNotes)
}
