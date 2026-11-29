package io.github.artcraftandroid.capcraft.ai.edits

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiEditPlannerTest {
    private val text = AiEditPlanner.ClipInfo("c1", "Title", "TARGET ACQUIRED", "text", "t1", 5.0, 3.0, 0.0, 0.4)
    private val video = AiEditPlanner.ClipInfo("c2", "Clip", "", "video", "t1", 8.0, 2.0)
    private val overlay = AiEditPlanner.ClipInfo("c3", "Overlay", "", "image", "t2", 8.0, 1.0)
    private val context = AiEditPlanner.Context(
        clips = listOf(text, video, overlay),
        tracks = listOf(
            AiEditPlanner.TrackInfo("t1", "main", 0),
            AiEditPlanner.TrackInfo("t2", "text", 1),
        ),
        selectedId = "c1",
    )

    @Test
    fun moveLaterUsesNativeClipMove() {
        val result = AiEditPlanner.planMove(context, listOf("this"), null, 5.0, null, null, null)
        assertTrue(result is AiEditPlanner.Result.Edit)
        val edit = (result as AiEditPlanner.Result.Edit).edit as AiEdit.MoveClips
        assertEquals("c1", edit.moves.single().clipId)
        assertEquals(10.0, edit.moves.single().startSeconds, 0.0001)
    }

    @Test
    fun moveBetweenTracksAndMultipleClips() {
        val result = AiEditPlanner.planMove(context, listOf("c3", "c2"), null, null, "above", null, null)
        val edit = (result as AiEditPlanner.Result.Edit).edit as AiEdit.MoveClips
        assertEquals(2, edit.moves.size)
        assertTrue(edit.moves.all { it.trackId == "t1" })
    }

    @Test
    fun multiSelectionMovesTogether() {
        val multi = context.copy(selectedIds = listOf("c1", "c2"))
        val result = AiEditPlanner.planMove(multi, listOf("selected"), null, 2.0, null, null, null)
        val edit = (result as AiEditPlanner.Result.Edit).edit as AiEdit.MoveClips
        assertEquals(listOf("c1", "c2"), edit.moves.map { it.clipId })
        assertEquals(listOf(7.0, 10.0), edit.moves.map { it.startSeconds })
    }

    @Test
    fun attachedObjectTakesPrecedenceForThisAndIt() {
        val attached = context.copy(selectedId = "c1", attachedId = "c2")
        val result = AiEditPlanner.planMove(attached, listOf("this"), 10.0, null, null, null, null)
        val edit = (result as AiEditPlanner.Result.Edit).edit as AiEdit.MoveClips
        assertEquals("c2", edit.moves.single().clipId)
        assertEquals(10.0, edit.moves.single().startSeconds, 0.0001)
        val itResult = AiEditPlanner.planTransform(attached, "it", false, null, null, 1.2, null, null, null, null, null)
        assertEquals("c2", ((itResult as AiEditPlanner.Result.Edit).edit as AiEdit.SetClipTransform).clipId)
    }

    @Test
    fun ambiguousReferenceAsksForClarification() {
        val ambiguous = context.copy(clips = listOf(text, text.copy(id = "c9", name = "TARGET ACQUIRED (copy)")))
        val result = AiEditPlanner.planMove(ambiguous, listOf("TARGET"), null, 1.0, null, null, null)
        assertTrue(result is AiEditPlanner.Result.NeedClarification)
    }

    @Test
    fun moveBeforeAnotherClipUsesItsStart() {
        val result = AiEditPlanner.planMove(context, listOf("c1"), null, null, null, "c2", null)
        val edit = (result as AiEditPlanner.Result.Edit).edit as AiEdit.MoveClips
        assertEquals(5.0, edit.moves.single().startSeconds, 0.0001)
    }

    @Test
    fun higherMovesTextUpAndSmallerCentersIt() {
        val higher = AiEditPlanner.planTransform(context, "this", false, null, null, null, null, null, -0.15, null, null)
        val transform = (higher as AiEditPlanner.Result.Edit).edit as AiEdit.SetClipTransform
        assertEquals(0.25, transform.offsetY!!, 0.0001)
        assertEquals(0.0, transform.offsetX ?: 0.0, 0.0001)

        val smaller = AiEditPlanner.planTransform(context, "this", true, null, null, 0.5, null, null, null, null, null)
        val centered = (smaller as AiEditPlanner.Result.Edit).edit as AiEdit.SetClipTransform
        assertEquals(0.0, centered.offsetX!!, 0.0001)
        assertEquals(0.0, centered.offsetY!!, 0.0001)
        assertEquals(0.5, centered.scale!!, 0.0001)
    }

    @Test
    fun transformsAreClampedToEngineRanges() {
        val result = AiEditPlanner.planTransform(context, "this", false, -99.0, 99.0, 100.0, 999.0, null, null, null, null)
        val transform = (result as AiEditPlanner.Result.Edit).edit as AiEdit.SetClipTransform
        assertEquals(-3.0, transform.offsetX!!, 0.0001)
        assertEquals(3.0, transform.offsetY!!, 0.0001)
        assertEquals(8.0, transform.scale!!, 0.0001)
        assertTrue(transform.rotation!! in -180.0..180.0)
    }
}
