package com.example.pinballtable

import android.opengl.GLSurfaceView
import android.opengl.GLES20
import kotlin.math.PI
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Dedicated 3D mode: a shaded, slowly rotating sphere rendered through the
 * new GLES2.0 pipeline (GLShader.compileProgram -> Program -> Mesh3D ->
 * Geometry.sphere ready-to-draw).
 */
class GLDemoRenderer : GLSurfaceView.Renderer {

    private var program: Program? = null
    private var mesh: Mesh3D? = null
    private var angleX = 0f
    private var angleY = 0f
    private var aspect = 16f / 9f
    private var projection = Mat4.identity()

    // --- GLSL ES 1.00 shaders (GLES2.0) ---
    private val vertexShader = """
        attribute vec4 a_Position;
        attribute vec3 a_Normal;
        uniform mat4 u_ModelView;
        uniform mat4 u_Projection;
        uniform mat3 u_NormalMatrix;
        varying vec3 v_Normal;

        void main() {
            v_Normal = (u_ModelView * vec4(a_Normal, 0.0)).xyz;
            gl_Position = u_Projection * u_ModelView * a_Position;
        }
    """.trimIndent()

    private val fragmentShader = """
        #ifdef GL_ES
        precision mediump float;
        #endif
        uniform vec3 u_Ambient;
        uniform vec3 u_Diffuse;
        uniform vec3 u_LightPos;
        varying vec3 v_Normal;

        void main() {
            vec3 n = normalize(v_Normal);
            vec3 l = normalize(u_LightPos);
            float diff = max(dot(n, l), 0.0);
            vec3 h = normalize(l + vec3(0.0, 0.0, 1.0));
            float spec = pow(max(dot(n, h), 0.0), 32.0);
            vec3 color = u_Ambient + u_Diffuse * diff + vec3(0.85, 0.92, 1.0) * spec * 0.7;
            gl_FragColor = vec4(color, 1.0);
        }
    """.trimIndent()

    override fun onSurfaceCreated(gl: GL10, config: EGLConfig) {
        GLES20.glClearColor(0.04f, 0.06f, 0.10f, 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)

        // 1. Compile + link the shader program (returns the GL program id).
        val progId = GLShader.compileProgram(vertexShader, fragmentShader)
        val prog = Program(progId)
        program = prog

        // 2. Build the mesh: interleaved [pos(3), normal(3), color(3)] -> 9 floats per vertex.
        val buf = Geometry.sphere(1.35f, 48, 28)
        val vertexCount = buf.capacity() / 9
        mesh = Mesh3D().apply {
            setVertexBuffer(buf, vertexCount)
            setProgram(prog)
        }
    }

    override fun onSurfaceChanged(gl: GL10, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        projection = Mat4.perspective(PI.toFloat() / 3.0f, aspect, 0.5f, 45f)
    }

    override fun onDrawFrame(gl: GL10) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // 3. Smooth animation in radians per frame
        angleX += 0.012f
        angleY += 0.020f
        val model = Mat4.rotateY(angleY)
        model.mul(Mat4.rotateX(angleX)) // model = R_y * R_x

        val eye = Vec3(0f, 0.75f, 4.4f)
        val view = Mat4.lookAt(eye, Vec3(0f, 0f, 0f), Vec3(0f, 1f, 0f))
        val mv = view.times(model)

        // Normal matrix = top-left 3x3 of the model-view (column-major).
        val normal = floatArrayOf(
            mv[0, 0], mv[1, 0], mv[2, 0],
            mv[0, 1], mv[1, 1], mv[2, 1],
            mv[0, 2], mv[1, 2], mv[2, 2]
        )

        program?.let {
            it.use()
            it.setMat4("u_ModelView", mv.copy())
            it.setMat4("u_Projection", projection.copy())
            it.setVec3("u_Ambient", 0.14f, 0.18f, 0.26f)
            it.setVec3("u_Diffuse", 0.55f, 0.68f, 0.85f)
            it.setVec3("u_LightPos", 1.8f, 2.4f, 3.0f)
            val nLoc = GLES20.glGetUniformLocation(it.handle, "u_NormalMatrix")
            if (nLoc >= 0) GLES20.glUniformMatrix3fv(nLoc, 1, false, normal, 0)
        }

        // 4. Draw the mesh (VBO upload + attribute setup + drawArrays).
        mesh?.draw()
    }
}
