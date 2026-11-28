package io.github.artcraftandroid.capcraft.ui.editor.panels

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import io.github.artcraftandroid.capcraft.ui.editor.EditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val AI_PREFS = "capcraft-ai"
private const val DEFAULT_ENDPOINT = "https://api.openai.com/v1/chat/completions"

private data class AiConfig(val endpoint: String, val model: String, val apiKey: String)
private data class TextProposal(val text: String, val atSeconds: Double, val durationSeconds: Double)

/** Provider-independent AI sheet. The provider is any OpenAI-compatible chat endpoint. */
@Composable
fun AiPanel(vm: EditorViewModel) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(AI_PREFS, Context.MODE_PRIVATE) }
    var endpoint by remember { mutableStateOf(prefs.getString("endpoint", DEFAULT_ENDPOINT) ?: DEFAULT_ENDPOINT) }
    var model by remember { mutableStateOf(prefs.getString("model", "gpt-4o-mini") ?: "gpt-4o-mini") }
    var apiKey by remember { mutableStateOf(prefs.getString("apiKey", "") ?: "") }
    var prompt by remember { mutableStateOf("") }
    var proposal by remember { mutableStateOf<TextProposal?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun saveSettings() {
        prefs.edit().putString("endpoint", endpoint).putString("model", model).putString("apiKey", apiKey).apply()
    }

    fun timelineSnapshot(): JSONObject {
        val view = vm.timeline
        val rows = JSONArray()
        view?.rows?.forEach { row ->
            val clips = JSONArray()
            row.clips.forEach { c ->
                clips.put(JSONObject()
                    .put("id", c.id).put("kind", c.kind).put("name", c.name)
                    .put("text", c.text).put("start_seconds", c.startUs.toDouble() / 1_000_000.0)
                    .put("duration_seconds", c.durationUs.toDouble() / 1_000_000.0))
            }
            rows.put(JSONObject().put("kind", row.kind.toString()).put("clips", clips))
        }
        return JSONObject()
            .put("name", view?.name ?: "")
            .put("width", view?.width ?: 0).put("height", view?.height ?: 0)
            .put("duration_seconds", (view?.durationUs ?: 0L).toDouble() / 1_000_000.0)
            .put("playhead_seconds", vm.playhead.toDouble() / 1_000_000.0)
            .put("rows", rows)
    }

    fun ask() {
        val words = prompt.trim()
        if (words.isEmpty() || busy) return
        error = null
        proposal = null
        busy = true
        val config = AiConfig(endpoint.trim(), model.trim(), apiKey.trim())
        val snapshot = timelineSnapshot()
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = chat(config, snapshot, words)
                    parseProposal(raw)
                }
            }
            busy = false
            result.onSuccess { proposal = it }.onFailure { error = it.message ?: "AI request failed" }
        }
    }

    fun apply() {
        val p = proposal ?: return
        val style = JSONObject()
            .put("content", p.text)
            .put("fontFamily", "Inter")
            .put("fontSize", 0.06)
            .put("fontWeight", 700)
            .put("color", "#ffffff")
            .put("shadow", false)
        val at = (p.atSeconds * 1_000_000.0).toLong().coerceAtLeast(0L)
        val duration = (p.durationSeconds * 1_000_000.0).toLong().coerceIn(100_000L, 60_000_000L)
        vm.addTextAt(at, style, duration)
        proposal = null
        prompt = ""
        vm.message = "Applied AI edit"
    }

    PanelFrame("AI assistant", vm, tall = true) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(if (settings) "Hide settings" else "Settings", style = Type.Small, color = Palette.Accent,
                    modifier = Modifier.clickable { settings = !settings }.padding(8.dp))
            }
            if (settings) {
                AiField("Endpoint", endpoint) { endpoint = it; saveSettings() }
                Spacer(Modifier.height(8.dp))
                AiField("Model", model) { model = it; saveSettings() }
                Spacer(Modifier.height(8.dp))
                AiField("API key", apiKey, secret = true) { apiKey = it; saveSettings() }
                Spacer(Modifier.height(6.dp))
                Text("No frames or audio are sent. Only the timeline summary and your prompt.", style = Type.Tiny)
                Spacer(Modifier.height(12.dp))
            }
            Box(
                Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 160.dp)
                    .clip(RoundedCornerShape(8.dp)).background(Palette.Card).padding(12.dp),
            ) {
                BasicTextField(
                    value = prompt,
                    onValueChange = { prompt = it.take(1000) },
                    textStyle = Type.Body.copy(color = Palette.Text),
                    cursorBrush = SolidColor(Palette.Accent),
                    decorationBox = { inner ->
                        Box {
                            if (prompt.isEmpty()) Text("Ask for an edit, e.g. Add text saying TARGET ACQUIRED at 5 seconds", style = Type.Small)
                            inner()
                        }
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (busy || prompt.isBlank() || apiKey.isBlank()) Palette.Card else Palette.Accent)
                    .clickable(enabled = !busy && prompt.isNotBlank() && apiKey.isNotBlank()) { ask() },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (busy) "Thinking…" else "Ask AI", style = Type.BodyStrong,
                    color = if (busy || prompt.isBlank() || apiKey.isBlank()) Palette.TextSecondary else Palette.OnAccent)
            }
            if (busy) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.Accent, trackColor = Palette.Divider)
            }
            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, style = Type.Small.copy(color = Palette.Danger))
            }
            proposal?.let { p ->
                Spacer(Modifier.height(14.dp))
                Text("Proposed edit", style = Type.BodyStrong)
                Spacer(Modifier.height(6.dp))
                Text("Add text “${p.text}” at ${formatSeconds(p.atSeconds)}s for ${formatSeconds(p.durationSeconds)}s", style = Type.Body)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Card)
                        .clickable { proposal = null }, contentAlignment = Alignment.Center) {
                        Text("Discard", style = Type.BodyStrong)
                    }
                    Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Accent)
                        .clickable { apply() }, contentAlignment = Alignment.Center) {
                        Text("Apply", style = Type.BodyStrong.copy(color = Palette.OnAccent))
                    }
                }
            }
        }
    }
}

@Composable
private fun AiField(label: String, value: String, secret: Boolean = false, onChange: (String) -> Unit) {
    Text(label, style = Type.Small)
    Spacer(Modifier.height(4.dp))
    Box(Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Card).padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = Type.Body.copy(color = Palette.Text),
            cursorBrush = SolidColor(Palette.Accent),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        )
    }
}

private fun formatSeconds(value: Double): String = String.format(java.util.Locale.US, "%.1f", value)

private fun chat(config: AiConfig, snapshot: JSONObject, prompt: String): String {
    require(config.endpoint.startsWith("http://") || config.endpoint.startsWith("https://")) { "Endpoint must be http(s)" }
    require(config.model.isNotBlank()) { "Set a model in AI settings" }
    val system = """
        You edit a video timeline through native tools. You cannot see video frames or hear audio.
        The current project and timeline are supplied as JSON.
        Available tool: add_text with fields text (string, max 120 chars), at_seconds (number >= 0), duration_seconds (number 0.1 to 60).
        Reply with ONLY one JSON object, no markdown, no explanation:
        {"tool":"add_text","text":"...","at_seconds":5,"duration_seconds":3}
        Use the user's wording for text and timestamps. Use duration 3 when not specified.
    """.trimIndent()
    val messages = JSONArray()
        .put(JSONObject().put("role", "system").put("content", system))
        .put(JSONObject().put("role", "user").put("content", "Timeline:\n${snapshot}\n\nRequest: $prompt"))
    val body = JSONObject()
        .put("model", config.model)
        .put("messages", messages)
        .put("temperature", 0)
        .toString()
    val connection = URL(config.endpoint).openConnection() as HttpURLConnection
    connection.requestMethod = "POST"
    connection.connectTimeout = 15_000
    connection.readTimeout = 30_000
    connection.doOutput = true
    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
    connection.setRequestProperty("Authorization", "Bearer ${config.apiKey}")
    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
    val code = connection.responseCode
    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
    val raw = stream.bufferedReader().use { it.readText() }
    if (code !in 200..299) throw IllegalStateException("AI request failed ($code): ${raw.take(240)}")
    val choices = JSONObject(raw).optJSONArray("choices")
    val content = if (choices != null && choices.length() > 0) {
        choices.getJSONObject(0).optJSONObject("message")?.optString("content").orEmpty()
    } else {
        raw
    }
    return content.trim().removePrefix("```json").removeSuffix("```").trim().ifEmpty { throw IllegalStateException("Empty AI reply") }
}

private fun parseProposal(raw: String): TextProposal {
    val root = JSONObject(raw)
    val tool = root.optString("tool")
    if (tool != "add_text") throw IllegalStateException("Unsupported AI tool: ${tool.ifEmpty { "none" }}")
    val args = root.optJSONObject("arguments") ?: root
    val text = args.optString("text").trim()
    require(text.isNotEmpty()) { "AI did not supply text" }
    require(text.length <= 120) { "AI text is too long" }
    val at = args.optDouble("at_seconds", 0.0)
    val duration = args.optDouble("duration_seconds", 3.0)
    require(at.isFinite() && at >= 0.0) { "Invalid start time" }
    require(duration.isFinite() && duration >= 0.1 && duration <= 60.0) { "Invalid duration" }
    return TextProposal(text, at, duration)
}
