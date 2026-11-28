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
import io.github.artcraftandroid.capcraft.ai.edits.AiEdit
import io.github.artcraftandroid.capcraft.ai.edits.AiEditPlanner
import io.github.artcraftandroid.capcraft.ai.providers.OpenAiCompatibleProvider
import io.github.artcraftandroid.capcraft.settings.AiProviderConfig
import io.github.artcraftandroid.capcraft.settings.AiProviderRepository
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import io.github.artcraftandroid.capcraft.ui.editor.EditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Provider-independent AI sheet. The provider is any OpenAI-compatible chat endpoint. */
@Composable
fun AiPanel(vm: EditorViewModel) {
    val context = LocalContext.current
    val provider = remember { AiProviderRepository(context).active() }
    var prompt by remember { mutableStateOf("") }
    var proposal by remember { mutableStateOf<AiEdit?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun plannerContext(): AiEditPlanner.Context {
        val view = vm.timeline
        val clips = mutableListOf<AiEditPlanner.ClipInfo>()
        val tracks = mutableListOf<AiEditPlanner.TrackInfo>()
        view?.rows?.forEachIndexed { index, row ->
            tracks.add(AiEditPlanner.TrackInfo(row.trackId, row.kind.toString(), index))
            row.clips.forEach { c ->
                val json = runCatching { JSONObject(c.json) }.getOrNull()
                clips.add(
                    AiEditPlanner.ClipInfo(
                        id = c.id,
                        name = c.name,
                        text = c.text,
                        kind = c.kind,
                        trackId = c.trackId,
                        startSeconds = c.startUs.toDouble() / 1_000_000.0,
                        durationSeconds = c.durationUs.toDouble() / 1_000_000.0,
                        offsetX = json?.optDouble("offsetX", 0.0) ?: 0.0,
                        offsetY = json?.optDouble("offsetY", 0.0) ?: 0.0,
                        scale = json?.optDouble("scale", 1.0) ?: 1.0,
                        rotation = json?.optDouble("rotation", 0.0) ?: 0.0,
                    ),
                )
            }
        }
        return AiEditPlanner.Context(
            clips = clips,
            tracks = tracks,
            selectedId = vm.selected,
            selectedIds = vm.chosen.orEmpty().toList(),
        )
    }

    fun snapshot(): JSONObject {
        val view = vm.timeline
        val rows = JSONArray()
        view?.rows?.forEach { row ->
            val clips = JSONArray()
            row.clips.forEach { c ->
                clips.put(
                    JSONObject()
                        .put("id", c.id).put("track_id", c.trackId).put("kind", c.kind)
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
            .put("rows", rows)
    }

    fun ask() {
        val words = prompt.trim()
        if (words.isEmpty() || busy) return
        error = null
        proposal = null
        busy = true
        val config = provider
        if (config == null) {
            error = "Add a provider in Settings > AI & Providers"
            busy = false
            return
        }
        val timeline = snapshot()
        val planner = plannerContext()
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = OpenAiCompatibleProvider.chat(config, systemPrompt(), "Timeline:\n${timeline}\n\nRequest: $words")
                    parseEdit(raw, planner)
                }
            }
            busy = false
            result.onSuccess { proposal = it }.onFailure { error = it.message ?: "AI request failed" }
        }
    }

    fun apply() {
        val edit = proposal ?: return
        when (edit) {
            is AiEdit.Clarification -> return
            is AiEdit.AddText -> {
                val style = JSONObject()
                    .put("content", edit.text)
                    .put("fontFamily", "Inter")
                    .put("fontSize", 0.06)
                    .put("fontWeight", 700)
                    .put("color", "#ffffff")
                    .put("shadow", false)
                val at = (edit.atSeconds * 1_000_000.0).toLong().coerceAtLeast(0L)
                val duration = (edit.durationSeconds * 1_000_000.0).toLong().coerceIn(100_000L, 60_000_000L)
                vm.addTextAt(at, style, duration)
            }
            is AiEdit.MoveClips -> vm.moveClips(edit.moves.map { it.clipId to (it.startSeconds * 1_000_000.0).toLong() }, edit.moves.firstOrNull()?.trackId)
            is AiEdit.SetClipTransform -> vm.setClipTransform(
                edit.clipId,
                edit.scale,
                edit.offsetX,
                edit.offsetY,
                edit.rotation,
            )
        }
        proposal = null
        prompt = ""
        vm.message = "Applied AI edit"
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
                Text(if (edit is AiEdit.Clarification) "Need clarification" else "Proposed edit", style = Type.BodyStrong)
                Spacer(Modifier.height(6.dp))
                Text(edit.describe(), style = Type.Body)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Card)
                        .clickable { proposal = null }, contentAlignment = Alignment.Center) {
                        Text("Discard", style = Type.BodyStrong)
                    }
                    if (edit !is AiEdit.Clarification) {
                        Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Accent)
                            .clickable { apply() }, contentAlignment = Alignment.Center) {
                            Text("Apply", style = Type.BodyStrong.copy(color = Palette.OnAccent))
                        }
                    }
                }
            }
        }
    }
}

private fun systemPrompt(): String = """
    You edit a native video timeline. You cannot see frames or hear audio.
    The timeline JSON is supplied with each request. Reply with ONLY one JSON object, no markdown.
    Tools:
    {"tool":"add_text","text":"...","at_seconds":5,"duration_seconds":3}
    {"tool":"move_clips","clips":["c3"],"delta_seconds":5}
    {"tool":"move_clips","clips":["c3"],"start_seconds":5,"track":"above"}
    {"tool":"move_clips","clips":["c3","c4"],"delta_seconds":-2}
    {"tool":"move_clips","clips":["c3"],"before":"c7"}
    {"tool":"set_clip_transform","reference":"c3","center":true,"scale":0.5}
    {"tool":"set_clip_transform","reference":"this","delta_y":-0.15}
    {"tool":"set_clip_transform","reference":"this","offset_x":-0.4,"offset_y":0,"rotation":0}
    Use clip id, name, or visible text as a reference. Use "this" or "selected" for the selected clip.
    Positive delta_y moves down; negative moves up. Offsets are frame fractions (-1 to 1 is on-screen).
    Use delta_seconds for “later” (positive) and “earlier” (negative).
    Track can be "above", "below", a track id, or a track kind.
    If the request is ambiguous, reply {"tool":"clarify","question":"..."}.
""".trimIndent()

private fun parseEdit(raw: String, context: AiEditPlanner.Context): AiEdit {
    val root = JSONObject(raw)
    if (root.has("arguments")) return parseEdit(root.getJSONObject("arguments"), context, root.optString("tool"))
    return parseEdit(root, context, root.optString("tool"))
}

private fun parseEdit(args: JSONObject, context: AiEditPlanner.Context, toolName: String): AiEdit {
    when (toolName) {
        "add_text" -> {
            val text = args.optString("text").trim()
            require(text.isNotEmpty()) { "AI did not supply text" }
            require(text.length <= 120) { "AI text is too long" }
            val at = args.optDouble("at_seconds", 0.0)
            val duration = args.optDouble("duration_seconds", 3.0)
            require(at.isFinite() && at >= 0.0) { "Invalid start time" }
            require(duration.isFinite() && duration in 0.1..60.0) { "Invalid duration" }
            return AiEdit.AddText(text, at, duration)
        }
        "move_clips" -> {
            val refs = args.optJSONArray("clips")?.stringList().orEmpty().ifEmpty { listOf("selected") }
            val result = AiEditPlanner.planMove(
                context = context,
                references = refs,
                startSeconds = args.optionalDouble("start_seconds"),
                deltaSeconds = args.optionalDouble("delta_seconds"),
                trackReference = args.optionalString("track"),
                beforeReference = args.optionalString("before"),
                afterReference = args.optionalString("after"),
            )
            return when (result) {
                is AiEditPlanner.Result.Edit -> result.edit
                is AiEditPlanner.Result.NeedClarification -> AiEdit.Clarification(result.question)
            }
        }
        "set_clip_transform" -> {
            val result = AiEditPlanner.planTransform(
                context = context,
                reference = args.optionalString("reference") ?: "selected",
                center = args.optBoolean("center", false),
                offsetX = args.optionalDouble("offset_x"),
                offsetY = args.optionalDouble("offset_y"),
                scale = args.optionalDouble("scale"),
                rotation = args.optionalDouble("rotation"),
                deltaX = args.optionalDouble("delta_x"),
                deltaY = args.optionalDouble("delta_y"),
                deltaScale = args.optionalDouble("delta_scale"),
                deltaRotation = args.optionalDouble("delta_rotation"),
            )
            return when (result) {
                is AiEditPlanner.Result.Edit -> result.edit
                is AiEditPlanner.Result.NeedClarification -> AiEdit.Clarification(result.question)
            }
        }
        "clarify" -> return AiEdit.Clarification(args.optString("question").ifBlank { "Which element do you mean?" })
        else -> throw IllegalStateException("Unsupported AI tool: ${toolName.ifEmpty { "none" }}")
    }
}

private fun JSONObject.optionalString(name: String): String? = if (has(name) && !isNull(name)) optString(name).takeIf { it.isNotBlank() } else null

private fun JSONObject.optionalDouble(name: String): Double? = if (has(name) && !isNull(name)) optString(name).toDoubleOrNull() else null

private fun JSONArray.stringList(): List<String> = (0 until length()).mapNotNull { optString(it).takeIf { value -> value.isNotBlank() } }
