package com.bingoxxxxx.gdmahjong.ui
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.AudioAttributes
import android.media.SoundPool
object Sfx {
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private val files = mapOf(
        "clack" to "clack.wav",
        "btn" to "btn.wav",
        "pong" to "pong.mp3",
        "kong" to "kong.mp3",
        "win" to "win.mp3",
        "zimo" to "zimo.mp3",
        "zhahu" to "zhahu.mp3",
        "liuju" to "liuju.mp3"
    )
    private val honors = arrayOf("Ton", "Nan", "Shaa", "Pei", "Chun", "Hatsu", "Haku")
    fun tileFile(tile: Int): String = when {
        tile < 9 -> "Man${tile + 1}"
        tile < 18 -> "Sou${tile - 8}"
        tile < 27 -> "Pin${tile - 17}"
        else -> honors[tile - 27]
    }
    fun init(ctx: Context) {
        if (pool != null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val p = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(attrs).build()
        pool = p
        for ((name, file) in files) {
            try {
                val afd: AssetFileDescriptor = ctx.assets.openFd("sfx/$file")
                ids[name] = p.load(afd, 1)
                afd.close()
            } catch (e: Exception) {
            }
        }
        for ((name, file) in files) {
            if (file.endsWith(".wav")) continue
            try {
                val afd: AssetFileDescriptor = ctx.assets.openFd("sfx/${file.substringBefore(".mp3")}_f.mp3")
                ids["${name}_f"] = p.load(afd, 1)
                afd.close()
            } catch (e: Exception) {
            }
        }
        for (t in 0 until 34) {
            try {
                val afd: AssetFileDescriptor = ctx.assets.openFd("sfx/tiles/${tileFile(t)}.mp3")
                ids["t$t"] = p.load(afd, 1)
                afd.close()
            } catch (e: Exception) {
            }
            try {
                val afd: AssetFileDescriptor = ctx.assets.openFd("sfx/tiles_f/${tileFile(t)}.mp3")
                ids["tf$t"] = p.load(afd, 1)
                afd.close()
            } catch (e: Exception) {
            }
        }
    }
    fun play(name: String, vol: Float = 1f) {
        val p = pool ?: return
        val id = ids[name] ?: return
        p.play(id, vol, vol, 1, 0, 1f)
    }
    fun tileName(tile: Int, female: Boolean = false, vol: Float = 1f) = play(if (female) "tf$tile" else "t$tile", vol)
    fun voice(name: String, female: Boolean, vol: Float = 1f) = play(if (female) "${name}_f" else name, vol)
}
