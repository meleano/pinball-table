package com.example.pinballtable

import android.content.Context
import android.graphics.Color
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Full playable OpenGL ES 2.0 3D Pinball Renderer.
 * Drives [PinballEngine] in real time and renders the entire 9:16 pinball cabinet,
 * textured playfield artwork, 3D walls/rails, mushroom pop bumpers, slingshots,
 * tapered 3D flippers, drop targets, rollovers, portals, saucers, spinners,
 * elevated wireform ramps, plunger, and specular chrome pinballs with cast shadows.
 */
class Pinball3DRenderer(
    private val context: Context,
    initialTable: TableDefinition,
    private val onEvents: (List<GameEvent>) -> Unit,
    private val onHudSnapshot: (HudSnapshot) -> Unit
) : GLSurfaceView.Renderer {

    enum class CameraPreset(val label: String, val pitchDeg: Float, val followStrength: Float, val fovDeg: Float) {
        ARCADE("3D", 44f, 0.16f, 46f),
        LOW("BAJA", 32f, 0.34f, 44f),
        HIGH("ALTA", 62f, 0.08f, 46f)
    }

    data class HudSnapshot(
        val tableId: String,
        val tableName: String,
        val accentPrimary: Int,
        val flipperColor: Int,
        val flipperActiveColor: Int,
        val score: Int,
        val ballsRemaining: Int,
        val multiplier: Int,
        val phase: PinballEngine.Phase,
        val launchAvailable: Boolean,
        val plungerHeld: Boolean,
        val plungerCharge: Float,
        val leftPressed: Boolean,
        val rightPressed: Boolean,
        val bannerText: String?,
        val bannerTimer: Float,
        val cameraLabel: String,
        val tiltBobX: Float = 0f,
        val tiltBobY: Float = 0f,
        val tiltWarnings: Int = 0,
        val tiltMaxWarnings: Int = PinballEngine.TILT_MAX_WARNINGS,
        val tiltEnabled: Boolean = true,
        val tilted: Boolean = false,
        val tiltContactFlash: Float = 0f
    )

    companion object {
        private const val S = 1f / 100f // 100 world units = 1.0 GL unit (table is 5.4 x 9.6)
        private const val HALF_W = PinballEngine.WORLD_W * 0.5f // 270
        private const val HALF_H = PinballEngine.WORLD_H * 0.5f // 480
    }

    val engine = PinballEngine(initialTable)

    @Volatile
    var cameraPreset: CameraPreset = CameraPreset.ARCADE

    @Volatile
    var leftFlipperInput: Boolean = false

    @Volatile
    var rightFlipperInput: Boolean = false

    @Volatile
    var plungerHeldInput: Boolean = false

    private var surfaceReady = false
    private var textureDirty = true
    private var tableMeshesDirty = true
    private var playfieldTexId = 0

    // Shaders
    private var litProgram: Program? = null
    private var texProgram: Program? = null

    // Reusable static VBO primitives
    private class VboMesh(val vboId: Int, val vertexCount: Int, val strideFloats: Int)
    private class Ramp3DAsset(
        val ramp: RampDef,
        val bedMesh: VboMesh,
        val railsMesh: VboMesh,
        val samples: List<RampSample>
    )

    private var playfieldQuad: VboMesh? = null
    private var boxMesh: VboMesh? = null
    private var cylinderMesh: VboMesh? = null
    private var sphereMesh: VboMesh? = null
    private var discMesh: VboMesh? = null
    private var flipperMesh: VboMesh? = null
    private val rampAssets = mutableListOf<Ramp3DAsset>()

    private var aspect = 9f / 19.5f
    private var projection = Mat4.identity()
    private var view = Mat4.identity()
    private var lastFrameNanos = 0L
    private var animPhase = 0f
    private var camTargetX = 0f
    private var camTargetZ = 0.25f

    // --- Lit 3D object shader (Blinn-Phong + emissive glow + alpha) ---
    private val litVs = """
        attribute vec3 a_Position;
        attribute vec3 a_Normal;
        uniform mat4 u_Model;
        uniform mat4 u_View;
        uniform mat4 u_Projection;
        varying vec3 v_WorldPos;
        varying vec3 v_WorldNormal;

        void main() {
            vec4 worldPos = u_Model * vec4(a_Position, 1.0);
            v_WorldPos = worldPos.xyz;
            v_WorldNormal = mat3(u_Model) * a_Normal;
            gl_Position = u_Projection * u_View * worldPos;
        }
    """.trimIndent()

    private val litFs = """
        #ifdef GL_ES
        precision mediump float;
        #endif
        uniform vec3 u_Color;
        uniform vec3 u_Emissive;
        uniform float u_Alpha;
        uniform float u_Shininess;
        uniform float u_SpecStrength;
        uniform vec3 u_LightDir;
        uniform vec3 u_EyePos;
        varying vec3 v_WorldPos;
        varying vec3 v_WorldNormal;

        void main() {
            vec3 n = normalize(v_WorldNormal);
            vec3 l = normalize(u_LightDir);
            vec3 v = normalize(u_EyePos - v_WorldPos);
            vec3 h = normalize(l + v);
            float diff = max(dot(n, l), 0.0);
            float fill = max(dot(n, normalize(vec3(-0.5, 0.7, 0.5))), 0.0) * 0.25;
            float spec = pow(max(dot(n, h), 0.0), u_Shininess) * u_SpecStrength;
            vec3 lit = u_Color * (0.28 + 0.72 * diff + fill) + vec3(1.0) * spec + u_Emissive;
            gl_FragColor = vec4(clamp(lit, 0.0, 1.0), u_Alpha);
        }
    """.trimIndent()

    // --- Textured playfield surface shader ---
    private val texVs = """
        attribute vec3 a_Position;
        attribute vec2 a_TexCoord;
        uniform mat4 u_MVP;
        varying vec2 v_TexCoord;

        void main() {
            v_TexCoord = a_TexCoord;
            gl_Position = u_MVP * vec4(a_Position, 1.0);
        }
    """.trimIndent()

    private val texFs = """
        #ifdef GL_ES
        precision mediump float;
        #endif
        uniform sampler2D u_Texture;
        varying vec2 v_TexCoord;

        void main() {
            vec4 tex = texture2D(u_Texture, v_TexCoord);
            // Subtle warm arcade glass overhead spotlight
            float dx = v_TexCoord.x - 0.5;
            float dy = v_TexCoord.y - 0.42;
            float glow = max(0.0, 1.0 - (dx * dx * 2.2 + dy * dy * 1.4)) * 0.12;
            gl_FragColor = vec4(clamp(tex.rgb * (0.94 + glow), 0.0, 1.0), 1.0);
        }
    """.trimIndent()

    fun loadTableOnGLThread(table: TableDefinition) {
        engine.resetGame(table)
        textureDirty = true
        tableMeshesDirty = true
        publishSnapshot()
    }

    fun releasePlungerOnGLThread() {
        plungerHeldInput = false
        engine.plungerHeld = false
        engine.releasePlunger()
        publishSnapshot()
    }

    fun togglePauseOnGLThread() {
        engine.togglePause()
        publishSnapshot()
    }

    fun setPausedOnGLThread(paused: Boolean) {
        engine.setPaused(paused)
        publishSnapshot()
    }

    fun resetGameOnGLThread() {
        engine.resetGame(engine.table)
        publishSnapshot()
    }

    fun nudgeOnGLThread(dx: Float, dy: Float, strength: Float) {
        engine.nudge(dx, dy, strength)
    }

    fun setTiltConfigOnGLThread(cfg: TiltConfig) {
        engine.tiltConfig = cfg
        publishSnapshot()
    }

    fun cycleCamera(): CameraPreset {
        val all = CameraPreset.values()
        cameraPreset = all[(cameraPreset.ordinal + 1) % all.size]
        return cameraPreset
    }

    override fun onSurfaceCreated(gl: GL10, config: EGLConfig) {
        surfaceReady = true
        GLES20.glClearColor(0.03f, 0.04f, 0.07f, 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        litProgram = Program(GLShader.compileProgram(litVs, litFs))
        texProgram = Program(GLShader.compileProgram(texVs, texFs))

        playfieldQuad = uploadVbo(buildPlayfieldQuad(), 5)
        boxMesh = uploadVbo(buildUnitBox(), 6)
        cylinderMesh = uploadVbo(buildUnitCylinder(24), 6)
        sphereMesh = uploadVbo(buildUnitSphere(20, 14), 6)
        discMesh = uploadVbo(buildUnitDisc(24), 6)
        flipperMesh = uploadVbo(buildFlipperMesh(), 6)

        textureDirty = true
        tableMeshesDirty = true
        uploadPlayfieldTextureIfNeeded()
        rebuildTableMeshesIfNeeded()
        lastFrameNanos = 0L
    }

    override fun onSurfaceChanged(gl: GL10, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        updateProjection()
    }

    private fun updateProjection() {
        val fovRad = (cameraPreset.fovDeg * PI / 180.0).toFloat()
        projection = Mat4.perspective(fovRad, aspect, 0.4f, 60f)
    }

    override fun onDrawFrame(gl: GL10) {
        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0.016f
        else ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.004f, 0.033f)
        lastFrameNanos = now
        animPhase += dt

        // Sync live touch controls into engine and step physics
        engine.leftFlipperPressed = leftFlipperInput
        engine.rightFlipperPressed = rightFlipperInput
        engine.plungerHeld = plungerHeldInput
        engine.step(dt)

        val events = engine.drainEvents()
        if (events.isNotEmpty()) {
            onEvents(events)
        }
        publishSnapshot()

        uploadPlayfieldTextureIfNeeded()
        rebuildTableMeshesIfNeeded()
        updateProjection()

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // Compute adaptive 3D camera so the full 9:16 table fills the viewport with crisp 3D depth
        val preset = cameraPreset
        val pitchRad = (preset.pitchDeg * PI / 180.0).toFloat()
        val fovRad = (preset.fovDeg * PI / 180.0).toFloat()
        val tanHalfY = tan(fovRad * 0.5f)
        val tanHalfX = (aspect * tanHalfY).coerceAtLeast(0.18f)

        // Distance from bottom edge needed so the 5.4-wide cabinet fits comfortably horizontally
        val requiredFrontDepth = 2.86f / (tanHalfX * 0.96f)
        // Camera looks at center-lower playfield; gentle dynamic ball follow (strictly finite-guarded!)
        val leadBall = engine.balls.firstOrNull { !it.inPlungerLane && it.x.isFinite() && it.y.isFinite() }
            ?: engine.balls.firstOrNull { it.x.isFinite() && it.y.isFinite() }
        val desiredX = if (leadBall != null) wx(leadBall.x) * preset.followStrength * 0.45f else 0f
        val desiredZ = 0.35f + if (leadBall != null) (wz(leadBall.y) * preset.followStrength * 0.38f) else 0f
        val smooth = min(1f, dt * 6f)
        if (!camTargetX.isFinite()) camTargetX = 0f
        if (!camTargetZ.isFinite()) camTargetZ = 0.25f
        camTargetX += (desiredX - camTargetX) * smooth
        camTargetZ += (desiredZ - camTargetZ) * smooth

        val dist = max(requiredFrontDepth + 3.2f * cos(pitchRad), 11.2f)
        val shakeX = if (engine.nudgeShakeX.isFinite()) engine.nudgeShakeX * S * 0.75f else 0f
        val shakeZ = if (engine.nudgeShakeY.isFinite()) engine.nudgeShakeY * S * 0.65f else 0f
        val eyeX = camTargetX * 0.65f + shakeX
        val eyeY = sin(pitchRad) * dist
        val eyeZ = camTargetZ + cos(pitchRad) * dist + shakeZ
        val eye = Vec3(eyeX, eyeY, eyeZ)
        view = Mat4.lookAt(eye, Vec3(camTargetX + shakeX, 0f, camTargetZ + shakeZ), Vec3(0f, 1f, 0f))

        // 1. Textured 3D Playfield Surface (Y = 0)
        drawTexturedPlayfield()

        // 2. Prepare lit 3D shader
        val prog = litProgram ?: return
        prog.use()
        prog.setMat4("u_View", view.copy())
        prog.setMat4("u_Projection", projection.copy())
        prog.setVec3("u_LightDir", 0.32f, 0.88f, 0.36f)
        prog.setVec3("u_EyePos", eye.x, eye.y, eye.z)

        // 3. 3D Wooden/Metallic Cabinet Frame & Extruded Walls
        drawCabinetAndWalls(prog)

        // 4. Playfield multi-level zones (Inclined Planes, Spinning Discs, Sinkholes, VUKs, Captive Balls, Standups, Magnets, Islands, Bash Toy, Moving Targets, Inserts)
        drawSlopeZones3D(prog)
        drawSpinningDiscs3D(prog)
        drawInsertsAndSockets(prog)
        drawSinkholes3D(prog)
        drawVuks3D(prog)
        drawStandupTargets3D(prog)
        drawCaptiveBalls3D(prog)
        drawMagnet3D(prog)
        drawIslands3D(prog)
        drawBashToy3D(prog)
        drawMovingTargets3D(prog)

        // 5. 3D Spinners & Drop Targets
        drawDropTargets(prog)
        drawSpinners(prog)

        // 6. 3D Slingshots, Rubber Posts & Pop Bumpers
        drawSlingshots(prog)
        drawRubberPosts(prog)
        drawPopBumpers(prog)

        // 7. Plunger mechanism
        drawPlunger(prog)

        // 8. 3D Tapered Bat Flippers (per-table custom geometry + single/dual/quad upper flippers)
        drawFlipper3D(prog, engine.table.leftFlipperX, engine.table.leftFlipperY, engine.table.flipperLen, engine.leftFlipperAngle, engine.leftFlipperPressed)
        drawFlipper3D(prog, engine.table.rightFlipperX, engine.table.rightFlipperY, engine.table.flipperLen, engine.rightFlipperAngle, engine.rightFlipperPressed)
        val uFlippers = engine.table.allUpperFlippers
        for (i in uFlippers.indices) {
            val uf = uFlippers[i]
            val pressed = if (uf.isRightSide) engine.rightFlipperPressed else engine.leftFlipperPressed
            val angle = engine.upperFlipperAngles.getOrElse(i) {
                if (uf.isRightSide) PinballEngine.RIGHT_REST_ANGLE else PinballEngine.LEFT_REST_ANGLE
            }
            drawFlipper3D(prog, uf.pivot.x, uf.pivot.y, uf.length, angle, pressed)
        }

        // 9. Elevated 2nd-Floor Upper Decks & 3D Wireform Ramps
        drawUpperDecks3D(prog)
        drawRamps3D(prog)

        // 10. 3D Chrome Pinballs + grounded cast shadows
        drawBalls3D(prog)
    }

    private fun publishSnapshot() {
        val t = engine.table
        onHudSnapshot(
            HudSnapshot(
                tableId = t.id,
                tableName = t.name,
                accentPrimary = t.theme.accentPrimary,
                flipperColor = t.theme.flipperColor,
                flipperActiveColor = t.theme.flipperActiveColor,
                score = engine.score,
                ballsRemaining = engine.ballsRemaining,
                multiplier = engine.multiplier,
                phase = engine.phase,
                launchAvailable = engine.isLaunchAvailable(),
                plungerHeld = engine.plungerHeld,
                plungerCharge = engine.plungerCharge,
                leftPressed = engine.leftFlipperPressed,
                rightPressed = engine.rightFlipperPressed,
                bannerText = engine.bannerText,
                bannerTimer = engine.bannerTimer,
                cameraLabel = cameraPreset.label,
                tiltBobX = if (engine.tiltBobX.isFinite()) engine.tiltBobX else 0f,
                tiltBobY = if (engine.tiltBobY.isFinite()) engine.tiltBobY else 0f,
                tiltWarnings = engine.tiltWarnings,
                tiltMaxWarnings = engine.tiltConfig.effectiveMaxWarnings(),
                tiltEnabled = engine.tiltConfig.enabled,
                tilted = engine.tilted,
                tiltContactFlash = engine.tiltContactFlash
            )
        )
    }

    private fun uploadPlayfieldTextureIfNeeded() {
        if (!surfaceReady || !textureDirty) return
        textureDirty = false
        val bmp = TableArtRenderer.getOrRenderBaseArt(context, engine.table)
        if (playfieldTexId == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            playfieldTexId = ids[0]
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, playfieldTexId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    private fun drawTexturedPlayfield() {
        val prog = texProgram ?: return
        val quad = playfieldQuad ?: return
        prog.use()
        val mvp = projection.times(view)
        prog.setMat4("u_MVP", mvp.copy())

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, playfieldTexId)
        prog.setInt("u_Texture", 0)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quad.vboId)
        val posLoc = GLES20.glGetAttribLocation(prog.handle, "a_Position")
        val uvLoc = GLES20.glGetAttribLocation(prog.handle, "a_TexCoord")
        val strideBytes = quad.strideFloats * 4
        if (posLoc >= 0) {
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, strideBytes, 0)
        }
        if (uvLoc >= 0) {
            GLES20.glEnableVertexAttribArray(uvLoc)
            GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, strideBytes, 3 * 4)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, quad.vertexCount)
        if (posLoc >= 0) GLES20.glDisableVertexAttribArray(posLoc)
        if (uvLoc >= 0) GLES20.glDisableVertexAttribArray(uvLoc)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    private fun drawCabinetAndWalls(prog: Program) {
        val box = boxMesh ?: return
        val t = engine.table.theme

        // Outer solid 3D cabinet box side trims (left, right, top, bottom base)
        val cabH = 0.42f
        val trimW = 0.18f
        drawMesh(prog, box, modelBox(-2.79f, cabH * 0.35f, 0f, trimW, cabH, 9.78f), t.cabinetOuter, 0, 1f, 24f, 0.35f)
        drawMesh(prog, box, modelBox(2.79f, cabH * 0.35f, 0f, trimW, cabH, 9.78f), t.cabinetOuter, 0, 1f, 24f, 0.35f)
        drawMesh(prog, box, modelBox(0f, cabH * 0.35f, -4.89f, 5.76f, cabH, trimW), t.cabinetOuter, 0, 1f, 24f, 0.35f)
        drawMesh(prog, box, modelBox(0f, -0.14f, 0f, 5.74f, 0.26f, 9.76f), 0xFF0A0D16.toInt(), 0, 1f, 8f, 0.1f)

        // Extruded 3D table walls & chrome rails
        for (w in engine.table.walls) {
            val dx = w.b.x - w.a.x
            val dy = w.b.y - w.a.y
            val len = sqrt(dx * dx + dy * dy)
            if (len < 1f) continue
            val midX = (w.a.x + w.b.x) * 0.5f
            val midY = (w.a.y + w.b.y) * 0.5f
            val angle = atan2(dy, dx)

            val wallH = if (w.isOneWayGate) 0.14f else 0.24f
            val wallThick = if (w.isOneWayGate) 0.035f else 0.07f
            val col = when {
                w.isOneWayGate -> 0xFFFFD54F.toInt()
                w.material == SurfaceMaterial.RUBBER_BAND -> t.accentPrimary
                else -> t.railColor
            }
            val model = Mat4.translate(Vec3(wx(midX), wallH * 0.5f, wz(midY)))
                .times(Mat4.rotateY(angle))
                .times(Mat4.scale(len * S, wallH, wallThick))
            drawMesh(prog, box, model, col, if (w.isOneWayGate) 0xFF554400.toInt() else 0, 1f, 48f, 0.65f)
        }
    }

    private fun drawInsertsAndSockets(prog: Program) {
        val cyl = cylinderMesh ?: return
        val disc = discMesh ?: return
        val t = engine.table.theme

        // Multiplier inserts (2X..5X)
        for (i in 0 until 4) {
            val active = engine.multiplier >= i + 2
            val cx = TableCatalog.PLAY_CENTER_X - 66f + i * 44f
            val cy = 592f
            val model = Mat4.translate(Vec3(wx(cx), 0.012f, wz(cy)))
                .times(Mat4.scale(0.16f, 1f, 0.16f))
            drawMesh(
                prog, disc, model,
                if (active) t.accentPrimary else 0xFF1A2230.toInt(),
                if (active) t.accentPrimary else 0,
                if (active) 0.95f else 0.7f, 16f, 0.2f
            )
        }

        // Ball Save pulsing insert
        if (engine.ballSaveTimer > 0f) {
            val blink = if (engine.ballSaveTimer < 2.5f) sin(animPhase * 18f) > 0f else sin(animPhase * 7f) > -0.3f
            if (blink) {
                val model = Mat4.translate(Vec3(wx(TableCatalog.PLAY_CENTER_X), 0.016f, wz(790f)))
                    .times(Mat4.scale(0.20f, 1f, 0.20f))
                drawMesh(prog, disc, model, 0xFF00E676.toInt(), 0xFF00C853.toInt(), 0.95f, 16f, 0.3f)
            }
        }

        // Rollovers
        for (r in engine.table.rollovers) {
            val lit = engine.rolloverLit[r.id] == true
            val model = Mat4.translate(Vec3(wx(r.x), 0.015f, wz(r.y)))
                .times(Mat4.scale(r.radius * S, 1f, r.radius * S))
            drawMesh(
                prog, disc, model,
                if (lit) t.accentPrimary else 0xFF22303C.toInt(),
                if (lit) t.accentPrimary else 0,
                0.95f, 20f, 0.25f
            )
        }

        // Swirling Portals
        for (p in engine.table.portals) {
            val pulse = 1f + 0.10f * sin(animPhase * 6f)
            val mOuter = Mat4.translate(Vec3(wx(p.x), 0.02f, wz(p.y)))
                .times(Mat4.scale(p.radius * S * 1.25f * pulse, 1f, p.radius * S * 1.25f * pulse))
            drawMesh(prog, disc, mOuter, p.color, p.color, 0.78f, 16f, 0.3f)
            val mCore = Mat4.translate(Vec3(wx(p.x), 0.025f, wz(p.y)))
                .times(Mat4.scale(p.radius * S * 0.55f, 1f, p.radius * S * 0.55f))
            drawMesh(prog, disc, mCore, 0xFF05020C.toInt(), 0, 1f, 8f, 0.1f)
        }

        // Bonus Saucers (3D raised rim rings)
        for (s in engine.table.saucers) {
            val mRim = Mat4.translate(Vec3(wx(s.x), 0f, wz(s.y)))
                .times(Mat4.scale(s.radius * S, 0.08f, s.radius * S))
            drawMesh(prog, cyl, mRim, s.color, s.color, 0.9f, 32f, 0.5f)
            val mHole = Mat4.translate(Vec3(wx(s.x), 0.085f, wz(s.y)))
                .times(Mat4.scale(s.radius * S * 0.72f, 1f, s.radius * S * 0.72f))
            drawMesh(prog, disc, mHole, 0xFF070910.toInt(), 0, 1f, 8f, 0.1f)
        }

        // Kickback mechanical plunger assembly + glowing LED insert
        engine.table.kickback?.let { kb ->
            val flash = engine.kickbackFlash
            val armed = engine.kickbackArmed
            val thrust = flash * 0.26f
            // Mechanical chrome plunger rod in outlane
            val rodZ = wz(kb.y + 30f) - thrust
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(wx(kb.x), 0.10f, rodZ))
                    .times(Mat4.rotateX((-PI * 0.5).toFloat()))
                    .times(Mat4.scale(0.055f, 0.30f, 0.055f)),
                if (flash > 0.1f) Color.WHITE else if (armed) 0xFF00E676.toInt() else 0xFF607D8B.toInt(),
                if (armed || flash > 0.1f) 0xFF00C853.toInt() else 0,
                1f, 64f, 0.85f
            )
            if (armed || flash > 0.05f) {
                val m = Mat4.translate(Vec3(wx(kb.x), 0.018f, wz(kb.y)))
                    .times(Mat4.scale(kb.radius * S, 1f, kb.radius * S))
                drawMesh(prog, disc, m, if (flash > 0.1f) Color.WHITE else 0xFF00E676.toInt(), 0xFF00C853.toInt(), 0.94f, 16f, 0.3f)
            }
        }
    }

    private fun drawDropTargets(prog: Program) {
        val box = boxMesh ?: return
        for (dt in engine.table.dropTargets) {
            val dropped = engine.targetDropped[dt.id] == true
            val dx = dt.b.x - dt.a.x
            val dy = dt.b.y - dt.a.y
            val len = sqrt(dx * dx + dy * dy)
            val midX = (dt.a.x + dt.b.x) * 0.5f
            val midY = (dt.a.y + dt.b.y) * 0.5f
            val angle = atan2(dy, dx)
            val h = if (dropped) 0.03f else 0.26f
            val model = Mat4.translate(Vec3(wx(midX), h * 0.5f, wz(midY)))
                .times(Mat4.rotateY(angle))
                .times(Mat4.scale(len * S, h, 0.08f))
            drawMesh(
                prog, box, model,
                if (dropped) 0xFF1A222E.toInt() else dt.color,
                if (dropped) 0 else scaleColor(dt.color, 0.35f),
                1f, 32f, 0.45f
            )
        }
    }

    private fun drawSpinners(prog: Program) {
        val box = boxMesh ?: return
        val cyl = cylinderMesh ?: return
        val t = engine.table.theme
        for (sp in engine.table.spinners) {
            val angle = engine.spinnerAngle[sp.id] ?: 0f
            val halfW = sp.width * 0.5f * S
            val cx = wx(sp.x)
            val cz = wz(sp.y)

            // Left & right support posts
            drawMesh(prog, cyl, Mat4.translate(Vec3(cx - halfW - 0.04f, 0f, cz)).times(Mat4.scale(0.035f, 0.28f, 0.035f)), 0xFFCFD8DC.toInt(), 0, 1f, 64f, 0.8f)
            drawMesh(prog, cyl, Mat4.translate(Vec3(cx + halfW + 0.04f, 0f, cz)).times(Mat4.scale(0.035f, 0.28f, 0.035f)), 0xFFCFD8DC.toInt(), 0, 1f, 64f, 0.8f)

            // Rotating metallic spinner gate suspended on top bar
            val blade = Mat4.translate(Vec3(cx, 0.18f, cz))
                .times(Mat4.rotateX(angle))
                .times(Mat4.scale(sp.width * S, 0.16f, 0.025f))
            drawMesh(prog, box, blade, t.accentPrimary, scaleColor(t.accentPrimary, 0.25f), 1f, 48f, 0.7f)
        }
    }

    private fun drawSlingshots(prog: Program) {
        val box = boxMesh ?: return
        val cyl = cylinderMesh ?: return
        val t = engine.table.theme
        for (s in engine.table.slingshots) {
            val flash = engine.slingshotFlash[s.id] ?: 0f
            val col = if (flash > 0.1f) Color.WHITE else t.slingshotFill
            val em = if (flash > 0.1f) t.slingshotStroke else scaleColor(t.slingshotStroke, 0.18f)

            // 3 extruded walls forming the slingshot triangle + 3 tall metallic corner posts
            val edges = listOf(s.a to s.b, s.b to s.c, s.c to s.a)
            for ((idx, pair) in edges.withIndex()) {
                val (p1, p2) = pair
                val dx = p2.x - p1.x
                val dy = p2.y - p1.y
                val len = sqrt(dx * dx + dy * dy)
                val angle = atan2(dy, dx)
                val isKicker = idx == 2
                val m = Mat4.translate(Vec3(wx((p1.x + p2.x) * 0.5f), 0.12f, wz((p1.y + p2.y) * 0.5f)))
                    .times(Mat4.rotateY(angle))
                    .times(Mat4.scale(len * S, 0.24f, if (isKicker) 0.075f else 0.055f))
                drawMesh(
                    prog, box, m,
                    if (isKicker && flash > 0.1f) Color.WHITE else if (isKicker) t.slingshotStroke else col,
                    if (isKicker) em else 0,
                    1f, 32f, 0.5f
                )
            }
            // Top cap body fill centered inside triangle
            val cx = (s.a.x + s.b.x + s.c.x) / 3f
            val cy = (s.a.y + s.b.y + s.c.y) / 3f
            drawMesh(prog, cyl, Mat4.translate(Vec3(wx(cx), 0.02f, wz(cy))).times(Mat4.scale(0.18f, 0.22f, 0.18f)), col, em, 1f, 24f, 0.35f)

            for (pt in listOf(s.a, s.b, s.c)) {
                drawMesh(
                    prog, cyl,
                    Mat4.translate(Vec3(wx(pt.x), 0f, wz(pt.y))).times(Mat4.scale(0.075f, 0.28f, 0.075f)),
                    0xFFE2E8F0.toInt(), 0, 1f, 64f, 0.85f
                )
            }
        }
    }

    private fun drawRubberPosts(prog: Program) {
        val cyl = cylinderMesh ?: return
        for (p in engine.table.posts) {
            val r = p.radius * S
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(wx(p.x), 0f, wz(p.y))).times(Mat4.scale(r, 0.22f, r)),
                p.color, 0, 1f, 32f, 0.45f
            )
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(wx(p.x), 0.22f, wz(p.y))).times(Mat4.scale(r * 0.55f, 0.06f, r * 0.55f)),
                0xFFE2E8F0.toInt(), 0, 1f, 64f, 0.85f
            )
        }
    }

    private fun drawPopBumpers(prog: Program) {
        val cyl = cylinderMesh ?: return
        val sph = sphereMesh ?: return
        for (b in engine.table.bumpers) {
            val flash = engine.bumperFlash[b.id] ?: 0f
            val r = (b.radius + flash * 4.5f) * S
            val bx = wx(b.x)
            val bz = wz(b.y)

            // Rubber base skirt
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(bx, 0f, bz)).times(Mat4.scale(r, 0.14f, r)),
                0xFFECEFF1.toInt(),
                if (flash > 0.15f) scaleColor(b.color, flash * 0.6f) else 0,
                1f, 24f, 0.4f
            )
            // Illuminated body column
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(bx, 0.14f, bz)).times(Mat4.scale(r * 0.78f, 0.14f, r * 0.78f)),
                if (flash > 0.35f) Color.WHITE else b.color,
                scaleColor(b.color, 0.28f + flash * 0.72f),
                1f, 32f, 0.5f
            )
            // 3D mushroom domed cap
            drawMesh(
                prog, sph,
                Mat4.translate(Vec3(bx, 0.28f, bz)).times(Mat4.scale(r * 0.98f, 0.16f, r * 0.98f)),
                if (flash > 0.35f) Color.WHITE else b.color,
                scaleColor(b.color, 0.22f + flash * 0.78f),
                1f, 48f, 0.75f
            )
        }
    }

    private fun drawPlunger(prog: Program) {
        val cyl = cylinderMesh ?: return
        val x = wx(TableCatalog.PLUNGER_X)
        val topWorldY = TableCatalog.PLUNGER_REST_Y + PinballEngine.BALL_RADIUS + 2f + engine.plungerCharge * 34f
        val botWorldY = 942f
        val shaftLen = (botWorldY - topWorldY).coerceAtLeast(10f) * S

        // Rubber plunger head
        val tipCol = if (engine.isLaunchAvailable()) engine.table.theme.accentPrimary else 0xFF607D8B.toInt()
        drawMesh(
            prog, cyl,
            Mat4.translate(Vec3(x, 0.12f, wz(topWorldY)))
                .times(Mat4.rotateX((-PI * 0.5).toFloat()))
                .times(Mat4.scale(0.11f, 0.09f, 0.11f)),
            tipCol, if (engine.isLaunchAvailable()) scaleColor(tipCol, 0.35f) else 0, 1f, 32f, 0.5f
        )
        // Chrome rod shaft
        drawMesh(
            prog, cyl,
            Mat4.translate(Vec3(x, 0.12f, wz(topWorldY + 9f)))
                .times(Mat4.rotateX((-PI * 0.5).toFloat()))
                .times(Mat4.scale(0.055f, shaftLen, 0.055f)),
            0xFFCFD8DC.toInt(), 0, 1f, 64f, 0.85f
        )
    }

    private fun drawFlipper3D(prog: Program, pivotX: Float, pivotY: Float, length: Float, angle: Float, pressed: Boolean) {
        val mesh = flipperMesh ?: return
        val cyl = cylinderMesh ?: return
        val t = engine.table.theme
        val col = if (pressed) t.flipperActiveColor else t.flipperColor
        val em = if (pressed) scaleColor(t.flipperActiveColor, 0.35f) else 0

        // Outer white rubber sleeve
        val sleeveModel = Mat4.translate(Vec3(wx(pivotX), 0.02f, wz(pivotY)))
            .times(Mat4.rotateY(angle))
            .times(Mat4.scale(length * S, 0.22f, 1f))
        drawMesh(prog, mesh, sleeveModel, 0xFFF1F5F9.toInt(), 0, 1f, 24f, 0.35f)

        // Inner colored bat body rising slightly above the sleeve
        val batModel = Mat4.translate(Vec3(wx(pivotX), 0.06f, wz(pivotY)))
            .times(Mat4.rotateY(angle))
            .times(Mat4.scale(length * S * 0.96f, 0.21f, 0.78f))
        drawMesh(prog, mesh, batModel, col, em, 1f, 48f, 0.65f)

        // Metallic pivot pin cap
        drawMesh(
            prog, cyl,
            Mat4.translate(Vec3(wx(pivotX), 0.24f, wz(pivotY))).times(Mat4.scale(0.065f, 0.06f, 0.065f)),
            0xFFE2E8F0.toInt(), 0, 1f, 64f, 0.9f
        )
    }

    private fun drawSlopeZones3D(prog: Program) {
        val box = boxMesh ?: return
        for (sz in engine.table.slopeZones) {
            val fLen = sqrt(sz.forceX * sz.forceX + sz.forceY * sz.forceY).coerceAtLeast(1f)
            val dx = sz.forceX / fLen
            val dy = sz.forceY / fLen
            val yaw = atan2(dy, dx)
            val w3 = sz.width * S
            val h3 = sz.height * S
            val runLen = max(w3, h3) * 0.82f
            val widthPerp = min(w3, h3) * 0.82f
            val tiltAngle = atan2(sz.peakHeight, runLen)

            // Tilted 3D inclined plane rising smoothly toward the uphill (-X) edge and flush at downhill (+X)
            val rampModel = Mat4.translate(Vec3(wx(sz.x), sz.peakHeight * 0.50f + 0.01f, wz(sz.y)))
                .times(Mat4.rotateY(yaw))
                .times(Mat4.rotateZ(tiltAngle))
                .times(Mat4.scale(runLen, 0.042f, widthPerp))
            drawMesh(prog, box, rampModel, sz.color, scaleColor(sz.color, 0.25f), 0.78f, 32f, 0.55f)

            // Side retaining rails along the inclined wedge
            val sideOff = widthPerp * 0.48f
            for (sign in listOf(-1f, 1f)) {
                val railModel = Mat4.translate(Vec3(wx(sz.x), sz.peakHeight * 0.50f + 0.03f, wz(sz.y)))
                    .times(Mat4.rotateY(yaw))
                    .times(Mat4.rotateZ(tiltAngle))
                    .times(Mat4.translate(Vec3(0f, 0.01f, sign * sideOff)))
                    .times(Mat4.scale(runLen, 0.055f, 0.035f))
                drawMesh(prog, box, railModel, 0xFFE2E8F0.toInt(), scaleColor(sz.color, 0.20f), 0.92f, 64f, 0.8f)
            }

            // Glowing high-end support backwall
            val lipX = wx(sz.x - dx * sz.width * 0.40f)
            val lipZ = wz(sz.y - dy * sz.height * 0.40f)
            val lipModel = Mat4.translate(Vec3(lipX, sz.peakHeight * 0.5f, lipZ))
                .times(Mat4.rotateY(yaw))
                .times(Mat4.scale(0.05f, sz.peakHeight, widthPerp))
            drawMesh(prog, box, lipModel, sz.color, scaleColor(sz.color, 0.45f), 0.90f, 48f, 0.6f)
        }
    }

    private fun drawSinkholes3D(prog: Program) {
        val cyl = cylinderMesh ?: return
        val disc = discMesh ?: return
        val box = boxMesh ?: return
        for (h in engine.table.sinkholes) {
            val r = h.radius * S
            // Raised glowing collar around dark recessed pit
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(wx(h.x), 0f, wz(h.y))).times(Mat4.scale(r * 1.12f, 0.07f, r * 1.12f)),
                h.color, scaleColor(h.color, 0.65f), 0.95f, 32f, 0.55f
            )
            // Deep pitch-black hole interior
            drawMesh(
                prog, disc,
                Mat4.translate(Vec3(wx(h.x), 0.075f, wz(h.y))).times(Mat4.scale(r * 0.86f, 1f, r * 0.86f)),
                0xFF020306.toInt(), 0, 1f, 4f, 0f
            )
            // Linked subterranean exit hole + glowing subway conduit strip
            val hasTunnel = kotlin.math.abs(h.exitX - h.x) > 4f || kotlin.math.abs(h.exitY - h.y) > 4f
            if (hasTunnel) {
                drawMesh(
                    prog, cyl,
                    Mat4.translate(Vec3(wx(h.exitX), 0f, wz(h.exitY))).times(Mat4.scale(r * 0.90f, 0.05f, r * 0.90f)),
                    h.color, scaleColor(h.color, 0.40f), 0.85f, 24f, 0.4f
                )
                drawMesh(
                    prog, disc,
                    Mat4.translate(Vec3(wx(h.exitX), 0.054f, wz(h.exitY))).times(Mat4.scale(r * 0.65f, 1f, r * 0.65f)),
                    0xFF04060A.toInt(), 0, 1f, 4f, 0f
                )
                val dx = h.exitX - h.x
                val dy = h.exitY - h.y
                val len = sqrt(dx * dx + dy * dy)
                val angle = atan2(dy, dx)
                val tunnel = Mat4.translate(Vec3(wx((h.x + h.exitX) * 0.5f), 0.014f, wz((h.y + h.exitY) * 0.5f)))
                    .times(Mat4.rotateY(angle))
                    .times(Mat4.scale(len * S, 0.012f, 0.045f))
                drawMesh(prog, box, tunnel, h.color, scaleColor(h.color, 0.45f), 0.45f, 16f, 0.2f)
            }
        }
    }

    private fun drawVuks3D(prog: Program) {
        val cyl = cylinderMesh ?: return
        val disc = discMesh ?: return
        for (vuk in engine.table.vuks) {
            val flash = engine.vukFlash[vuk.id] ?: 0f
            val r = vuk.radius * S
            // Tall metallic VUK chimney collar
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(wx(vuk.x), 0f, wz(vuk.y))).times(Mat4.scale(r * 1.15f, 0.14f + flash * 0.04f, r * 1.15f)),
                if (flash > 0.3f) Color.WHITE else 0xFFCBD5E1.toInt(),
                scaleColor(vuk.color, 0.35f + flash * 0.65f),
                0.96f, 64f, 0.85f
            )
            // Glowing vertical kicker ring & dark pit center
            drawMesh(
                prog, disc,
                Mat4.translate(Vec3(wx(vuk.x), 0.145f + flash * 0.04f, wz(vuk.y))).times(Mat4.scale(r * 0.82f, 1f, r * 0.82f)),
                if (flash > 0.4f) Color.YELLOW else 0xFF04070E.toInt(),
                if (flash > 0.2f) vuk.color else 0,
                1f, 16f, 0.2f
            )
        }
    }

    private fun drawStandupTargets3D(prog: Program) {
        val box = boxMesh ?: return
        for (st in engine.table.standupTargets) {
            val flash = engine.standupFlash[st.id] ?: 0f
            val dx = st.b.x - st.a.x
            val dy = st.b.y - st.a.y
            val len = sqrt(dx * dx + dy * dy)
            val angle = atan2(dy, dx)
            val m = Mat4.translate(Vec3(wx((st.a.x + st.b.x) * 0.5f), 0.14f, wz((st.a.y + st.b.y) * 0.5f)))
                .times(Mat4.rotateY(angle))
                .times(Mat4.scale(len * S, 0.28f, 0.085f))
            drawMesh(
                prog, box, m,
                if (flash > 0.2f) Color.WHITE else st.color,
                scaleColor(st.color, 0.35f + flash * 0.65f),
                1f, 48f, 0.65f
            )
        }
    }

    private fun drawCaptiveBalls3D(prog: Program) {
        val box = boxMesh ?: return
        val sph = sphereMesh ?: return
        val cyl = cylinderMesh ?: return
        val r = PinballEngine.BALL_RADIUS * S * 1.10f

        for (cb in engine.captiveStates) {
            val p0 = cb.def.restPos
            val p1 = cb.def.targetPos
            val dx = p1.x - p0.x
            val dy = p1.y - p0.y
            val len = sqrt(dx * dx + dy * dy)
            val angle = atan2(dy, dx)
            val nx = -cb.axis.y
            val ny = cb.axis.x
            val railOff = (PinballEngine.BALL_RADIUS + 4.5f) * S
            val midX = wx((p0.x + p1.x) * 0.5f)
            val midZ = wz((p0.y + p1.y) * 0.5f)

            // Twin extruded 3D chrome guide rails flanking the captive corridor
            for (side in listOf(-1f, 1f)) {
                val m = Mat4.translate(Vec3(midX + nx * railOff * side, 0.10f, midZ + ny * railOff * side))
                    .times(Mat4.rotateY(angle))
                    .times(Mat4.scale(len * S, 0.18f, 0.04f))
                drawMesh(prog, box, m, 0xFFE2E8F0.toInt(), 0, 1f, 64f, 0.9f)
                // Mouth steel stop pins
                drawMesh(
                    prog, cyl,
                    Mat4.translate(Vec3(wx(p0.x) + nx * railOff * side, 0f, wz(p0.y) + ny * railOff * side)).times(Mat4.scale(0.045f, 0.22f, 0.045f)),
                    0xFFCFD8DC.toInt(), 0, 1f, 64f, 0.85f
                )
            }

            // Illuminated end standup target block at targetPos
            val tModel = Mat4.translate(Vec3(wx(p1.x), 0.15f, wz(p1.y)))
                .times(Mat4.rotateY(angle + (PI * 0.5).toFloat()))
                .times(Mat4.scale(railOff * 2.1f, 0.30f, 0.085f))
            drawMesh(
                prog, box, tModel,
                if (cb.targetFlash > 0.2f) Color.WHITE else cb.def.color,
                scaleColor(cb.def.color, 0.35f + cb.targetFlash * 0.65f),
                1f, 48f, 0.7f
            )

            // Real rolling 3D captive metallic sphere
            val ballModel = Mat4.translate(Vec3(wx(cb.x), r, wz(cb.y))).times(Mat4.scale(r))
            drawMesh(prog, sph, ballModel, cb.def.color, scaleColor(cb.def.color, 0.22f), 1f, 96f, 1.0f)
        }
    }

    private fun drawSpinningDiscs3D(prog: Program) {
        val cyl = cylinderMesh ?: return
        val box = boxMesh ?: return
        for (d in engine.table.spinningDiscs) {
            val angle = engine.discAngles[d.id] ?: 0f
            val r = d.radius * S
            val cx = wx(d.x)
            val cz = wz(d.y)

            // Recessed chrome outer collar ring
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(cx, 0f, cz)).times(Mat4.scale(r * 1.05f, 0.020f, r * 1.05f)),
                0xFFE2E8F0.toInt(), 0, 1f, 64f, 0.85f
            )
            // Colored motorized turntable body
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(cx, 0.014f, cz)).times(Mat4.scale(r * 0.96f, 0.022f, r * 0.96f)),
                d.color, scaleColor(d.color, 0.25f), 0.96f, 40f, 0.6f
            )
            // Rotating cross-blades so the spin velocity is unmistakable in 3D
            for (k in 0 until 2) {
                val bar = Mat4.translate(Vec3(cx, 0.036f, cz))
                    .times(Mat4.rotateY(angle + (k * PI * 0.5).toFloat()))
                    .times(Mat4.scale(r * 1.82f, 0.014f, 0.055f))
                drawMesh(prog, box, bar, 0xFFF8FAFC.toInt(), scaleColor(d.color, 0.35f), 0.95f, 64f, 0.85f)
            }
            // Central brushed steel spindle hub
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(cx, 0.022f, cz)).times(Mat4.scale(0.095f, 0.055f, 0.095f)),
                0xFFE2E8F0.toInt(), 0, 1f, 80f, 0.95f
            )
        }
    }

    private fun drawMovingTargets3D(prog: Program) {
        val box = boxMesh ?: return
        val cyl = cylinderMesh ?: return
        for (mt in engine.movingTargetStates) {
            val def = mt.def
            val flash = mt.flash
            val dx = def.pointB.x - def.pointA.x
            val dy = def.pointB.y - def.pointA.y
            val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val angle = atan2(dy, dx)

            // Recessed chrome slide track rail between pointA and pointB
            val rail = Mat4.translate(Vec3(wx((def.pointA.x + def.pointB.x) * 0.5f), 0.024f, wz((def.pointA.y + def.pointB.y) * 0.5f)))
                .times(Mat4.rotateY(angle))
                .times(Mat4.scale(len * S, 0.042f, 0.075f))
            drawMesh(prog, box, rail, 0xFF94A3B8.toInt(), scaleColor(def.color, 0.18f), 1f, 64f, 0.85f)

            // End-stop metallic bumper posts
            for (pt in listOf(def.pointA, def.pointB)) {
                drawMesh(
                    prog, cyl,
                    Mat4.translate(Vec3(wx(pt.x), 0f, wz(pt.y))).times(Mat4.scale(0.055f, 0.16f, 0.055f)),
                    0xFFE2E8F0.toInt(), 0, 1f, 64f, 0.9f
                )
            }

            // Sliding 3D armored guardian block at live (mt.x, mt.y)
            val w3 = def.width * S
            val d3 = def.height * S
            val h3 = 0.28f + flash * 0.04f
            val bodyCol = if (flash > 0.2f) Color.WHITE else def.color
            val em = if (flash > 0.2f) Color.YELLOW else scaleColor(def.color, 0.35f)
            drawMesh(prog, box, modelBox(wx(mt.x), h3 * 0.5f + 0.02f, wz(mt.y), w3, h3, d3), bodyCol, em, 1f, 56f, 0.8f)

            // Top metallic visor strip
            drawMesh(
                prog, box,
                modelBox(wx(mt.x), h3 + 0.03f, wz(mt.y), w3 * 0.72f, 0.035f, d3 * 0.52f),
                0xFFF8FAFC.toInt(), scaleColor(def.color, 0.55f), 1f, 64f, 0.9f
            )
        }
    }

    private fun drawUpperDecks3D(prog: Program) {
        val box = boxMesh ?: return
        val cyl = cylinderMesh ?: return
        for (deck in engine.table.upperDecks) {
            val w3 = deck.width * S
            val d3 = deck.height * S
            val elev = deck.elevation
            val cx = wx(deck.x)
            val cz = wz(deck.y)

            // 4 corner chrome support pillars rising from playfield up to balcony slab
            val px = w3 * 0.44f
            val pz = d3 * 0.44f
            for (sx in listOf(-1f, 1f)) {
                for (sz in listOf(-1f, 1f)) {
                    drawMesh(
                        prog, cyl,
                        Mat4.translate(Vec3(cx + sx * px, 0f, cz + sz * pz)).times(Mat4.scale(0.035f, elev, 0.035f)),
                        0xFFE2E8F0.toInt(), 0, 0.95f, 64f, 0.9f
                    )
                }
            }

            // Perimeter luminous rail frame around upper deck
            val railH = 0.038f
            val railT = 0.036f
            drawMesh(prog, box, modelBox(cx, elev + 0.015f, cz - d3 * 0.5f, w3, railH, railT), deck.color, scaleColor(deck.color, 0.45f), 0.92f, 48f, 0.7f)
            drawMesh(prog, box, modelBox(cx, elev + 0.015f, cz + d3 * 0.5f, w3, railH, railT), deck.color, scaleColor(deck.color, 0.45f), 0.92f, 48f, 0.7f)
            drawMesh(prog, box, modelBox(cx - w3 * 0.5f, elev + 0.015f, cz, railT, railH, d3), deck.color, scaleColor(deck.color, 0.45f), 0.92f, 48f, 0.7f)
            drawMesh(prog, box, modelBox(cx + w3 * 0.5f, elev + 0.015f, cz, railT, railH, d3), deck.color, scaleColor(deck.color, 0.45f), 0.92f, 48f, 0.7f)

            // Translucent tinted plexiglass balcony slab (lets objects underneath shine through!)
            drawMesh(
                prog, box,
                modelBox(cx, elev, cz, w3, 0.022f, d3),
                deck.color, scaleColor(deck.color, 0.22f),
                0.30f, 64f, 0.85f
            )
        }
    }

    private fun drawMagnet3D(prog: Program) {
        val mag = engine.table.magnet ?: return
        val cyl = cylinderMesh ?: return
        val pulse = 0.88f + 0.12f * sin(animPhase * 6f)
        val r = mag.radius * S * pulse
        drawMesh(
            prog, cyl,
            Mat4.translate(Vec3(wx(mag.x), 0.005f, wz(mag.y))).times(Mat4.scale(r, 0.025f, r)),
            mag.color, scaleColor(mag.color, 0.55f), 0.40f, 32f, 0.6f
        )
        drawMesh(
            prog, cyl,
            Mat4.translate(Vec3(wx(mag.x), 0.015f, wz(mag.y))).times(Mat4.scale(r * 0.45f, 0.035f, r * 0.45f)),
            0xFFFFFFFF.toInt(), scaleColor(mag.color, 0.75f), 0.65f, 48f, 0.8f
        )
    }

    private fun drawIslands3D(prog: Program) {
        val box = boxMesh ?: return
        val cyl = cylinderMesh ?: return
        for (isl in engine.table.islands) {
            val pts = isl.points
            if (pts.size < 3) continue
            var sumX = 0f
            var sumY = 0f
            for (i in pts.indices) {
                val p0 = pts[i]
                val p1 = pts[(i + 1) % pts.size]
                sumX += p0.x
                sumY += p0.y
                val dx = p1.x - p0.x
                val dy = p1.y - p0.y
                val len = sqrt(dx * dx + dy * dy)
                if (len < 1f) continue
                val angle = atan2(dy, dx)
                val wall = Mat4.translate(Vec3(wx((p0.x + p1.x) * 0.5f), 0.13f, wz((p0.y + p1.y) * 0.5f)))
                    .times(Mat4.rotateY(angle))
                    .times(Mat4.scale(len * S, 0.26f, 0.06f))
                drawMesh(prog, box, wall, isl.strokeColor, scaleColor(isl.strokeColor, 0.20f), 1f, 40f, 0.6f)
                // Corner bolt post
                drawMesh(
                    prog, cyl,
                    Mat4.translate(Vec3(wx(p0.x), 0f, wz(p0.y))).times(Mat4.scale(0.055f, 0.29f, 0.055f)),
                    0xFFE2E8F0.toInt(), 0, 1f, 64f, 0.85f
                )
            }
            // Central raised cap
            val cx = sumX / pts.size
            val cy = sumY / pts.size
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(wx(cx), 0.04f, wz(cy))).times(Mat4.scale(0.18f, 0.21f, 0.18f)),
                isl.fillColor, scaleColor(isl.strokeColor, 0.15f), 0.96f, 24f, 0.4f
            )
        }
    }

    private fun drawBashToy3D(prog: Program) {
        val bt = engine.table.bashToy ?: return
        val box = boxMesh ?: return
        val cyl = cylinderMesh ?: return
        val flash = engine.bashToyFlash
        val w3 = bt.width * S
        val d3 = bt.height * S
        val h3 = 0.34f + flash * 0.05f
        val bodyCol = if (flash > 0.25f) Color.WHITE else bt.color
        val em = if (flash > 0.25f) bt.color else scaleColor(bt.color, 0.30f)

        // Heavy 3D armored Bash Toy monolith
        drawMesh(prog, box, modelBox(wx(bt.x), h3 * 0.5f, wz(bt.y), w3, h3, d3), bodyCol, em, 1f, 48f, 0.7f)

        // Hit-progress glowing beacon cylinders on top
        val n = bt.hitsToDestroy.coerceAtLeast(1)
        val step = (w3 * 0.65f) / max(1, n - 1).coerceAtLeast(1)
        val startX = wx(bt.x) - if (n > 1) w3 * 0.325f else 0f
        for (i in 0 until n) {
            val lit = i < engine.bashToyHits
            val px = if (n == 1) wx(bt.x) else startX + i * step
            drawMesh(
                prog, cyl,
                Mat4.translate(Vec3(px, h3, wz(bt.y))).times(Mat4.scale(0.05f, 0.09f, 0.05f)),
                if (lit) Color.YELLOW else 0xFF263238.toInt(),
                if (lit) 0xFFFFD600.toInt() else 0,
                1f, 32f, 0.5f
            )
        }
    }

    private fun rebuildTableMeshesIfNeeded() {
        if (!surfaceReady || !tableMeshesDirty) return
        tableMeshesDirty = false

        // Release previous table ramp VBOs cleanly
        if (rampAssets.isNotEmpty()) {
            val ids = IntArray(rampAssets.size * 2)
            for (i in rampAssets.indices) {
                ids[i * 2] = rampAssets[i].bedMesh.vboId
                ids[i * 2 + 1] = rampAssets[i].railsMesh.vboId
            }
            GLES20.glDeleteBuffers(ids.size, ids, 0)
            rampAssets.clear()
        }

        // Build seamless continuous Catmull-Rom 3D meshes sorted low-to-high for clean transparency
        for (ramp in engine.table.ramps.sortedBy { it.peakElevation }) {
            val samples = RampSpline.sample(ramp)
            if (samples.size < 2) continue
            val bedVerts = buildContinuousRampBed(samples, halfW = 0.135f, thickness = 0.026f)
            val railVerts = buildContinuousRampRails(samples, halfW = 0.135f, railLift = 0.055f, railR = 0.020f)
            rampAssets.add(
                Ramp3DAsset(
                    ramp = ramp,
                    bedMesh = uploadVbo(bedVerts, 6),
                    railsMesh = uploadVbo(railVerts, 6),
                    samples = samples
                )
            )
        }
    }

    private fun drawRamps3D(prog: Program) {
        val cyl = cylinderMesh ?: return
        val identity = Mat4.identity()

        for (asset in rampAssets) {
            val ramp = asset.ramp
            // 1. Vertical chrome support pillars reaching cleanly from playfield to ramp underside
            for (i in 5 until asset.samples.size - 4 step 7) {
                val s = asset.samples[i]
                if (s.elevation < 0.10f) continue
                val h = (s.elevation - 0.015f).coerceAtLeast(0.05f)
                drawMesh(
                    prog, cyl,
                    Mat4.translate(Vec3(wx(s.x), 0f, wz(s.y))).times(Mat4.scale(0.028f, h, 0.028f)),
                    0xFF94A3B8.toInt(), 0, 0.92f, 64f, 0.8f
                )
            }

            // 2. Seamless continuous tinted acrylic ramp trough (zero cuts, zero steps!)
            drawMesh(
                prog, asset.bedMesh, identity,
                ramp.color, scaleColor(ramp.color, 0.28f),
                0.52f, 40f, 0.65f
            )

            // 3. Seamless continuous twin stainless-steel wireform side rails & cross-ties
            drawMesh(
                prog, asset.railsMesh, identity,
                0xFFE2E8F0.toInt(), scaleColor(ramp.color, 0.22f),
                0.98f, 80f, 0.95f
            )
        }
    }

    /**
     * Generates a single watertight, continuous 3D extruded ribbon mesh along [samples]
     * with shared mitered cross-section vertices between consecutive samples (ZERO gaps or steps).
     */
    private fun buildContinuousRampBed(samples: List<RampSample>, halfW: Float, thickness: Float): FloatArray {
        val out = ArrayList<Float>(samples.size * 24 * 6)
        fun pushQuad(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3) {
            val n = (p1 - p0).cross(p2 - p0).normalized()
            for (p in arrayOf(p0, p1, p2, p0, p2, p3)) {
                out.add(p.x); out.add(p.y); out.add(p.z)
                out.add(n.x); out.add(n.y); out.add(n.z)
            }
        }
        val n = samples.size
        val tl = Array(n) { Vec3(0f, 0f, 0f) }
        val tr = Array(n) { Vec3(0f, 0f, 0f) }
        val bl = Array(n) { Vec3(0f, 0f, 0f) }
        val br = Array(n) { Vec3(0f, 0f, 0f) }
        for (i in 0 until n) {
            val s = samples[i]
            val cx = wx(s.x)
            val cy = s.elevation + 0.015f
            val cz = wz(s.y)
            val nx = -s.ty
            val nz = s.tx
            tl[i] = Vec3(cx + nx * halfW, cy, cz + nz * halfW)
            tr[i] = Vec3(cx - nx * halfW, cy, cz - nz * halfW)
            bl[i] = Vec3(cx + nx * halfW, (cy - thickness).coerceAtLeast(0.002f), cz + nz * halfW)
            br[i] = Vec3(cx - nx * halfW, (cy - thickness).coerceAtLeast(0.002f), cz - nz * halfW)
        }
        for (i in 0 until n - 1) {
            // Top glossy surface
            pushQuad(tl[i], tl[i + 1], tr[i + 1], tr[i])
            // Left outer skirt
            pushQuad(bl[i], bl[i + 1], tl[i + 1], tl[i])
            // Right outer skirt
            pushQuad(tr[i], tr[i + 1], br[i + 1], br[i])
            // Underside
            pushQuad(br[i], br[i + 1], bl[i + 1], bl[i])
        }
        return out.toFloatArray()
    }

    /**
     * Generates seamless continuous left & right 3D chrome wireform side rails (4-sided tubes)
     * plus periodic transverse steel cross-ties underneath the ramp bed.
     */
    private fun buildContinuousRampRails(samples: List<RampSample>, halfW: Float, railLift: Float, railR: Float): FloatArray {
        val out = ArrayList<Float>(samples.size * 48 * 6)
        fun pushQuad(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3) {
            val n = (p1 - p0).cross(p2 - p0).normalized()
            for (p in arrayOf(p0, p1, p2, p0, p2, p3)) {
                out.add(p.x); out.add(p.y); out.add(p.z)
                out.add(n.x); out.add(n.y); out.add(n.z)
            }
        }
        val n = samples.size
        for (side in listOf(-1f, 1f)) {
            val top = Array(n) { Vec3(0f, 0f, 0f) }
            val bot = Array(n) { Vec3(0f, 0f, 0f) }
            val outV = Array(n) { Vec3(0f, 0f, 0f) }
            val inV = Array(n) { Vec3(0f, 0f, 0f) }
            for (i in 0 until n) {
                val s = samples[i]
                val nx = -s.ty
                val nz = s.tx
                val cx = wx(s.x) + nx * (halfW * side)
                val cy = s.elevation + 0.015f + railLift
                val cz = wz(s.y) + nz * (halfW * side)
                top[i] = Vec3(cx, cy + railR, cz)
                bot[i] = Vec3(cx, cy - railR, cz)
                outV[i] = Vec3(cx + nx * railR * side, cy, cz + nz * railR * side)
                inV[i] = Vec3(cx - nx * railR * side, cy, cz - nz * railR * side)
            }
            for (i in 0 until n - 1) {
                pushQuad(top[i], top[i + 1], outV[i + 1], outV[i])
                pushQuad(outV[i], outV[i + 1], bot[i + 1], bot[i])
                pushQuad(bot[i], bot[i + 1], inV[i + 1], inV[i])
                pushQuad(inV[i], inV[i + 1], top[i + 1], top[i])
            }
        }
        // Transverse metallic cross-ties every 6 samples
        for (i in 2 until n - 2 step 6) {
            val s = samples[i]
            val nx = -s.ty
            val nz = s.tx
            val cx = wx(s.x)
            val cy = s.elevation + 0.008f
            val cz = wz(s.y)
            val dx = s.tx * 0.016f
            val dz = s.ty * 0.016f
            val l0 = Vec3(cx + nx * halfW - dx, cy, cz + nz * halfW - dz)
            val l1 = Vec3(cx + nx * halfW + dx, cy, cz + nz * halfW + dz)
            val r1 = Vec3(cx - nx * halfW + dx, cy, cz - nz * halfW + dz)
            val r0 = Vec3(cx - nx * halfW - dx, cy, cz - nz * halfW - dz)
            pushQuad(l0, l1, r1, r0)
        }
        return out.toFloatArray()
    }

    private fun drawBalls3D(prog: Program) {
        val sph = sphereMesh ?: return
        val disc = discMesh ?: return
        val r = PinballEngine.BALL_RADIUS * S * 1.12f

        for (ball in engine.balls) {
            if (ball.elevation < -0.22f) continue // Traveling deep underground inside a tunnel
            val bx = wx(ball.x)
            val bz = wz(ball.y)
            val elev = r + ball.elevation

            // Soft dark shadow projected directly onto playfield
            if (ball.elevation >= -0.04f) {
                val shadowScale = r * (1.05f + ball.elevation * 0.45f)
                val shadowAlpha = (0.55f - ball.elevation * 0.35f).coerceIn(0.22f, 0.55f)
                val shModel = Mat4.translate(Vec3(bx + 0.04f + ball.elevation * 0.18f, 0.014f, bz + 0.05f + ball.elevation * 0.18f))
                    .times(Mat4.scale(shadowScale, 1f, shadowScale))
                drawMesh(prog, disc, shModel, 0xFF000000.toInt(), 0, shadowAlpha, 4f, 0f)
            }

            // Polished steel pinball sphere
            val ballModel = Mat4.translate(Vec3(bx, elev, bz)).times(Mat4.scale(r))
            drawMesh(prog, sph, ballModel, 0xFFD8E4F0.toInt(), 0xFF1A222E.toInt(), 1f, 96f, 1.0f)
        }
    }

    private fun drawMesh(
        prog: Program,
        mesh: VboMesh,
        model: Mat4,
        colorInt: Int,
        emissiveInt: Int,
        alpha: Float,
        shininess: Float,
        specStrength: Float
    ) {
        prog.setMat4("u_Model", model.copy())
        prog.setVec3(
            "u_Color",
            Color.red(colorInt) / 255f,
            Color.green(colorInt) / 255f,
            Color.blue(colorInt) / 255f
        )
        prog.setVec3(
            "u_Emissive",
            Color.red(emissiveInt) / 255f,
            Color.green(emissiveInt) / 255f,
            Color.blue(emissiveInt) / 255f
        )
        prog.setFloat("u_Alpha", alpha)
        prog.setFloat("u_Shininess", shininess)
        prog.setFloat("u_SpecStrength", specStrength)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, mesh.vboId)
        val posLoc = GLES20.glGetAttribLocation(prog.handle, "a_Position")
        val nrmLoc = GLES20.glGetAttribLocation(prog.handle, "a_Normal")
        val strideBytes = mesh.strideFloats * 4
        if (posLoc >= 0) {
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, strideBytes, 0)
        }
        if (nrmLoc >= 0) {
            GLES20.glEnableVertexAttribArray(nrmLoc)
            GLES20.glVertexAttribPointer(nrmLoc, 3, GLES20.GL_FLOAT, false, strideBytes, 3 * 4)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.vertexCount)
        if (posLoc >= 0) GLES20.glDisableVertexAttribArray(posLoc)
        if (nrmLoc >= 0) GLES20.glDisableVertexAttribArray(nrmLoc)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private fun wx(worldX: Float): Float = (worldX - HALF_W) * S
    private fun wz(worldY: Float): Float = (worldY - HALF_H) * S

    private fun modelBox(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float): Mat4 =
        Mat4.translate(Vec3(cx, cy, cz)).times(Mat4.scale(sx, sy, sz))

    private fun scaleColor(c: Int, factor: Float): Int {
        val f = factor.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(c) * f).toInt(),
            (Color.green(c) * f).toInt(),
            (Color.blue(c) * f).toInt()
        )
    }

    // =========================================================================
    // PROCEDURAL 3D MESH BUILDERS (Uploaded once to VBOs)
    // =========================================================================
    private fun uploadVbo(data: FloatArray, strideFloats: Int): VboMesh {
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(data)
        buf.position(0)
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * 4, buf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return VboMesh(ids[0], data.size / strideFloats, strideFloats)
    }

    private fun buildPlayfieldQuad(): FloatArray {
        val hw = HALF_W * S // 2.7
        val hh = HALF_H * S // 4.8
        return floatArrayOf(
            // x, y, z, u, v
            -hw, 0f, -hh, 0f, 0f,
            -hw, 0f, hh, 0f, 1f,
            hw, 0f, hh, 1f, 1f,
            -hw, 0f, -hh, 0f, 0f,
            hw, 0f, hh, 1f, 1f,
            hw, 0f, -hh, 1f, 0f
        )
    }

    private fun buildUnitBox(): FloatArray {
        val out = ArrayList<Float>(36 * 6)
        fun face(p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray, n: FloatArray) {
            for (p in arrayOf(p0, p1, p2, p0, p2, p3)) {
                out.add(p[0]); out.add(p[1]); out.add(p[2])
                out.add(n[0]); out.add(n[1]); out.add(n[2])
            }
        }
        val h = 0.5f
        // +Y top
        face(floatArrayOf(-h, h, -h), floatArrayOf(-h, h, h), floatArrayOf(h, h, h), floatArrayOf(h, h, -h), floatArrayOf(0f, 1f, 0f))
        // -Y bottom
        face(floatArrayOf(-h, -h, h), floatArrayOf(-h, -h, -h), floatArrayOf(h, -h, -h), floatArrayOf(h, -h, h), floatArrayOf(0f, -1f, 0f))
        // +Z front
        face(floatArrayOf(-h, h, h), floatArrayOf(-h, -h, h), floatArrayOf(h, -h, h), floatArrayOf(h, h, h), floatArrayOf(0f, 0f, 1f))
        // -Z back
        face(floatArrayOf(h, h, -h), floatArrayOf(h, -h, -h), floatArrayOf(-h, -h, -h), floatArrayOf(-h, h, -h), floatArrayOf(0f, 0f, -1f))
        // +X right
        face(floatArrayOf(h, h, h), floatArrayOf(h, -h, h), floatArrayOf(h, -h, -h), floatArrayOf(h, h, -h), floatArrayOf(1f, 0f, 0f))
        // -X left
        face(floatArrayOf(-h, h, -h), floatArrayOf(-h, -h, -h), floatArrayOf(-h, -h, h), floatArrayOf(-h, h, h), floatArrayOf(-1f, 0f, 0f))
        return out.toFloatArray()
    }

    private fun buildUnitCylinder(segs: Int): FloatArray {
        val out = ArrayList<Float>(segs * 12 * 6)
        fun addV(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) {
            out.add(x); out.add(y); out.add(z); out.add(nx); out.add(ny); out.add(nz)
        }
        for (i in 0 until segs) {
            val a0 = (2.0 * PI * i / segs).toFloat()
            val a1 = (2.0 * PI * (i + 1) / segs).toFloat()
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            // Side quad
            addV(c0, 1f, s0, c0, 0f, s0)
            addV(c0, 0f, s0, c0, 0f, s0)
            addV(c1, 0f, s1, c1, 0f, s1)
            addV(c0, 1f, s0, c0, 0f, s0)
            addV(c1, 0f, s1, c1, 0f, s1)
            addV(c1, 1f, s1, c1, 0f, s1)
            // Top cap
            addV(0f, 1f, 0f, 0f, 1f, 0f)
            addV(c0, 1f, s0, 0f, 1f, 0f)
            addV(c1, 1f, s1, 0f, 1f, 0f)
        }
        return out.toFloatArray()
    }

    private fun buildUnitDisc(segs: Int): FloatArray {
        val out = ArrayList<Float>(segs * 3 * 6)
        fun addV(x: Float, y: Float, z: Float) {
            out.add(x); out.add(y); out.add(z); out.add(0f); out.add(1f); out.add(0f)
        }
        for (i in 0 until segs) {
            val a0 = (2.0 * PI * i / segs).toFloat()
            val a1 = (2.0 * PI * (i + 1) / segs).toFloat()
            addV(0f, 0f, 0f)
            addV(cos(a0), 0f, sin(a0))
            addV(cos(a1), 0f, sin(a1))
        }
        return out.toFloatArray()
    }

    private fun buildUnitSphere(slices: Int, stacks: Int): FloatArray {
        val out = ArrayList<Float>(slices * stacks * 6 * 6)
        fun addV(x: Float, y: Float, z: Float) {
            out.add(x); out.add(y); out.add(z); out.add(x); out.add(y); out.add(z)
        }
        for (i in 0 until stacks) {
            val p0 = (PI * i / stacks).toFloat()
            val p1 = (PI * (i + 1) / stacks).toFloat()
            for (j in 0 until slices) {
                val t0 = (2.0 * PI * j / slices).toFloat()
                val t1 = (2.0 * PI * (j + 1) / slices).toFloat()
                val ax = sin(p0) * cos(t0); val ay = cos(p0); val az = sin(p0) * sin(t0)
                val bx = sin(p0) * cos(t1); val by = cos(p0); val bz = sin(p0) * sin(t1)
                val cx = sin(p1) * cos(t0); val cy = cos(p1); val cz = sin(p1) * sin(t0)
                val dx = sin(p1) * cos(t1); val dy = cos(p1); val dz = sin(p1) * sin(t1)
                addV(ax, ay, az); addV(cx, cy, cz); addV(bx, by, bz)
                addV(bx, by, bz); addV(cx, cy, cz); addV(dx, dy, dz)
            }
        }
        return out.toFloatArray()
    }

    /**
     * Tapered 3D pinball bat mesh: pivot at (0, 0, 0), extends to x = 1.0, height y in [0, 1].
     * Wider at pivot (z = ±0.12) and tapered at tip (z = ±0.068).
     */
    private fun buildFlipperMesh(): FloatArray {
        val out = ArrayList<Float>()
        val pts = ArrayList<Pair<Float, Float>>()
        val rBase = 0.125f
        val rTip = 0.068f
        val segs = 10
        // Left semicircle around pivot (0, 0) from +90° to +270°
        for (i in 0..segs) {
            val a = (PI * 0.5 + PI * i / segs).toFloat()
            pts.add((cos(a) * rBase) to (sin(a) * rBase))
        }
        // Right semicircle around tip (1, 0) from -90° to +90°
        for (i in 0..segs) {
            val a = (-PI * 0.5 + PI * i / segs).toFloat()
            pts.add((1f + cos(a) * rTip) to (sin(a) * rTip))
        }
        fun addV(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) {
            out.add(x); out.add(y); out.add(z); out.add(nx); out.add(ny); out.add(nz)
        }
        val n = pts.size
        for (i in 0 until n) {
            val (x0, z0) = pts[i]
            val (x1, z1) = pts[(i + 1) % n]
            // Top cap triangle fan from center (0.45, 1, 0)
            addV(0.45f, 1f, 0f, 0f, 1f, 0f)
            addV(x0, 1f, z0, 0f, 1f, 0f)
            addV(x1, 1f, z1, 0f, 1f, 0f)
            // Side wall quad
            val ex = x1 - x0
            val ez = z1 - z0
            val el = sqrt(ex * ex + ez * ez).coerceAtLeast(1e-5f)
            val nx = -ez / el
            val nz = ex / el
            addV(x0, 1f, z0, nx, 0f, nz)
            addV(x0, 0f, z0, nx, 0f, nz)
            addV(x1, 0f, z1, nx, 0f, nz)
            addV(x0, 1f, z0, nx, 0f, nz)
            addV(x1, 0f, z1, nx, 0f, nz)
            addV(x1, 1f, z1, nx, 0f, nz)
        }
        return out.toFloatArray()
    }
}
