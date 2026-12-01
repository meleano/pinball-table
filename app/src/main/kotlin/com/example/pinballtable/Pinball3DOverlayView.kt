package com.example.pinballtable

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import kotlin.math.min
import kotlin.math.sin

/**
 * Transparent HUD + Multitouch Control Overlay drawn on top of the 3D GLSurfaceView.
 * Provides responsive top HUD (Score, High Score, Balls, MESAS, Sound, Pause, CAM, 2D),
 * bottom translucent flipper & launch touch zones, arcade banners, and Pause/Game Over modal.
 */
class Pinball3DOverlayView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    interface Callbacks {
        fun onLeftFlipperChanged(pressed: Boolean)
        fun onRightFlipperChanged(pressed: Boolean)
        fun onPlungerHeldChanged(held: Boolean)
        fun onPlungerReleased()
        fun onOpenTablePicker()
        fun onToggleSound(): Boolean
        fun onTogglePause()
        fun onCycleCamera()
        fun onBackTo2D()
        fun onRestartGame()
        fun onOpenTiltSettings()
    }

    var callbacks: Callbacks? = null

    @Volatile
    var snapshot: Pinball3DRenderer.HudSnapshot? = null

    @Volatile
    var highScore: Int = 0

    @Volatile
    var soundEnabled: Boolean = true

    private var topInsetPx = 0f
    private var bottomInsetPx = 0f

    private var hudRect = RectF()
    private var btnTablesRect = RectF()
    private var btnSoundRect = RectF()
    private var btnPauseRect = RectF()
    private var btnCamRect = RectF()
    private var btn2DRect = RectF()
    private var btnTiltGaugeRect = RectF()

    private var leftFlipperZone = RectF()
    private var launchZone = RectF()
    private var rightFlipperZone = RectF()

    private var overlayPrimaryBtn = RectF()
    private var overlaySecondaryBtn = RectF()
    private var overlayTertiaryBtn = RectF()
    private var overlayQuaternaryBtn = RectF()

    private val activeLeftPointers = mutableSetOf<Int>()
    private val activeRightPointers = mutableSetOf<Int>()
    private var plungerPointerId = -1

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF80CBC4.toInt()
        textAlign = Paint.Align.CENTER
    }

    init {
        setWillNotDraw(false)
        setOnApplyWindowInsetsListener { _, insets ->
            val newTop: Float
            val newBottom: Float
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sys = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                newTop = sys.top.toFloat()
                newBottom = sys.bottom.toFloat()
            } else {
                @Suppress("DEPRECATION")
                newTop = insets.systemWindowInsetTop.toFloat()
                @Suppress("DEPRECATION")
                newBottom = insets.systemWindowInsetBottom.toFloat()
            }
            if (newTop != topInsetPx || newBottom != bottomInsetPx) {
                topInsetPx = newTop
                bottomInsetPx = newBottom
                if (width > 0 && height > 0) {
                    updateLayoutRects(width, height)
                    invalidate()
                }
            }
            insets
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestApplyInsets()
    }

    fun clearTouchState() {
        activeLeftPointers.clear()
        activeRightPointers.clear()
        plungerPointerId = -1
        callbacks?.onLeftFlipperChanged(false)
        callbacks?.onRightFlipperChanged(false)
        callbacks?.onPlungerHeldChanged(false)
    }

    private fun getStatusBarHeight(): Float {
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) resources.getDimensionPixelSize(resId).toFloat() else 48f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateLayoutRects(w, h)
    }

    private fun updateLayoutRects(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val fw = w.toFloat()
        val fh = h.toFloat()
        val dp = resources.displayMetrics.density

        val topPad = if (topInsetPx > 0f) topInsetPx else getStatusBarHeight().coerceIn(24f * dp, 48f * dp)
        val bottomInset = if (bottomInsetPx > 0f) bottomInsetPx + 6f * dp else 18f * dp
        val hudH = (56f * dp).coerceIn(fh * 0.058f, fh * 0.088f)
        hudRect = RectF(0f, topPad, fw, topPad + hudH)

        // Top HUD buttons laid out right-to-left: MESAS | Sound | Pause | CAM | 2D
        val btnH = (hudH * 0.64f).coerceIn(30f * dp, 42f * dp)
        val btnTop = hudRect.centerY() - btnH / 2f
        val marginR = 6f * dp
        val bGap = 4f * dp
        val smallW = (33f * dp).coerceAtMost(fw * 0.092f)
        val camW = (40f * dp).coerceAtMost(fw * 0.11f)
        val tablesW = (50f * dp).coerceAtMost(fw * 0.145f)

        btn2DRect = RectF(fw - marginR - smallW, btnTop, fw - marginR, btnTop + btnH)
        btnCamRect = RectF(btn2DRect.left - bGap - camW, btnTop, btn2DRect.left - bGap, btnTop + btnH)
        btnPauseRect = RectF(btnCamRect.left - bGap - smallW, btnTop, btnCamRect.left - bGap, btnTop + btnH)
        btnSoundRect = RectF(btnPauseRect.left - bGap - smallW, btnTop, btnPauseRect.left - bGap, btnTop + btnH)
        btnTablesRect = RectF(btnSoundRect.left - bGap - tablesW, btnTop, btnSoundRect.left - bGap, btnTop + btnH)

        // Bottom translucent apron control zones
        val zoneH = (56f * dp).coerceIn(fh * 0.068f, fh * 0.095f)
        val zoneBot = fh - bottomInset
        val zoneTop = zoneBot - zoneH
        val pad = 8f * dp
        val centerW = (fw * 0.30f).coerceIn(104f * dp, 148f * dp)
        val cx = fw * 0.5f

        launchZone = RectF(cx - centerW * 0.5f, zoneTop, cx + centerW * 0.5f, zoneBot)
        leftFlipperZone = RectF(pad, zoneTop, launchZone.left - pad, zoneBot)
        rightFlipperZone = RectF(launchZone.right + pad, zoneTop, fw - pad, zoneBot)

        // Plumb-Bob Tilt gauge hitbox directly below top-left HUD bar
        val gaugeR = 17f * dp
        val gaugeCx = gaugeR + 10f * dp
        val gaugeCy = hudRect.bottom + gaugeR + 10f * dp
        btnTiltGaugeRect = RectF(
            gaugeCx - gaugeR - 6f * dp,
            gaugeCy - gaugeR - 6f * dp,
            gaugeCx + gaugeR + 6f * dp,
            gaugeCy + gaugeR + 12f * dp
        )

        // Modal overlay buttons (Pause / Game Over)
        val modalW = fw * 0.68f
        val modalBtnH = (44f * dp).coerceIn(fh * 0.052f, fh * 0.075f)
        val cy = fh * 0.45f
        overlayPrimaryBtn = RectF(cx - modalW * 0.5f, cy, cx + modalW * 0.5f, cy + modalBtnH)
        overlaySecondaryBtn = RectF(cx - modalW * 0.5f, cy + modalBtnH + 10f * dp, cx + modalW * 0.5f, cy + modalBtnH * 2f + 10f * dp)
        overlayTertiaryBtn = RectF(cx - modalW * 0.5f, cy + modalBtnH * 2f + 20f * dp, cx + modalW * 0.5f, cy + modalBtnH * 3f + 20f * dp)
        overlayQuaternaryBtn = RectF(cx - modalW * 0.5f, cy + modalBtnH * 3f + 30f * dp, cx + modalW * 0.5f, cy + modalBtnH * 4f + 30f * dp)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val snap = snapshot ?: return
        val dp = resources.displayMetrics.density

        // 1. Translucent dark top HUD bar
        fillPaint.color = 0xD8101624.toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), hudRect.bottom, fillPaint)
        strokePaint.color = 0x33FFFFFF
        strokePaint.strokeWidth = 1f * dp
        canvas.drawLine(0f, hudRect.bottom, width.toFloat(), hudRect.bottom, strokePaint)

        val leftX = 8f * dp
        val rightLimit = (btnTablesRect.left - 6f * dp).coerceAtLeast(leftX + 36f * dp)
        val availLeftW = rightLimit - leftX
        val labelSize = (hudRect.height() * 0.20f).coerceIn(9f * dp, 12.5f * dp)
        val scoreSize = (hudRect.height() * 0.38f).coerceIn(15f * dp, 22f * dp)

        canvas.save()
        canvas.clipRect(leftX, hudRect.top, rightLimit, hudRect.bottom)

        val multStr = if (snap.multiplier > 1) " ${snap.multiplier}X" else ""
        val ballsStr = "B:${snap.ballsRemaining}$multStr"
        textPaint.textSize = labelSize
        val ballsW = textPaint.measureText(ballsStr)
        val maxNameW = (availLeftW - ballsW - 6f * dp).coerceAtLeast(32f * dp)
        var title = snap.tableName.uppercase()
        while (title.length > 4 && textPaint.measureText(title) > maxNameW) {
            title = title.dropLast(1)
        }
        val topLineY = hudRect.top + hudRect.height() * 0.34f
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = 0xFF90A4AE.toInt()
        canvas.drawText(title, leftX, topLineY, textPaint)

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = 0xFF80CBC4.toInt()
        canvas.drawText(ballsStr, rightLimit, topLineY, textPaint)

        val botLineY = hudRect.bottom - hudRect.height() * 0.16f
        val scoreStr = String.format("%,d", snap.score)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = scoreSize
        textPaint.color = 0xFFFFD54F.toInt()
        canvas.drawText(scoreStr, leftX, botLineY, textPaint)

        val scoreW = textPaint.measureText(scoreStr)
        val recStr = "R ${String.format("%,d", highScore)}"
        textPaint.textSize = (labelSize * 0.92f).coerceAtLeast(8.5f * dp)
        if (scoreW + textPaint.measureText(recStr) + 6f * dp <= availLeftW) {
            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.color = 0xB3FFFFFF.toInt()
            canvas.drawText(recStr, rightLimit, botLineY - 2f * dp, textPaint)
        }
        canvas.restore()

        drawHudButton(canvas, btnTablesRect, "MESAS", 0xFF1E293B.toInt(), snap.accentPrimary)
        drawHudButton(canvas, btnSoundRect, if (soundEnabled) "🔊" else "🔇", 0xFF1E293B.toInt(), Color.WHITE)
        drawHudButton(canvas, btnPauseRect, if (snap.phase == PinballEngine.Phase.PAUSED) "▶" else "❚❚", 0xFF1E293B.toInt(), Color.WHITE)
        drawHudButton(canvas, btnCamRect, snap.cameraLabel, 0xFF1E293B.toInt(), 0xFFFFD54F.toInt())
        drawHudButton(canvas, btn2DRect, "2D", 0xFF1E293B.toInt(), 0xFF80D8FF.toInt())

        // 1b. TILT power-cut scrim & live Plumb-Bob pendulum indicator
        if (snap.tilted) {
            val pulse = 0.5f + 0.5f * sin(System.nanoTime() / 130_000_000.0).toFloat()
            fillPaint.color = ((64 + (pulse * 40f).toInt()) shl 24) or 0x002B0408
            canvas.drawRect(0f, hudRect.bottom, width.toFloat(), height.toFloat(), fillPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = (width * 0.11f).coerceIn(42f, 76f)
            textPaint.color = ((180 + (pulse * 75f).toInt()) shl 24) or 0x00FF1744
            canvas.drawText("T I L T", width * 0.5f, height * 0.48f, textPaint)
        }
        drawPlumbBobGauge3D(canvas, snap, dp)

        // 2. Arcade center banner
        snap.bannerText?.let { msg ->
            if (snap.bannerTimer > 0f) {
                val alpha = (min(1f, snap.bannerTimer * 1.5f) * 255).toInt().coerceIn(0, 255)
                val bW = width * 0.72f
                val bH = 44f * dp
                val bRect = RectF((width - bW) * 0.5f, hudRect.bottom + 14f * dp, (width + bW) * 0.5f, hudRect.bottom + 14f * dp + bH)
                fillPaint.color = ((alpha * 0.84f).toInt() shl 24) or 0x000A0D14
                canvas.drawRoundRect(bRect, 12f * dp, 12f * dp, fillPaint)
                strokePaint.color = (alpha shl 24) or (snap.accentPrimary and 0x00FFFFFF)
                strokePaint.strokeWidth = 2f * dp
                canvas.drawRoundRect(bRect, 12f * dp, 12f * dp, strokePaint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.textSize = 16f * dp
                textPaint.color = (alpha shl 24) or 0x00FFD54F
                val yOff = (textPaint.descent() + textPaint.ascent()) * 0.5f
                canvas.drawText(msg, bRect.centerX(), bRect.centerY() - yOff, textPaint)
            }
        }

        // 3. Bottom translucent multitouch controls (Left Flipper, Launch, Right Flipper)
        drawApronButton(canvas, leftFlipperZone, "◀  L", snap.leftPressed, snap.flipperActiveColor, snap.flipperColor)
        drawApronButton(canvas, rightFlipperZone, "R  ▶", snap.rightPressed, snap.flipperActiveColor, snap.flipperColor)

        if (snap.launchAvailable) {
            val pulse = 0.5f + 0.5f * sin(System.nanoTime() / 160_000_000.0).toFloat()
            fillPaint.color = if (snap.plungerHeld) 0xE6FF8F00.toInt() else 0xDD1565C0.toInt()
            canvas.drawRoundRect(launchZone, 14f * dp, 14f * dp, fillPaint)
            if (snap.plungerCharge > 0.01f) {
                val fillW = (launchZone.width() - 6f * dp) * snap.plungerCharge
                fillPaint.color = 0xAAFFD600.toInt()
                canvas.drawRoundRect(
                    RectF(launchZone.left + 3f * dp, launchZone.top + 3f * dp, launchZone.left + 3f * dp + fillW, launchZone.bottom - 3f * dp),
                    11f * dp, 11f * dp, fillPaint
                )
            }
            strokePaint.color = if (pulse > 0.5f || snap.plungerHeld) 0xFFFFD600.toInt() else 0xFF64B5F6.toInt()
            strokePaint.strokeWidth = 2.5f * dp
            canvas.drawRoundRect(launchZone, 14f * dp, 14f * dp, strokePaint)

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = Color.WHITE
            textPaint.textSize = (launchZone.height() * 0.34f).coerceIn(13f * dp, 19f * dp)
            val label = if (snap.plungerHeld) "SUELTA ${(snap.plungerCharge * 100).toInt()}%" else "LANZAR"
            val yOff = (textPaint.descent() + textPaint.ascent()) * 0.5f
            canvas.drawText(label, launchZone.centerX(), launchZone.centerY() - yOff, textPaint)
        }

        // 4. Pause / Game Over overlay
        if (snap.phase == PinballEngine.Phase.PAUSED || snap.phase == PinballEngine.Phase.GAMEOVER) {
            fillPaint.color = 0xCC070A12.toInt()
            canvas.drawRect(0f, hudRect.bottom, width.toFloat(), height.toFloat(), fillPaint)

            val cx = width * 0.5f
            val titleY = height * 0.34f
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = 0xFFFFD54F.toInt()
            textPaint.textSize = (width * 0.085f).coerceIn(34f, 68f)
            canvas.drawText(if (snap.phase == PinballEngine.Phase.GAMEOVER) "GAME OVER" else "PAUSA (3D)", cx, titleY, textPaint)

            textPaint.color = Color.WHITE
            textPaint.textSize = (width * 0.048f).coerceIn(22f, 38f)
            canvas.drawText("Puntuación: ${String.format("%,d", snap.score)}", cx, titleY + 34f * dp, textPaint)

            subTextPaint.textSize = (width * 0.036f).coerceIn(16f, 28f)
            canvas.drawText("Récord en ${snap.tableName}: ${String.format("%,d", highScore)}", cx, titleY + 58f * dp, subTextPaint)

            val primaryText = if (snap.phase == PinballEngine.Phase.GAMEOVER) "JUGAR DE NUEVO" else "CONTINUAR"
            drawHudButton(canvas, overlayPrimaryBtn, primaryText, snap.accentPrimary, Color.BLACK)
            drawHudButton(canvas, overlaySecondaryBtn, "CAMBIAR MESA", 0xFF1E293B.toInt(), Color.WHITE)
            drawHudButton(canvas, overlayTertiaryBtn, "VOLVER A MODO 2D", 0xFF1E293B.toInt(), 0xFF80D8FF.toInt())
            drawHudButton(canvas, overlayQuaternaryBtn, "⚙ AJUSTES PÉNDULO TILT", 0xFF1E293B.toInt(), 0xFFFFD54F.toInt())
        }
    }

    private fun drawPlumbBobGauge3D(canvas: Canvas, snap: Pinball3DRenderer.HudSnapshot, dp: Float) {
        val r = 17f * dp
        val cx = r + 10f * dp
        val cy = hudRect.bottom + r + 10f * dp
        val enabled = snap.tiltEnabled
        val flash = snap.tiltContactFlash
        val tilted = snap.tilted
        val warnings = snap.tiltWarnings
        val maxW = snap.tiltMaxWarnings.coerceIn(1, 5)

        fillPaint.color = 0xAA0A101E.toInt()
        canvas.drawCircle(cx, cy, r + 3f * dp, fillPaint)

        strokePaint.color = when {
            !enabled -> 0xFF475569.toInt()
            tilted -> 0xFFFF1744.toInt()
            flash > 0.15f -> Color.WHITE
            warnings >= maxW - 1 && warnings > 0 -> 0xFFFF5252.toInt()
            warnings > 0 -> 0xFFFFB300.toInt()
            else -> 0xFF94A3B8.toInt()
        }
        strokePaint.strokeWidth = (2.2f + flash * 1.5f) * dp
        canvas.drawCircle(cx, cy, r, strokePaint)

        if (!enabled) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 8.5f * dp
            textPaint.color = 0xFF94A3B8.toInt()
            val yOff = (textPaint.descent() + textPaint.ascent()) * 0.5f
            canvas.drawText("OFF", cx, cy - yOff, textPaint)
            return
        }

        val safeBobX = if (snap.tiltBobX.isFinite()) snap.tiltBobX.coerceIn(-1f, 1f) else 0f
        val safeBobY = if (snap.tiltBobY.isFinite()) snap.tiltBobY.coerceIn(-1f, 1f) else 0f
        val bx = cx + safeBobX * (r - 4.5f * dp)
        val by = cy + safeBobY * (r - 4.5f * dp)
        strokePaint.color = 0x99CBD5E1.toInt()
        strokePaint.strokeWidth = 1.4f * dp
        canvas.drawLine(cx, cy, bx, by, strokePaint)
        fillPaint.color = if (tilted) 0xFFFF1744.toInt() else if (warnings > 0) 0xFFFFD54F.toInt() else 0xFF80D8FF.toInt()
        canvas.drawCircle(bx, by, 4.2f * dp, fillPaint)
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = 1f * dp
        canvas.drawCircle(bx, by, 4.2f * dp, strokePaint)

        val pipY = cy + r + 6.5f * dp
        val pipStep = (6.5f * dp).coerceAtMost((r * 2f) / maxW.coerceAtLeast(1))
        val startPipX = cx - (maxW - 1) * pipStep * 0.5f
        for (i in 0 until maxW) {
            val px = startPipX + i * pipStep
            val lit = i < warnings || tilted
            fillPaint.color = when {
                tilted -> 0xFFFF1744.toInt()
                lit && warnings >= maxW - 1 -> 0xFFFF5252.toInt()
                lit -> 0xFFFFB300.toInt()
                else -> 0x55475569
            }
            canvas.drawCircle(px, pipY, 2.2f * dp, fillPaint)
        }
    }

    private fun drawHudButton(canvas: Canvas, rect: RectF, label: String, bg: Int, fg: Int) {
        val dp = resources.displayMetrics.density
        fillPaint.color = bg
        canvas.drawRoundRect(rect, 8f * dp, 8f * dp, fillPaint)
        strokePaint.color = 0x55FFFFFF
        strokePaint.strokeWidth = 1.2f * dp
        canvas.drawRoundRect(rect, 8f * dp, 8f * dp, strokePaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = fg
        var ts = (rect.height() * 0.38f).coerceIn(9.5f * dp, 15f * dp)
        textPaint.textSize = ts
        val maxW = (rect.width() - 5f * dp).coerceAtLeast(10f)
        val measured = textPaint.measureText(label)
        if (measured > maxW && measured > 0f) {
            ts *= maxW / measured
            textPaint.textSize = ts
        }
        val yOff = (textPaint.descent() + textPaint.ascent()) * 0.5f
        canvas.drawText(label, rect.centerX(), rect.centerY() - yOff, textPaint)
    }

    private fun drawApronButton(canvas: Canvas, rect: RectF, label: String, pressed: Boolean, accent: Int, border: Int) {
        val dp = resources.displayMetrics.density
        fillPaint.color = if (pressed) ((accent and 0x00FFFFFF) or 0xCC000000.toInt()) else 0x99101828.toInt()
        canvas.drawRoundRect(rect, 14f * dp, 14f * dp, fillPaint)
        strokePaint.color = if (pressed) Color.WHITE else ((border and 0x00FFFFFF) or 0xAA000000.toInt())
        strokePaint.strokeWidth = if (pressed) 2.5f * dp else 1.5f * dp
        canvas.drawRoundRect(rect, 14f * dp, 14f * dp, strokePaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = if (pressed) Color.BLACK else 0xEEFFFFFF.toInt()
        textPaint.textSize = (rect.height() * 0.36f).coerceIn(13f * dp, 20f * dp)
        val yOff = (textPaint.descent() + textPaint.ascent()) * 0.5f
        canvas.drawText(label, rect.centerX(), rect.centerY() - yOff, textPaint)
    }

    private fun hitRect(rect: RectF, x: Float, y: Float, slopPx: Float): Boolean =
        x >= rect.left - slopPx && x <= rect.right + slopPx && y >= rect.top - slopPx && y <= rect.bottom + slopPx

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val snap = snapshot
        val actionMasked = event.actionMasked
        val actionIndex = event.actionIndex
        val pointerId = event.getPointerId(actionIndex)
        val isTapDown = actionMasked == MotionEvent.ACTION_DOWN || actionMasked == MotionEvent.ACTION_POINTER_DOWN
        val tapX = event.getX(actionIndex)
        val tapY = event.getY(actionIndex)
        val slop = 4f * resources.displayMetrics.density

        if (snap != null && (snap.phase == PinballEngine.Phase.PAUSED || snap.phase == PinballEngine.Phase.GAMEOVER)) {
            if (isTapDown) {
                when {
                    overlayPrimaryBtn.contains(tapX, tapY) -> {
                        if (snap.phase == PinballEngine.Phase.GAMEOVER) callbacks?.onRestartGame()
                        else callbacks?.onTogglePause()
                    }
                    overlaySecondaryBtn.contains(tapX, tapY) || hitRect(btnTablesRect, tapX, tapY, slop) -> {
                        clearTouchState()
                        callbacks?.onOpenTablePicker()
                    }
                    overlayTertiaryBtn.contains(tapX, tapY) || hitRect(btn2DRect, tapX, tapY, slop) -> {
                        clearTouchState()
                        callbacks?.onBackTo2D()
                    }
                    overlayQuaternaryBtn.contains(tapX, tapY) || hitRect(btnTiltGaugeRect, tapX, tapY, slop) -> {
                        clearTouchState()
                        callbacks?.onOpenTiltSettings()
                    }
                    hitRect(btnSoundRect, tapX, tapY, slop) -> {
                        soundEnabled = callbacks?.onToggleSound() ?: soundEnabled
                        invalidate()
                    }
                    hitRect(btnPauseRect, tapX, tapY, slop) && snap.phase == PinballEngine.Phase.PAUSED -> {
                        callbacks?.onTogglePause()
                    }
                }
            }
            return true
        }

        // Top HUD & Plumb-Bob Tilt gauge respond cleanly on BOTH single-touch AND multitouch (even while holding a flipper!)
        if (isTapDown) {
            when {
                hitRect(btnTablesRect, tapX, tapY, slop) -> { clearTouchState(); callbacks?.onOpenTablePicker(); return true }
                hitRect(btnSoundRect, tapX, tapY, slop) -> {
                    soundEnabled = callbacks?.onToggleSound() ?: soundEnabled
                    invalidate()
                    return true
                }
                hitRect(btnPauseRect, tapX, tapY, slop) -> { clearTouchState(); callbacks?.onTogglePause(); return true }
                hitRect(btnCamRect, tapX, tapY, slop) -> { callbacks?.onCycleCamera(); return true }
                hitRect(btn2DRect, tapX, tapY, slop) -> { clearTouchState(); callbacks?.onBackTo2D(); return true }
                hitRect(btnTiltGaugeRect, tapX, tapY, slop) -> { clearTouchState(); callbacks?.onOpenTiltSettings(); return true }
            }
        }

        when (actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                assignPointer(pointerId, tapX, tapY, snap?.launchAvailable == true)
            }
            MotionEvent.ACTION_MOVE -> {
                val launchAvail = snap?.launchAvailable == true
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    if (pid == plungerPointerId) continue
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (isInLeftFlipperArea(x, y, launchAvail)) activeLeftPointers.add(pid) else activeLeftPointers.remove(pid)
                    if (isInRightFlipperArea(x, y, launchAvail)) activeRightPointers.add(pid) else activeRightPointers.remove(pid)
                }
                syncFlippers()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                releasePointer(pointerId)
            }
            MotionEvent.ACTION_CANCEL -> {
                clearTouchState()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun isInLeftFlipperArea(x: Float, y: Float, launchAvail: Boolean): Boolean {
        if (leftFlipperZone.contains(x, y)) return true
        val inLaunch = launchAvail && launchZone.contains(x, y)
        return !inLaunch && y > hudRect.bottom && x < width * 0.5f
    }

    private fun isInRightFlipperArea(x: Float, y: Float, launchAvail: Boolean): Boolean {
        if (rightFlipperZone.contains(x, y)) return true
        val inLaunch = launchAvail && launchZone.contains(x, y)
        return !inLaunch && y > hudRect.bottom && x >= width * 0.5f
    }

    private fun assignPointer(pointerId: Int, x: Float, y: Float, launchAvail: Boolean) {
        if (launchAvail && launchZone.contains(x, y)) {
            plungerPointerId = pointerId
            callbacks?.onPlungerHeldChanged(true)
            return
        }
        if (isInLeftFlipperArea(x, y, launchAvail)) {
            activeLeftPointers.add(pointerId)
        } else if (isInRightFlipperArea(x, y, launchAvail)) {
            activeRightPointers.add(pointerId)
        }
        syncFlippers()
    }

    private fun releasePointer(pointerId: Int) {
        if (pointerId == plungerPointerId) {
            plungerPointerId = -1
            callbacks?.onPlungerReleased()
            return
        }
        activeLeftPointers.remove(pointerId)
        activeRightPointers.remove(pointerId)
        syncFlippers()
    }

    private fun syncFlippers() {
        callbacks?.onLeftFlipperChanged(activeLeftPointers.isNotEmpty())
        callbacks?.onRightFlipperChanged(activeRightPointers.isNotEmpty())
    }
}
