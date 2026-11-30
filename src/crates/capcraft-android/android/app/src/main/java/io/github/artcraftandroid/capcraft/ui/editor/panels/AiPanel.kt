package io.github.artcraftandroid.capcraft.ui.editor.panels

import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.capcraft.ai.AgentEngine
import io.github.artcraftandroid.capcraft.ai.AiVisualUnderstanding
import io.github.artcraftandroid.capcraft.ai.AiWorkflows
import io.github.artcraftandroid.capcraft.ai.AgentQueue
import io.github.artcraftandroid.capcraft.ai.EditOperation
import io.github.artcraftandroid.capcraft.ai.EditingPlan
import io.github.artcraftandroid.capcraft.ai.edits.AiActionCodec
import io.github.artcraftandroid.capcraft.ai.edits.EditorActionRegistry
import io.github.artcraftandroid.capcraft.ai.edits.EditorCapabilityCatalog
import io.github.artcraftandroid.capcraft.ai.media.AiAttachment
import io.github.artcraftandroid.capcraft.ai.media.AiAttachmentAnalysis
import io.github.artcraftandroid.capcraft.ai.media.AiMediaAnalysis
import io.github.artcraftandroid.capcraft.ai.providers.ChatMessage
import io.github.artcraftandroid.capcraft.ai.providers.OpenAiCompatibleProvider
import io.github.artcraftandroid.capcraft.engine.NativeAnimations
import io.github.artcraftandroid.capcraft.settings.AiMode
import io.github.artcraftandroid.capcraft.settings.AiModeSettings
import io.github.artcraftandroid.capcraft.settings.AiProviderRepository
import io.github.artcraftandroid.capcraft.ui.Glyph
import io.github.artcraftandroid.capcraft.ui.LucideIcons
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import io.github.artcraftandroid.capcraft.ui.common.MediaKinds
import io.github.artcraftandroid.capcraft.ui.common.MediaPick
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
    val providers = remember { AiProviderRepository(context).list() }
    val modeRepo = remember { AiModeSettings(context) }
    val modeState = remember { mutableStateOf(modeRepo.load()) }
    val modeConfig = modeState.value
    val mode = modeConfig.mode
    val config = modeRepo.providerFor(modeConfig, mode, providers) ?: providers.firstOrNull()
    val mcpTools = remember { io.github.artcraftandroid.capcraft.mcp.McpServerRepository(context).cachedTools() }
    var prompt by remember { mutableStateOf("") }
    var proposal by remember { mutableStateOf<EditorActionRegistry.Result?>(null) }
    var pendingCall by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var analysis by remember { mutableStateOf<String?>(null) }
    var queue by remember { mutableStateOf<List<AgentQueue.Item>>(emptyList()) }
    var connection by remember { mutableStateOf<String?>(null) }
    var workState by remember { mutableStateOf("Ready") }
    var queueRunning by remember { mutableStateOf(false) }
    var queueCancelled by remember { mutableStateOf(false) }
    var attachedId by remember { mutableStateOf(initialAttachedId) }
    val attachments = remember { mutableStateListOf<AiAttachment>() }
    val scope = rememberCoroutineScope()

    fun updateConfig(change: (io.github.artcraftandroid.capcraft.settings.AiModeConfig) -> io.github.artcraftandroid.capcraft.settings.AiModeConfig) {
        val next = change(modeState.value)
        modeState.value = next
        modeRepo.save(next)
    }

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

    fun snapshot(full: Boolean): JSONObject {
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
        val relevant = if (full) view?.rows?.flatMap { it.clips }.orEmpty() else
            view?.rows?.flatMap { it.clips }.orEmpty().filter { it.id == attachedId || it.id == vm.selected }
        val clipContext = JSONArray(relevant.map { c ->
            JSONObject().put("id", c.id).put("kind", c.kind.toString()).put("name", c.name)
                .put("path", c.path).put("media_id", c.mediaId)
                .put("duration_seconds", c.durationUs / 1_000_000.0)
                .put("json", runCatching { JSONObject(c.json) }.getOrNull() ?: JSONObject())
        })
        return JSONObject()
            .put("mode", mode.name)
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
                    .put("path", c?.path ?: "")
                    .put("start_seconds", (c?.startUs ?: 0L).toDouble() / 1_000_000.0)
                    .put("duration_seconds", (c?.durationUs ?: 0L).toDouble() / 1_000_000.0)
                    .put("keys_seconds", JSONArray(c?.keysUs?.map { us -> us / 1_000_000.0 }.orEmpty()))
                    .put("animatable_properties", JSONArray(EditorActionRegistry.animatableProperties))
                    .put("animation_state", vm.session?.extra(NativeAnimations.ANIMATIONS_KEY).orEmpty().let { raw ->
                        runCatching { JSONObject(raw).optJSONObject(id) ?: JSONObject() }.getOrDefault(JSONObject())
                    })
            } ?: JSONObject.NULL)
            .put("attachments", JSONArray(attachments.map { it.json() }))
            .put("has_youtube_url", hasYouTubeUrl(prompt))
            .put("clip_context", clipContext)
            .put("actions", JSONArray(EditorActionRegistry.actions))
            .put("action_schemas", if (full) EditorCapabilityCatalog.catalogueJson() else JSONObject())
            .put("mcp_tools", JSONArray().also { a -> if (full) mcpTools.forEach { a.put(it.toJson()) } })
            .put("rows", if (full) rows else JSONArray())
    }

    /** Builds real frame batches; returns empty batches when decoding produces no frames. */
    suspend fun visualBatches(analyzed: JSONObject?): List<AiVisualUnderstanding.ClipFrames> = withContext(Dispatchers.IO) {
        val batches = mutableListOf<AiVisualUnderstanding.ClipFrames>()
        attachments.filter { it.isVideo && it.uri != null }.take(2).forEach { item ->
            val id = "attachment:${item.id}"
            val images = AiAttachmentAnalysis.visualFrameDataUrls(context, item.uri!!, item.durationMs, 2)
            if (images.isNotEmpty()) batches += AiVisualUnderstanding.ClipFrames(
                id, AiVisualUnderstanding.frameTimes(item.durationMs * 1_000L, images.size), images, "attached reference video ${item.name}")
        }
        if (batches.size < 4) {
            val clips = analyzed?.optJSONObject("media")?.optJSONArray("clips") ?: JSONArray()
            (0 until clips.length()).take(4 - batches.size).forEach { i ->
                val clip = clips.optJSONObject(i) ?: return@forEach
                val path = clip.optString("media_path")
                val durationUs = ((clip.optJSONObject("analysis")?.optDouble("duration_seconds", 0.0) ?: 0.0) * 1_000_000L).toLong()
                if (path.isBlank() || durationUs <= 0L) return@forEach
                val images = AiMediaAnalysis.frames(path, 0, durationUs, 2, 160)
                    .map(io.github.artcraftandroid.capcraft.ai.providers.OpenAiCompatibleProvider::dataUrl)
                if (images.isNotEmpty()) batches += AiVisualUnderstanding.ClipFrames(
                    clip.optString("clip_id"), AiVisualUnderstanding.frameTimes(durationUs, images.size), images,
                    "timeline clip ${clip.optString("name")}")
            }
        }
        batches.take(4)
    }

    suspend fun analyzeRequest(words: String): JSONObject = withContext(Dispatchers.IO) {
        workState = "Preparing media"
        val out = JSONObject()
        val urls = AiWorkflows.youtubeUrls(words)
        if (urls.isNotEmpty()) {
            out.put("youtube_reference", AiWorkflows.youtubeReference(urls, attachments.any { it.isVideo }))
        }
        runCatching {
            val clips = vm.timeline?.rows?.flatMap { it.clips }.orEmpty().map { c ->
                AiWorkflows.ClipRef(c.id, c.trackId, c.kind.toString(), c.path, c.mediaDurationUs.coerceAtLeast(c.durationUs), c.sourceStartUs)
            }
            val trackId = AiWorkflows.trackIdOf(clips, attachedId, vm.selected)
            val ids = AiWorkflows.requestedClipIds(words, mode, clips, trackId, attachments.any { it.isVideo })
            out.put("scope_clips", JSONArray(ids))
            workState = if (ids.size > 1) "Analyzing ${ids.size} clips" else "Analyzing media"
            out.put("media", AiWorkflows.analyzeClips(clips, ids) { path, duration ->
                AiMediaAnalysis.analyze(path, vm.path, duration)
            })
            workState = "Analyzing attached reference video"
            out.put("reference_videos", JSONArray().also { references ->
                attachments.filter { it.isVideo && it.uri != null }.take(4).forEach { item ->
                    references.put(JSONObject().put("attachment_id", item.id).put("name", item.name).put(
                        "analysis", AiAttachmentAnalysis.analyze(context, item.uri!!, item.durationMs, vm.path).analysis))
                }
            })
            workState = "Inspecting timeline"
            out.put("timeline", JSONArray().also { a ->
                EditorActionRegistry.execute("analyze_timeline", JSONObject(), vm.editorContext(attachedId))
                    .feedback.let { runCatching { a.put(JSONObject(it)) }.getOrElse { _ -> a.put(it) } }
            })
        }.onFailure { out.put("analysis_failed", true).put("error", it.message ?: "Analysis failed") }
        withContext(Dispatchers.Main) { workState = "Analysis finished" }
        out
    }

    fun analyzeRequest() {
        if (busy) return
        error = null
        busy = true
        workState = "Preparing"
        scope.launch {
            val out = analyzeRequest(prompt)
            analysis = out.toString(2)
            val failed = out.optBoolean("analysis_failed") ||
                out.optJSONObject("media")?.optBoolean("analysis_failed") == true
            if (failed && !out.has("youtube_reference")) {
                error = AiWorkflows.visibleFailure(out.optString("error"))
            }
            busy = false
            workState = "Ready"
        }
    }

    fun buildQueue(plan: EditingPlan) {
        val prepared = AgentQueue.build(plan, vm)
        queue = prepared
        analysis = plan.objectives.ifBlank { "Editing plan" } + "\n" + prepared.joinToString("\n") {
            "${it.operation.id}: ${it.operation.description} [${it.operation.status}] ${it.report ?: ""}"
        }
    }

    fun executeQueue() {
        if (queueRunning || queue.isEmpty()) return
        queueRunning = true
        queueCancelled = false
        scope.launch {
            val sender = config?.takeIf { it.apiKey.isNotBlank() }?.let { chosen ->
                AgentEngine.ChatSender { messages ->
                    OpenAiCompatibleProvider.chat(chosen, messages.map { ChatMessage(it.role, it.content) }, 0.0)
                }
            }
            val result = AgentQueue.executeAll(
                queue, vm, onProgress = { queue = it }, isCancelled = { queueCancelled },
                verifierEnabled = { sender != null },
                verifier = { item, before, after ->
                    AgentEngine.verify(sender!!, item.operation, "$before\n${vm.session?.document().orEmpty()}", "$after\n${vm.session?.document().orEmpty()}")
                },
            )
            queue = result
            val failed = result.count { it.operation.status == EditOperation.Status.FAILED }
            val cancelled = result.count { it.operation.status == EditOperation.Status.CANCELLED }
            vm.message = when {
                cancelled > 0 -> "AI queue cancelled after ${result.count { it.operation.status == EditOperation.Status.COMPLETED }} completed operations"
                failed == 0 -> "AI edit queue completed (${result.size} operations)"
                else -> "AI queue finished with $failed failures"
            }
            analysis = (analysis.orEmpty() + "\nFinal: ${result.count { it.operation.status == EditOperation.Status.COMPLETED }} completed, $failed failed, ${result.count { it.operation.status == EditOperation.Status.SKIPPED }} skipped, $cancelled cancelled.").take(8000)
            queueRunning = false
        }
    }

    fun ask() {
        val words = prompt.trim()
        if (words.isEmpty() || busy) return
        if (config == null) {
            error = "Add a provider in Settings > AI & Providers"
            return
        }
        if (config?.apiKey.isNullOrBlank()) {
            error = "The selected provider has no API key. Add it in Settings > AI & Providers."
            return
        }
        error = null
        proposal = null
        pendingCall = null
        busy = true
        workState = "Preparing"
        val urls = AiWorkflows.youtubeUrls(words)
        val hasYouTube = urls.isNotEmpty()
        val videoAttachment = attachments.any { it.isVideo }
        val needsAnalysis = videoAttachment || words.contains("track", true) ||
            words.contains("analy", true) || words.contains("every", true) ||
            words.contains("all footage", true) || words.contains("whole video", true) ||
            words.contains("entire video", true) || mode == AiMode.LARGE || hasYouTube
        val youtubeReference = if (hasYouTube) AiWorkflows.youtubeReference(urls, videoAttachment) else null
        var analyzed: JSONObject? = null
        val selectedImages = attachments.filter { !it.isVideo && it.imageBytes != null }.take(4)
        scope.launch {
            if (needsAnalysis) {
                workState = "Preparing analysis"
                analyzed = analyzeRequest(words)
                val media = analyzed?.optJSONObject("media")
                val refs = analyzed?.optJSONArray("reference_videos")
                val refFrames = (0 until (refs?.length() ?: 0)).sumOf { ref ->
                    refs?.getJSONObject(ref)?.optJSONObject("analysis")?.optInt("frames_extracted", 0) ?: 0
                }
                val mediaFrames = media?.optInt("decoded_frame_count", 0) ?: 0
                val failed = analyzed?.optBoolean("analysis_failed") == true ||
                    media?.optBoolean("analysis_failed") == true ||
                    (videoAttachment && refFrames == 0)
                if (failed) {
                    error = AiWorkflows.visibleFailure(analyzed?.optString("error"))
                    analysis = analyzed?.toString(2)
                    busy = false
                    workState = "Failed"
                    return@launch
                }
                analysis = analyzed?.toString(2)
            }
            val wantsVisual = videoAttachment || mode == AiMode.LARGE || words.contains("visual", true) ||
                words.contains("describe", true) || words.contains("what happens", true) || words.contains("scene", true)
            var visual: JSONObject? = null
            if (wantsVisual) {
                workState = "Inspecting video frames"
                val batches = visualBatches(analyzed)
                visual = AiVisualUnderstanding.observe(batches, words, maxClips = 4) { batch ->
                    OpenAiCompatibleProvider.chat(
                        config,
                        listOf(
                            ChatMessage("system", AiVisualUnderstanding.SYSTEM),
                            ChatMessage("user", AiVisualUnderstanding.prompt(batch, words), batch.images),
                        ),
                        0.0,
                    )
                }
                analysis = (analysis.orEmpty() + "\nVisual observations: " + visual.toString(2)).take(8000)
                if (visual.optBoolean("analysis_failed") && batches.isNotEmpty()) {
                    error = "Visual analysis failed: ${visual.optString("error", "no usable model observations")}"
                }
            }
            workState = "Sending results to AI"
            val requestJson = AiWorkflows.requestJson(
                words, analyzed ?: analysis?.let { runCatching { JSONObject(it) }.getOrNull() },
                attachments, urls,
            ).put("timeline", snapshot(full = mode == AiMode.LARGE))
                .put("visual_observations", visual ?: JSONObject.NULL)
            val videoImages = attachments.filter { it.isVideo && it.uri != null }.take(2).flatMap { item ->
                AiAttachmentAnalysis.visualFrameDataUrls(context, item.uri!!, item.durationMs)
            }
            val mediaParts = analyzed?.optJSONObject("media")?.optJSONArray("clips")?.let { clips ->
                (0 until clips.length()).take(4).flatMap { i ->
                    val clip = clips.optJSONObject(i) ?: return@flatMap emptyList()
                    val path = clip.optString("media_path")
                    val durationUs = ((clip.optJSONObject("analysis")?.optDouble("duration_seconds", 0.0) ?: 0.0) * 1_000_000L).toLong()
                    if (path.isBlank() || durationUs <= 0L) emptyList() else
                        AiMediaAnalysis.frames(path, 0, durationUs, 3, 160)
                            .map(io.github.artcraftandroid.capcraft.ai.providers.OpenAiCompatibleProvider::dataUrl)
                }
            }.orEmpty()
            val hasVideoFrames = videoAttachment && (videoImages.isNotEmpty() || mediaParts.isNotEmpty())
            workState = if (videoAttachment && !hasVideoFrames) "Video frames unavailable to model; sending evidence only" else "Sending results to AI"
            val request = requestJson.put("visual_frames_attached", hasVideoFrames).toString()
            val send: AgentEngine.ChatSender = AgentEngine.ChatSender { messages ->
                OpenAiCompatibleProvider.chat(
                    config,
                    messages.mapIndexed { index, message ->
                        ChatMessage(
                            message.role, if (index == 0) systemPrompt(mode, modeConfig.autoApply) else message.content,
                            if (index == messages.lastIndex) selectedImages.map { image ->
                                OpenAiCompatibleProvider.dataUrl(image.imageBytes!!)
                            } + videoImages + mediaParts else emptyList(),
                        )
                    },
                    if (mode == AiMode.SMALL) modeConfig.smallTemperature else modeConfig.largeTemperature,
                )
            }
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    suspend fun validated(calls: JSONArray): EditorActionRegistry.Result {
                        var result = vm.validateEditorActions(calls)
                        if (!result.ok) return result
                        for (i in 0 until calls.length()) {
                            val call = calls.getJSONObject(i)
                            if (!AiActionCodec.isMcp(call)) continue
                            val arguments = call.optJSONObject("arguments") ?: JSONObject()
                            val repo = io.github.artcraftandroid.capcraft.mcp.McpServerRepository(context)
                            val server = repo.list().firstOrNull { it.id == arguments.optString("server_id") && it.enabled }
                                ?: return EditorActionRegistry.Result(false, error = "Unknown MCP server")
                            val tool = repo.cachedTools().firstOrNull { it.name == arguments.optString("tool") }
                                ?: return EditorActionRegistry.Result(false, error = "MCP tool not discovered")
                            if (!tool.readOnly) return EditorActionRegistry.Result(false, error = "MCP tool is not read-only")
                            val client = io.github.artcraftandroid.capcraft.mcp.McpClient(server, repo.token(server.id))
                            client.initialize()
                            val output = client.call(tool.name, arguments.optJSONObject("arguments") ?: JSONObject())
                            result = EditorActionRegistry.Result(true, feedback = (result.feedback + "\n" + output).take(8_000))
                        }
                        return result
                    }
                    val discovery = AgentEngine.runToolLoop(
                        send, "", request,
                        callTool = { tool ->
                        val args = runCatching { JSONObject(tool.args) }.getOrDefault(JSONObject())
                        val call = JSONObject().put("action", tool.name).put("arguments", args)
                        if (tool.name.startsWith("mcp:")) {
                            "MCP tool calls are not supported in discovery"
                        } else {
                            val result = vm.validateEditorActions(JSONArray().put(call))
                            if (result.ok) result.feedback.take(8_000) else "Rejected: ${result.error}"
                        }
                        },
                        maxRounds = if (mode == AiMode.LARGE) 8 else 2,
                        onFinalReply = { lastReply ->
                            val parsed = runCatching { AiActionCodec.parse(lastReply) }.getOrNull()
                            val name = parsed?.optString("action").orEmpty()
                            if (parsed != null && name.isNotBlank() &&
                                !name.equals("done", true) && !name.equals("clarify", true) &&
                                !AiActionCodec.isMcp(parsed)
                            ) {
                                AgentEngine.Outcome(
                                    calls = AiActionCodec.callsOf(parsed),
                                    plan = EditingPlan.from(lastReply),
                                )
                            } else null
                        },
                    )
                    when {
                        discovery.error != null && discovery.finalOutcome == null ->
                            AgentEngine.plan(send, "", request, validate = { validated(it) })
                        discovery.finalOutcome != null -> discovery.finalOutcome!!.copy(messages = discovery.messages)
                        else -> discovery
                    }
                }
            }
            busy = false
            workState = "Planning complete"
            youtubeReference?.let { reference ->
                val message = reference.optString("message")
                if (message.isNotBlank()) analysis = (analysis.orEmpty() + "\n" + message).take(8000)
                if (mode == AiMode.LARGE) {
                    error = null
                    pendingCall = null
                    proposal = null
                }
            }
            outcome.onSuccess { result ->
                val plan = result.plan
                if (result.error != null) {
                    error = result.error
                } else if (modeConfig.autoApply && !hasYouTube && plan == null && result.calls.length() > 0) {
                    vm.runEditorActions(result.calls) { applied ->
                        if (applied.ok) {
                            vm.message = "Applied ${result.calls.length()} AI edit(s) autonomously"
                            analysis = "Verified: ${applied.feedback}"
                        } else error = applied.error
                    }
                } else if (plan != null) {
                    if (mode == AiMode.LARGE) {
                        buildQueue(plan)
                        if (modeConfig.autoApply && !hasYouTube) executeQueue()
                    } else {
                        val calls = org.json.JSONArray().also { array -> plan.operations.forEach { array.put(it.action) } }
                        pendingCall = JSONObject().put("action", "batch").put("arguments", JSONObject().put("calls", calls))
                        proposal = vm.validateEditorActions(calls)
                    }
                } else if (result.calls.length() > 0) {
                    pendingCall = JSONObject().put("action", "batch").put("arguments", JSONObject().put("calls", result.calls))
                    proposal = vm.validateEditorActions(result.calls)
                }
            }.onFailure { error = it.message ?: "AI request failed" }
            youtubeReference?.let { workState = "YouTube reference: ${it.optString("status")}" }
                ?: run { workState = "Ready" }
        }
    }

    fun apply() {
        val call = pendingCall ?: return
        val calls = AiActionCodec.callsOf(call)
        if (calls.length() == 0) {
            vm.message = "MCP tool result reviewed"
            proposal = null
            pendingCall = null
            prompt = ""
            return
        }
        vm.runEditorActions(calls) { applied ->
            if (applied.ok) {
                vm.message = "Applied AI edit"
                analysis = "Verified: ${applied.feedback}"
            } else error = applied.error
        }
        proposal = null
        pendingCall = null
        prompt = ""
    }

    fun pickAttachments() {
        MediaPick.project = vm.path
        MediaPick.open(
            kinds = MediaKinds.BOTH,
            multiple = true,
            onPicked = { uris ->
                scope.launch(Dispatchers.IO) {
                    uris.forEachIndexed { index, uri ->
                        val resolver = context.contentResolver
                        val name = runCatching {
                            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                                if (c.moveToFirst()) c.getString(0) else null
                            }
                        }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "media"
                        val mime = resolver.getType(uri).orEmpty()
                        val video = mime.startsWith("video/")
                        val role = when {
                            video -> AiAttachment.Role.REFERENCE_VIDEO
                            prompt.contains("screenshot", true) -> AiAttachment.Role.SCREENSHOT
                            else -> AiAttachment.Role.REFERENCE_IMAGE
                        }
                        val duration = runCatching {
                            resolver.query(uri, arrayOf(android.provider.MediaStore.MediaColumns.DURATION), null, null, null)?.use { c ->
                                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
                            }
                        }.getOrDefault(0L) as Long
                        val thumb = runCatching { resolver.loadThumbnail(uri, android.util.Size(160, 160), null) }.getOrNull()
                        val bytes = if (!video) runCatching {
                            resolver.openInputStream(uri)?.use { it.readBytes() }
                        }.getOrNull() else null
                        withContext(Dispatchers.Main) {
                            attachments += AiAttachment(
                                id = "a-${System.currentTimeMillis()}-$index", uri = uri, name = name,
                                isVideo = video, durationMs = duration,
                                role = role,
                                thumbnail = thumb, imageBytes = bytes,
                            )
                        }
                    }
                }
            },
        )
    }

    PanelFrame("AI assistant", vm, tall = true) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("Mode", style = Type.Tiny)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(AiMode.SMALL to "Small — quick edits", AiMode.LARGE to "Large — full video").forEach { (value, label) ->
                    Box(
                        Modifier.clip(RoundedCornerShape(6.dp))
                            .background(if (mode == value) Palette.Accent else Palette.Card)
                            .clickable(enabled = !busy) { updateConfig { it.copy(mode = value) } }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) { Text(label, style = Type.Tiny, color = if (mode == value) Palette.OnAccent else Palette.Text) }
                }
            }
            Spacer(Modifier.height(6.dp))
            connection?.let { Text("Connection: $it", style = Type.Tiny) }
            Text("Model: ${config?.name ?: "unavailable"} — ${config?.model ?: "add in Settings"}.", style = Type.Tiny)
            Text(
                "Temperature: ${if (mode == AiMode.SMALL) modeConfig.smallTemperature else modeConfig.largeTemperature}",
                style = Type.Tiny,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (providers.take(4)).forEach { provider ->
                    Text("${provider.name} (${provider.model})", style = Type.Tiny, color = Palette.Accent, modifier = Modifier.clickable {
                        updateConfig { if (mode == AiMode.SMALL) it.copy(smallProviderId = provider.id) else it.copy(largeProviderId = provider.id) }
                    })
                }
            }
            Text("Work: $workState", style = Type.Tiny)
            Text("Auto-apply: ${if (modeConfig.autoApply) "on" else "approve each edit"}.", style = Type.Tiny)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Use", style = Type.Tiny, color = Palette.Accent, modifier = Modifier.clickable {
                    config?.let { chosen -> updateConfig { if (mode == AiMode.SMALL) it.copy(smallProviderId = chosen.id) else it.copy(largeProviderId = chosen.id) } }
                })
                Text("Temp −", style = Type.Tiny, color = Palette.Accent, modifier = Modifier.clickable {
                    updateConfig {
                        if (mode == AiMode.SMALL) it.copy(smallTemperature = (it.smallTemperature - 0.1).coerceIn(0.0, 2.0))
                        else it.copy(largeTemperature = (it.largeTemperature - 0.1).coerceIn(0.0, 2.0))
                    }
                })
                Text("Temp +", style = Type.Tiny, color = Palette.Accent, modifier = Modifier.clickable {
                    updateConfig {
                        if (mode == AiMode.SMALL) it.copy(smallTemperature = (it.smallTemperature + 0.1).coerceIn(0.0, 2.0))
                        else it.copy(largeTemperature = (it.largeTemperature + 0.1).coerceIn(0.0, 2.0))
                    }
                })
                Text("Test", style = Type.Tiny, color = Palette.Accent, modifier = Modifier.clickable(enabled = config != null && !busy) {
                    val chosen = config ?: return@clickable
                    connection = "Testing…"
                    scope.launch(Dispatchers.IO) {
                        val result = runCatching {
                            io.github.artcraftandroid.capcraft.ai.providers.ProviderConnectionTester.test(chosen).getOrThrow()
                        }.getOrElse { io.github.artcraftandroid.capcraft.ai.providers.connectionError(it) }
                        withContext(Dispatchers.Main) { connection = result }
                    }
                })
                Text(if (modeConfig.autoApply) "Ask first" else "Auto-apply", style = Type.Tiny, color = Palette.Accent,
                    modifier = Modifier.clickable { updateConfig { it.copy(autoApply = !it.autoApply) } })
                Text(if (analysis == null) "Analyze scope" else "Analyze again", style = Type.Tiny, color = Palette.Accent,
                    modifier = Modifier.clickable(enabled = !busy) { analyzeRequest() })
            }
            analysis?.let {
                Spacer(Modifier.height(6.dp))
                Text(it.take(4_000), style = Type.Tiny)
            }
            Spacer(Modifier.height(8.dp))
            Text(describe(attachedId), style = Type.Small)
            if (attachedId != null) {
                Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.Card).clickable(enabled = proposal == null && !busy) {
                    attachedId = null; vm.setAiTarget(null, false)
                }.padding(horizontal = 10.dp, vertical = 6.dp)) { Text("Remove", style = Type.Tiny) }
            }
            val targets = vm.timeline?.rows?.flatMap { it.clips }.orEmpty().take(12)
            if (targets.isNotEmpty() && proposal == null && !busy) {
                Spacer(Modifier.height(6.dp))
                targets.forEach { clip ->
                    Box(Modifier.fillMaxWidth().clickable {
                        attachedId = clip.id; vm.setAiTarget(clip.id, false)
                    }.padding(vertical = 4.dp)) { Text(describe(clip.id), style = Type.Tiny) }
                }
            }
            if (attachments.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                attachments.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        val bitmap = item.thumbnail
                        if (bitmap != null) Image(bitmap.asImageBitmap(), contentDescription = null,
                            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(4.dp)), contentScale = ContentScale.Crop)
                        Text("${item.name} (${item.role.name.lowercase()}${if (item.isVideo) ", video" else ""})",
                            style = Type.Tiny, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                        Text("×", style = Type.Small, color = Palette.Danger, modifier = Modifier.clickable {
                            attachments.remove(item)
                        })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Local analysis: frame sampling, scene-change hints and audio peaks. Selected frames go online for visual observations when the model supports images; failures are shown, never guessed. Reference videos must be attached; a YouTube URL alone is not watched. Original recordings are never overwritten or published.", style = Type.Tiny)
            Box(
                Modifier.fillMaxWidth().heightIn(min = 72.dp, max = 160.dp)
                    .clip(RoundedCornerShape(8.dp)).background(Palette.Card).padding(12.dp),
            ) {
                BasicTextField(
                    value = prompt,
                    onValueChange = { prompt = it.take(8000) },
                    textStyle = Type.Body.copy(color = Palette.Text),
                    cursorBrush = SolidColor(Palette.Accent),
                    decorationBox = { inner ->
                        Box {
                            if (prompt.isEmpty()) Text("Ask for an edit or paste a YouTube link", style = Type.Small)
                            inner()
                        }
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Card)
                    .clickable(enabled = !busy) { pickAttachments() }, contentAlignment = Alignment.Center) {
                    Glyph(LucideIcons.Plus, Palette.Accent, size = 20.dp, description = "Attach image or video")
                }
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (busy || prompt.isBlank() || config == null) Palette.Card else Palette.Accent)
                        .clickable(enabled = !busy && prompt.isNotBlank() && config != null) { ask() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (busy) "Working…" else "Ask AI", style = Type.BodyStrong,
                        color = if (busy || prompt.isBlank() || config == null) Palette.TextSecondary else Palette.OnAccent)
                }
            }
            if (busy || (workState !in setOf("Ready", "Planning complete") && !workState.startsWith("YouTube reference:"))) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.Accent, trackColor = Palette.Divider)
            }
            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, style = Type.Small.copy(color = Palette.Danger))
            }
            if (queue.isNotEmpty()) {
                var queueNotice by remember { mutableStateOf("") }
                Spacer(Modifier.height(10.dp))
                Text("Editing queue — ${queue.count { it.operation.status == EditOperation.Status.COMPLETED }}/${queue.size} completed", style = Type.BodyStrong)
                queue.forEach { item ->
                    Text("${item.operation.id}: ${item.operation.description} — ${item.operation.status}${item.operation.error?.let { e -> ": $e" }.orEmpty()}${item.report?.let { r -> " — $r" }.orEmpty()}", style = Type.Tiny)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (queueRunning) "Running…" else "Execute all", style = Type.Tiny, color = Palette.Accent,
                        modifier = Modifier.clickable(enabled = !queueRunning && queue.any { it.operation.status == EditOperation.Status.READY }) {
                            queueNotice = "Running"; executeQueue()
                        })
                    Text("Resume", style = Type.Tiny, color = Palette.Accent, modifier = Modifier.clickable(enabled = !queueRunning && queue.any { it.operation.status == EditOperation.Status.CANCELLED }) { queue = queue.map { item -> if (item.operation.status == EditOperation.Status.CANCELLED) item.copy(operation = item.operation.copy(status = EditOperation.Status.READY, error = null)) else item }; queueNotice = "Cancelled operations requeued" })
                    Text("Pause", style = Type.Tiny, color = Palette.Accent, modifier = Modifier.clickable(enabled = queueRunning) { queueCancelled = true; queueNotice = "Paused after the current operation" })
                    Text("Cancel", style = Type.Tiny, color = Palette.Danger, modifier = Modifier.clickable { queueCancelled = true; queueNotice = "Cancelled" })
                    Text("Retry failed", style = Type.Tiny, color = Palette.Accent, modifier = Modifier.clickable(enabled = !queueRunning) {
                        queue = queue.map { item -> if (item.operation.status == EditOperation.Status.FAILED) item.copy(operation = item.operation.copy(status = EditOperation.Status.READY, error = null)) else item }
                        queueNotice = "Failed operations requeued"
                    })
                    Text("Retry selected", style = Type.Tiny, color = Palette.Accent, modifier = Modifier.clickable(enabled = !queueRunning) {
                        val id = queue.firstOrNull { it.operation.status == EditOperation.Status.FAILED || it.operation.status == EditOperation.Status.CANCELLED }?.operation?.id
                        if (id != null) {
                            queue = queue.map { item -> if (item.operation.id == id) item.copy(operation = item.operation.copy(status = EditOperation.Status.READY, error = null)) else item }
                            queueNotice = "Requeued $id"
                        }
                    })
                    Text("Clear", style = Type.Tiny, color = Palette.Accent, modifier = Modifier.clickable(enabled = !queueRunning) { queue = emptyList() })
                }
                if (queueNotice.isNotBlank()) Text(queueNotice, style = Type.Tiny)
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

private fun hasYouTubeUrl(text: String): Boolean =
    Regex("""https?://(?:www\.)?(?:youtu\.be|youtube\.com)/""").containsMatchIn(text)

private fun systemPrompt(mode: AiMode, autoApply: Boolean): String = """
    You are an editor AI for ooave. Reply with ONLY a JSON call: {"action":"NAME","arguments":{...}} or {"action":"batch","arguments":{"calls":[...]}}.
    Validated native actions and their schemas are in the request. Never write project JSON or invent visual details.
    ${if (mode == AiMode.SMALL) """
    SMALL MODE: make the quickest correct edit to the attached/selected object. Inspect only what you need. Use concrete ids and absolute seconds. Do not write a long essay. Verify with a read-only action when follow-up work depends on the result.
    """ else """
    LARGE MODE: analyze the requested scope first (analyze_timeline/inspect_footage/inspect_project). Local signals, timecoded hints and vision_model_on_sampled_frames observations are supplied; visual_observations.claim_scope limits what was actually inspected. Describe only visible facts from those observations, otherwise never claim visual or speech understanding.
    Make creative editorial decisions from actual evidence and the user's instruction: choose the strongest moments, remove gaps and pauses, keep visual continuity, vary pacing, and use transitions/effects/animations/text only where they improve the edit. Build an ordered batch; dependencies come first. Respect tracks not named in the request. Do not invent footage, events or copyrighted assets.
    """}
    Attached object in the request is the exact target of "this/it/attached"; use its id and native keys. For video scale keys use set_keyframe_sequence with property "scale" and absolute at_seconds.
    Positive delta_y moves down; offsets are frame fractions. Multi-part requests use one batch of native actions. Read-only findings should be returned as a single read-only call, not mixed with edits that depend on them.
    MCP calls must be read-only and use the listed mcp_tools; they never edit the timeline. For non-trivial techniques call search_editing_knowledge and follow the grounded recipe.
    ${if (autoApply) "Automatic execution is on: the user will not approve individual calls, so be conservative and precise." else "The user approves every proposal before it is applied."}
    LARGE MODE may instead return {"objectives":"...","scope":"...","operations":[{"id":"op-1","description":"...","target":"clip or track id","action":{"action":"NAME","arguments":{}},"depends_on":[],"verification":"..."}],"verification_notes":"..."}; the app turns this into a visible queue. If auto-apply is on and you return a plan, the app builds and executes it automatically; otherwise use Execute all in the queue.
    If an attached YouTube URL cannot be inspected, say so in a clarify question with the question field; never substitute title, thumbnail or comments for video analysis. Offer an attached video file instead.
    Available capabilities:
    ${EditorCapabilityCatalog.promptSummary()}
""".trimIndent()
