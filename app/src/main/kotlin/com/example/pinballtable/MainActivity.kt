package com.example.pinballtable

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Main portrait activity hosting the full-screen 9:16 PinballView. */
class MainActivity : Activity(), PinballView.HostCallbacks {

    companion object {
        private const val REQ_PICK_TABLE = 1001
        private const val REQ_PLAY_3D = 1002
        const val EXTRA_TABLE_ID = "selected_table_id"
    }

    private lateinit var pinballView: PinballView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        pinballView = findViewById(R.id.pinball_view)
        pinballView.callbacks = this
    }

    override fun onResume() {
        super.onResume()
        pinballView.resumeGame()
    }

    override fun onPause() {
        super.onPause()
        pinballView.pauseGame()
    }

    override fun onDestroy() {
        super.onDestroy()
        pinballView.releaseResources()
    }

    override fun onOpenTablePicker() {
        pinballView.pauseGame()
        val intent = Intent(this, BoardPickerActivity::class.java).apply {
            putExtra(EXTRA_TABLE_ID, pinballView.engine.table.id)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_PICK_TABLE)
    }

    override fun onScoreUpdated(tableId: String, score: Int) {
        // Handled & persisted inside PinballView / ScoreStore
    }

    override fun onSoundToggled(enabled: Boolean) {
        // Persisted inside PinballView / ScoreStore
    }

    override fun onOpenGLDemo() {
        pinballView.pauseGame()
        val intent = Intent(this, GLDemoActivity::class.java).apply {
            putExtra(EXTRA_TABLE_ID, pinballView.engine.table.id)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_PLAY_3D)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if ((requestCode == REQ_PICK_TABLE || requestCode == REQ_PLAY_3D) && resultCode == RESULT_OK) {
            val tableId = data?.getStringExtra(EXTRA_TABLE_ID)
            if (tableId != null && (requestCode == REQ_PICK_TABLE || tableId != pinballView.engine.table.id)) {
                pinballView.loadTable(TableCatalog.getById(tableId))
            }
        }
    }
}
