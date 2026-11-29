package io.github.artcraftandroid.capcraft.mcp

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpModelsTest {
    @Test
    fun serverRoundTrip() {
        val server = McpServerConfig("s-1", "Local", "https://example.test/mcp", false)
        val parsed = McpServerConfig.from(server.toJson())
        assertTrue(parsed == server)
    }

    @Test
    fun toolReadOnlyFromAnnotationsAndNames() {
        val annotated = McpTool.from(JSONObject()
            .put("name", "delete_project").put("description", "danger")
            .put("annotations", JSONObject().put("readOnlyHint", true)))
        assertTrue(annotated.readOnly)
        val listed = McpTool.from(JSONObject().put("name", "list_projects").put("description", "safe"))
        assertTrue(listed.readOnly)
        val write = McpTool.from(JSONObject().put("name", "create_project").put("description", "change"))
        assertFalse(write.readOnly)
    }
}
