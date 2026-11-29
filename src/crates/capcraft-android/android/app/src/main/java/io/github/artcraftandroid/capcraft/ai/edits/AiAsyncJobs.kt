package io.github.artcraftandroid.capcraft.ai.edits

import io.github.artcraftandroid.capcraft.core.SpeechListener
import io.github.artcraftandroid.capcraft.core.TimelineView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Long-running native speech jobs requested through AI. The caller owns the VM/scope callbacks. */
object AiAsyncJobs {
    sealed interface Request {
        data class AutoCaptions(val modelId: String, val replace: Boolean) : Request
        data class AutoLyrics(val modelId: String, val replace: Boolean) : Request
        data class SpeakText(val text: String, val atUs: Long, val modelId: String, val voice: Int) : Request
        data class TextToSpeech(val clipId: String, val modelId: String, val voice: Int) : Request
        data class IsolateVoice(val clipId: String, val on: Boolean) : Request
    }

    fun requestFrom(args: org.json.JSONObject): Request? = when (args.optString("job").lowercase()) {
        "auto_captions" -> Request.AutoCaptions(args.optString("model_id"), args.optBoolean("replace"))
        "auto_lyrics" -> Request.AutoLyrics(args.optString("model_id"), args.optBoolean("replace"))
        "speak_text" -> Request.SpeakText(args.optString("text"),
            (args.optDouble("at_seconds", 0.0) * 1_000_000.0).toLong(), args.optString("model_id"), args.optInt("voice", 0))
        "text_to_speech" -> Request.TextToSpeech(args.optString("clip_id"), args.optString("model_id"), args.optInt("voice", 0))
        "isolate_voice" -> Request.IsolateVoice(args.optString("clip_id"), args.optBoolean("on", true))
        else -> null
    }

    fun submit(
        scope: kotlinx.coroutines.CoroutineScope,
        session: io.github.artcraftandroid.capcraft.core.MobileSession,
        request: Request,
        onDone: (TimelineView?) -> Unit,
        onFailed: (String) -> Unit,
    ) {
        val listener = object : SpeechListener {
            override fun onProgress(fraction: Float, stage: String) = Unit
            override fun onDone(result: TimelineView?) {
                scope.launch(Dispatchers.Main) { onDone(result) }
            }
            override fun onFailed(message: String) {
                scope.launch(Dispatchers.Main) { onFailed(message) }
            }
        }
        scope.launch(Dispatchers.IO) {
            val outcome = runCatching {
                when (request) {
                    is Request.AutoCaptions -> session.autoCaptions(request.modelId, request.replace, listener)
                    is Request.AutoLyrics -> session.autoLyrics(request.modelId, request.replace, listener)
                    is Request.SpeakText -> session.speakText(request.text, request.atUs, request.modelId, request.voice, listener)
                    is Request.TextToSpeech -> session.textToSpeech(request.clipId, request.modelId, request.voice, listener)
                    is Request.IsolateVoice -> session.isolateVoice(request.clipId, request.on, listener)
                }
            }
            if (outcome.isFailure) {
                withContext(Dispatchers.Main) {
                    onFailed(outcome.exceptionOrNull()?.message ?: "Speech job failed")
                }
            }
        }
    }
}
