package com.bingoxxxxx.gdmahjong.ui
import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.bingoxxxxx.gdmahjong.game.*
import org.json.JSONArray
import org.json.JSONObject
class MahjongView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
    val role: Int = 0, val roomCode: String? = null, val guestSeat: Int = 2
) : View(context, attrs) {
    private enum class Screen { MENU, PLAYING, ROUND_OVER }
    private var screen = Screen.MENU
    private var difficulty = MahjongAI.Difficulty.NORMAL
    private var engine = GameEngine()
    private var ai = MahjongAI(difficulty)
    private val handler = Handler(Looper.getMainLooper())
    private var roundNo = 1
    private var message = "选择难度开始游戏"
    private var resultText = ""
    private var settleDetail: SettleDetail? = null
    private var lastFans: List<Fan> = emptyList()
    private val buttons = ArrayList<Pair<String, Rect>>()
    private val handRects = ArrayList<Pair<Int, Rect>>()   
    private var selectedIdx = -1      
    private var dragIdx = -1          
    private var dragX = 0f            
    private var dragInsert = -1       
    private var claimCtx: ClaimCtx? = null
    private var claimOpen = false      
    private var claimDeadline = 0L     
    private var newTileIdx = -1        
    private var roundGen = 0           
    private val claimTimeout: Runnable = Runnable {
        val ctx: ClaimCtx = claimCtx ?: return@Runnable
        if (role == 2) {
            handler.removeCallbacks(claimTimeout)
            claimCtx = null; claimOpen = false
            sendCmd(JSONObject().put("t", "claim").put("act", "skip"))
            message = "超时自动跳过"
            invalidate()
            return@Runnable
        }
        claimCtx = null
        claimOpen = false
        message = "超时自动跳过"
        resolveResponses(ctx.responses, ctx.order, ctx.index + 1, ctx.from, skipDelay = false)
    }
    private var netActive = false
    private var lastVer = -1L
    private var snapGot = false
    private var guestJoined = false
    private var guestName = "对方"
    private var guestPollFails = 0
    private var guestFirstHi = true
    private var snapDifficulty = "NORMAL"
    private var myNetName = "手机客人" + (10..99).random()
    private var cmdSeq = 0
    private var pingTick = 0
    private var lastFlushMs = 0L
    private var lastSfxSeq = 0
    private var optimistic = -1
    private var optimisticAt = 0L
    private class PendingCmd(val s: Int, val o: JSONObject)
    private val pendingCmds = java.util.Collections.synchronizedList(ArrayList<PendingCmd>())
    private var remoteClaimCtx: ClaimCtx? = null
    private val remoteClaimTimeout = Runnable {
        val ctx = remoteClaimCtx ?: return@Runnable
        remoteClaimCtx = null
        message = "$guestName 超时跳过"
        resolveResponses(ctx.responses, ctx.order, ctx.index + 1, ctx.from, skipDelay = false)
    }
    private class DiscardAnim(
        val tile: Int, val sx: Float, val sy: Float, val ex: Float, val ey: Float,
        val startMs: Long, val dur: Long = 380L, val fromIdx: Int = -1
    )
    private var discardAnim: DiscardAnim? = null
    private var aiThinkUntil = 0L
    private var aiThinkPid = -1
    private var aiThinkDur = 8000L
    private var aiBarGhostPid = -1
    private var aiBarGhostUntil = 0L
    private var aiBarGhostDur = 0L
    private var aiPending: Runnable? = null
    private var settingsOpen = false
    private var recordsOpen = false
    private var trainingMode = false
    private data class ClaimCtx(val responses: Map<Int, List<ClaimOption>>, val order: List<Int>, var index: Int, val from: Int)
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
        Sfx.init(context)
        if (role == 2) {
            // 客人直接进牌桌等待主机同步，不再经过难度选择
            screen = Screen.PLAYING
            message = "已加入 · 等待主机同步…"
            startNet()
        }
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
        if (diceUntil > SystemClock.elapsedRealtime()) {
            drawDiceOverlay(canvas, w, h)
            postInvalidateDelayed(50)
        }
    }
    private fun drawDiceOverlay(canvas: Canvas, w: Float, h: Float) {
        paint.color = Color.argb(170, 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, paint)
        val now = SystemClock.elapsedRealtime()
        val done = now > diceUntil - 900
        val sz = w * 0.075f
        val gy = h * 0.42f
        val shake = if (done) 0f else ((now / 60) % 2 * 2 - 1) * h * 0.006f
        val d1 = if (done) ((diceN + 1) / 2).coerceIn(1, 6) else (1..6).random()
        val d2 = if (done) (diceN - d1).coerceIn(1, 6) else (1..6).random()
        drawDie(canvas, w / 2 - sz - sz * 0.15f, gy + shake, sz, d1)
        drawDie(canvas, w / 2 + sz * 0.15f, gy - shake, sz, d2)
        textPaint.textSize = h * 0.032f
        textPaint.color = Color.rgb(255, 230, 150)
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(if (done) "骰子 $diceN 点 · ${if (role == 2 && diceFirst == 2) "你" else seatName(diceFirst)} 先出牌" else "掷骰中…", w / 2, gy - sz * 0.75f, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
    }
    private fun drawDie(canvas: Canvas, x: Float, y: Float, s: Float, n: Int) {
        paint.color = Color.rgb(245, 242, 232)
        canvas.drawRoundRect(RectF(x, y, x + s, y + s), s * 0.2f, s * 0.2f, paint)
        paint.color = Color.rgb(201, 185, 138)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = s * 0.04f
        canvas.drawRoundRect(RectF(x, y, x + s, y + s), s * 0.2f, s * 0.2f, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(51, 51, 51)
        val o = s * 0.27f; val c = s / 2f
        val pts: List<Pair<Float, Float>> = when (n) {
            1 -> listOf(c to c)
            2 -> listOf(o to o, s - o to s - o)
            3 -> listOf(o to o, c to c, s - o to s - o)
            4 -> listOf(o to o, s - o to o, o to s - o, s - o to s - o)
            5 -> listOf(o to o, s - o to o, c to c, o to s - o, s - o to s - o)
            else -> listOf(o to o, s - o to o, o to c, s - o to c, o to s - o, s - o to s - o)
        }
        for ((qx, qy) in pts) canvas.drawCircle(x + qx, y + qy, s * 0.09f, paint)
    }
    private fun drawMenu(canvas: Canvas, w: Float, h: Float) {
        btnPaint.color = Color.argb(26, 255, 255, 255)
        canvas.drawRoundRect(RectF(w * 0.04f, h * 0.05f, w * 0.96f, h * 0.92f), h * 0.03f, h * 0.03f, btnPaint)
        val tw = w * 0.07f; val th = tw * 1.36f
        val deco = listOf("中" to Color.rgb(198, 52, 44), "發" to Color.rgb(32, 118, 74), "北" to Color.rgb(28, 96, 60))
        val cx0 = w / 2 - (deco.size * (tw + 8) - 8) / 2
        val ty = h * 0.10f
        textPaint.style = Paint.Style.FILL
        deco.forEachIndexed { i, (g, c) ->
            val x = cx0 + i * (tw + 8)
            btnPaint.color = Color.WHITE
            canvas.drawRoundRect(RectF(x, ty, x + tw, ty + th), tw * 0.16f, tw * 0.16f, btnPaint)
            btnPaint.color = c
            canvas.drawRoundRect(RectF(x + tw * 0.06f, ty + tw * 0.06f, x + tw - tw * 0.06f, ty + th - tw * 0.06f), tw * 0.12f, tw * 0.12f, btnPaint)
            textPaint.textSize = tw * 0.5f
            textPaint.color = Color.WHITE
            canvas.drawText(g, x + tw / 2, ty + th / 2 + tw * 0.17f, textPaint)
        }
        textPaint.textSize = h * 0.075f
        textPaint.color = Color.rgb(255, 214, 100)
        canvas.drawText("广东麻将 · 红中癞子", w / 2, h * 0.27f, textPaint)
        textPaint.textSize = h * 0.036f
        textPaint.color = Color.rgb(222, 234, 222)
        canvas.drawText("选择电脑难度", w / 2, h * 0.35f, textPaint)
        val levels = listOf("简单", "普通", "困难")
        val descs = listOf("随机出牌 · 轻松上手", "靠搭子决策 · 有来有回", "算进张做清一色 · 会防守")
        val bw = w * 0.20f; val bh = h * 0.20f; val gap = w * 0.03f
        val startX = (w - (bw * 3 + gap * 2)) / 2
        for (i in levels.indices) {
            val x = startX + i * (bw + gap); val y = h * 0.46f
            btnPaint.color = when (i) { 0 -> Color.rgb(120, 200, 140); 1 -> Color.rgb(230, 190, 80); else -> Color.rgb(220, 110, 90) }
            drawButton(canvas, levels[i], x, y, bw, bh)
            textPaint.textSize = h * 0.024f
            textPaint.color = Color.argb(210, 255, 255, 255)
            canvas.drawText(descs[i], x + bw / 2, y + bh + h * 0.045f, textPaint)
            buttons.add(levels[i] to Rect(x.toInt(), y.toInt(), (x + bw).toInt(), (y + bh).toInt()))
        }
        textPaint.textSize = h * 0.024f
        textPaint.color = Color.argb(120, 255, 255, 255)
        canvas.drawText("按返回键回到主页", w / 2, h * 0.86f, textPaint)
    }
    private fun drawTable(canvas: Canvas, w: Float, h: Float) {
        smallText.textSize = h * 0.035f
        smallText.color = Color.WHITE
        canvas.drawText("第 $roundNo 局   难度:${if (role == 2) "联机对战" else difficulty.name}   庄家:${seatName(engine.dealer)}   余牌:${engine.wall.size}   积分:${fmt(engine.players[0].score)}", w * 0.02f, h * 0.045f, smallText)
        textPaint.textSize = h * 0.032f
        textPaint.color = Color.rgb(255, 230, 150)
        canvas.drawText(message, w / 2, h * 0.095f, textPaint)
        val nowMs = SystemClock.elapsedRealtime()
        val barPid: Int
        val barUntil: Long
        val barDur: Long
        if (aiThinkPid >= 0 && nowMs < aiThinkUntil) {
            barPid = aiThinkPid; barUntil = aiThinkUntil; barDur = aiThinkDur
        } else if (aiBarGhostPid >= 0 && nowMs < aiBarGhostUntil && aiThinkPid < 0) {
            barPid = aiBarGhostPid; barUntil = aiBarGhostUntil; barDur = aiBarGhostDur
        } else { barPid = -1; barUntil = 0; barDur = 1 }
        if (screen == Screen.PLAYING && barPid >= 0 && !claimOpen) {
            val left = ((barUntil - nowMs) / barDur.toFloat()).coerceIn(0f, 1f)
            val smallW = w * 0.030f
            val pad = w * 0.012f
            paint.color = Color.argb(150, 0, 0, 0)
            when (barPid) {
                2 -> {
                    val bw2 = w * 0.20f; val bh2 = h * 0.016f
                    val bx = w * 0.40f; val by = h * 0.11f + smallW * 1.35f + h * 0.018f
                    canvas.drawRoundRect(RectF(bx, by, bx + bw2, by + bh2), bh2 / 2, bh2 / 2, paint)
                    paint.color = Color.rgb(255, 205, 90)
                    canvas.drawRoundRect(RectF(bx, by, bx + bw2 * left, by + bh2), bh2 / 2, bh2 / 2, paint)
                }
                3 -> {
                    val thick = w * 0.014f; val len = h * 0.20f
                    val bx = pad + smallW + w * 0.02f; val by = h * 0.22f
                    canvas.drawRoundRect(RectF(bx, by, bx + thick, by + len), thick / 2, thick / 2, paint)
                    paint.color = Color.rgb(255, 205, 90)
                    canvas.drawRoundRect(RectF(bx, by, bx + thick, by + len * left), thick / 2, thick / 2, paint)
                }
                else -> {
                    val thick = w * 0.014f; val len = h * 0.20f
                    val bx = w - pad - smallW - w * 0.02f - thick; val by = h * 0.22f
                    canvas.drawRoundRect(RectF(bx, by, bx + thick, by + len), thick / 2, thick / 2, paint)
                    paint.color = Color.rgb(255, 205, 90)
                    canvas.drawRoundRect(RectF(bx, by, bx + thick, by + len * left), thick / 2, thick / 2, paint)
                }
            }
            postInvalidateOnAnimation()
        }
        val smallW = w * 0.030f; val smallH = smallW * 1.35f
        val smallGap = smallW * 1.24f
        val topHand = engine.players[2].hand
        val startX2 = w / 2 - ((topHand.size - 1) * smallGap + smallW) / 2
        for (i in topHand.indices) {
            if (trainingMode) drawTile(canvas, startX2 + i * smallGap, h * 0.11f, smallW, smallH, topHand[i], 1f)
            else drawTileBack(canvas, startX2 + i * smallGap, h * 0.11f, smallW, smallH)
        }
        val leftHand = engine.players[3].hand
        for (i in leftHand.indices) {
            val cx3 = w * 0.012f + smallH / 2f
            val cy3 = h * 0.20f + i * smallH * 0.66f + smallH / 2f
            canvas.save()
            canvas.rotate(90f, cx3, cy3)
            if (trainingMode) drawTile(canvas, cx3 - smallW / 2f, cy3 - smallH / 2f, smallW, smallH, leftHand[i], 1f)
            else drawTileBack(canvas, cx3 - smallW / 2f, cy3 - smallH / 2f, smallW, smallH)
            canvas.restore()
        }
        val rightHand = engine.players[1].hand
        for (i in rightHand.indices) {
            val cx1 = w - w * 0.012f - smallH / 2f
            val cy1 = h * 0.20f + i * smallH * 0.66f + smallH / 2f
            canvas.save()
            canvas.rotate(-90f, cx1, cy1)
            if (trainingMode) drawTile(canvas, cx1 - smallW / 2f, cy1 - smallH / 2f, smallW, smallH, rightHand[i], 1f)
            else drawTileBack(canvas, cx1 - smallW / 2f, cy1 - smallH / 2f, smallW, smallH)
            canvas.restore()
        }
        drawRiver(canvas, w, h)
        drawMelds(canvas, w, h, smallW, smallH)
        val hand = engine.players[0].hand
        val baseTw = Math.min(w / 17.5f, h / 7.2f)
        val melds0 = engine.players[0].melds
        val isNew = newTileIdx == hand.size - 1 && newTileIdx >= 0
        val hideIdx = discardAnim?.fromIdx ?: -1
        val nMain0 = if (isNew) hand.size - 1 else hand.size
        val mw0 = baseTw * 0.92f; val mstep0 = mw0 * 1.14f
        val meldsW = melds0.sumOf { m -> ((if (m.isKong) 4.0 else 3.0) * mstep0 + mw0 * 0.5) }.toFloat()
        val areaStart = if (melds0.isEmpty()) w * 0.02f else w * 0.012f + smallW + w * 0.018f + meldsW + baseTw * 0.4f
        val areaEnd = w * 0.98f
        var tw = baseTw * 0.8f
        var tgap = tw * 1.20f
        var th = tw * 1.38f
        val extraW = if (isNew) tw * 0.55f else 0f
        fun mainW(): Float = if (nMain0 > 0) (nMain0 - 1) * tgap + tw else 0f
        while (mainW() + extraW > areaEnd - areaStart && tgap > tw * 1.02f) { tgap *= 0.93f }
        while (mainW() + extraW > areaEnd - areaStart && tw > baseTw * 0.5f) { tw *= 0.92f; th = tw * 1.38f; tgap = tw * 1.10f }
        val sy = h - th - h * 0.02f
        handTh = th
        val extraX = if (isNew) tw * 0.55f else 0f
        val totalW = mainW()
        val centerX = if (melds0.isEmpty()) w / 2 else (areaStart + areaEnd) / 2f
        val sx = centerX - totalW / 2
        if (melds0.isNotEmpty()) {
            val mh = mw0 * 1.35f
            val my = sy + th - mh
            var mx = w * 0.012f + smallW + w * 0.018f
            for (m in melds0) {
                val n = if (m.isKong) 4 else 3
                for (k in 0 until n) drawTile(canvas, mx + k * mstep0, my, mw0, mh, m.tile, 0.95f)
                mx += n * mstep0 + mw0 * 0.5f
            }
        }
        if (dragIdx in hand.indices) {
            val n = hand.size - 1
            val totalNo = (n - 1) * tgap + tw + tgap
            val sx2 = centerX - totalNo / 2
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
            for (i in 0 until nMain0) {
                if (i == hideIdx) continue
                val lift = if (i == selectedIdx) th * 0.12f else 0f
                drawTile(canvas, sx + i * tgap, sy - lift, tw, th, hand[i])
                handRects.add(i to Rect((sx + i * tgap).toInt(), (sy - lift - th * 0.2f).toInt(), (sx + i * tgap + tw).toInt(), (sy + th).toInt()))
            }
            if (isNew && hideIdx != hand.size - 1) {
                val nx = sx + totalW + tw * 0.55f
                val lift = if (selectedIdx == hand.size - 1) th * 0.12f else 0f
                drawTile(canvas, nx, sy - lift, tw, th, hand[hand.size - 1])
                handRects.add(hand.size - 1 to Rect(nx.toInt(), (sy - lift - th * 0.2f).toInt(), (nx + tw).toInt(), (sy + th).toInt()))
            }
        }
        drawActionButtons(canvas, w, h)
        discardAnim?.let { a ->
            val p = ((SystemClock.elapsedRealtime() - a.startMs).toFloat() / a.dur).coerceIn(0f, 1f)
            val ease = 1 - (1 - p) * (1 - p)   
            val fx = a.sx + (a.ex - a.sx) * ease
            val fy = a.sy + (a.ey - a.sy) * ease - th * 0.25f * Math.sin(Math.PI * ease).toFloat()
            drawTile(canvas, fx, fy, tw, th, a.tile)
            postInvalidateOnAnimation()
        }
    }
    private fun riverPos(pid: Int, index: Int, w: Float, h: Float): Pair<Float, Float> {
        val dw = w * 0.032f; val dh = dw * 1.35f
        val cx = w / 2; val cy = h * 0.47f
        val bx = when (pid) { 0 -> cx - dw * 1.6f; 1 -> cx + dw * 3.0f; 2 -> cx - dw * 1.6f; else -> cx - dw * 6.4f }
        val by = when (pid) { 0 -> cy + dh * 1.7f; 1 -> cy - dh * 0.1f; 2 -> cy - dh * 2.0f; else -> cy - dh * 0.1f }
        val col = index % 4; val row = index / 4
        return (bx + (col - 1.5f) * dw * 1.16f) to (by + row * dh * 1.18f)
    }
    private fun drawRiver(canvas: Canvas, w: Float, h: Float) {
        val cx = w / 2; val cy = h * 0.47f
        val dw = w * 0.032f; val dh = dw * 1.35f
        val positions = arrayOf(
            Pair(cx - dw * 1.6f, cy + dh * 1.7f),   
            Pair(cx + dw * 3.0f, cy - dh * 0.1f),   
            Pair(cx - dw * 1.6f, cy - dh * 2.0f),   
            Pair(cx - dw * 6.4f, cy - dh * 0.1f)    
        )
        val gridCol = 4; val stepX = dw * 1.16f; val stepY = dh * 1.18f
        val jitX = dw * 0.24f; val jitY = dh * 0.18f
        for (pid in 0..3) {
            val list = engine.players[pid].discards
            val (bx, by) = positions[pid]
            for (i in list.indices) {
                val col = i % gridCol; val row = i / gridCol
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
        if (engine.lastTile >= 0) {
            smallText.textSize = h * 0.028f
            smallText.color = Color.rgb(255, 220, 120)
            canvas.drawText("打出:${Tiles.name(engine.lastTile)}", w / 2, h * 0.30f, smallText)
        }
    }
    private fun drawMelds(canvas: Canvas, w: Float, h: Float, sw: Float, sh: Float) {
        val tw = sw * 0.92f; val th = tw * 1.35f
        val step = tw * 1.14f
        for (pid in 1..3) {
            val melds = engine.players[pid].melds
            if (melds.isEmpty()) continue
            for ((mi, m) in melds.withIndex()) {
                val n = if (m.isKong) 4 else 3
                val hid = m.isKong && m.fromPlayer == -1
                for (k in 0 until n) {
                    val off = (k - (n - 1) / 2f) * step
                    when (pid) {
                        2 -> drawMeldTile(canvas, w * 0.97f - tw / 2 - mi * tw * 3.6f - off, h * 0.205f, tw, th, m.tile, 180f, hid)
                        3 -> drawMeldTile(canvas, w * 0.082f, h * 0.26f + mi * th * 1.15f + off, tw, th, m.tile, 90f, hid)
                        else -> drawMeldTile(canvas, w * 0.918f, h * 0.26f + mi * th * 1.15f + off, tw, th, m.tile, -90f, hid)
                    }
                }
            }
        }
    }
    private fun drawMeldTile(canvas: Canvas, cx: Float, cy: Float, tw: Float, th: Float, tile: Int, rot: Float, back: Boolean = false) {
        canvas.save()
        canvas.rotate(rot, cx, cy)
        if (back) drawTileBack(canvas, cx - tw / 2, cy - th / 2, tw, th)
        else drawTile(canvas, cx - tw / 2, cy - th / 2, tw, th, tile, 0.95f)
        canvas.restore()
    }
    private fun drawActionButtons(canvas: Canvas, w: Float, h: Float) {
        if (screen != Screen.PLAYING) return
        if (settingsOpen) { if (recordsOpen) drawRecords(canvas, w, h) else drawSettings(canvas, w, h); return }
        val gx = w * 0.015f; val gy = h - h * 0.095f
        val gw = w * 0.075f; val gh = h * 0.075f
        btnPaint.color = Color.argb(200, 70, 90, 80)
        drawButton(canvas, "⚙", gx, gy, gw, gh)
        buttons.add("设置" to Rect(gx.toInt(), gy.toInt(), (gx + gw).toInt(), (gy + gh).toInt()))
        val bw = w * 0.085f; val bh = h * 0.11f; val gap = h * 0.125f
        if (claimCtx != null) {
            val waitX = w * 0.87f; val waitY = h * 0.42f
            btnPaint.color = Color.rgb(235, 100, 70)
            drawButton(canvas, "等等", waitX, waitY, bw, bh)
            buttons.add("等等" to Rect(waitX.toInt(), waitY.toInt(), (waitX + bw).toInt(), (waitY + bh).toInt()))
            if (!claimOpen) {
                val left = ((claimDeadline - SystemClock.elapsedRealtime()) / 3000f).coerceIn(0f, 1f)
                paint.color = Color.argb(120, 0, 0, 0)
                canvas.drawRect(waitX, waitY - h * 0.028f, waitX + bw, waitY - h * 0.02f, paint)
                paint.color = Color.rgb(255, 215, 94)
                canvas.drawRect(waitX, waitY - h * 0.028f, waitX + bw * left, waitY - h * 0.02f, paint)
                val py = waitY + bh * 1.18f
                btnPaint.color = Color.rgb(150, 158, 165)
                drawButton(canvas, "跳过", waitX, py, bw, bh)
                buttons.add("跳过" to Rect(waitX.toInt(), py.toInt(), (waitX + bw).toInt(), (py + bh).toInt()))
                postInvalidateOnAnimation()
            }
        } else if (aiThinkPid >= 0 && SystemClock.elapsedRealtime() < aiThinkUntil) {
            val waitX = w * 0.87f; val waitY = h * 0.42f
            btnPaint.color = Color.rgb(150, 158, 165)
            drawButton(canvas, "跳过", waitX, waitY, bw, bh)
            buttons.add("跳过" to Rect(waitX.toInt(), waitY.toInt(), (waitX + bw).toInt(), (waitY + bh).toInt()))
            postInvalidateOnAnimation()
        }
        if (claimCtx == null && role == 2) {
            // 客人常驻等等：随时可按，主机当场查碰杠
            val waitX = w * 0.87f; val waitY = h * 0.42f
            btnPaint.color = Color.rgb(235, 100, 70)
            drawButton(canvas, "等等", waitX, waitY, bw, bh)
            buttons.add("等等" to Rect(waitX.toInt(), waitY.toInt(), (waitX + bw).toInt(), (waitY + bh).toInt()))
        }
        if (claimCtx != null && claimOpen) {
            val opts = claimCtx!!.responses[claimCtx!!.order[claimCtx!!.index]] ?: emptyList()
            val bx = w * 0.72f; val by = h * 0.20f
            var i = 0
            for ((label, type) in listOf(Pair("碰", ClaimOption.Type.PONG), Pair("杠", ClaimOption.Type.KONG))) {
                val can = opts.any { it.type == type }
                val y = by + i * gap
                btnPaint.color = if (can) {
                    if (type == ClaimOption.Type.PONG) Color.rgb(240, 200, 90) else Color.rgb(120, 170, 230)
                } else Color.rgb(100, 112, 106)
                drawButton(canvas, label, bx, y, bw, bh)
                if (can) buttons.add(label to Rect(bx.toInt(), y.toInt(), (bx + bw).toInt(), (y + bh).toInt()))
                i++
            }
            val yWin = by + i * gap
            btnPaint.color = Color.rgb(230, 90, 80)
            drawButton(canvas, "胡", bx, yWin, bw, bh)
            buttons.add("胡" to Rect(bx.toInt(), yWin.toInt(), (bx + bw).toInt(), (yWin + bh).toInt()))
            val yPass = by + (i + 1) * gap
            btnPaint.color = Color.rgb(150, 158, 165)
            drawButton(canvas, "跳过", bx, yPass, bw, bh)
            buttons.add("跳过" to Rect(bx.toInt(), yPass.toInt(), (bx + bw).toInt(), (yPass + bh).toInt()))
            return
        }
        val myTurn = engine.current == 0
        if (myTurn) {
            val bx = w * 0.76f; val by = h * 0.40f
            btnPaint.color = Color.rgb(230, 90, 80)
            drawButton(canvas, "自摸", bx, by, bw, bh)
            buttons.add("自摸" to Rect(bx.toInt(), by.toInt(), (bx + bw).toInt(), (by + bh).toInt()))
            val added = engine.addedKongOptions(0)
            var gy = by + gap
            if (added.isNotEmpty()) {
                btnPaint.color = Color.rgb(120, 170, 230)
                drawButton(canvas, "补杠", bx, gy, bw, bh)
                buttons.add("补杠" to Rect(bx.toInt(), gy.toInt(), (bx + bw).toInt(), (gy + bh).toInt()))
                gy += gap
            }
            val kongs = engine.concealedKongOptions(0)
            if (kongs.isNotEmpty()) {
                btnPaint.color = Color.rgb(120, 170, 230)
                drawButton(canvas, "暗杠", bx, gy, bw, bh)
                buttons.add("暗杠" to Rect(bx.toInt(), gy.toInt(), (bx + bw).toInt(), (gy + bh).toInt()))
            }
        }
    }
    private fun fmt(v: Double): String {
        val r = Math.round(v * 10.0) / 10.0
        return if (r == Math.floor(r)) r.toLong().toString() else r.toString()
    }
    private fun seatName(seat: Int): String = when (seat) { 0 -> "本家"; 1 -> "下家"; 2 -> "对家"; else -> "上家" }
    private fun drawSettings(canvas: Canvas, w: Float, h: Float) {
        paint.color = Color.argb(225, 10, 14, 12)
        canvas.drawRect(0f, 0f, w, h, paint)
        val cx = w / 2
        val bw = w * 0.62f
        textPaint.textSize = h * 0.055f
        textPaint.color = Color.WHITE
        canvas.drawText("设 置", cx, h * 0.105f, textPaint)
        btnPaint.color = Color.rgb(160, 80, 70)
        drawButton(canvas, "关闭", w * 0.85f, h * 0.035f, w * 0.11f, h * 0.07f)
        buttons.add("关闭设置" to Rect((w * 0.85f).toInt(), (h * 0.035f).toInt(), (w * 0.96f).toInt(), (h * 0.105f).toInt()))
        textPaint.textSize = h * 0.034f
        textPaint.color = Color.rgb(200, 235, 210)
        canvas.drawText(engine.players.joinToString("   ") { "${it.name} ${fmt(it.score)}" }, cx, h * 0.195f, textPaint)
        if (role == 2) {
            btnPaint.color = Color.rgb(120, 130, 170)
            drawButton(canvas, "出牌记录", cx - bw / 2, h * 0.40f, bw, h * 0.075f)
            buttons.add("出牌记录" to Rect((cx - bw / 2).toInt(), (h * 0.40f).toInt(), (cx + bw / 2).toInt(), (h * 0.475f).toInt()))
            textPaint.textSize = h * 0.026f
            textPaint.color = Color.rgb(159, 196, 174)
            canvas.drawText("联机模式 · 难度/马分由房主控制", cx, h * 0.56f, textPaint)
            return
        }
        textPaint.textSize = h * 0.030f
        textPaint.color = Color.rgb(255, 224, 130)
        canvas.drawText("难度", cx, h * 0.27f, textPaint)
        val dw = w * 0.17f
        val names = listOf("简单", "普通", "困难")
        for ((i, n) in names.withIndex()) {
            val bx = cx - dw * 1.6f + i * dw * 1.08f
            val on = difficulty == MahjongAI.Difficulty.values()[i]
            btnPaint.color = if (on) Color.rgb(120, 190, 130) else Color.rgb(80, 110, 95)
            drawButton(canvas, n, bx, h * 0.29f, dw, h * 0.095f)
            buttons.add("难度$n" to Rect(bx.toInt(), (h * 0.29f).toInt(), (bx + dw).toInt(), (h * 0.385f).toInt()))
        }
        textPaint.color = Color.rgb(255, 224, 130)
        canvas.drawText("每马积分（最低0.5）", cx, h * 0.44f, textPaint)
        val pw = w * 0.12f
        btnPaint.color = Color.rgb(80, 110, 95)
        drawButton(canvas, "－", cx - w * 0.26f, h * 0.46f, pw, h * 0.085f)
        buttons.add("马分减" to Rect((cx - w * 0.26f).toInt(), (h * 0.46f).toInt(), (cx - w * 0.26f + pw).toInt(), (h * 0.545f).toInt()))
        btnPaint.color = Color.rgb(60, 85, 75)
        drawButton(canvas, fmt(engine.horsePts), cx - pw / 2, h * 0.46f, pw, h * 0.085f)
        drawButton(canvas, "＋", cx + w * 0.26f - pw, h * 0.46f, pw, h * 0.085f)
        buttons.add("马分加" to Rect((cx + w * 0.26f - pw).toInt(), (h * 0.46f).toInt(), (cx + w * 0.26f).toInt(), (h * 0.545f).toInt()))
        btnPaint.color = if (trainingMode) Color.rgb(120, 190, 130) else Color.rgb(80, 110, 95)
        drawButton(canvas, "训练模式：" + if (trainingMode) "开" else "关", cx - bw / 2, h * 0.585f, bw, h * 0.075f)
        buttons.add("训练模式" to Rect((cx - bw / 2).toInt(), (h * 0.585f).toInt(), (cx + bw / 2).toInt(), (h * 0.66f).toInt()))
        btnPaint.color = Color.rgb(110, 150, 128)
        drawButton(canvas, "跳过这一局", cx - bw / 2, h * 0.69f, bw, h * 0.075f)
        buttons.add("跳过本局" to Rect((cx - bw / 2).toInt(), (h * 0.69f).toInt(), (cx + bw / 2).toInt(), (h * 0.765f).toInt()))
        btnPaint.color = Color.rgb(120, 130, 170)
        drawButton(canvas, "出牌记录", cx - bw / 2, h * 0.795f, bw, h * 0.075f)
        buttons.add("出牌记录" to Rect((cx - bw / 2).toInt(), (h * 0.795f).toInt(), (cx + bw / 2).toInt(), (h * 0.87f).toInt()))
        btnPaint.color = Color.rgb(150, 158, 165)
        drawButton(canvas, "重置积分（恢复200）", cx - bw / 2, h * 0.90f, bw, h * 0.075f)
        buttons.add("重置积分" to Rect((cx - bw / 2).toInt(), (h * 0.90f).toInt(), (cx + bw / 2).toInt(), (h * 0.975f).toInt()))
    }
    private fun drawRecords(canvas: Canvas, w: Float, h: Float) {
        paint.color = Color.argb(235, 8, 12, 10)
        canvas.drawRect(0f, 0f, w, h, paint)
        textPaint.textSize = h * 0.05f
        textPaint.color = Color.WHITE
        textPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("已出牌记录", w / 2, h * 0.08f, textPaint)
        val counts = IntArray(34)
        for (p in engine.players) for (t in p.discards) counts[t]++
        val groups = listOf(0 to 9, 9 to 9, 18 to 9, 27 to 7)
        val labels = listOf("万", "条", "筒", "字")
        val pw = w * 0.44f
        val ph = h * 0.37f
        val pxs = floatArrayOf(w * 0.045f, w * 0.515f)
        val pys = floatArrayOf(h * 0.13f, h * 0.52f)
        for ((gi, g) in groups.withIndex()) {
            val (s0, n) = g
            val label = labels[gi]
            val px = pxs[gi % 2]
            val py = pys[gi / 2]
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(14, 255, 255, 255)
            canvas.drawRoundRect(px, py, px + pw, py + ph, w * 0.012f, w * 0.012f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = Color.argb(40, 255, 255, 255)
            canvas.drawRoundRect(px, py, px + pw, py + ph, w * 0.012f, w * 0.012f, paint)
            paint.style = Paint.Style.FILL
            textPaint.textSize = h * 0.034f
            textPaint.color = Color.rgb(255, 224, 130)
            textPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(label, px + w * 0.016f, py + h * 0.05f, textPaint)
            val cw = (pw - w * 0.028f) / n
            val cellY = py + h * 0.08f
            val cellH = ph - h * 0.106f
            for (k in 0 until n) {
                val t = s0 + k
                val c = counts[t]
                val cellX = px + w * 0.014f + cw * k
                paint.style = Paint.Style.STROKE
                paint.color = Color.argb(30, 255, 255, 255)
                canvas.drawRect(cellX, cellY, cellX + cw, cellY + cellH, paint)
                paint.style = Paint.Style.FILL
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.textSize = h * 0.034f
                textPaint.color = if (c > 0) Color.WHITE else Color.argb(64, 255, 255, 255)
                canvas.drawText(if (label == "字") Tiles.name(t) else Tiles.name(t).dropLast(1), cellX + cw / 2, cellY + cellH * 0.40f, textPaint)
                textPaint.textSize = h * 0.028f
                textPaint.color = when {
                    c >= 3 -> Color.rgb(255, 130, 120)
                    c > 0 -> Color.rgb(255, 215, 94)
                    else -> Color.argb(56, 255, 255, 255)
                }
                canvas.drawText(if (c > 0) "×$c" else "—", cellX + cw / 2, cellY + cellH * 0.74f, textPaint)
            }
        }
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = h * 0.032f
        textPaint.color = Color.rgb(159, 196, 174)
        canvas.drawText("共打出 ${counts.sum()} 张", w / 2, h * 0.935f, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
        btnPaint.color = Color.rgb(160, 80, 70)
        drawButton(canvas, "返回", w * 0.855f, h * 0.905f, w * 0.105f, h * 0.07f)
        buttons.add("关闭记录" to Rect((w * 0.855f).toInt(), (h * 0.905f).toInt(), (w * 0.96f).toInt(), (h * 0.975f).toInt()))
    }
    private fun drawResult(canvas: Canvas, w: Float, h: Float) {
        paint.color = Color.argb(215, 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, paint)
        textPaint.textSize = h * 0.065f
        textPaint.color = Color.WHITE
        canvas.drawText(resultText, w / 2, h * 0.17f, textPaint)
        val d = settleDetail
        if (d != null) {
            if (d.isFalseWin) {
                textPaint.textSize = h * 0.034f
                textPaint.color = Color.rgb(255, 130, 120)
                canvas.drawText("炸胡！未成牌型 · 按翻马赔付：每张马牌赔 1 分给对应风位玩家", w / 2, h * 0.30f, textPaint)
            } else {
                textPaint.textSize = h * 0.034f
                textPaint.color = Color.rgb(255, 224, 130)
                val fansStr = lastFans.joinToString("、") { if (it.value > 0) "${it.name}+${it.value}" else it.name }
                canvas.drawText("番型：$fansStr", w / 2, h * 0.27f, textPaint)
            }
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
            if (d.isFalseWin) {
                canvas.drawText("翻${d.hitCount}张马 → 按风位赔分", w * 0.90f, ty + th * 0.62f, textPaint)
            } else {
                canvas.drawText("中${d.hitCount}马", w * 0.90f, ty + th * 0.62f, textPaint)
            }
            if (!d.isFalseWin) {
                textPaint.textSize = h * 0.038f
                textPaint.color = Color.WHITE
                val cap = if (d.capped) "（8番封顶）" else ""
                val kongPart = if (d.kongCount > 0) " + 杠${d.kongCount}马" else ""
                canvas.drawText("总番：${d.baseFan}${kongPart} + 翻马${d.hitCount} → ${d.finalFan}番$cap", w / 2, h * 0.62f, textPaint)
                textPaint.color = Color.rgb(200, 235, 210)
                textPaint.textSize = h * 0.033f
                canvas.drawText("积分：${fmt(d.finalScore)} 分（每马 ${fmt(d.horsePts)} 分）", w / 2, h * 0.665f, textPaint)
            }
            textPaint.textSize = h * 0.034f
            canvas.drawText(
                d.delta.joinToString("   ") { (id, v) -> "${engine.players[id].name} ${if (v >= 0) "+" else ""}${fmt(v)}" },
                w / 2, h * 0.72f, textPaint
            )
        }
        btnPaint.color = Color.rgb(230, 180, 60)
        drawButton(canvas, "下一局", w / 2 - w * 0.22f, h * 0.79f, w * 0.20f, h * 0.13f)
        buttons.add("下一局" to Rect((w / 2 - w * 0.22f).toInt(), (h * 0.79f).toInt(), (w / 2 - w * 0.02f).toInt(), (h * 0.92f).toInt()))
        drawButton(canvas, "返回菜单", w / 2 + w * 0.02f, h * 0.79f, w * 0.20f, h * 0.13f)
        buttons.add("返回菜单" to Rect((w / 2 + w * 0.02f).toInt(), (h * 0.79f).toInt(), (w / 2 + w * 0.22f).toInt(), (h * 0.92f).toInt()))
    }
    private val tileBitmaps = arrayOfNulls<Bitmap>(34)
    private var backBitmap: Bitmap? = null
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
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
            val ex = w * 0.03f; val ey = h * 0.03f
            canvas.drawBitmap(bmp, null, RectF(x - ex, y - ey, x + w + ex, y + h + ey), bitmapPaint)
        } else {
            tileFace.alpha = a
            canvas.drawRoundRect(RectF(x, y, x + w, y + h), w * 0.12f, w * 0.12f, tileFace)
        }
        if (tile == Tiles.JOKER) { 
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
    private fun drawButton(canvas: Canvas, label: String, x: Float, y: Float, w: Float, h: Float) {
        val base = btnPaint.color
        btnPaint.color = shade(base, 0.68f)
        canvas.drawRoundRect(RectF(x, y + h * 0.10f, x + w, y + h), h * 0.24f, h * 0.24f, btnPaint)
        btnPaint.color = base
        canvas.drawRoundRect(RectF(x, y, x + w, y + h - h * 0.10f), h * 0.24f, h * 0.24f, btnPaint)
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
    private fun startGame(level: MahjongAI.Difficulty) {
        difficulty = level
        ai = MahjongAI(level)
        roundNo = 1
        engine.players.forEach { it.score = 200.0 }
        if (role != 0) startNet()
        startRound()
    }
    private var diceN = 0
    private var diceFirst = 0
    private var diceUntil = 0L
    private fun startRound() {
        roundGen++
        val g = roundGen
        handler.removeCallbacks(claimTimeout)
        handler.removeCallbacks(remoteClaimTimeout)
        remoteClaimCtx = null
        aiPending?.let { handler.removeCallbacks(it) }
        aiPending = null
        aiThinkUntil = 0; aiThinkPid = -1
        aiBarGhostPid = -1; aiBarGhostUntil = 0
        discardAnim = null
        selectedIdx = -1
        dragIdx = -1
        diceN = 2 + (0..11).random()
        diceFirst = ((roundNo - 1) + diceN - 1) % 4
        diceUntil = SystemClock.elapsedRealtime() + 2500
        screen = Screen.PLAYING
        claimCtx = null
        claimOpen = false
        message = "第 $roundNo 局 · 掷骰中…"
        if (role == 1) sendSnap()
        invalidate()
        handler.postDelayed({ if (g == roundGen) beginDeal(g) }, 2500)
    }
    private fun beginDeal(g: Int) {
        diceUntil = 0
        engine.startRound(diceFirst)
        screen = Screen.PLAYING
        claimCtx = null
        claimOpen = false
        discardAnim = null
        selectedIdx = -1
        dragIdx = -1
        newTileIdx = if (engine.dealer == 0) engine.players[0].hand.size - 1 else -1
        message = "骰子 $diceN 点 · ${engine.players[engine.dealer].name} 先出牌"
        if (role == 1) sendSnap()
        invalidate()
        handler.postDelayed({ if (g == roundGen) enterDiscard(engine.current) }, 300)
    }
    private fun enterDiscard(pid: Int, immediate: Boolean = false) {
        if (screen != Screen.PLAYING) return
        if (role == 2 && !snapGot) {
            message = "已加入 · 等待主机同步…"
            invalidate()
            return
        }
        aiBarGhostPid = -1; aiBarGhostUntil = 0
        engine.current = pid
        engine.phase = GameEngine.Phase.DISCARD
        message = if (pid == 0) "轮到你出牌" else "${engine.players[pid].name} 思考中…"
        if (role == 1 && pid == 2) {
            message = "等待 $guestName 出牌…"
            sendSnap()
            invalidate()
            return
        }
        invalidate()
        if (pid != 0 && !immediate) {
            val g = roundGen
            val delay = 1000L + (Math.pow(Math.random(), 2.0) * 6000).toLong()
            aiThinkPid = pid
            aiThinkDur = delay
            aiThinkUntil = SystemClock.elapsedRealtime() + delay
            val r = Runnable { if (g == roundGen && screen == Screen.PLAYING) aiTurn(pid) }
            aiPending = r
            handler.postDelayed(r, delay)
        } else if (pid != 0) {
            aiThinkUntil = 0; aiThinkPid = -1
            aiTurn(pid)
        }
        if (role == 1) sendSnap()
    }
    private fun aiTurn(pid: Int) {
        aiThinkUntil = 0; aiThinkPid = -1
        if (screen != Screen.PLAYING) return
        engine.selfWinOptions(pid)?.let { finishRound(pid, it, -1); return }
        val added = engine.addedKongOptions(pid)
        if (added.isNotEmpty() && Math.random() < 0.8) {
            Sfx.voice("kong", engine.players[pid].female)
            engine.applyAddedKong(pid, added[0].first); enterDiscard(pid); return
        }
        val kongs = engine.concealedKongOptions(pid)
        if (kongs.isNotEmpty() && Math.random() < 0.5) {
            engine.applyConcealedKong(pid, kongs[0]); enterDiscard(pid); return
        }
        val visible = engine.players.flatMap { it.discards }
        val tile = ai.chooseDiscard(engine.players[pid].hand, engine.players[pid].melds, visible)
        onDiscard(pid, tile)
    }
    private fun onDiscard(pid: Int, tile: Int, fromIdx: Int = -1) {
        if (discardAnim != null) return
        Sfx.play("clack")
        if (role == 1) sendSfx(JSONObject().put("n", "tile").put("tile", tile).put("female", engine.players[pid].female))
        val g0 = roundGen
        val voiceWait = 180L + (Sfx.quietUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        handler.postDelayed({ if (g0 == roundGen && screen == Screen.PLAYING) Sfx.tileName(tile, engine.players[pid].female) }, voiceWait)
        selectedIdx = -1
        newTileIdx = -1
        val w = width.toFloat(); val h = height.toFloat()
        val tw = Math.min(w / 17.5f, h / 7.2f); val th = tw * 1.38f
        var sx: Float; var sy: Float
        val rect = if (pid == 0) handRects.firstOrNull { it.first == fromIdx && fromIdx >= 0 }?.second else null
        if (rect != null) {
            sx = rect.exactCenterX() - tw / 2; sy = rect.exactCenterY() - th / 2
        } else when (pid) {
            1 -> { sx = w - w * 0.045f; sy = h * 0.32f }
            2 -> { sx = w / 2 - tw / 2; sy = h * 0.13f }
            else -> { sx = w * 0.045f - tw / 2; sy = h * 0.32f }
        }
        val (ex, ey) = riverPos(pid, engine.players[pid].discards.size, w, h)
        discardAnim = DiscardAnim(tile, sx, sy, ex, ey, SystemClock.elapsedRealtime(), fromIdx = fromIdx)
        if (pid == 0) message = "打出 ${Tiles.name(tile)}"
        postInvalidateOnAnimation()
        if (role == 2 && pid == 0) {
            val hand = engine.players[0].hand
            val hi = if (fromIdx in hand.indices && hand[fromIdx] == tile) fromIdx else hand.indexOf(tile)
            if (hi >= 0) hand.removeAt(hi)
            optimistic = tile
            optimisticAt = SystemClock.elapsedRealtime()
            sendCmd(JSONObject().put("t", "discard").put("tile", tile))
        } else {
            val g = roundGen
            handler.postDelayed({ if (g == roundGen) completeDiscard(pid, tile) }, 380)
        }
    }
    private fun completeDiscard(pid: Int, tile: Int) {
        discardAnim = null
        if (screen != Screen.PLAYING) return
        if (role == 2 && pid == 0) {
            val hand = engine.players[0].hand
            val hi = hand.indexOf(tile)
            if (hi >= 0) hand.removeAt(hi)
            sendCmd(JSONObject().put("t", "discard").put("tile", tile))
            message = "已打出 · 等待其他玩家…"
            invalidate()
            return
        }
        val responses = engine.discard(pid, tile)
        val order = listOf((pid + 1) % 4, (pid + 2) % 4, (pid + 3) % 4)
        resolveResponses(responses, order, 0, pid)
        if (role == 1) sendSnap()
    }
    private fun resolveResponses(responses: Map<Int, List<ClaimOption>>, order: List<Int>, start: Int, from: Int, skipDelay: Boolean = false) {
        for (i in start until order.size) {
            val pid = order[i]
            val opts = responses[pid] ?: emptyList()
            if (opts.isEmpty()) continue
            if (pid == 0) {
                claimCtx = ClaimCtx(responses, order, i, from)
                claimOpen = true
                claimDeadline = SystemClock.elapsedRealtime() + 3000
                message = "有人出牌 · 可碰/杠/胡，点跳过放弃"
                handler.removeCallbacks(claimTimeout)
                handler.postDelayed(claimTimeout, 3000)
                if (role == 1) sendSnap()
                invalidate()
                return
            }
            if (pid == 2 && role == 1) {
                remoteClaimCtx = ClaimCtx(responses, order, i, from)
                claimDeadline = SystemClock.elapsedRealtime() + 3400
                message = "$guestName 选择碰/杠/胡中…"
                handler.removeCallbacks(remoteClaimTimeout)
                handler.postDelayed(remoteClaimTimeout, 3400)
                sendSnap()
                return
            }
            val win = opts.find { it.type == ClaimOption.Type.WIN }
            if (win != null) {
                val probe = ArrayList(engine.players[pid].hand).apply { add(engine.lastTile) }
                val r = WinChecker.check(probe, WinContext(selfDraw = false, isDealer = engine.players[pid].isDealer), engine.players[pid].melds.size)
                if (r != null) { finishRound(pid, r, from); return }
            }
            val kong = opts.find { it.type == ClaimOption.Type.KONG }
            if (kong != null && ai.wantClaim(ClaimOption.Type.KONG, engine.lastTile, engine.players[pid].hand, engine.players[pid].melds)) {
                Sfx.voice("kong", engine.players[pid].female)
                if (role == 1) sendSfx(JSONObject().put("n", "kong").put("female", engine.players[pid].female))
                engine.applyKong(pid, engine.lastTile, from, false); enterDiscard(pid); return
            }
            val pong = opts.find { it.type == ClaimOption.Type.PONG }
            if (pong != null && ai.wantClaim(ClaimOption.Type.PONG, engine.lastTile, engine.players[pid].hand, engine.players[pid].melds)) {
                Sfx.voice("pong", engine.players[pid].female)
                if (role == 1) sendSfx(JSONObject().put("n", "pong").put("female", engine.players[pid].female))
                engine.applyPong(pid, engine.lastTile, from); enterDiscard(pid); return
            }
        }
        nextDraw(from, skipDelay)
    }
    private fun nextDraw(from: Int, skipDelay: Boolean = false) {
        val np = (from + 1) % 4
        val t = engine.draw(np)
        if (t == null) {
            resultText = "荒庄！本局流局"
            settleDetail = null
            lastFans = emptyList()
            Sfx.play("liuju")
            if (role == 1) sendSfx(JSONObject().put("n", "liuju"))
            screen = Screen.ROUND_OVER
            if (role == 1) sendSnap()
            invalidate()
            return
        }
        if (np == 0) newTileIdx = engine.players[0].hand.size - 1
        enterDiscard(np, immediate = skipDelay)
    }
    private fun finishRound(winner: Int, result: WinResult, loser: Int) {
        Sfx.voice(if (result.context.selfDraw) "zimo" else "win", engine.players[winner].female)
        if (role == 1) sendSfx(JSONObject().put("n", if (result.context.selfDraw) "zimo" else "win").put("female", engine.players[winner].female))
        val detail = engine.settle(winner, result, loser)
        settleDetail = detail
        lastFans = result.fans
        val who = engine.players[winner].name
        val bao = if (detail.loser >= 0 && result.context.selfDraw) " · ${engine.players[detail.loser].name}放杠包三家" else ""
        resultText = "$who ${if (result.context.selfDraw) "自摸" else "胡牌"} · ${detail.finalFan}番${if (detail.capped) "(封顶)" else ""}$bao"
        message = resultText
        screen = Screen.ROUND_OVER
        selectedIdx = -1
        if (role == 1) sendSnap()
        invalidate()
    }
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var touchDownIdx = -1
    private var sliding = false
    private var dragging = false
    private var handTh = 0f   
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (diceUntil > SystemClock.elapsedRealtime()) return true
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = event.x; touchDownY = event.y
                sliding = false; dragging = false; touchDownIdx = -1
                if (screen == Screen.PLAYING && claimCtx == null) {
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
                    if (engine.current == 0 && engine.phase == GameEngine.Phase.DISCARD && discardAnim == null) {
                        sliding = true
                        onDiscard(0, engine.players[0].hand[touchDownIdx], touchDownIdx)
                        touchDownIdx = -1
                    }
                } else if (Math.abs(dx) > handTh * 0.8f && Math.abs(dx) > Math.abs(dy)) {
                    dragging = true
                    newTileIdx = -1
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
                    val hand = engine.players[0].hand
                    if (dragIdx in hand.indices && dragInsert >= 0) {
                        val t = hand.removeAt(dragIdx)
                        val to = dragInsert.coerceIn(0, hand.size)
                        hand.add(to, t)
                    }
                    dragging = false; dragIdx = -1; dragInsert = -1; touchDownIdx = -1
                    selectedIdx = -1
                    invalidate()
                    return true
                }
                for ((label, r) in buttons) {
                    if (r.contains(x.toInt(), y.toInt())) { onButton(label); return true }
                }
                if (screen == Screen.PLAYING && engine.current == 0 && claimCtx == null) {
                    var hit = false
                    for ((idx, r) in handRects) {
                        if (r.contains(x.toInt(), y.toInt())) {
                            hit = true
                            if (idx == selectedIdx) {
                                onDiscard(0, engine.players[0].hand[idx], idx)   
                            } else {
                                selectedIdx = idx   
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
        Sfx.play("btn")
        when (label) {
            "简单" -> startGame(MahjongAI.Difficulty.EASY)
            "普通" -> startGame(MahjongAI.Difficulty.NORMAL)
            "困难" -> startGame(MahjongAI.Difficulty.HARD)
            "下一局" -> {
                if (role == 2) {
                    sendCmd(JSONObject().put("t", "restart"))
                    message = "等待主机开下一局…"
                    invalidate()
                } else { roundNo++; startRound() }
            }
            "返回菜单" -> {
                if (role == 1 && roomCode != null) Cloud.deleteRoom(roomCode!!)
                netActive = false
                snapGot = false
                lastVer = -1L
                screen = Screen.MENU
                invalidate()
            }
            "等等" -> {
                if (claimCtx != null) {
                    handler.removeCallbacks(claimTimeout)
                    claimOpen = true
                    message = "已让其他玩家等你 · 请选择碰/杠/跳过"
                } else if (role == 2) {
                    sendCmd(JSONObject().put("t", "wait"))
                    message = "已按等等 · 等待主机"
                }
                invalidate()
            }
            "跳过" -> {
                if (claimCtx != null) {
                    advanceClaim()
                } else if (role == 2) {
                    if (aiThinkPid >= 0) {
                        sendCmd(JSONObject().put("t", "skipai"))
                        aiThinkUntil = 0; aiThinkPid = -1
                        invalidate()
                    }
                } else {
                    val pend = aiPending
                    val pid = aiThinkPid
                    if (pend != null && pid >= 0) {
                        handler.removeCallbacks(pend)
                        aiPending = null
                        aiBarGhostPid = pid
                        aiBarGhostUntil = aiThinkUntil
                        aiBarGhostDur = aiThinkDur
                        aiThinkUntil = 0; aiThinkPid = -1
                        aiTurn(pid)
                    }
                }
            }
            "自摸" -> {
                if (role == 2) sendCmd(JSONObject().put("t", "selfwin"))
                else declareWin(0, true, -1)
            }
            "补杠" -> {
                if (role == 2) {
                    sendCmd(JSONObject().put("t", "addkong"))
                    message = "补杠请求已发送"
                    invalidate()
                } else {
                    val added = engine.addedKongOptions(0)
                    if (added.isNotEmpty()) {
                        Sfx.voice("kong", false)
                        if (role == 1) sendSfx(JSONObject().put("n", "kong").put("female", false))
                        engine.applyAddedKong(0, added[0].first)
                        newTileIdx = engine.players[0].hand.size - 1
                        message = "补杠！${Tiles.name(added[0].first)} 碰变明杠 · 每家付1分 · 补一张牌"
                        enterDiscard(0)
                    }
                }
            }
            "暗杠" -> {
                if (role == 2) {
                    sendCmd(JSONObject().put("t", "hiddenkong"))
                    message = "暗杠请求已发送"
                    invalidate()
                } else {
                    val k = engine.concealedKongOptions(0)
                    if (k.isNotEmpty()) {
                        if (role == 1) sendSfx(JSONObject().put("n", "kong").put("female", false))
                        engine.applyConcealedKong(0, k[0])
                        newTileIdx = engine.players[0].hand.size - 1
                        enterDiscard(0)
                    }
                }
            }
            "碰" -> doClaim(ClaimOption.Type.PONG)
            "杠" -> doClaim(ClaimOption.Type.KONG)
            "胡" -> doClaim(ClaimOption.Type.WIN)
            "训练模式" -> {
                trainingMode = !trainingMode
                message = if (trainingMode) "训练模式已开启：可查看其他玩家手牌" else "训练模式已关闭"
                invalidate()
            }
            "设置" -> { settingsOpen = true; recordsOpen = false; invalidate() }
            "关闭设置" -> { settingsOpen = false; recordsOpen = false; invalidate() }
            "出牌记录" -> { recordsOpen = true; invalidate() }
            "关闭记录" -> { recordsOpen = false; invalidate() }
            "难度简单" -> { difficulty = MahjongAI.Difficulty.EASY; ai = MahjongAI(difficulty); message = "难度已切换为简单"; invalidate() }
            "难度普通" -> { difficulty = MahjongAI.Difficulty.NORMAL; ai = MahjongAI(difficulty); message = "难度已切换为普通"; invalidate() }
            "难度困难" -> { difficulty = MahjongAI.Difficulty.HARD; ai = MahjongAI(difficulty); message = "难度已切换为困难"; invalidate() }
            "马分减" -> { engine.horsePts = ((engine.horsePts * 2 - 1) / 2.0).coerceIn(0.5, 8.0); invalidate() }
            "马分加" -> { engine.horsePts = ((engine.horsePts * 2 + 1) / 2.0).coerceIn(0.5, 8.0); invalidate() }
            "跳过本局" -> {
                settingsOpen = false
                recordsOpen = false
                claimCtx = null; claimOpen = false
                aiPending?.let { handler.removeCallbacks(it) }; aiPending = null
                aiThinkPid = -1; aiThinkUntil = 0
                discardAnim = null
                message = "本局已跳过"
                roundNo++
                startRound()
            }
            "重置积分" -> { engine.players.forEach { it.score = 200.0 }; message = "积分已重置为200"; invalidate() }
        }
    }
    private fun declareWin(pid: Int, selfDraw: Boolean, from: Int) {
        val result = if (selfDraw) {
            engine.selfWinOptions(pid)
        } else {
            val probe = ArrayList(engine.players[pid].hand).apply { add(engine.lastTile) }
            WinChecker.check(probe, WinContext(selfDraw = false, isDealer = engine.players[pid].isDealer,
                concealed = engine.players[pid].melds.all { it.isKong && it.fromPlayer == -1 },
                lastTile = engine.wall.isEmpty()), engine.players[pid].melds.size)
        }
        if (result == null) {
            Sfx.voice("zhahu", engine.players[pid].female)
            if (role == 1) sendSfx(JSONObject().put("n", "zhahu").put("female", engine.players[pid].female))
            val d = engine.falseWin(pid)
            settleDetail = d
            lastFans = emptyList()
            resultText = "${engine.players[pid].name} 炸胡！按马赔分"
            message = resultText
            screen = Screen.ROUND_OVER
            selectedIdx = -1
            if (role == 1) sendSnap()
            invalidate()
            return
        }
        finishRound(pid, result, if (selfDraw) -1 else from)
    }
    private fun startNet() {
        if (netActive || roomCode == null) return
        netActive = true
        Thread {
            var toggle = 0
            while (netActive) {
                if (role == 1) {
                    Cloud.rpc("mj_take_cmds", JSONObject().put("p_code", roomCode!!)) { ok, v ->
                        post {
                            if (!netActive) return@post
                            if (!ok || v == null) return@post
                            val o = v as? JSONObject ?: return@post
                            if (o.optBoolean("guest_alive", false) && !guestJoined) {
                                guestJoined = true
                                message = "$guestName 已加入对局"
                            }
                            o.optString("guest_name").takeIf { it.isNotEmpty() }?.let {
                                if (it != guestName) { guestName = it; engine.players[2].name = it }
                            }
                            val cmds = o.optJSONArray("cmds") ?: return@post
                            var changed = false
                            for (k in 0 until cmds.length()) {
                                val c = cmds.optJSONObject(k) ?: continue
                                when (c.optString("t")) {
                                    "hi" -> { guestJoined = true; changed = true }
                                    "ping" -> {}
                                    else -> onGuestCmd(c)
                                }
                            }
                            if (changed) sendSnap()
                            invalidate()
                        }
                    }
                    Thread.sleep(500)
                } else {
                    if (guestFirstHi) {
                        sendCmd(JSONObject().put("t", "hi").put("nm", myNetName))
                        guestFirstHi = false
                    }
                    pingTick++
                    if (pingTick % 5 == 0) {
                        Cloud.rpc("mj_push_cmd", JSONObject().put("p_code", roomCode!!)
                            .put("p_cmd", JSONObject().put("t", "ping"))
                            .put("p_name", myNetName).put("p_sender", guestSeat)) { _, _ -> }
                    }
                    if (pendingCmds.isNotEmpty() && SystemClock.elapsedRealtime() - lastFlushMs > 900) {
                        lastFlushMs = SystemClock.elapsedRealtime()
                        flushCmds()
                    }
                    Cloud.rpc("mj_take_sfx", JSONObject().put("p_code", roomCode!!)) { ok, v ->
                        post {
                            if (!netActive) return@post
                            val o = v as? JSONObject ?: return@post
                            val evts = o.optJSONArray("cmds") ?: return@post
                            for (k in 0 until evts.length()) {
                                val evt = evts.optJSONObject(k) ?: continue
                                when (evt.optString("n")) {
                                    "tile" -> {
                                        Sfx.play("clack")
                                        handler.postDelayed({ if (netActive) Sfx.tileName(evt.optInt("tile"), evt.optBoolean("female")) }, 180)
                                    }
                                    "liuju" -> Sfx.play("liuju")
                                    else -> Sfx.voice(evt.optString("n"), evt.optBoolean("female"))
                                }
                            }
                        }
                    }
                    Cloud.selectRoom(roomCode!!, "state,ver") { ok, row ->
                        post {
                            if (!netActive) return@post
                            if (!ok) {
                                guestPollFails++
                                if (guestPollFails > 3) { message = "连接中断，重试中…"; invalidate() }
                                return@post
                            }
                            guestPollFails = 0
                            if (row == null) { message = "房间不存在或已解散"; invalidate(); return@post }
                            val ver = row.optLong("ver", -1)
                            if (ver != lastVer) {
                                lastVer = ver
                                snapGot = true
                                val st = row.optJSONObject("state") ?: return@post
                                // 网页版主机快照带 g 对象；安卓主机快照没有 —— 自动识别跨端
                                if (st.has("g")) applyWebSnap(st) else applySnap(st)
                            }
                        }
                    }
                    Thread.sleep(if (toggle++ % 2 == 0) 250 else 450)
                }
            }
        }.start()
    }
    private fun onGuestCmd(c: JSONObject) {
        if (screen == Screen.MENU) return
        when (c.optString("t")) {
            "discard" -> {
                if (screen == Screen.PLAYING && engine.current == 2 && engine.phase == GameEngine.Phase.DISCARD) {
                    val t = c.optInt("tile", -1)
                    if (t >= 0 && engine.players[2].hand.contains(t)) onDiscard(2, t)
                }
            }
            "claim" -> {
                val ctx = remoteClaimCtx ?: return
                handler.removeCallbacks(remoteClaimTimeout)
                remoteClaimCtx = null
                when (c.optString("act")) {
                    "pong" -> {
                        Sfx.voice("pong", engine.players[2].female)
                        sendSfx(JSONObject().put("n", "pong").put("female", engine.players[2].female))
                        engine.applyPong(2, engine.lastTile, ctx.from)
                        enterDiscard(2)
                    }
                    "kong" -> {
                        Sfx.voice("kong", engine.players[2].female)
                        sendSfx(JSONObject().put("n", "kong").put("female", engine.players[2].female))
                        engine.applyKong(2, engine.lastTile, ctx.from, false)
                        enterDiscard(2)
                    }
                    else -> resolveResponses(ctx.responses, ctx.order, ctx.index + 1, ctx.from, skipDelay = false)
                }
            }
            "selfwin" -> if (screen == Screen.PLAYING && engine.current == 2 && engine.phase == GameEngine.Phase.DISCARD) declareWin(2, true, -1)
            "addkong" -> if (screen == Screen.PLAYING && engine.current == 2 && engine.phase == GameEngine.Phase.DISCARD) {
                val a = engine.addedKongOptions(2)
                if (a.isNotEmpty()) {
                    Sfx.voice("kong", engine.players[2].female)
                    sendSfx(JSONObject().put("n", "kong").put("female", engine.players[2].female))
                    engine.applyAddedKong(2, a[0].first)
                    message = "$guestName 补杠了 ${Tiles.name(a[0].first)}"
                    enterDiscard(2)
                }
            }
            "hiddenkong" -> if (screen == Screen.PLAYING && engine.current == 2 && engine.phase == GameEngine.Phase.DISCARD) {
                val k = engine.concealedKongOptions(2)
                if (k.isNotEmpty()) {
                    Sfx.voice("kong", engine.players[2].female)
                    sendSfx(JSONObject().put("n", "kong").put("female", engine.players[2].female))
                    engine.applyConcealedKong(2, k[0])
                    message = "$guestName 暗杠了 ${Tiles.name(k[0])}"
                    enterDiscard(2)
                }
            }
            "restart" -> if (screen == Screen.ROUND_OVER) { roundNo++; startRound() }
            "skipai" -> {
                val pend = aiPending
                val pid = aiThinkPid
                if (pend != null && pid >= 0) {
                    handler.removeCallbacks(pend)
                    aiPending = null
                    aiBarGhostPid = pid
                    aiBarGhostUntil = aiThinkUntil
                    aiBarGhostDur = aiThinkDur
                    aiThinkUntil = 0; aiThinkPid = -1
                    aiTurn(pid)
                }
            }
        }
    }
    private fun sendSnap() {
        if (role != 1 || roomCode == null || !netActive) return
        val o = JSONObject()
        o.put("round", roundNo)
        o.put("hand", JSONArray(engine.players[2].hand))
        o.put("isNew", engine.current == 2 && engine.pendingDraw >= 0)
        val meldsO = JSONObject(); val riversO = JSONObject(); val cntsO = JSONObject()
        for (s in 0..3) {
            val p = engine.players[s]
            val ms = JSONArray()
            for (m in p.melds) ms.put(JSONObject().put("t", m.tile).put("k", m.isKong).put("hid", m.isKong && m.fromPlayer == -1))
            meldsO.put(s.toString(), ms)
            riversO.put(s.toString(), JSONArray(p.discards))
            if (s != 2) cntsO.put(s.toString(), p.hand.size)
        }
        o.put("melds", meldsO); o.put("rivers", riversO); o.put("cnts", cntsO)
        o.put("scores", JSONArray(List(4) { engine.players[it].score }))
        o.put("horsePts", engine.horsePts)
        o.put("dealer", engine.dealer); o.put("current", engine.current)
        o.put("deck", engine.wall.size)
        o.put("names", JSONArray(List(4) { engine.players[it].name }))
        o.put("female", JSONArray(List(4) { engine.players[it].female }))
        o.put("lastDiscard", engine.lastTile)
        val rc = remoteClaimCtx
        if (rc != null) {
            val opts = rc.responses[rc.order[rc.index]] ?: emptyList()
            o.put("claim", JSONObject()
                .put("tile", engine.lastTile)
                .put("from", rc.from)
                .put("canPong", opts.any { it.type == ClaimOption.Type.PONG })
                .put("canKong", opts.any { it.type == ClaimOption.Type.KONG })
                .put("remain", (claimDeadline - SystemClock.elapsedRealtime()).coerceAtLeast(400)))
        } else o.put("claim", JSONObject.NULL)
        if (aiThinkPid >= 0 && SystemClock.elapsedRealtime() < aiThinkUntil) {
            o.put("think", JSONObject().put("seat", aiThinkPid)
                .put("remain", aiThinkUntil - SystemClock.elapsedRealtime())
                .put("dur", aiThinkDur))
        } else o.put("think", JSONObject.NULL)
        val sd = settleDetail
        if (screen == Screen.ROUND_OVER && sd != null) {
            val s2 = JSONObject()
            s2.put("resultText", resultText)
            s2.put("horses", JSONArray(sd.horses.map { JSONArray(listOf(it.first, it.second)) }))
            s2.put("hitCount", sd.hitCount); s2.put("kongCount", sd.kongCount)
            s2.put("baseFan", sd.baseFan); s2.put("finalFan", sd.finalFan)
            s2.put("capped", sd.capped); s2.put("horsePts", sd.horsePts)
            s2.put("finalScore", sd.finalScore); s2.put("isFalseWin", sd.isFalseWin)
            s2.put("delta", JSONArray(sd.delta.map { JSONArray(listOf(it.first, it.second)) }))
            s2.put("fans", JSONArray(lastFans.map { JSONArray(listOf(it.name, it.value)) }))
            o.put("settle", s2)
        } else o.put("settle", JSONObject.NULL)
        o.put("tip", message)
        if (diceUntil > SystemClock.elapsedRealtime()) {
            o.put("dice", JSONObject().put("n", diceN).put("first", diceFirst)
                .put("ms", diceUntil - SystemClock.elapsedRealtime()))
        } else o.put("dice", JSONObject.NULL)
        Cloud.rpc("mj_set_state", JSONObject().put("p_code", roomCode!!).put("p_state", o.toString())) { _, _ -> }
    }
    private fun applySnap(s: JSONObject) {
        val names = s.optJSONArray("names") ?: return
        val females = s.optJSONArray("female") ?: return
        val scores = s.optJSONArray("scores") ?: return
        val meldsO = s.optJSONObject("melds") ?: return
        val riversO = s.optJSONObject("rivers") ?: return
        val cntsO = s.optJSONObject("cnts")
        val dealerSeat = s.optInt("dealer", 0)
        val currentSeat = s.optInt("current", 0)
        val e = GameEngine()
        for (seat in 0..3) {
            val p = e.players[(seat + 2) % 4]
            p.name = names.optString(seat)
            p.female = females.optBoolean(seat)
            p.score = scores.optDouble(seat)
            p.isDealer = seat == dealerSeat
            val ms = meldsO.optJSONArray(seat.toString())
            if (ms != null) for (k in 0 until ms.length()) {
                val m = ms.optJSONObject(k) ?: continue
                p.melds.add(Meld(Meld.Type.PUNG, m.optInt("t"), 0, if (m.optBoolean("hid")) -1 else 0, m.optBoolean("k")))
            }
            val rv = riversO.optJSONArray(seat.toString())
            if (rv != null) for (k in 0 until rv.length()) p.discards.add(rv.optInt(k))
            if (seat != 2 && cntsO != null) repeat(cntsO.optInt(seat.toString(), 13)) { p.hand.add(0) }
        }
        val hand = s.optJSONArray("hand")
        if (hand != null) for (k in 0 until hand.length()) e.players[0].hand.add(hand.optInt(k))
        e.dealer = (dealerSeat + 2) % 4
        e.current = (currentSeat + 2) % 4
        repeat(s.optInt("deck", 0).coerceIn(0, 136)) { e.wall.add(0) }
        e.horseWall = emptyList()
        e.lastTile = s.optInt("lastDiscard", -1)
        e.phase = GameEngine.Phase.DISCARD
        engine = e
        roundNo = s.optInt("round", 1)
        snapDifficulty = "联机"
        newTileIdx = if (s.optBoolean("isNew") && e.players[0].hand.isNotEmpty()) e.players[0].hand.size - 1 else -1
        val th = s.optJSONObject("think")
        if (th != null) {
            aiThinkPid = (th.optInt("seat") + 2) % 4
            aiThinkDur = th.optLong("dur", 3000).coerceAtLeast(300)
            aiThinkUntil = SystemClock.elapsedRealtime() + th.optLong("remain", 1000)
        } else { aiThinkPid = -1; aiThinkUntil = 0 }
        val cl = s.optJSONObject("claim")
        if (cl != null && screen == Screen.PLAYING) {
            val opts = ArrayList<ClaimOption>()
            if (cl.optBoolean("canKong")) opts.add(ClaimOption(ClaimOption.Type.KONG, cl.optInt("tile")))
            if (cl.optBoolean("canPong")) opts.add(ClaimOption(ClaimOption.Type.PONG, cl.optInt("tile")))
            claimCtx = ClaimCtx(mapOf(0 to opts), listOf(0), 0, (cl.optInt("from") + 2) % 4)
            claimOpen = true
            val remain = cl.optLong("remain", 3000).coerceAtLeast(300)
            claimDeadline = SystemClock.elapsedRealtime() + remain
            handler.removeCallbacks(claimTimeout)
            handler.postDelayed(claimTimeout, remain)
        } else if (cl == null && claimCtx != null) {
            handler.removeCallbacks(claimTimeout)
            claimCtx = null; claimOpen = false
        }
        val st = s.optJSONObject("settle")
        if (st != null) {
            val horses = ArrayList<Pair<Int, Boolean>>()
            val ha = st.optJSONArray("horses")
            if (ha != null) for (k in 0 until ha.length()) { val a = ha.optJSONArray(k) ?: continue; horses.add(a.optInt(0) to a.optBoolean(1)) }
            val delta = ArrayList<Pair<Int, Double>>()
            val da = st.optJSONArray("delta")
            if (da != null) for (k in 0 until da.length()) { val a = da.optJSONArray(k) ?: continue; delta.add((a.optInt(0) + 2) % 4 to a.optDouble(1)) }
            val fans = ArrayList<Fan>()
            val fa = st.optJSONArray("fans")
            if (fa != null) for (k in 0 until fa.length()) { val a = fa.optJSONArray(k) ?: continue; fans.add(Fan(a.optString(0), a.optInt(1))) }
            settleDetail = SettleDetail(st.optInt("winner"), st.optInt("loser"), horses, st.optInt("hitCount"), st.optInt("kongCount"),
                st.optInt("baseFan"), st.optInt("finalFan"), st.optBoolean("capped"), st.optDouble("horsePts"),
                st.optDouble("finalScore"), delta, st.optBoolean("isFalseWin"))
            lastFans = fans
            resultText = st.optString("resultText")
            screen = Screen.ROUND_OVER
        } else if (screen == Screen.ROUND_OVER) {
            settleDetail = null
            screen = Screen.PLAYING
        }
        message = s.optString("tip", message)
        val dc = s.optJSONObject("dice")
        if (dc != null) {
            diceN = dc.optInt("n")
            diceFirst = dc.optInt("first")
            diceUntil = SystemClock.elapsedRealtime() + dc.optLong("ms", 2500)
        } else diceUntil = 0
        selectedIdx = -1
        invalidate()
    }
    // 网页版主机快照（跨端对战）：座位 my=guestSeat，显示位映射 (st+off)%4
    private fun applyWebSnap(s: JSONObject) {
        val my = guestSeat
        val oldHand = engine.players[0].hand
        val oldSelTile = if (selectedIdx in oldHand.indices) oldHand[selectedIdx] else -1
        val g = s.optJSONObject("g") ?: return
        val me = g.optJSONObject(my.toString()) ?: return
        val off = (4 - my) % 4
        val e = GameEngine()
        val names = s.optJSONArray("names")
        val scores = s.optJSONArray("scores")
        val meldsO = s.optJSONObject("melds")
        val riversO = s.optJSONObject("rivers")
        val cntsO = s.optJSONObject("cnts")
        for (st in 0..3) {
            val p = e.players[(st + off) % 4]
            if (names != null) p.name = names.optString(st)
            if (scores != null) p.score = scores.optDouble(st)
            meldsO?.optJSONArray(st.toString())?.let { ms ->
                for (k in 0 until ms.length()) {
                    val m = ms.optJSONObject(k) ?: continue
                    p.melds.add(Meld(Meld.Type.PUNG, m.optInt("t"), 0, if (m.optBoolean("hid")) -1 else 0, m.optBoolean("k")))
                }
            }
            riversO?.optJSONArray(st.toString())?.let { rv ->
                for (k in 0 until rv.length()) p.discards.add(rv.optInt(k))
            }
            if (st != my) repeat(cntsO?.optInt(st.toString(), 13) ?: 13) { p.hand.add(0) }
        }
        me.optJSONArray("hand")?.let { h -> for (k in 0 until h.length()) e.players[0].hand.add(h.optInt(k)) }
        val op = optimistic
        if (op >= 0) {
            if (SystemClock.elapsedRealtime() - optimisticAt > 3000) {
                optimistic = -1
                discardAnim = null
            } else {
                val h0 = e.players[0].hand
                val hi = h0.indexOf(op)
                if (hi >= 0) h0.removeAt(hi)
                val rv = riversO?.optJSONArray(my.toString())
                if (rv != null && rv.length() > 0 && rv.optInt(rv.length() - 1, -1) == op) {
                    optimistic = -1
                    discardAnim = null
                }
            }
        }
        e.dealer = off % 4
        e.current = if (me.optBoolean("myTurn")) 0 else (off + 1) % 4
        repeat(s.optInt("deck", 0).coerceIn(0, 136)) { e.wall.add(0) }
        e.horseWall = emptyList()
        e.lastTile = s.optInt("lastDiscard", -1)
        e.phase = GameEngine.Phase.DISCARD
        engine = e
        engine.horsePts = s.optDouble("horsePts", 1.0)
        roundNo = s.optInt("round", 1)
        snapDifficulty = "联机"
        val hand0 = e.players[0].hand
        newTileIdx = if (me.optBoolean("isNew") && hand0.isNotEmpty()) hand0.size - 1 else -1
        s.optJSONObject("ack")?.optInt(my.toString(), 0)?.let { ack ->
            if (ack > 0) synchronized(pendingCmds) { pendingCmds.removeAll { it.s <= ack } }
        }
        val th = s.optJSONObject("think")
        if (th != null) {
            aiThinkPid = (th.optInt("seat") + off) % 4
            aiThinkDur = th.optLong("dur", 3000).coerceAtLeast(300)
            aiThinkUntil = SystemClock.elapsedRealtime() + th.optLong("remain", 1000)
        } else { aiThinkPid = -1; aiThinkUntil = 0 }
        val cl = me.optJSONObject("claim")
        if (cl != null && screen == Screen.PLAYING) {
            if (claimCtx == null) {
                val opts = ArrayList<ClaimOption>()
                if (cl.optBoolean("canKong")) opts.add(ClaimOption(ClaimOption.Type.KONG, cl.optInt("tile")))
                if (cl.optBoolean("canPong")) opts.add(ClaimOption(ClaimOption.Type.PONG, cl.optInt("tile")))
                claimCtx = ClaimCtx(mapOf(0 to opts), listOf(0), 0, (cl.optInt("from") + off) % 4)
                claimOpen = true
                claimDeadline = SystemClock.elapsedRealtime() + 6500
                handler.removeCallbacks(claimTimeout)
                handler.postDelayed(claimTimeout, 6500)
            }
        } else if (cl == null && claimCtx != null) {
            handler.removeCallbacks(claimTimeout)
            claimCtx = null; claimOpen = false
        }
        val stt = s.optJSONObject("settle")
        if (stt != null) {
            val horses = ArrayList<Pair<Int, Boolean>>()
            stt.optJSONArray("horses")?.let { ha ->
                for (k in 0 until ha.length()) { val a = ha.optJSONArray(k) ?: continue; horses.add(a.optInt(0) to a.optBoolean(1)) }
            }
            val delta = ArrayList<Pair<Int, Double>>()
            stt.optJSONArray("delta")?.let { da ->
                for (k in 0 until da.length()) { val a = da.optJSONArray(k) ?: continue; delta.add((a.optInt(0) + off) % 4 to a.optDouble(1)) }
            }
            val fans = ArrayList<Fan>()
            stt.optJSONArray("mults")?.let { ma ->
                for (k in 0 until ma.length()) { val a = ma.optJSONArray(k) ?: continue; fans.add(Fan(a.optString(0), a.optInt(1))) }
            }
            val fin = stt.optDouble("final", 0.0)
            val falseWin = stt.optBoolean("isFalseWin")
            settleDetail = SettleDetail(0, 0, horses, stt.optInt("hit", 0), 0,
                stt.optInt("baseMult", 1), Math.round(fin).toInt(), false,
                s.optDouble("horsePts", 1.0), fin, delta, falseWin)
            lastFans = fans
            resultText = if (falseWin) "诈胡" else stt.optString("title", "")
            screen = Screen.ROUND_OVER
        } else if (screen == Screen.ROUND_OVER) {
            settleDetail = null
            screen = Screen.PLAYING
        }
        val dc = s.optJSONObject("dice")
        if (dc != null) {
            diceN = dc.optInt("n")
            diceFirst = (dc.optInt("first") + off) % 4
            diceUntil = SystemClock.elapsedRealtime() + dc.optLong("remain", 2500)
        } else diceUntil = 0
        s.optJSONArray("sfxQ")?.let { q ->
            for (k in 0 until q.length()) {
                val ev = q.optJSONObject(k) ?: continue
                val seq = ev.optInt("seq", 0)
                if (seq > lastSfxSeq) {
                    lastSfxSeq = seq
                    when (ev.optString("n")) {
                        "tile" -> { Sfx.play("clack"); handler.postDelayed({ if (netActive) Sfx.tileName(ev.optInt("tile"), ev.optBoolean("female")) }, 180) }
                        "liuju" -> Sfx.play("liuju")
                        else -> Sfx.voice(ev.optString("n"), ev.optBoolean("female"))
                    }
                }
            }
        }
        if (s.optBoolean("wallout") && settleDetail == null) message = "流局 · 等待主机开下一局…"
        message = if (cl != null) me.optString("tip", "轮到你决策：碰 / 杠 / 跳过") else s.optString("tip", message)
        val nh = e.players[0].hand
        selectedIdx = if (oldSelTile >= 0 && selectedIdx in nh.indices && nh[selectedIdx] == oldSelTile) selectedIdx else -1
        invalidate()
    }
    fun isAtMenu(): Boolean = screen == Screen.MENU
    fun exitToLobby() {
        if (role == 2 && roomCode != null && screen == Screen.PLAYING) {
            sendCmd(JSONObject().put("t", "exit"))
        }
        netActive = false
        handler.removeCallbacksAndMessages(null)
        if (role == 1 && roomCode != null) Cloud.deleteRoom(roomCode!!)
        screen = Screen.MENU
    }
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        netActive = false
    }
    private fun doClaim(type: ClaimOption.Type) {
        val ctx = claimCtx ?: return
        handler.removeCallbacks(claimTimeout)
        if (role == 2) {
            val act = when (type) {
                ClaimOption.Type.PONG -> "pong"; ClaimOption.Type.KONG -> "kong"; else -> "skip"
            }
            sendCmd(JSONObject().put("t", "claim").put("act", act))
            claimCtx = null; claimOpen = false
            message = "已选择 · 等待主机确认…"
            invalidate()
            return
        }
        aiPending?.let { handler.removeCallbacks(it) }
        aiThinkUntil = 0; aiThinkPid = -1
        claimOpen = false
        val pid = ctx.order[ctx.index]
        when (type) {
            ClaimOption.Type.PONG -> { Sfx.play("pong"); if (role == 1) sendSfx(JSONObject().put("n", "pong").put("female", engine.players[pid].female)); engine.applyPong(pid, engine.lastTile, ctx.from); claimCtx = null; enterDiscard(pid) }
            ClaimOption.Type.KONG -> { Sfx.play("kong"); if (role == 1) sendSfx(JSONObject().put("n", "kong").put("female", engine.players[pid].female)); engine.applyKong(pid, engine.lastTile, ctx.from, false); claimCtx = null; enterDiscard(pid) }
            else -> advanceClaim()
        }
    }
    private fun advanceClaim() {
        val ctx = claimCtx ?: return
        handler.removeCallbacks(claimTimeout)
        if (role == 2) {
            claimCtx = null; claimOpen = false
            sendCmd(JSONObject().put("t", "claim").put("act", "skip"))
            message = "已跳过 · 等待其他玩家…"
            invalidate()
            return
        }
        aiPending?.let { handler.removeCallbacks(it) }
        aiThinkUntil = 0; aiThinkPid = -1
        claimCtx = null
        claimOpen = false
        resolveResponses(ctx.responses, ctx.order, ctx.index + 1, ctx.from, skipDelay = true)
    }
    private fun sendCmd(o: JSONObject) {
        if (role != 2 || roomCode == null) return
        o.put("p", guestSeat); o.put("s", ++cmdSeq)
        synchronized(pendingCmds) {
            pendingCmds.add(PendingCmd(cmdSeq, o))
            if (pendingCmds.size > 12) pendingCmds.subList(0, pendingCmds.size - 12).clear()
        }
        flushCmds()
    }
    private fun flushCmds() {
        if (role != 2 || roomCode == null) return
        val list = synchronized(pendingCmds) { pendingCmds.toList() }
        for (pc in list) Cloud.rpc("mj_push_cmd", JSONObject()
            .put("p_code", roomCode!!).put("p_cmd", pc.o)
            .put("p_name", myNetName).put("p_sender", guestSeat)) { _, _ -> }
    }
    private fun sendSfx(o: JSONObject) {
        if (role != 1 || roomCode == null) return
        Cloud.rpc("mj_push_sfx", JSONObject().put("p_code", roomCode!!).put("p_evt", o)) { _, _ -> }
    }
}
