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
import io.github.artcraftandroid.capcraft.ai.edits.EditorCapabilityCatalog
import io.github.artcraftandroid.capcraft.engine.NativeAnimations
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
fun AiPanel(vm: EditorViewModel, initialAttachedId: String? = null) {
    val context = LocalContext.current
    val provider = remember { AiProviderRepository(context).active() }
    val mcpTools = remember { io.github.artcraftandroid.capcraft.mcp.McpServerRepository(context).cachedTools() }
    var prompt by remember { mutableStateOf("") }
    var proposal by remember { mutableStateOf<EditorActionRegistry.Result?>(null) }
    var pendingCall by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var attachedId by remember { mutableStateOf(initialAttachedId) }
    val scope = rememberCoroutineScope()
    fun describe(id: String?): String {
        val clip = id?.let(vm::clip) ?: return "No object attached"
        return when (clip.kind.lowercase()) {
            "text" -> "Selected: Text — ${clip.name.ifBlank { clip.text }}"
            "image" -> "Selected: Image — ${clip.name}"
            "audio" -> "Selected: Audio — ${clip.name}"
            "shape" -> "Selected: Shape — ${clip.name}"
            "caption" -> "Selected: Caption — ${clip.name}"
            "layer", "overlay" -> "Selected: Overlay — ${clip.name}"
            else -> "Selected: ${clip.kind.replaceFirstChar { it.uppercase() }} clip — ${clip.name}"
        }
    }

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
                        .put("json", runCatching { JSONObject(c.json) }.getOrNull() ?: JSONObject.NULL)
                        .put("start_seconds", c.startUs.toDouble() / 1_000_000.0)
                        .put("duration_seconds", c.durationUs.toDouble() / 1_000_000.0)
                        .put("media_id", c.mediaId).put("source_start_seconds", c.sourceStartUs.toDouble() / 1_000_000.0)
                        .put("media_duration_seconds", c.mediaDurationUs.toDouble() / 1_000_000.0)
                        .put("speed", c.speed).put("volume", c.volume)
                        .put("muted", c.muted).put("audible", c.audible)
                        .put("effect_id", c.effectId).put("transition_id", c.transitionId)
                        .put("keys_seconds", JSONArray(c.keysUs.map { it / 1_000_000.0 })),
                )
            }
            rows.put(JSONObject().put("track_id", row.trackId).put("kind", row.kind.toString())
                .put("muted", row.muted).put("visible", row.visible).put("all_videos", row.allVideos)
                .put("clips", clips))
        }
        return JSONObject()
            .put("name", view?.name ?: "")
            .put("width", view?.width ?: 0).put("height", view?.height ?: 0)
            .put("duration_seconds", (view?.durationUs ?: 0L).toDouble() / 1_000_000.0)
            .put("playhead_seconds", vm.playhead.toDouble() / 1_000_000.0)
            .put("selected_id", vm.selected ?: JSONObject.NULL)
            .put("selected_ids", JSONArray(vm.chosen.orEmpty()))
            .put("attached", attachedId?.let { id ->
                val c = vm.clip(id)
                JSONObject().put("id", id).put("kind", c?.kind?.toString()).put("name", c?.name ?: "")
                    .put("json", c?.json?.let { raw -> runCatching { JSONObject(raw) }.getOrNull() } ?: JSONObject())
                    .put("track_id", c?.trackId ?: "")
                    .put("start_seconds", (c?.startUs ?: 0L).toDouble() / 1_000_000.0)
                    .put("duration_seconds", (c?.durationUs ?: 0L).toDouble() / 1_000_000.0)
                    .put("keys_seconds", JSONArray(c?.keysUs?.map { us -> us / 1_000_000.0 }.orEmpty()))
                    .put("animatable_properties", JSONArray(EditorActionRegistry.animatableProperties))
                    .put("animation_state", vm.session?.extra(NativeAnimations.ANIMATIONS_KEY).orEmpty().let { raw ->
                        runCatching { JSONObject(raw).optJSONObject(id) ?: JSONObject() }.getOrDefault(JSONObject())
                    })
            } ?: JSONObject.NULL)
            .put("actions", JSONArray(EditorActionRegistry.actions))
            .put("action_schemas", EditorCapabilityCatalog.catalogueJson())
            .put("mcp_tools", JSONArray().also { a -> mcpTools.forEach { a.put(it.toJson()) } })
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
            .put("attached", attachedId ?: JSONObject.NULL)
            .put("request", words)
            .toString()
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = io.github.artcraftandroid.capcraft.ai.providers.OpenAiCompatibleProvider.chat(
                        config, systemPrompt(), request,
                    )
                    val call = parseActionCall(raw)
                    if (call.optString("action") == "mcp_call") {
                        val a = call.getJSONObject("arguments")
                        val repo = io.github.artcraftandroid.capcraft.mcp.McpServerRepository(context)
                        val id = a.optString("server_id")
                        val server = repo.list().firstOrNull { it.id == id && it.enabled }
                            ?: throw IllegalArgumentException("Unknown or disabled MCP server: $id")
                        val toolName = a.optString("tool")
                        val tool = repo.cachedTools().firstOrNull { it.name == toolName }
                            ?: throw IllegalArgumentException("MCP tool not discovered: $toolName")
                        if (!tool.readOnly) throw IllegalArgumentException("MCP tool $toolName is not read-only")
                        val client = io.github.artcraftandroid.capcraft.mcp.McpClient(server, repo.token(id))
                        client.initialize()
                        val output = client.call(toolName, a.optJSONObject("arguments") ?: JSONObject())
                        call to EditorActionRegistry.Result(true, feedback = output.take(8_000))
                    } else if (call.optString("action") == "batch") {
                        val calls = call.optJSONObject("arguments")?.optJSONArray("calls") ?: JSONArray()
                        call to vm.validateEditorActions(calls)
                    } else {
                        call to vm.validateEditorActions(JSONArray().put(call))
                    }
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
        if (call.optString("action") == "mcp_call") {
            vm.message = "MCP tool result reviewed"
            proposal = null
            pendingCall = null
            prompt = ""
            return
        }
        val calls = if (call.optString("action") == "batch")
            call.optJSONObject("arguments")?.optJSONArray("calls") ?: JSONArray()
        else JSONArray().put(call)
        vm.runEditorActions(calls) { applied ->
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(describe(attachedId), style = Type.Small, modifier = Modifier.weight(1f))
                if (attachedId != null) {
                    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.Card).clickable(enabled = proposal == null && !busy) {
                        attachedId = null; vm.setAiTarget(null, false)
                    }.padding(horizontal = 10.dp, vertical = 6.dp)) { Text("Remove", style = Type.Tiny) }
                }
            }
            val targets = vm.timeline?.rows?.flatMap { it.clips }.orEmpty().take(12)
            if (targets.isNotEmpty() && proposal == null && !busy) {
                Spacer(Modifier.height(6.dp))
                Text("Target: \${describe(attachedId)}", style = Type.Tiny)
                targets.forEach { clip ->
                    Box(Modifier.fillMaxWidth().clickable {
                        attachedId = clip.id; vm.setAiTarget(clip.id, false)
                    }.padding(vertical = 4.dp)) { Text(describe(clip.id), style = Type.Tiny) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("No frames or audio are sent. Only the timeline summary, action catalogue${if (mcpTools.isEmpty()) "" else " and MCP tool schemas"} and your prompt.", style = Type.Tiny)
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
    You are an editor AI for ooave. You can see a JSON summary of the editable timeline.
    You cannot see frames or hear audio. Never invent visual details. inspect_footage reports local decode/audio peaks; with window_seconds it reports brightness and large-change hints only; none of it is visual recognition.
    Use inspect_timeline for the active editable tracks/clips, analyze_timeline for overlaps/empty spans/bounds/empty tracks/selection info/audio relationships, and inspect_project for project-level facts (timelines, media bin, active id); then act through native tools.
    Reply with ONLY a JSON call: {"action":"NAME","arguments":{...}}.
    You may chain operations by returning {"action":"batch","arguments":{"calls":[{"action":"...","arguments":{}}, ...]}}. Each call is validated, then all native edits commit as one undo step.
    For beat sync, call detect_beats then at_beat with an index; its at_seconds is descriptive only - use a concrete time in later calls.
    Use native_command only for a listed native op and supply its native fields inside args.
    References may be ids, names, visible text, "this" or "selected". "above"/"below" moves between tracks.
    Positive delta_y moves down; negative moves up. Offsets are frame fractions.
    Key times are absolute at_seconds converted by the registry to clip-local fractions.
    Long-running native jobs: call list_speech_models if needed, then run_speech_job with job=auto_captions|auto_lyrics|speak_text|text_to_speech|isolate_voice|track_object|track_camera, validated model_id/voice when required, clip_id for clip jobs, at_seconds for speak_text. track_object makes a selected overlay follow the given x/y point (fractions) in the footage below; track_camera moves/zooms the selected video instead. These are patch/camera trackers, not generic object recognition. Jobs run in background and update the project when complete.
    Effect and transition ids must come from the native catalogue; call list_effect_packages with kind effect|audio|transition before choosing an id. Use detect_beats for real beat marks, match_loudness to level clips, and duck_volume for timed volume dips at known beats; duck_volume is keyframe ducking, not automatic sidechain detection.
    For real Animation tab presets call list_animations, then set_clip_animation; use keyframe actions for custom motion.
    Multi-part requests need action batch; order operations by dependency (import, then place, then style/animate).
    Connected MCP servers expose tools in mcp_tools. To call one, reply with {"action":"mcp_call","arguments":{"server_id":"...","tool":"...","arguments":{...}}};
    only read-only MCP tools can be proposed without further approval, and MCP calls do not edit the timeline directly. Use native actions for edits.
    The user sees and approves every proposed edit before anything is applied.
    General editing knowledge is searchable: call list_editing_topics, search_editing_knowledge with a query, or get_editing_article with an id. It includes executable recipes for zooms, animation, flashes, overlays, tracks, grading and audio. Retrieve the matching recipe before meaningful edits; native capability schemas remain the source of truth.
    If an object is attached in the request, it is the exact target of this/it/its/attached. Inspect that object's native JSON and keys before planning. Use its id explicitly when available.
    For video scale animation use set_keyframe_sequence with property 'scale', the video's real id, and absolute at_seconds values inside the clip; native keys are created with setClipKey. A text animation does not prove video animation; verify the native property and target.
    For a multi-part request, inspect first (inspect_timeline/analyze_timeline/inspect_project), retrieve knowledge when the technique is non-trivial, choose concrete ids/seconds, then return ONE batch. Do not put a read-only action in the same batch as edits that depend on its result. If information is missing, reply with clarify and a question instead of guessing.
    Available capabilities:
    ${EditorCapabilityCatalog.promptSummary()}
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
