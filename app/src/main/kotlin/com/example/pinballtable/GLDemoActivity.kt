package com.example.pinballtable

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import android.opengl.GLSurfaceView

/**
 * Dedicated 3D mode activity.
 * Full-screen OpenGL ES 2.0 surface rendering the shaded rotating sphere from GLDemoRenderer.
 * Does not touch the main 2D canvas game.
 */
class GLDemoActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        setContentView(R.layout.activity_gl_demo)

        val surfaceView = findViewById<GLSurfaceView>(R.id.gl_surface)
        surfaceView.setEGLContextClientVersion(2)
        surfaceView.setRenderer(GLDemoRenderer())
        surfaceView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
    }
}
