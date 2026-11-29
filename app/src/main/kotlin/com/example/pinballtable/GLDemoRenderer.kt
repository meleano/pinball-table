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
            float diff = max(dot(n, normalize(u_LightPos)), 0.0);
            gl_FragColor = vec4(u_Ambient + u_Diffuse * diff, 1.0);
        }
    """.trimIndent()

    override fun onSurfaceCreated(gl: GL10, config: EGLConfig) {
        GLES20.glClearColor(0.055f, 0.065f, 0.085f, 1.0f)

        // 1. Compile + link the shader program (returns the GL program id).
        val progId = GLShader.compileProgram(vertexShader, fragmentShader)
        program = Program(progId)

        // 2. Build the mesh: interleaved [pos(3), normal(3), color(3)].
        //    Geometry.sphere emits (stacks+1) x (slices+1) vertices.
        val buf = Geometry.sphere(1.5f, 48, 28)
        mesh = Mesh3D().apply {
            setVertexBuffer(buf, 9)
            setProgram(program!!)
        }
    }

    override fun onSurfaceChanged(gl: GL10, width: Int, height: Int) {
        aspect = width.toFloat() / height.toFloat()
        projection = Mat4.perspective(PI.toFloat() / 3.0f, aspect, 2.2f, 45f)
    }

    override fun onDrawFrame(gl: GL10) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        // 3. Animate the model (yaw + pitch): rotateY * rotateX (in place).
        angleX += 1.2f
        angleY += 2.0f
        val model = Mat4.rotateY(angleY)
        model.mul(Mat4.rotateX(angleX)) // model = R_y * R_x

        val eye = Vec3(0f, 1.05f, 3.3f)
        val view = Mat4.lookAt(eye, Vec3(0f, 0f, 0f), Vec3(0f, 1f, 0f))
        val mv = view.times(model)
        val mvp = projection.times(mv)

        // Normal matrix = top-left 3x3 of the model-view (pure rotation here).
        val normal = floatArrayOf(
            mv[0, 0], mv[0, 1], mv[0, 2],
            mv[1, 0], mv[1, 1], mv[1, 2],
            mv[2, 0], mv[2, 1], mv[2, 2]
        )

        program?.let {
            it.use()
            it.setMat4("u_ModelView", mv.copy())
            it.setMat4("u_Projection", projection.copy())
            GLES20.glUniformMatrix3fv(
                GLES20.glGetUniformLocation(it.handle, "u_NormalMatrix"), 1, false, normal, 0
            )
        }

        // 4. Draw the mesh (VBO upload + attribute setup + drawArrays).
        mesh?.draw()
    }
}
