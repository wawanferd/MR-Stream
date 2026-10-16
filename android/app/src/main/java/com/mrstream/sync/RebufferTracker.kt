package com.mrstream.sync

/**
 * Notices when playback keeps stalling (the connection is too slow for the chosen
 * quality) so the app can suggest a lower one. Buffering we caused ourselves, right
 * after loading or seeking, does not count.
 */
class RebufferTracker(
    private val windowMs: Long = 120_000,
    private val threshold: Int = 3,
    private val graceMs: Long = 3_000,
) {
    private val stalls = ArrayDeque<Long>()
    private var quietUntil = 0L

    /** Call before a load or seek: the buffering that follows is expected. */
    fun expectBuffering(now: Long) {
        quietUntil = now + graceMs
    }

    fun reset() {
        stalls.clear()
        quietUntil = 0
    }

    /** Records a stall during playback; true once there were [threshold] within [windowMs]. */
    fun onStall(now: Long): Boolean {
        if (now < quietUntil) return false
        stalls.addLast(now)
        while (now - stalls.first() > windowMs) stalls.removeFirst()
        return stalls.size >= threshold
    }
}
