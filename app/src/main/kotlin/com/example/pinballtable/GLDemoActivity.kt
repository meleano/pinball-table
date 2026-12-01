package com.example.pinballtable

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * Full playable 3D Pinball Activity rendered with OpenGL ES 2.0 ([Pinball3DRenderer])
 * and multitouch HUD/controls overlay ([Pinball3DOverlayView]).
 */
class GLDemoActivity : Activity(), Pinball3DOverlayView.Callbacks {

    companion object {
        private const val REQ_PICK_TABLE = 2001
    }

    private lateinit var surfaceView: GLSurfaceView
    private lateinit var overlayView: Pinball3DOverlayView
    private lateinit var renderer: Pinball3DRenderer
    private lateinit var scoreStore: ScoreStore
    private lateinit var tiltSensor: TiltSensorController
    private val soundEngine = SoundEngine()
    private var hapticsEnabled = true
    private var currentTableId: String = TableCatalog.tables.first().id

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_gl_demo)

        scoreStore = ScoreStore(this)
        soundEngine.enabled = scoreStore.isSoundEnabled()
        hapticsEnabled = scoreStore.isHapticsEnabled()

        val initialId = intent.getStringExtra(MainActivity.EXTRA_TABLE_ID) ?: scoreStore.getLastTableId()
        val initialTable = TableCatalog.getById(initialId)
        currentTableId = initialTable.id

        surfaceView = findViewById(R.id.gl_surface)
        overlayView = findViewById(R.id.gl_overlay)
        overlayView.callbacks = this
        overlayView.soundEnabled = soundEngine.enabled
        overlayView.highScore = scoreStore.getHighScore(currentTableId)

        renderer = Pinball3DRenderer(
            context = applicationContext,
            initialTable = initialTable,
            onEvents = { events -> handleGameEvents(events) },
            onHudSnapshot = { snap ->
                if (snap.score > overlayView.highScore) {
                    overlayView.highScore = snap.score
                    scoreStore.submitScore(snap.tableId, snap.score)
                }
                overlayView.snapshot = snap
                overlayView.postInvalidate()
            }
        )

        surfaceView.setEGLContextClientVersion(2)
        surfaceView.setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        surfaceView.setRenderer(renderer)
        surfaceView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY

        val initialTilt = scoreStore.getTiltConfig()
        renderer.engine.tiltConfig = initialTilt
        tiltSensor = TiltSensorController(this, initialTilt) { dx, dy, strength ->
            surfaceView.queueEvent { renderer.nudgeOnGLThread(dx, dy, strength) }
        }
    }

    override fun onResume() {
        super.onResume()
        val cfg = scoreStore.getTiltConfig()
        tiltSensor.config = cfg
        surfaceView.queueEvent { renderer.setTiltConfigOnGLThread(cfg) }
        surfaceView.onResume()
        tiltSensor.start()
    }

    override fun onPause() {
        super.onPause()
        tiltSensor.stop()
        overlayView.clearTouchState()
        surfaceView.queueEvent { renderer.setPausedOnGLThread(true) }
        surfaceView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        soundEngine.release()
    }

    private fun handleGameEvents(events: List<GameEvent>) {
        for (ev in events) {
            soundEngine.playEvent(ev)
            when (ev) {
                is GameEvent.BumperHit -> vibrate(14)
                is GameEvent.SlingshotHit -> vibrate(10)
                is GameEvent.FlipperUp -> vibrate(6)
                is GameEvent.TargetHit -> vibrate(12)
                is GameEvent.BankCompleted -> vibrate(35)
                is GameEvent.AllRolloversLit -> vibrate(25)
                is GameEvent.RampShot -> vibrate(24)
                is GameEvent.PortalWarp -> vibrate(22)
                is GameEvent.SaucerHit -> vibrate(20)
                is GameEvent.SinkholeEntered -> vibrate(26)
                is GameEvent.VukLaunched -> vibrate(28)
                is GameEvent.CaptiveTargetHit -> vibrate(32)
                is GameEvent.StandupHit -> vibrate(14)
                is GameEvent.MovingTargetHit -> vibrate(18)
                is GameEvent.BashToyHit -> vibrate(18)
                is GameEvent.BashToyDestroyed -> vibrate(45)
                is GameEvent.KickbackSaved -> vibrate(28)
                is GameEvent.PlungerRelease -> vibrate(12)
                is GameEvent.TableNudge -> vibrate(18)
                is GameEvent.TiltWarning -> vibrate(48)
                is GameEvent.TiltTriggered -> vibrate(130)
                is GameEvent.MultiballStarted -> vibrate(50)
                is GameEvent.ExtraBallAwarded -> vibrate(60)
                is GameEvent.BallDrained -> vibrate(40)
                is GameEvent.GameOver -> {
                    if (scoreStore.submitScore(currentTableId, ev.finalScore)) {
                        overlayView.highScore = ev.finalScore
                    }
                }
                else -> {}
            }
        }
    }

    private fun vibrate(ms: Long) {
        if (!hapticsEnabled) return
        try {
            @Suppress("DEPRECATION")
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(ms)
            }
        } catch (_: Throwable) {
        }
    }

    // --- Pinball3DOverlayView.Callbacks ---
    override fun onLeftFlipperChanged(pressed: Boolean) {
        renderer.leftFlipperInput = pressed
    }

    override fun onRightFlipperChanged(pressed: Boolean) {
        renderer.rightFlipperInput = pressed
    }

    override fun onPlungerHeldChanged(held: Boolean) {
        renderer.plungerHeldInput = held
    }

    override fun onPlungerReleased() {
        surfaceView.queueEvent { renderer.releasePlungerOnGLThread() }
    }

    override fun onOpenTablePicker() {
        surfaceView.queueEvent { renderer.setPausedOnGLThread(true) }
        val intent = Intent(this, BoardPickerActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_TABLE_ID, currentTableId)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_PICK_TABLE)
    }

    override fun onToggleSound(): Boolean {
        soundEngine.enabled = !soundEngine.enabled
        scoreStore.setSoundEnabled(soundEngine.enabled)
        return soundEngine.enabled
    }

    override fun onTogglePause() {
        surfaceView.queueEvent { renderer.togglePauseOnGLThread() }
    }

    override fun onCycleCamera() {
        renderer.cycleCamera()
    }

    override fun onBackTo2D() {
        val res = Intent().putExtra(MainActivity.EXTRA_TABLE_ID, currentTableId)
        setResult(RESULT_OK, res)
        finish()
    }

    override fun onRestartGame() {
        surfaceView.queueEvent { renderer.resetGameOnGLThread() }
    }

    override fun onOpenTiltSettings() {
        val wasPlaying = overlayView.snapshot?.phase == PinballEngine.Phase.PLAYING
        if (wasPlaying) surfaceView.queueEvent { renderer.setPausedOnGLThread(true) }
        tiltSensor.stop()
        TiltSettingsDialog.show(
            context = this,
            current = scoreStore.getTiltConfig(),
            onSave = { cfg ->
                scoreStore.setTiltConfig(cfg)
                tiltSensor.config = cfg
                surfaceView.queueEvent { renderer.setTiltConfigOnGLThread(cfg) }
            },
            onClosed = {
                if (wasPlaying) surfaceView.queueEvent { renderer.setPausedOnGLThread(false) }
                tiltSensor.start()
            }
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_TABLE && resultCode == RESULT_OK) {
            val tableId = data?.getStringExtra(MainActivity.EXTRA_TABLE_ID)
            if (tableId != null) {
                val table = TableCatalog.getById(tableId)
                currentTableId = table.id
                scoreStore.setLastTableId(table.id)
                overlayView.highScore = scoreStore.getHighScore(table.id)
                overlayView.clearTouchState()
                surfaceView.queueEvent { renderer.loadTableOnGLThread(table) }
            }
        }
    }
}
