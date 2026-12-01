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

        // Slope zones
        for (sz in def.slopeZones) {
            fillPaint.color = (sz.color and 0x00FFFFFF) or 0x55000000
            canvas.drawRect(sz.x - sz.width * 0.5f, sz.y - sz.height * 0.5f, sz.x + sz.width * 0.5f, sz.y + sz.height * 0.5f, fillPaint)
        }

        // Elevated 2nd-floor upper decks
        for (deck in def.upperDecks) {
            val r = RectF(deck.x - deck.width * 0.5f, deck.y - deck.height * 0.5f, deck.x + deck.width * 0.5f, deck.y + deck.height * 0.5f)
            fillPaint.color = (deck.color and 0x00FFFFFF) or 0x3A000000
            canvas.drawRoundRect(r, 12f, 12f, fillPaint)
            strokePaint.color = deck.color
            strokePaint.strokeWidth = 5f
            canvas.drawRoundRect(r, 12f, 12f, strokePaint)
        }

        // Motorized spinning discs
        for (d in def.spinningDiscs) {
            fillPaint.color = (d.color and 0x00FFFFFF) or 0x66000000
            canvas.drawCircle(d.x, d.y, d.radius, fillPaint)
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 5f
            canvas.drawCircle(d.x, d.y, d.radius, strokePaint)
        }

        // Patrolling moving targets (track + guardian block at midpoint)
        for (mt in def.movingTargets) {
            strokePaint.color = 0xAA94A3B8.toInt()
            strokePaint.strokeWidth = 6f
            canvas.drawLine(mt.pointA.x, mt.pointA.y, mt.pointB.x, mt.pointB.y, strokePaint)
            val mx = (mt.pointA.x + mt.pointB.x) * 0.5f
            val my = (mt.pointA.y + mt.pointB.y) * 0.5f
            fillPaint.color = mt.color
            canvas.drawRoundRect(RectF(mx - mt.width * 0.5f, my - mt.height * 0.5f, mx + mt.width * 0.5f, my + mt.height * 0.5f), 5f, 5f, fillPaint)
        }

        // Sinkholes
        for (h in def.sinkholes) {
            fillPaint.color = Color.BLACK
            canvas.drawCircle(h.x, h.y, h.radius, fillPaint)
            strokePaint.color = h.color
            strokePaint.strokeWidth = 7f
            canvas.drawCircle(h.x, h.y, h.radius, strokePaint)
        }

        // Bash toy
        def.bashToy?.let { bt ->
            fillPaint.color = bt.color
            canvas.drawRect(bt.x - bt.width * 0.5f, bt.y - bt.height * 0.5f, bt.x + bt.width * 0.5f, bt.y + bt.height * 0.5f, fillPaint)
        }

        // Ramps
        for (ramp in def.ramps) {
            strokePaint.color = (ramp.color and 0x00FFFFFF) or 0xCC000000.toInt()
            strokePaint.strokeWidth = 10f
            for (i in 0 until ramp.path.size - 1) {
                canvas.drawLine(ramp.path[i].x, ramp.path[i].y, ramp.path[i + 1].x, ramp.path[i + 1].y, strokePaint)
            }
        }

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

        // Flippers (per-table custom geometry)
        strokePaint.color = t.flipperColor
        strokePaint.strokeWidth = 18f
        val lx = def.leftFlipperX
        val ly = def.leftFlipperY
        val rx = def.rightFlipperX
        val ry = def.rightFlipperY
        val fl = def.flipperLen
        canvas.drawLine(
            lx, ly,
            lx + cos(PinballEngine.LEFT_REST_ANGLE) * fl,
            ly + sin(PinballEngine.LEFT_REST_ANGLE) * fl,
            strokePaint
        )
        canvas.drawLine(
            rx, ry,
            rx + cos(PinballEngine.RIGHT_REST_ANGLE) * fl,
            ry + sin(PinballEngine.RIGHT_REST_ANGLE) * fl,
            strokePaint
        )
        strokePaint.strokeWidth = 14f
        for (uf in def.allUpperFlippers) {
            val restAngle = if (uf.isRightSide) PinballEngine.RIGHT_REST_ANGLE else PinballEngine.LEFT_REST_ANGLE
            canvas.drawLine(
                uf.pivot.x, uf.pivot.y,
                uf.pivot.x + cos(restAngle) * uf.length,
                uf.pivot.y + sin(restAngle) * uf.length,
                strokePaint
            )
        }

        canvas.restore()
    }
}
