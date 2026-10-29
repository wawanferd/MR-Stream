package com.mrstream.sync

import com.mrstream.net.RoomState
import kotlin.math.abs

/** What the local player should do to match the room. */
data class Correction(
    /** Jump to this position (ms), or null to keep playing from where we are. */
    val seekTo: Long?,
    val playWhenReady: Boolean,
    /** Playback speed used to quietly catch up small drifts without a visible jump. */
    val speed: Float,
)

object SyncMath {
    /** Drift beyond this is fixed with a seek. */
    const val SEEK_THRESHOLD_MS = 1_000L

    /** Paused players are only moved if they are clearly off. */
    const val PAUSED_TOLERANCE_MS = 250L

    /** Start nudging the speed once drift exceeds this... */
    const val NUDGE_START_MS = 120L

    /** ...and go back to normal speed once it falls below this. */
    const val NUDGE_STOP_MS = 30L

    const val MAX_SPEED_DELTA = 0.08f

    fun targetPosition(state: RoomState, serverNow: Long): Long =
        if (state.playing) state.position + maxOf(0L, serverNow - state.updatedAt) else state.position

    fun correction(state: RoomState, serverNow: Long, localPosition: Long, currentSpeed: Float): Correction {
        val target = targetPosition(state, serverNow)

        if (!state.playing) {
            val seek = if (abs(target - localPosition) > PAUSED_TOLERANCE_MS) target else null
            return Correction(seekTo = seek, playWhenReady = false, speed = 1f)
        }

        // Positive drift: this phone is behind the room.
        val drift = target - localPosition
        if (abs(drift) > SEEK_THRESHOLD_MS) {
            return Correction(seekTo = target, playWhenReady = true, speed = 1f)
        }

        val nudging = currentSpeed != 1f
        val speed = when {
            nudging && abs(drift) < NUDGE_STOP_MS -> 1f
            !nudging && abs(drift) < NUDGE_START_MS -> 1f
            // e.g. 400 ms behind -> 1.08x, closes the gap in ~5 s
            else -> 1f + (drift / 5_000f).coerceIn(-MAX_SPEED_DELTA, MAX_SPEED_DELTA)
        }
        return Correction(seekTo = null, playWhenReady = true, speed = speed)
    }
}
