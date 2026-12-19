package com.bingoxxxxx.gdmahjong.game
import kotlin.math.min
object WinChecker {
    private const val J = Tiles.JOKER
    const val FAN_CHICKEN = "鸡胡"          
    const val FAN_PING = "平胡"             
    const val FAN_PUNG = "碰碰胡"           
    const val FAN_SEVEN = "七对"            
    const val FAN_MIXED = "混一色"          
    const val FAN_PURE = "清一色"           
    const val FAN_ALLHONOR = "字一色"       
    const val FAN_BIG3 = "大三元"           
    const val FAN_HALF = "门清"             
    const val FAN_SELFDRAW = "自摸"         
    const val FAN_KONGFLOWER = "杠上开花"   
    const val FAN_LAST = "海底捞月"         
    const val FAN_ROBBING = "抢杠"          
    const val FAN_JOKER = "红中"            
    private data class Decomposition(val melds: List<Meld>, val pairTile: Int, val pairWilds: Int, val sevenPairs: Boolean)
    fun check(tiles: List<Int>, ctx: WinContext = WinContext(), melds: Int = 0): WinResult? {
        val need = 4 - melds
        if (need < 0) return null
        if (tiles.size != need * 3 + 2) return null
        val counts = IntArray(34)
        var jokers = 0
        for (t in tiles) {
            if (t == J) jokers++ else if (t in 0..33) counts[t]++ else return null
        }
        if (jokers > 4) return null
        if (counts.any { it > 4 }) return null
        val standard = checkStandard(counts, jokers, need)
        val seven = if (melds == 0) checkSevenPairs(counts, jokers) else null
        val dec = pickBetter(standard, seven) ?: return null
        return buildResult(dec, ctx, jokers)
    }
    fun waitingTiles(hand: List<Int>): Set<Int> {
        if (hand.size != 13) return emptySet()
        val result = HashSet<Int>()
        for (t in 0..33) {
            val probe = ArrayList<Int>(hand).apply { add(t) }
            if (check(probe) != null) result.add(t)
        }
        return result
    }
    private fun pickBetter(a: Decomposition?, b: Decomposition?): Decomposition? {
        if (a == null) return b
        if (b == null) return a
        return a
    }
    private fun checkStandard(counts: IntArray, jokers: Int, need: Int): Decomposition? {
        for (pair in 0 until 34) {
            val useJRange = 0..min(2, jokers)
            for (useJ in useJRange) {
                val needReal = 2 - useJ
                if (counts[pair] < needReal) continue
                val c = counts.copyOf()
                c[pair] -= needReal
                val melds = decompose(c, jokers - useJ, need) ?: continue
                return Decomposition(melds, pair, useJ, false)
            }
        }
        if (jokers >= 2) {
            val melds = decompose(counts.copyOf(), jokers - 2, need)
            if (melds != null) return Decomposition(melds, -1, 2, false)
        }
        return null
    }
    private fun checkSevenPairs(counts: IntArray, jokers: Int): Decomposition? {
        var singles = 0
        for (c in counts) if (c % 2 == 1) singles++
        if (singles <= jokers && (jokers - singles) % 2 == 0) {
            return Decomposition(emptyList(), -2, 0, true)
        }
        return null
    }
    private fun decompose(counts: IntArray, wild: Int, need: Int): List<Meld>? {
        if (need == 0) return if (counts.all { it == 0 } && wild == 0) emptyList() else null
        if (counts.all { it == 0 }) return if (wild >= need * 3) List(need) { Meld.pung(J, 3, -1) } else null
        val i = counts.indexOfFirst { it > 0 }
        if (counts[i] >= 3) {
            counts[i] -= 3
            val r = decompose(counts, wild, need - 1); counts[i] += 3
            if (r != null) return listOf(Meld.pung(i, 0, -1)) + r
        }
        if (counts[i] >= 2 && wild >= 1) {
            counts[i] -= 2
            val r = decompose(counts, wild - 1, need - 1); counts[i] += 2
            if (r != null) return listOf(Meld.pung(i, 1, -1)) + r
        }
        if (counts[i] >= 1 && wild >= 2) {
            counts[i] -= 1
            val r = decompose(counts, wild - 2, need - 1); counts[i] += 1
            if (r != null) return listOf(Meld.pung(i, 2, -1)) + r
        }
        if (wild >= 3) {
            val r = decompose(counts, wild - 3, need - 1)
            if (r != null) return listOf(Meld.pung(J, 3, -1)) + r
        }
        if (i < 27 && i % 9 <= 6) {
            if (counts[i + 1] > 0 && counts[i + 2] > 0) {
                counts[i]--; counts[i + 1]--; counts[i + 2]--
                val r = decompose(counts, wild, need - 1)
                counts[i]++; counts[i + 1]++; counts[i + 2]++
                if (r != null) return listOf(Meld.chow(i, 0, -1)) + r
            }
            if (counts[i + 1] > 0 && wild >= 1) {
                counts[i]--; counts[i + 1]--
                val r = decompose(counts, wild - 1, need - 1)
                counts[i]++; counts[i + 1]++
                if (r != null) return listOf(Meld.chow(i, 1, -1)) + r
            }
            if (counts[i + 2] > 0 && wild >= 1) {
                counts[i]--; counts[i + 2]--
                val r = decompose(counts, wild - 1, need - 1)
                counts[i]++; counts[i + 2]++
                if (r != null) return listOf(Meld.chow(i, 1, -1)) + r
            }
            if (wild >= 2) {
                counts[i]--
                val r = decompose(counts, wild - 2, need - 1)
                counts[i]++
                if (r != null) return listOf(Meld.chow(i, 2, -1)) + r
            }
        }
        if (i in 0..26 && i % 9 in 1..7) {
            if (counts[i + 1] > 0 && wild >= 1) {
                counts[i]--; counts[i + 1]--
                val r = decompose(counts, wild - 1, need - 1)
                counts[i]++; counts[i + 1]++
                if (r != null) return listOf(Meld.chow(i - 1, 1, -1)) + r
            }
            if (wild >= 2) {
                counts[i]--
                val r = decompose(counts, wild - 2, need - 1)
                counts[i]++
                if (r != null) return listOf(Meld.chow(i - 1, 2, -1)) + r
            }
        }
        if (i in 0..26 && i % 9 >= 2 && wild >= 2) {
            counts[i]--
            val r = decompose(counts, wild - 2, need - 1)
            counts[i]++
            if (r != null) return listOf(Meld.chow(i - 2, 2, -1)) + r
        }
        return null
    }
    private fun buildResult(dec: Decomposition, ctx: WinContext, jokerCount: Int): WinResult {
        val fans = ArrayList<Fan>()
        var base = 1 
        if (dec.sevenPairs) {
            base += 3
            fans.add(Fan(FAN_SEVEN, 3))
        } else {
            val allChow = dec.melds.isNotEmpty() && dec.melds.all { it.type == Meld.Type.CHOW }
            val allPung = dec.melds.isNotEmpty() && dec.melds.all { it.type == Meld.Type.PUNG }
            if (allChow) { base += 1; fans.add(Fan(FAN_PING, 1)) }
            if (allPung) { base += 2; fans.add(Fan(FAN_PUNG, 2)) }
            val suits = HashSet<Int>()
            for (m in dec.melds) suits.add(suitOfRep(m.tile))
            if (dec.pairTile >= 0) suits.add(suitOfRep(dec.pairTile))
            val numeric = suits.filter { it in 0..2 }
            val hasHonor = suits.contains(4)
            if (dec.melds.count { it.type == Meld.Type.PUNG && it.tile >= 31 } >= 3) {
                base += 7; fans.add(Fan(FAN_BIG3, 7))
            }
            if (numeric.size == 1 && !hasHonor) { base += 5; fans.add(Fan(FAN_PURE, 5)) }
            else if (numeric.isEmpty() && hasHonor) { base += 7; fans.add(Fan(FAN_ALLHONOR, 7)) }
            else if (numeric.size == 1 && hasHonor) { base += 2; fans.add(Fan(FAN_MIXED, 2)) }
        }
        if (jokerCount > 0) { base += jokerCount; fans.add(Fan("$FAN_JOKER×$jokerCount", jokerCount)) }
        if (ctx.concealed) { base += 1; fans.add(Fan(FAN_HALF, 1)) }
        if (ctx.selfDraw) { base += 1; fans.add(Fan(FAN_SELFDRAW, 1)) }
        if (ctx.afterKong) { base += 1; fans.add(Fan(FAN_KONGFLOWER, 1)) }
        if (ctx.lastTile) { base += 1; fans.add(Fan(FAN_LAST, 1)) }
        if (ctx.robbingKong) { base += 1; fans.add(Fan(FAN_ROBBING, 1)) }
        if (fans.isEmpty()) fans.add(Fan(FAN_CHICKEN, 0))
        return WinResult(fans, base, base, dec.sevenPairs, dec.melds, dec.pairTile, dec.pairWilds, ctx)
    }
    private fun suitOfRep(tile: Int): Int = when {
        tile < 0 -> 4
        tile < 27 -> tile / 9
        else -> 4
    }
}
