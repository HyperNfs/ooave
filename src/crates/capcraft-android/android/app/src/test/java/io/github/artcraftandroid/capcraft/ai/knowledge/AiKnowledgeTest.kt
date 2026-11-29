package io.github.artcraftandroid.capcraft.ai.knowledge

import org.junit.Assert.assertTrue
import org.junit.Test

class AiKnowledgeTest {
    @Test
    fun searchReturnsRelevantArticle() {
        val found = AiKnowledge.search("bounce entrance animation")
        assertTrue(found.contains("Native animation presets"))
        assertTrue(found.contains("list_animations"))
    }

    @Test
    fun articleById() {
        assertTrue(AiKnowledge.article("effects").contains("list_effect_packages"))
        assertTrue(AiKnowledge.article("missing").contains("No knowledge article"))
    }
}
