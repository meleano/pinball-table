package com.example.pinballtable

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders rich, illustrated arcade pinball playfield artwork into a cached
 * high-resolution offscreen Bitmap (540x960 at 2x = 1080x1920) per table,
 * compositing the custom illustrated playfield art (bg_<table.id>) beneath
 * 3D chrome rails, shooter lane grooves, arrow inserts, and lower cabinet apron.
 */
object TableArtRenderer {

    private const val SCALE = 2f
    private const val BMP_W = (PinballEngine.WORLD_W * SCALE).toInt() // 1080
    private const val BMP_H = (PinballEngine.WORLD_H * SCALE).toInt() // 1920

    private val cache = mutableMapOf<String, Bitmap>()

    fun getOrRenderBaseArt(context: Context, table: TableDefinition): Bitmap {
        cache[table.id]?.let { if (!it.isRecycled) return it }
        val bmp = Bitmap.createBitmap(BMP_W, BMP_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(SCALE, SCALE)
        drawStaticPlayfield(context, c, table)
        cache[table.id] = bmp
        return bmp
    }

    private fun drawStaticPlayfield(context: Context, c: Canvas, table: TableDefinition) {
        val t = table.theme
        val W = PinballEngine.WORLD_W
        val H = PinballEngine.WORLD_H
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // 1. Load custom illustrated high-res playfield artwork if present in res/drawable-nodpi/
        val resId = context.resources.getIdentifier("bg_${table.id}", "drawable", context.packageName)
        if (resId != 0) {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val artBmp = BitmapFactory.decodeResource(context.resources, resId, opts)
            if (artBmp != null) {
                val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                c.drawBitmap(artBmp, null, RectF(0f, 0f, W, H), bp)
                artBmp.recycle()
                // Subtle dark contrast scrim so the steel ball, bumpers & flippers always pop clearly
                fill.color = 0x38050810
                c.drawRect(0f, 0f, W, H, fill)
            }
        } else {
            // Fallback procedural gradient & themed art
            fill.shader = LinearGradient(0f, 0f, 0f, H, t.bgTop, t.bgBottom, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W, H, fill)
            fill.shader = null
            when (table.id) {
                "playpager_classic" -> drawPlaypagerArt(c, fill, stroke, t)
                "arcade_retro" -> drawArcadeRetroArt(c, fill, stroke, t)
                "neon_cyber" -> drawNeonCyberArt(c, fill, stroke, t)
                "space_4d" -> drawSpace4DArt(c, fill, stroke, t)
                "safari_zoo" -> drawSafariZooArt(c, fill, stroke, t)
                "firefighter_rescue" -> drawFirefighterArt(c, fill, stroke, t)
                "dracula_castle" -> drawDraculaCastleArt(c, fill, stroke, t)
                "kraken_pirate" -> drawKrakenPirateArt(c, fill, stroke, t)
                "slot_shots_vegas" -> drawSlotShotsVegasArt(c, fill, stroke, t)
                "haunted_tomb" -> drawHauntedTombArt(c, fill, stroke, t)
                "zac_robot" -> drawZacRobotArt(c, fill, stroke, t)
                "zac_time_machine" -> drawZacTimeMachineArt(c, fill, stroke, t)
                "zac_circus_em" -> drawZacCircusEMArt(c, fill, stroke, t)
                "zac_magic_castle" -> drawZacMagicCastleArt(c, fill, stroke, t)
            }
        }

        // 3. Recessed shooter lane channel with metallic grooves
        fill.shader = LinearGradient(
            TableCatalog.PLAY_RIGHT, 0f, TableCatalog.CABINET_RIGHT, 0f,
            0x88000000.toInt(), 0x44000000.toInt(), Shader.TileMode.CLAMP
        )
        c.drawRect(TableCatalog.PLAY_RIGHT, 210f, TableCatalog.CABINET_RIGHT, 945f, fill)
        fill.shader = null
        stroke.color = 0x33FFFFFF
        stroke.strokeWidth = 1.5f
        c.drawLine(TableCatalog.PLUNGER_X, 230f, TableCatalog.PLUNGER_X, 895f, stroke)

        // 4. Illustrated playfield arrow inserts pointing toward objectives
        drawArrowInsert(c, fill, stroke, 118f, 465f, -155f, t.accentPrimary)   // Left targets / orbit
        drawArrowInsert(c, fill, stroke, 386f, 465f, -25f, t.accentSecondary) // Right targets / saucer
        drawArrowInsert(c, fill, stroke, 252f, 492f, -90f, t.accentPrimary)   // Center bumpers
        drawArrowInsert(c, fill, stroke, 132f, 220f, -110f, t.accentSecondary) // Upper left lane
        drawArrowInsert(c, fill, stroke, 372f, 220f, -70f, t.accentPrimary)    // Upper right lane

        // 5. Lower metallic apron (y = 858..960) — integrated with the cabinet, houses touch zones below flippers!
        drawLowerApron(c, fill, stroke, table)

        // 6. 3D Chrome / Neon Rails (3-pass: drop shadow, metallic body, top specular highlight)
        draw3DRails(c, stroke, table)
    }

    // -------------------------------------------------------------------------
    // 1. CLÁSICA PLAYPAGER ARTWORK (Mahogany wood grain, sunburst decal, brass stars)
    // -------------------------------------------------------------------------
    private fun drawPlaypagerArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        // Warm sunburst rays behind center emblem
        val cy = 565f
        fill.color = 0x18FFD54F
        for (i in 0 until 16) {
            val a1 = (i * 22.5) * PI / 180.0
            val a2 = (i * 22.5 + 10.0) * PI / 180.0
            val p = Path().apply {
                moveTo(cx, cy)
                lineTo(cx + (cos(a1) * 230f).toFloat(), cy + (sin(a1) * 230f).toFloat())
                lineTo(cx + (cos(a2) * 230f).toFloat(), cy + (sin(a2) * 230f).toFloat())
                close()
            }
            c.drawPath(p, fill)
        }
        // Classic casino/pinball ornate medallion
        fill.shader = RadialGradient(
            cx, cy, 125f,
            intArrayOf(0x44FFB300, 0x228D1C1C, 0x00000000),
            floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, 125f, fill)
        fill.shader = null

        stroke.color = 0x66D4A24C
        stroke.strokeWidth = 3f
        c.drawCircle(cx, cy, 108f, stroke)
        stroke.color = 0x44FFD54F
        stroke.strokeWidth = 1.5f
        c.drawCircle(cx, cy, 94f, stroke)

        // Decorative wood-panel corner plastics at top-left & top-right
        fill.color = 0x445D2906
        val leftPlastic = Path().apply {
            moveTo(20f, 225f); lineTo(120f, 88f); lineTo(148f, 155f); lineTo(75f, 235f); close()
        }
        c.drawPath(leftPlastic, fill)
        stroke.color = 0x88FFD54F.toInt()
        stroke.strokeWidth = 2f
        c.drawPath(leftPlastic, stroke)

        // Subtle vintage diamond felt texture
        stroke.color = 0x0DFFFFFF
        stroke.strokeWidth = 1f
        var y = 60f
        while (y < 840f) {
            c.drawLine(20f, y, 484f, y + 120f, stroke)
            c.drawLine(484f, y, 20f, y + 120f, stroke)
            y += 64f
        }

        // Playfield title print
        drawPlayfieldTitle(c, "CLASSIC PINBALL", cx, 668f, 0x88FFD54F.toInt())
    }

    // -------------------------------------------------------------------------
    // 2. ARCADE RETRO (CrazyGames style: 80s synthwave grid, neon chevrons, starburst)
    // -------------------------------------------------------------------------
    private fun drawArcadeRetroArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        // Perspective synthwave grid lines
        stroke.color = 0x1D00E5FF
        stroke.strokeWidth = 1.5f
        for (i in 0..10) {
            val xTop = 30f + i * 44f
            val xBot = -60f + i * 64f
            c.drawLine(xTop, 20f, xBot, 880f, stroke)
        }
        var gy = 90f
        var step = 34f
        while (gy < 860f) {
            c.drawLine(18f, gy, 486f, gy, stroke)
            gy += step
            step *= 1.07f
        }

        // Glowing retro sunset circle behind center
        fill.shader = LinearGradient(
            cx, 470f, cx, 690f,
            intArrayOf(0x55FF2E93, 0x44FF6D00, 0x33FFD600),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, 580f, 108f, fill)
        fill.shader = null
        // Horizontal synthwave scanline cuts through sunset
        fill.color = t.bgBottom
        for (s in 0 until 5) {
            val sy = 595f + s * 18f
            c.drawRect(cx - 110f, sy, cx + 110f, sy + 4f + s * 1.1f, fill)
        }

        // Diagonal racing stripes on upper flanks
        stroke.color = 0x44FF2E93
        stroke.strokeWidth = 8f
        c.drawLine(34f, 380f, 118f, 445f, stroke)
        c.drawLine(34f, 402f, 118f, 467f, stroke)
        stroke.color = 0x4400E5FF
        c.drawLine(470f, 380f, 386f, 445f, stroke)
        c.drawLine(470f, 402f, 386f, 467f, stroke)

        drawPlayfieldTitle(c, "ARCADE MANIA", cx, 678f, 0xAA00E5FF.toInt())
    }

    // -------------------------------------------------------------------------
    // 3. NEON CYBER (x-oo Neon Pinball: circuit traces, hex lattice, neon bloom)
    // -------------------------------------------------------------------------
    private fun drawNeonCyberArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        // Subtle hexagonal tech grid
        stroke.color = 0x1600F5D4
        stroke.strokeWidth = 1.2f
        val r = 34f
        val hStep = r * 1.732f
        var row = 0
        var y = 60f
        while (y < 850f) {
            val xOff = if (row % 2 == 0) 0f else r * 0.866f
            var x = 24f + xOff
            while (x < 480f) {
                drawHexagon(c, x, y, r * 0.48f, stroke)
                x += hStep
            }
            y += r * 1.5f
            row++
        }

        // Glowing circuit traces radiating from center HUD
        stroke.color = 0x44F72585
        stroke.strokeWidth = 2.5f
        val traces = listOf(
            listOf(Vec2(cx - 80f, 590f), Vec2(105f, 590f), Vec2(70f, 540f)),
            listOf(Vec2(cx + 80f, 590f), Vec2(399f, 590f), Vec2(434f, 540f)),
            listOf(Vec2(cx - 60f, 520f), Vec2(130f, 420f), Vec2(130f, 330f)),
            listOf(Vec2(cx + 60f, 520f), Vec2(374f, 420f), Vec2(374f, 330f))
        )
        for (pts in traces) {
            for (i in 0 until pts.size - 1) {
                c.drawLine(pts[i].x, pts[i].y, pts[i + 1].x, pts[i + 1].y, stroke)
            }
            fill.color = 0x8800F5D4.toInt()
            c.drawCircle(pts.last().x, pts.last().y, 5f, fill)
        }

        // Dual concentric neon ring in center
        stroke.color = 0x5500F5D4
        stroke.strokeWidth = 4f
        c.drawCircle(cx, 595f, 102f, stroke)
        stroke.color = 0x44F72585
        stroke.strokeWidth = 2f
        c.drawCircle(cx, 595f, 114f, stroke)

        drawPlayfieldTitle(c, "NEON CYBER", cx, 678f, 0xAA00F5D4.toInt())
    }

    // -------------------------------------------------------------------------
    // 4. ESPACIO 4D (x-oo 4D Pinball: starfield, nebula clouds, orbital ellipses)
    // -------------------------------------------------------------------------
    private fun drawSpace4DArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        // Colorful cosmic nebula clouds
        fill.shader = RadialGradient(150f, 320f, 210f, intArrayOf(0x447C4DFF, 0x00000000), null, Shader.TileMode.CLAMP)
        c.drawCircle(150f, 320f, 210f, fill)
        fill.shader = RadialGradient(360f, 560f, 220f, intArrayOf(0x38E040FB, 0x00000000), null, Shader.TileMode.CLAMP)
        c.drawCircle(360f, 560f, 220f, fill)
        fill.shader = RadialGradient(252f, 210f, 160f, intArrayOf(0x3018FFFF, 0x00000000), null, Shader.TileMode.CLAMP)
        c.drawCircle(252f, 210f, 160f, fill)
        fill.shader = null

        // Deterministic starfield (95 crisp stars)
        var seed = 4219
        for (i in 0 until 95) {
            seed = (seed * 1103515245 + 12345) and 0x7fffffff
            val sx = 24f + (seed % 456)
            seed = (seed * 1103515245 + 12345) and 0x7fffffff
            val sy = 36f + (seed % 810)
            val sr = if (i % 7 == 0) 2.6f else if (i % 3 == 0) 1.7f else 1.1f
            fill.color = if (i % 5 == 0) 0xCC18FFFF.toInt() else if (i % 4 == 0) 0xCCFFD54F.toInt() else 0xBBFFFFFF.toInt()
            c.drawCircle(sx, sy, sr, fill)
        }

        // Tilted orbital rings around center galaxy
        c.save()
        c.rotate(-18f, cx, 585f)
        stroke.color = 0x4418FFFF
        stroke.strokeWidth = 2.5f
        c.drawOval(RectF(cx - 140f, 520f, cx + 140f, 650f), stroke)
        stroke.color = 0x33E040FB
        stroke.strokeWidth = 2f
        c.drawOval(RectF(cx - 105f, 540f, cx + 105f, 630f), stroke)
        c.restore()

        // Dashed wormhole trajectory connecting the 2 portals
        stroke.color = 0x4418FFFF
        stroke.strokeWidth = 2f
        stroke.pathEffect = DashPathEffect(floatArrayOf(10f, 10f), 0f)
        c.drawLine(92f, 468f, 412f, 255f, stroke)
        stroke.pathEffect = null

        drawPlayfieldTitle(c, "SPACE 4D WARP", cx, 678f, 0xAA18FFFF.toInt())
    }

    // -------------------------------------------------------------------------
    // 5. SAFARI ZOO (x-oo Zoo Pinball: jungle leaves, waterfall lane, paw prints)
    // -------------------------------------------------------------------------
    private fun drawSafariZooArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        // Shimmering blue waterfall lane on the left (x = 22..116, y = 180..410)
        fill.shader = LinearGradient(22f, 180f, 116f, 410f, 0x5500B4D8, 0x220077B6, Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(26f, 190f, 112f, 395f), 20f, 20f, fill)
        fill.shader = null
        stroke.color = 0x5590E0EF
        stroke.strokeWidth = 2.5f
        for (w in 0 until 4) {
            val wx = 42f + w * 18f
            c.drawLine(wx, 210f + w * 12f, wx, 360f - w * 8f, stroke)
        }

        // Tribal sun medallion in center
        fill.shader = RadialGradient(cx, 585f, 115f, intArrayOf(0x44E9C46A, 0x1AE76F51, 0x00000000), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, 585f, 115f, fill)
        fill.shader = null
        stroke.color = 0x55F4A261
        stroke.strokeWidth = 3f
        c.drawCircle(cx, 585f, 96f, stroke)

        // Stylized paw prints leading up the center
        drawPawPrint(c, fill, 210f, 705f, 0x33E9C46A)
        drawPawPrint(c, fill, 290f, 650f, 0x33E9C46A)
        drawPawPrint(c, fill, 230f, 470f, 0x33E9C46A)

        // Jungle leaf accents in upper corners
        fill.color = 0x4440916C
        c.drawOval(RectF(26f, 72f, 130f, 130f), fill)
        c.drawOval(RectF(365f, 72f, 472f, 130f), fill)

        drawPlayfieldTitle(c, "SAFARI ZOO", cx, 678f, 0xAAE9C46A.toInt())
    }

    // -------------------------------------------------------------------------
    // 6. RESCATE / FUEGO (x-oo Firefighter Pinball: hazard stripes, flames, shield)
    // -------------------------------------------------------------------------
    private fun drawFirefighterArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        // Brushed steel diamond-plate diagonal pattern
        stroke.color = 0x14FFFFFF
        stroke.strokeWidth = 2f
        var y = 60f
        while (y < 840f) {
            var x = 36f
            while (x < 470f) {
                c.drawLine(x - 6f, y - 6f, x + 6f, y + 6f, stroke)
                c.drawLine(x + 14f, y - 6f, x + 26f, y + 6f, stroke)
                x += 44f
            }
            y += 44f
        }

        // Fire glow behind center rescue badge
        fill.shader = RadialGradient(
            cx, 585f, 135f,
            intArrayOf(0x55FF6D00, 0x33EF233C, 0x00000000),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, 585f, 135f, fill)
        fill.shader = null

        // Firehouse rescue shield outline
        val shield = Path().apply {
            moveTo(cx, 495f)
            lineTo(cx + 82f, 525f)
            lineTo(cx + 70f, 625f)
            lineTo(cx, 668f)
            lineTo(cx - 70f, 625f)
            lineTo(cx - 82f, 525f)
            close()
        }
        fill.color = 0x28FFD600
        c.drawPath(shield, fill)
        stroke.color = 0x77FFAB40
        stroke.strokeWidth = 3.5f
        c.drawPath(shield, stroke)

        // Caution yellow/black hazard stripes along left & right outlane walls
        fill.color = 0x44FFD600
        for (i in 0 until 5) {
            val sy = 695f + i * 28f
            c.drawRect(22f, sy, 32f, sy + 14f, fill)
            c.drawRect(472f, sy, 482f, sy + 14f, fill)
        }

        drawPlayfieldTitle(c, "FIRE RESCUE 911", cx, 692f, 0xAAFFAB40.toInt())
    }

    // -------------------------------------------------------------------------
    // 7. CASTILLO DRÁCULA (Full crimson moon, gothic rose window, bat crest)
    // -------------------------------------------------------------------------
    private fun drawDraculaCastleArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        // Blood moon halo in upper playfield
        fill.shader = RadialGradient(cx, 250f, 165f, intArrayOf(0x55FF1744, 0x22880E4F, 0x00000000), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, 250f, 165f, fill)
        fill.shader = null

        // Gothic stained-glass rose window in center
        stroke.color = 0x44E0B0FF
        stroke.strokeWidth = 2.5f
        c.drawCircle(cx, 595f, 108f, stroke)
        c.drawCircle(cx, 595f, 74f, stroke)
        for (i in 0 until 12) {
            val a = (i * 30.0) * PI / 180.0
            c.drawLine(cx, 595f, cx + (cos(a) * 108f).toFloat(), 595f + (sin(a) * 108f).toFloat(), stroke)
        }

        // Stylized bat silhouette crest behind center
        val bat = Path().apply {
            moveTo(cx, 558f)
            lineTo(cx + 34f, 540f); lineTo(cx + 84f, 562f); lineTo(cx + 56f, 586f)
            lineTo(cx + 26f, 578f); lineTo(cx, 602f)
            lineTo(cx - 26f, 578f); lineTo(cx - 56f, 586f); lineTo(cx - 84f, 562f)
            lineTo(cx - 34f, 540f); close()
        }
        fill.color = 0x55B71C1C
        c.drawPath(bat, fill)
        stroke.color = 0x88FF5252.toInt()
        stroke.strokeWidth = 2f
        c.drawPath(bat, stroke)

        // Stone brick wall hints
        stroke.color = 0x16FFFFFF
        stroke.strokeWidth = 1.5f
        var y = 120f
        while (y < 820f) {
            c.drawLine(24f, y, 480f, y, stroke)
            y += 58f
        }
        drawPlayfieldTitle(c, "CASTILLO DRÁCULA", cx, 692f, 0xBBFF5252.toInt())
    }

    // -------------------------------------------------------------------------
    // 8. KRAKEN PIRATA (Ship deck planks, compass rose, abyssal glow)
    // -------------------------------------------------------------------------
    private fun drawKrakenPirateArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        // Wooden pirate ship deck planks
        stroke.color = 0x1AFFE082
        stroke.strokeWidth = 1.5f
        var x = 44f
        while (x < 470f) {
            c.drawLine(x, 60f, x, 850f, stroke)
            x += 42f
        }
        // Bioluminescent whirlpool glow
        fill.shader = RadialGradient(cx, 540f, 150f, intArrayOf(0x5500E5FF, 0x22006064, 0x00000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, 540f, 150f, fill)
        fill.shader = null

        // Nautical compass rose around center
        stroke.color = 0x55FFCA28
        stroke.strokeWidth = 2.5f
        c.drawCircle(cx, 540f, 96f, stroke)
        for (i in 0 until 8) {
            val a = (i * 45.0) * PI / 180.0
            val len = if (i % 2 == 0) 114f else 78f
            c.drawLine(cx, 540f, cx + (cos(a) * len).toFloat(), 540f + (sin(a) * len).toFloat(), stroke)
        }
        drawPlayfieldTitle(c, "KRAKEN PIRATA", cx, 696f, 0xCCFFCA28.toInt())
    }

    // -------------------------------------------------------------------------
    // 9. SLOT SHOTS VEGAS (Golden sunburst, casino diamond felt, roulette rings)
    // -------------------------------------------------------------------------
    private fun drawSlotShotsVegasArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        // Golden Vegas sunburst rays
        fill.color = 0x16FFD740
        for (i in 0 until 16) {
            val a1 = (i * 22.5) * PI / 180.0
            val a2 = (i * 22.5 + 10.0) * PI / 180.0
            val p = Path().apply {
                moveTo(cx, 420f)
                lineTo(cx + (cos(a1) * 260f).toFloat(), 420f + (sin(a1) * 260f).toFloat())
                lineTo(cx + (cos(a2) * 260f).toFloat(), 420f + (sin(a2) * 260f).toFloat())
                close()
            }
            c.drawPath(p, fill)
        }
        // Roulette wheel medallion at lower center
        fill.shader = RadialGradient(cx, 622f, 88f, intArrayOf(0x4469F0AE, 0x22FF2E93, 0x00000000), floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, 622f, 88f, fill)
        fill.shader = null
        stroke.color = 0x66FFD740
        stroke.strokeWidth = 3f
        c.drawCircle(cx, 622f, 72f, stroke)
        stroke.color = 0x44FF2E93
        stroke.strokeWidth = 2f
        c.drawCircle(cx, 622f, 56f, stroke)

        drawPlayfieldTitle(c, "SLOT SHOTS 777", cx, 712f, 0xCCFFD740.toInt())
    }

    // -------------------------------------------------------------------------
    // 10. TUMBA EMBRUJADA (Sandstone pyramid steps, cursed mist, eye of Horus)
    // -------------------------------------------------------------------------
    private fun drawHauntedTombArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        // Cursed emerald & purple tomb glow
        fill.shader = RadialGradient(cx, 515f, 165f, intArrayOf(0x4476FF03, 0x227C4DFF, 0x00000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, 515f, 165f, fill)
        fill.shader = null

        // Stepped pyramid silhouette centered behind playfield
        val pyra = Path().apply {
            moveTo(cx, 200f)
            lineTo(cx + 175f, 675f)
            lineTo(cx - 175f, 675f)
            close()
        }
        fill.color = 0x22FFB74D
        c.drawPath(pyra, fill)
        stroke.color = 0x66FFB74D
        stroke.strokeWidth = 3f
        c.drawPath(pyra, stroke)

        // Horizontal sandstone step courses
        stroke.color = 0x22FFCC80
        stroke.strokeWidth = 2f
        var y = 260f
        while (y < 660f) {
            val half = ((y - 200f) / 475f) * 175f
            c.drawLine(cx - half, y, cx + half, y, stroke)
            y += 42f
        }
        drawPlayfieldTitle(c, "TUMBA EMBRUJADA", cx, 706f, 0xCC76FF03.toInt())
    }

    // -------------------------------------------------------------------------
    // 11. ROBOT GUARDIÁN (Industrial blueprint grid, targeting reticles, cyber core)
    // -------------------------------------------------------------------------
    private fun drawZacRobotArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        stroke.color = 0x1A00E5FF
        stroke.strokeWidth = 1.2f
        var x = 42f
        while (x < 470f) { c.drawLine(x, 60f, x, 850f, stroke); x += 48f }
        var y = 80f
        while (y < 840f) { c.drawLine(24f, y, 480f, y, stroke); y += 48f }

        // Large robotic HUD radar rings
        stroke.color = 0x44FF6D00
        stroke.strokeWidth = 3f
        c.drawCircle(cx, 440f, 145f, stroke)
        stroke.color = 0x3800E5FF
        stroke.strokeWidth = 2f
        c.drawCircle(cx, 440f, 95f, stroke)
        c.drawLine(cx - 165f, 440f, cx + 165f, 440f, stroke)
        drawPlayfieldTitle(c, "ROBOT GUARDIÁN", cx, 696f, 0xCC00E5FF.toInt())
    }

    // -------------------------------------------------------------------------
    // 12. MÁQUINA DEL TIEMPO (Clockwork gears, Roman dial, chrono vortex)
    // -------------------------------------------------------------------------
    private fun drawZacTimeMachineArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        fill.shader = RadialGradient(cx, 488f, 180f, intArrayOf(0x4440C4FF, 0x22FFD54F, 0x00000000), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, 488f, 180f, fill)
        fill.shader = null

        // Giant clockwork dial behind center playfield
        stroke.color = 0x55FFD54F
        stroke.strokeWidth = 3f
        c.drawCircle(cx, 488f, 138f, stroke)
        stroke.color = 0x4440C4FF
        stroke.strokeWidth = 2f
        for (i in 0 until 12) {
            val a = (i * 30.0) * PI / 180.0
            c.drawLine(cx + (cos(a) * 116f).toFloat(), 488f + (sin(a) * 116f).toFloat(),
                cx + (cos(a) * 138f).toFloat(), 488f + (sin(a) * 138f).toFloat(), stroke)
        }
        drawPlayfieldTitle(c, "TIME MACHINE", cx, 710f, 0xCCFFD54F.toInt())
    }

    // -------------------------------------------------------------------------
    // 13. CIRCO RETRO EM (1970s big-top tent stripes, starburst carnival rings)
    // -------------------------------------------------------------------------
    private fun drawZacCircusEMArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        // Alternating warm vintage carnival sunburst wedges
        for (i in 0 until 16) {
            fill.color = if (i % 2 == 0) 0x1AFF5252 else 0x16FFD54F
            val a1 = (i * 22.5) * PI / 180.0
            val a2 = ((i + 1) * 22.5) * PI / 180.0
            val p = Path().apply {
                moveTo(cx, 350f)
                lineTo(cx + (cos(a1) * 340f).toFloat(), 350f + (sin(a1) * 340f).toFloat())
                lineTo(cx + (cos(a2) * 340f).toFloat(), 350f + (sin(a2) * 340f).toFloat())
                close()
            }
            c.drawPath(p, fill)
        }
        stroke.color = 0x66FFD54F
        stroke.strokeWidth = 3f
        c.drawCircle(cx, 350f, 155f, stroke)
        stroke.color = 0x55FF5252
        stroke.strokeWidth = 2f
        c.drawCircle(cx, 350f, 108f, stroke)
        drawPlayfieldTitle(c, "CIRCO RETRO EM", cx, 745f, 0xCCFFD54F.toInt())
    }

    // -------------------------------------------------------------------------
    // 14. CASTILLO MÁGICO (Arcane runes, castle battlements, emerald aura)
    // -------------------------------------------------------------------------
    private fun drawZacMagicCastleArt(c: Canvas, fill: Paint, stroke: Paint, t: TableTheme) {
        val cx = TableCatalog.PLAY_CENTER_X
        fill.shader = RadialGradient(cx, 440f, 185f, intArrayOf(0x44B388FF, 0x2269F0AE, 0x00000000), floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, 440f, 185f, fill)
        fill.shader = null

        // Arcane star pentacle / rune circle
        stroke.color = 0x5569F0AE
        stroke.strokeWidth = 2.5f
        c.drawCircle(cx, 575f, 94f, stroke)
        for (i in 0 until 6) {
            val a1 = (i * 60.0) * PI / 180.0
            val a2 = ((i + 2) * 60.0) * PI / 180.0
            c.drawLine(cx + (cos(a1) * 90f).toFloat(), 575f + (sin(a1) * 90f).toFloat(),
                cx + (cos(a2) * 90f).toFloat(), 575f + (sin(a2) * 90f).toFloat(), stroke)
        }
        drawPlayfieldTitle(c, "CASTILLO MÁGICO", cx, 706f, 0xCC69F0AE.toInt())
    }

    // -------------------------------------------------------------------------
    // SHARED HARDWARE: APRON, 3D RAILS, ARROW INSERTS
    // -------------------------------------------------------------------------
    private fun drawLowerApron(c: Canvas, fill: Paint, stroke: Paint, table: TableDefinition) {
        val t = table.theme
        // Left apron wedge below left flipper drain slope
        val leftApron = Path().apply {
            moveTo(0f, 858f)
            lineTo(154f, 945f)
            lineTo(154f, 960f)
            lineTo(0f, 960f)
            close()
        }
        // Right apron wedge below right flipper drain slope
        val rightApron = Path().apply {
            moveTo(486f, 858f)
            lineTo(350f, 945f)
            lineTo(350f, 960f)
            lineTo(486f, 960f)
            close()
        }
        fill.shader = LinearGradient(0f, 858f, 0f, 960f, t.cabinetOuter, 0xFF090C12.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(leftApron, fill)
        c.drawPath(rightApron, fill)
        fill.shader = null

        stroke.color = t.railColor
        stroke.strokeWidth = 3f
        c.drawPath(leftApron, stroke)
        c.drawPath(rightApron, stroke)
    }

    private fun draw3DRails(c: Canvas, stroke: Paint, table: TableDefinition) {
        val t = table.theme
        // Pass 1: Soft dark cast drop shadow
        stroke.color = 0x77000000
        stroke.strokeWidth = 10f
        for (w in table.walls) {
            if (!w.isOneWayGate) {
                c.drawLine(w.a.x + 3f, w.a.y + 5f, w.b.x + 3f, w.b.y + 5f, stroke)
            }
        }
        // Pass 2: Main rail body (outer glow for neon/arcade tables)
        stroke.color = (t.railGlow and 0x00FFFFFF) or 0x44000000
        stroke.strokeWidth = 11f
        for (w in table.walls) {
            if (!w.isOneWayGate) {
                c.drawLine(w.a.x, w.a.y, w.b.x, w.b.y, stroke)
            }
        }
        stroke.color = t.railColor
        stroke.strokeWidth = 6.5f
        for (w in table.walls) {
            if (!w.isOneWayGate) {
                c.drawLine(w.a.x, w.a.y, w.b.x, w.b.y, stroke)
            }
        }
        // Pass 3: Bright metallic specular highlight ridge
        stroke.color = 0xAAFFFFFF.toInt()
        stroke.strokeWidth = 2f
        for (w in table.walls) {
            if (!w.isOneWayGate) {
                c.drawLine(w.a.x - 1f, w.a.y - 1f, w.b.x - 1f, w.b.y - 1f, stroke)
            }
        }
    }

    private fun drawArrowInsert(c: Canvas, fill: Paint, stroke: Paint, x: Float, y: Float, angleDeg: Float, color: Int) {
        c.save()
        c.translate(x, y)
        c.rotate(angleDeg)
        val p = Path().apply {
            moveTo(22f, 0f)
            lineTo(-14f, -13f)
            lineTo(-8f, 0f)
            lineTo(-14f, 13f)
            close()
        }
        fill.color = (color and 0x00FFFFFF) or 0x44000000
        c.drawPath(p, fill)
        stroke.color = (color and 0x00FFFFFF) or 0xAA000000.toInt()
        stroke.strokeWidth = 2f
        c.drawPath(p, stroke)
        c.restore()
    }

    private fun drawHexagon(c: Canvas, cx: Float, cy: Float, r: Float, stroke: Paint) {
        val p = Path()
        for (i in 0 until 6) {
            val a = (60.0 * i - 30.0) * PI / 180.0
            val px = cx + (r * cos(a)).toFloat()
            val py = cy + (r * sin(a)).toFloat()
            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
        }
        p.close()
        c.drawPath(p, stroke)
    }

    private fun drawPawPrint(c: Canvas, fill: Paint, cx: Float, cy: Float, color: Int) {
        fill.color = color
        c.drawOval(RectF(cx - 12f, cy - 6f, cx + 12f, cy + 12f), fill)
        c.drawCircle(cx - 13f, cy - 11f, 5f, fill)
        c.drawCircle(cx - 4f, cy - 16f, 5f, fill)
        c.drawCircle(cx + 6f, cy - 15f, 5f, fill)
        c.drawCircle(cx + 14f, cy - 9f, 4.5f, fill)
    }

    private fun drawPlayfieldTitle(c: Canvas, title: String, cx: Float, cy: Float, color: Int) {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 20f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.14f
        }
        c.drawText(title, cx, cy, tp)
    }
}
