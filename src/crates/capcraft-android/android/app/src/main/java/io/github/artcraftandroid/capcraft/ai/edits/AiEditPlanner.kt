package io.github.artcraftandroid.capcraft.ai.edits

/** Pure planning/validation for AI edits. No Android, JSON or editor classes. */
object AiEditPlanner {
    data class ClipInfo(
        val id: String,
        val name: String,
        val text: String,
        val kind: String,
        val trackId: String,
        val startSeconds: Double,
        val durationSeconds: Double,
        val offsetX: Double = 0.0,
        val offsetY: Double = 0.0,
        val scale: Double = 1.0,
        val rotation: Double = 0.0,
    )

    data class TrackInfo(val id: String, val kind: String, val index: Int)

    data class Context(
        val clips: List<ClipInfo>,
        val tracks: List<TrackInfo>,
        val selectedId: String? = null,
        val selectedIds: List<String> = emptyList(),
        /** The object explicitly attached to the AI panel, if any. */
        val attachedId: String? = null,
    )

    sealed interface Result {
        data class Edit(val edit: AiEdit) : Result
        data class NeedClarification(val question: String) : Result
    }

    fun select(context: Context, reference: String?): Selection {
        val ref = reference?.trim().orEmpty()
        val attached = ref.isEmpty() || ref.equals("this", true) || ref.equals("it", true) ||
            ref.equals("attached", true) || ref.equals("attached object", true)
        if (attached || ref.equals("selected", true)) {
            val id = if (attached) (context.attachedId ?: context.selectedId) else context.selectedId
                ?: return Selection.NeedClarification("Select a clip first, or name the clip you mean.")
            return context.clips.firstOrNull { it.id == id }
                ?.let { Selection.Found(it) }
                ?: Selection.NeedClarification("The selected clip is no longer on the timeline.")
        }
        context.clips.firstOrNull { it.id.equals(ref, true) }?.let { return Selection.Found(it) }
        val matches = context.clips.filter {
            it.name.equals(ref, true) || it.text.equals(ref, true) ||
                it.name.contains(ref, true) || it.text.contains(ref, true)
        }.distinctBy { it.id }
        return when (matches.size) {
            1 -> Selection.Found(matches.first())
            0 -> Selection.NeedClarification("I could not find a clip called “$ref”.")
            else -> Selection.NeedClarification(
                "Several clips match “$ref”: ${matches.joinToString(", ") { it.label() }}. Which one?",
            )
        }
    }

    fun planMove(
        context: Context,
        references: List<String>,
        startSeconds: Double?,
        deltaSeconds: Double?,
        trackReference: String?,
        beforeReference: String?,
        afterReference: String?,
    ): Result {
        val chosen = mutableListOf<ClipInfo>()
        val expanded = references.flatMap { reference ->
            if (reference.trim().lowercase() in setOf("selected", "selection", "chosen")) {
                context.selectedIds.ifEmpty { listOfNotNull(context.selectedId) }
            } else listOf(reference)
        }
        for (reference in expanded) {
            when (val selection = select(context, reference)) {
                is Selection.Found -> chosen.add(selection.clip)
                is Selection.NeedClarification -> return Result.NeedClarification(selection.question)
            }
        }
        val clips = chosen.distinctBy { it.id }.ifEmpty { return Result.NeedClarification("No clips to move.") }
        if (!deltaSeconds.isFiniteOrNull() && !startSeconds.isFiniteOrNull() &&
            trackReference.isNullOrBlank() && beforeReference.isNullOrBlank() && afterReference.isNullOrBlank()
        ) return Result.NeedClarification("Say where to move the clip: time, direction, track or before/after another clip.")

        var starts = clips.associate { it.id to it.startSeconds }
        val delta = deltaSeconds?.takeIf { it.isFinite() }
        if (delta != null) starts = starts.mapValues { (_, value) -> (value + delta).coerceAtLeast(0.0) }

        startSeconds?.takeIf { it.isFinite() }?.let { requested ->
            val earliest = clips.minOf { it.startSeconds }
            starts = starts.mapValues { (id, _) ->
                val clip = clips.first { it.id == id }
                (requested + clip.startSeconds - earliest).coerceAtLeast(0.0)
            }
        }

        beforeReference?.let { reference ->
            val target = resolveOne(context, reference) ?: return Result.NeedClarification("I could not find the clip to move before.")
            starts = starts.mapValues { (id, _) ->
                val clip = clips.first { it.id == id }
                (target.startSeconds - clip.durationSeconds).coerceAtLeast(0.0)
            }
        }
        afterReference?.let { reference ->
            val target = resolveOne(context, reference) ?: return Result.NeedClarification("I could not find the clip to move after.")
            starts = starts.mapValues { (id, _) ->
                val clip = clips.first { it.id == id }
                target.startSeconds + target.durationSeconds
            }
        }

        var trackId: String? = null
        if (!trackReference.isNullOrBlank()) {
            trackId = resolveTrack(context, clips.first(), trackReference)
                ?: return Result.NeedClarification("I could not find the “$trackReference” track.")
        }

        val moves = clips.map { clip ->
            AiEdit.ClipMove(
                clipId = clip.id,
                startSeconds = starts.getValue(clip.id),
                trackId = trackId,
            )
        }
        return Result.Edit(AiEdit.MoveClips(moves))
    }

    fun planTransform(
        context: Context,
        reference: String?,
        center: Boolean,
        offsetX: Double?,
        offsetY: Double?,
        scale: Double?,
        rotation: Double?,
        deltaX: Double?,
        deltaY: Double?,
        deltaScale: Double?,
        deltaRotation: Double?,
    ): Result {
        val clip = when (val selection = select(context, reference)) {
            is Selection.Found -> selection.clip
            is Selection.NeedClarification -> return Result.NeedClarification(selection.question)
        }
        var x = offsetX?.takeIf { it.isFinite() }
        var y = offsetY?.takeIf { it.isFinite() }
        var s = scale?.takeIf { it.isFinite() }
        var r = rotation?.takeIf { it.isFinite() }
        if (center) { x = 0.0; y = 0.0 }
        deltaX?.takeIf { it.isFinite() }?.let { x = (x ?: clip.offsetX) + it }
        deltaY?.takeIf { it.isFinite() }?.let { y = (y ?: clip.offsetY) + it }
        deltaScale?.takeIf { it.isFinite() }?.let { s = (s ?: clip.scale) + it }
        deltaRotation?.takeIf { it.isFinite() }?.let { r = (r ?: clip.rotation) + it }
        if (x == null && y == null && s == null && r == null) {
            return Result.NeedClarification("Say how to position it: left/right, higher/lower, centre, scale or rotation.")
        }
        return Result.Edit(
            AiEdit.SetClipTransform(
                clipId = clip.id,
                offsetX = x?.coerceIn(-3.0, 3.0),
                offsetY = y?.coerceIn(-3.0, 3.0),
                scale = s?.coerceIn(0.05, 8.0),
                rotation = r?.let { ((it + 180.0) % 360.0 + 360.0) % 360.0 - 180.0 },
            ),
        )
    }

    internal fun resolveOne(context: Context, reference: String): ClipInfo? =
        (select(context, reference) as? Selection.Found)?.clip

    private fun resolveTrack(context: Context, clip: ClipInfo, reference: String): String? {
        val ref = reference.trim()
        val currentIndex = context.tracks.firstOrNull { it.id == clip.trackId }?.index ?: return null
        when (ref.lowercase()) {
            "above" -> return context.tracks.firstOrNull { it.index == currentIndex - 1 }?.id
            "below" -> return context.tracks.firstOrNull { it.index == currentIndex + 1 }?.id
            "current", "same" -> return clip.trackId
        }
        context.tracks.firstOrNull { it.id.equals(ref, true) }?.let { return it.id }
        return context.tracks.firstOrNull { it.kind.contains(ref, true) }?.id
    }

    private fun Double?.isFiniteOrNull(): Boolean = this != null && isFinite()

    internal fun ClipInfo.label(): String = id + if (name.isBlank()) "" else " ($name)"

    sealed interface Selection {
        data class Found(val clip: ClipInfo) : Selection
        data class NeedClarification(val question: String) : Selection
    }
}

sealed interface AiEdit {
    data class AddText(val text: String, val atSeconds: Double, val durationSeconds: Double) : AiEdit
    data class MoveClips(val moves: List<ClipMove>) : AiEdit
    data class ClipMove(val clipId: String, val startSeconds: Double, val trackId: String? = null)
    data class SetClipTransform(
        val clipId: String,
        val offsetX: Double? = null,
        val offsetY: Double? = null,
        val scale: Double? = null,
        val rotation: Double? = null,
    ) : AiEdit
    data class Clarification(val question: String) : AiEdit

    fun describe(): String = when (this) {
        is AddText -> "Add text “$text” at ${format(atSeconds)}s for ${format(durationSeconds)}s."
        is MoveClips -> if (moves.size == 1) {
            val move = moves.first()
            "Move ${move.clipId} to ${format(move.startSeconds)}s${move.trackId?.let { " on $it" } ?: ""}."
        } else "Move ${moves.size} clips as one edit."
        is SetClipTransform -> "Reposition $clipId" +
            listOfNotNull(
                offsetX?.let { " x=$it" }, offsetY?.let { " y=$it" },
                scale?.let { " scale=$it" }, rotation?.let { " rotation=$it" },
            ).joinToString("") + "."
        is Clarification -> question
    }

    private fun format(value: Double): String = String.format(java.util.Locale.US, "%.1f", value)
}
