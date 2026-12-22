package com.bingoxxxxx.gdmahjong.game
data class Meld(
    val type: Type,
    val tile: Int,
    val wildsUsed: Int = 0,
    val fromPlayer: Int = -1,   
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
data class WinContext(
    val selfDraw: Boolean = false,
    val afterKong: Boolean = false,
    val lastTile: Boolean = false,
    val concealed: Boolean = true,
    val isDealer: Boolean = false,
    val robbingKong: Boolean = false
)
data class SettleDetail(
    val winner: Int,
    val loser: Int,                        
    val horses: List<Pair<Int, Boolean>>,  
    val hitCount: Int,                     
    val kongCount: Int,                    
    val baseFan: Int,                      
    val finalFan: Int,                     
    val capped: Boolean,                   
    val horsePts: Double = 1.0,            
    val finalScore: Double = 0.0,          
    val delta: List<Pair<Int, Double>>,    
    val isFalseWin: Boolean = false        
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
data class Player(
    val id: Int,
    var name: String,
    val isHuman: Boolean,
    var female: Boolean = false,
    val hand: MutableList<Int> = ArrayList(),
    val melds: MutableList<Meld> = ArrayList(),
    val discards: MutableList<Int> = ArrayList(),
    var score: Double = 200.0,
    var isDealer: Boolean = false
)
data class ClaimOption(
    val type: Type,
    val tile: Int,
    val combine: List<Int> = emptyList(),  
    val wildsUsed: Int = 0
) {
    enum class Type { WIN, PONG, KONG, CHOW, PASS }
}
sealed class GameEvent {
    data class Message(val text: String) : GameEvent()
    data class TurnChanged(val playerId: Int) : GameEvent()
    data class ClaimWindow(val playerId: Int, val options: List<ClaimOption>, val tile: Int, val fromPlayer: Int) : GameEvent()
    data class RoundOver(val results: List<Pair<Int, Int>>, val detail: String) : GameEvent()
}
