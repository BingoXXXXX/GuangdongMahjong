package com.bingoxxxxx.gdmahjong.game
import kotlin.math.min
import kotlin.random.Random
class GameEngine(private val random: Random = Random.Default) {
    enum class Phase { IDLE, DRAW, DISCARD, CLAIM, OVER }
    val players = List(4) { id ->
        Player(id, when (id) { 0 -> "你"; 1 -> "阿强"; 2 -> "阿珍"; else -> "阿明" }, id == 0, female = id == 2)
    }
    var wall: MutableList<Int> = ArrayList()
    var horseWall: List<Int> = emptyList()
    var dealer = 0
    var current = 0
    var phase = Phase.IDLE
    var lastTile = -1
    var lastFrom = -1
    var pendingDraw = -1
    var lastKongDraw = false
    var lastKongFrom = -1
    fun startRound(dealerId: Int = dealer) {
        dealer = dealerId
        wall = Tiles.buildWall(random)
        for (p in players) { p.hand.clear(); p.melds.clear(); p.discards.clear() }
        repeat(13) { for (p in players) p.hand.add(wall.removeAt(wall.lastIndex)) }
        players[dealer].hand.add(wall.removeAt(wall.lastIndex))
        for (p in players) if (p.id != 0) p.hand.sort()
        horseWall = buildList {
            repeat(6) { if (wall.isNotEmpty()) add(wall.removeAt(wall.lastIndex)) }
        }
        current = dealer
        pendingDraw = players[dealer].hand.last()
        phase = Phase.DISCARD
    }
    fun sortHand(pid: Int) { players[pid].hand.sort() }
    fun handCount(pid: Int) = players[pid].hand.size
    fun isWallEmpty() = wall.isEmpty()
    fun draw(pid: Int): Int? {
        if (wall.isEmpty()) return null
        val t = wall.removeAt(wall.lastIndex)
        players[pid].hand.add(t)
        if (pid != 0) players[pid].hand.sort()
        pendingDraw = t
        lastKongDraw = false
        phase = Phase.DISCARD
        current = pid
        return t
    }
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
        val m = players[pid].melds.size
        if (players[pid].hand.size != 14 - 3 * m) return null
        val last = wall.isEmpty()
        return WinChecker.check(players[pid].hand, WinContext(
            selfDraw = true,
            concealed = players[pid].melds.all { it.isKong && it.fromPlayer == -1 },
            afterKong = lastKongDraw && pendingDraw >= 0,
            lastTile = last,
            isDealer = players[pid].isDealer
        ), players[pid].melds.size)
    }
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
    fun claimOptions(pid: Int, tile: Int, from: Int): List<ClaimOption> {
        val hand = players[pid].hand
        val opts = ArrayList<ClaimOption>()
        val probe = ArrayList(hand).apply { add(tile) }
        if (probe.size == 14 - 3 * players[pid].melds.size) {
            val win = WinChecker.check(probe, WinContext(
                selfDraw = false,
                concealed = players[pid].melds.all { it.isKong && it.fromPlayer == -1 },
                lastTile = wall.isEmpty(),
                isDealer = players[pid].isDealer
            ), players[pid].melds.size)
            if (win != null) opts.add(ClaimOption(ClaimOption.Type.WIN, tile))
        }
        if (hand.count { it == tile } >= 2 && tile != Tiles.JOKER) {
            opts.add(ClaimOption(ClaimOption.Type.PONG, tile, listOf(tile, tile)))
        }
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
        lastKongFrom = if (concealed) -1 else from
        if (concealed) {
            for (p in players) if (p.id != pid) { p.score -= 1; players[pid].score += 1 }
        } else if (from >= 0) {
            players[from].score -= 1
            players[pid].score += 1
        }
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
        for (p in players) if (p.id != pid) { p.score -= 1; players[pid].score += 1 }
        if (wall.isNotEmpty()) {
            val t = wall.removeAt(wall.lastIndex)
            players[pid].hand.add(t); pendingDraw = t
            lastKongDraw = true
        }
        if (pid != 0) players[pid].hand.sort()
    }
    fun applyAddedKong(pid: Int, tile: Int) {
        val hand = players[pid].hand
        hand.remove(tile)
        val idx = players[pid].melds.indexOfFirst { it.type == Meld.Type.PUNG && !it.isKong && it.tile == tile }
        if (idx >= 0) players[pid].melds[idx] = Meld.kong(tile, 0, players[pid].melds[idx].fromPlayer, false)
        current = pid
        phase = Phase.DISCARD
        for (p in players) if (p.id != pid) { p.score -= 1; players[pid].score += 1 }
        if (wall.isNotEmpty()) {
            val t = wall.removeAt(wall.lastIndex)
            hand.add(t); pendingDraw = t
            lastKongDraw = true
        }
        if (pid != 0) hand.sort()
    }
    fun windSeatOf(tile: Int): Int = when {
        tile < 27 -> when (tile % 9) { 0, 4, 8 -> 0; 1, 5 -> 1; 2, 6 -> 2; else -> 3 }
        tile <= 30 -> tile - 27
        else -> 0
    }
    fun flipHorses(count: Int = 6): List<Int> = horseWall.take(count)
    var horsePts: Double = 1.0
    fun settle(winner: Int, result: WinResult, loser: Int = -1): SettleDetail {
        val winnerWind = (winner - dealer + 4) % 4
        val horses = flipHorses().map { t -> t to (windSeatOf(t) == winnerWind) }
        val horseHits = horses.count { it.second }
        val kongCount = players[winner].melds.count { it.isKong }
        val baseFan = result.totalFan
        val horseCount = horseHits + kongCount
        val capped = baseFan + horseCount > 8
        val cappedHorses = if (baseFan >= 8) 0 else min(horseCount, 8 - baseFan)
        val finalFan = min(baseFan + horseCount, 8)
        val points = baseFan + cappedHorses * horsePts
        val delta = DoubleArray(4)
        val baoJia = if (result.context.selfDraw && result.context.afterKong && lastKongFrom >= 0) lastKongFrom else -1
        if (result.context.selfDraw) {
            if (baoJia >= 0) {
                delta[baoJia] -= points * 3
                delta[winner] += points * 3
            } else {
                for (p in players) if (p.id != winner) { delta[p.id] -= points; delta[winner] += points }
            }
        } else {
            val l = if (loser >= 0) loser else (winner + 1) % 4
            for (p in players) if (p.id != winner) delta[p.id] -= points
            delta[l] -= points
            delta[winner] += points * 4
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
            horsePts = horsePts,
            finalScore = points,
            delta = players.map { it.id to delta[it.id] }
        )
    }
    fun nextDealer(): Int = (dealer + 1) % 4
    fun falseWin(pid: Int): SettleDetail {
        val horses = flipHorses()
        val delta = DoubleArray(4)
        for (t in horses) delta[windSeatOf(t)] += horsePts
        for (i in 0..3) if (i != pid && delta[i] > 0) { players[i].score += delta[i]; players[pid].score -= delta[i] }
        val paid = delta.sum()
        phase = Phase.OVER
        return SettleDetail(
            winner = -1, loser = pid,
            horses = horses.map { it to true },
            hitCount = horses.size,
            kongCount = 0, baseFan = 0, finalFan = 0, capped = false,
            horsePts = horsePts, finalScore = paid,
            delta = players.map { it.id to delta[it.id] },
            isFalseWin = true
        )
    }
}
