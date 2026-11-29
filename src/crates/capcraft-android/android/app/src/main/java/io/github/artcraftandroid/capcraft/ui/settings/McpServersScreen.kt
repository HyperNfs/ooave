package io.github.artcraftandroid.capcraft.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.capcraft.mcp.McpClient
import io.github.artcraftandroid.capcraft.mcp.McpServerConfig
import io.github.artcraftandroid.capcraft.mcp.McpServerRepository
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Global MCP server list. Discovery is explicit: the user adds a server, then refreshes its tools. */
@Composable
fun McpServersScreen(onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val repo = remember { McpServerRepository(context) }
    val servers = remember { mutableStateListOf<McpServerConfig>().also { it.addAll(repo.list()) } }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun persist() = repo.save(servers)

    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text("MCP servers", style = Type.BodyStrong)
        Spacer(Modifier.height(8.dp))
        Text("Add a Streamable HTTP MCP server. Tools are discovered on refresh; the AI may call only read-only tools unless you approve the call.", style = Type.Small)
        Spacer(Modifier.height(12.dp))
        servers.forEachIndexed { index, server ->
            var tokenInput by remember { mutableStateOf("") }
            Column(Modifier.fillMaxWidth().background(Palette.Card, RoundedCornerShape(10.dp)).padding(12.dp)) {
                Text(server.name, style = Type.BodyStrong)
                Spacer(Modifier.height(8.dp))
                Field("Name", server.name, { servers[index] = server.copy(name = it); persist() })
                Field("URL", server.url, { servers[index] = server.copy(url = it); persist() })
                Field("Bearer token (saved - type to replace)", tokenInput, { tokenInput = it; repo.saveToken(server.id, it) }, secret = true)
                Spacer(Modifier.height(4.dp))
                Text("${runCatching { org.json.JSONArray(server.toolsCache).length() }.getOrDefault(0)} tools cached", style = Type.Tiny)
                Row {
                    Text(if (server.enabled) "Enabled" else "Disabled", style = Type.Small, color = Palette.Accent,
                        modifier = Modifier.clickable { servers[index] = server.copy(enabled = !server.enabled); persist() }.padding(horizontal = 14.dp, vertical = 6.dp))
                    Text("Refresh tools", style = Type.Small, color = Palette.Accent,
                        modifier = Modifier.clickable {
                            scope.launch {
                                status = null
                                val result = runCatching {
                                    val client = McpClient(servers[index], repo.token(server.id))
                                    withContext(Dispatchers.IO) { client.initialize() }
                                    val tools = withContext(Dispatchers.IO) { client.tools() }
                                    repo.cacheTools(server.id, tools)
                                    "Found ${tools.size} tools"
                                }
                                status = result.getOrNull() ?: result.exceptionOrNull()?.message?.take(160)
                            }
                        }.padding(horizontal = 14.dp, vertical = 6.dp))
                    Text("Remove", style = Type.Small, color = Palette.Danger,
                        modifier = Modifier.clickable { repo.remove(server.id); servers.removeAt(index) }.padding(vertical = 6.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        status?.let { Text(it, style = Type.Small, color = Palette.Accent) }
        Text("+ Add MCP server", style = Type.Small, color = Palette.Accent, modifier = Modifier.clickable {
            val server = McpServerConfig(McpServerRepository.newId(), "New server", "")
            servers.add(server)
            persist()
        })
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, secret: Boolean = false) {
    Text(label, style = Type.Tiny)
    Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).background(Palette.EditorTop, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart) {
        BasicTextField(value = value, onValueChange = onChange, singleLine = true,
            textStyle = Type.Small.copy(color = Palette.Text),
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)
    }
    Spacer(Modifier.height(6.dp))
}
