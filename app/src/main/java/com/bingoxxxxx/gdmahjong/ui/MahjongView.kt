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

    // 点击热区
    private val buttons = ArrayList<Pair<String, Rect>>()
    private val handRects = ArrayList<Pair<Int, Rect>>()
    private var selectedTile = -1
    private var claimCtx: ClaimCtx? = null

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
        // 对家(2) 手牌背面
        val topHand = engine.players[2].hand.size
        val startX2 = w / 2 - topHand * smallW / 2
        for (i in 0 until topHand) drawTileBack(canvas, startX2 + i * smallW, h * 0.11f, smallW, smallH)
        // 左家(3) 竖排
        val leftHand = engine.players[3].hand.size
        for (i in 0 until leftHand) drawTileBack(canvas, w * 0.012f, h * 0.20f + i * smallH * 0.55f, smallW, smallH)
        // 右家(1) 竖排
        val rightHand = engine.players[1].hand.size
        for (i in 0 until rightHand) drawTileBack(canvas, w - w * 0.012f - smallW, h * 0.20f + i * smallH * 0.55f, smallW, smallH)

        // 牌河（四家弃牌）
        drawRiver(canvas, w, h)

        // 各家副露（简化显示在两侧）
        drawMelds(canvas, w, h, smallW, smallH)

        // 玩家手牌
        val hand = engine.players[0].hand
        val tw = Math.min(w / 15.5f, h / 7.2f); val th = tw * 1.38f
        val totalW = hand.size * tw
        val sx = w / 2 - totalW / 2
        val sy = h - th - h * 0.02f
        for (i in hand.indices) {
            val t = hand[i]
            val lift = if (t == selectedTile) th * 0.12f else 0f
            drawTile(canvas, sx + i * tw, sy - lift, tw, th, t)
            handRects.add(t to Rect((sx + i * tw).toInt(), (sy - lift - th * 0.2f).toInt(), (sx + (i + 1) * tw).toInt(), (sy + th).toInt()))
        }

        // 操作按钮
        drawActionButtons(canvas, w, h)
    }

    private fun drawRiver(canvas: Canvas, w: Float, h: Float) {
        val cx = w / 2; val cy = h * 0.47f
        val dw = w * 0.026f; val dh = dw * 1.35f
        // 四家弃牌按行铺开
        val discards = engine.players
        val positions = arrayOf(
            Pair(cx - dw * 6f, cy + dh * 1.6f),   // 玩家0 下
            Pair(cx + dw * 2f, cy - dh * 2.2f),   // 右家1 上偏右
            Pair(cx - dw * 6f, cy - dh * 3.4f),   // 对家2 上
            Pair(cx - dw * 11f, cy - dh * 2.2f)   // 左家3 上偏左
        )
        for (pid in 0..3) {
            val list = discards[pid].discards
            val (bx, by) = positions[pid]
            for (i in list.indices) {
                val col = i % 8; val row = i / 8
                drawTile(canvas, bx + col * dw * 1.05f, by + row * dh * 1.05f, dw, dh, list[i], 0.82f)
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
        val bx = w * 0.74f; val by = h * 0.36f
        val bw = w * 0.085f; val bh = h * 0.12f; val gap = h * 0.135f

        if (claimCtx != null) {
            val opts = claimCtx!!.responses[claimCtx!!.order[claimCtx!!.index]] ?: emptyList()
            var i = 0
            for (o in opts) {
                val label = when (o.type) { ClaimOption.Type.WIN -> "胡"; ClaimOption.Type.KONG -> "杠"; ClaimOption.Type.PONG -> "碰"; else -> "过" }
                val y = by + i * gap
                btnPaint.color = when (o.type) { ClaimOption.Type.WIN -> Color.rgb(230, 90, 80); ClaimOption.Type.KONG -> Color.rgb(120, 170, 230); ClaimOption.Type.PONG -> Color.rgb(240, 200, 90); else -> Color.GRAY }
                drawButton(canvas, label, bx, y, bw, bh)
                buttons.add(label to Rect(bx.toInt(), y.toInt(), (bx + bw).toInt(), (y + bh).toInt()))
                i++
            }
            val y = by + i * gap
            btnPaint.color = Color.GRAY
            drawButton(canvas, "过", bx, y, bw, bh)
            buttons.add("过" to Rect(bx.toInt(), y.toInt(), (bx + bw).toInt(), (y + bh).toInt()))
            return
        }

        // 自己回合：自摸 / 暗杠 / 出牌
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
            btnPaint.color = Color.rgb(250, 230, 160)
            drawButton(canvas, "出牌", bx, by + gap * 2, bw, bh)
            buttons.add("出牌" to Rect(bx.toInt(), (by + gap * 2).toInt(), (bx + bw).toInt(), (by + gap * 2 + bh).toInt()))
        }
    }

    private fun drawResult(canvas: Canvas, w: Float, h: Float) {
        paint.color = Color.argb(210, 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, paint)
        textPaint.textSize = h * 0.075f
        textPaint.color = Color.WHITE
        canvas.drawText(resultText, w / 2, h * 0.36f, textPaint)
        textPaint.textSize = h * 0.030f
        textPaint.color = Color.rgb(255, 220, 140)
        canvas.drawText("你的积分：${engine.players[0].score}", w / 2, h * 0.50f, textPaint)
        btnPaint.color = Color.rgb(230, 180, 60)
        drawButton(canvas, "下一局", w / 2 - w * 0.09f, h * 0.62f, w * 0.18f, h * 0.14f)
        buttons.add("下一局" to Rect((w / 2 - w * 0.09f).toInt(), (h * 0.62f).toInt(), (w / 2 + w * 0.09f).toInt(), (h * 0.76f).toInt()))
        drawButton(canvas, "返回菜单", w / 2 - w * 0.09f, h * 0.79f, w * 0.18f, h * 0.10f)
        buttons.add("返回菜单" to Rect((w / 2 - w * 0.09f).toInt(), (h * 0.79f).toInt(), (w / 2 + w * 0.09f).toInt(), (h * 0.89f).toInt()))
    }

    // ---------------- 牌绘制（真实麻将图案，纯 Canvas 绘制） ----------------
    private fun drawTile(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, tile: Int, alpha: Float = 1f) {
        val a = (255 * alpha).toInt()
        tileFace.alpha = a
        val r = RectF(x, y, x + w, y + h)
        canvas.drawRoundRect(r, w * 0.12f, w * 0.12f, tileFace)
        paint.alpha = 255
        paint.style = Paint.Style.STROKE
        paint.color = if (tile == Tiles.JOKER) Color.rgb(210, 60, 50) else Color.rgb(90, 90, 90)
        paint.strokeWidth = if (tile == Tiles.JOKER) Math.max(2f, w * 0.05f) else 1f
        canvas.drawRoundRect(r, w * 0.12f, w * 0.12f, paint)
        paint.style = Paint.Style.FILL

        val pad = w * 0.11f
        val ix = x + pad; val iy = y + h * 0.07f
        val iw = w - pad * 2; val ih = h * 0.86f
        when {
            tile == Tiles.JOKER -> drawZhong(canvas, ix, iy, iw, ih, a)
            tile < 9 -> drawWan(canvas, tile + 1, ix, iy, iw, ih, a)
            tile < 18 -> drawTiao(canvas, tile - 8, ix, iy, iw, ih, a)
            tile < 27 -> drawTong(canvas, tile - 17, ix, iy, iw, ih, a)
            else -> drawHonor(canvas, tile - 27, ix, iy, iw, ih, a)
        }
        textPaint.alpha = 255
        paint.alpha = 255
    }

    /** 红中（癞子）：红色书法"中"，牌框已加红边 */
    private fun drawZhong(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, a: Int) {
        textPaint.alpha = a
        textPaint.color = Color.rgb(200, 32, 28)
        textPaint.textSize = h * 0.9f
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("中", x + w / 2, y + h * 0.84f, textPaint)
        textPaint.alpha = 255
    }

    /** 万子：上方蓝色中文数字，下方红色"萬" */
    private fun drawWan(canvas: Canvas, rank: Int, x: Float, y: Float, w: Float, h: Float, a: Int) {
        textPaint.alpha = a
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = Color.rgb(25, 60, 150)
        textPaint.textSize = h * 0.52f
        canvas.drawText(Tiles.CN_NUM[rank], x + w / 2, y + h * 0.54f, textPaint)
        textPaint.color = Color.rgb(188, 38, 32)
        textPaint.textSize = h * 0.36f
        canvas.drawText("萬", x + w / 2, y + h * 0.96f, textPaint)
        textPaint.alpha = 255
    }

    /** 条子：1条画孔雀，2-9条画竹节阵列 */
    private fun drawTiao(canvas: Canvas, rank: Int, x: Float, y: Float, w: Float, h: Float, a: Int) {
        if (rank == 1) { drawBird(canvas, x, y, w, h, a); return }
        val pts = layout(rank)
        val bw = w * (if (rank <= 3) 0.32f else if (rank <= 6) 0.26f else 0.2f)
        val bh = h * (if (rank <= 3) 0.26f else if (rank <= 6) 0.2f else 0.15f)
        for ((nx, ny) in pts) {
            val middle = rank == 5 && nx == 0.5f && ny == 0.5f
            drawBamboo(canvas, x + nx * w, y + ny * h, bw, bh, a, middle)
        }
    }

    private fun drawBamboo(canvas: Canvas, cx: Float, cy: Float, bw: Float, bh: Float, a: Int, red: Boolean) {
        paint.alpha = a
        paint.style = Paint.Style.FILL
        paint.color = if (red) Color.rgb(198, 42, 38) else Color.rgb(35, 132, 68)
        canvas.drawRoundRect(RectF(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2), bw * 0.35f, bw * 0.35f, paint)
        paint.color = Color.rgb(16, 92, 44)
        paint.strokeWidth = Math.max(1f, bw * 0.11f)
        paint.style = Paint.Style.STROKE
        canvas.drawLine(cx - bw * 0.42f, cy - bh * 0.26f, cx + bw * 0.42f, cy - bh * 0.26f, paint)
        canvas.drawLine(cx - bw * 0.42f, cy + bh * 0.26f, cx + bw * 0.42f, cy + bh * 0.26f, paint)
        paint.style = Paint.Style.FILL
        paint.alpha = 255
    }

    /** 1条：孔雀（简化）：绿身、头、黄喙、彩色尾羽、眼睛 */
    private fun drawBird(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, a: Int) {
        val cx = x + w / 2; val cy = y + h * 0.56f
        paint.alpha = a
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(32, 126, 66)
        canvas.drawOval(RectF(cx - w * 0.30f, cy - h * 0.02f, cx + w * 0.18f, cy + h * 0.34f), paint)
        paint.color = Color.rgb(20, 104, 54)
        canvas.drawCircle(cx + w * 0.16f, cy - h * 0.06f, w * 0.15f, paint)
        paint.color = Color.rgb(235, 165, 40)
        val beak = Path().apply {
            moveTo(cx + w * 0.27f, cy - h * 0.08f)
            lineTo(cx + w * 0.45f, cy - h * 0.01f)
            lineTo(cx + w * 0.27f, cy + h * 0.05f)
            close()
        }
        canvas.drawPath(beak, paint)
        paint.strokeWidth = Math.max(1.5f, w * 0.055f)
        paint.style = Paint.Style.STROKE
        val tail = intArrayOf(Color.rgb(220, 48, 42), Color.rgb(28, 88, 178), Color.rgb(232, 172, 38))
        for (i in 0..2) {
            paint.color = tail[i]
            canvas.drawLine(cx - w * 0.18f, cy + h * 0.12f, cx - w * 0.42f, cy - h * (0.10f + i * 0.11f), paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(0, 0, 0)
        canvas.drawCircle(cx + w * 0.2f, cy - h * 0.09f, w * 0.035f, paint)
        paint.alpha = 255
    }

    /** 筒子：1筒大同心圆，2-9筒铜钱圆阵列 */
    private fun drawTong(canvas: Canvas, rank: Int, x: Float, y: Float, w: Float, h: Float, a: Int) {
        if (rank == 1) {
            val cols = intArrayOf(Color.rgb(30, 82, 172), Color.rgb(244, 240, 230), Color.rgb(198, 42, 38), Color.rgb(244, 240, 230), Color.rgb(30, 128, 66))
            val fr = floatArrayOf(1f, 0.82f, 0.64f, 0.44f, 0.24f)
            val rad = Math.min(w, h) * 0.4f
            paint.alpha = a; paint.style = Paint.Style.FILL
            for (i in cols.indices) { paint.color = cols[i]; canvas.drawCircle(x + w / 2, y + h / 2, rad * fr[i], paint) }
            paint.alpha = 255
            return
        }
        val pts = layout(rank)
        val rad = Math.min(w, h) * (if (rank <= 3) 0.16f else if (rank <= 6) 0.13f else 0.1f)
        for ((nx, ny) in pts) {
            val col = if ((nx * 10).toInt() % 2 == 0) Color.rgb(30, 82, 172) else Color.rgb(190, 45, 40)
            drawCoin(canvas, x + nx * w, y + ny * h, rad, col, a)
        }
    }

    private fun drawCoin(canvas: Canvas, cx: Float, cy: Float, rad: Float, color: Int, a: Int) {
        paint.alpha = a; paint.style = Paint.Style.FILL
        paint.color = color; canvas.drawCircle(cx, cy, rad, paint)
        paint.color = Color.rgb(252, 250, 242); canvas.drawCircle(cx, cy, rad * 0.62f, paint)
        paint.color = color; canvas.drawCircle(cx, cy, rad * 0.3f, paint)
        paint.alpha = 255
    }

    /** 字牌：东南西北书法字、發、白板 */
    private fun drawHonor(canvas: Canvas, idx: Int, x: Float, y: Float, w: Float, h: Float, a: Int) {
        when (idx) {
            0, 1, 2, 3 -> {
                textPaint.alpha = a; textPaint.color = Color.rgb(24, 48, 122)
                textPaint.textSize = h * 0.82f; textPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(Tiles.HONOR_NAMES[idx], x + w / 2, y + h * 0.82f, textPaint)
                textPaint.alpha = 255
            }
            4 -> drawZhong(canvas, x, y, w, h, a)
            5 -> {
                textPaint.alpha = a; textPaint.color = Color.rgb(24, 116, 52)
                textPaint.textSize = h * 0.82f; textPaint.textAlign = Paint.Align.CENTER
                canvas.drawText("發", x + w / 2, y + h * 0.82f, textPaint)
                textPaint.alpha = 255
            }
            else -> { // 白板：蓝色双线方框
                paint.alpha = a; paint.style = Paint.Style.STROKE
                paint.color = Color.rgb(34, 82, 162); paint.strokeWidth = Math.max(2f, w * 0.05f)
                canvas.drawRect(RectF(x + w * 0.16f, y + h * 0.16f, x + w * 0.84f, y + h * 0.84f), paint)
                paint.strokeWidth = 1f
                canvas.drawRect(RectF(x + w * 0.24f, y + h * 0.23f, x + w * 0.76f, y + h * 0.77f), paint)
                paint.style = Paint.Style.FILL; paint.alpha = 255
            }
        }
    }

    /** 点数布局：返回归一化坐标（列,行） */
    private fun layout(n: Int): List<Pair<Float, Float>> = when (n) {
        1 -> listOf(0.5f to 0.5f)
        2 -> listOf(0.5f to 0.27f, 0.5f to 0.73f)
        3 -> listOf(0.5f to 0.2f, 0.5f to 0.5f, 0.5f to 0.8f)
        4 -> listOf(0.3f to 0.28f, 0.7f to 0.28f, 0.3f to 0.72f, 0.7f to 0.72f)
        5 -> listOf(0.3f to 0.24f, 0.7f to 0.24f, 0.5f to 0.5f, 0.3f to 0.76f, 0.7f to 0.76f)
        6 -> listOf(0.3f to 0.2f, 0.7f to 0.2f, 0.3f to 0.5f, 0.7f to 0.5f, 0.3f to 0.8f, 0.7f to 0.8f)
        7 -> listOf(0.5f to 0.12f, 0.3f to 0.38f, 0.7f to 0.38f, 0.3f to 0.62f, 0.7f to 0.62f, 0.3f to 0.86f, 0.7f to 0.86f)
        8 -> listOf(0.3f to 0.15f, 0.7f to 0.15f, 0.3f to 0.38f, 0.7f to 0.38f, 0.3f to 0.62f, 0.7f to 0.62f, 0.3f to 0.85f, 0.7f to 0.85f)
        9 -> listOf(0.25f to 0.17f, 0.5f to 0.17f, 0.75f to 0.17f, 0.25f to 0.5f, 0.5f to 0.5f, 0.75f to 0.5f, 0.25f to 0.83f, 0.5f to 0.83f, 0.75f to 0.83f)
        else -> emptyList()
    }

    private fun drawTileBack(canvas: Canvas, x: Float, y: Float, w: Float, h: Float) {
        tileBack.alpha = 255
        val r = RectF(x, y, x + w, y + h)
        canvas.drawRoundRect(r, w * 0.12f, w * 0.12f, tileBack)
        paint.style = Paint.Style.STROKE
        paint.color = Color.rgb(180, 220, 200)
        paint.strokeWidth = 1f
        canvas.drawRoundRect(r, w * 0.12f, w * 0.12f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawButton(canvas: Canvas, label: String, x: Float, y: Float, w: Float, h: Float) {
        val r = RectF(x, y, x + w, y + h)
        canvas.drawRoundRect(r, h * 0.18f, h * 0.18f, btnPaint)
        btnText.textSize = h * 0.42f
        canvas.drawText(label, x + w / 2, y + h * 0.64f, btnText)
    }

    // ---------------- 流程控制 ----------------
    private fun startGame(level: MahjongAI.Difficulty) {
        difficulty = level
        ai = MahjongAI(level)
        roundNo = 1
        engine.players.forEach { it.score = 0 }
        startRound()
    }

    private fun startRound() {
        engine.startRound((roundNo - 1) % 4)
        screen = Screen.PLAYING
        claimCtx = null
        selectedTile = -1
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
        selectedTile = -1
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
                message = "你可以碰/杠/胡，或选择过"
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
            screen = Screen.ROUND_OVER
            invalidate()
            return
        }
        enterDiscard(np)
    }

    private fun finishRound(winner: Int, result: WinResult, loser: Int) {
        engine.settle(winner, result, loser)
        val who = engine.players[winner].name
        resultText = "$who ${if (result.context.selfDraw) "自摸" else "胡牌"} · ${result.fanNames} · ${result.totalFan}番"
        message = resultText
        screen = Screen.ROUND_OVER
        selectedTile = -1
        invalidate()
    }

    // ---------------- 触摸 ----------------
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_UP) return true
        val x = event.x; val y = event.y

        // 按钮优先
        for ((label, r) in buttons) {
            if (r.contains(x.toInt(), y.toInt())) { onButton(label); return true }
        }
        if (screen == Screen.PLAYING && engine.current == 0 && claimCtx == null) {
            for ((tile, r) in handRects) {
                if (r.contains(x.toInt(), y.toInt())) {
                    selectedTile = if (selectedTile == tile) -1 else tile
                    invalidate()
                    return true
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
            "出牌" -> {
                if (selectedTile >= 0) { onDiscard(0, selectedTile) }
                else { message = "请先点选一张手牌"; invalidate() }
            }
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
        val ctx = claimCtx ?: return
        claimCtx = null
        resolveResponses(ctx.responses, ctx.order, ctx.index + 1, ctx.from)
    }
}
