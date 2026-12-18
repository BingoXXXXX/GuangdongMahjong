package com.bingoxxxxx.gdmahjong.game

/** 副露（碰/吃/杠）。type + tile 表示：顺子以 tile 起始，刻子/杠为 tile */
data class Meld(
    val type: Type,
    val tile: Int,
    val wildsUsed: Int = 0,
    val fromPlayer: Int = -1,   // 来自哪家；-1 表示暗杠/自摸获得
    val isKong: Boolean = false
) {
    enum class Type { CHOW, PUNG }

    companion object {
        fun chow(tile: Int, wilds: Int, from: Int) = Meld(Type.CHOW, tile, wilds, from)
        fun pung(tile: Int, wilds: Int, from: Int) = Meld(Type.PUNG, tile, wilds, from)
        fun kong(tile: Int, wilds: Int, from: Int, concealed: Boolean) =
            Meld(Type.PUNG, tile, wilds, if (concealed) -1 else from, true)
    }
}

data class Fan(val name: String, val value: Int)

/** 胡牌时的上下文（由游戏引擎提供） */
data class WinContext(
    val selfDraw: Boolean = false,
    val afterKong: Boolean = false,
    val lastTile: Boolean = false,
    val concealed: Boolean = true,
    val isDealer: Boolean = false,
    val robbingKong: Boolean = false
)

/** 一局结算详情（含翻马） */
data class SettleDetail(
    val winner: Int,
    val loser: Int,                        // -1 = 自摸（≥0 且自摸时为包杠的放杠者）
    val horses: List<Pair<Int, Boolean>>,  // 翻开的马牌 → 是否中马（对应赢家）
    val hitCount: Int,                     // 翻马中马数
    val kongCount: Int,                    // 赢家杠数（每杠多算一只马）
    val baseFan: Int,                      // 封顶前总番（番型+红中+加番，不含马）
    val finalFan: Int,                     // 封顶后总番（含翻马+杠马）
    val capped: Boolean,                   // 是否触发 8 番封顶
    val delta: List<Pair<Int, Int>>        // 每家积分变动
)

data class WinResult(
    val fans: List<Fan>,
    val baseFan: Int,
    val totalFan: Int,
    val isSevenPairs: Boolean,
    val melds: List<Meld>,
    val pairTile: Int,
    val pairWilds: Int,
    val context: WinContext
) {
    val fanNames: String get() = fans.joinToString("、") { it.name }
}

/** 一名玩家 */
data class Player(
    val id: Int,
    val name: String,
    val isHuman: Boolean,
    val hand: MutableList<Int> = ArrayList(),
    val melds: MutableList<Meld> = ArrayList(),
    val discards: MutableList<Int> = ArrayList(),
    var score: Int = 0,
    var isDealer: Boolean = false
)

/** 一次可响应动作 */
data class ClaimOption(
    val type: Type,
    val tile: Int,
    val combine: List<Int> = emptyList(),  // 拿出的手牌
    val wildsUsed: Int = 0
) {
    enum class Type { WIN, PONG, KONG, CHOW, PASS }
}

/** 通知 UI 的事件 */
sealed class GameEvent {
    data class Message(val text: String) : GameEvent()
    data class TurnChanged(val playerId: Int) : GameEvent()
    data class ClaimWindow(val playerId: Int, val options: List<ClaimOption>, val tile: Int, val fromPlayer: Int) : GameEvent()
    data class RoundOver(val results: List<Pair<Int, Int>>, val detail: String) : GameEvent()
}
