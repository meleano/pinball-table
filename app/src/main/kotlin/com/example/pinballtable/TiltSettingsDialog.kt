package com.example.pinballtable

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/**
 * Clean native dialog allowing the player to customize the Plumb-Bob Tilt pendulum
 * and select exactly which phone motion axes trigger table nudges (lateral X, forward Y,
 * perpendicular Z, vertical-axis gyro Y, screen-plane gyro Z), sensitivity, strictness,
 * ball nudge power, and warning count before TILT.
 */
object TiltSettingsDialog {

    fun show(
        context: Context,
        current: TiltConfig,
        onSave: (TiltConfig) -> Unit,
        onClosed: () -> Unit = {}
    ) {
        val dp = context.resources.displayMetrics.density
        val pad = (16 * dp).toInt()

        var enabled = current.enabled
        var lateral = current.lateralEnabled
        var forward = current.forwardEnabled
        var zAxis = current.zAxisEnabled
        var gyroY = current.gyroVerticalAxisEnabled
        var gyroZ = current.gyroScreenNormalEnabled
        var sensitivity = current.sensitivity
        var strictness = current.pendulumStrictness
        var nudgePower = current.nudgePower
        var maxWarnings = current.maxWarnings

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (10 * dp).toInt(), pad, (8 * dp).toInt())
        }

        fun addSectionTitle(title: String) {
            root.addView(TextView(context).apply {
                text = title
                setTextColor(0xFFFFD54F.toInt())
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, (12 * dp).toInt(), 0, (4 * dp).toInt())
            })
        }

        fun addSwitch(label: String, subtitle: String, checked: Boolean, onChanged: (Boolean) -> Unit): Switch {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (6 * dp).toInt(), 0, (6 * dp).toInt())
            }
            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(TextView(context).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 14f
            })
            textCol.addView(TextView(context).apply {
                text = subtitle
                setTextColor(0xFF90A4AE.toInt())
                textSize = 11.5f
            })
            val sw = Switch(context).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
            }
            row.addView(textCol)
            row.addView(sw)
            root.addView(row)
            return sw
        }

        fun addSlider(
            label: String,
            initialFrac: Float,
            formatter: (Float) -> String,
            onChanged: (Float) -> Unit
        ) {
            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, (8 * dp).toInt(), 0, (2 * dp).toInt())
            }
            val titleTv = TextView(context).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 13.5f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val valTv = TextView(context).apply {
                text = formatter(initialFrac)
                setTextColor(0xFF80D8FF.toInt())
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
            }
            header.addView(titleTv)
            header.addView(valTv)
            root.addView(header)

            val bar = SeekBar(context).apply {
                max = 100
                progress = (initialFrac.coerceIn(0f, 1f) * 100f).toInt()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        val f = p / 100f
                        valTv.text = formatter(f)
                        onChanged(f)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            }
            root.addView(bar)
        }

        addSwitch(
            "Activar péndulo de Tilt",
            "Permite golpear la mesa con los sensores del móvil",
            enabled
        ) { enabled = it }

        addSectionTitle("RESPUESTA DE SENSORES Y EJES")
        addSwitch(
            "Golpe lateral (Eje X)",
            "Sacudida horizontal izquierda / derecha",
            lateral
        ) { lateral = it }
        addSwitch(
            "Empuje frontal (Eje Y)",
            "Golpe hacia arriba / abajo del tablero",
            forward
        ) { forward = it }
        addSwitch(
            "Eje perpendicular a la pantalla (Eje Z)",
            "Toque por detrás o levantamiento brusco del móvil",
            zAxis
        ) { zAxis = it }
        addSwitch(
            "Giro sobre eje vertical (Giroscopio Y)",
            "Rotación rápida girando el móvil como una puerta",
            gyroY
        ) { gyroY = it }
        addSwitch(
            "Giro en plano de pantalla (Giroscopio Z)",
            "Giro rápido de muñeca en sentido horario/antihorario",
            gyroZ
        ) { gyroZ = it }

        addSectionTitle("AJUSTE DEL PÉNDULO (PLUMB BOB)")
        addSlider(
            "Sensibilidad de sensores",
            sensitivity,
            { f -> "${(f * 100).toInt()}%" }
        ) { sensitivity = it }

        addSlider(
            "Rigidez del péndulo (altura plomada)",
            strictness,
            { f ->
                when {
                    f < 0.30f -> "Permisivo"
                    f > 0.72f -> "Torneo"
                    else -> "Arcade (${(f * 100).toInt()}%)"
                }
            }
        ) { strictness = it }

        addSlider(
            "Fuerza del golpe sobre la bola",
            nudgePower,
            { f -> "${(f * 100).toInt()}%" }
        ) { nudgePower = it }

        val warnHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (8 * dp).toInt(), 0, (2 * dp).toInt())
        }
        val warnValTv = TextView(context).apply {
            text = "$maxWarnings avisos"
            setTextColor(0xFF80D8FF.toInt())
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
        }
        warnHeader.addView(TextView(context).apply {
            text = "Contactos antes de TILT"
            setTextColor(Color.WHITE)
            textSize = 13.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        warnHeader.addView(warnValTv)
        root.addView(warnHeader)

        val warnBar = SeekBar(context).apply {
            max = 4 // maps 0..4 -> 1..5 warnings
            progress = (maxWarnings - 1).coerceIn(0, 4)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    maxWarnings = p + 1
                    warnValTv.text = if (maxWarnings == 1) "1 (Inmediato)" else "$maxWarnings avisos"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(warnBar)

        val scroll = ScrollView(context).apply { addView(root) }

        val dialog = AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Ajustes del Péndulo Tilt")
            .setView(scroll)
            .setPositiveButton("Guardar") { _, _ ->
                onSave(
                    TiltConfig(
                        enabled = enabled,
                        lateralEnabled = lateral,
                        forwardEnabled = forward,
                        zAxisEnabled = zAxis,
                        gyroVerticalAxisEnabled = gyroY,
                        gyroScreenNormalEnabled = gyroZ,
                        sensitivity = sensitivity,
                        pendulumStrictness = strictness,
                        nudgePower = nudgePower,
                        maxWarnings = maxWarnings
                    )
                )
            }
            .setNeutralButton("Predeterminado") { _, _ ->
                onSave(TiltConfig())
            }
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnDismissListener { onClosed() }
        dialog.show()
    }
}
