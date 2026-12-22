package com.bingoxxxxx.gdmahjong.game
import org.junit.Assert.*
import org.junit.Test
class WinCheckerTest {
    private fun w(vararg t: Int) = t.toList()
    @Test
    fun `standard hand four chows one pair`() {
        val hand = w(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 13)
        assertNotNull(WinChecker.check(hand))
    }
    @Test
    fun `all pungs`() {
        val hand = w(0, 0, 0, 1, 1, 1, 12, 12, 12, 21, 21, 21, 27, 27)
        val r = WinChecker.check(hand)
        assertNotNull(r)
        assertTrue(r!!.fans.any { it.name == WinChecker.FAN_PUNG })
    }
    @Test
    fun `seven pairs`() {
        val hand = w(0, 0, 1, 1, 4, 4, 9, 9, 11, 11, 18, 18, 27, 27)
        val r = WinChecker.check(hand)
        assertNotNull(r)
        assertTrue(r!!.isSevenPairs)
    }
    @Test
    fun `joker completes sequence`() {
        val hand = w(0, 1, 2, 3, 31, 5, 6, 7, 8, 11, 11, 11, 27, 27)
        assertNotNull(WinChecker.check(hand))
    }
    @Test
    fun `joker completes pair`() {
        val hand = w(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 9, 9, 22, 31)
        assertNotNull(WinChecker.check(hand))
    }
    @Test
    fun `not winning hand`() {
        val hand = w(0, 0, 1, 1, 2, 2, 9, 9, 10, 10, 18, 18, 27, 28)
        assertNull(WinChecker.check(hand))
    }
    @Test
    fun `waiting tiles detection`() {
        val hand = w(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 27)
        val waits = WinChecker.waitingTiles(hand)
        assertTrue(waits.contains(27))
    }
    @Test
    fun `four jokers split across melds and pair`() {
        val hand = w(13, 14, 31, 20, 31, 22, 31, 24, 31, 0, 1, 2, 17, 17)
        val r = WinChecker.check(hand)
        assertNotNull(r)
        assertEquals(4, hand.count { it == 31 })
    }
    @Test
    fun `win with one exposed meld uses 11 tile hand`() {
        val hand = w(0, 1, 2, 10, 11, 12, 20, 21, 22, 30, 31)
        assertNotNull(WinChecker.check(hand, WinContext(selfDraw = true), melds = 1))
        assertNull(WinChecker.check(hand, WinContext(selfDraw = true)))
    }
    @Test
    fun `win with two exposed melds uses 8 tile hand`() {
        val hand = w(0, 1, 2, 3, 4, 5, 10, 10)
        assertNotNull(WinChecker.check(hand, WinContext(selfDraw = true), melds = 2))
    }
    @Test
    fun `game engine deals correct counts`() {
        val e = GameEngine()
        e.startRound(dealerId = 0)
        assertEquals(14, e.players[0].hand.size)
        assertEquals(13, e.players[1].hand.size)
        assertEquals(136 - 13 * 4 - 1 - 6, e.wall.size)
    }
}
