package com.bingoxxxxx.gdmahjong.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View

class LobbyView(context: Context) : View(context) {

    var onSingle: () -> Unit = {}
    var onCreate: () -> Unit = {}
    var onJoin: () -> Unit = {}

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val feltPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val btnPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val btnEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 0, 0, 0) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val tilesP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val faceP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private class Btn(val label: String, val sub: String, val fill: Int, val r: RectF)

    private var btns: List<Btn> = emptyList()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val fw = w.toFloat(); val fh = h.toFloat()
        bgPaint.shader = LinearGradient(0f, 0f, 0f, fh,
            Color.rgb(24, 34, 28), Color.rgb(12, 18, 14), Shader.TileMode.CLAMP)
        val bw = fw * 0.62f; val bh = fh * 0.105f; val gap = fh * 0.035f
        val y0 = fh * 0.46f
        btns = listOf(
            Btn("单机对战", "三种难度 · 人机同桌", Color.rgb(46, 140, 88),
                RectF((fw - bw) / 2, y0, (fw + bw) / 2, y0 + bh)),
            Btn("创建房间", "当主机 · 等好友加入", Color.rgb(52, 118, 178),
                RectF((fw - bw) / 2, y0 + bh + gap, (fw + bw) / 2, y0 + bh * 2 + gap)),
            Btn("加入房间", "输房间码 · 加入对战", Color.rgb(196, 132, 46),
                RectF((fw - bw) / 2, y0 + (bh + gap) * 2, (fw + bw) / 2, y0 + bh * 3 + gap * 2))
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        feltPaint.color = Color.argb(40, 255, 255, 255)
        canvas.drawCircle(w / 2, h * 0.30f, w * 0.9f, feltPaint)

        val tw = w * 0.085f; val th = tw * 1.36f
        val tiles = listOf("中" to Color.rgb(198, 52, 44), "發" to Color.rgb(32, 118, 74),
            "筒" to Color.rgb(28, 96, 60), "發" to Color.rgb(32, 118, 74), "中" to Color.rgb(198, 52, 44))
        val cx0 = w / 2 - (tiles.size * (tw + 10) - 10) / 2
        tiles.forEachIndexed { i, (g, c) ->
            val x = cx0 + i * (tw + 10); val y = h * 0.115f
            canvas.drawRoundRect(x, y + 6, x + tw, y + th + 6, tw * 0.16f, tw * 0.16f, shadow)
            tilesP.color = Color.WHITE
            canvas.drawRoundRect(RectF(x, y, x + tw, y + th), tw * 0.16f, tw * 0.16f, tilesP)
            tilesP.color = c
            canvas.drawRoundRect(RectF(x + tw * 0.06f, y + tw * 0.06f, x + tw - tw * 0.06f, y + th - tw * 0.06f), tw * 0.12f, tw * 0.12f, tilesP)
            glyph.textSize = tw * 0.52f
            glyph.color = Color.WHITE
            canvas.drawText(g, x + tw / 2, y + th / 2 + tw * 0.18f, glyph)
        }

        text.textSize = h * 0.085f
        text.color = Color.rgb(255, 214, 100)
        text.setShadowLayer(8f, 0f, 4f, Color.argb(160, 0, 0, 0))
        canvas.drawText("广东麻将", w / 2, h * 0.335f, text)
        text.textSize = h * 0.036f
        text.color = Color.rgb(225, 236, 224)
        text.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        canvas.drawText("· 红中癞子 ·", w / 2, h * 0.395f, text)

        for (b in btns) {
            canvas.drawRoundRect(b.r, b.r.height() / 2, b.r.height() / 2, shadow)
            btnPaint.color = b.fill
            canvas.drawRoundRect(b.r, b.r.height() / 2, b.r.height() / 2, btnPaint)
            btnEdge.color = Color.argb(90, 255, 255, 255)
            btnEdge.strokeWidth = h * 0.004f
            canvas.drawRoundRect(b.r, b.r.height() / 2, b.r.height() / 2, btnEdge)
            text.textSize = b.r.height() * 0.40f
            text.color = Color.WHITE
            text.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            canvas.drawText(b.label, w / 2, b.r.centerY() - b.r.height() * 0.02f, text)
            text.textSize = b.r.height() * 0.21f
            text.color = Color.argb(215, 255, 255, 255)
            canvas.drawText(b.sub, w / 2, b.r.centerY() + b.r.height() * 0.26f, text)
        }

        text.textSize = h * 0.022f
        text.color = Color.argb(120, 255, 255, 255)
        canvas.drawText("1 主机 + 2 客人 + 1 电脑    联机需同一房间码", w / 2, h * 0.955f, text)
    }

    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.action == android.view.MotionEvent.ACTION_DOWN) {
            val x = e.x; val y = e.y
            for ((i, b) in btns.withIndex()) {
                if (b.r.contains(x, y)) {
                    performClick()
                    when (i) { 0 -> onSingle(); 1 -> onCreate(); 2 -> onJoin() }
                    return true
                }
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean { return super.performClick() }
}
