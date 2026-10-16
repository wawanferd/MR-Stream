package com.mrstream.sync

/**
 * Estimates the offset between this phone's monotonic clock and the server clock,
 * NTP style: for each ping, assume the server stamped its time halfway through
 * the round trip, and trust the sample with the shortest round trip most.
 */
class ClockSync(private val localClock: () -> Long) {
    private data class Sample(val rtt: Long, val offset: Long)

    private val samples = ArrayDeque<Sample>()

    @Volatile
    var offsetMs: Long = 0
        private set

    @Volatile
    var isSynced: Boolean = false
        private set

    @Volatile
    var roundTripMs: Long = 0
        private set

    fun localNow(): Long = localClock()

    fun serverNow(): Long = localClock() + offsetMs

    @Synchronized
    fun onPong(clientSentAt: Long, serverTime: Long, receivedAt: Long = localClock()) {
        val rtt = receivedAt - clientSentAt
        if (rtt < 0) return
        samples.addLast(Sample(rtt, serverTime - (clientSentAt + rtt / 2)))
        while (samples.size > MAX_SAMPLES) samples.removeFirst()
        val best = samples.minBy { it.rtt }
        offsetMs = best.offset
        roundTripMs = best.rtt
        isSynced = true
    }

    @Synchronized
    fun reset() {
        samples.clear()
        isSynced = false
    }

    private companion object {
        const val MAX_SAMPLES = 12
    }
}
