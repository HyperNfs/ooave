package io.github.artcraftandroid.capcraft.ui.editor

/** Cache keys for thumbnail/waveform work. Project identity belongs in waveform keys. */
object ThumbsCacheKeys {
    fun wave(path: String, project: String, fromUs: Long, toUs: Long, buckets: Int): String =
        "w|$path|$project|$fromUs|$toUs|$buckets"
}
