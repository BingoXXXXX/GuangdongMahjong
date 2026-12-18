package com.bingoxxxxx.gdmahjong.game

import org.junit.Assert.*
import org.junit.Test

class WinCheckerTest {

    private fun w(vararg t: Int) = t.toList()

    @Test
    fun `standard hand four chows one pair`() {
        // 123万 456万 789万 123条 55条
        val hand = w(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 13)
        assertNotNull(WinChecker.check(hand))
    }

    @Test
    fun `all pungs`() {
        // 111万 222万 333条 444筒 东东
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
        // 123万 456万(红中补5万) 789万 222条 东东
        val hand = w(0, 1, 2, 3, 31, 5, 6, 7, 8, 11, 11, 11, 27, 27)
        assertNotNull(WinChecker.check(hand))
    }

    @Test
    fun `joker completes pair`() {
        // 123万 456万 789万 111条 5筒[中]补对子
        val hand = w(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 9, 9, 22, 31)
        assertNotNull(WinChecker.check(hand))
    }

    @Test
    fun `not winning hand`() {
        val hand = w(0, 0, 1, 1, 2, 2, 9, 9, 10, 10, 18, 18, 27, 28)
        // 六个对子 + 两个不同字牌 => 不成七对也不成标准型
        assertNull(WinChecker.check(hand))
    }

    @Test
    fun `waiting tiles detection`() {
        // 123万 456万 789万 123条 + 东(单张) => 听东
        val hand = w(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 27)
        val waits = WinChecker.waitingTiles(hand)
        assertTrue(waits.contains(27))
    }

    @Test
    fun `game engine deals correct counts`() {
        val e = GameEngine()
        e.startRound(dealerId = 0)
        assertEquals(14, e.players[0].hand.size)
        assertEquals(13, e.players[1].hand.size)
        assertEquals(136 - 13 * 4 - 1, e.wall.size)
    }
}
