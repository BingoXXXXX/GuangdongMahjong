package com.bingoxxxxx.gdmahjong.ui

import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.bingoxxxxx.gdmahjong.game.*

/** 麻将牌桌主视图：纯 Canvas 绘制，负责交互与游戏流程编排（横屏） */
class MahjongView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private enum class Screen { MENU, PLAYING, ROUND_OVER }
    private var screen = Screen.MENU
    private var difficulty = MahjongAI.Difficulty.NORMAL
    private val engine = GameEngine()
    private var ai = MahjongAI(difficulty)
    private val handler = Handler(Looper.getMainLooper())
    private var roundNo = 1
    private var message = "选择难度开始游戏"
    private var resultText = ""
    private var settleDetail: SettleDetail? = null
    private var lastFans: List<Fan> = emptyList()

    // 点击热区
    private val buttons = ArrayList<Pair<String, Rect>>()
    private val handRects = ArrayList<Pair<Int, Rect>>()   // first = 手牌索引
    private var selectedIdx = -1      // 选中（待出）手牌索引
    private var dragIdx = -1          // 拖动重排中的手牌索引
    private var dragX = 0f            // 拖动中手指 x
    private var dragInsert = -1       // 拖动目标插入位
    private var claimCtx: ClaimCtx? = null

    /** 碰/杠/胡 2 秒倒计时：到点自动「过」 */
    private val claimTimeout = Runnable {
        val ctx = claimCtx ?: return@Runnable
        claimCtx = null
        message = "超时自动过"
        resolveResponses(ctx.responses, ctx.order, ctx.index + 1, ctx.from)
    }

    private data class ClaimCtx(val responses: Map<Int, List<ClaimOption>>, val order: List<Int>, var index: Int, val from: Int)

    // 绘制资源
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val felt = Paint()
    private val tileFace = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tileBack = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val smallText = Paint(Paint.ANTI_ALIAS_FLAG)
    private val btnPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val btnText = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        felt.color = Color.rgb(9, 92, 58)
        tileFace.color = Color.rgb(250, 248, 240)
        tileBack.color = Color.rgb(28, 110, 84)
        textPaint.color = Color.rgb(30, 30, 30)
        textPaint.textAlign = Paint.Align.CENTER
        smallText.color = Color.WHITE
        smallText.textAlign = Paint.Align.LEFT
        btnPaint.color = Color.rgb(230, 180, 60)
        btnText.color = Color.rgb(60, 40, 10)
        btnText.textAlign = Paint.Align.CENTER
        btnText.style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, felt)
        buttons.clear(); handRects.clear()

        when (screen) {
            Screen.MENU -> drawMenu(canvas, w, h)
            Screen.PLAYING -> drawTable(canvas, w, h)
            Screen.ROUND_OVER -> { drawTable(canvas, w, h); drawResult(canvas, w, h) }
        }
    }

    // ---------------- 菜单 ----------------
    private fun drawMenu(canvas: Canvas, w: Float, h: Float) {
        textPaint.textSize = h * 0.11f
        textPaint.color = Color.WHITE
        canvas.drawText("广东麻将 · 红中癞子", w / 2, h * 0.28f, textPaint)
        textPaint.textSize = h * 0.045f
        textPaint.color = Color.rgb(255, 224, 130)
        canvas.drawText("单人对战 · 红中百搭 · 三档难度", w / 2, h * 0.40f, textPaint)

        val levels = listOf("简单", "普通", "困难")
        val descs = listOf("随机出牌，轻松上手", "靠搭子决策，有来有回", "算进张、做清一色、会防守")
        val bw = w * 0.20f; val bh = h * 0.22f; val gap = w * 0.03f
        val startX = (w - (bw * 3 + gap * 2)) / 2
        for (i in levels.indices) {
            val x = startX + i * (bw + gap); val y = h * 0.52f
            btnPaint.color = when (i) { 0 -> Color.rgb(120, 200, 140); 1 -> Color.rgb(230, 190, 80); else -> Color.rgb(220, 110, 90) }
            drawButton(canvas, levels[i], x, y, bw, bh)
            textPaint.textSize = h * 0.028f
            textPaint.color = Color.WHITE
            canvas.drawText(descs[i], x + bw / 2, y + bh + h * 0.05f, textPaint)
            buttons.add(levels[i] to Rect(x.toInt(), y.toInt(), (x + bw).toInt(), (y + bh).toInt()))
        }
    }

    // ---------------- 牌桌 ----------------
    private fun drawTable(canvas: Canvas, w: Float, h: Float) {
        // 顶部状态栏
        smallText.textSize = h * 0.035f
        smallText.color = Color.WHITE
        canvas.drawText("第 $roundNo 局   难度:${difficulty.name}   庄家:${engine.players[engine.dealer].name}   余牌:${engine.wall.size}", w * 0.02f, h * 0.045f, smallText)
        textPaint.textSize = h * 0.032f
        textPaint.color = Color.rgb(255, 230, 150)
        canvas.drawText(message, w / 2, h * 0.095f, textPaint)

        val smallW = w * 0.030f; val smallH = smallW * 1.35f
        val smallGap = smallW * 1.24f
        // 对家(2) 手牌背面（带间隙居中）
        val topHand = engine.players[2].hand.size
        val startX2 = w / 2 - ((topHand - 1) * smallGap + smallW) / 2
        for (i in 0 until topHand) drawTileBack(canvas, startX2 + i * smallGap, h * 0.11f, smallW, smallH)
        // 左家(3) 竖排
        val leftHand = engine.players[3].hand.size
        for (i in 0 until leftHand) drawTileBack(canvas, w * 0.012f, h * 0.20f + i * smallH * 0.66f, smallW, smallH)
        // 右家(1) 竖排
        val rightHand = engine.players[1].hand.size
        for (i in 0 until rightHand) drawTileBack(canvas, w - w * 0.012f - smallW, h * 0.20f + i * smallH * 0.66f, smallW, smallH)

        // 牌河（四家弃牌）
        drawRiver(canvas, w, h)

        // 各家副露（简化显示在两侧）
        drawMelds(canvas, w, h, smallW, smallH)

        // 玩家手牌（带间隙居中；不自动排序，支持拖动重排）
        val hand = engine.players[0].hand
        val tw = Math.min(w / 17.5f, h / 7.2f); val th = tw * 1.38f
        val tgap = tw * 1.20f
        handTh = th
        val sy = h - th - h * 0.02f
        if (dragIdx in hand.indices) {
            // 拖动中：其余牌在插入位留空档，被拖牌跟随手指置顶
            val n = hand.size - 1
            val totalNo = (n - 1) * tgap + tw + tgap
            val sx2 = w / 2 - totalNo / 2
            dragInsert = (((dragX - sx2) / tgap) + 0.5f).toInt().coerceIn(0, n)
            var oi = 0
            for (i in hand.indices) {
                if (i == dragIdx) continue
                val slot = if (oi < dragInsert) oi else oi + 1
                drawTile(canvas, sx2 + slot * tgap, sy, tw, th, hand[i])
                handRects.add(i to Rect((sx2 + slot * tgap).toInt(), sy.toInt(), (sx2 + slot * tgap + tw).toInt(), (sy + th).toInt()))
                oi++
            }
            drawTile(canvas, dragX - tw / 2, sy - th * 0.18f, tw, th, hand[dragIdx])
        } else {
            val totalW = (hand.size - 1) * tgap + tw
            val sx = w / 2 - totalW / 2
            for (i in hand.indices) {
                val lift = if (i == selectedIdx) th * 0.12f else 0f
                drawTile(canvas, sx + i * tgap, sy - lift, tw, th, hand[i])
                handRects.add(i to Rect((sx + i * tgap).toInt(), (sy - lift - th * 0.2f).toInt(), (sx + i * tgap + tw).toInt(), (sy + th).toInt()))
            }
        }

        // 操作按钮
        drawActionButtons(canvas, w, h)
    }

    private fun drawRiver(canvas: Canvas, w: Float, h: Float) {
        val cx = w / 2; val cy = h * 0.47f
        val dw = w * 0.032f; val dh = dw * 1.35f
        // 四家弃牌堆围绕屏幕中心（下/右/上/左），完全随机堆叠
        val positions = arrayOf(
            Pair(cx - dw * 1.6f, cy + dh * 1.7f),   // 玩家0 下
            Pair(cx + dw * 3.0f, cy - dh * 0.1f),   // 右家1
            Pair(cx - dw * 1.6f, cy - dh * 2.0f),   // 对家2 上
            Pair(cx - dw * 6.4f, cy - dh * 0.1f)    // 左家3
        )
        val gridCol = 4; val stepX = dw * 1.16f; val stepY = dh * 1.18f
        val jitX = dw * 0.24f; val jitY = dh * 0.18f
        for (pid in 0..3) {
            val list = engine.players[pid].discards
            val (bx, by) = positions[pid]
            for (i in list.indices) {
                val col = i % gridCol; val row = i / gridCol
                // 每张牌确定性的随机抖动与完全随机角度（同种子不闪烁）
                val rnd = java.util.Random((pid * 971 + i * 137).toLong())
                val jx = (rnd.nextFloat() - 0.5f) * jitX
                val jy = (rnd.nextFloat() - 0.5f) * jitY
                val ang = rnd.nextFloat() * 360f
                val px = bx + (col - (gridCol - 1) / 2f) * stepX + jx
                val py = by + row * stepY + jy
                canvas.save()
                canvas.rotate(ang, px + dw / 2, py + dh / 2)
                drawTile(canvas, px, py, dw, dh, list[i], 0.97f)
                canvas.restore()
            }
        }
        // 最后打出的牌高亮
        if (engine.lastTile >= 0) {
            smallText.textSize = h * 0.028f
            smallText.color = Color.rgb(255, 220, 120)
            canvas.drawText("打出:${Tiles.name(engine.lastTile)}", w / 2, h * 0.30f, smallText)
        }
    }

    private fun drawMelds(canvas: Canvas, w: Float, h: Float, sw: Float, sh: Float) {
        for (pid in 0..3) {
            val melds = engine.players[pid].melds
            if (melds.isEmpty()) continue
            var x = w * 0.36f
            val y = when (pid) { 0 -> h * 0.80f; 1 -> h * 0.16f; 2 -> h * 0.14f; else -> h * 0.18f }
            for (m in melds) {
                for (k in 0..2) drawTile(canvas, x + k * sw * 0.9f, y, sw * 0.85f, sh * 0.85f, m.tile, 0.7f)
                x += sw * 3.0f
            }
        }
    }

    private fun drawActionButtons(canvas: Canvas, w: Float, h: Float) {
        if (screen != Screen.PLAYING) return
        val bx = w * 0.76f; val by = h * 0.40f
        val bw = w * 0.085f; val bh = h * 0.11f; val gap = h * 0.125f

        if (claimCtx != null) {
            val opts = claimCtx!!.responses[claimCtx!!.order[claimCtx!!.index]] ?: emptyList()
            var i = 0
            for (o in opts) {
                val label = when (o.type) { ClaimOption.Type.WIN -> "胡"; ClaimOption.Type.KONG -> "杠"; ClaimOption.Type.PONG -> "碰"; else -> "过" }
                val y = by + i * gap
                btnPaint.color = when (o.type) { ClaimOption.Type.WIN -> Color.rgb(230, 90, 80); ClaimOption.Type.KONG -> Color.rgb(120, 170, 230); ClaimOption.Type.PONG -> Color.rgb(240, 200, 90); else -> Color.rgb(150, 158, 165) }
                drawButton(canvas, label, bx, y, bw, bh)
                buttons.add(label to Rect(bx.toInt(), y.toInt(), (bx + bw).toInt(), (y + bh).toInt()))
                i++
            }
            val y = by + i * gap
            btnPaint.color = Color.rgb(150, 158, 165)
            drawButton(canvas, "过", bx, y, bw, bh)
            buttons.add("过" to Rect(bx.toInt(), y.toInt(), (bx + bw).toInt(), (y + bh).toInt()))
            return
        }

        // 自己回合：自摸 / 暗杠（出牌直接点牌两下或上滑，不再设按钮）
        val myTurn = engine.current == 0
        if (myTurn) {
            engine.selfWinOptions(0)?.let {
                btnPaint.color = Color.rgb(230, 90, 80)
                drawButton(canvas, "自摸", bx, by, bw, bh)
                buttons.add("自摸" to Rect(bx.toInt(), by.toInt(), (bx + bw).toInt(), (by + bh).toInt()))
            }
            val kongs = engine.concealedKongOptions(0)
            if (kongs.isNotEmpty()) {
                btnPaint.color = Color.rgb(120, 170, 230)
                drawButton(canvas, "暗杠", bx, by + gap, bw, bh)
                buttons.add("暗杠" to Rect(bx.toInt(), (by + gap).toInt(), (bx + bw).toInt(), (by + gap + bh).toInt()))
            }
        }
    }

    private fun drawResult(canvas: Canvas, w: Float, h: Float) {
        paint.color = Color.argb(215, 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, paint)
        textPaint.textSize = h * 0.065f
        textPaint.color = Color.WHITE
        canvas.drawText(resultText, w / 2, h * 0.17f, textPaint)
        val d = settleDetail
        if (d != null) {
            // 番型明细
            textPaint.textSize = h * 0.034f
            textPaint.color = Color.rgb(255, 224, 130)
            val fansStr = lastFans.joinToString("、") { if (it.value > 0) "${it.name}+${it.value}" else it.name }
            canvas.drawText("番型：$fansStr", w / 2, h * 0.27f, textPaint)

            // 翻马（牌尾 6 张，中马金框高亮）
            textPaint.color = Color.WHITE
            textPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("翻马（牌尾6张）：", w * 0.10f, h * 0.40f, textPaint)
            textPaint.textAlign = Paint.Align.CENTER
            val tw = w * 0.048f; val th = tw * 1.35f
            val total = d.horses.size * tw * 1.15f
            var tx = w / 2 - total / 2
            val ty = h * 0.44f
            for ((horse, hit) in d.horses) {
                drawTile(canvas, tx, ty, tw, th, horse, 1f)
                if (hit) {
                    paint.style = Paint.Style.STROKE
                    paint.color = Color.rgb(255, 215, 94)
                    paint.strokeWidth = 3f
                    canvas.drawRect(RectF(tx - 2f, ty - 2f, tx + tw + 2f, ty + th + 2f), paint)
                    paint.style = Paint.Style.FILL
                }
                tx += tw * 1.15f
            }
            textPaint.color = Color.rgb(255, 215, 94)
            canvas.drawText("中${d.hitCount}马", w * 0.90f, ty + th * 0.62f, textPaint)

            // 总番（含杠马、封顶）
            textPaint.textSize = h * 0.038f
            textPaint.color = Color.WHITE
            val cap = if (d.capped) "（8番封顶）" else ""
            val kongPart = if (d.kongCount > 0) " + 杠${d.kongCount}马" else ""
            canvas.drawText("总番：${d.baseFan}${kongPart} + 翻马${d.hitCount} → ${d.finalFan}番$cap", w / 2, h * 0.64f, textPaint)
            // 分数变动
            textPaint.textSize = h * 0.034f
            canvas.drawText(
                d.delta.joinToString("   ") { (id, v) -> "${engine.players[id].name} ${if (v >= 0) "+" else ""}$v" },
                w / 2, h * 0.71f, textPaint
            )
        }
        // 按钮
        btnPaint.color = Color.rgb(230, 180, 60)
        drawButton(canvas, "下一局", w / 2 - w * 0.22f, h * 0.79f, w * 0.20f, h * 0.13f)
        buttons.add("下一局" to Rect((w / 2 - w * 0.22f).toInt(), (h * 0.79f).toInt(), (w / 2 - w * 0.02f).toInt(), (h * 0.92f).toInt()))
        drawButton(canvas, "返回菜单", w / 2 + w * 0.02f, h * 0.79f, w * 0.20f, h * 0.13f)
        buttons.add("返回菜单" to Rect((w / 2 + w * 0.02f).toInt(), (h * 0.79f).toInt(), (w / 2 + w * 0.22f).toInt(), (h * 0.92f).toInt()))
    }

    // ---------------- 牌绘制（真实麻将图片资源，assets/tiles） ----------------
    private val tileBitmaps = arrayOfNulls<Bitmap>(34)
    private var backBitmap: Bitmap? = null
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** 字牌顺序：东 南 西 北 中(癞子) 发 白 */
    private val honorFiles = arrayOf("Ton", "Nan", "Shaa", "Pei", "Chun", "Hatsu", "Haku")

    private fun loadTile(name: String): Bitmap? = try {
        context.assets.open("tiles/$name.png").use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) { null }

    private fun tileBmp(tile: Int): Bitmap? {
        if (tileBitmaps[tile] == null) {
            val name = when {
                tile < 9 -> "Man${tile + 1}"
                tile < 18 -> "Sou${tile - 8}"
                tile < 27 -> "Pin${tile - 17}"
                else -> honorFiles[tile - 27]
            }
            tileBitmaps[tile] = loadTile(name)
        }
        return tileBitmaps[tile]
    }

    private fun drawTile(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, tile: Int, alpha: Float = 1f) {
        val a = (255 * alpha).toInt()
        bitmapPaint.alpha = a
        val bmp = tileBmp(tile)
        if (bmp != null) {
            // 真实牌图自带立体白面（透明背景），轻微外扩
            val ex = w * 0.03f; val ey = h * 0.03f
            canvas.drawBitmap(bmp, null, RectF(x - ex, y - ey, x + w + ex, y + h + ey), bitmapPaint)
        } else {
            // 资源缺失兜底：白底圆角牌
            tileFace.alpha = a
            canvas.drawRoundRect(RectF(x, y, x + w, y + h), w * 0.12f, w * 0.12f, tileFace)
        }
        if (tile == Tiles.JOKER) { // 癞子金点角标
            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(255, 215, 94)
            val rad = Math.max(3f, w * 0.09f)
            canvas.drawCircle(x + w * 0.82f, y + h * 0.12f, rad, paint)
            paint.style = Paint.Style.STROKE
            paint.color = Color.rgb(168, 110, 0)
            paint.strokeWidth = 1f
            canvas.drawCircle(x + w * 0.82f, y + h * 0.12f, rad, paint)
            paint.style = Paint.Style.FILL
        }
        bitmapPaint.alpha = 255
        paint.alpha = 255
    }

    private fun drawTileBack(canvas: Canvas, x: Float, y: Float, w: Float, h: Float) {
        val bmp = backBitmap ?: loadTile("Back")?.also { backBitmap = it }
        if (bmp != null) {
            val ex = w * 0.03f; val ey = h * 0.03f
            canvas.drawBitmap(bmp, null, RectF(x - ex, y - ey, x + w + ex, y + h + ey), bitmapPaint)
        } else {
            tileBack.alpha = 255
            canvas.drawRoundRect(RectF(x, y, x + w, y + h), w * 0.12f, w * 0.12f, tileBack)
        }
    }

    /** 点数布局：返回归一化坐标（列,行） */

    private fun drawButton(canvas: Canvas, label: String, x: Float, y: Float, w: Float, h: Float) {
        val base = btnPaint.color
        // 底部深色立体层
        btnPaint.color = shade(base, 0.68f)
        canvas.drawRoundRect(RectF(x, y + h * 0.10f, x + w, y + h), h * 0.24f, h * 0.24f, btnPaint)
        // 主面
        btnPaint.color = base
        canvas.drawRoundRect(RectF(x, y, x + w, y + h - h * 0.10f), h * 0.24f, h * 0.24f, btnPaint)
        // 顶部高光
        btnPaint.color = shade(base, 1.25f)
        canvas.drawRoundRect(RectF(x + w * 0.06f, y + h * 0.06f, x + w * 0.94f, y + h * 0.36f), h * 0.15f, h * 0.15f, btnPaint)
        btnText.textSize = h * 0.40f
        btnText.setShadowLayer(2f, 0f, 1.5f, 0x50000000)
        canvas.drawText(label, x + w / 2, y + h * 0.58f, btnText)
        btnText.clearShadowLayer()
    }

    private fun shade(c: Int, f: Float): Int = Color.rgb(
        Math.min(255, (Color.red(c) * f).toInt()),
        Math.min(255, (Color.green(c) * f).toInt()),
        Math.min(255, (Color.blue(c) * f).toInt())
    )

    // ---------------- 流程控制 ----------------
    private fun startGame(level: MahjongAI.Difficulty) {
        difficulty = level
        ai = MahjongAI(level)
        roundNo = 1
        engine.players.forEach { it.score = 0 }
        startRound()
    }

    private fun startRound() {
        handler.removeCallbacks(claimTimeout)
        engine.startRound((roundNo - 1) % 4)
        screen = Screen.PLAYING
        claimCtx = null
        selectedIdx = -1
        message = "第 $roundNo 局开始"
        invalidate()
        handler.postDelayed({ enterDiscard(engine.current) }, 300)
    }

    private fun enterDiscard(pid: Int) {
        engine.current = pid
        engine.phase = GameEngine.Phase.DISCARD
        message = if (pid == 0) "轮到你出牌" else "${engine.players[pid].name} 思考中…"
        invalidate()
        if (pid != 0) {
            handler.postDelayed({ aiTurn(pid) }, 500)
        }
    }

    private fun aiTurn(pid: Int) {
        if (screen != Screen.PLAYING) return
        engine.selfWinOptions(pid)?.let { finishRound(pid, it, -1); return }
        val kongs = engine.concealedKongOptions(pid)
        if (kongs.isNotEmpty() && Math.random() < 0.5) {
            engine.applyConcealedKong(pid, kongs[0]); enterDiscard(pid); return
        }
        val visible = engine.players.flatMap { it.discards }
        val tile = ai.chooseDiscard(engine.players[pid].hand, engine.players[pid].melds, visible)
        onDiscard(pid, tile)
    }

    private fun onDiscard(pid: Int, tile: Int) {
        selectedIdx = -1
        val responses = engine.discard(pid, tile)
        val order = listOf((pid + 1) % 4, (pid + 2) % 4, (pid + 3) % 4)
        resolveResponses(responses, order, 0, pid)
    }

    private fun resolveResponses(responses: Map<Int, List<ClaimOption>>, order: List<Int>, start: Int, from: Int) {
        for (i in start until order.size) {
            val pid = order[i]
            val opts = responses[pid] ?: continue
            if (opts.isEmpty()) continue
            if (pid == 0) {
                claimCtx = ClaimCtx(responses, order, i, from)
                message = "可碰/杠/胡 · 2秒内不选自动过"
                handler.postDelayed(claimTimeout, 2000)
                invalidate()
                return
            }
            // AI 决策
            val win = opts.find { it.type == ClaimOption.Type.WIN }
            if (win != null) {
                val probe = ArrayList(engine.players[pid].hand).apply { add(engine.lastTile) }
                val r = WinChecker.check(probe, WinContext(selfDraw = false, isDealer = engine.players[pid].isDealer))
                if (r != null) { finishRound(pid, r, from); return }
            }
            val kong = opts.find { it.type == ClaimOption.Type.KONG }
            if (kong != null && ai.wantClaim(ClaimOption.Type.KONG, engine.lastTile, engine.players[pid].hand, engine.players[pid].melds)) {
                engine.applyKong(pid, engine.lastTile, from, false); enterDiscard(pid); return
            }
            val pong = opts.find { it.type == ClaimOption.Type.PONG }
            if (pong != null && ai.wantClaim(ClaimOption.Type.PONG, engine.lastTile, engine.players[pid].hand, engine.players[pid].melds)) {
                engine.applyPong(pid, engine.lastTile, from); enterDiscard(pid); return
            }
        }
        // 无人响应，下家摸牌
        nextDraw(from)
    }

    private fun nextDraw(from: Int) {
        val np = (from + 1) % 4
        val t = engine.draw(np)
        if (t == null) {
            resultText = "荒庄！本局流局"
            settleDetail = null
            lastFans = emptyList()
            screen = Screen.ROUND_OVER
            invalidate()
            return
        }
        enterDiscard(np)
    }

    private fun finishRound(winner: Int, result: WinResult, loser: Int) {
        val detail = engine.settle(winner, result, loser)
        settleDetail = detail
        lastFans = result.fans
        val who = engine.players[winner].name
        val bao = if (detail.loser >= 0 && result.context.selfDraw) " · ${engine.players[detail.loser].name}放杠包三家" else ""
        resultText = "$who ${if (result.context.selfDraw) "自摸" else "胡牌"} · ${detail.finalFan}番${if (detail.capped) "(封顶)" else ""}$bao"
        message = resultText
        screen = Screen.ROUND_OVER
        selectedIdx = -1
        invalidate()
    }

    // ---------------- 触摸 ----------------
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var touchDownIdx = -1
    private var sliding = false
    private var dragging = false
    private var handTh = 0f   // 手牌高度（手势阈值用），drawTable 时更新

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = event.x; touchDownY = event.y
                sliding = false; dragging = false; touchDownIdx = -1
                if (screen == Screen.PLAYING && engine.current == 0 && claimCtx == null) {
                    for ((idx, r) in handRects) {
                        if (r.contains(event.x.toInt(), event.y.toInt())) { touchDownIdx = idx; break }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (touchDownIdx < 0) return true
                val dy = event.y - touchDownY
                val dx = event.x - touchDownX
                if (!dragging && dy < -handTh * 0.55f && Math.abs(dx) < handTh * 0.8f) {
                    // 按住手牌上滑 → 直接出牌
                    sliding = true
                    onDiscard(0, engine.players[0].hand[touchDownIdx])
                    touchDownIdx = -1
                } else if (Math.abs(dx) > handTh * 0.8f && Math.abs(dx) > Math.abs(dy)) {
                    // 左右拖动 → 重排模式
                    dragging = true
                    dragIdx = touchDownIdx
                    dragX = event.x
                    invalidate()
                }
                if (dragging) {
                    dragX = event.x
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val x = event.x; val y = event.y
                if (sliding) { sliding = false; touchDownIdx = -1; return true }
                if (dragging) {
                    // 落位：把 dragIdx 的牌插到 dragInsert
                    val hand = engine.players[0].hand
                    if (dragIdx in hand.indices && dragInsert >= 0) {
                        val t = hand.removeAt(dragIdx)
                        val to = (if (dragInsert > dragIdx) dragInsert - 1 else dragInsert).coerceIn(0, hand.size)
                        hand.add(to, t)
                    }
                    dragging = false; dragIdx = -1; dragInsert = -1; touchDownIdx = -1
                    selectedIdx = -1
                    invalidate()
                    return true
                }
                // 按钮优先
                for ((label, r) in buttons) {
                    if (r.contains(x.toInt(), y.toInt())) { onButton(label); return true }
                }
                if (screen == Screen.PLAYING && engine.current == 0 && claimCtx == null) {
                    var hit = false
                    for ((idx, r) in handRects) {
                        if (r.contains(x.toInt(), y.toInt())) {
                            hit = true
                            if (idx == selectedIdx) {
                                onDiscard(0, engine.players[0].hand[idx])   // 已选中，再点一次出牌
                            } else {
                                selectedIdx = idx   // 选中，牌上移待出
                                message = "再点出牌 · 上滑快出 · 左右拖可理牌"
                            }
                            invalidate()
                            return true
                        }
                    }
                    if (!hit && selectedIdx >= 0) { selectedIdx = -1; invalidate() }
                }
            }
        }
        return true
    }

    private fun onButton(label: String) {
        when (label) {
            "简单" -> startGame(MahjongAI.Difficulty.EASY)
            "普通" -> startGame(MahjongAI.Difficulty.NORMAL)
            "困难" -> startGame(MahjongAI.Difficulty.HARD)
            "下一局" -> { roundNo++; startRound() }
            "返回菜单" -> { screen = Screen.MENU; invalidate() }
            "自摸" -> {
                engine.selfWinOptions(0)?.let { finishRound(0, it, -1) }
            }
            "暗杠" -> {
                val k = engine.concealedKongOptions(0)
                if (k.isNotEmpty()) { engine.applyConcealedKong(0, k[0]); enterDiscard(0) }
            }
            "过" -> advanceClaim()
            "碰" -> doClaim(ClaimOption.Type.PONG)
            "杠" -> doClaim(ClaimOption.Type.KONG)
            "胡" -> doClaim(ClaimOption.Type.WIN)
        }
    }

    private fun doClaim(type: ClaimOption.Type) {
        handler.removeCallbacks(claimTimeout)
        val ctx = claimCtx ?: return
        val pid = ctx.order[ctx.index]
        if (type == ClaimOption.Type.WIN) {
            val probe = ArrayList(engine.players[pid].hand).apply { add(engine.lastTile) }
            val r = WinChecker.check(probe, WinContext(selfDraw = false, isDealer = engine.players[pid].isDealer))
            if (r != null) { claimCtx = null; finishRound(pid, r, ctx.from); return }
        }
        when (type) {
            ClaimOption.Type.PONG -> { engine.applyPong(pid, engine.lastTile, ctx.from); claimCtx = null; enterDiscard(pid) }
            ClaimOption.Type.KONG -> { engine.applyKong(pid, engine.lastTile, ctx.from, false); claimCtx = null; enterDiscard(pid) }
            else -> advanceClaim()
        }
    }

    private fun advanceClaim() {
        handler.removeCallbacks(claimTimeout)
        val ctx = claimCtx ?: return
        claimCtx = null
        resolveResponses(ctx.responses, ctx.order, ctx.index + 1, ctx.from)
    }
}
