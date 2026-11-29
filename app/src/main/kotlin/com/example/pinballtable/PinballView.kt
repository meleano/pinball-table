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

    // 3D demo button hitbox (GLDemoActivity)
    private var btn3DRect = RectF()

    // Integrated bottom-apron virtual control hitboxes (directly below the flippers, NO extra bar!)
    private var leftFlipperZone = RectF()
    private var launchZone = RectF()
    private var rightFlipperZone = RectF()

    // Overlay buttons (Pause / Game Over)
    private var overlayPrimaryBtn = RectF()
    private var overlaySecondaryBtn = RectF()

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
        loadTable(TableCatalog.getById(scoreStore.getLastTableId()))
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

    fun releaseResources() {
        running = false
        removeCallbacks(frameCallback)
        soundEngine.release()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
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
        val fw = w.toFloat()
        val fh = h.toFloat()

        // Safe top inset for status bar + slim arcade HUD
        val topPad = getStatusBarHeight().coerceIn(36f, 110f)
        val hudH = (fh * 0.062f).coerceIn(82f, 128f)
        val bottomInset = (fh * 0.018f).coerceIn(16f, 44f)

        hudRect = RectF(0f, topPad, fw, topPad + hudH)

        // Playfield fills ALL remaining vertical space below HUD (NO separate button bar!)
        val availW = fw - 8f
        val availH = (fh - hudRect.bottom - bottomInset - 4f).coerceAtLeast(120f)
        scale = min(availW / PinballEngine.WORLD_W, availH / PinballEngine.WORLD_H)
        val bw = PinballEngine.WORLD_W * scale
        val bh = PinballEngine.WORLD_H * scale
        val bx = (fw - bw) / 2f
        val by = hudRect.bottom + (availH - bh) / 2f
        boardRect = RectF(bx, by, bx + bw, by + bh)

        // Top HUD buttons
        val btnH = hudH * 0.64f
        val btnTop = hudRect.centerY() - btnH / 2f
        val pauseW = btnH * 1.05f
        val soundW = btnH * 1.05f
        val tablesW = (fw * 0.22f).coerceIn(115f, 210f)
        val bW = 46f
        val bGap = 8f
        btnTablesRect = RectF(12f, btnTop, 12f + bW, btnTop + btnH)
        btnSoundRect = RectF(btnTablesRect.right + bGap, btnTop, btnTablesRect.right + bGap + bW, btnTop + btnH)
        btnPauseRect = RectF(fw - 12f - bW * 2 - bGap, btnTop, fw - 12f - bW - bGap, btnTop + btnH)
        btn3DRect = RectF(fw - 12f - bW, btnTop, fw - 12f, btnTop + btnH)

        // Virtual control zones integrated directly into the bottom apron BELOW the flippers!
        // Flippers sit at world y ≈ 845..880, so y = 885..960 is right beneath them inside the board.
        val zoneTop = boardRect.top + 876f * scale
        val zoneBot = (boardRect.bottom - 4f).coerceAtMost(fh - bottomInset)
        val zonePad = 12f
        val centerW = (boardRect.width() * 0.30f).coerceIn(140f, 310f)
        val centerX = boardRect.left + TableCatalog.PLAY_CENTER_X * scale

        launchZone = RectF(centerX - centerW / 2f, zoneTop, centerX + centerW / 2f, zoneBot)
        leftFlipperZone = RectF(boardRect.left + zonePad, zoneTop, launchZone.left - zonePad, zoneBot)
        rightFlipperZone = RectF(launchZone.right + zonePad, zoneTop, boardRect.right - zonePad, zoneBot)

        // Overlay modal buttons
        val modalW = fw * 0.68f
        val modalBtnH = (fh * 0.058f).coerceIn(70f, 108f)
        val cx = fw / 2f
        val cy = boardRect.centerY() + 30f
        overlayPrimaryBtn = RectF(cx - modalW / 2f, cy, cx + modalW / 2f, cy + modalBtnH)
        overlaySecondaryBtn = RectF(cx - modalW / 2f, cy + modalBtnH + 18f, cx + modalW / 2f, cy + modalBtnH * 2f + 18f)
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
                is GameEvent.SpinnerTick -> addPopup(ev.x, ev.y - 14f, "+${ev.points}", 0xFF80DEEA.toInt())
                is GameEvent.KickbackSaved -> {
                    spawnSparks(ev.x, ev.y, 0xFF00E676.toInt(), 18)
                    vibrate(28)
                }
                is GameEvent.PlungerRelease -> vibrate(12)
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
        if (engine.phase == PinballEngine.Phase.PAUSED) {
            canvas.drawText("PAUSED", 6f, 22f, textPaint)
        }
        canvas.drawColor(0xFF07090F.toInt())

        drawTopHud(canvas)
    }
    private fun drawTopHud(canvas: Canvas) {
        fillPaint.color = 0xFF101624.toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), hudRect.bottom, fillPaint)

        val leftX = 16f
        val scoreSize = (hudRect.height() * 0.36f).coerceIn(22f, 42f)
        val labelSize = (hudRect.height() * 0.19f).coerceIn(12f, 20f)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = labelSize
        textPaint.color = 0xFF90A4AE.toInt()
        canvas.drawText(engine.table.name.uppercase(), leftX, hudRect.top + labelSize + 6f, textPaint)

        textPaint.textSize = scoreSize
        textPaint.color = 0xFFFFD54F.toInt()
        canvas.drawText(String.format("%,d", engine.score), leftX, hudRect.bottom - 10f, textPaint)

        val midX = btnTablesRect.left - 14f
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.textSize = labelSize
        textPaint.color = 0xFF80CBC4.toInt()
        canvas.drawText("RÉCORD ${String.format("%,d", highScore)}", midX, hudRect.top + labelSize + 6f, textPaint)

        textPaint.textSize = labelSize * 1.12f
        textPaint.color = Color.WHITE
        val multStr = if (engine.multiplier > 1) "  •  ${engine.multiplier}X" else ""
        canvas.drawText("BOLAS: ${engine.ballsRemaining}$multStr", midX, hudRect.bottom - 12f, textPaint)

        drawHudButton(canvas, btnTablesRect, "MESAS", 0xFF1E293B.toInt(), engine.table.theme.accentPrimary)
        drawHudButton(canvas, btnSoundRect, if (soundEngine.enabled) "🔊" else "🔇", 0xFF1E293B.toInt(), Color.WHITE)
        drawHudButton(canvas, btnPauseRect, if (engine.phase == PinballEngine.Phase.PAUSED) "▶" else "❚❚", 0xFF1E293B.toInt(), Color.WHITE)
        drawHudButton(canvas, btn3DRect, "3D", 0xFF1E293B.toInt(), Color.WHITE)
    }

    private fun drawHudButton(canvas: Canvas, rect: RectF, label: String, bg: Int, fg: Int) {
        fillPaint.color = bg
        canvas.drawRoundRect(rect, 12f, 12f, fillPaint)
        strokePaint.color = 0x55FFFFFF
        strokePaint.strokeWidth = 2f
        canvas.drawRoundRect(rect, 12f, 12f, strokePaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = fg
        textPaint.textSize = (rect.height() * 0.42f).coerceIn(15f, 26f)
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

        // 2. Dynamic center multiplier insert lights (2X, 3X, 4X, 5X)
        drawMultiplierInserts(canvas, t)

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

        // 8. Kickback saver indicator in left outlane
        engine.table.kickback?.let { kb ->
            if (engine.kickbackArmed) {
                val pulse = 0.65f + 0.35f * sin(animPhase * 5f)
                fillPaint.color = ((pulse * 90).toInt() shl 24) or 0x0000E676
                canvas.drawCircle(kb.x, kb.y, kb.radius + 6f, fillPaint)
                strokePaint.color = 0xFF00E676.toInt()
                strokePaint.strokeWidth = 3f
                canvas.drawCircle(kb.x, kb.y, kb.radius, strokePaint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.textSize = 14f
                textPaint.color = 0xFF00E676.toInt()
                canvas.drawText("▲", kb.x, kb.y + 5f, textPaint)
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

        // 13. Realistic 3D Tapered Bat Flippers (main + optional upper mini-flipper)
        drawTaperedFlipper(canvas, TableCatalog.LEFT_FLIPPER_X, TableCatalog.FLIPPER_Y, TableCatalog.FLIPPER_LEN, engine.leftFlipperAngle, engine.leftFlipperPressed, t)
        drawTaperedFlipper(canvas, TableCatalog.RIGHT_FLIPPER_X, TableCatalog.FLIPPER_Y, TableCatalog.FLIPPER_LEN, engine.rightFlipperAngle, engine.rightFlipperPressed, t)
        engine.table.upperFlipper?.let { uf ->
            val pressed = if (uf.isRightSide) engine.rightFlipperPressed else engine.leftFlipperPressed
            drawTaperedFlipper(canvas, uf.pivot.x, uf.pivot.y, uf.length, engine.upperFlipperAngle, pressed, t)
        }

        // 13b. Elevated 3D Wireform Ramps
        drawWireformRamps(canvas)

        // 14. Chrome Pinballs with specular reflection & motion trail (elevated shadow when on ramp!)
        for (ball in engine.balls) {
            var idx = 0
            val sz = ball.trail.size
            for (pt in ball.trail) {
                val alpha = ((idx + 1).toFloat() / (sz + 1) * 95).toInt()
                fillPaint.color = (alpha shl 24) or 0x00FFFFFF
                val tr = PinballEngine.BALL_RADIUS * (0.35f + 0.5f * idx / (sz + 1))
                canvas.drawCircle(pt.x, pt.y, tr, fillPaint)
                idx++
            }
            val elev = if (ball.isOnRamp) 10f else 3f
            val rDraw = if (ball.isOnRamp) PinballEngine.BALL_RADIUS * 1.15f else PinballEngine.BALL_RADIUS
            fillPaint.color = if (ball.isOnRamp) 0x55000000 else 0x66000000
            canvas.drawCircle(ball.x + elev, ball.y + elev + 1f, rDraw, fillPaint)

            fillPaint.shader = RadialGradient(
                ball.x - 4.5f, ball.y - 4.5f, rDraw * 1.35f,
                intArrayOf(Color.WHITE, 0xFFE2E8F0.toInt(), 0xFF64748B.toInt(), 0xFF1E293B.toInt()),
                floatArrayOf(0f, 0.38f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(ball.x, ball.y, rDraw, fillPaint)
            fillPaint.shader = null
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

        // 16. Center arcade banner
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

    private fun drawWireformRamps(canvas: Canvas) {
        for (ramp in engine.table.ramps) {
            if (ramp.path.size < 2) continue
            val p = Path()
            p.moveTo(ramp.path[0].x, ramp.path[0].y)
            for (i in 1 until ramp.path.size) {
                p.lineTo(ramp.path[i].x, ramp.path[i].y)
            }
            // Translucent track shadow & glowing wireform rails
            strokePaint.strokeCap = Paint.Cap.ROUND
            strokePaint.strokeJoin = Paint.Join.ROUND
            strokePaint.color = 0x33000000
            strokePaint.strokeWidth = 22f
            canvas.drawPath(p, strokePaint)

            strokePaint.color = (ramp.color and 0x00FFFFFF) or 0x44000000
            strokePaint.strokeWidth = 16f
            canvas.drawPath(p, strokePaint)

            strokePaint.color = (ramp.color and 0x00FFFFFF) or 0xCC000000.toInt()
            strokePaint.strokeWidth = 3f
            canvas.drawPath(p, strokePaint)

            // Entry glowing gate ring
            strokePaint.color = ramp.color
            strokePaint.strokeWidth = 3f
            canvas.drawCircle(ramp.entryPos.x, ramp.entryPos.y, ramp.entryRadius * 0.72f, strokePaint)
        }
    }

    private fun drawTaperedFlipper(canvas: Canvas, pivotX: Float, pivotY: Float, len: Float, angle: Float, pressed: Boolean, t: TableTheme) {
        val rBase = 11.5f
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

    private fun drawOverlay(canvas: Canvas) {
        fillPaint.color = 0xCC070A12.toInt()
        canvas.drawRect(boardRect, fillPaint)

        val cx = width / 2f
        val titleY = boardRect.centerY() - 90f
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = 0xFFFFD54F.toInt()
        textPaint.textSize = (width * 0.085f).coerceIn(38f, 72f)
        val title = if (engine.phase == PinballEngine.Phase.GAMEOVER) "GAME OVER" else "PAUSA"
        canvas.drawText(title, cx, titleY, textPaint)

        textPaint.color = Color.WHITE
        textPaint.textSize = (width * 0.048f).coerceIn(24f, 40f)
        canvas.drawText("Puntuación: ${String.format("%,d", engine.score)}", cx, titleY + 58f, textPaint)

        subTextPaint.color = 0xFF80CBC4.toInt()
        subTextPaint.textSize = (width * 0.036f).coerceIn(18f, 30f)
        canvas.drawText("Récord en ${engine.table.name}: ${String.format("%,d", highScore)}", cx, titleY + 100f, subTextPaint)

        val primaryText = if (engine.phase == PinballEngine.Phase.GAMEOVER) "JUGAR DE NUEVO" else "CONTINUAR"
        drawHudButton(canvas, overlayPrimaryBtn, primaryText, engine.table.theme.accentPrimary, Color.BLACK)
        drawHudButton(canvas, overlaySecondaryBtn, "CAMBIAR MESA", 0xFF1E293B.toInt(), Color.WHITE)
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
override fun onTouchEvent(event: MotionEvent): Boolean {
    val actionMasked = event.actionMasked
    val actionIndex = event.actionIndex
    val pointerId = event.getPointerId(actionIndex)

    if (engine.phase == PinballEngine.Phase.PAUSED || engine.phase == PinballEngine.Phase.GAMEOVER) {
        if (actionMasked == MotionEvent.ACTION_DOWN) {
            val x = event.x
            val y = event.y
            if (overlayPrimaryBtn.contains(x, y)) {
                if (engine.phase == PinballEngine.Phase.GAMEOVER) engine.resetGame(engine.table)
                else engine.togglePause()
                invalidate()
                return true
            }
            if (overlaySecondaryBtn.contains(x, y) || btnTablesRect.contains(x, y)) {
                callbacks?.onOpenTablePicker()
                return true
            }
            if (btnPauseRect.contains(x, y) && engine.phase == PinballEngine.Phase.PAUSED) {
                engine.togglePause()
                invalidate()
                return true
            }
        }
        return true
    }

    if (actionMasked == MotionEvent.ACTION_DOWN) {
        val x = event.x
        val y = event.y
        if (btnTablesRect.contains(x, y)) {
            callbacks?.onOpenTablePicker()
            return true
        }
        if (btnSoundRect.contains(x, y)) {
            soundEngine.enabled = !soundEngine.enabled
            scoreStore.setSoundEnabled(soundEngine.enabled)
            callbacks?.onSoundToggled(soundEngine.enabled)
            invalidate()
            return true
        }
        if (btnPauseRect.contains(x, y)) {
            engine.togglePause()
            invalidate()
            return true
        }
        if (btn3DRect.contains(x, y)) {
            callbacks?.onOpenGLDemo()
            return true
        }
    }

    when (actionMasked) {
        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
            val x = event.getX(actionIndex)
            val y = event.getY(actionIndex)
            assignPointer(pointerId, x, y)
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
            activeLeftPointers.clear()
            activeRightPointers.clear()
            if (plungerPointerId != -1) {
                plungerPointerId = -1
                engine.plungerHeld = false
            }
            syncControls()
        }
    }
    return false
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
