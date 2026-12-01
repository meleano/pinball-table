package com.example.pinballtable

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Visual catalog of all 6 native vertical (9:16) pinball tables with live miniature previews and high scores. */
class BoardPickerActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_board_picker)

        val root = findViewById<View>(android.R.id.content)
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sys = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(sys.left, sys.top, sys.right, sys.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
            insets
        }
        root.requestApplyInsets()

        val currentId = intent.getStringExtra(MainActivity.EXTRA_TABLE_ID)
        val store = ScoreStore(this)
        val container = findViewById<LinearLayout>(R.id.board_container)
        findViewById<Button>(R.id.btn_back).setOnClickListener { finish() }

        val inflater = LayoutInflater.from(this)
        for (table in TableCatalog.tables) {
            val card = inflater.inflate(R.layout.item_board, container, false)
            card.findViewById<TablePreviewView>(R.id.board_preview).table = table
            card.findViewById<TextView>(R.id.board_name).text = "${table.name}  [${table.typology}]"
            card.findViewById<TextView>(R.id.board_inspiration).text = "${table.inspiration}  •  Récord: ${String.format("%,d", store.getHighScore(table.id))}"
            card.findViewById<TextView>(R.id.board_desc).text = table.description

            val playBtn = card.findViewById<Button>(R.id.board_open)
            playBtn.text = if (table.id == currentId) "JUGAR (ACTUAL)" else "JUGAR ESTA MESA"
            playBtn.setOnClickListener {
                val res = Intent().putExtra(MainActivity.EXTRA_TABLE_ID, table.id)
                setResult(RESULT_OK, res)
                finish()
            }
            card.setOnClickListener { playBtn.performClick() }
            container.addView(card)
        }
    }
}
