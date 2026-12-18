package com.bingoxxxxx.gdmahjong.game

import kotlin.math.min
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
    /** 上一张牌是否为杠后补摸（杠上开花判定用） */
    var lastKongDraw = false
    /** 最近一次明杠的放杠者（包杠判定：放杠→杠上开花，放杠者包三家），-1 表示无 */
    var lastKongFrom = -1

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
        // 不自动排序，保留玩家摸牌顺序，可手动拖动理牌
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
        lastKongDraw = false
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
        val last = wall.isEmpty()
        return WinChecker.check(players[pid].hand, WinContext(
            selfDraw = true,
            concealed = players[pid].melds.all { it.isKong && it.fromPlayer == -1 },
            afterKong = lastKongDraw && pendingDraw >= 0,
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
        lastKongDraw = false
        lastKongFrom = -1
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
        // 记录放杠者（包杠判定用）；暗杠/加杠无放杠者
        lastKongFrom = if (concealed) -1 else from
        // 杠分：明杠由点杠者出 1 分，暗杠三家各出 1 分
        if (concealed) {
            for (p in players) if (p.id != pid) { p.score -= 1; players[pid].score += 1 }
        } else if (from >= 0) {
            players[from].score -= 1
            players[pid].score += 1
        }
        // 杠后补一张
        if (wall.isNotEmpty()) {
            val t = wall.removeAt(wall.lastIndex)
            hand.add(t)
            pendingDraw = t
            lastKongDraw = true
        }
    }

    fun applyConcealedKong(pid: Int, tile: Int) {
        repeat(3) { players[pid].hand.remove(tile) }
        players[pid].melds.add(Meld.kong(tile, 0, -1, true))
        current = pid
        phase = Phase.DISCARD
        // 暗杠分：三家各出 1 分
        for (p in players) if (p.id != pid) { p.score -= 1; players[pid].score += 1 }
        if (wall.isNotEmpty()) {
            val t = wall.removeAt(wall.lastIndex)
            players[pid].hand.add(t); pendingDraw = t
            lastKongDraw = true
        }
    }

    /** 马牌对应风位：0东 1南 2西 3北。数牌 1/5/9→东、2/6→南、3/7→西、4/8→北；字牌按本身；中发白→东 */
    fun windSeatOf(tile: Int): Int = when {
        tile < 27 -> when (tile % 9) { 0, 4, 8 -> 0; 1, 5 -> 1; 2, 6 -> 2; else -> 3 }
        tile <= 30 -> tile - 27
        else -> 0
    }

    /** 胡牌后翻牌尾 6 张马牌 */
    fun flipHorses(count: Int = 6): List<Int> =
        if (wall.size >= count) wall.subList(0, count).toList() else wall.toList()

    /** 胡牌结算：翻马 → 中马每只+1番，赢家每杠多算一只马 → 8番封顶 → 自摸三家平摊 / 放铳者包牌；放杠致杠上开花由放杠者包三家 */
    fun settle(winner: Int, result: WinResult, loser: Int = -1): SettleDetail {
        val winnerWind = (winner - dealer + 4) % 4
        val horses = flipHorses().map { t -> t to (windSeatOf(t) == winnerWind) }
        val horseHits = horses.count { it.second }
        // 杠算马：赢家每有一个杠，多算一只马
        val kongCount = players[winner].melds.count { it.isKong }
        val baseFan = result.totalFan
        val capped = baseFan + horseHits + kongCount > 8
        val finalFan = min(baseFan + horseHits + kongCount, 8)

        val delta = IntArray(4)
        // 包杠：放杠者放的牌被杠、杠家杠上开花自摸 → 放杠者包赔三家
        val baoJia = if (result.context.selfDraw && result.context.afterKong && lastKongFrom >= 0) lastKongFrom else -1
        if (result.context.selfDraw) {
            if (baoJia >= 0) {
                delta[baoJia] -= finalFan * 3
                delta[winner] += finalFan * 3
            } else {
                for (p in players) if (p.id != winner) { delta[p.id] -= finalFan; delta[winner] += finalFan }
            }
        } else {
            val l = if (loser >= 0) loser else (winner + 1) % 4
            delta[l] -= finalFan * 3
            delta[winner] += finalFan * 3
        }
        for (p in players) p.score += delta[p.id]
        phase = Phase.OVER
        return SettleDetail(
            winner = winner,
            loser = if (result.context.selfDraw) baoJia else loser,
            horses = horses,
            hitCount = horseHits,
            kongCount = kongCount,
            baseFan = baseFan,
            finalFan = finalFan,
            capped = capped,
            delta = players.map { it.id to delta[it.id] }
        )
    }

    fun nextDealer(): Int = (dealer + 1) % 4
}
