package com.bingoxxxxx.gdmahjong.game
import kotlin.random.Random
object Tiles {
    const val JOKER = 31 
    val HONOR_NAMES = arrayOf("东", "南", "西", "北", "中", "发", "白")
    val SUIT_NAMES = arrayOf("万", "条", "筒")
    val CN_NUM = arrayOf("", "一", "二", "三", "四", "五", "六", "七", "八", "九")
    fun isSuited(t: Int) = t in 0..26
    fun suitOf(t: Int): Int = if (t < 27) t / 9 else -1 
    fun rankOf(t: Int): Int = if (t < 27) t % 9 + 1 else t - 26 
    fun name(t: Int): String = if (t < 27) "${CN_NUM[t % 9 + 1]}${SUIT_NAMES[t / 9]}" else HONOR_NAMES[t - 27]
    fun buildWall(random: Random = Random.Default): MutableList<Int> {
        val wall = ArrayList<Int>(136)
        for (t in 0..33) repeat(4) { wall.add(t) }
        for (i in wall.size - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = wall[i]; wall[i] = wall[j]; wall[j] = tmp
        }
        return wall
    }
}
