package com.luxtube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchHistoryTest {
    private fun video(id: String) = Watched(id, "title $id", "channel", 0)

    @Test
    fun rewatchingMovesToTheTopWithoutDuplicating() {
        val items = WatchHistory.merge(listOf(video("a"), video("b")), video("b"))
        assertEquals(listOf("b", "a"), items.map { it.id })
    }

    @Test
    fun keepsOnlyTheNewest() {
        var items = emptyList<Watched>()
        repeat(WatchHistory.LIMIT + 5) { items = WatchHistory.merge(items, video("v$it")) }
        assertEquals(WatchHistory.LIMIT, items.size)
        assertEquals("v${WatchHistory.LIMIT + 4}", items.first().id)
    }

    @Test
    fun onlyPartlyWatchedVideosCanBeContinued() {
        assertTrue(video("a").copy(positionSec = 60, durationSec = 600).unfinished)
        assertFalse(video("a").copy(positionSec = 5, durationSec = 600).unfinished)
        assertFalse(video("a").copy(positionSec = 590, durationSec = 600).unfinished)
        assertFalse(video("a").copy(positionSec = 60, durationSec = 0).unfinished)
    }

    @Test
    fun reopeningKeepsTheOldPlaceUntilPlaybackGetsGoing() {
        assertEquals(300L, WatchHistory.position(300, 2))
        assertEquals(20L, WatchHistory.position(300, 20))
    }
}
