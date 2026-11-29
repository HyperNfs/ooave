package io.github.artcraftandroid.capcraft.ai.knowledge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 5 evaluation: realistic requests must retrieve usable workflows, not just bare actions. */
class AiEditingIntelligenceTest {
    @Test
    fun benchmarkRequestsRetrieveRelevantRecipes() {
        val cases = mapOf(
            "make a smooth cinematic zoom on this clip" to "recipe-cinematic-zoom",
            "animated title with entrance and exit" to "recipe-animated-text",
            "camera shake when he lands with motion blur" to "recipe-camera-shake",
            "flash on every beat of the music" to "recipe-beat-flashes",
            "professional transition between these clips" to "recipe-transitions",
            "animated picture in picture overlay" to "recipe-animated-overlay",
            "move several clips to another track and clean up gaps" to "recipe-multitrack",
            "color grade this gameplay with a subtle look" to "recipe-color-grade",
            "duck the music under the commentary" to "recipe-audio-mix",
            "mask and track the highlighted overlay" to "recipe-mask-tracking",
        )
        cases.forEach { (request, recipeId) ->
            val found = AiKnowledge.search(request, 5)
            assertTrue("No $recipeId for: $request", found.contains(recipeId))
            assertTrue("Recipe has no steps for $recipeId", found.contains("Steps:"))
            assertTrue("Recipe has verification for $recipeId", found.contains("Verify:"))
        }
    }

    @Test
    fun simpleAndClarificationRequestsAreRecognisedBySearch() {
        assertTrue(AiKnowledge.search("add text at 5 seconds", 5).contains("timeline"))
        assertTrue(AiKnowledge.search("which title do you mean", 5).contains("Timeline references"))
    }

    @Test
    fun recipesStayGroundedInCapabilityNames() {
        val body = AiKnowledge.topics() + (1..10).joinToString("") { i ->
            AiKnowledge.article(listOf(
                "recipe-cinematic-zoom", "recipe-animated-text", "recipe-camera-shake", "recipe-beat-flashes",
                "recipe-transitions", "recipe-animated-overlay", "recipe-multitrack", "recipe-color-grade",
                "recipe-audio-mix", "recipe-mask-tracking")[i - 1])
        }
        assertTrue(body.contains("set_keyframe_sequence"))
        assertTrue(body.contains("list_animations"))
        assertTrue(body.contains("detect_beats"))
        assertTrue(body.contains("duck_volume"))
        assertTrue(body.contains("set_mask"))
        assertEquals(18, AiKnowledge.topics().lines().size)
    }

    @Test
    fun graphCapableClipKindsAreDocumented() {
        val body = AiKnowledge.article("keyframe-sequences")
        assertTrue(body.contains("text"))
        assertTrue(body.contains("shape"))
        assertTrue(body.contains("Graph"))
    }
}
