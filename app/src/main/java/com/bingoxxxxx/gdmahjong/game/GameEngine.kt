package com.bingoxxxxx.gdmahjong.game

import kotlin.random.Random

/**
 * 广东红中麻将 · 单局游戏引擎（纯逻辑，可单测）
 * 规则：可碰、可杠，不可吃；红中癞子；荒庄重开。
 * 简化：碰/杠使用真实同牌（癞子不参与碰杠，但可参与胡牌补面子）。
 */
class GameEngine(private val random: Random = Random.Default) {
    enum class Phase { IDLE, DRAW, DISCARD, CLAIM, OVER }

    val players = List(4) { id ->
        Player(id, when (id) { 0 -> "你"; 1 -> "阿强"; 2 -> "阿珍"; else -> "阿明" }, id == 0)
    }
    var wall: MutableList<Int> = ArrayList()
    var dealer = 0
    var current = 0
    var phase = Phase.IDLE
    var lastTile = -1
    var lastFrom = -1
    /** 刚摸到还没打出的牌（用于自摸/杠判定），-1 表示无 */
    var pendingDraw = -1

    fun startRound(dealerId: Int = dealer) {
        dealer = dealerId
        wall = Tiles.buildWall(random)
        for (p in players) { p.hand.clear(); p.melds.clear(); p.discards.clear() }
        repeat(13) { for (p in players) p.hand.add(wall.removeAt(wall.lastIndex)) }
        // 庄家多摸一张
        players[dealer].hand.add(wall.removeAt(wall.lastIndex))
        current = dealer
        pendingDraw = players[dealer].hand.last()
        phase = Phase.DISCARD
        sortHand(dealer)
    }

    fun sortHand(pid: Int) { players[pid].hand.sort() }

    fun handCount(pid: Int) = players[pid].hand.size

    fun isWallEmpty() = wall.isEmpty()

    /** 当前玩家摸牌（非庄家回合开始） */
    fun draw(pid: Int): Int? {
        if (wall.isEmpty()) return null
        val t = wall.removeAt(wall.lastIndex)
        players[pid].hand.add(t)
        pendingDraw = t
        sortHand(pid)
        phase = Phase.DISCARD
        current = pid
        return t
    }

    /** 摸牌后的补杠判定：手里有 3 张同牌（来自之前碰的刻子不在此列） */
    fun concealedKongOptions(pid: Int): List<Int> {
        val c = players[pid].hand.groupingBy { it }.eachCount()
        return c.filter { (t, n) -> n == 4 && t != Tiles.JOKER }.keys.toList()
    }

    fun addedKongOptions(pid: Int): List<Pair<Int, Meld>> {
        val res = ArrayList<Pair<Int, Meld>>()
        for (m in players[pid].melds) {
            if (m.type == Meld.Type.PUNG && !m.isKong) {
                if (players[pid].hand.count { it == m.tile } >= 1) res.add(m.tile to m)
            }
        }
        return res
    }

    fun selfWinOptions(pid: Int): WinResult? {
        if (players[pid].hand.size != 14) return null
        val afterKong = false
        val last = wall.isEmpty()
        return WinChecker.check(players[pid].hand, WinContext(
            selfDraw = true,
            concealed = players[pid].melds.all { it.isKong && it.fromPlayer == -1 },
            afterKong = afterKong,
            lastTile = last,
            isDealer = players[pid].isDealer
        ))
    }

    /** 打出一张牌，返回哪些玩家可响应（胡/碰/杠） */
    fun discard(pid: Int, tile: Int): Map<Int, List<ClaimOption>> {
        val hand = players[pid].hand
        val idx = hand.indexOf(tile)
        if (idx < 0) return emptyMap()
        hand.removeAt(idx)
        players[pid].discards.add(tile)
        lastTile = tile
        lastFrom = pid
        pendingDraw = -1
        phase = Phase.CLAIM

        val responses = HashMap<Int, List<ClaimOption>>()
        for (p in players) {
            if (p.id == pid) continue
            responses[p.id] = claimOptions(p.id, tile, pid)
        }
        return responses
    }

    /** 某玩家对打出牌 tile 的响应选项 */
    fun claimOptions(pid: Int, tile: Int, from: Int): List<ClaimOption> {
        val hand = players[pid].hand
        val opts = ArrayList<ClaimOption>()

        // 胡（点炮）
        val probe = ArrayList(hand).apply { add(tile) }
        if (probe.size == 14) {
            val win = WinChecker.check(probe, WinContext(
                selfDraw = false,
                concealed = players[pid].melds.all { it.isKong && it.fromPlayer == -1 },
                lastTile = wall.isEmpty(),
                isDealer = players[pid].isDealer
            ))
            if (win != null) opts.add(ClaimOption(ClaimOption.Type.WIN, tile))
        }
        // 碰
        if (hand.count { it == tile } >= 2 && tile != Tiles.JOKER) {
            opts.add(ClaimOption(ClaimOption.Type.PONG, tile, listOf(tile, tile)))
        }
        // 明杠
        if (hand.count { it == tile } >= 3 && tile != Tiles.JOKER) {
            opts.add(ClaimOption(ClaimOption.Type.KONG, tile, listOf(tile, tile, tile)))
        }
        return opts
    }

    fun applyPong(pid: Int, tile: Int, from: Int) {
        val hand = players[pid].hand
        repeat(2) { hand.remove(tile) }
        players[pid].melds.add(Meld.pung(tile, 0, from))
        current = pid
        phase = Phase.DISCARD
        pendingDraw = -1
    }

    fun applyKong(pid: Int, tile: Int, from: Int, concealed: Boolean) {
        val hand = players[pid].hand
        val n = if (concealed) 3 else 3
        repeat(n) { hand.remove(tile) }
        players[pid].melds.add(Meld.kong(tile, 0, from, concealed))
        current = pid
        phase = Phase.DISCARD
        // 杠后补一张
        if (wall.isNotEmpty()) {
            val t = wall.removeAt(wall.lastIndex)
            hand.add(t)
            pendingDraw = t
            sortHand(pid)
        }
    }

    fun applyConcealedKong(pid: Int, tile: Int) {
        repeat(3) { players[pid].hand.remove(tile) }
        players[pid].melds.add(Meld.kong(tile, 0, -1, true))
        current = pid
        phase = Phase.DISCARD
        if (wall.isNotEmpty()) {
            val t = wall.removeAt(wall.lastIndex)
            players[pid].hand.add(t); pendingDraw = t; sortHand(pid)
        }
    }

    /** 胡牌结算：winner 赢，若为点炮则 loser 单独付，自摸三家各付 */
    fun settle(winner: Int, result: WinResult, loser: Int = -1): List<Pair<Int, Int>> {
        val delta = IntArray(4)
        val unit = result.totalFan * 2
        if (result.context.selfDraw) {
            for (p in players) if (p.id != winner) { delta[p.id] -= unit; delta[winner] += unit }
        } else {
            delta[loser] -= unit * 2
            delta[winner] += unit * 2
        }
        for (p in players) p.score += delta[p.id]
        phase = Phase.OVER
        return players.map { it.id to delta[it.id] }
    }

    fun nextDealer(): Int = (dealer + 1) % 4
}
