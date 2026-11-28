package io.github.artcraftandroid.capcraft.ui.editor.panels

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.capcraft.ai.edits.EditorActionRegistry
import io.github.artcraftandroid.capcraft.settings.AiProviderRepository
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import io.github.artcraftandroid.capcraft.ui.editor.EditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Provider-independent AI sheet. Every edit goes through the editor action registry. */
@Composable
fun AiPanel(vm: EditorViewModel) {
    val context = LocalContext.current
    val provider = remember { AiProviderRepository(context).active() }
    var prompt by remember { mutableStateOf("") }
    var proposal by remember { mutableStateOf<EditorActionRegistry.Result?>(null) }
    var pendingCall by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun snapshot(): JSONObject {
        val view = vm.timeline
        val rows = JSONArray()
        view?.rows?.forEach { row ->
            val clips = JSONArray()
            row.clips.forEach { c ->
                clips.put(
                    JSONObject()
                        .put("id", c.id).put("track_id", c.trackId).put("kind", c.kind.toString())
                        .put("name", c.name).put("text", c.text)
                        .put("start_seconds", c.startUs.toDouble() / 1_000_000.0)
                        .put("duration_seconds", c.durationUs.toDouble() / 1_000_000.0),
                )
            }
            rows.put(JSONObject().put("track_id", row.trackId).put("kind", row.kind.toString()).put("clips", clips))
        }
        return JSONObject()
            .put("name", view?.name ?: "")
            .put("width", view?.width ?: 0).put("height", view?.height ?: 0)
            .put("duration_seconds", (view?.durationUs ?: 0L).toDouble() / 1_000_000.0)
            .put("playhead_seconds", vm.playhead.toDouble() / 1_000_000.0)
            .put("selected_id", vm.selected ?: JSONObject.NULL)
            .put("selected_ids", JSONArray(vm.chosen.orEmpty()))
            .put("actions", JSONArray(EditorActionRegistry.actions))
            .put("rows", rows)
    }

    fun ask() {
        val words = prompt.trim()
        if (words.isEmpty() || busy) return
        error = null
        proposal = null
        pendingCall = null
        busy = true
        val config = provider
        if (config == null) {
            error = "Add a provider in Settings > AI & Providers"
            busy = false
            return
        }
        val request = JSONObject()
            .put("timeline", snapshot())
            .put("request", words)
            .toString()
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = io.github.artcraftandroid.capcraft.ai.providers.OpenAiCompatibleProvider.chat(
                        config, systemPrompt(), request,
                    )
                    val call = parseActionCall(raw)
                    val validated = EditorActionRegistry.executeBatch(JSONArray().put(call), vm.editorContext())
                    call to validated
                }
            }
            busy = false
            result.onSuccess { (call, validated) ->
                pendingCall = call
                proposal = validated
            }.onFailure { error = it.message ?: "AI request failed" }
        }
    }

    fun apply() {
        val call = pendingCall ?: return
        vm.runEditorActions(JSONArray().put(call)) { applied ->
            if (applied.ok) {
                vm.message = "Applied AI edit"
            } else {
                error = applied.error
            }
        }
        proposal = null
        pendingCall = null
        prompt = ""
    }

    PanelFrame("AI assistant", vm, tall = true) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("Using ${provider?.name ?: "no provider"}. Configure in Settings > AI & Providers.", style = Type.Tiny)
            Spacer(Modifier.height(8.dp))
            Text("No frames or audio are sent. Only the timeline summary and your prompt.", style = Type.Tiny)
            Spacer(Modifier.height(12.dp))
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
                            if (prompt.isEmpty()) Text("Ask for an edit, e.g. Move this text higher", style = Type.Small)
                            inner()
                        }
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (busy || prompt.isBlank() || provider == null) Palette.Card else Palette.Accent)
                    .clickable(enabled = !busy && prompt.isNotBlank() && provider != null) { ask() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (busy) "Thinking…" else "Ask AI",
                    style = Type.BodyStrong,
                    color = if (busy || prompt.isBlank() || provider == null) Palette.TextSecondary else Palette.OnAccent,
                )
            }
            if (busy) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.Accent, trackColor = Palette.Divider)
            }
            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, style = Type.Small.copy(color = Palette.Danger))
            }
            proposal?.let { edit ->
                Spacer(Modifier.height(14.dp))
                Text("Proposed edit", style = Type.BodyStrong)
                Spacer(Modifier.height(6.dp))
                Text(edit.feedback, style = Type.Body)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Card)
                        .clickable { proposal = null; pendingCall = null }, contentAlignment = Alignment.Center) {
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

private fun systemPrompt(): String = """
    You are an editor AI for CapCraft. You can see a JSON summary of the editable timeline.
    You cannot see frames or hear audio. Never invent visual details.
    Reply with ONLY a JSON call: {"action":"NAME","arguments":{...}}.
    Available actions:
    inspect_timeline {}
    select_clip {"clip_id":"c3"}
    add_text {"text":"TARGET ACQUIRED","at_seconds":5,"duration_seconds":3,"color":"#ffffff"}
    add_shape {"shape":"square|rect|circle|triangle|parallelogram|trapezoid|line|arrow|star|heart|hexagon|diamond","start_seconds":5,"duration_seconds":3,"color":"#ffffff"}
    move_clips {"clips":["c3"],"delta_seconds":5}
    move_clips {"clips":["c3"],"start_seconds":5,"track":"above"}
    move_clips {"clips":["c3"],"before":"c7"}
    set_clip_transform {"clip_id":"c3","center":true,"scale":0.5}
    set_clip_transform {"clip_id":"c3","delta_y":-0.15}
    set_clip_transform {"clip_id":"c3","offset_x":-0.4,"offset_y":0,"rotation":0}
    trim_clip {"clip_id":"c3","edge":"start|end","delta_seconds":0.5}
    split_clips {"clips":["c3"],"at_seconds":5}
    remove_clips {"clips":["c3"],"ripple":false}
    add_track {}
    move_track {"track_id":"t2","index":2}
    remove_track {"track_id":"t2"}
    set_track_flag {"track_id":"t2","flag":"visible|muted","value":false}
    set_volume {"clip_id":"c3","volume":0.8}
    set_fade {"clip_id":"c3","edge":"in|out","seconds":0.3}
    References may be ids, names, visible text, "this" or "selected". "above"/"below" moves between tracks.
    Positive delta_y moves down; negative moves up. Offsets are frame fractions.
    If ambiguous, ask with {"action":"select_clip","arguments":{"clip_id":"..."}} only when a single clip is truly clear; otherwise use inspect_timeline first.
""".trimIndent()

/** Converts model output into one registry call, accepting a few harmless wrapper shapes. */
private fun parseActionCall(raw: String): JSONObject {
    var text = raw.trim()
    if (text.startsWith("```")) {
        text = text.removePrefix("```json").removePrefix("```").substringBeforeLast("```").trim()
    }
    val root = JSONObject(text)
    val action = root.optString("action").ifBlank { root.optString("tool") }
    if (action.equals("clarify", true)) {
        throw IllegalArgumentException(root.optString("question").ifBlank { "Which element do you mean?" })
    }
    require(action.isNotBlank()) { "AI did not name an action" }
    val args = root.optJSONObject("arguments") ?: root.optJSONObject("args") ?: JSONObject(root.toString()).apply {
        remove("action"); remove("tool"); remove("args"); remove("arguments"); remove("question")
    }
    return JSONObject().put("action", normalizeAction(action)).put("arguments", args)
}

private fun normalizeAction(name: String): String = when (name.lowercase()) {
    "add_text" -> "add_text"
    "set_clip_transform" -> "set_clip_transform"
    else -> name.lowercase()
}
