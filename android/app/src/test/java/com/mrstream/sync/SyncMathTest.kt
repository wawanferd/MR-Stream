package com.mrstream.sync

import com.mrstream.net.RoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMathTest {
    private val playingAt85s = RoomState(playing = true, paused = false, position = 85_000, updatedAt = 1_000_000)

    @Test
    fun targetAdvancesWithServerTimeWhilePlaying() {
        assertEquals(87_500, SyncMath.targetPosition(playingAt85s, serverNow = 1_002_500))
    }

    @Test
    fun targetIsFrozenWhilePaused() {
        val paused = playingAt85s.copy(playing = false, paused = true)
        assertEquals(85_000, SyncMath.targetPosition(paused, serverNow = 9_999_999))
    }

    @Test
    fun bigDriftSeeks() {
        val c = SyncMath.correction(playingAt85s, serverNow = 1_000_000, localPosition = 60_000, currentSpeed = 1f)
        assertEquals(85_000L, c.seekTo)
        assertTrue(c.playWhenReady)
        assertEquals(1f, c.speed)
    }

    @Test
    fun smallDriftNudgesSpeed() {
        val behind = SyncMath.correction(playingAt85s, 1_000_000, localPosition = 84_600, currentSpeed = 1f)
        assertNull(behind.seekTo)
        assertTrue(behind.speed > 1f)

        val ahead = SyncMath.correction(playingAt85s, 1_000_000, localPosition = 85_400, currentSpeed = 1f)
        assertTrue(ahead.speed < 1f)
        assertTrue(ahead.speed >= 1f - SyncMath.MAX_SPEED_DELTA)
    }

    @Test
    fun tinyDriftKeepsNormalSpeedWithHysteresis() {
        val c = SyncMath.correction(playingAt85s, 1_000_000, localPosition = 84_920, currentSpeed = 1f)
        assertEquals(1f, c.speed)
        // Already nudging: keep nudging until really close.
        val still = SyncMath.correction(playingAt85s, 1_000_000, localPosition = 84_920, currentSpeed = 1.02f)
        assertTrue(still.speed > 1f)
        val done = SyncMath.correction(playingAt85s, 1_000_000, localPosition = 84_990, currentSpeed = 1.02f)
        assertEquals(1f, done.speed)
    }

    @Test
    fun pausedRoomPausesAndOnlySeeksWhenClearlyOff() {
        val paused = playingAt85s.copy(playing = false, paused = true)
        val close = SyncMath.correction(paused, 1_000_000, localPosition = 85_100, currentSpeed = 1f)
        assertFalse(close.playWhenReady)
        assertNull(close.seekTo)
        val far = SyncMath.correction(paused, 1_000_000, localPosition = 80_000, currentSpeed = 1f)
        assertEquals(85_000L, far.seekTo)
    }

    @Test
    fun clockSyncPrefersFastestRoundTrip() {
        var now = 0L
        val clock = ClockSync { now }
        // Slow sample: 400 ms round trip, server clock 10 s ahead.
        now = 1_400
        clock.onPong(clientSentAt = 1_000, serverTime = 11_200)
        // Fast sample: 20 ms round trip.
        now = 2_020
        clock.onPong(clientSentAt = 2_000, serverTime = 12_010)
        assertEquals(10_000, clock.offsetMs)
        assertEquals(12_020, clock.serverNow())
    }
}
