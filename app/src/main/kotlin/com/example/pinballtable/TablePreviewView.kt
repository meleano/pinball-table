package com.example.pinballtable

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Miniature vertical (9:16) live preview of a TableDefinition using the full illustrated TableArtRenderer. */
class TablePreviewView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var table: TableDefinition? = null
        set(value) {
            field = value
            invalidate()
        }

    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val def = table ?: return
        val t = def.theme

        val scale = min(width / PinballEngine.WORLD_W, height / PinballEngine.WORLD_H)
        val dx = (width - PinballEngine.WORLD_W * scale) / 2f
        val dy = (height - PinballEngine.WORLD_H * scale) / 2f

        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)

        // Draw full illustrated base art!
        val art = TableArtRenderer.getOrRenderBaseArt(context, def)
        canvas.drawBitmap(art, null, RectF(0f, 0f, PinballEngine.WORLD_W, PinballEngine.WORLD_H), bmpPaint)

        // Bumpers
        for (b in def.bumpers) {
            fillPaint.color = b.color
            canvas.drawCircle(b.x, b.y, b.radius, fillPaint)
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 4f
            canvas.drawCircle(b.x, b.y, b.radius, strokePaint)
        }

        // Portals
        for (p in def.portals) {
            strokePaint.color = p.color
            strokePaint.strokeWidth = 8f
            canvas.drawCircle(p.x, p.y, p.radius, strokePaint)
        }

        // Flippers
        strokePaint.color = t.flipperColor
        strokePaint.strokeWidth = 18f
        val lx = TableCatalog.LEFT_FLIPPER_X
        val rx = TableCatalog.RIGHT_FLIPPER_X
        val fy = TableCatalog.FLIPPER_Y
        canvas.drawLine(
            lx, fy,
            lx + cos(PinballEngine.LEFT_REST_ANGLE) * TableCatalog.FLIPPER_LEN,
            fy + sin(PinballEngine.LEFT_REST_ANGLE) * TableCatalog.FLIPPER_LEN,
            strokePaint
        )
        canvas.drawLine(
            rx, fy,
            rx + cos(PinballEngine.RIGHT_REST_ANGLE) * TableCatalog.FLIPPER_LEN,
            fy + sin(PinballEngine.RIGHT_REST_ANGLE) * TableCatalog.FLIPPER_LEN,
            strokePaint
        )

        canvas.restore()
    }
}
