package com.example.pinballtable

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.AttributeSet
import android.view.MotionEvent
import android.util.Log
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-screen portrait (9:16) PinballView:
 * - Slim status-bar-safe top HUD (Score, High Score, Balls, Multiplier, Tables, Sound, Pause)
 * - Complete vertical 9:16 illustrated pinball table filling the entire remaining screen (zero extra space below!)
 * - Virtual controls integrated directly into the lower apron zone BELOW the flippers:
 *     - Lower-left apron: Left Flipper zone (multitouch)
 *     - Lower-center apron (below drain gap): Launch button (visible & active ONLY when ball is in launch lane; hold to charge, release to launch)
 *     - Lower-right apron: Right Flipper zone (multitouch)
 */
class PinballView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    interface HostCallbacks {
        fun onOpenTablePicker()
        fun onScoreUpdated(tableId: String, score: Int)
        fun onSoundToggled(enabled: Boolean)
        fun onOpenGLDemo()
        fun onOpenTiltSettings()
    }

    var callbacks: HostCallbacks? = null

    val engine = PinballEngine(TableCatalog.tables.first())
    private val soundEngine = SoundEngine()
    private val scoreStore = ScoreStore(context)

    private var highScore = 0
    private var hapticsEnabled = true

    // Layout rects computed in onSizeChanged
    private var hudRect = RectF()
    private var boardRect = RectF()

    // Top HUD button hitboxes
    private var btnTablesRect = RectF()
    private var btnSoundRect = RectF()
    private var btnPauseRect = RectF()

    // 3D demo button hitbox (GLDemoActivity) & Plumb-Bob Tilt gauge hitbox
    private var btn3DRect = RectF()
    private var btnTiltGaugeRect = RectF()

    // Integrated bottom-apron virtual control hitboxes (directly below the flippers, NO extra bar!)
    private var leftFlipperZone = RectF()
    private var launchZone = RectF()
    private var rightFlipperZone = RectF()

    // Overlay buttons (Pause / Game Over)
    private var overlayPrimaryBtn = RectF()
    private var overlaySecondaryBtn = RectF()
    private var overlayTertiaryBtn = RectF()

    // Safe system bar insets (updated via WindowInsets for edge-to-edge Android 15+)
    private var topInsetPx = 0f
    private var bottomInsetPx = 0f

    // Scale from world (540x960) to screen boardRect
    private var scale = 1f

    // Visual effects
    private data class Particle(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val color: Int)
    private data class FloatingText(var x: Float, var y: Float, val text: String, var life: Float, val color: Int)
    private val particles = mutableListOf<Particle>()
    private val floatingTexts = mutableListOf<FloatingText>()

    // Multitouch tracking
    private val activeLeftPointers = mutableSetOf<Int>()
    private val activeRightPointers = mutableSetOf<Int>()
    private var plungerPointerId: Int = -1

    // Reusable paints
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB0BEC5.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var animPhase = 0f

    // Frame loop
    private var running = false
    private var lastFrameNanos = 0L
    private val frameCallback = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.nanoTime()
            val dt = if (lastFrameNanos == 0L) 0.016f else ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.004f, 0.033f)
            lastFrameNanos = now

            animPhase += dt
            engine.step(dt)
            processGameEvents()
            updateVisualEffects(dt)

            invalidate()
            postOnAnimation(this)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        soundEngine.enabled = scoreStore.isSoundEnabled()
        hapticsEnabled = scoreStore.isHapticsEnabled()
        engine.tiltConfig = scoreStore.getTiltConfig()
        loadTable(TableCatalog.getById(scoreStore.getLastTableId()))

        setOnApplyWindowInsetsListener { _, insets ->
            val newTop: Float
            val newBottom: Float
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sys = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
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

    fun loadTable(table: TableDefinition) {
        scoreStore.setLastTableId(table.id)
        highScore = scoreStore.getHighScore(table.id)
        particles.clear()
        floatingTexts.clear()
        activeLeftPointers.clear()
        activeRightPointers.clear()
        plungerPointerId = -1
        engine.resetGame(table)
        invalidate()
    }

    fun resumeGame() {
        if (!running) {
            running = true
            lastFrameNanos = 0L
            postOnAnimation(frameCallback)
        }
    }

    fun pauseGame() {
        running = false
        removeCallbacks(frameCallback)
        engine.setPaused(true)
    }

    fun applyTiltConfig(cfg: TiltConfig) {
        scoreStore.setTiltConfig(cfg)
        engine.tiltConfig = cfg
        invalidate()
    }

    fun reloadTiltConfig(): TiltConfig {
        val cfg = scoreStore.getTiltConfig()
        engine.tiltConfig = cfg
        invalidate()
        return cfg
    }

    fun applySensorNudge(dx: Float, dy: Float, strength: Float) {
        post {
            if (running) {
                engine.nudge(dx, dy, strength)
            }
        }
    }

    fun releaseResources() {
        running = false
        removeCallbacks(frameCallback)
        soundEngine.release()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestApplyInsets()
        resumeGame()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        running = false
        removeCallbacks(frameCallback)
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

        // Safe top & bottom insets for status bar / cutout / navigation bar
        val topPad = if (topInsetPx > 0f) topInsetPx else getStatusBarHeight().coerceIn(24f * dp, 48f * dp)
        val bottomInset = if (bottomInsetPx > 0f) bottomInsetPx + 4f * dp else (16f * dp).coerceAtLeast(fh * 0.018f)
        val hudH = (56f * dp).coerceIn(fh * 0.058f, fh * 0.088f)

        hudRect = RectF(0f, topPad, fw, topPad + hudH)

        // Playfield fills ALL remaining vertical space below HUD (NO separate button bar!)
        val availW = (fw - 4f * dp).coerceAtLeast(100f)
        val availH = (fh - hudRect.bottom - bottomInset - 2f * dp).coerceAtLeast(120f)
        scale = min(availW / PinballEngine.WORLD_W, availH / PinballEngine.WORLD_H)
        val bw = PinballEngine.WORLD_W * scale
        val bh = PinballEngine.WORLD_H * scale
        val bx = (fw - bw) / 2f
        val by = hudRect.bottom + (availH - bh) / 2f
        boardRect = RectF(bx, by, bx + bw, by + bh)

        // Top HUD buttons laid out right-to-left with ergonomic dp sizing so they never overlap score text
        val btnH = (hudH * 0.66f).coerceIn(32f * dp, 44f * dp)
        val btnTop = hudRect.centerY() - btnH / 2f
        val marginR = 8f * dp
        val bGap = 5f * dp
        val iconBtnW = (36f * dp).coerceAtMost(fw * 0.10f)
        val tablesBtnW = (58f * dp).coerceAtMost(fw * 0.17f)

        btn3DRect = RectF(fw - marginR - iconBtnW, btnTop, fw - marginR, btnTop + btnH)
        btnPauseRect = RectF(btn3DRect.left - bGap - iconBtnW, btnTop, btn3DRect.left - bGap, btnTop + btnH)
        btnSoundRect = RectF(btnPauseRect.left - bGap - iconBtnW, btnTop, btnPauseRect.left - bGap, btnTop + btnH)
        btnTablesRect = RectF(btnSoundRect.left - bGap - tablesBtnW, btnTop, btnSoundRect.left - bGap, btnTop + btnH)

        // Virtual control zones integrated directly into the bottom apron BELOW the flippers!
        // Flippers sit at world y ≈ 845..880, so y = 876..960 is right beneath them inside the board.
        val zoneTop = boardRect.top + 876f * scale
        val zoneBot = (boardRect.bottom - 2f * dp).coerceAtLeast(zoneTop + 34f * dp).coerceAtMost(fh - bottomInset + 2f * dp)
        val zonePad = 6f * dp
        val centerW = (boardRect.width() * 0.32f).coerceIn(100f * dp, 150f * dp)
        val centerX = boardRect.left + TableCatalog.PLAY_CENTER_X * scale

        launchZone = RectF(centerX - centerW / 2f, zoneTop, centerX + centerW / 2f, zoneBot)
        leftFlipperZone = RectF(boardRect.left + zonePad, zoneTop, launchZone.left - zonePad, zoneBot)
        rightFlipperZone = RectF(launchZone.right + zonePad, zoneTop, boardRect.right - zonePad, zoneBot)

        // Plumb-Bob Tilt gauge hitbox in top-left cabinet corner
        val gaugeR = 17f * dp
        val gaugeCx = boardRect.left + gaugeR + 8f * dp
        val gaugeCy = boardRect.top + gaugeR + 8f * dp
        btnTiltGaugeRect = RectF(
            gaugeCx - gaugeR - 6f * dp,
            gaugeCy - gaugeR - 6f * dp,
            gaugeCx + gaugeR + 6f * dp,
            gaugeCy + gaugeR + 12f * dp
        )

        // Overlay modal buttons
        val modalW = fw * 0.68f
        val modalBtnH = (48f * dp).coerceIn(fh * 0.055f, fh * 0.085f)
        val cx = fw / 2f
        val cy = boardRect.centerY() + 10f * dp
        overlayPrimaryBtn = RectF(cx - modalW / 2f, cy, cx + modalW / 2f, cy + modalBtnH)
        overlaySecondaryBtn = RectF(cx - modalW / 2f, cy + modalBtnH + 12f * dp, cx + modalW / 2f, cy + modalBtnH * 2f + 12f * dp)
        overlayTertiaryBtn = RectF(cx - modalW / 2f, cy + modalBtnH * 2f + 24f * dp, cx + modalW / 2f, cy + modalBtnH * 3f + 24f * dp)
    }

    private fun processGameEvents() {
        val events = engine.drainEvents()
        for (ev in events) {
            soundEngine.playEvent(ev)
            when (ev) {
                is GameEvent.BumperHit -> {
                    spawnSparks(ev.x, ev.y, engine.table.theme.accentPrimary, 12)
                    addPopup(ev.x, ev.y - 18f, "+${ev.points}", engine.table.theme.accentPrimary)
                    vibrate(14)
                }
                is GameEvent.SlingshotHit -> {
                    spawnSparks(ev.x, ev.y, engine.table.theme.slingshotStroke, 8)
                    addPopup(ev.x, ev.y - 14f, "+${ev.points}", engine.table.theme.slingshotStroke)
                    vibrate(10)
                }
                is GameEvent.FlipperUp -> vibrate(6)
                is GameEvent.TargetHit -> {
                    spawnSparks(ev.x, ev.y, engine.table.theme.accentSecondary, 9)
                    addPopup(ev.x, ev.y - 14f, "+${ev.points}", engine.table.theme.accentSecondary)
                    vibrate(12)
                }
                is GameEvent.BankCompleted -> {
                    spawnSparks(ev.x, ev.y, Color.YELLOW, 20)
                    addPopup(ev.x, ev.y - 24f, "${ev.newMultiplier}X! +${ev.bonus}", Color.YELLOW)
                    vibrate(35)
                }
                is GameEvent.RolloverLit -> addPopup(ev.x, ev.y - 12f, "+${ev.points}", Color.WHITE)
                is GameEvent.AllRolloversLit -> {
                    addPopup(TableCatalog.PLAY_CENTER_X, 165f, "${ev.newMultiplier}X! +${ev.bonus}", Color.YELLOW)
                    vibrate(25)
                }
                is GameEvent.RampShot -> {
                    spawnSparks(ev.x, ev.y, engine.table.theme.accentPrimary, 16)
                    addPopup(ev.x, ev.y - 20f, "${ev.label} +${ev.points}", Color.YELLOW)
                    vibrate(24)
                }
                is GameEvent.PortalWarp -> {
                    spawnSparks(ev.fromX, ev.fromY, 0xFF18FFFF.toInt(), 16)
                    spawnSparks(ev.toX, ev.toY, 0xFFE040FB.toInt(), 16)
                    addPopup(ev.toX, ev.toY - 20f, "WARP +${ev.points}", 0xFF18FFFF.toInt())
                    vibrate(22)
                }
                is GameEvent.SaucerHit -> {
                    spawnSparks(ev.x, ev.y, Color.YELLOW, 15)
                    addPopup(ev.x, ev.y - 20f, "+${ev.points}", Color.YELLOW)
                    vibrate(20)
                }
                is GameEvent.SinkholeEntered -> {
                    spawnSparks(ev.fromX, ev.fromY, engine.table.theme.accentSecondary, 16)
                    spawnSparks(ev.toX, ev.toY, engine.table.theme.accentPrimary, 16)
                    addPopup(ev.fromX, ev.fromY - 20f, "${ev.label} +${ev.points}", engine.table.theme.accentPrimary)
                    vibrate(26)
                }
                is GameEvent.VukLaunched -> {
                    spawnSparks(ev.x, ev.y, Color.YELLOW, 18)
                    if (ev.points > 0) addPopup(ev.x, ev.y - 22f, "${ev.label} +${ev.points}", Color.YELLOW)
                    vibrate(28)
                }
                is GameEvent.CaptiveTargetHit -> {
                    spawnSparks(ev.x, ev.y, Color.YELLOW, 22)
                    addPopup(ev.x, ev.y - 22f, "${ev.label} +${ev.points}", Color.YELLOW)
                    vibrate(32)
                }
                is GameEvent.StandupHit -> {
                    spawnSparks(ev.x, ev.y, engine.table.theme.accentPrimary, 10)
                    val tag = if (ev.rearmedKickback) "KICKBACK! +${ev.points}" else "+${ev.points}"
                    addPopup(ev.x, ev.y - 16f, tag, if (ev.rearmedKickback) 0xFF00E676.toInt() else engine.table.theme.accentPrimary)
                    vibrate(14)
                }
                is GameEvent.MovingTargetHit -> {
                    spawnSparks(ev.x, ev.y, engine.table.theme.accentPrimary, 14)
                    addPopup(ev.x, ev.y - 18f, "${ev.label} +${ev.points}", Color.YELLOW)
                    vibrate(18)
                }
                is GameEvent.BashToyHit -> {
                    spawnSparks(ev.x, ev.y, engine.table.theme.accentPrimary, 14)
                    addPopup(ev.x, ev.y - 22f, "${ev.hits}/${ev.maxHits} +${ev.points}", engine.table.theme.accentPrimary)
                    vibrate(18)
                }
                is GameEvent.BashToyDestroyed -> {
                    spawnSparks(ev.x, ev.y, Color.YELLOW, 26)
                    addPopup(ev.x, ev.y - 26f, "¡${ev.label}! +${ev.bonus}", Color.YELLOW)
                    vibrate(45)
                }
                is GameEvent.SpinnerTick -> addPopup(ev.x, ev.y - 14f, "+${ev.points}", 0xFF80DEEA.toInt())
                is GameEvent.KickbackSaved -> {
                    spawnSparks(ev.x, ev.y, 0xFF00E676.toInt(), 18)
                    vibrate(28)
                }
                is GameEvent.PlungerRelease -> vibrate(12)
                is GameEvent.TableNudge -> vibrate(18)
                is GameEvent.TiltWarning -> vibrate(48)
                is GameEvent.TiltTriggered -> vibrate(130)
                is GameEvent.MultiballStarted -> vibrate(50)
                is GameEvent.ExtraBallAwarded -> vibrate(60)
                is GameEvent.BallDrained -> vibrate(40)
                is GameEvent.GameOver -> {
                    if (scoreStore.submitScore(engine.table.id, ev.finalScore)) {
                        highScore = ev.finalScore
                    }
                    callbacks?.onScoreUpdated(engine.table.id, ev.finalScore)
                }
                else -> {}
            }
        }
        if (engine.score > highScore) {
            highScore = engine.score
            scoreStore.submitScore(engine.table.id, engine.score)
        }
    }

    private fun spawnSparks(x: Float, y: Float, color: Int, count: Int) {
        for (i in 0 until count) {
            val a = (2.0 * PI * i / count) + (animPhase * 3.1)
            val spd = 120f + (i % 4) * 58f
            particles.add(Particle(x, y, (cos(a) * spd).toFloat(), (sin(a) * spd).toFloat(), 0.42f, color))
        }
    }

    private fun addPopup(x: Float, y: Float, text: String, color: Int) {
        if (floatingTexts.size > 16) floatingTexts.removeAt(0)
        floatingTexts.add(FloatingText(x, y, text, 0.85f, color))
    }

    private fun updateVisualEffects(dt: Float) {
        val pIt = particles.iterator()
        while (pIt.hasNext()) {
            val p = pIt.next()
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.life -= dt
            if (p.life <= 0f) pIt.remove()
        }
        val tIt = floatingTexts.iterator()
        while (tIt.hasNext()) {
            val ft = tIt.next()
            ft.y -= 52f * dt
            ft.life -= dt
            if (ft.life <= 0f) tIt.remove()
        }
    }

    private fun vibrate(ms: Long) {
        if (!hapticsEnabled) return
        try {
            @Suppress("DEPRECATION")
            val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(ms)
            }
        } catch (_: Throwable) {
        }
    }

    // =========================================================================
    // RENDERING
    // =========================================================================
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(0xFF07090F.toInt())

        // 1. Top arcade HUD
        drawTopHud(canvas)

        // 2. Full vertical 9:16 pinball playfield (with physical cabinet jolt on sensor nudge)
        if (boardRect.width() > 0f && boardRect.height() > 0f) {
            canvas.save()
            canvas.clipRect(boardRect)
            canvas.translate(
                boardRect.left + engine.nudgeShakeX * scale,
                boardRect.top + engine.nudgeShakeY * scale
            )
            canvas.scale(scale, scale)
            drawPlayfield(canvas)
            canvas.restore()

            // Live Plumb-Bob Tilt pendulum indicator in top-left cabinet corner
            drawPlumbBobGauge(canvas)

            // Subtle metallic cabinet border around playfield
            strokePaint.color = if (engine.tilted) 0xCCFF1744.toInt()
            else (engine.table.theme.railColor and 0x00FFFFFF) or 0x55000000
            strokePaint.strokeWidth = if (engine.tilted) 4f else 2f
            canvas.drawRect(boardRect, strokePaint)
        }

        // 3. Integrated bottom-apron multitouch controls (Left Flipper, Launch, Right Flipper)
        drawIntegratedApronControls(canvas)

        // 4. Pause / Game Over modal overlay
        if (engine.phase == PinballEngine.Phase.PAUSED || engine.phase == PinballEngine.Phase.GAMEOVER) {
            drawOverlay(canvas)
        }
    }

    private fun drawTopHud(canvas: Canvas) {
        val dp = resources.displayMetrics.density
        fillPaint.color = 0xFF101624.toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), hudRect.bottom, fillPaint)
        strokePaint.color = 0x33FFFFFF
        strokePaint.strokeWidth = 1f * dp
        canvas.drawLine(0f, hudRect.bottom, width.toFloat(), hudRect.bottom, strokePaint)

        val leftX = 10f * dp
        val rightLimit = (btnTablesRect.left - 8f * dp).coerceAtLeast(leftX + 40f * dp)
        val availLeftW = rightLimit - leftX

        val labelSize = (hudRect.height() * 0.21f).coerceIn(9.5f * dp, 13f * dp)
        val scoreSize = (hudRect.height() * 0.40f).coerceIn(16f * dp, 24f * dp)

        // Clip text cleanly inside the left HUD region so it can never overlap buttons
        canvas.save()
        canvas.clipRect(leftX, hudRect.top, rightLimit, hudRect.bottom)

        // Top row: Table name (left) & Balls + Multiplier (right if space allows)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = labelSize
        textPaint.color = 0xFF90A4AE.toInt()
        val multStr = if (engine.multiplier > 1) " ${engine.multiplier}X" else ""
        val ballsStr = "BOLAS:${engine.ballsRemaining}$multStr"
        val ballsW = textPaint.measureText(ballsStr)
        val maxNameW = (availLeftW - ballsW - 8f * dp).coerceAtLeast(40f * dp)
        var titleText = engine.table.name.uppercase()
        while (titleText.length > 4 && textPaint.measureText(titleText) > maxNameW) {
            titleText = titleText.dropLast(1)
        }
        val topLineY = hudRect.top + hudRect.height() * 0.33f
        canvas.drawText(titleText, leftX, topLineY, textPaint)

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = 0xFF80CBC4.toInt()
        canvas.drawText(ballsStr, rightLimit, topLineY, textPaint)

        // Bottom row: Score (left, bold gold) & High Score (right, compact)
        val botLineY = hudRect.bottom - hudRect.height() * 0.16f
        val scoreStr = String.format("%,d", engine.score)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = scoreSize
        textPaint.color = 0xFFFFD54F.toInt()
        canvas.drawText(scoreStr, leftX, botLineY, textPaint)

        val scoreW = textPaint.measureText(scoreStr)
        val recStr = "REC ${String.format("%,d", highScore)}"
        textPaint.textSize = (labelSize * 0.95f).coerceAtLeast(9f * dp)
        if (scoreW + textPaint.measureText(recStr) + 8f * dp <= availLeftW) {
            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.color = 0xB3FFFFFF.toInt()
            canvas.drawText(recStr, rightLimit, botLineY - 2f * dp, textPaint)
        }

        canvas.restore()

        drawHudButton(canvas, btnTablesRect, "MESAS", 0xFF1E293B.toInt(), engine.table.theme.accentPrimary)
        drawHudButton(canvas, btnSoundRect, if (soundEngine.enabled) "🔊" else "🔇", 0xFF1E293B.toInt(), Color.WHITE)
        drawHudButton(canvas, btnPauseRect, if (engine.phase == PinballEngine.Phase.PAUSED) "▶" else "❚❚", 0xFF1E293B.toInt(), Color.WHITE)
        drawHudButton(canvas, btn3DRect, "3D", 0xFF1E293B.toInt(), 0xFF80D8FF.toInt())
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
        var ts = (rect.height() * 0.38f).coerceIn(10f * dp, 16f * dp)
        textPaint.textSize = ts
        val maxTextW = (rect.width() - 6f * dp).coerceAtLeast(10f)
        val measured = textPaint.measureText(label)
        if (measured > maxTextW && measured > 0f) {
            ts *= maxTextW / measured
            textPaint.textSize = ts
        }
        val yOff = (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, rect.centerX(), rect.centerY() - yOff, textPaint)
    }

    private fun drawPlayfield(canvas: Canvas) {
        val t = engine.table.theme
        val W = PinballEngine.WORLD_W
        val H = PinballEngine.WORLD_H

        // 1. Pre-rendered illustrated playfield artwork + 3D chrome rails + apron
        val baseArt = TableArtRenderer.getOrRenderBaseArt(context, engine.table)
        canvas.drawBitmap(baseArt, null, RectF(0f, 0f, W, H), bmpPaint)

        // 2. Dynamic center multiplier insert lights (2X, 3X, 4X, 5X) & Ball Save indicator
        drawMultiplierInserts(canvas, t)
        if (engine.ballSaveTimer > 0f) {
            val blink = if (engine.ballSaveTimer < 2.5f) sin(animPhase * 18f) > 0f else sin(animPhase * 7f) > -0.3f
            if (blink) {
                val cx = TableCatalog.PLAY_CENTER_X
                val cy = 790f
                fillPaint.color = 0x4400E676
                canvas.drawCircle(cx, cy, 24f, fillPaint)
                fillPaint.color = 0xDD00E676.toInt()
                canvas.drawCircle(cx, cy, 17f, fillPaint)
                strokePaint.color = Color.WHITE
                strokePaint.strokeWidth = 2f
                canvas.drawCircle(cx, cy, 17f, strokePaint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.textSize = 9.5f
                textPaint.color = Color.BLACK
                canvas.drawText("SAVE", cx, cy + 3.5f, textPaint)
            }
        }

        // 2b. Inclined Planes, Upper Decks, Spinning Discs, Magnets, Sinkholes, VUKs, Captive Balls, Standups, Islands, Moving Targets & Bash Toy
        drawSlopeZones(canvas)
        drawUpperDecks(canvas)
        drawSpinningDiscs(canvas)
        drawMagnet(canvas)
        drawSinkholes(canvas)
        drawVuks(canvas)
        drawPlayfieldIslands(canvas)
        drawStandupTargets(canvas)
        drawCaptiveBalls(canvas)
        drawBashToy(canvas)
        drawMovingTargets(canvas)

        // 3. One-way gate wire at top of shooter lane
        strokePaint.strokeCap = Paint.Cap.ROUND
        for (wall in engine.table.walls) {
            if (wall.isOneWayGate) {
                strokePaint.color = 0xCCFFD54F.toInt()
                strokePaint.strokeWidth = 3.5f
                canvas.drawLine(wall.a.x, wall.a.y, wall.b.x, wall.b.y, strokePaint)
            }
        }

        // 4. Illuminated Rollover Lanes
        for (r in engine.table.rollovers) {
            val lit = engine.rolloverLit[r.id] == true
            if (lit) {
                fillPaint.color = (t.accentPrimary and 0x00FFFFFF) or 0x55000000
                canvas.drawCircle(r.x, r.y, r.radius + 7f, fillPaint)
            }
            fillPaint.shader = RadialGradient(
                r.x, r.y, r.radius,
                if (lit) intArrayOf(Color.WHITE, t.accentPrimary) else intArrayOf(0xFF263238.toInt(), 0xFF101820.toInt()),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(r.x, r.y, r.radius, fillPaint)
            fillPaint.shader = null
            strokePaint.color = if (lit) Color.WHITE else t.laneGuideColor
            strokePaint.strokeWidth = 2.5f
            canvas.drawCircle(r.x, r.y, r.radius, strokePaint)

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 15f
            textPaint.color = if (lit) Color.BLACK else Color.WHITE
            canvas.drawText(r.label, r.x, r.y + 5f, textPaint)
        }

        // 5. Animated Swirling Wormhole Portals (Espacio 4D)
        for (p in engine.table.portals) {
            val pulse = 1f + 0.12f * sin(animPhase * 6f)
            fillPaint.shader = RadialGradient(
                p.x, p.y, p.radius * 1.45f,
                intArrayOf(0xFF04020C.toInt(), p.color, 0x00000000),
                floatArrayOf(0.35f, 0.72f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(p.x, p.y, p.radius * 1.45f * pulse, fillPaint)
            fillPaint.shader = null

            // Rotating vortex arcs
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 2.5f
            val arcRect = RectF(p.x - p.radius * 0.75f, p.y - p.radius * 0.75f, p.x + p.radius * 0.75f, p.y + p.radius * 0.75f)
            val startDeg = (animPhase * 180f) % 360f
            canvas.drawArc(arcRect, startDeg, 110f, false, strokePaint)
            canvas.drawArc(arcRect, startDeg + 180f, 110f, false, strokePaint)
        }

        // 6. 3D Recessed Bonus Saucers
        for (s in engine.table.saucers) {
            fillPaint.shader = RadialGradient(
                s.x, s.y, s.radius,
                intArrayOf(0xFF000000.toInt(), 0xFF1A1A24.toInt(), s.color),
                floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(s.x, s.y, s.radius, fillPaint)
            fillPaint.shader = null
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 2.5f
            canvas.drawCircle(s.x, s.y, s.radius, strokePaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 10.5f
            textPaint.color = s.color
            canvas.drawText(if (s.triggersMultiball) "MULTI" else "BONUS", s.x, s.y + 4f, textPaint)
        }

        // 7. Metallic Spinners
        for (sp in engine.table.spinners) {
            val angle = engine.spinnerAngle[sp.id] ?: 0f
            val hScale = absCos(angle)
            val halfW = sp.width / 2f
            val halfH = (7f * hScale).coerceAtLeast(2.2f)
            fillPaint.color = t.accentPrimary
            canvas.drawRoundRect(RectF(sp.x - halfW, sp.y - halfH, sp.x + halfW, sp.y + halfH), 3f, 3f, fillPaint)
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 2f
            canvas.drawLine(sp.x - halfW - 4f, sp.y, sp.x + halfW + 4f, sp.y, strokePaint)
            fillPaint.color = 0xFFCFD8DC.toInt()
            canvas.drawCircle(sp.x - halfW - 4f, sp.y, 3.5f, fillPaint)
            canvas.drawCircle(sp.x + halfW + 4f, sp.y, 3.5f, fillPaint)
        }

        // 8. Mechanical Kickback saver assembly in outlane (plunger rod + coil + pulsing armed arrow)
        engine.table.kickback?.let { kb ->
            val flash = engine.kickbackFlash
            val armed = engine.kickbackArmed
            val thrust = flash * 26f

            // Recessed coil plunger & spring beneath the kickback insert
            val tipY = kb.y + 18f - thrust
            val baseY = kb.y + 48f
            strokePaint.color = 0xFF94A3B8.toInt()
            strokePaint.strokeWidth = 2.6f
            canvas.drawLine(kb.x, tipY, kb.x, baseY, strokePaint)
            fillPaint.color = when {
                flash > 0.1f -> Color.WHITE
                armed -> 0xFF00E676.toInt()
                else -> 0xFF475569.toInt()
            }
            canvas.drawRoundRect(RectF(kb.x - 9f, tipY - 5f, kb.x + 9f, tipY + 3f), 3f, 3f, fillPaint)

            if (armed || flash > 0.05f) {
                val pulse = 0.65f + 0.35f * sin(animPhase * 6f)
                fillPaint.color = (((if (flash > 0.1f) 210f else pulse * 105f).toInt()) shl 24) or 0x0000E676
                canvas.drawCircle(kb.x, kb.y, kb.radius + 7f + flash * 6f, fillPaint)
                strokePaint.color = if (flash > 0.1f) Color.WHITE else 0xFF00E676.toInt()
                strokePaint.strokeWidth = 3f
                canvas.drawCircle(kb.x, kb.y, kb.radius, strokePaint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.textSize = 14f
                textPaint.color = if (flash > 0.1f) Color.WHITE else 0xFF00E676.toInt()
                canvas.drawText("▲", kb.x, kb.y + 5f, textPaint)
            } else {
                strokePaint.color = 0x5594A3B8
                strokePaint.strokeWidth = 2f
                canvas.drawCircle(kb.x, kb.y, kb.radius * 0.85f, strokePaint)
            }
        }

        // 9. 3D Drop Targets with backing slot
        for (dt in engine.table.dropTargets) {
            val dropped = engine.targetDropped[dt.id] == true
            // Recessed slot
            strokePaint.color = 0xAA000000.toInt()
            strokePaint.strokeWidth = 11f
            canvas.drawLine(dt.a.x, dt.a.y, dt.b.x, dt.b.y, strokePaint)
            if (!dropped) {
                strokePaint.color = dt.color
                strokePaint.strokeWidth = 8.5f
                canvas.drawLine(dt.a.x, dt.a.y, dt.b.x, dt.b.y, strokePaint)
                strokePaint.color = Color.WHITE
                strokePaint.strokeWidth = 2f
                canvas.drawLine(dt.a.x - 1f, dt.a.y + 4f, dt.b.x - 1f, dt.b.y - 4f, strokePaint)
            }
        }

        // 10. 3D Slingshots with rubber bands, acrylic plastics, and corner metallic posts
        for (s in engine.table.slingshots) {
            val flash = engine.slingshotFlash[s.id] ?: 0f
            val path = Path().apply {
                moveTo(s.a.x, s.a.y); lineTo(s.b.x, s.b.y); lineTo(s.c.x, s.c.y); close()
            }
            // Drop shadow
            canvas.save()
            canvas.translate(3f, 5f)
            fillPaint.color = 0x66000000
            canvas.drawPath(path, fillPaint)
            canvas.restore()

            // Acrylic top plate with gradient
            fillPaint.shader = LinearGradient(
                s.a.x, s.a.y, s.c.x, s.c.y,
                if (flash > 0.1f) Color.WHITE else t.slingshotFill,
                if (flash > 0.1f) t.slingshotStroke else darken(t.slingshotFill),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(path, fillPaint)
            fillPaint.shader = null

            // Stretched rubber band border
            strokePaint.color = if (flash > 0.1f) Color.WHITE else t.slingshotStroke
            strokePaint.strokeWidth = 5f
            canvas.drawPath(path, strokePaint)

            // 3 metallic rubber-capped posts at corners
            for (pt in listOf(s.a, s.b, s.c)) {
                fillPaint.color = 0xFFCFD8DC.toInt()
                canvas.drawCircle(pt.x, pt.y, 6f, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawCircle(pt.x - 1.5f, pt.y - 1.5f, 2f, fillPaint)
            }
        }

        // 11. 3D Mushroom-Cap Pop Bumpers (shadow, skirt, chrome ring, domed cap, starburst)
        for (b in engine.table.bumpers) {
            val flash = engine.bumperFlash[b.id] ?: 0f
            val r = b.radius + flash * 5.5f

            // Cast shadow
            fillPaint.color = 0x77000000
            canvas.drawCircle(b.x + 4f, b.y + 6f, r + 2f, fillPaint)

            // Hit halo bloom
            if (flash > 0.05f) {
                fillPaint.color = (b.color and 0x00FFFFFF) or ((flash * 180).toInt() shl 24)
                canvas.drawCircle(b.x, b.y, r + 13f, fillPaint)
            }

            // Outer rubber skirt
            fillPaint.color = 0xFFECEFF1.toInt()
            canvas.drawCircle(b.x, b.y, r, fillPaint)

            // 3D Domed colored cap
            val capR = r * 0.84f
            fillPaint.shader = RadialGradient(
                b.x - capR * 0.3f, b.y - capR * 0.3f, capR * 1.3f,
                if (flash > 0.35f) intArrayOf(Color.WHITE, Color.WHITE, b.color)
                else intArrayOf(lighten(b.color), b.color, darken(b.color)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(b.x, b.y, capR, fillPaint)
            fillPaint.shader = null

            // Chrome rim & inner ring
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 2.5f
            canvas.drawCircle(b.x, b.y, capR, strokePaint)

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 13.5f
            textPaint.color = if (flash > 0.35f) Color.BLACK else Color.WHITE
            canvas.drawText(b.label, b.x, b.y + 5f, textPaint)
        }

        // 12. Plunger spring mechanism & Rubber Posts
        drawPlunger(canvas, t)
        drawRubberPosts(canvas)

        // 13. Realistic 3D Tapered Bat Flippers (per-table geometry + single/dual/quad upper flippers)
        drawTaperedFlipper(canvas, engine.table.leftFlipperX, engine.table.leftFlipperY, engine.table.flipperLen, engine.leftFlipperAngle, engine.leftFlipperPressed, t)
        drawTaperedFlipper(canvas, engine.table.rightFlipperX, engine.table.rightFlipperY, engine.table.flipperLen, engine.rightFlipperAngle, engine.rightFlipperPressed, t)
        val uFlippers = engine.table.allUpperFlippers
        for (i in uFlippers.indices) {
            val uf = uFlippers[i]
            val pressed = if (uf.isRightSide) engine.rightFlipperPressed else engine.leftFlipperPressed
            val angle = engine.upperFlipperAngles.getOrElse(i) {
                if (uf.isRightSide) PinballEngine.RIGHT_REST_ANGLE else PinballEngine.LEFT_REST_ANGLE
            }
            drawTaperedFlipper(canvas, uf.pivot.x, uf.pivot.y, uf.length, angle, pressed, t)
        }

        // 13b. Elevated 3D Wireform Ramps
        drawWireformRamps(canvas)

        // 14. Chrome Pinballs with specular reflection & motion trail (elevated shadow on ramps/slopes, sinks into holes!)
        for (ball in engine.balls) {
            if (ball.elevation < -0.20f) continue // Deep inside underground tunnel
            val elevFactor = ball.elevation.coerceIn(-0.25f, 0.70f)
            val alphaBall = if (elevFactor < 0f) ((1f + elevFactor / 0.22f) * 255).toInt().coerceIn(40, 255) else 255
            var idx = 0
            val sz = ball.trail.size
            for (pt in ball.trail) {
                val alpha = ((idx + 1).toFloat() / (sz + 1) * 95).toInt()
                fillPaint.color = (alpha shl 24) or 0x00FFFFFF
                val tr = PinballEngine.BALL_RADIUS * (0.35f + 0.5f * idx / (sz + 1))
                canvas.drawCircle(pt.x, pt.y, tr, fillPaint)
                idx++
            }
            val elev = (3f + elevFactor * 16f).coerceAtLeast(1f)
            val rDraw = PinballEngine.BALL_RADIUS * (1f + elevFactor * 0.34f).coerceIn(0.65f, 1.24f)
            if (elevFactor >= -0.02f) {
                fillPaint.color = if (ball.isOnRamp) 0x55000000 else 0x66000000
                canvas.drawCircle(ball.x + elev, ball.y + elev + 1f, rDraw, fillPaint)
            }

            fillPaint.alpha = alphaBall
            fillPaint.shader = RadialGradient(
                ball.x - 4.5f, ball.y - 4.5f, rDraw * 1.35f,
                intArrayOf(Color.WHITE, 0xFFE2E8F0.toInt(), 0xFF64748B.toInt(), 0xFF1E293B.toInt()),
                floatArrayOf(0f, 0.38f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(ball.x, ball.y, rDraw, fillPaint)
            fillPaint.shader = null
            fillPaint.alpha = 255
        }

        // 15. Sparks & floating score popups
        for (p in particles) {
            val alpha = (p.life / 0.42f * 255).toInt().coerceIn(0, 255)
            fillPaint.color = (alpha shl 24) or (p.color and 0x00FFFFFF)
            canvas.drawCircle(p.x, p.y, 4.2f, fillPaint)
        }
        for (ft in floatingTexts) {
            val alpha = (ft.life / 0.85f * 255).toInt().coerceIn(0, 255)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 20f
            textPaint.color = (alpha shl 24) or (ft.color and 0x00FFFFFF)
            canvas.drawText(ft.text, ft.x, ft.y, textPaint)
        }

        // 16. TILT dimmed power-cut scrim + Center arcade banner
        if (engine.tilted) {
            val pulse = 0.5f + 0.5f * sin(animPhase * 8f)
            fillPaint.color = ((68 + (pulse * 42f).toInt()) shl 24) or 0x002B0408
            canvas.drawRect(0f, 0f, W, H, fillPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 54f
            textPaint.color = ((180 + (pulse * 75f).toInt()) shl 24) or 0x00FF1744
            canvas.drawText("T I L T", TableCatalog.PLAY_CENTER_X, 495f, textPaint)
        }

        engine.bannerText?.let { msg ->
            val alpha = (min(1f, engine.bannerTimer * 1.5f) * 255).toInt().coerceIn(0, 255)
            fillPaint.color = ((alpha * 0.84f).toInt() shl 24) or 0x000A0D14
            val bRect = RectF(66f, 520f, 438f, 590f)
            canvas.drawRoundRect(bRect, 16f, 16f, fillPaint)
            strokePaint.color = (alpha shl 24) or (t.accentPrimary and 0x00FFFFFF)
            strokePaint.strokeWidth = 3f
            canvas.drawRoundRect(bRect, 16f, 16f, strokePaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 26f
            textPaint.color = (alpha shl 24) or 0x00FFD54F
            canvas.drawText(msg, bRect.centerX(), bRect.centerY() + 9f, textPaint)
        }
    }

    private fun drawSlopeZones(canvas: Canvas) {
        for (sz in engine.table.slopeZones) {
            val rect = RectF(sz.x - sz.width * 0.5f, sz.y - sz.height * 0.5f, sz.x + sz.width * 0.5f, sz.y + sz.height * 0.5f)
            val fLen = kotlin.math.sqrt(sz.forceX * sz.forceX + sz.forceY * sz.forceY).coerceAtLeast(1f)
            val dx = sz.forceX / fLen // downhill direction
            val dy = sz.forceY / fLen
            val elevPx = (sz.peakHeight * 42f).coerceIn(4f, 12f)

            // 1. Directional cast shadow offset opposite to light (heavier on the elevated uphill edge)
            val shRect = RectF(
                rect.left + 3f + (-dx * elevPx * 0.45f).coerceAtLeast(0f),
                rect.top + 4f + (-dy * elevPx * 0.45f).coerceAtLeast(0f),
                rect.right + 4f + (-dx * elevPx * 0.45f).coerceAtLeast(0f),
                rect.bottom + 5f + (-dy * elevPx * 0.45f).coerceAtLeast(0f)
            )
            fillPaint.color = 0x66000000
            canvas.drawRoundRect(shRect, 10f, 10f, fillPaint)

            // 2. Brushed sloped deck surface with realistic uphill-to-downhill illumination gradient
            fillPaint.shader = LinearGradient(
                sz.x - dx * sz.width * 0.5f, sz.y - dy * sz.height * 0.5f,
                sz.x + dx * sz.width * 0.5f, sz.y + dy * sz.height * 0.5f,
                intArrayOf(
                    (lighten(sz.color) and 0x00FFFFFF) or 0x99000000.toInt(),
                    (sz.color and 0x00FFFFFF) or 0x55000000,
                    (darken(sz.color) and 0x00FFFFFF) or 0x26000000
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, 9f, 9f, fillPaint)
            fillPaint.shader = null

            // 3. Elevated side rails, stepped traction ribs & animated directional chevrons
            val angleDeg = (kotlin.math.atan2(dy, dx) * 180.0 / PI).toFloat()
            val runLen = kotlin.math.max(sz.width, sz.height) * 0.48f
            val halfPerp = kotlin.math.min(sz.width, sz.height) * 0.44f
            canvas.save()
            canvas.clipRect(rect)
            canvas.translate(sz.x, sz.y)
            canvas.rotate(angleDeg)

            // Metallic traction tread lines (closer spacing uphill to reinforce perspective slope)
            strokePaint.color = 0x38FFFFFF
            strokePaint.strokeWidth = 1.4f
            var rx = -runLen
            while (rx <= runLen) {
                canvas.drawLine(rx, -halfPerp, rx, halfPerp, strokePaint)
                rx += 12f
            }

            // Thick raised metallic lip on the high uphill edge
            fillPaint.color = (lighten(sz.color) and 0x00FFFFFF) or 0xCC000000.toInt()
            canvas.drawRect(-runLen, -halfPerp, -runLen + 5.5f, halfPerp, fillPaint)

            // Animated glowing slope flow chevrons
            val shift = ((animPhase * 28f) % 22f) - 11f
            strokePaint.color = (lighten(sz.color) and 0x00FFFFFF) or 0xEE000000.toInt()
            strokePaint.strokeWidth = 2.8f
            for (k in -1..1) {
                val cx = k * 22f + shift
                canvas.drawLine(cx - 6f, -10f, cx + 5f, 0f, strokePaint)
                canvas.drawLine(cx + 5f, 0f, cx - 6f, 10f, strokePaint)
            }
            canvas.restore()

            // 4. Outer metallic frame bezel
            strokePaint.color = 0x99CFD8DC.toInt()
            strokePaint.strokeWidth = 2.4f
            canvas.drawRoundRect(rect, 9f, 9f, strokePaint)
        }
    }

    private fun drawUpperDecks(canvas: Canvas) {
        for (deck in engine.table.upperDecks) {
            val left = deck.x - deck.width * 0.5f
            val top = deck.y - deck.height * 0.5f
            val right = deck.x + deck.width * 0.5f
            val bottom = deck.y + deck.height * 0.5f
            val liftX = deck.elevation * 14f
            val liftY = deck.elevation * 18f

            // 1. Projected playfield shadow underneath elevated 2nd-floor balcony
            val shadowRect = RectF(left + liftX, top + liftY, right + liftX, bottom + liftY)
            fillPaint.color = 0x55000000
            canvas.drawRoundRect(shadowRect, 14f, 14f, fillPaint)

            // 2. Corner chrome support pillars connecting lower deck to balcony corners
            val corners = listOf(
                Vec2(left + 10f, top + 10f),
                Vec2(right - 10f, top + 10f),
                Vec2(left + 10f, bottom - 10f),
                Vec2(right - 10f, bottom - 10f)
            )
            for (c in corners) {
                val footX = c.x + liftX * 0.72f
                val footY = c.y + liftY * 0.72f
                fillPaint.color = 0x88334155.toInt()
                canvas.drawCircle(footX, footY, 5.5f, fillPaint)
                strokePaint.color = 0xCC94A3B8.toInt()
                strokePaint.strokeWidth = 3.8f
                canvas.drawLine(footX, footY, c.x, c.y, strokePaint)
                fillPaint.color = 0xFFE2E8F0.toInt()
                canvas.drawCircle(c.x, c.y, 4.5f, fillPaint)
            }

            // 3. Translucent tinted plexiglass balcony slab with metallic rim & diagonal glass sheen
            val deckRect = RectF(left, top, right, bottom)
            fillPaint.shader = LinearGradient(
                left, top, right, bottom,
                intArrayOf(
                    (lighten(deck.color) and 0x00FFFFFF) or 0x46000000,
                    (deck.color and 0x00FFFFFF) or 0x26000000,
                    (darken(deck.color) and 0x00FFFFFF) or 0x42000000
                ),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(deckRect, 14f, 14f, fillPaint)
            fillPaint.shader = null

            // Subtle architectural floor grid inside upper deck
            canvas.save()
            canvas.clipRect(deckRect)
            strokePaint.color = (deck.color and 0x00FFFFFF) or 0x28000000
            strokePaint.strokeWidth = 1.2f
            var gx = left + 20f
            while (gx < right) {
                canvas.drawLine(gx, top, gx, bottom, strokePaint)
                gx += 22f
            }
            var gy = top + 20f
            while (gy < bottom) {
                canvas.drawLine(left, gy, right, gy, strokePaint)
                gy += 22f
            }
            canvas.restore()

            // Outer glowing acrylic rail border
            strokePaint.color = (deck.color and 0x00FFFFFF) or 0xDD000000.toInt()
            strokePaint.strokeWidth = 3.2f
            canvas.drawRoundRect(deckRect, 14f, 14f, strokePaint)
            strokePaint.color = 0x99FFFFFF.toInt()
            strokePaint.strokeWidth = 1.2f
            canvas.drawRoundRect(RectF(left + 3f, top + 3f, right - 3f, bottom - 3f), 11f, 11f, strokePaint)

            // Deck label badge along top edge
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 10.5f
            textPaint.color = (lighten(deck.color) and 0x00FFFFFF) or 0xEE000000.toInt()
            canvas.drawText(deck.label, deck.x, top + 16f, textPaint)
        }
    }

    private fun drawSpinningDiscs(canvas: Canvas) {
        for (d in engine.table.spinningDiscs) {
            val angleRad = engine.discAngles[d.id] ?: 0f
            val angleDeg = (angleRad * 180.0 / PI).toFloat()

            // Recessed chrome outer bezel ring
            fillPaint.color = 0x66000000
            canvas.drawCircle(d.x, d.y, d.radius + 4f, fillPaint)
            fillPaint.shader = RadialGradient(
                d.x, d.y, d.radius,
                intArrayOf(darken(d.color), (d.color and 0x00FFFFFF) or 0xCC000000.toInt(), 0xFF101824.toInt()),
                floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(d.x, d.y, d.radius, fillPaint)
            fillPaint.shader = null

            // Rotating radial arcade turntable wedges & directional chevrons
            canvas.save()
            canvas.translate(d.x, d.y)
            canvas.rotate(angleDeg)
            val oval = RectF(-d.radius + 3f, -d.radius + 3f, d.radius - 3f, d.radius - 3f)
            fillPaint.color = (lighten(d.color) and 0x00FFFFFF) or 0x99000000.toInt()
            for (k in 0 until 4) {
                canvas.drawArc(oval, k * 90f, 36f, true, fillPaint)
            }
            strokePaint.color = 0xAAFFFFFF.toInt()
            strokePaint.strokeWidth = 2.2f
            for (k in 0 until 4) {
                val a = k * PI * 0.5
                canvas.drawLine(0f, 0f, (cos(a) * (d.radius - 3f)).toFloat(), (sin(a) * (d.radius - 3f)).toFloat(), strokePaint)
            }
            canvas.restore()

            // Outer metallic collar & central brushed steel spindle hub
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 2.6f
            canvas.drawCircle(d.x, d.y, d.radius, strokePaint)
            strokePaint.color = d.color
            strokePaint.strokeWidth = 2f
            canvas.drawCircle(d.x, d.y, d.radius + 3f, strokePaint)

            fillPaint.shader = RadialGradient(
                d.x - 3f, d.y - 3f, 12f,
                intArrayOf(Color.WHITE, 0xFF94A3B8.toInt(), 0xFF1E293B.toInt()),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(d.x, d.y, 10f, fillPaint)
            fillPaint.shader = null
        }
    }

    private fun drawMovingTargets(canvas: Canvas) {
        for (mt in engine.movingTargetStates) {
            val def = mt.def
            val flash = mt.flash

            // 1. Recessed steel mechanical slide rail track from pointA to pointB
            strokePaint.strokeCap = Paint.Cap.ROUND
            strokePaint.color = 0xAA020408.toInt()
            strokePaint.strokeWidth = 10f
            canvas.drawLine(def.pointA.x, def.pointA.y, def.pointB.x, def.pointB.y, strokePaint)
            strokePaint.color = 0xFF64748B.toInt()
            strokePaint.strokeWidth = 4f
            canvas.drawLine(def.pointA.x, def.pointA.y, def.pointB.x, def.pointB.y, strokePaint)
            strokePaint.color = (def.color and 0x00FFFFFF) or 0x88000000.toInt()
            strokePaint.strokeWidth = 1.6f
            canvas.drawLine(def.pointA.x, def.pointA.y, def.pointB.x, def.pointB.y, strokePaint)

            // End-stop metallic bumper bolts
            fillPaint.color = 0xFFCBD5E1.toInt()
            canvas.drawCircle(def.pointA.x, def.pointA.y, 4.5f, fillPaint)
            canvas.drawCircle(def.pointB.x, def.pointB.y, 4.5f, fillPaint)

            // 2. Patrolling armored target block at live (mt.x, mt.y)
            val rect = RectF(mt.x - def.width * 0.5f, mt.y - def.height * 0.5f, mt.x + def.width * 0.5f, mt.y + def.height * 0.5f)
            fillPaint.color = 0x77000000
            canvas.drawRoundRect(RectF(rect.left + 3f, rect.top + 5f, rect.right + 3f, rect.bottom + 5f), 6f, 6f, fillPaint)

            fillPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                if (flash > 0.2f) Color.WHITE else lighten(def.color),
                if (flash > 0.2f) Color.YELLOW else darken(def.color),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, 6f, 6f, fillPaint)
            fillPaint.shader = null

            strokePaint.color = if (flash > 0.2f) Color.YELLOW else Color.WHITE
            strokePaint.strokeWidth = 2.2f
            canvas.drawRoundRect(rect, 6f, 6f, strokePaint)

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 8.5f
            textPaint.color = if (flash > 0.2f) Color.BLACK else Color.WHITE
            canvas.drawText(def.label, mt.x, mt.y + 3f, textPaint)
        }
    }

    private fun drawMagnet(canvas: Canvas) {
        val mag = engine.table.magnet ?: return
        val pulse = 0.88f + 0.12f * sin(animPhase * 6f)
        // Recessed metallic electromagnetic core plate
        fillPaint.shader = RadialGradient(
            mag.x, mag.y, mag.radius * pulse,
            intArrayOf(
                (mag.color and 0x00FFFFFF) or 0x66000000,
                (mag.color and 0x00FFFFFF) or 0x24000000,
                0x00000000
            ),
            floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(mag.x, mag.y, mag.radius * pulse, fillPaint)
        fillPaint.shader = null

        // Brushed steel center magnet pole disc
        fillPaint.shader = RadialGradient(
            mag.x - 4f, mag.y - 4f, 16f,
            intArrayOf(0xFFE2E8F0.toInt(), 0xFF64748B.toInt(), 0xFF1E293B.toInt()),
            floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(mag.x, mag.y, 13f, fillPaint)
        fillPaint.shader = null

        strokePaint.color = (mag.color and 0x00FFFFFF) or 0xDD000000.toInt()
        strokePaint.strokeWidth = 2.6f
        val startDeg = (animPhase * 220f) % 360f
        for (ring in listOf(0.48f, 0.82f)) {
            val r = mag.radius * ring
            val arcRect = RectF(mag.x - r, mag.y - r, mag.x + r, mag.y + r)
            canvas.drawArc(arcRect, startDeg, 95f, false, strokePaint)
            canvas.drawArc(arcRect, startDeg + 180f, 95f, false, strokePaint)
        }
    }

    private fun drawSinkholes(canvas: Canvas) {
        for (h in engine.table.sinkholes) {
            val hasTunnel = kotlin.math.abs(h.exitX - h.x) > 4f || kotlin.math.abs(h.exitY - h.y) > 4f
            if (hasTunnel) {
                // Subterranean conduit track indicator beneath playfield glass
                strokePaint.color = 0x44000000
                strokePaint.strokeWidth = 10f
                canvas.drawLine(h.x, h.y, h.exitX, h.exitY, strokePaint)
                strokePaint.color = (h.color and 0x00FFFFFF) or 0x66000000
                strokePaint.strokeWidth = 3f
                strokePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f, 8f), -(animPhase * 28f))
                canvas.drawLine(h.x, h.y, h.exitX, h.exitY, strokePaint)
                strokePaint.pathEffect = null

                // Subterranean exit hatch with metallic lip
                val er = h.radius * 0.82f
                fillPaint.color = 0xFF030408.toInt()
                canvas.drawCircle(h.exitX, h.exitY, er, fillPaint)
                strokePaint.color = 0xFF90A4AE.toInt()
                strokePaint.strokeWidth = 3f
                canvas.drawCircle(h.exitX, h.exitY, er, strokePaint)
                strokePaint.color = h.color
                strokePaint.strokeWidth = 1.5f
                canvas.drawCircle(h.exitX, h.exitY, er + 3f, strokePaint)
            }

            // 1. Pulsing LED under-glow halo
            val pulse = 0.6f + 0.4f * sin(animPhase * 5f)
            fillPaint.color = (h.color and 0x00FFFFFF) or ((pulse * 95).toInt() shl 24)
            canvas.drawCircle(h.x, h.y, h.radius + 8f, fillPaint)

            // 2. Machined steel outer flange collar with top-left highlight & 4 rivets
            fillPaint.shader = LinearGradient(
                h.x - h.radius, h.y - h.radius, h.x + h.radius, h.y + h.radius,
                0xFFE2E8F0.toInt(), 0xFF334155.toInt(), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(h.x, h.y, h.radius + 3.5f, fillPaint)
            fillPaint.shader = null

            // 3. Recessed deep 3D pit (offset dark inner shadow creates genuine sunken depth!)
            fillPaint.color = 0xFF020306.toInt()
            canvas.drawCircle(h.x, h.y, h.radius - 1f, fillPaint)
            fillPaint.shader = RadialGradient(
                h.x + 4f, h.y + 4f, h.radius * 1.05f,
                intArrayOf(0xFF000000.toInt(), 0xFF0D111C.toInt(), (h.color and 0x00FFFFFF) or 0xCC000000.toInt()),
                floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(h.x, h.y, h.radius - 1f, fillPaint)
            fillPaint.shader = null

            // 4. Curved metallic scoop hood on upper-back edge + mounting rivets
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 2.6f
            val hoodRect = RectF(h.x - h.radius, h.y - h.radius, h.x + h.radius, h.y + h.radius)
            canvas.drawArc(hoodRect, 200f, 140f, false, strokePaint)
            fillPaint.color = 0xFFCFD8DC.toInt()
            for (aDeg in listOf(45.0, 135.0, 225.0, 315.0)) {
                val rad = aDeg * PI / 180.0
                canvas.drawCircle(h.x + (cos(rad) * (h.radius + 1.8f)).toFloat(), h.y + (sin(rad) * (h.radius + 1.8f)).toFloat(), 2.1f, fillPaint)
            }

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 9.5f
            textPaint.color = h.color
            val tag = if (h.triggersMultiball) "MULTI" else "HOLE"
            canvas.drawText(tag, h.x, h.y + 3.5f, textPaint)
        }
    }

    private fun drawVuks(canvas: Canvas) {
        for (vuk in engine.table.vuks) {
            val flash = engine.vukFlash[vuk.id] ?: 0f
            val pulse = 0.65f + 0.35f * sin(animPhase * 7f)
            // Solenoid halo
            fillPaint.color = (vuk.color and 0x00FFFFFF) or (((pulse * 75f + flash * 140f).toInt().coerceAtMost(230)) shl 24)
            canvas.drawCircle(vuk.x, vuk.y, vuk.radius + 7f + flash * 6f, fillPaint)

            // Machined steel outer scoop housing
            fillPaint.shader = LinearGradient(
                vuk.x - vuk.radius, vuk.y - vuk.radius, vuk.x + vuk.radius, vuk.y + vuk.radius,
                0xFFF1F5F9.toInt(), 0xFF334155.toInt(), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(vuk.x, vuk.y, vuk.radius + 3f, fillPaint)
            fillPaint.shader = null

            // Recessed vertical kicker cup
            fillPaint.shader = RadialGradient(
                vuk.x + 2f, vuk.y + 2f, vuk.radius,
                intArrayOf(if (flash > 0.3f) Color.WHITE else 0xFF060912.toInt(), 0xFF141E30.toInt(), vuk.color),
                floatArrayOf(0f, 0.68f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(vuk.x, vuk.y, vuk.radius - 1f, fillPaint)
            fillPaint.shader = null

            strokePaint.color = if (flash > 0.2f) Color.YELLOW else Color.WHITE
            strokePaint.strokeWidth = 2.4f
            canvas.drawCircle(vuk.x, vuk.y, vuk.radius, strokePaint)

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 9.5f
            textPaint.color = if (flash > 0.3f) Color.BLACK else Color.WHITE
            canvas.drawText("VUK", vuk.x, vuk.y + 3.5f, textPaint)
        }
    }

    private fun drawStandupTargets(canvas: Canvas) {
        for (st in engine.table.standupTargets) {
            val flash = engine.standupFlash[st.id] ?: 0f
            // Shadow + metallic bracket
            strokePaint.color = 0x88000000.toInt()
            strokePaint.strokeWidth = 11f
            canvas.drawLine(st.a.x + 2f, st.a.y + 3f, st.b.x + 2f, st.b.y + 3f, strokePaint)

            strokePaint.color = if (flash > 0.15f) Color.WHITE else st.color
            strokePaint.strokeWidth = 9f
            canvas.drawLine(st.a.x, st.a.y, st.b.x, st.b.y, strokePaint)

            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 2.4f
            canvas.drawLine(st.a.x - 1f, st.a.y - 1f, st.b.x - 1f, st.b.y - 1f, strokePaint)
        }
    }

    private fun drawCaptiveBalls(canvas: Canvas) {
        for (cb in engine.captiveStates) {
            val p0 = cb.def.restPos
            val p1 = cb.def.targetPos
            val nx = -cb.axis.y
            val ny = cb.axis.x
            val railOff = PinballEngine.BALL_RADIUS + 4.5f

            // Recessed dark corridor floor
            strokePaint.color = 0x8804070E.toInt()
            strokePaint.strokeWidth = railOff * 2f
            canvas.drawLine(p0.x, p0.y, p1.x, p1.y, strokePaint)

            // Twin chrome side guide rails flanking the captive ball lane
            strokePaint.color = 0xFFE2E8F0.toInt()
            strokePaint.strokeWidth = 3.2f
            canvas.drawLine(p0.x + nx * railOff, p0.y + ny * railOff, p1.x + nx * railOff, p1.y + ny * railOff, strokePaint)
            canvas.drawLine(p0.x - nx * railOff, p0.y - ny * railOff, p1.x - nx * railOff, p1.y - ny * railOff, strokePaint)

            // End standup target plate at targetPos (flashes bright on captive hit!)
            val tx0 = p1.x + nx * (railOff + 1f)
            val ty0 = p1.y + ny * (railOff + 1f)
            val tx1 = p1.x - nx * (railOff + 1f)
            val ty1 = p1.y - ny * (railOff + 1f)
            strokePaint.color = if (cb.targetFlash > 0.15f) Color.WHITE else cb.def.color
            strokePaint.strokeWidth = 8.5f
            canvas.drawLine(tx0, ty0, tx1, ty1, strokePaint)
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 2f
            canvas.drawLine(tx0, ty0, tx1, ty1, strokePaint)

            // Small steel retaining pins at mouth
            fillPaint.color = 0xFFCFD8DC.toInt()
            canvas.drawCircle(p0.x + nx * railOff, p0.y + ny * railOff, 3.8f, fillPaint)
            canvas.drawCircle(p0.x - nx * railOff, p0.y - ny * railOff, 3.8f, fillPaint)

            // The physical rolling captive steel ball (warm brass/chrome sheen so players spot it instantly!)
            val bx = cb.x
            val by = cb.y
            val r = PinballEngine.BALL_RADIUS
            fillPaint.color = 0x77000000
            canvas.drawCircle(bx + 3f, by + 4f, r, fillPaint)
            fillPaint.shader = RadialGradient(
                bx - 4f, by - 4f, r * 1.35f,
                intArrayOf(Color.WHITE, lighten(cb.def.color), cb.def.color, darken(cb.def.color)),
                floatArrayOf(0f, 0.35f, 0.72f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(bx, by, r, fillPaint)
            fillPaint.shader = null
        }
    }

    private fun drawPlayfieldIslands(canvas: Canvas) {
        for (isl in engine.table.islands) {
            if (isl.points.size < 3) continue
            val path = Path().apply {
                moveTo(isl.points[0].x, isl.points[0].y)
                for (i in 1 until isl.points.size) lineTo(isl.points[i].x, isl.points[i].y)
                close()
            }
            // 1. Cast playfield shadow
            canvas.save()
            canvas.translate(5f, 7f)
            fillPaint.color = 0x88000000.toInt()
            canvas.drawPath(path, fillPaint)
            canvas.restore()

            // 2. Extruded 3D side wall plinth (+2.5, +4)
            canvas.save()
            canvas.translate(2.5f, 4f)
            fillPaint.color = darken(isl.strokeColor)
            canvas.drawPath(path, fillPaint)
            canvas.restore()

            // 3. Glossy acrylic top plastic with directional bevel gradient
            val minX = isl.points.minOf { it.x }
            val minY = isl.points.minOf { it.y }
            val maxX = isl.points.maxOf { it.x }
            val maxY = isl.points.maxOf { it.y }
            fillPaint.shader = LinearGradient(
                minX, minY, maxX, maxY,
                lighten(isl.fillColor), darken(isl.fillColor), Shader.TileMode.CLAMP
            )
            canvas.drawPath(path, fillPaint)
            fillPaint.shader = null

            // Specular diagonal glass streak clipped to island shape
            canvas.save()
            canvas.clipPath(path)
            strokePaint.color = 0x36FFFFFF
            strokePaint.strokeWidth = 9f
            canvas.drawLine(minX - 6f, minY + (maxY - minY) * 0.4f, maxX + 6f, minY - 6f, strokePaint)
            canvas.restore()

            // 4. Crisp luminous edge border + chrome hex mounting posts with washers
            strokePaint.color = isl.strokeColor
            strokePaint.strokeWidth = 3.2f
            canvas.drawPath(path, strokePaint)

            for (pt in isl.points) {
                fillPaint.color = 0xFF64748B.toInt()
                canvas.drawCircle(pt.x, pt.y, 5.2f, fillPaint)
                fillPaint.color = 0xFFE2E8F0.toInt()
                canvas.drawCircle(pt.x - 0.8f, pt.y - 0.8f, 3.4f, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawCircle(pt.x - 1.5f, pt.y - 1.5f, 1.3f, fillPaint)
            }
        }
    }

    private fun drawBashToy(canvas: Canvas) {
        val bt = engine.table.bashToy ?: return
        val flash = engine.bashToyFlash
        val rect = RectF(bt.x - bt.width * 0.5f, bt.y - bt.height * 0.5f, bt.x + bt.width * 0.5f, bt.y + bt.height * 0.5f)
        // 1. Cast shadow
        fillPaint.color = 0x88000000.toInt()
        canvas.drawRoundRect(RectF(rect.left + 6f, rect.top + 8f, rect.right + 6f, rect.bottom + 8f), 9f, 9f, fillPaint)

        // 2. 3D Extruded pedestal base
        fillPaint.color = darken(darken(bt.color))
        canvas.drawRoundRect(RectF(rect.left + 2f, rect.top + 4f, rect.right + 2f, rect.bottom + 4f), 9f, 9f, fillPaint)

        // 3. Sculpted top armored housing with metallic gradient
        fillPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            if (flash > 0.25f) Color.WHITE else lighten(bt.color),
            if (flash > 0.25f) Color.YELLOW else darken(bt.color),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, 8f, 8f, fillPaint)
        fillPaint.shader = null

        // Top specular bevel edge
        strokePaint.color = if (flash > 0.25f) Color.YELLOW else Color.WHITE
        strokePaint.strokeWidth = 2.4f
        canvas.drawRoundRect(rect, 8f, 8f, strokePaint)

        // Inner recessed faceplate
        val inner = RectF(rect.left + 4f, rect.top + 4f, rect.right - 4f, rect.bottom - 4f)
        fillPaint.color = 0x880A0E18.toInt()
        canvas.drawRoundRect(inner, 5f, 5f, fillPaint)

        // Label
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 11f
        textPaint.color = if (flash > 0.25f) Color.YELLOW else Color.WHITE
        canvas.drawText(bt.label, bt.x, bt.y - 1f, textPaint)

        // Hit progress LED pips with glow halo
        val n = bt.hitsToDestroy.coerceAtLeast(1)
        val spacing = 13f
        val startX = bt.x - (n - 1) * spacing * 0.5f
        for (i in 0 until n) {
            val lit = i < engine.bashToyHits
            val lx = startX + i * spacing
            val ly = bt.y + 8.5f
            if (lit) {
                fillPaint.color = 0x66FFD600
                canvas.drawCircle(lx, ly, 6.5f, fillPaint)
            }
            fillPaint.color = if (lit) 0xFFFFEA00.toInt() else 0xFF1E293B.toInt()
            canvas.drawCircle(lx, ly, 3.6f, fillPaint)
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 1f
            canvas.drawCircle(lx, ly, 3.6f, strokePaint)
        }
    }

    private fun drawMultiplierInserts(canvas: Canvas, t: TableTheme) {
        val labels = listOf("2X", "3X", "4X", "5X")
        for (i in labels.indices) {
            val multVal = i + 2
            val cx = TableCatalog.PLAY_CENTER_X - 66f + i * 44f
            val cy = 592f
            val active = engine.multiplier >= multVal
            if (active) {
                fillPaint.color = (t.accentPrimary and 0x00FFFFFF) or 0x55000000
                canvas.drawCircle(cx, cy, 22f, fillPaint)
            }
            fillPaint.color = if (active) t.accentPrimary else 0x33000000
            canvas.drawCircle(cx, cy, 16f, fillPaint)
            strokePaint.color = if (active) Color.WHITE else 0x55FFFFFF
            strokePaint.strokeWidth = 2f
            canvas.drawCircle(cx, cy, 16f, strokePaint)

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 12f
            textPaint.color = if (active) Color.BLACK else 0xAAFFFFFF.toInt()
            canvas.drawText(labels[i], cx, cy + 4f, textPaint)
        }
    }

    private fun drawPlunger(canvas: Canvas, t: TableTheme) {
        val x = TableCatalog.PLUNGER_X
        val baseTop = TableCatalog.PLUNGER_REST_Y + PinballEngine.BALL_RADIUS + 2f
        val compressedY = baseTop + engine.plungerCharge * 34f
        val bottomY = 942f

        // Plunger rubber tip & chrome shaft
        fillPaint.color = if (engine.isLaunchAvailable()) t.accentPrimary else 0xFF607D8B.toInt()
        canvas.drawRoundRect(RectF(x - 12f, compressedY, x + 12f, compressedY + 9f), 4f, 4f, fillPaint)
        strokePaint.color = 0xFFCFD8DC.toInt()
        strokePaint.strokeWidth = 3f
        val coils = 6
        val step = (bottomY - (compressedY + 9f)) / coils
        var prevX = x
        var prevY = compressedY + 9f
        for (i in 1..coils) {
            val nextX = if (i % 2 == 0) x - 8f else x + 8f
            val nextY = compressedY + 9f + i * step
            canvas.drawLine(prevX, prevY, nextX, nextY, strokePaint)
            prevX = nextX
            prevY = nextY
        }
    }

    private fun drawRubberPosts(canvas: Canvas) {
        for (p in engine.table.posts) {
            fillPaint.color = 0x66000000
            canvas.drawCircle(p.x + 2f, p.y + 3f, p.radius, fillPaint)
            fillPaint.color = p.color
            canvas.drawCircle(p.x, p.y, p.radius, fillPaint)
            fillPaint.color = 0xFFCFD8DC.toInt()
            canvas.drawCircle(p.x, p.y, p.radius * 0.55f, fillPaint)
            fillPaint.color = Color.WHITE
            canvas.drawCircle(p.x - 1.5f, p.y - 1.5f, p.radius * 0.22f, fillPaint)
        }
    }

    /**
     * Realistic top-down architectural projection of smooth Catmull-Rom elevated wireform ramps:
     * - Sorted by peakElevation so high sky-bridges visibly cross OVER lower ramps
     * - Height-dependent playfield drop shadow (offset grows smoothly with elevation!)
     * - Chrome underside support posts anchored to the playfield
     * - Translucent tinted acrylic trough + transverse steel cross-ties
     * - Parallel stainless-steel left & right wireform guardrails with specular highlights
     * - Metallic entry ramp flap & illuminated arch frame
     */
    private fun drawWireformRamps(canvas: Canvas) {
        val sortedRamps = engine.table.ramps.sortedBy { it.peakElevation }
        val halfTrack = 12.5f
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeJoin = Paint.Join.ROUND

        for (ramp in sortedRamps) {
            val samples = RampSpline.sample(ramp)
            if (samples.size < 2) continue

            // 1. Height-projected drop shadow on the playfield surface below
            val shadowPath = Path()
            for (i in samples.indices) {
                val s = samples[i]
                val sx = s.x + 3f + s.elevation * 26f
                val sy = s.y + 4f + s.elevation * 30f
                if (i == 0) shadowPath.moveTo(sx, sy) else shadowPath.lineTo(sx, sy)
            }
            strokePaint.color = 0x48000000
            strokePaint.strokeWidth = halfTrack * 2f + 4f
            canvas.drawPath(shadowPath, strokePaint)

            // 2. Underside metallic support pillars where the ramp flies above the board
            for (i in 6 until samples.size - 5 step 8) {
                val s = samples[i]
                if (s.elevation < 0.14f) continue
                val footX = s.x + s.elevation * 14f
                val footY = s.y + s.elevation * 18f
                fillPaint.color = 0x88334155.toInt()
                canvas.drawCircle(footX, footY, 5.2f, fillPaint)
                strokePaint.color = 0xBB94A3B8.toInt()
                strokePaint.strokeWidth = 3.5f
                canvas.drawLine(footX, footY, s.x, s.y, strokePaint)
                fillPaint.color = 0xFFE2E8F0.toInt()
                canvas.drawCircle(footX - 1f, footY - 1f, 2.2f, fillPaint)
            }

            // 3. Build continuous smooth left-rail, right-rail, and center trough paths
            val centerPath = Path()
            val leftRail = Path()
            val rightRail = Path()
            for (i in samples.indices) {
                val s = samples[i]
                // Slight elevation perspective lift (shifts slightly up-left as height rises)
                val liftX = s.x - s.elevation * 4f
                val liftY = s.y - s.elevation * 6f
                val nx = -s.ty
                val ny = s.tx
                val lx = liftX + nx * halfTrack
                val ly = liftY + ny * halfTrack
                val rx = liftX - nx * halfTrack
                val ry = liftY - ny * halfTrack
                if (i == 0) {
                    centerPath.moveTo(liftX, liftY)
                    leftRail.moveTo(lx, ly)
                    rightRail.moveTo(rx, ry)
                } else {
                    centerPath.lineTo(liftX, liftY)
                    leftRail.lineTo(lx, ly)
                    rightRail.lineTo(rx, ry)
                }
            }

            // Translucent tinted acrylic deck bed
            strokePaint.color = (ramp.color and 0x00FFFFFF) or 0x42000000
            strokePaint.strokeWidth = halfTrack * 2f
            canvas.drawPath(centerPath, strokePaint)

            // Inner glossy center reflection band
            strokePaint.color = (lighten(ramp.color) and 0x00FFFFFF) or 0x30000000
            strokePaint.strokeWidth = halfTrack * 0.72f
            canvas.drawPath(centerPath, strokePaint)

            // 4. Transverse steel wireform hoops / cross-ties every 5 samples
            strokePaint.color = 0xBB94A3B8.toInt()
            strokePaint.strokeWidth = 2.2f
            for (i in 2 until samples.size - 2 step 5) {
                val s = samples[i]
                val liftX = s.x - s.elevation * 4f
                val liftY = s.y - s.elevation * 6f
                val nx = -s.ty
                val ny = s.tx
                canvas.drawLine(
                    liftX + nx * halfTrack, liftY + ny * halfTrack,
                    liftX - nx * halfTrack, liftY - ny * halfTrack,
                    strokePaint
                )
            }

            // 5. Parallel stainless-steel left & right wireform guide rails (3D metallic 3-pass)
            strokePaint.color = 0xAA1E293B.toInt()
            strokePaint.strokeWidth = 5.4f
            canvas.drawPath(leftRail, strokePaint)
            canvas.drawPath(rightRail, strokePaint)

            strokePaint.color = (ramp.color and 0x00FFFFFF) or 0xDD000000.toInt()
            strokePaint.strokeWidth = 3.4f
            canvas.drawPath(leftRail, strokePaint)
            canvas.drawPath(rightRail, strokePaint)

            strokePaint.color = 0xEEFFFFFF.toInt()
            strokePaint.strokeWidth = 1.4f
            canvas.drawPath(leftRail, strokePaint)
            canvas.drawPath(rightRail, strokePaint)

            // 6. Machined metallic entrance ramp flap & glowing arch gate
            val entryAngleDeg = (kotlin.math.atan2(ramp.entryDir.y, ramp.entryDir.x) * 180.0 / PI).toFloat()
            canvas.save()
            canvas.translate(ramp.entryPos.x, ramp.entryPos.y)
            canvas.rotate(entryAngleDeg)
            // Brushed steel ramp tongue flap
            fillPaint.shader = LinearGradient(-8f, 0f, 12f, 0f, 0xFF94A3B8.toInt(), 0xFFE2E8F0.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(RectF(-8f, -halfTrack - 2f, 10f, halfTrack + 2f), 3f, 3f, fillPaint)
            fillPaint.shader = null
            // Illuminated entrance arch bar + twin gate posts
            strokePaint.color = ramp.color
            strokePaint.strokeWidth = 3.5f
            canvas.drawLine(6f, -halfTrack - 3f, 6f, halfTrack + 3f, strokePaint)
            fillPaint.color = Color.WHITE
            canvas.drawCircle(6f, -halfTrack - 3f, 4f, fillPaint)
            canvas.drawCircle(6f, halfTrack + 3f, 4f, fillPaint)
            canvas.restore()
        }
    }

    private fun drawTaperedFlipper(canvas: Canvas, pivotX: Float, pivotY: Float, len: Float, angle: Float, pressed: Boolean, t: TableTheme) {
        val rBase = 9.5f
        val rTip = 6.5f

        canvas.save()
        canvas.translate(pivotX, pivotY)
        canvas.rotate((angle * 180.0 / PI).toFloat())

        val batPath = Path().apply {
            moveTo(0f, -rBase)
            lineTo(len, -rTip)
            arcTo(RectF(len - rTip, -rTip, len + rTip, rTip), -90f, 180f)
            lineTo(0f, rBase)
            arcTo(RectF(-rBase, -rBase, rBase, rBase), 90f, 180f)
            close()
        }

        // Drop shadow
        canvas.save()
        canvas.translate(3f, 5f)
        fillPaint.color = 0x77000000
        canvas.drawPath(batPath, fillPaint)
        canvas.restore()

        // Outer rubber sleeve
        fillPaint.color = Color.WHITE
        canvas.drawPath(batPath, fillPaint)

        // Inner colored bat body
        val innerPath = Path().apply {
            val rb = rBase - 3f
            val rt = rTip - 2.5f
            moveTo(0f, -rb)
            lineTo(len, -rt)
            arcTo(RectF(len - rt, -rt, len + rt, rt), -90f, 180f)
            lineTo(0f, rb)
            arcTo(RectF(-rb, -rb, rb, rb), 90f, 180f)
            close()
        }
        fillPaint.color = if (pressed) t.flipperActiveColor else t.flipperColor
        canvas.drawPath(innerPath, fillPaint)

        // Metallic pivot cap
        fillPaint.color = 0xFFE2E8F0.toInt()
        canvas.drawCircle(0f, 0f, 5.5f, fillPaint)
        fillPaint.color = 0xFF475569.toInt()
        canvas.drawCircle(0f, 0f, 2.2f, fillPaint)

        canvas.restore()
    }

    /**
     * Draws the virtual flipper & plunger controls directly on the lower apron BELOW the flippers
     * so ZERO vertical screen space is wasted below the pinball table!
     */
    private fun drawIntegratedApronControls(canvas: Canvas) {
        val t = engine.table.theme
        val launchReady = engine.isLaunchAvailable()

        // Left Flipper touch zone (integrated translucent badge below left flipper)
        drawApronButton(
            canvas,
            leftFlipperZone,
            "◀  L",
            pressed = engine.leftFlipperPressed,
            accent = t.flipperActiveColor,
            border = t.flipperColor
        )

        // Right Flipper touch zone (integrated translucent badge below right flipper)
        drawApronButton(
            canvas,
            rightFlipperZone,
            "R  ▶",
            pressed = engine.rightFlipperPressed,
            accent = t.flipperActiveColor,
            border = t.flipperColor
        )

        // Center Launch button (ONLY lit & active when ball is in launch lane!)
        if (launchReady) {
            val pulse = 0.5f + 0.5f * sin(animPhase * 6f)
            fillPaint.color = if (engine.plungerHeld) 0xE6FF8F00.toInt() else 0xDD1565C0.toInt()
            canvas.drawRoundRect(launchZone, 18f, 18f, fillPaint)

            if (engine.plungerCharge > 0.01f) {
                val fillW = (launchZone.width() - 8f) * engine.plungerCharge
                fillPaint.color = 0xAAFFD600.toInt()
                canvas.drawRoundRect(
                    RectF(launchZone.left + 4f, launchZone.top + 4f, launchZone.left + 4f + fillW, launchZone.bottom - 4f),
                    14f, 14f, fillPaint
                )
            }

            strokePaint.color = if (pulse > 0.5f || engine.plungerHeld) 0xFFFFD600.toInt() else 0xFF64B5F6.toInt()
            strokePaint.strokeWidth = 3.5f
            canvas.drawRoundRect(launchZone, 18f, 18f, strokePaint)

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = Color.WHITE
            textPaint.textSize = (launchZone.height() * 0.36f).coerceIn(16f, 28f)
            val mainLabel = if (engine.plungerHeld) "SUELTA ${(engine.plungerCharge * 100).toInt()}%" else "LANZAR"
            val yOff = (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(mainLabel, launchZone.centerX(), launchZone.centerY() - yOff, textPaint)
        }
    }

    private fun drawApronButton(
        canvas: Canvas,
        rect: RectF,
        label: String,
        pressed: Boolean,
        accent: Int,
        border: Int
    ) {
        fillPaint.color = if (pressed) ((accent and 0x00FFFFFF) or 0xCC000000.toInt()) else 0x77101828
        canvas.drawRoundRect(rect, 16f, 16f, fillPaint)
        strokePaint.color = if (pressed) Color.WHITE else ((border and 0x00FFFFFF) or 0xAA000000.toInt())
        strokePaint.strokeWidth = if (pressed) 3.5f else 2f
        canvas.drawRoundRect(rect, 16f, 16f, strokePaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = if (pressed) Color.BLACK else 0xDDFFFFFF.toInt()
        textPaint.textSize = (rect.height() * 0.38f).coerceIn(16f, 28f)
        val yOff = (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, rect.centerX(), rect.centerY() - yOff, textPaint)
    }

    private fun drawPlumbBobGauge(canvas: Canvas) {
        val dp = resources.displayMetrics.density
        val r = 17f * dp
        val cx = boardRect.left + r + 8f * dp
        val cy = boardRect.top + r + 8f * dp
        val enabled = engine.tiltConfig.enabled
        val flash = engine.tiltContactFlash
        val tilted = engine.tilted
        val warnings = engine.tiltWarnings
        val maxW = engine.tiltConfig.effectiveMaxWarnings()

        // Dark recessed housing
        fillPaint.color = 0xAA0A101E.toInt()
        canvas.drawCircle(cx, cy, r + 3f * dp, fillPaint)

        // Outer conductive brass tilt contact ring
        val ringCol = when {
            !enabled -> 0xFF475569.toInt()
            tilted -> 0xFFFF1744.toInt()
            flash > 0.15f -> Color.WHITE
            warnings >= maxW - 1 && warnings > 0 -> 0xFFFF5252.toInt()
            warnings > 0 -> 0xFFFFB300.toInt()
            else -> 0xFF94A3B8.toInt()
        }
        strokePaint.color = ringCol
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

        // Hanging pendulum rod & brass plumb-bob weight (strictly finite-guarded!)
        val safeBobX = if (engine.tiltBobX.isFinite()) engine.tiltBobX.coerceIn(-1f, 1f) else 0f
        val safeBobY = if (engine.tiltBobY.isFinite()) engine.tiltBobY.coerceIn(-1f, 1f) else 0f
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

        // Dynamic warning indicator pips underneath ring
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

    private fun drawOverlay(canvas: Canvas) {
        fillPaint.color = 0xCC070A12.toInt()
        canvas.drawRect(boardRect, fillPaint)

        val cx = width / 2f
        val titleY = boardRect.centerY() - 95f
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = 0xFFFFD54F.toInt()
        textPaint.textSize = (width * 0.085f).coerceIn(38f, 72f)
        val title = if (engine.phase == PinballEngine.Phase.GAMEOVER) "GAME OVER" else "PAUSA"
        canvas.drawText(title, cx, titleY, textPaint)

        textPaint.color = Color.WHITE
        textPaint.textSize = (width * 0.048f).coerceIn(24f, 40f)
        canvas.drawText("Puntuación: ${String.format("%,d", engine.score)}", cx, titleY + 56f, textPaint)

        subTextPaint.color = 0xFF80CBC4.toInt()
        subTextPaint.textSize = (width * 0.036f).coerceIn(18f, 30f)
        canvas.drawText("Récord en ${engine.table.name}: ${String.format("%,d", highScore)}", cx, titleY + 96f, subTextPaint)

        val primaryText = if (engine.phase == PinballEngine.Phase.GAMEOVER) "JUGAR DE NUEVO" else "CONTINUAR"
        drawHudButton(canvas, overlayPrimaryBtn, primaryText, engine.table.theme.accentPrimary, Color.BLACK)
        drawHudButton(canvas, overlaySecondaryBtn, "CAMBIAR MESA", 0xFF1E293B.toInt(), Color.WHITE)
        drawHudButton(canvas, overlayTertiaryBtn, "⚙ AJUSTES PÉNDULO TILT", 0xFF1E293B.toInt(), 0xFF80D8FF.toInt())
    }

    private fun absCos(a: Float): Float {
        val c = cos(a)
        return if (c < 0f) -c else c
    }

    private fun lighten(color: Int): Int {
        val r = (Color.red(color) + 95).coerceAtMost(255)
        val g = (Color.green(color) + 95).coerceAtMost(255)
        val b = (Color.blue(color) + 95).coerceAtMost(255)
        return Color.rgb(r, g, b)
    }

    private fun darken(color: Int): Int {
        val r = (Color.red(color) * 0.55f).toInt()
        val g = (Color.green(color) * 0.55f).toInt()
        val b = (Color.blue(color) * 0.55f).toInt()
        return Color.rgb(r, g, b)
    }

    // =========================================================================
    // MULTITOUCH INPUT HANDLING
    // =========================================================================
    private fun clearTouchState() {
        activeLeftPointers.clear()
        activeRightPointers.clear()
        if (plungerPointerId != -1) {
            plungerPointerId = -1
            engine.plungerHeld = false
        }
        syncControls()
    }

    private fun hitRect(rect: RectF, x: Float, y: Float, slopPx: Float): Boolean =
        x >= rect.left - slopPx && x <= rect.right + slopPx && y >= rect.top - slopPx && y <= rect.bottom + slopPx

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val actionMasked = event.actionMasked
        val actionIndex = event.actionIndex
        val pointerId = event.getPointerId(actionIndex)
        val isTapDown = actionMasked == MotionEvent.ACTION_DOWN || actionMasked == MotionEvent.ACTION_POINTER_DOWN
        val tapX = event.getX(actionIndex)
        val tapY = event.getY(actionIndex)
        val slop = 4f * resources.displayMetrics.density

        if (engine.phase == PinballEngine.Phase.PAUSED || engine.phase == PinballEngine.Phase.GAMEOVER) {
            if (isTapDown) {
                when {
                    overlayPrimaryBtn.contains(tapX, tapY) -> {
                        if (engine.phase == PinballEngine.Phase.GAMEOVER) engine.resetGame(engine.table)
                        else engine.togglePause()
                        invalidate()
                    }
                    overlaySecondaryBtn.contains(tapX, tapY) || hitRect(btnTablesRect, tapX, tapY, slop) -> {
                        clearTouchState()
                        callbacks?.onOpenTablePicker()
                    }
                    overlayTertiaryBtn.contains(tapX, tapY) || hitRect(btnTiltGaugeRect, tapX, tapY, slop) -> {
                        clearTouchState()
                        callbacks?.onOpenTiltSettings()
                    }
                    hitRect(btn3DRect, tapX, tapY, slop) -> {
                        clearTouchState()
                        callbacks?.onOpenGLDemo()
                    }
                    hitRect(btnSoundRect, tapX, tapY, slop) -> {
                        soundEngine.enabled = !soundEngine.enabled
                        scoreStore.setSoundEnabled(soundEngine.enabled)
                        callbacks?.onSoundToggled(soundEngine.enabled)
                        invalidate()
                    }
                    hitRect(btnPauseRect, tapX, tapY, slop) && engine.phase == PinballEngine.Phase.PAUSED -> {
                        engine.togglePause()
                        invalidate()
                    }
                }
            }
            return true
        }

        // Top HUD & Plumb-Bob Tilt gauge respond cleanly on BOTH single-touch AND multitouch (even while holding a flipper!)
        if (isTapDown) {
            when {
                hitRect(btnTablesRect, tapX, tapY, slop) -> {
                    clearTouchState()
                    callbacks?.onOpenTablePicker()
                    return true
                }
                hitRect(btnSoundRect, tapX, tapY, slop) -> {
                    soundEngine.enabled = !soundEngine.enabled
                    scoreStore.setSoundEnabled(soundEngine.enabled)
                    callbacks?.onSoundToggled(soundEngine.enabled)
                    invalidate()
                    return true
                }
                hitRect(btnPauseRect, tapX, tapY, slop) -> {
                    clearTouchState()
                    engine.togglePause()
                    invalidate()
                    return true
                }
                hitRect(btn3DRect, tapX, tapY, slop) -> {
                    clearTouchState()
                    callbacks?.onOpenGLDemo()
                    return true
                }
                hitRect(btnTiltGaugeRect, tapX, tapY, slop) -> {
                    clearTouchState()
                    callbacks?.onOpenTiltSettings()
                    return true
                }
            }
        }

        when (actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                assignPointer(pointerId, tapX, tapY)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (pid == plungerPointerId) continue
                    val inLeft = isInLeftFlipperArea(x, y)
                    val inRight = isInRightFlipperArea(x, y)
                    if (inLeft) activeLeftPointers.add(pid) else activeLeftPointers.remove(pid)
                    if (inRight) activeRightPointers.add(pid) else activeRightPointers.remove(pid)
                }
                syncControls()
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
    private fun isInLeftFlipperArea(x: Float, y: Float): Boolean {
        if (leftFlipperZone.contains(x, y)) return true
        // Ergonomic lower-left half below 62% of the board (excluding center launch button when active)
        val inLaunch = engine.isLaunchAvailable() && launchZone.contains(x, y)
        return !inLaunch && y >= boardRect.top + boardRect.height() * 0.62f && x < boardRect.centerX()
    }

    private fun isInRightFlipperArea(x: Float, y: Float): Boolean {
        if (rightFlipperZone.contains(x, y)) return true
        val inLaunch = engine.isLaunchAvailable() && launchZone.contains(x, y)
        return !inLaunch && y >= boardRect.top + boardRect.height() * 0.62f && x >= boardRect.centerX()
    }

    private fun assignPointer(pointerId: Int, x: Float, y: Float) {
        if (launchZone.contains(x, y) && engine.isLaunchAvailable()) {
            plungerPointerId = pointerId
            engine.plungerHeld = true
            return
        }
        if (isInLeftFlipperArea(x, y)) {
            activeLeftPointers.add(pointerId)
        } else if (isInRightFlipperArea(x, y)) {
            activeRightPointers.add(pointerId)
        }
        syncControls()
    }

    private fun releasePointer(pointerId: Int) {
        if (pointerId == plungerPointerId) {
            plungerPointerId = -1
            engine.releasePlunger()
            return
        }
        activeLeftPointers.remove(pointerId)
        activeRightPointers.remove(pointerId)
        syncControls()
    }

    private fun syncControls() {
        engine.leftFlipperPressed = activeLeftPointers.isNotEmpty()
        engine.rightFlipperPressed = activeRightPointers.isNotEmpty()
    }
}
