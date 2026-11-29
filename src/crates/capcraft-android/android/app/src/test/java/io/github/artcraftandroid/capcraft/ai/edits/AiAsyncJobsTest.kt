package io.github.artcraftandroid.capcraft.ai.edits

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiAsyncJobsTest {
    @Test
    fun parsesTrackingJobs() {
        val objectJob = AiAsyncJobs.requestFrom(JSONObject()
            .put("job", "track_object").put("clip_id", "c1").put("x", 0.25).put("y", 0.75))
        assertTrue(objectJob is AiAsyncJobs.Request.TrackObject)
        assertEquals(0.25, (objectJob as AiAsyncJobs.Request.TrackObject).x, 0.0001)

        val cameraJob = AiAsyncJobs.requestFrom(JSONObject()
            .put("job", "track_camera").put("clip_id", "v1").put("zoom", 1.4))
        assertTrue(cameraJob is AiAsyncJobs.Request.TrackCamera)
        assertEquals(1.4, (cameraJob as AiAsyncJobs.Request.TrackCamera).zoom, 0.0001)
    }

    @Test
    fun rejectsUnknownJobs() {
        assertEquals(null, AiAsyncJobs.requestFrom(JSONObject().put("job", "teleport")))
    }
}
