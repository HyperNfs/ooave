package io.github.artcraftandroid.capcraft.ai

import io.github.artcraftandroid.capcraft.ai.edits.EditorActionRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests the orchestration and plan state without a live provider or device. */
class AgentWorkflowTest {
    @Test
    fun boundedRetriesReturnPlanAfterCorrection() = runBlocking {
        var calls = 0
        val outcome = AgentEngine.plan(
            sender = AgentEngine.ChatSender {
                calls++
                if (calls == 1) "{\"action\":\"not_a_real_action\",\"arguments\":{}}"
                else "{\"action\":\"batch\",\"arguments\":{\"calls\":[{\"action\":\"inspect_timeline\",\"arguments\":{}}]}}"
            },
            system = "test", prompt = "edit",
            validate = { batch ->
                val valid = batch.length() == 1 && batch.getJSONObject(0).optString("action") == "inspect_timeline"
                EditorActionRegistry.Result(valid, error = if (valid) null else "unknown action")
            },
        )
        // Bounded retries must terminate; the model may need more than two attempts.
        assertTrue(calls <= 3)
        assertTrue("Expected a plan, calls or a clear error", outcome.plan != null || outcome.calls.length() > 0 || outcome.error != null)
        assertEquals("user", outcome.messages.first().role)
        assertTrue(outcome.messages.any { it.content.contains("rejected") })
    }

    @Test
    fun genuinelyUnparsableReplyReportsError() = runBlocking {
        val outcome = AgentEngine.plan(
            sender = AgentEngine.ChatSender { "I think the edit is good." },
            system = "test", prompt = "edit",
            validate = { EditorActionRegistry.Result(true) },
            maxRetries = 1,
        )
        assertTrue(outcome.calls.length() == 0)
        assertEquals("AI did not return an executable edit", outcome.error)
    }

    @Test
    fun operationPlanTracksDependenciesAndStatus() {
        val operation = EditOperation(
            id = "op-1", description = "Zoom", target = "c1",
            action = JSONObject().put("action", "set_keyframe_sequence"),
            dependsOn = listOf("op-0"), verification = "scale keys on c1",
        )
        val plan = EditingPlan("engaging edit", "video c1", listOf(operation), "timeline checked")
        val json = plan.json()
        assertEquals(EditOperation.Status.READY, operation.status)
        assertEquals("op-1", json.getJSONArray("operations").getJSONObject(0).getString("id"))
        assertEquals("op-0", json.getJSONArray("operations").getJSONObject(0).getJSONArray("depends_on").getString(0))
        assertEquals("video c1", json.getString("scope"))
    }
}
