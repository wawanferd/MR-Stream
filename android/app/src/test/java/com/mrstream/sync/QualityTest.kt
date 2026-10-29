package com.mrstream.sync

import com.mrstream.net.Quality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityTest {
    @Test
    fun threeStallsWithinTwoMinutesSuggestLowerQuality() {
        val tracker = RebufferTracker()
        assertFalse(tracker.onStall(10_000))
        assertFalse(tracker.onStall(40_000))
        assertTrue(tracker.onStall(70_000))
    }

    @Test
    fun oldStallsExpire() {
        val tracker = RebufferTracker()
        tracker.onStall(0)
        tracker.onStall(10_000)
        assertFalse(tracker.onStall(200_000))
    }

    @Test
    fun bufferingAfterSeekIsIgnored() {
        val tracker = RebufferTracker()
        tracker.onStall(1_000)
        tracker.onStall(2_000)
        tracker.expectBuffering(5_000)
        assertFalse(tracker.onStall(6_000))
        assertTrue(tracker.onStall(9_000))
    }

    @Test
    fun lowerQualitySkipsMissingOnes() {
        val all = Quality.ALL
        assertEquals("1080p", Quality.lower("original", all))
        assertEquals("480p", Quality.lower("720p", all))
        assertNull(Quality.lower("480p", all))
        // An R2 movie with only a 480p copy uploaded.
        assertEquals("480p", Quality.lower("original", listOf("original", "480p")))
        assertNull(Quality.lower("original", listOf("original")))
    }
}
