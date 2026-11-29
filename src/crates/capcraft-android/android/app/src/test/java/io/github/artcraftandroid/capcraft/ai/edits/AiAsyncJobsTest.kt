package io.github.artcraftandroid.capcraft.ai.edits

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiAsyncJobsTest {
    @Test
    fun parsesSpeechRequests() {
        val captions = AiAsyncJobs.requestFrom(JSONObject()
            .put("job", "auto_captions").put("model_id", "base").put("replace", true))
        assertEquals(AiAsyncJobs.Request.AutoCaptions("base", true), captions)

        val speak = AiAsyncJobs.requestFrom(JSONObject()
            .put("job", "speak_text").put("text", "hello").put("at_seconds", 1.5)
            .put("model_id", "kokoro").put("voice", 2))
        assertEquals(AiAsyncJobs.Request.SpeakText("hello", 1_500_000L, "kokoro", 2), speak)
    }

    @Test
    fun rejectsUnknownJob() {
        assertNull(AiAsyncJobs.requestFrom(JSONObject().put("job", "explode")))
    }
}
