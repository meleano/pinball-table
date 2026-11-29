package com.example.pinballtable

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Catalog of 6 distinct vertical (9:16, 540x960) native pinball tables with realistic
 * surface materials, rubber posts, elevated wireform ramps, upper mini-flippers, and themed layouts.
 */
object TableCatalog {

    const val WORLD_W = 540f
    const val WORLD_H = 960f

    const val PLAY_LEFT = 18f
    const val PLAY_RIGHT = 486f
    const val CABINET_RIGHT = 522f
    const val PLAY_CENTER_X = (PLAY_LEFT + PLAY_RIGHT) / 2f // 252f

    const val LEFT_FLIPPER_X = 156f
    const val RIGHT_FLIPPER_X = 348f
    const val FLIPPER_Y = 845f
    const val FLIPPER_LEN = 82f

    const val PLUNGER_X = 504f
    const val PLUNGER_REST_Y = 874f

    val tables: List<TableDefinition> by lazy {
        listOf(
            buildPlaypagerClassic(),
            buildArcadeRetro(),
            buildNeonCyber(),
            buildSpace4D(),
            buildSafariZoo(),
            buildFirefighterRescue()
        )
    }

    fun getById(id: String?): TableDefinition {
        return tables.firstOrNull { it.id == id } ?: tables.first()
    }

    private fun buildStandardCabinetWalls(extraWalls: List<WallSegment> = emptyList()): List<WallSegment> {
        val walls = mutableListOf<WallSegment>()

        // Smooth 24-segment top arch (wooden cabinet rail with controlled bounce)
        val cx = 270f
        val cy = 225f
        val rx = 252f
        val ry = 207f
        val segments = 24
        for (i in 0 until segments) {
            val a1 = PI + (PI * i / segments)
            val a2 = PI + (PI * (i + 1) / segments)
            val p1 = Vec2(cx + (rx * cos(a1)).toFloat(), cy + (ry * sin(a1)).toFloat())
            val p2 = Vec2(cx + (rx * cos(a2)).toFloat(), cy + (ry * sin(a2)).toFloat())
            walls.add(WallSegment(p1, p2, SurfaceMaterial.WOOD_CABINET))
        }

        // Outer wooden/steel cabinet walls
        walls.add(WallSegment(Vec2(18f, 225f), Vec2(18f, 862f), SurfaceMaterial.WOOD_CABINET))
        walls.add(WallSegment(Vec2(522f, 225f), Vec2(522f, 942f), SurfaceMaterial.STEEL_RAIL))
        walls.add(WallSegment(Vec2(486f, 902f), Vec2(522f, 902f), SurfaceMaterial.STEEL_RAIL))
        walls.add(WallSegment(Vec2(486f, 215f), Vec2(486f, 942f), SurfaceMaterial.STEEL_RAIL))

        // One-way gate at top of shooter lane
        walls.add(
            WallSegment(
                a = Vec2(486f, 215f),
                b = Vec2(512f, 152f),
                material = SurfaceMaterial.STEEL_RAIL,
                isOneWayGate = true,
                allowedDir = Vec2(-0.92f, -0.38f)
            )
        )

        // Left & right drain aprons (low-bounce steel so drained balls exit cleanly)
        walls.add(WallSegment(Vec2(18f, 862f), Vec2(150f, 945f), SurfaceMaterial.STEEL_RAIL))
        walls.add(WallSegment(Vec2(486f, 862f), Vec2(354f, 945f), SurfaceMaterial.STEEL_RAIL))

        // Left & right inlane steel guides (slightly taller & narrower outlanes so slingshots don't funnel balls out!)
        walls.add(WallSegment(Vec2(56f, 668f), Vec2(56f, 782f), SurfaceMaterial.STEEL_RAIL))
        walls.add(WallSegment(Vec2(56f, 782f), Vec2(156f, 845f), SurfaceMaterial.STEEL_RAIL))
        walls.add(WallSegment(Vec2(448f, 668f), Vec2(448f, 782f), SurfaceMaterial.STEEL_RAIL))
        walls.add(WallSegment(Vec2(448f, 782f), Vec2(348f, 845f), SurfaceMaterial.STEEL_RAIL))

        // Left rubber rebound cushion
        walls.add(WallSegment(Vec2(18f, 290f), Vec2(42f, 345f), SurfaceMaterial.RUBBER_BAND))
        walls.add(WallSegment(Vec2(42f, 345f), Vec2(18f, 395f), SurfaceMaterial.RUBBER_BAND))

        walls.addAll(extraWalls)
        return walls
    }

    private fun standardRubberPosts(accentColor: Int): List<RubberPostDef> = listOf(
        // Top of left & right inlane dividers
        RubberPostDef(56f, 666f, 8f, accentColor),
        RubberPostDef(448f, 666f, 8f, accentColor),
        // Upper shoulder posts
        RubberPostDef(42f, 345f, 7.5f, accentColor),
        RubberPostDef(460f, 345f, 7.5f, accentColor)
    )

    private fun standardSlingshots(): List<SlingshotDef> = listOf(
        SlingshotDef("sling_left", Vec2(88f, 650f), Vec2(88f, 750f), Vec2(152f, 784f), 540f, 150),
        SlingshotDef("sling_right", Vec2(416f, 650f), Vec2(416f, 750f), Vec2(352f, 784f), 540f, 150)
    )

    private fun topRolloverDividers(yTop: Float = 104f, yBot: Float = 174f): List<WallSegment> = listOf(
        WallSegment(Vec2(174f, yTop), Vec2(174f, yBot), SurfaceMaterial.STEEL_RAIL),
        WallSegment(Vec2(230f, yTop), Vec2(230f, yBot), SurfaceMaterial.STEEL_RAIL),
        WallSegment(Vec2(286f, yTop), Vec2(286f, yBot), SurfaceMaterial.STEEL_RAIL),
        WallSegment(Vec2(342f, yTop), Vec2(342f, yBot), SurfaceMaterial.STEEL_RAIL)
    )

    private fun topRolloverPosts(xs: List<Float>, yTop: Float = 104f, yBot: Float = 174f, color: Int): List<RubberPostDef> =
        xs.flatMap { x -> listOf(RubberPostDef(x, yTop, 6f, color), RubberPostDef(x, yBot, 6f, color)) }

    private fun topRollovers(labels: List<String> = listOf("A", "B", "C")): List<RolloverDef> = listOf(
        RolloverDef("roll_1", 202f, 140f, 15f, labels[0], 200),
        RolloverDef("roll_2", 258f, 140f, 15f, labels[1], 200),
        RolloverDef("roll_3", 314f, 140f, 15f, labels[2], 200)
    )

    // =========================================================================
    // 1. PLAYPAGER SPACE (CLON DE PLAYPAGER.COM/JUEGO-PINBALL)
    // =========================================================================
    private fun buildPlaypagerClassic(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF0A1024.toInt(),
            bgBottom = 0xFF160B28.toInt(),
            cabinetOuter = 0xFF263238.toInt(),
            railColor = 0xFFB0BEC5.toInt(),
            railGlow = 0xFF80D8FF.toInt(),
            accentPrimary = 0xFFFFD600.toInt(),
            accentSecondary = 0xFFFF2E93.toInt(),
            flipperColor = 0xFFE53935.toInt(),
            flipperActiveColor = 0xFFFFD600.toInt(),
            slingshotFill = 0xFFB71C1C.toInt(),
            slingshotStroke = 0xFFFFFFFF.toInt(),
            laneGuideColor = 0xFF80D8FF.toInt(),
            artworkTint = 0x22FFD54F
        )
        val dividerXs = listOf(146f, 200f, 254f, 308f, 362f)
        val extraWalls = dividerXs.map { x ->
            WallSegment(Vec2(x, 108f), Vec2(x, 174f), SurfaceMaterial.STEEL_RAIL)
        } + listOf(
            WallSegment(Vec2(486f, 290f), Vec2(450f, 350f), SurfaceMaterial.RUBBER_BAND),
            WallSegment(Vec2(450f, 350f), Vec2(486f, 412f), SurfaceMaterial.RUBBER_BAND)
        )
        // Curved wireform space orbit ramp: shoot upper-left -> loops around top -> feeds left inlane!
        val orbitRamp = RampDef(
            id = "ramp_orbit",
            label = "ÓRBITA UFO",
            entryPos = Vec2(96f, 232f),
            entryRadius = 25f,
            entryDir = Vec2(-0.15f, -0.98f),
            minSpeed = 270f,
            path = listOf(
                Vec2(96f, 232f), Vec2(62f, 150f), Vec2(128f, 66f),
                Vec2(252f, 46f), Vec2(388f, 76f), Vec2(444f, 175f),
                Vec2(442f, 430f), Vec2(442f, 675f)
            ),
            exitVel = Vec2(0f, 290f),
            points = 1500,
            color = 0xFF80D8FF.toInt()
        )
        return TableDefinition(
            id = "playpager_classic",
            name = "Playpager Space",
            subtitle = "Clon espacial UFO de Playpager",
            inspiration = "Clon de playpager.com/juego-pinball",
            description = "Basada en la mesa real de Playpager: cohete superior, 5 carriles M-U-L-T-I, 3 bumpers OVNI, rampa orbital wireform y 3 dianas alien.",
            theme = theme,
            walls = buildStandardCabinetWalls(extraWalls),
            posts = standardRubberPosts(0xFFFFD600.toInt()) + topRolloverPosts(dividerXs, 108f, 174f, 0xFF80D8FF.toInt()),
            ramps = listOf(orbitRamp),
            bumpers = listOf(
                PopBumperDef("b1", 196f, 298f, 30f, 560f, 250, "UFO", 0xFFE53935.toInt()),
                PopBumperDef("b2", 316f, 272f, 30f, 560f, 250, "UFO", 0xFFFFB300.toInt()),
                PopBumperDef("b3", 272f, 396f, 31f, 590f, 500, "500", 0xFF43A047.toInt())
            ),
            slingshots = standardSlingshots(),
            dropTargets = listOf(
                DropTargetDef("t1", "classic_bank", Vec2(42f, 465f), Vec2(42f, 502f), 400, 0xFF76FF03.toInt()),
                DropTargetDef("t2", "classic_bank", Vec2(42f, 512f), Vec2(42f, 549f), 400, 0xFF76FF03.toInt()),
                DropTargetDef("t3", "classic_bank", Vec2(42f, 559f), Vec2(42f, 596f), 400, 0xFF76FF03.toInt())
            ),
            rollovers = listOf(
                RolloverDef("roll_1", 118f, 138f, 14f, "M", 200),
                RolloverDef("roll_2", 173f, 138f, 14f, "U", 200),
                RolloverDef("roll_3", 227f, 138f, 14f, "L", 200),
                RolloverDef("roll_4", 281f, 138f, 14f, "T", 200),
                RolloverDef("roll_5", 335f, 138f, 14f, "I", 200)
            ),
            saucers = listOf(
                SaucerDef("s1", 435f, 470f, 19f, Vec2(-0.85f, -0.52f), 560f, 1000, true, 0xFFFF2E93.toInt())
            ),
            spinners = listOf(SpinnerDef("sp1", 82f, 255f, 36f, 120)),
            kickback = KickbackDef(40f, 822f)
        )
    }

    // =========================================================================
    // 2. ARCADE RETRO (ESTILO CRAZYGAMES PINBALL ARCADE)
    // =========================================================================
    private fun buildArcadeRetro(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF121C4A.toInt(),
            bgBottom = 0xFF0A0E29.toInt(),
            cabinetOuter = 0xFF1E1B4B.toInt(),
            railColor = 0xFFFF2E93.toInt(),
            railGlow = 0xFFFF80AB.toInt(),
            accentPrimary = 0xFF00E5FF.toInt(),
            accentSecondary = 0xFFFFD600.toInt(),
            flipperColor = 0xFFFF4081.toInt(),
            flipperActiveColor = 0xFF00E5FF.toInt(),
            slingshotFill = 0xFF311B92.toInt(),
            slingshotStroke = 0xFF00E5FF.toInt(),
            laneGuideColor = 0xFF7C4DFF.toInt(),
            artworkTint = 0x2200E5FF
        )
        val extraWalls = topRolloverDividers() + listOf(
            WallSegment(Vec2(486f, 435f), Vec2(436f, 495f), SurfaceMaterial.RUBBER_BAND),
            WallSegment(Vec2(436f, 495f), Vec2(486f, 565f), SurfaceMaterial.RUBBER_BAND)
        )
        val jackpotRamp = RampDef(
            id = "ramp_jackpot",
            label = "RAMPA JACKPOT",
            entryPos = Vec2(408f, 240f),
            entryRadius = 25f,
            entryDir = Vec2(0.15f, -0.98f),
            minSpeed = 270f,
            path = listOf(
                Vec2(408f, 240f), Vec2(420f, 130f), Vec2(310f, 62f),
                Vec2(170f, 66f), Vec2(72f, 155f), Vec2(62f, 420f), Vec2(62f, 675f)
            ),
            exitVel = Vec2(0f, 280f),
            points = 1800,
            color = 0xFFFFD600.toInt()
        )
        return TableDefinition(
            id = "arcade_retro",
            name = "Arcade Retro",
            subtitle = "Acción rápida + mini-flipper superior",
            inspiration = "Estilo CrazyGames Pinball",
            description = "Cuatro bumpers en rombo, rampa Jackpot con retorno al flipper izquierdo, mini-flipper superior derecho y doble banco de dianas.",
            theme = theme,
            walls = buildStandardCabinetWalls(extraWalls),
            posts = standardRubberPosts(0xFF00E5FF.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFFFF2E93.toInt()),
            ramps = listOf(jackpotRamp),
            upperFlipper = UpperFlipperDef(Vec2(432f, 515f), length = 54f, isRightSide = true),
            bumpers = listOf(
                PopBumperDef("ab1", 252f, 245f, 25f, 570f, 300, "300", 0xFFFF2E93.toInt()),
                PopBumperDef("ab2", 168f, 330f, 26f, 570f, 300, "300", 0xFF00E5FF.toInt()),
                PopBumperDef("ab3", 336f, 330f, 26f, 570f, 300, "300", 0xFF00E5FF.toInt()),
                PopBumperDef("ab4", 252f, 415f, 27f, 600f, 500, "500", 0xFFFFD600.toInt())
            ),
            slingshots = standardSlingshots(),
            dropTargets = listOf(
                DropTargetDef("at1", "arcade_left", Vec2(42f, 455f), Vec2(42f, 495f), 450, 0xFF00E5FF.toInt()),
                DropTargetDef("at2", "arcade_left", Vec2(42f, 505f), Vec2(42f, 545f), 450, 0xFF00E5FF.toInt()),
                DropTargetDef("at3", "arcade_left", Vec2(42f, 555f), Vec2(42f, 595f), 450, 0xFF00E5FF.toInt()),
                DropTargetDef("at4", "arcade_right", Vec2(462f, 285f), Vec2(462f, 325f), 450, 0xFFFF2E93.toInt()),
                DropTargetDef("at5", "arcade_right", Vec2(462f, 335f), Vec2(462f, 375f), 450, 0xFFFF2E93.toInt())
            ),
            rollovers = topRollovers(listOf("1", "U", "P")),
            saucers = listOf(
                SaucerDef("as1", 104f, 240f, 19f, Vec2(0.75f, 0.66f), 560f, 1000, true, 0xFFFFD600.toInt())
            ),
            spinners = listOf(SpinnerDef("asp1", 408f, 268f, 36f, 150)),
            kickback = KickbackDef(40f, 822f)
        )
    }

    // =========================================================================
    // 3. NEON CYBER (ESTILO X-OO NEON PINBALL)
    // =========================================================================
    private fun buildNeonCyber(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF070B19.toInt(),
            bgBottom = 0xFF0D0620.toInt(),
            cabinetOuter = 0xFF111827.toInt(),
            railColor = 0xFF00F5D4.toInt(),
            railGlow = 0xFF00F5D4.toInt(),
            accentPrimary = 0xFFF72585.toInt(),
            accentSecondary = 0xFF7209B7.toInt(),
            flipperColor = 0xFF00F5D4.toInt(),
            flipperActiveColor = 0xFFF72585.toInt(),
            slingshotFill = 0xFF1A0B2E.toInt(),
            slingshotStroke = 0xFFF72585.toInt(),
            laneGuideColor = 0xFF00F5D4.toInt(),
            artworkTint = 0x24F72585
        )
        val extraWalls = topRolloverDividers() + listOf(
            WallSegment(Vec2(126f, 470f), Vec2(168f, 530f), SurfaceMaterial.RUBBER_BAND),
            WallSegment(Vec2(378f, 470f), Vec2(336f, 530f), SurfaceMaterial.RUBBER_BAND)
        )
        val cyberLoop = RampDef(
            id = "ramp_cyber",
            label = "CYBER LOOP",
            entryPos = Vec2(88f, 232f),
            entryRadius = 24f,
            entryDir = Vec2(0f, -1f),
            minSpeed = 270f,
            path = listOf(
                Vec2(88f, 232f), Vec2(78f, 128f), Vec2(200f, 58f),
                Vec2(360f, 70f), Vec2(442f, 185f), Vec2(442f, 675f)
            ),
            exitVel = Vec2(0f, 290f),
            points = 1600,
            color = 0xFF00F5D4.toInt()
        )
        return TableDefinition(
            id = "neon_cyber",
            name = "Neon Cyber",
            subtitle = "Luces neón, Cyber Loop y doble spinner",
            inspiration = "Estilo x-oo Neon Pinball",
            description = "Estética cyberpunk con rampa Cyber Loop, doble spinner lateral, 4 bumpers neón, chicanes de goma elástica y banco de 4 dianas.",
            theme = theme,
            walls = buildStandardCabinetWalls(extraWalls),
            posts = standardRubberPosts(0xFFF72585.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFF00F5D4.toInt()),
            ramps = listOf(cyberLoop),
            bumpers = listOf(
                PopBumperDef("nb1", 178f, 275f, 25f, 580f, 350, "350", 0xFF00F5D4.toInt()),
                PopBumperDef("nb2", 326f, 275f, 25f, 580f, 350, "350", 0xFFF72585.toInt()),
                PopBumperDef("nb3", 198f, 392f, 24f, 570f, 400, "400", 0xFF9B5DE5.toInt()),
                PopBumperDef("nb4", 306f, 392f, 24f, 570f, 400, "400", 0xFF00BBF9.toInt())
            ),
            slingshots = standardSlingshots(),
            dropTargets = listOf(
                DropTargetDef("nt1", "neon_bank", Vec2(42f, 430f), Vec2(42f, 466f), 400, 0xFF00F5D4.toInt()),
                DropTargetDef("nt2", "neon_bank", Vec2(42f, 474f), Vec2(42f, 510f), 400, 0xFFF72585.toInt()),
                DropTargetDef("nt3", "neon_bank", Vec2(42f, 518f), Vec2(42f, 554f), 400, 0xFF00F5D4.toInt()),
                DropTargetDef("nt4", "neon_bank", Vec2(42f, 562f), Vec2(42f, 598f), 400, 0xFFF72585.toInt())
            ),
            rollovers = topRollovers(listOf("N", "E", "O")),
            saucers = listOf(
                SaucerDef("ns1", 252f, 508f, 18f, Vec2(0.0f, -1.0f), 600f, 800, true, 0xFF00F5D4.toInt())
            ),
            spinners = listOf(
                SpinnerDef("nsp1", 86f, 265f, 34f, 150),
                SpinnerDef("nsp2", 418f, 265f, 34f, 150)
            ),
            kickback = KickbackDef(40f, 822f)
        )
    }

    // =========================================================================
    // 4. ESPACIO 4D (CLON DE X-OO 4D PINBALL)
    // =========================================================================
    private fun buildSpace4D(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF0B0726.toInt(),
            bgBottom = 0xFF1A0F3D.toInt(),
            cabinetOuter = 0xFF1E1B4B.toInt(),
            railColor = 0xFF7C4DFF.toInt(),
            railGlow = 0xFFB388FF.toInt(),
            accentPrimary = 0xFF18FFFF.toInt(),
            accentSecondary = 0xFFFFAB00.toInt(),
            flipperColor = 0xFF7C4DFF.toInt(),
            flipperActiveColor = 0xFF18FFFF.toInt(),
            slingshotFill = 0xFF28175C.toInt(),
            slingshotStroke = 0xFF18FFFF.toInt(),
            laneGuideColor = 0xFFB388FF.toInt(),
            artworkTint = 0x227C4DFF
        )
        val extraWalls = topRolloverDividers()
        val red4DRamp = RampDef(
            id = "ramp_4d",
            label = "RAMPA 4D",
            entryPos = Vec2(102f, 250f),
            entryRadius = 25f,
            entryDir = Vec2(-0.1f, -0.99f),
            minSpeed = 260f,
            path = listOf(
                Vec2(102f, 250f), Vec2(70f, 145f), Vec2(175f, 68f),
                Vec2(325f, 82f), Vec2(438f, 178f), Vec2(442f, 430f), Vec2(442f, 675f)
            ),
            exitVel = Vec2(0f, 285f),
            points = 2000,
            color = 0xFFFF3D57.toInt()
        )
        return TableDefinition(
            id = "space_4d",
            name = "Espacio 4D",
            subtitle = "Rampa roja 4D + portales + mini-flipper",
            inspiration = "Clon de x-oo 4D Pinball",
            description = "Tablero azul cobalto 4D con rampa curva roja superior, 2 portales de teletransporte enlazados, mini-flipper izquierdo y dianas warp.",
            theme = theme,
            walls = buildStandardCabinetWalls(extraWalls),
            posts = standardRubberPosts(0xFF18FFFF.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFFB388FF.toInt()),
            ramps = listOf(red4DRamp),
            upperFlipper = UpperFlipperDef(Vec2(72f, 540f), length = 54f, isRightSide = false),
            bumpers = listOf(
                PopBumperDef("sb1", 252f, 278f, 30f, 580f, 400, "400", 0xFFFFAB00.toInt()),
                PopBumperDef("sb2", 164f, 378f, 24f, 560f, 300, "300", 0xFF7C4DFF.toInt()),
                PopBumperDef("sb3", 340f, 378f, 24f, 560f, 300, "300", 0xFF18FFFF.toInt())
            ),
            slingshots = standardSlingshots(),
            dropTargets = listOf(
                DropTargetDef("st1", "warp_bank", Vec2(462f, 445f), Vec2(462f, 485f), 500, 0xFF18FFFF.toInt()),
                DropTargetDef("st2", "warp_bank", Vec2(462f, 495f), Vec2(462f, 535f), 500, 0xFF18FFFF.toInt()),
                DropTargetDef("st3", "warp_bank", Vec2(462f, 545f), Vec2(462f, 585f), 500, 0xFF18FFFF.toInt())
            ),
            rollovers = topRollovers(listOf("4", "D", "X")),
            portals = listOf(
                PortalDef("p_alpha", "p_beta", 92f, 452f, 22f, Vec2(0.75f, -0.66f), 560f, 600, 0xFF18FFFF.toInt()),
                PortalDef("p_beta", "p_alpha", 412f, 255f, 22f, Vec2(-0.75f, 0.66f), 560f, 600, 0xFFE040FB.toInt())
            ),
            saucers = listOf(
                SaucerDef("ss1", 252f, 478f, 18f, Vec2(0.25f, -0.97f), 590f, 900, true, 0xFFFFAB00.toInt())
            ),
            kickback = KickbackDef(40f, 822f)
        )
    }

    // =========================================================================
    // 5. SAFARI ZOO (ESTILO X-OO ZOO PINBALL)
    // =========================================================================
    private fun buildSafariZoo(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF1B4332.toInt(),
            bgBottom = 0xFF2D3A1E.toInt(),
            cabinetOuter = 0xFF4A2C14.toInt(),
            railColor = 0xFFF4A261.toInt(),
            railGlow = 0xFFE9C46A.toInt(),
            accentPrimary = 0xFFE76F51.toInt(),
            accentSecondary = 0xFFE9C46A.toInt(),
            flipperColor = 0xFFF4A261.toInt(),
            flipperActiveColor = 0xFFFFD166.toInt(),
            slingshotFill = 0xFF6B3A1E.toInt(),
            slingshotStroke = 0xFFE9C46A.toInt(),
            laneGuideColor = 0xFFA3B18A.toInt(),
            artworkTint = 0x22E9C46A
        )
        val extraWalls = topRolloverDividers() + listOf(
            WallSegment(Vec2(118f, 235f), Vec2(118f, 340f), SurfaceMaterial.STEEL_RAIL)
        )
        val waterfallRamp = RampDef(
            id = "ramp_waterfall",
            label = "CASCADA ZOO",
            entryPos = Vec2(72f, 245f),
            entryRadius = 24f,
            entryDir = Vec2(0f, -1f),
            minSpeed = 260f,
            path = listOf(
                Vec2(72f, 245f), Vec2(68f, 145f), Vec2(160f, 65f),
                Vec2(330f, 70f), Vec2(442f, 175f), Vec2(442f, 675f)
            ),
            exitVel = Vec2(0f, 280f),
            points = 1500,
            color = 0xFF48CAE4.toInt()
        )
        return TableDefinition(
            id = "safari_zoo",
            name = "Safari Zoo",
            subtitle = "Cascada con rampa + 5 bumpers tótem",
            inspiration = "Estilo x-oo Zoo Pinball",
            description = "Cinco bumpers tótem en arco selvático, rampa de la cascada con spinner, platillo Multibola y banco de 4 dianas safari.",
            theme = theme,
            walls = buildStandardCabinetWalls(extraWalls),
            posts = standardRubberPosts(0xFFE9C46A.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFFF4A261.toInt()),
            ramps = listOf(waterfallRamp),
            bumpers = listOf(
                PopBumperDef("zb1", 172f, 282f, 22f, 540f, 250, "250", 0xFFE76F51.toInt()),
                PopBumperDef("zb2", 252f, 248f, 24f, 560f, 350, "350", 0xFFE9C46A.toInt()),
                PopBumperDef("zb3", 332f, 282f, 22f, 540f, 250, "250", 0xFFF4A261.toInt()),
                PopBumperDef("zb4", 205f, 378f, 23f, 550f, 300, "300", 0xFF52B788.toInt()),
                PopBumperDef("zb5", 299f, 378f, 23f, 550f, 300, "300", 0xFF52B788.toInt())
            ),
            slingshots = standardSlingshots(),
            dropTargets = listOf(
                DropTargetDef("zt1", "zoo_bank", Vec2(462f, 430f), Vec2(462f, 466f), 400, 0xFFE9C46A.toInt()),
                DropTargetDef("zt2", "zoo_bank", Vec2(462f, 474f), Vec2(462f, 510f), 400, 0xFFE9C46A.toInt()),
                DropTargetDef("zt3", "zoo_bank", Vec2(462f, 518f), Vec2(462f, 554f), 400, 0xFFE76F51.toInt()),
                DropTargetDef("zt4", "zoo_bank", Vec2(462f, 562f), Vec2(462f, 598f), 400, 0xFFE76F51.toInt())
            ),
            rollovers = topRollovers(listOf("Z", "O", "O")),
            spinners = listOf(SpinnerDef("zsp1", 70f, 285f, 38f, 140)),
            saucers = listOf(
                SaucerDef("zs1", 412f, 250f, 18f, Vec2(-0.8f, 0.6f), 550f, 750, true, 0xFFE9C46A.toInt())
            ),
            kickback = KickbackDef(40f, 822f)
        )
    }

    // =========================================================================
    // 6. RESCATE / FUEGO (ESTILO X-OO FIREFIGHTER PINBALL)
    // =========================================================================
    private fun buildFirefighterRescue(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF3A0C0C.toInt(),
            bgBottom = 0xFF1F0A0A.toInt(),
            cabinetOuter = 0xFF2B2D42.toInt(),
            railColor = 0xFFFF6D00.toInt(),
            railGlow = 0xFFFFAB40.toInt(),
            accentPrimary = 0xFFFFD600.toInt(),
            accentSecondary = 0xFFEF233C.toInt(),
            flipperColor = 0xFFEF233C.toInt(),
            flipperActiveColor = 0xFFFFD600.toInt(),
            slingshotFill = 0xFF590D22.toInt(),
            slingshotStroke = 0xFFFFAB40.toInt(),
            laneGuideColor = 0xFFCFD8DC.toInt(),
            artworkTint = 0x22FF6D00
        )
        val extraWalls = topRolloverDividers() + listOf(
            WallSegment(Vec2(226f, 530f), Vec2(278f, 530f), SurfaceMaterial.RUBBER_BAND)
        )
        val waterRamp = RampDef(
            id = "ramp_water",
            label = "CHORRO 911",
            entryPos = Vec2(416f, 245f),
            entryRadius = 25f,
            entryDir = Vec2(0.1f, -0.99f),
            minSpeed = 270f,
            path = listOf(
                Vec2(416f, 245f), Vec2(422f, 132f), Vec2(300f, 62f),
                Vec2(145f, 76f), Vec2(62f, 190f), Vec2(62f, 675f)
            ),
            exitVel = Vec2(0f, 285f),
            points = 1750,
            color = 0xFF29B6F6.toInt()
        )
        return TableDefinition(
            id = "firefighter_rescue",
            name = "Rescate / Fuego",
            subtitle = "Rampa de agua + doble banco de fuego",
            inspiration = "Estilo x-oo Firefighter Pinball",
            description = "Cuatro bumpers hidrante, rampa de agua 911 con retorno al flipper izquierdo, doble banco de dianas de fuego y platillo de rescate.",
            theme = theme,
            walls = buildStandardCabinetWalls(extraWalls),
            posts = standardRubberPosts(0xFFFFD600.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFFFF6D00.toInt()),
            ramps = listOf(waterRamp),
            bumpers = listOf(
                PopBumperDef("fb1", 180f, 272f, 26f, 580f, 300, "300", 0xFFEF233C.toInt()),
                PopBumperDef("fb2", 324f, 272f, 26f, 580f, 300, "300", 0xFFFF6D00.toInt()),
                PopBumperDef("fb3", 180f, 386f, 25f, 570f, 350, "350", 0xFFFFAB40.toInt()),
                PopBumperDef("fb4", 324f, 386f, 25f, 570f, 350, "350", 0xFFEF233C.toInt())
            ),
            slingshots = standardSlingshots(),
            dropTargets = listOf(
                DropTargetDef("ft1", "fire_left", Vec2(42f, 455f), Vec2(42f, 495f), 450, 0xFFFF6D00.toInt()),
                DropTargetDef("ft2", "fire_left", Vec2(42f, 505f), Vec2(42f, 545f), 450, 0xFFFF6D00.toInt()),
                DropTargetDef("ft3", "fire_left", Vec2(42f, 555f), Vec2(42f, 595f), 450, 0xFFFFD600.toInt()),
                DropTargetDef("ft4", "fire_right", Vec2(462f, 455f), Vec2(462f, 495f), 450, 0xFFFF6D00.toInt()),
                DropTargetDef("ft5", "fire_right", Vec2(462f, 505f), Vec2(462f, 545f), 450, 0xFFFF6D00.toInt()),
                DropTargetDef("ft6", "fire_right", Vec2(462f, 555f), Vec2(462f, 595f), 450, 0xFFFFD600.toInt())
            ),
            rollovers = topRollovers(listOf("9", "1", "1")),
            saucers = listOf(
                SaucerDef("fs1", 252f, 330f, 18f, Vec2(0.0f, -1.0f), 600f, 950, true, 0xFFFFD600.toInt())
            ),
            spinners = listOf(SpinnerDef("fsp1", 92f, 255f, 36f, 150)),
            kickback = KickbackDef(40f, 822f)
        )
    }
}
