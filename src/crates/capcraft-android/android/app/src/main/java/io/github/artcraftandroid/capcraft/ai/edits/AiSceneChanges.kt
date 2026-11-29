package io.github.artcraftandroid.capcraft.ai.edits

import kotlin.math.abs

/** Pure pixel-difference helpers for local scene-change hints. No visual content leaves the device. */
object AiSceneChanges {
    /** Mean absolute RGB difference between consecutive equal-sized RGBA frames. */
    fun scores(rgba: ByteArray, frameWidth: Int, frameHeight: Int, frameCount: Int): FloatArray {
        if (frameWidth <= 0 || frameHeight <= 0 || frameCount < 2) return FloatArray(0)
        val stride = frameWidth * 4
        val frameBytes = stride * frameHeight
        if (rgba.size < frameBytes * frameCount) return FloatArray(0)
        val out = FloatArray(frameCount - 1)
        for (frame in 1 until frameCount) {
            var sum = 0L
            var samples = 0
            var y = 0
            while (y < frameHeight) {
                var x = 0
                while (x < frameWidth) {
                    val b = (y * stride) + (x * 4)
                    val c = ((frame - 1) * frameBytes) + b
                    val d = (frame * frameBytes) + b
                    if (d + 2 < rgba.size) {
                        sum += abs((rgba[c].toInt() and 0xff) - (rgba[d].toInt() and 0xff)).toLong()
                        sum += abs((rgba[c + 1].toInt() and 0xff) - (rgba[d + 1].toInt() and 0xff)).toLong()
                        sum += abs((rgba[c + 2].toInt() and 0xff) - (rgba[d + 2].toInt() and 0xff)).toLong()
                        samples += 3
                    }
                    x += 4
                }
                y += 4
            }
            out[frame - 1] = if (samples == 0) 0f else sum.toFloat() / samples
        }
        return out
    }

    /** Indices (1-based frame numbers) of unusually large changes; threshold adapts to the median. */
    fun candidates(scores: FloatArray, floor: Float = 18f): List<Int> {
        if (scores.isEmpty()) return emptyList()
        val median = scores.sorted()[scores.size / 2]
        val threshold = maxOf(floor, median)
        val out = ArrayList<Int>()
        for (i in scores.indices) if (scores[i] >= threshold) out.add(i + 1)
        return out
    }
}
