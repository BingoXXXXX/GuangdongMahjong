package com.bingoxxxxx.gdmahjong.game

import kotlin.math.min
import kotlin.random.Random

/**
 * 电脑玩家 AI。三档难度：
 *  EASY   随机出牌，见碰就碰，见胡就胡
 *  NORMAL 按孤张/搭子价值出牌，保留能成面子的牌
 *  HARD   用「有效进张数（向听近似）」评估每张出牌，做清一色倾向，保留癞子，必要时防守
 */
class MahjongAI(val difficulty: Difficulty, private val random: Random = Random.Default) {
    enum class Difficulty { EASY, NORMAL, HARD }

    /** 选择要打出的牌（返回牌面值） */
    fun chooseDiscard(hand: List<Int>, melds: List<Meld>, visibleDiscards: List<Int>): Int {
        if (hand.size == 1) return hand[0]
        return when (difficulty) {
            Difficulty.EASY -> easyDiscard(hand)
            Difficulty.NORMAL -> greedyDiscard(hand, melds)
            Difficulty.HARD -> hardDiscard(hand, melds, visibleDiscards)
        }
    }

    /** 是否响应一个碰/杠机会 */
    fun wantClaim(type: ClaimOption.Type, tile: Int, hand: List<Int>, melds: List<Meld>): Boolean {
        if (type == ClaimOption.Type.WIN) return true
        return when (difficulty) {
            Difficulty.EASY -> true
            Difficulty.NORMAL -> hand.count { it == tile } + pairContribution(hand, tile) >= 2
            Difficulty.HARD -> {
                // 困难档：碰后若靠近对对胡/清一色则碰，否则保守
                val after = countShantenLike(hand)
                val honors = melds.map { Tiles.suitOf(it.tile) }
                val wantPung = honors.all { it == -1 || Tiles.suitOf(tile) == -1 || it == Tiles.suitOf(tile) }
                wantPung && after >= 0
            }
        }
    }

    private fun easyDiscard(hand: List<Int>): Int {
        // 简单档：优先打字牌和孤张，其余随机
        val candidates = hand.filter { it != Tiles.JOKER }
        if (candidates.isEmpty()) return hand[0]
        val honor = candidates.filter { it >= 27 }
        val pool = if (honor.isNotEmpty() && random.nextFloat() < 0.7f) honor else candidates
        return pool[random.nextInt(pool.size)]
    }

    private fun greedyDiscard(hand: List<Int>, melds: List<Meld>): Int {
        var best = hand[0]
        var bestScore = Int.MAX_VALUE
        for (t in hand.distinct()) {
            if (t == Tiles.JOKER) continue
            val remain = ArrayList(hand); remain.remove(t)
            // 分数越低越该打出：孤张优先
            val score = tileUsefulness(t, remain) + (if (t >= 27) 1 else 0)
            if (score < bestScore) { bestScore = score; best = t }
        }
        return best
    }

    private fun hardDiscard(hand: List<Int>, melds: List<Meld>, visible: List<Int>): Int {
        // 番型倾向：手牌里某花色占比高则朝清一色做
        val suitBias = dominantSuit(hand, melds)
        var best = hand[0]
        var bestKey = Int.MIN_VALUE
        for (t in hand.distinct()) {
            if (t == Tiles.JOKER) continue // 癞子尽量留
            val remain = ArrayList(hand); remain.remove(t)
            val commits = countShantenLike(remain)          // 进张越多越好
            val flushBonus = if (suitBias != -1 && (Tiles.suitOf(t) == suitBias || Tiles.suitOf(t) == -1)) 3 else -3
            val safety = if (t in visible) 2 else 0          // 现物更安全
            val usefulness = -tileUsefulness(t, remain)      // 无用牌加分
            val key = commits * 4 + flushBonus + safety + usefulness
            if (key > bestKey) { bestKey = key; best = t }
        }
        return best
    }

    /** 近似向听：统计手牌能形成的搭子/对子/顺子潜力，值越大离听牌越近 */
    private fun countShantenLike(hand: List<Int>): Int {
        val c = IntArray(34)
        for (t in hand) if (t != Tiles.JOKER) c[t]++
        val jokers = hand.count { it == Tiles.JOKER }
        var sets = 0
        var partial = 0

        // 刻子/对子
        for (t in 0..33) {
            if (c[t] >= 3) { sets++; c[t] -= 3 }
        }
        for (t in 0..33) if (c[t] >= 2) { partial++; c[t] -= 2 }

        // 顺子
        for (s in 0..2) {
            for (r in 0..6) {
                val base = s * 9 + r
                while (c[base] > 0 && c[base + 1] > 0 && c[base + 2] > 0) {
                    sets++; c[base]--; c[base + 1]--; c[base + 2]--
                }
            }
            // 两面/边张搭子
            for (r in 0..7) { if (c[s * 9 + r] > 0 && c[s * 9 + r + 1] > 0) partial++ }
            for (r in 0..6) { if (c[s * 9 + r] > 0 && c[s * 9 + r + 2] > 0) partial++ }
        }
        return min(sets + min(partial, 4 - sets) + jokers, 4) + jokers
    }

    private fun tileUsefulness(tile: Int, remain: List<Int>): Int {
        if (tile >= 27) return 0
        var score = 0
        for (r in remain) {
            if (r == tile) score += 3
            else if (r >= 27) continue
            else if (Tiles.suitOf(r) == Tiles.suitOf(tile) && kotlin.math.abs(Tiles.rankOf(r) - Tiles.rankOf(tile)) <= 2) score += 2
        }
        return score
    }

    private fun pairContribution(hand: List<Int>, tile: Int): Int = hand.count { it == tile }

    private fun dominantSuit(hand: List<Int>, melds: List<Meld>): Int {
        val count = IntArray(3)
        for (t in hand) { val s = Tiles.suitOf(t); if (s >= 0) count[s]++ }
        for (m in melds) { val s = Tiles.suitOf(m.tile); if (s >= 0) count[s] += 3 }
        val max = count.maxOrNull() ?: 0
        if (max < 6) return -1
        return count.indexOf(max)
    }
}
