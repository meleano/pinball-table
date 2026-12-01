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
            buildFirefighterRescue(),
            buildDraculaCastle(),
            buildKrakenPirate(),
            buildSlotShotsVegas(),
            buildHauntedTomb(),
            buildZacRobot(),
            buildZacTimeMachine(),
            buildZacCircusEM(),
            buildZacMagicCastle()
        )
    }

    fun getById(id: String?): TableDefinition {
        return tables.firstOrNull { it.id == id } ?: tables.first()
    }

    enum class UpperArchStyle {
        CLASSIC_DOME,
        OCTAGON_ARCADE,
        ASYMMETRIC_CYBER,
        WARP_LOOP,
        CANYON_CURVE,
        FIREHOUSE_GABLE,
        GOTHIC_ARCH,
        GALLEON_STERN,
        VEGAS_MARQUEE,
        PYRAMID_APEX
    }

    data class LowerDeckConfig(
        val leftFlipperX: Float = LEFT_FLIPPER_X,
        val rightFlipperX: Float = RIGHT_FLIPPER_X,
        val leftFlipperY: Float = FLIPPER_Y,
        val rightFlipperY: Float = FLIPPER_Y,
        val flipperLen: Float = FLIPPER_LEN,
        val inlaneLeftX: Float = 56f,
        val inlaneRightX: Float = 448f,
        val inlaneLeftTopY: Float = 668f,
        val inlaneRightTopY: Float = 668f,
        val doubleLeftInlane: Boolean = false,
        val doubleRightInlane: Boolean = false,
        val leftSideWallStyle: Int = 0, // 0=classic rubber bump, 1=angled kick wedge, 2=double ribs, 3=smooth chute
        val centerSavePost: Boolean = false
    )

    private fun buildCabinetWalls(
        archStyle: UpperArchStyle = UpperArchStyle.CLASSIC_DOME,
        lower: LowerDeckConfig = LowerDeckConfig(),
        extraWalls: List<WallSegment> = emptyList()
    ): List<WallSegment> {
        val walls = mutableListOf<WallSegment>()

        // 1. Right-side launch transition arc (smoothly guides launched balls out of shooter lane on EVERY table)
        val cx = 270f
        val cy = 225f
        val rx = 252f
        val ry = 207f
        val launchSegs = 8
        for (i in 0 until launchSegs) {
            val a1 = (1.66 * PI) + (0.34 * PI * i / launchSegs)
            val a2 = (1.66 * PI) + (0.34 * PI * (i + 1) / launchSegs)
            walls.add(
                WallSegment(
                    Vec2(cx + (rx * cos(a1)).toFloat(), cy + (ry * sin(a1)).toFloat()),
                    Vec2(cx + (rx * cos(a2)).toFloat(), cy + (ry * sin(a2)).toFloat()),
                    SurfaceMaterial.WOOD_CABINET
                )
            )
        }
        // Launch arc start point at 1.66*PI: approx (392, 43)
        val rightCrown = Vec2(cx + (rx * cos(1.66 * PI)).toFloat(), cy + (ry * sin(1.66 * PI)).toFloat())

        // 2. Diverse upper-top & upper-left perimeter geometry per table!
        fun addPoly(pts: List<Vec2>, mat: SurfaceMaterial = SurfaceMaterial.WOOD_CABINET) {
            for (i in 0 until pts.size - 1) walls.add(WallSegment(pts[i], pts[i + 1], mat))
        }

        when (archStyle) {
            UpperArchStyle.CLASSIC_DOME -> {
                val segs = 16
                for (i in 0 until segs) {
                    val a1 = PI + (0.66 * PI * i / segs)
                    val a2 = PI + (0.66 * PI * (i + 1) / segs)
                    walls.add(
                        WallSegment(
                            Vec2(cx + (rx * cos(a1)).toFloat(), cy + (ry * sin(a1)).toFloat()),
                            Vec2(cx + (rx * cos(a2)).toFloat(), cy + (ry * sin(a2)).toFloat()),
                            SurfaceMaterial.WOOD_CABINET
                        )
                    )
                }
            }
            UpperArchStyle.OCTAGON_ARCADE -> {
                // Faceted retro octagon hood with energetic angled rebound faces
                addPoly(
                    listOf(
                        Vec2(18f, 225f), Vec2(32f, 138f), Vec2(96f, 62f),
                        Vec2(198f, 22f), Vec2(318f, 22f), rightCrown
                    ),
                    SurfaceMaterial.WOOD_CABINET
                )
                // Upper-left rubber chamfer kick face
                walls.add(WallSegment(Vec2(18f, 225f), Vec2(46f, 265f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(46f, 265f), Vec2(18f, 308f), SurfaceMaterial.RUBBER_BAND))
            }
            UpperArchStyle.ASYMMETRIC_CYBER -> {
                // Stepped cyberpunk angled roof that kicks fast launches toward left spinner & center
                addPoly(
                    listOf(
                        Vec2(18f, 225f), Vec2(30f, 150f), Vec2(78f, 88f),
                        Vec2(152f, 38f), Vec2(240f, 20f), Vec2(310f, 44f), rightCrown
                    ),
                    SurfaceMaterial.WOOD_CABINET
                )
                // Asymmetric upper-left cyber rebound deflector
                walls.add(WallSegment(Vec2(56f, 128f), Vec2(104f, 86f), SurfaceMaterial.RUBBER_BAND))
            }
            UpperArchStyle.WARP_LOOP -> {
                // Wide orbital loop dome + inner curved satellite guide vane
                val segs = 16
                for (i in 0 until segs) {
                    val a1 = PI + (0.66 * PI * i / segs)
                    val a2 = PI + (0.66 * PI * (i + 1) / segs)
                    walls.add(
                        WallSegment(
                            Vec2(cx + (rx * cos(a1)).toFloat(), cy + (ry * sin(a1)).toFloat()),
                            Vec2(cx + (rx * cos(a2)).toFloat(), cy + (ry * sin(a2)).toFloat()),
                            SurfaceMaterial.WOOD_CABINET
                        )
                    )
                }
                // Inner upper-left orbital guide rail
                addPoly(listOf(Vec2(52f, 212f), Vec2(74f, 132f), Vec2(138f, 76f)), SurfaceMaterial.STEEL_RAIL)
            }
            UpperArchStyle.CANYON_CURVE -> {
                // Asymmetric sculpted jungle canyon brow (higher right, stepped left waterfall chute)
                addPoly(
                    listOf(
                        Vec2(18f, 225f), Vec2(24f, 132f), Vec2(74f, 74f),
                        Vec2(162f, 48f), Vec2(256f, 20f), Vec2(344f, 28f), rightCrown
                    ),
                    SurfaceMaterial.WOOD_CABINET
                )
                // Right bamboo rebound cove
                walls.add(WallSegment(Vec2(486f, 288f), Vec2(454f, 336f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(454f, 336f), Vec2(486f, 386f), SurfaceMaterial.RUBBER_BAND))
            }
            UpperArchStyle.FIREHOUSE_GABLE -> {
                // Pitched firehouse roof with off-center apex splitting ball launches
                addPoly(
                    listOf(
                        Vec2(18f, 225f), Vec2(42f, 128f), Vec2(128f, 52f),
                        Vec2(238f, 18f), Vec2(338f, 34f), rightCrown
                    ),
                    SurfaceMaterial.WOOD_CABINET
                )
                // Upper-left firehouse alcove kicker
                walls.add(WallSegment(Vec2(18f, 240f), Vec2(52f, 290f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(52f, 290f), Vec2(18f, 336f), SurfaceMaterial.RUBBER_BAND))
            }
            UpperArchStyle.GOTHIC_ARCH -> {
                // Pointed Gothic cathedral arch + side stone buttress
                addPoly(
                    listOf(
                        Vec2(18f, 225f), Vec2(32f, 146f), Vec2(88f, 78f),
                        Vec2(182f, 36f), Vec2(258f, 14f), Vec2(332f, 36f), rightCrown
                    ),
                    SurfaceMaterial.WOOD_CABINET
                )
                // Gothic upper-left alcove wall
                walls.add(WallSegment(Vec2(18f, 310f), Vec2(48f, 348f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(48f, 348f), Vec2(18f, 396f), SurfaceMaterial.RUBBER_BAND))
            }
            UpperArchStyle.GALLEON_STERN -> {
                // Wide flat-crowned pirate galleon stern with angled port & starboard corners
                addPoly(
                    listOf(
                        Vec2(18f, 225f), Vec2(28f, 122f), Vec2(94f, 44f),
                        Vec2(186f, 26f), Vec2(326f, 26f), rightCrown
                    ),
                    SurfaceMaterial.WOOD_CABINET
                )
                // Portside cannon bay deflector
                walls.add(WallSegment(Vec2(18f, 274f), Vec2(46f, 308f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(46f, 308f), Vec2(18f, 346f), SurfaceMaterial.RUBBER_BAND))
            }
            UpperArchStyle.VEGAS_MARQUEE -> {
                // Wide Vegas dome + angled brass skill-shot cheeks at upper-left
                addPoly(
                    listOf(
                        Vec2(18f, 225f), Vec2(36f, 134f), Vec2(108f, 56f),
                        Vec2(210f, 22f), Vec2(314f, 22f), rightCrown
                    ),
                    SurfaceMaterial.WOOD_CABINET
                )
                // Angled Vegas brass side pocket guides
                walls.add(WallSegment(Vec2(18f, 290f), Vec2(48f, 326f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(48f, 326f), Vec2(18f, 376f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(486f, 298f), Vec2(458f, 336f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(458f, 336f), Vec2(486f, 382f), SurfaceMaterial.RUBBER_BAND))
            }
            UpperArchStyle.PYRAMID_APEX -> {
                // Bold triangular stepped pyramid roof bouncing launched balls unpredictably
                addPoly(
                    listOf(
                        Vec2(18f, 225f), Vec2(44f, 142f), Vec2(118f, 76f),
                        Vec2(198f, 36f), Vec2(262f, 14f), Vec2(336f, 38f), rightCrown
                    ),
                    SurfaceMaterial.WOOD_CABINET
                )
                // Sandstone stepped cheek ledges
                walls.add(WallSegment(Vec2(18f, 286f), Vec2(44f, 322f), SurfaceMaterial.WOOD_CABINET))
                walls.add(WallSegment(Vec2(44f, 322f), Vec2(44f, 368f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(44f, 368f), Vec2(18f, 404f), SurfaceMaterial.WOOD_CABINET))
            }
        }

        // 3. Outer cabinet vertical walls & shooter lane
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

        // 4. Left & right drain aprons (low-bounce steel so drained balls exit cleanly)
        walls.add(WallSegment(Vec2(18f, 862f), Vec2(150f, 945f), SurfaceMaterial.STEEL_RAIL))
        walls.add(WallSegment(Vec2(486f, 862f), Vec2(354f, 945f), SurfaceMaterial.STEEL_RAIL))

        // 5. Diverse per-table inlane & outlane dividers:
        //    Mathematically tangent to each table's exact flipper pivot & rest angle (0.46 rad) -> ZERO jams!
        val flipR = PinballEngine.FLIPPER_RADIUS
        val restSin = sin(PinballEngine.LEFT_REST_ANGLE)
        val restCos = cos(PinballEngine.LEFT_REST_ANGLE)
        val slopeTan = restSin / restCos

        val leftJoinX = lower.leftFlipperX + restSin * flipR
        val leftJoinY = lower.leftFlipperY - restCos * flipR
        val leftCornerY = leftJoinY - (leftJoinX - lower.inlaneLeftX) * slopeTan

        val rightJoinX = lower.rightFlipperX - restSin * flipR
        val rightJoinY = lower.rightFlipperY - restCos * flipR
        val rightCornerY = rightJoinY - (lower.inlaneRightX - rightJoinX) * slopeTan

        walls.add(WallSegment(Vec2(lower.inlaneLeftX, lower.inlaneLeftTopY), Vec2(lower.inlaneLeftX, leftCornerY), SurfaceMaterial.STEEL_RAIL))
        walls.add(WallSegment(Vec2(lower.inlaneLeftX, leftCornerY), Vec2(leftJoinX, leftJoinY), SurfaceMaterial.STEEL_RAIL))

        walls.add(WallSegment(Vec2(lower.inlaneRightX, lower.inlaneRightTopY), Vec2(lower.inlaneRightX, rightCornerY), SurfaceMaterial.STEEL_RAIL))
        walls.add(WallSegment(Vec2(lower.inlaneRightX, rightCornerY), Vec2(rightJoinX, rightJoinY), SurfaceMaterial.STEEL_RAIL))

        // Optional Williams-style twin double-inlane divider rails (extra return channel!)
        if (lower.doubleLeftInlane) {
            val midX = lower.inlaneLeftX + 30f
            walls.add(WallSegment(Vec2(midX, lower.inlaneLeftTopY + 18f), Vec2(midX, leftCornerY - 20f), SurfaceMaterial.STEEL_RAIL))
        }
        if (lower.doubleRightInlane) {
            val midX = lower.inlaneRightX - 30f
            walls.add(WallSegment(Vec2(midX, lower.inlaneRightTopY + 18f), Vec2(midX, rightCornerY - 20f), SurfaceMaterial.STEEL_RAIL))
        }

        // Optional classic side rubber cushion variations
        when (lower.leftSideWallStyle) {
            0 -> {
                walls.add(WallSegment(Vec2(18f, 290f), Vec2(42f, 345f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(42f, 345f), Vec2(18f, 395f), SurfaceMaterial.RUBBER_BAND))
            }
            1 -> {
                // Mid-left rebound cushion placed well above the outlane mouth so Kickback exits cleanly!
                walls.add(WallSegment(Vec2(18f, 355f), Vec2(40f, 386f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(40f, 386f), Vec2(18f, 418f), SurfaceMaterial.RUBBER_BAND))
            }
            2 -> {
                walls.add(WallSegment(Vec2(486f, 595f), Vec2(464f, 628f), SurfaceMaterial.RUBBER_BAND))
                walls.add(WallSegment(Vec2(464f, 628f), Vec2(486f, 654f), SurfaceMaterial.RUBBER_BAND))
            }
        }

        walls.addAll(extraWalls)
        return walls
    }

    private fun buildLowerPosts(lower: LowerDeckConfig, accentColor: Int): List<RubberPostDef> {
        val list = mutableListOf(
            RubberPostDef(lower.inlaneLeftX, lower.inlaneLeftTopY - 2f, 5.5f, accentColor),
            RubberPostDef(lower.inlaneRightX, lower.inlaneRightTopY - 2f, 5.5f, accentColor),
            RubberPostDef(42f, 345f, 7.5f, accentColor),
            RubberPostDef(460f, 345f, 7.5f, accentColor)
        )
        if (lower.doubleLeftInlane) {
            list.add(RubberPostDef(lower.inlaneLeftX + 30f, lower.inlaneLeftTopY + 16f, 6.5f, accentColor))
        }
        if (lower.doubleRightInlane) {
            list.add(RubberPostDef(lower.inlaneRightX - 30f, lower.inlaneRightTopY + 16f, 6.5f, accentColor))
        }
        if (lower.centerSavePost) {
            val midX = (lower.leftFlipperX + lower.rightFlipperX) * 0.5f
            val postY = maxOf(lower.leftFlipperY, lower.rightFlipperY) + 74f
            list.add(RubberPostDef(midX, postY, 6.0f, accentColor))
        }
        return list
    }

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
        // Curved wireform space orbit ramp: shoot upper-left -> loops around top -> feeds right inlane cleanly!
        val orbitRamp = RampDef(
            id = "ramp_orbit",
            label = "ÓRBITA UFO",
            entryPos = Vec2(96f, 232f),
            entryRadius = 25f,
            entryDir = Vec2(-0.15f, -0.98f),
            minSpeed = 270f,
            path = listOf(
                Vec2(96f, 232f), Vec2(62f, 150f), Vec2(128f, 66f),
                Vec2(252f, 46f), Vec2(388f, 76f), Vec2(436f, 180f),
                Vec2(432f, 430f), Vec2(432f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 1500,
            color = 0xFF80D8FF.toInt()
        )
        val lower = LowerDeckConfig(
            leftFlipperX = 152f, rightFlipperX = 352f,
            leftFlipperY = 845f, rightFlipperY = 845f, flipperLen = 82f,
            inlaneLeftX = 56f, inlaneRightX = 448f,
            inlaneLeftTopY = 668f, inlaneRightTopY = 668f,
            leftSideWallStyle = 0
        )
        return TableDefinition(
            id = "playpager_classic",
            name = "Playpager Space",
            subtitle = "Clon espacial UFO de Playpager",
            inspiration = "Clon de playpager.com/juego-pinball",
            description = "Basada en la mesa real de Playpager: cohete superior, 5 carriles M-U-L-T-I, 3 bumpers OVNI, rampa orbital wireform y 3 dianas alien.",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.CLASSIC_DOME, lower, extraWalls),
            posts = buildLowerPosts(lower, 0xFFFFD600.toInt()) + topRolloverPosts(dividerXs, 108f, 174f, 0xFF80D8FF.toInt()),
            ramps = listOf(orbitRamp),
            bumpers = listOf(
                PopBumperDef("b1", 196f, 298f, 30f, 560f, 250, "UFO", 0xFFE53935.toInt()),
                PopBumperDef("b2", 316f, 272f, 30f, 560f, 250, "UFO", 0xFFFFB300.toInt()),
                PopBumperDef("b3", 272f, 396f, 31f, 590f, 500, "500", 0xFF43A047.toInt())
            ),
            slingshots = standardSlingshots(),
            dropTargets = listOf(
                DropTargetDef("t1", "classic_bank", Vec2(42f, 435f), Vec2(42f, 472f), 400, 0xFF76FF03.toInt()),
                DropTargetDef("t2", "classic_bank", Vec2(42f, 482f), Vec2(42f, 519f), 400, 0xFF76FF03.toInt()),
                DropTargetDef("t3", "classic_bank", Vec2(42f, 529f), Vec2(42f, 566f), 400, 0xFF76FF03.toInt())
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
            captiveBalls = listOf(
                CaptiveBallDef("cb_ufo", "BOLA CAUTIVA UFO", Vec2(416f, 580f), Vec2(438f, 520f), 400, 1500, true, 0xFFFFD600.toInt())
            ),
            standupTargets = listOf(
                StandupTargetDef("st_pp_kb", "KICKBACK", Vec2(62f, 368f), Vec2(78f, 336f), 450, true, 0xFF00E676.toInt())
            ),
            spinners = listOf(SpinnerDef("sp1", 82f, 255f, 36f, 120)),
            kickback = KickbackDef(40f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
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
                Vec2(170f, 66f), Vec2(76f, 160f), Vec2(70f, 420f), Vec2(70f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 1800,
            color = 0xFFFFD600.toInt()
        )
        // Arcade Retro: octagon top hood + wider faster flippers + steep compact high-kick slingshots + tighter outlanes
        val lower = LowerDeckConfig(
            leftFlipperX = 148f, rightFlipperX = 356f,
            leftFlipperY = 842f, rightFlipperY = 842f, flipperLen = 86f,
            inlaneLeftX = 52f, inlaneRightX = 452f,
            inlaneLeftTopY = 656f, inlaneRightTopY = 656f,
            leftSideWallStyle = 1
        )
        return TableDefinition(
            id = "arcade_retro",
            name = "Arcade Retro",
            subtitle = "Acción rápida + mini-flipper superior",
            inspiration = "Estilo CrazyGames Pinball",
            description = "Cúpula octagonal retro, 4 bumpers en rombo, flippers largos de acción rápida, slingshots compactos potentes y mini-flipper superior derecho.",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.OCTAGON_ARCADE, lower, extraWalls),
            posts = buildLowerPosts(lower, 0xFF00E5FF.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFFFF2E93.toInt()),
            ramps = listOf(jackpotRamp),
            upperFlipper = UpperFlipperDef(Vec2(432f, 515f), length = 54f, isRightSide = true),
            bumpers = listOf(
                PopBumperDef("ab1", 252f, 245f, 25f, 570f, 300, "300", 0xFFFF2E93.toInt()),
                PopBumperDef("ab2", 168f, 330f, 26f, 570f, 300, "300", 0xFF00E5FF.toInt()),
                PopBumperDef("ab3", 336f, 330f, 26f, 570f, 300, "300", 0xFF00E5FF.toInt()),
                PopBumperDef("ab4", 252f, 415f, 27f, 600f, 500, "500", 0xFFFFD600.toInt())
            ),
            slingshots = listOf(
                SlingshotDef("sling_left", Vec2(88f, 668f), Vec2(88f, 742f), Vec2(148f, 774f), 600f, 180),
                SlingshotDef("sling_right", Vec2(416f, 668f), Vec2(416f, 742f), Vec2(356f, 774f), 600f, 180)
            ),
            dropTargets = listOf(
                DropTargetDef("at1", "arcade_left", Vec2(42f, 425f), Vec2(42f, 465f), 450, 0xFF00E5FF.toInt()),
                DropTargetDef("at2", "arcade_left", Vec2(42f, 475f), Vec2(42f, 515f), 450, 0xFF00E5FF.toInt()),
                DropTargetDef("at3", "arcade_left", Vec2(42f, 525f), Vec2(42f, 565f), 450, 0xFF00E5FF.toInt()),
                DropTargetDef("at4", "arcade_right", Vec2(462f, 285f), Vec2(462f, 325f), 450, 0xFFFF2E93.toInt()),
                DropTargetDef("at5", "arcade_right", Vec2(462f, 335f), Vec2(462f, 375f), 450, 0xFFFF2E93.toInt())
            ),
            rollovers = topRollovers(listOf("1", "U", "P")),
            saucers = listOf(
                SaucerDef("as1", 104f, 240f, 19f, Vec2(0.75f, 0.66f), 560f, 1000, true, 0xFFFFD600.toInt())
            ),
            vuks = listOf(
                VukDef("vuk_arcade", "EXPULSOR VUK", 94f, 355f, 19f, 0.48f, "ramp_jackpot", Vec2(0.7f, -0.7f), 640f, 1100, true, false, 0xFF00E5FF.toInt())
            ),
            captiveBalls = listOf(
                CaptiveBallDef("cb_arcade", "BOLA CAUTIVA 1UP", Vec2(98f, 482f), Vec2(82f, 420f), 400, 1600, true, 0xFFFF2E93.toInt())
            ),
            spinners = listOf(SpinnerDef("asp1", 408f, 268f, 36f, 150)),
            kickback = KickbackDef(36f, 820f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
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
            // Angled cyber fins deflecting shots toward center playfield (never back into outlanes!)
            WallSegment(Vec2(156f, 462f), Vec2(128f, 512f), SurfaceMaterial.RUBBER_BAND),
            WallSegment(Vec2(348f, 462f), Vec2(376f, 512f), SurfaceMaterial.RUBBER_BAND)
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
                Vec2(360f, 70f), Vec2(434f, 185f), Vec2(430f, 440f), Vec2(430f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 1600,
            color = 0xFF00F5D4.toInt()
        )
        // Neon Cyber: asymmetric stepped ceiling + wide cyber blade slingshots + taller protective inlanes + double left inlane!
        val lower = LowerDeckConfig(
            leftFlipperX = 152f, rightFlipperX = 352f,
            leftFlipperY = 846f, rightFlipperY = 846f, flipperLen = 80f,
            inlaneLeftX = 54f, inlaneRightX = 446f,
            inlaneLeftTopY = 656f, inlaneRightTopY = 668f,
            doubleLeftInlane = true,
            leftSideWallStyle = 2
        )
        return TableDefinition(
            id = "neon_cyber",
            name = "Neon Cyber",
            subtitle = "Luces neón, Cyber Loop y doble carril",
            inspiration = "Estilo x-oo Neon Pinball",
            description = "Techo asimétrico cyber, rampa Cyber Loop, doble pasillo izquierdo, slingshots estrechos alargados, doble spinner lateral y banco de 4 dianas.",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.ASYMMETRIC_CYBER, lower, extraWalls),
            posts = buildLowerPosts(lower, 0xFFF72585.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFF00F5D4.toInt()),
            ramps = listOf(cyberLoop),
            bumpers = listOf(
                PopBumperDef("nb1", 178f, 275f, 25f, 580f, 350, "350", 0xFF00F5D4.toInt()),
                PopBumperDef("nb2", 326f, 275f, 25f, 580f, 350, "350", 0xFFF72585.toInt()),
                PopBumperDef("nb3", 198f, 392f, 24f, 570f, 400, "400", 0xFF9B5DE5.toInt()),
                PopBumperDef("nb4", 306f, 392f, 24f, 570f, 400, "400", 0xFF00BBF9.toInt())
            ),
            slingshots = listOf(
                SlingshotDef("sling_left", Vec2(114f, 648f), Vec2(114f, 756f), Vec2(166f, 788f), 560f, 160),
                SlingshotDef("sling_right", Vec2(414f, 632f), Vec2(414f, 744f), Vec2(354f, 782f), 560f, 160)
            ),
            dropTargets = listOf(
                DropTargetDef("nt1", "neon_bank", Vec2(42f, 398f), Vec2(42f, 434f), 400, 0xFF00F5D4.toInt()),
                DropTargetDef("nt2", "neon_bank", Vec2(42f, 442f), Vec2(42f, 478f), 400, 0xFFF72585.toInt()),
                DropTargetDef("nt3", "neon_bank", Vec2(42f, 486f), Vec2(42f, 522f), 400, 0xFF00F5D4.toInt()),
                DropTargetDef("nt4", "neon_bank", Vec2(42f, 530f), Vec2(42f, 566f), 400, 0xFFF72585.toInt())
            ),
            rollovers = topRollovers(listOf("N", "E", "O")),
            saucers = listOf(
                SaucerDef("ns1", 252f, 508f, 18f, Vec2(0.0f, -1.0f), 600f, 800, true, 0xFF00F5D4.toInt())
            ),
            vuks = listOf(
                VukDef("vuk_cyber", "VUK CYBER", 412f, 385f, 19f, 0.48f, "ramp_cyber", Vec2(-0.7f, -0.7f), 660f, 1200, true, false, 0xFFF72585.toInt())
            ),
            standupTargets = listOf(
                StandupTargetDef("st_nc_1", "REARM", Vec2(448f, 442f), Vec2(464f, 476f), 500, true, 0xFF00F5D4.toInt())
            ),
            spinners = listOf(
                SpinnerDef("nsp1", 86f, 265f, 34f, 150),
                SpinnerDef("nsp2", 418f, 265f, 34f, 150)
            ),
            kickback = KickbackDef(36f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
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
                Vec2(325f, 82f), Vec2(430f, 178f), Vec2(427f, 430f), Vec2(427f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 2000,
            color = 0xFFFF3D57.toInt()
        )
        // Espacio 4D: upper orbital guide rail + asymmetric staggered flippers & slingshots!
        val lower = LowerDeckConfig(
            leftFlipperX = 148f, rightFlipperX = 352f,
            leftFlipperY = 842f, rightFlipperY = 852f, flipperLen = 82f,
            inlaneLeftX = 58f, inlaneRightX = 444f,
            inlaneLeftTopY = 678f, inlaneRightTopY = 652f,
            leftSideWallStyle = 3
        )
        return TableDefinition(
            id = "space_4d",
            name = "Espacio 4D",
            subtitle = "Rampa roja 4D + portales + mini-flipper",
            inspiration = "Clon de x-oo 4D Pinball",
            description = "Órbita superior guiada, flippers ligeramente escalonados, slingshots asimétricos, rampa roja 4D, 2 portales enlazados y mini-flipper izquierdo.",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.WARP_LOOP, lower, extraWalls),
            posts = buildLowerPosts(lower, 0xFF18FFFF.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFFB388FF.toInt()),
            ramps = listOf(red4DRamp),
            upperFlipper = UpperFlipperDef(Vec2(72f, 540f), length = 54f, isRightSide = false),
            bumpers = listOf(
                PopBumperDef("sb1", 252f, 278f, 30f, 580f, 400, "400", 0xFFFFAB00.toInt()),
                PopBumperDef("sb2", 164f, 378f, 24f, 560f, 300, "300", 0xFF7C4DFF.toInt()),
                PopBumperDef("sb3", 340f, 378f, 24f, 560f, 300, "300", 0xFF18FFFF.toInt())
            ),
            slingshots = listOf(
                SlingshotDef("sling_left", Vec2(92f, 668f), Vec2(92f, 750f), Vec2(150f, 780f), 550f, 150),
                SlingshotDef("sling_right", Vec2(410f, 628f), Vec2(410f, 748f), Vec2(342f, 786f), 570f, 180)
            ),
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
            vuks = listOf(
                VukDef("vuk_4d", "VUK HIPERESPACIO", 96f, 340f, 19f, 0.48f, "ramp_4d", Vec2(0.7f, -0.7f), 640f, 1200, true, false, 0xFF18FFFF.toInt())
            ),
            captiveBalls = listOf(
                CaptiveBallDef("cb_warp", "BOLA CAUTIVA 4D", Vec2(406f, 405f), Vec2(428f, 340f), 450, 1750, true, 0xFFE040FB.toInt())
            ),
            kickback = KickbackDef(38f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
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
                Vec2(330f, 70f), Vec2(438f, 175f), Vec2(436f, 440f), Vec2(436f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 1500,
            color = 0xFF48CAE4.toInt()
        )
        // Safari Zoo: jungle canyon brow + wide flared slingshots + narrow forgiving outlanes + center save post!
        val lower = LowerDeckConfig(
            leftFlipperX = 148f, rightFlipperX = 356f,
            leftFlipperY = 846f, rightFlipperY = 846f, flipperLen = 84f,
            inlaneLeftX = 50f, inlaneRightX = 454f,
            inlaneLeftTopY = 655f, inlaneRightTopY = 655f,
            leftSideWallStyle = 3,
            centerSavePost = true
        )
        return TableDefinition(
            id = "safari_zoo",
            name = "Safari Zoo",
            subtitle = "Cañón selvático + poste central + 5 bumpers",
            inspiration = "Estilo x-oo Zoo Pinball",
            description = "Perímetro selvático asimétrico, 5 bumpers tótem, poste central salvabolas entre flippers, slingshots anchos y rampa de la cascada.",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.CANYON_CURVE, lower, extraWalls),
            posts = buildLowerPosts(lower, 0xFFE9C46A.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFFF4A261.toInt()),
            ramps = listOf(waterfallRamp),
            bumpers = listOf(
                PopBumperDef("zb1", 172f, 282f, 22f, 540f, 250, "250", 0xFFE76F51.toInt()),
                PopBumperDef("zb2", 252f, 248f, 24f, 560f, 350, "350", 0xFFE9C46A.toInt()),
                PopBumperDef("zb3", 332f, 282f, 22f, 540f, 250, "250", 0xFFF4A261.toInt()),
                PopBumperDef("zb4", 205f, 378f, 23f, 550f, 300, "300", 0xFF52B788.toInt()),
                PopBumperDef("zb5", 299f, 378f, 23f, 550f, 300, "300", 0xFF52B788.toInt())
            ),
            slingshots = listOf(
                SlingshotDef("sling_left", Vec2(86f, 646f), Vec2(86f, 738f), Vec2(166f, 774f), 520f, 150),
                SlingshotDef("sling_right", Vec2(418f, 646f), Vec2(418f, 738f), Vec2(338f, 774f), 520f, 150)
            ),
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
            vuks = listOf(
                VukDef("vuk_zoo", "EXPULSOR CASCADA", 412f, 368f, 19f, 0.50f, "ramp_waterfall", Vec2(-0.8f, -0.6f), 640f, 1100, true, false, 0xFF48CAE4.toInt())
            ),
            captiveBalls = listOf(
                CaptiveBallDef("cb_zoo", "BOLA CAUTIVA ZOO", Vec2(94f, 486f), Vec2(74f, 422f), 400, 1500, true, 0xFFE9C46A.toInt())
            ),
            kickback = KickbackDef(34f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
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
                Vec2(145f, 76f), Vec2(76f, 190f), Vec2(75f, 440f), Vec2(75f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 1750,
            color = 0xFF29B6F6.toInt()
        )
        // Rescate / Fuego: pitched firehouse roof + double right inlane + heavy angled slingshots!
        val lower = LowerDeckConfig(
            leftFlipperX = 152f, rightFlipperX = 352f,
            leftFlipperY = 846f, rightFlipperY = 846f, flipperLen = 81f,
            inlaneLeftX = 58f, inlaneRightX = 450f,
            inlaneLeftTopY = 674f, inlaneRightTopY = 642f,
            doubleRightInlane = true,
            leftSideWallStyle = 1
        )
        return TableDefinition(
            id = "firefighter_rescue",
            name = "Rescate / Fuego",
            subtitle = "Tejado parque + doble carril derecho",
            inspiration = "Estilo x-oo Firefighter Pinball",
            description = "Techo inclinado de estación, doble carril interior derecho, slingshots asimétricos, rampa de agua 911 y doble banco de dianas.",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.FIREHOUSE_GABLE, lower, extraWalls),
            posts = buildLowerPosts(lower, 0xFFFFD600.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFFFF6D00.toInt()),
            ramps = listOf(waterRamp),
            bumpers = listOf(
                PopBumperDef("fb1", 180f, 272f, 26f, 580f, 300, "300", 0xFFEF233C.toInt()),
                PopBumperDef("fb2", 324f, 272f, 26f, 580f, 300, "300", 0xFFFF6D00.toInt()),
                PopBumperDef("fb3", 180f, 386f, 25f, 570f, 350, "350", 0xFFFFAB40.toInt()),
                PopBumperDef("fb4", 324f, 386f, 25f, 570f, 350, "350", 0xFFEF233C.toInt())
            ),
            slingshots = listOf(
                SlingshotDef("sling_left", Vec2(92f, 646f), Vec2(92f, 748f), Vec2(160f, 782f), 560f, 160),
                SlingshotDef("sling_right", Vec2(390f, 652f), Vec2(390f, 756f), Vec2(336f, 788f), 560f, 160)
            ),
            dropTargets = listOf(
                DropTargetDef("ft1", "fire_left", Vec2(42f, 425f), Vec2(42f, 465f), 450, 0xFFFF6D00.toInt()),
                DropTargetDef("ft2", "fire_left", Vec2(42f, 475f), Vec2(42f, 515f), 450, 0xFFFF6D00.toInt()),
                DropTargetDef("ft3", "fire_left", Vec2(42f, 525f), Vec2(42f, 565f), 450, 0xFFFFD600.toInt()),
                DropTargetDef("ft4", "fire_right", Vec2(462f, 455f), Vec2(462f, 495f), 450, 0xFFFF6D00.toInt()),
                DropTargetDef("ft5", "fire_right", Vec2(462f, 505f), Vec2(462f, 545f), 450, 0xFFFF6D00.toInt()),
                DropTargetDef("ft6", "fire_right", Vec2(462f, 555f), Vec2(462f, 595f), 450, 0xFFFFD600.toInt())
            ),
            rollovers = topRollovers(listOf("9", "1", "1")),
            saucers = listOf(
                SaucerDef("fs1", 252f, 330f, 18f, Vec2(0.0f, -1.0f), 600f, 950, true, 0xFFFFD600.toInt())
            ),
            vuks = listOf(
                VukDef("vuk_fire", "VUK HIDRANTE", 96f, 362f, 19f, 0.48f, "ramp_water", Vec2(0.8f, -0.6f), 650f, 1150, true, false, 0xFF29B6F6.toInt())
            ),
            standupTargets = listOf(
                StandupTargetDef("st_fire_kb", "KICKBACK", Vec2(404f, 355f), Vec2(420f, 390f), 500, true, 0xFFFFD600.toInt())
            ),
            spinners = listOf(SpinnerDef("fsp1", 92f, 255f, 36f, 150)),
            kickback = KickbackDef(38f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
        )
    }

    // =========================================================================
    // 7. CASTILLO DRÁCULA (INSPIRADA EN SLOT SHOTS: DRACULA)
    //    Doble rampa cruzada a 2 alturas, cripta subterránea, planos inclinados,
    //    islas góticas, ataúd Bash Toy y mini-flipper superior.
    // =========================================================================
    private fun buildDraculaCastle(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF1A060E.toInt(),
            bgBottom = 0xFF0B0510.toInt(),
            cabinetOuter = 0xFF26121A.toInt(),
            railColor = 0xFFB0BEC5.toInt(),
            railGlow = 0xFFFF1744.toInt(),
            accentPrimary = 0xFFFF1744.toInt(),
            accentSecondary = 0xFFE0B0FF.toInt(),
            flipperColor = 0xFFD50000.toInt(),
            flipperActiveColor = 0xFFFFD600.toInt(),
            slingshotFill = 0xFF3E0A16.toInt(),
            slingshotStroke = 0xFFFF5252.toInt(),
            laneGuideColor = 0xFFCE93D8.toInt(),
            artworkTint = 0x28FF1744
        )
        val extraWalls = topRolloverDividers()
        val islands = listOf(
            PlayfieldIslandDef(
                id = "drac_isl_left",
                points = listOf(Vec2(102f, 430f), Vec2(142f, 465f), Vec2(126f, 520f), Vec2(88f, 488f)),
                fillColor = 0xFF2B0B17.toInt(),
                strokeColor = 0xFFFF5252.toInt()
            ),
            PlayfieldIslandDef(
                id = "drac_isl_right",
                points = listOf(Vec2(402f, 430f), Vec2(416f, 488f), Vec2(378f, 520f), Vec2(362f, 465f)),
                fillColor = 0xFF2B0B17.toInt(),
                strokeColor = 0xFFE0B0FF.toInt()
            )
        )
        val slopes = listOf(
            SlopeZoneDef(
                id = "drac_slope_left",
                label = "PENDIENTE CRIPTA",
                x = 128f, y = 570f, width = 94f, height = 74f,
                forceX = 360f, forceY = -210f,
                peakHeight = 0.17f,
                color = 0xFFFF1744.toInt()
            ),
            SlopeZoneDef(
                id = "drac_slope_right",
                label = "ALTAR GÓTICO",
                x = 376f, y = 570f, width = 94f, height = 74f,
                forceX = -360f, forceY = -210f,
                peakHeight = 0.17f,
                color = 0xFFE040FB.toInt()
            )
        )
        val sinkholes = listOf(
            // Subterranean crypt tunnel: enters upper-left, travels underground, erupts at mid-right!
            SinkholeDef(
                id = "drac_crypt",
                label = "TÚNEL CRIPTA",
                x = 92f, y = 262f, radius = 21f,
                exitX = 412f, exitY = 362f,
                exitDir = Vec2(-0.82f, 0.57f), exitSpeed = 620f,
                holdDuration = 0.72f, points = 1500, triggersMultiball = false,
                color = 0xFFE040FB.toInt()
            ),
            // Blood Vault VUK: swallows ball & pops back out triggering Multiball!
            SinkholeDef(
                id = "drac_vault",
                label = "FOSO SANGRE",
                x = 414f, y = 248f, radius = 20f,
                exitX = 414f, exitY = 248f,
                exitDir = Vec2(-0.72f, 0.69f), exitSpeed = 640f,
                holdDuration = 0.60f, points = 1800, triggersMultiball = true,
                color = 0xFFFF1744.toInt()
            )
        )
        val highCryptRamp = RampDef(
            id = "ramp_drac_high",
            label = "PUENTE DRÁCULA",
            entryPos = Vec2(106f, 340f),
            entryRadius = 25f,
            entryDir = Vec2(-0.08f, -0.99f),
            minSpeed = 250f,
            path = listOf(
                Vec2(106f, 340f), Vec2(72f, 165f), Vec2(165f, 64f),
                Vec2(325f, 70f), Vec2(426f, 175f), Vec2(423f, 445f), Vec2(423f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 2200,
            color = 0xFFFF1744.toInt(),
            peakElevation = 0.64f
        )
        val towerRamp = RampDef(
            id = "ramp_drac_mid",
            label = "TORRE NOCTURNA",
            entryPos = Vec2(394f, 315f),
            entryRadius = 24f,
            entryDir = Vec2(0.10f, -0.99f),
            minSpeed = 250f,
            path = listOf(
                Vec2(394f, 315f), Vec2(370f, 175f), Vec2(252f, 108f),
                Vec2(120f, 185f), Vec2(81f, 430f), Vec2(81f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 1750,
            color = 0xFFCE93D8.toInt(),
            peakElevation = 0.36f
        )
        // Castillo Drácula: pointed Gothic cathedral arch + wider tournament outlanes + sharp gothic fangs slingshots!
        val lower = LowerDeckConfig(
            leftFlipperX = 152f, rightFlipperX = 352f,
            leftFlipperY = 846f, rightFlipperY = 846f, flipperLen = 82f,
            inlaneLeftX = 64f, inlaneRightX = 440f,
            inlaneLeftTopY = 656f, inlaneRightTopY = 678f,
            leftSideWallStyle = 3
        )
        return TableDefinition(
            id = "dracula_castle",
            name = "Castillo Drácula",
            subtitle = "Arco gótico + 2 rampas cruzadas + cripta",
            inspiration = "Inspirada en Slot Shots: Dracula",
            description = "Arco gótico apuntado, doble rampa cruzada a 2 alturas, túnel subterráneo, slingshots asimétricos estilo colmillo, planos inclinados y ataúd Bash Toy.",
            typology = "Multinivel / Rampas",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.GOTHIC_ARCH, lower, extraWalls),
            islands = islands,
            slopeZones = slopes,
            sinkholes = sinkholes,
            posts = buildLowerPosts(lower, 0xFFFF1744.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFFE0B0FF.toInt()),
            ramps = listOf(highCryptRamp, towerRamp),
            upperFlipper = UpperFlipperDef(Vec2(430f, 522f), length = 54f, isRightSide = true),
            bashToy = BashToyDef("bt_coffin", "ATAÚD", 252f, 442f, 74f, 32f, 3, 750, 4500, 0xFFFF1744.toInt()),
            bumpers = listOf(
                PopBumperDef("db1", 196f, 258f, 24f, 580f, 350, "BAT", 0xFFFF1744.toInt()),
                PopBumperDef("db2", 308f, 258f, 24f, 580f, 350, "BAT", 0xFFAB47BC.toInt()),
                PopBumperDef("db3", 252f, 345f, 26f, 600f, 500, "666", 0xFFD50000.toInt())
            ),
            slingshots = listOf(
                SlingshotDef("sling_left", Vec2(98f, 634f), Vec2(98f, 752f), Vec2(154f, 782f), 580f, 175),
                SlingshotDef("sling_right", Vec2(406f, 666f), Vec2(406f, 752f), Vec2(346f, 782f), 580f, 175)
            ),
            dropTargets = listOf(
                DropTargetDef("dt1", "drac_bank", Vec2(42f, 422f), Vec2(42f, 462f), 500, 0xFFFF1744.toInt()),
                DropTargetDef("dt2", "drac_bank", Vec2(42f, 472f), Vec2(42f, 512f), 500, 0xFFE040FB.toInt()),
                DropTargetDef("dt3", "drac_bank", Vec2(42f, 522f), Vec2(42f, 562f), 500, 0xFFFF1744.toInt())
            ),
            rollovers = topRollovers(listOf("B", "A", "T")),
            vuks = listOf(
                VukDef("vuk_drac", "VUK TORRE", 162f, 388f, 19f, 0.50f, "ramp_drac_high", Vec2(0.6f, -0.8f), 660f, 1300, true, false, 0xFFFF1744.toInt())
            ),
            captiveBalls = listOf(
                CaptiveBallDef("cb_drac", "ESTACA CAUTIVA", Vec2(426f, 444f), Vec2(446f, 382f), 450, 1800, true, 0xFFFF5252.toInt())
            ),
            spinners = listOf(SpinnerDef("dsp1", 142f, 245f, 34f, 160)),
            kickback = KickbackDef(42f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
        )
    }

    // =========================================================================
    // 8. KRAKEN PIRATA (INSPIRADA EN SLOT SHOTS: KRAKEN)
    //    Remolino magnético central, 2 rampas navales, agujeros de tesoro y abismo,
    //    cubierta inclinada, arrecifes esculpidos y Bash Toy del Kraken.
    // =========================================================================
    private fun buildKrakenPirate(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF04222E.toInt(),
            bgBottom = 0xFF0A141E.toInt(),
            cabinetOuter = 0xFF3E2723.toInt(),
            railColor = 0xFFFFCA28.toInt(),
            railGlow = 0xFF00E5FF.toInt(),
            accentPrimary = 0xFF00E5FF.toInt(),
            accentSecondary = 0xFFFFCA28.toInt(),
            flipperColor = 0xFFFFB300.toInt(),
            flipperActiveColor = 0xFF00E5FF.toInt(),
            slingshotFill = 0xFF0D3B4C.toInt(),
            slingshotStroke = 0xFFFFCA28.toInt(),
            laneGuideColor = 0xFF4DD0E1.toInt(),
            artworkTint = 0x2600E5FF
        )
        val extraWalls = topRolloverDividers()
        val islands = listOf(
            PlayfieldIslandDef(
                id = "krak_reef_l",
                points = listOf(Vec2(90f, 385f), Vec2(138f, 412f), Vec2(124f, 472f), Vec2(78f, 442f)),
                fillColor = 0xFF0B3C49.toInt(),
                strokeColor = 0xFF00E5FF.toInt()
            ),
            PlayfieldIslandDef(
                id = "krak_reef_r",
                points = listOf(Vec2(414f, 385f), Vec2(426f, 442f), Vec2(380f, 472f), Vec2(366f, 412f)),
                fillColor = 0xFF0B3C49.toInt(),
                strokeColor = 0xFFFFCA28.toInt()
            )
        )
        val slopes = listOf(
            SlopeZoneDef(
                id = "krak_deck_left",
                label = "CUBIERTA BABOR",
                x = 122f, y = 552f, width = 92f, height = 82f,
                forceX = 410f, forceY = -140f,
                peakHeight = 0.18f,
                color = 0xFFFFCA28.toInt()
            ),
            SlopeZoneDef(
                id = "krak_deck_right",
                label = "CUBIERTA ESTRIBOR",
                x = 382f, y = 552f, width = 92f, height = 82f,
                forceX = -410f, forceY = -140f,
                peakHeight = 0.18f,
                color = 0xFF00E5FF.toInt()
            )
        )
        val sinkholes = listOf(
            // Treasure chest sinkhole -> underground cannon shot out the right side!
            SinkholeDef(
                id = "krak_chest",
                label = "COFRE SUBTERRÁNEO",
                x = 88f, y = 248f, radius = 21f,
                exitX = 416f, exitY = 500f,
                exitDir = Vec2(-0.85f, -0.52f), exitSpeed = 660f,
                holdDuration = 0.70f, points = 1600, triggersMultiball = true,
                color = 0xFFFFCA28.toInt()
            ),
            // Abyssal pit -> launches straight up into bumpers
            SinkholeDef(
                id = "krak_abyss",
                label = "ABISMO KRAKEN",
                x = 416f, y = 248f, radius = 20f,
                exitX = 416f, exitY = 248f,
                exitDir = Vec2(-0.80f, 0.60f), exitSpeed = 600f,
                holdDuration = 0.58f, points = 1250, triggersMultiball = false,
                color = 0xFF00E5FF.toInt()
            )
        )
        val plankRamp = RampDef(
            id = "ramp_krak_plank",
            label = "CUBIERTA ALTA",
            entryPos = Vec2(114f, 326f),
            entryRadius = 25f,
            entryDir = Vec2(-0.10f, -0.99f),
            minSpeed = 250f,
            path = listOf(
                Vec2(114f, 326f), Vec2(68f, 152f), Vec2(180f, 56f),
                Vec2(345f, 66f), Vec2(414f, 185f), Vec2(406f, 440f), Vec2(406f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 2000,
            color = 0xFFFFCA28.toInt(),
            peakElevation = 0.62f
        )
        val cannonRamp = RampDef(
            id = "ramp_krak_cannon",
            label = "CAÑÓN PIRATA",
            entryPos = Vec2(390f, 322f),
            entryRadius = 24f,
            entryDir = Vec2(0.10f, -0.99f),
            minSpeed = 250f,
            path = listOf(
                Vec2(390f, 322f), Vec2(382f, 162f), Vec2(252f, 96f),
                Vec2(112f, 168f), Vec2(98f, 435f), Vec2(98f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 1800,
            color = 0xFF00E5FF.toInt(),
            peakElevation = 0.36f
        )
        // Kraken Pirata: galleon stern top + twin double inlanes (left & right!) + compact cannon slingshots + longer flippers!
        val lower = LowerDeckConfig(
            leftFlipperX = 148f, rightFlipperX = 356f,
            leftFlipperY = 846f, rightFlipperY = 846f, flipperLen = 86f,
            inlaneLeftX = 52f, inlaneRightX = 452f,
            inlaneLeftTopY = 654f, inlaneRightTopY = 648f,
            doubleLeftInlane = true, doubleRightInlane = true,
            leftSideWallStyle = 3
        )
        return TableDefinition(
            id = "kraken_pirate",
            name = "Kraken Pirata",
            subtitle = "Popa de galeón + doble pasillo + vórtice",
            inspiration = "Inspirada en Slot Shots: Kraken",
            description = "Popa cuadrada de galeón, doble carril interior a babor y estribor, slingshots de cañón compactos, vórtice magnético, 2 rampas y jefe Kraken.",
            typology = "Multinivel / Rampas",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.GALLEON_STERN, lower, extraWalls),
            islands = islands,
            slopeZones = slopes,
            sinkholes = sinkholes,
            posts = buildLowerPosts(lower, 0xFFFFCA28.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFF00E5FF.toInt()),
            ramps = listOf(plankRamp, cannonRamp),
            bashToy = BashToyDef("bt_kraken", "KRAKEN", 252f, 412f, 76f, 32f, 4, 700, 5000, 0xFF00E5FF.toInt()),
            magnet = MagnetDef("mag_whirlpool", 252f, 540f, 54f, 460f, 0xFF00E5FF.toInt()),
            bumpers = listOf(
                PopBumperDef("kb1", 184f, 255f, 23f, 560f, 300, "ORO", 0xFFFFCA28.toInt()),
                PopBumperDef("kb2", 320f, 255f, 23f, 560f, 300, "ORO", 0xFFFFCA28.toInt()),
                PopBumperDef("kb3", 252f, 316f, 25f, 590f, 450, "500", 0xFF00E5FF.toInt())
            ),
            slingshots = listOf(
                SlingshotDef("sling_left", Vec2(114f, 672f), Vec2(114f, 750f), Vec2(166f, 780f), 580f, 175),
                SlingshotDef("sling_right", Vec2(390f, 672f), Vec2(390f, 750f), Vec2(338f, 780f), 580f, 175)
            ),
            dropTargets = listOf(
                DropTargetDef("kt1", "pirate_bank", Vec2(462f, 462f), Vec2(462f, 502f), 450, 0xFFFFCA28.toInt()),
                DropTargetDef("kt2", "pirate_bank", Vec2(462f, 512f), Vec2(462f, 552f), 450, 0xFF00E5FF.toInt()),
                DropTargetDef("kt3", "pirate_bank", Vec2(462f, 562f), Vec2(462f, 602f), 450, 0xFFFFCA28.toInt())
            ),
            rollovers = topRollovers(listOf("R", "U", "M")),
            vuks = listOf(
                VukDef("vuk_krak", "CAÑÓN VUK", 342f, 376f, 19f, 0.50f, "ramp_krak_cannon", Vec2(-0.6f, -0.8f), 680f, 1350, true, false, 0xFFFFCA28.toInt())
            ),
            captiveBalls = listOf(
                CaptiveBallDef("cb_krak", "BALA CAUTIVA", Vec2(74f, 535f), Vec2(58f, 468f), 450, 1800, true, 0xFF00E5FF.toInt())
            ),
            spinners = listOf(SpinnerDef("ksp1", 72f, 315f, 34f, 150)),
            kickback = KickbackDef(36f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
        )
    }

    // =========================================================================
    // 9. SLOT SHOTS VEGAS (INSPIRADA EN SLOT SHOTS: SLOT SHOTZ)
    //    Doble rampa VIP/777, bóveda subterránea, ruleta magnética, planos
    //    inclinados de casino, rodillo 777 Bash Toy y mini-flipper izquierdo.
    // =========================================================================
    private fun buildSlotShotsVegas(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF1A072E.toInt(),
            bgBottom = 0xFF08241C.toInt(),
            cabinetOuter = 0xFF2B133D.toInt(),
            railColor = 0xFFFFD740.toInt(),
            railGlow = 0xFFFFD740.toInt(),
            accentPrimary = 0xFFFFD740.toInt(),
            accentSecondary = 0xFFFF2E93.toInt(),
            flipperColor = 0xFFFF1744.toInt(),
            flipperActiveColor = 0xFFFFD740.toInt(),
            slingshotFill = 0xFF3A0C4E.toInt(),
            slingshotStroke = 0xFFFFD740.toInt(),
            laneGuideColor = 0xFF69F0AE.toInt(),
            artworkTint = 0x26FFD740
        )
        val extraWalls = topRolloverDividers()
        val islands = listOf(
            PlayfieldIslandDef(
                id = "vegas_isl_l",
                points = listOf(Vec2(114f, 392f), Vec2(154f, 430f), Vec2(132f, 480f), Vec2(94f, 444f)),
                fillColor = 0xFF360B4A.toInt(),
                strokeColor = 0xFFFFD740.toInt()
            ),
            PlayfieldIslandDef(
                id = "vegas_isl_r",
                points = listOf(Vec2(390f, 392f), Vec2(410f, 444f), Vec2(372f, 480f), Vec2(350f, 430f)),
                fillColor = 0xFF0B3D2E.toInt(),
                strokeColor = 0xFF69F0AE.toInt()
            )
        )
        val slopes = listOf(
            // Uphill coin-ramp leading into central 777 Bash Toy / Jackpot!
            SlopeZoneDef(
                id = "vegas_hill_center",
                label = "RAMPA MONEDAS",
                x = 252f, y = 515f, width = 104f, height = 74f,
                forceX = 0f, forceY = 260f,
                peakHeight = 0.16f,
                color = 0xFFFFD740.toInt()
            ),
            // Banked right casino lane feeding left upper flipper
            SlopeZoneDef(
                id = "vegas_bank_right",
                label = "DESVÍO VIP",
                x = 404f, y = 562f, width = 82f, height = 76f,
                forceX = -380f, forceY = -120f,
                peakHeight = 0.15f,
                color = 0xFFFF2E93.toInt()
            )
        )
        val sinkholes = listOf(
            // Subway vault from right jackpot pocket to left return!
            SinkholeDef(
                id = "vegas_vault",
                label = "BÓVEDA VIP",
                x = 414f, y = 268f, radius = 21f,
                exitX = 96f, exitY = 342f,
                exitDir = Vec2(0.84f, 0.54f), exitSpeed = 620f,
                holdDuration = 0.68f, points = 1750, triggersMultiball = true,
                color = 0xFFFFD740.toInt()
            ),
            SinkholeDef(
                id = "vegas_bonus",
                label = "JACKPOT HOLE",
                x = 252f, y = 215f, radius = 19f,
                exitX = 252f, exitY = 215f,
                exitDir = Vec2(0.18f, 0.98f), exitSpeed = 580f,
                holdDuration = 0.55f, points = 2000, triggersMultiball = false,
                color = 0xFF69F0AE.toInt()
            )
        )
        val ramp777 = RampDef(
            id = "ramp_vegas_777",
            label = "RAMPA 777",
            entryPos = Vec2(96f, 245f),
            entryRadius = 25f,
            entryDir = Vec2(-0.10f, -0.99f),
            minSpeed = 255f,
            path = listOf(
                Vec2(96f, 245f), Vec2(66f, 138f), Vec2(175f, 56f),
                Vec2(345f, 64f), Vec2(434f, 180f), Vec2(432f, 440f), Vec2(432f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 2400,
            color = 0xFFFFD740.toInt(),
            peakElevation = 0.64f
        )
        val rampVip = RampDef(
            id = "ramp_vegas_vip",
            label = "CARRIL VIP",
            entryPos = Vec2(398f, 348f),
            entryRadius = 24f,
            entryDir = Vec2(0.12f, -0.99f),
            minSpeed = 250f,
            path = listOf(
                Vec2(398f, 348f), Vec2(376f, 178f), Vec2(252f, 102f),
                Vec2(116f, 182f), Vec2(72f, 440f), Vec2(72f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 1900,
            color = 0xFFFF2E93.toInt(),
            peakElevation = 0.38f
        )
        // Slot Shots Vegas: wide marquee dome + tournament center save post + wide casino slingshots + wide skill gap!
        val lower = LowerDeckConfig(
            leftFlipperX = 146f, rightFlipperX = 358f,
            leftFlipperY = 844f, rightFlipperY = 844f, flipperLen = 85f,
            inlaneLeftX = 56f, inlaneRightX = 448f,
            inlaneLeftTopY = 660f, inlaneRightTopY = 660f,
            leftSideWallStyle = 3,
            centerSavePost = true
        )
        return TableDefinition(
            id = "slot_shots_vegas",
            name = "Slot Shots Vegas",
            subtitle = "Marquesina Vegas + rampas 777 + poste central",
            inspiration = "Inspirada en Slot Shots: Slot Shotz",
            description = "Marquesina casino, flippers anchos con poste central, slingshots amplios dorados, rampas 777/VIP, bóveda subterránea, ruleta magnética y rodillo 777.",
            typology = "Multinivel / Rampas",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.VEGAS_MARQUEE, lower, extraWalls),
            islands = islands,
            slopeZones = slopes,
            sinkholes = sinkholes,
            posts = buildLowerPosts(lower, 0xFFFFD740.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFF69F0AE.toInt()),
            ramps = listOf(ramp777, rampVip),
            upperFlipper = UpperFlipperDef(Vec2(74f, 540f), length = 54f, isRightSide = false),
            bashToy = BashToyDef("bt_slots", "SLOTS 777", 252f, 412f, 78f, 32f, 3, 800, 5000, 0xFFFFD740.toInt()),
            magnet = MagnetDef("mag_roulette", 252f, 622f, 48f, 410f, 0xFF69F0AE.toInt()),
            bumpers = listOf(
                PopBumperDef("vb1", 174f, 298f, 24f, 580f, 400, "777", 0xFFFF2E93.toInt()),
                PopBumperDef("vb2", 330f, 298f, 24f, 580f, 400, "777", 0xFFFFD740.toInt()),
                PopBumperDef("vb3", 252f, 322f, 24f, 590f, 500, "BAR", 0xFF69F0AE.toInt())
            ),
            slingshots = listOf(
                SlingshotDef("sling_left", Vec2(88f, 654f), Vec2(88f, 738f), Vec2(166f, 774f), 550f, 200),
                SlingshotDef("sling_right", Vec2(416f, 654f), Vec2(416f, 738f), Vec2(338f, 774f), 550f, 200)
            ),
            dropTargets = listOf(
                DropTargetDef("vt1", "vegas_777", Vec2(462f, 445f), Vec2(462f, 485f), 500, 0xFFFFD740.toInt()),
                DropTargetDef("vt2", "vegas_777", Vec2(462f, 495f), Vec2(462f, 535f), 500, 0xFFFF2E93.toInt()),
                DropTargetDef("vt3", "vegas_777", Vec2(462f, 545f), Vec2(462f, 585f), 500, 0xFF69F0AE.toInt())
            ),
            rollovers = topRollovers(listOf("7", "7", "7")),
            vuks = listOf(
                VukDef("vuk_vegas", "EXPULSOR VIP", 164f, 495f, 19f, 0.48f, "ramp_vegas_777", Vec2(0.5f, -0.85f), 680f, 1400, true, false, 0xFFFFD740.toInt())
            ),
            captiveBalls = listOf(
                CaptiveBallDef("cb_vegas", "CAUTIVA 777", Vec2(336f, 515f), Vec2(364f, 456f), 500, 2000, true, 0xFFFF2E93.toInt())
            ),
            standupTargets = listOf(
                StandupTargetDef("st_veg_kb", "KICKBACK", Vec2(56f, 385f), Vec2(74f, 418f), 550, true, 0xFF69F0AE.toInt())
            ),
            spinners = listOf(SpinnerDef("vsp1", 408f, 240f, 34f, 180)),
            kickback = KickbackDef(38f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
        )
    }

    // =========================================================================
    // 10. TUMBA EMBRUJADA (INSPIRADA EN SLOT SHOTS: TOMB)
    //     3 planos inclinados de pirámide, catacumbas enlazadas bajo el tablero,
    //     puente elevado del Faraón, vórtice maldito y mini-flipper superior.
    // =========================================================================
    private fun buildHauntedTomb(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF261A0A.toInt(),
            bgBottom = 0xFF140C1E.toInt(),
            cabinetOuter = 0xFF3E2C16.toInt(),
            railColor = 0xFFFFB74D.toInt(),
            railGlow = 0xFF76FF03.toInt(),
            accentPrimary = 0xFF76FF03.toInt(),
            accentSecondary = 0xFFFFB74D.toInt(),
            flipperColor = 0xFFFFA726.toInt(),
            flipperActiveColor = 0xFF76FF03.toInt(),
            slingshotFill = 0xFF332110.toInt(),
            slingshotStroke = 0xFF76FF03.toInt(),
            laneGuideColor = 0xFFFFCC80.toInt(),
            artworkTint = 0x2676FF03
        )
        val extraWalls = topRolloverDividers()
        val islands = listOf(
            PlayfieldIslandDef(
                id = "tomb_pyra_l",
                points = listOf(Vec2(120f, 340f), Vec2(162f, 378f), Vec2(114f, 404f)),
                fillColor = 0xFF4A3418.toInt(),
                strokeColor = 0xFFFFB74D.toInt()
            ),
            PlayfieldIslandDef(
                id = "tomb_pyra_r",
                points = listOf(Vec2(384f, 340f), Vec2(390f, 404f), Vec2(342f, 378f)),
                fillColor = 0xFF4A3418.toInt(),
                strokeColor = 0xFF76FF03.toInt()
            )
        )
        val slopes = listOf(
            // Central steep pyramid step (uphill climb toward Pharaoh Bash Toy & Altar!)
            SlopeZoneDef(
                id = "tomb_pyramid_step",
                label = "ESCALÓN PIRÁMIDE",
                x = 252f, y = 515f, width = 122f, height = 84f,
                forceX = 0f, forceY = 340f,
                peakHeight = 0.21f,
                color = 0xFFFFB74D.toInt()
            ),
            // Left catacomb bank pushing shots across toward upper-right flipper
            SlopeZoneDef(
                id = "tomb_slope_l",
                label = "RAMPA ARENA",
                x = 104f, y = 556f, width = 82f, height = 78f,
                forceX = 390f, forceY = -160f,
                peakHeight = 0.16f,
                color = 0xFF76FF03.toInt()
            ),
            // Right catacomb bank feeding center
            SlopeZoneDef(
                id = "tomb_slope_r",
                label = "RAMPA MALDITA",
                x = 400f, y = 456f, width = 82f, height = 72f,
                forceX = -370f, forceY = -150f,
                peakHeight = 0.16f,
                color = 0xFFB388FF.toInt()
            )
        )
        val sinkholes = listOf(
            // Twin underground catacombs: enter left -> erupt right; enter right -> erupt left!
            SinkholeDef(
                id = "tomb_catacomb_l",
                label = "CATACUMBA OESTE",
                x = 84f, y = 456f, radius = 21f,
                exitX = 414f, exitY = 250f,
                exitDir = Vec2(-0.80f, 0.60f), exitSpeed = 630f,
                holdDuration = 0.72f, points = 1550, triggersMultiball = false,
                color = 0xFF76FF03.toInt()
            ),
            SinkholeDef(
                id = "tomb_catacomb_r",
                label = "CATACUMBA ESTE",
                x = 414f, y = 250f, radius = 21f,
                exitX = 84f, exitY = 456f,
                exitDir = Vec2(0.82f, -0.57f), exitSpeed = 650f,
                holdDuration = 0.72f, points = 1850, triggersMultiball = true,
                color = 0xFFB388FF.toInt()
            )
        )
        val pharaohBridge = RampDef(
            id = "ramp_pharaoh",
            label = "PUENTE FARAÓN",
            entryPos = Vec2(100f, 240f),
            entryRadius = 25f,
            entryDir = Vec2(-0.10f, -0.99f),
            minSpeed = 255f,
            path = listOf(
                Vec2(100f, 240f), Vec2(68f, 136f), Vec2(195f, 54f),
                Vec2(355f, 68f), Vec2(428f, 182f), Vec2(425f, 445f), Vec2(425f, 668f)
            ),
            exitVel = Vec2(0f, 310f),
            points = 2300,
            color = 0xFFFFB74D.toInt(),
            peakElevation = 0.62f
        )
        // Tumba Embrujada: triangular pyramid apex roof + steep chevron pyramid slingshots + staggered flippers with proper drain gap!
        val lower = LowerDeckConfig(
            leftFlipperX = 152f, rightFlipperX = 352f,
            leftFlipperY = 850f, rightFlipperY = 842f, flipperLen = 81f,
            inlaneLeftX = 62f, inlaneRightX = 442f,
            inlaneLeftTopY = 678f, inlaneRightTopY = 656f,
            leftSideWallStyle = 3
        )
        return TableDefinition(
            id = "haunted_tomb",
            name = "Tumba Embrujada",
            subtitle = "Techo pirámide + 3 planos + catacumbas",
            inspiration = "Inspirada en Slot Shots: Tomb",
            description = "Perímetro piramidal escalonado, 3 planos inclinados, flippers escalonados con slingshots piramidales, 2 catacumbas subterráneas y puente del Faraón.",
            typology = "Multinivel / Rampas",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.PYRAMID_APEX, lower, extraWalls),
            islands = islands,
            slopeZones = slopes,
            sinkholes = sinkholes,
            posts = buildLowerPosts(lower, 0xFFFFB74D.toInt()) + topRolloverPosts(listOf(174f, 230f, 286f, 342f), color = 0xFF76FF03.toInt()),
            ramps = listOf(pharaohBridge),
            upperFlipper = UpperFlipperDef(Vec2(432f, 535f), length = 54f, isRightSide = true),
            bashToy = BashToyDef("bt_pharaoh", "FARAÓN", 252f, 412f, 76f, 32f, 3, 750, 4800, 0xFFFFB74D.toInt()),
            magnet = MagnetDef("mag_curse", 252f, 616f, 46f, 430f, 0xFFB388FF.toInt()),
            bumpers = listOf(
                PopBumperDef("tb1", 190f, 250f, 24f, 570f, 350, "ANKH", 0xFFFFB74D.toInt()),
                PopBumperDef("tb2", 314f, 250f, 24f, 570f, 350, "ANKH", 0xFF76FF03.toInt()),
                PopBumperDef("tb3", 252f, 324f, 25f, 595f, 500, "500", 0xFFB388FF.toInt())
            ),
            slingshots = listOf(
                SlingshotDef("sling_left", Vec2(96f, 668f), Vec2(96f, 754f), Vec2(158f, 788f), 570f, 180),
                SlingshotDef("sling_right", Vec2(408f, 646f), Vec2(408f, 744f), Vec2(342f, 780f), 570f, 180)
            ),
            dropTargets = listOf(
                DropTargetDef("tmt1", "tomb_bank", Vec2(42f, 435f), Vec2(42f, 473f), 450, 0xFFFFB74D.toInt()),
                DropTargetDef("tmt2", "tomb_bank", Vec2(42f, 481f), Vec2(42f, 519f), 450, 0xFF76FF03.toInt()),
                DropTargetDef("tmt3", "tomb_bank", Vec2(42f, 527f), Vec2(42f, 565f), 450, 0xFFB388FF.toInt())
            ),
            rollovers = topRollovers(listOf("R", "I", "P")),
            vuks = listOf(
                VukDef("vuk_tomb", "VUK SARCÓFAGO", 168f, 458f, 19f, 0.50f, "ramp_pharaoh", Vec2(0.5f, -0.85f), 680f, 1400, true, false, 0xFF76FF03.toInt())
            ),
            captiveBalls = listOf(
                CaptiveBallDef("cb_tomb", "ESCARABAJO", Vec2(342f, 560f), Vec2(368f, 498f), 450, 1900, true, 0xFFFFB74D.toInt())
            ),
            spinners = listOf(SpinnerDef("tsp1", 102f, 275f, 34f, 160)),
            kickback = KickbackDef(40f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
        )
    }

    // =========================================================================
    // 11. ROBOT GUARDIÁN (TIPOLOGÍA: ARENA 4 FLIPPERS + OBJETIVOS MÓVILES)
    //     Inspirada en Zaccaria: Robot (1985).
    //     SIN carriles superiores ni slingshots triangulares: galería curva de
    //     6 dianas arriba, 2 robots patrullando en movimiento, 4 flippers en
    //     reloj de arena, bola cautiva, VUK y rampa aérea.
    // =========================================================================
    private fun buildZacRobot(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF0A1424.toInt(),
            bgBottom = 0xFF141828.toInt(),
            cabinetOuter = 0xFF263238.toInt(),
            railColor = 0xFF00E5FF.toInt(),
            railGlow = 0xFF00E5FF.toInt(),
            accentPrimary = 0xFFFF6D00.toInt(),
            accentSecondary = 0xFF00E5FF.toInt(),
            flipperColor = 0xFFFF6D00.toInt(),
            flipperActiveColor = 0xFF00E5FF.toInt(),
            slingshotFill = 0xFF1E293B.toInt(),
            slingshotStroke = 0xFF00E5FF.toInt(),
            laneGuideColor = 0xFF80D8FF.toInt(),
            artworkTint = 0x2400E5FF
        )
        // Open lower flanks with angled steel rebound cheeks instead of triangular slingshots!
        val lower = LowerDeckConfig(
            leftFlipperX = 148f, rightFlipperX = 356f,
            leftFlipperY = 846f, rightFlipperY = 846f, flipperLen = 84f,
            inlaneLeftX = 54f, inlaneRightX = 450f,
            inlaneLeftTopY = 695f, inlaneRightTopY = 695f,
            leftSideWallStyle = 3
        )
        val extraWalls = listOf(
            // Angled robotic side deflectors replacing standard slingshots
            WallSegment(Vec2(84f, 676f), Vec2(128f, 756f), SurfaceMaterial.RUBBER_BAND),
            WallSegment(Vec2(420f, 676f), Vec2(376f, 756f), SurfaceMaterial.RUBBER_BAND)
        )
        val skyTrack = RampDef(
            id = "ramp_robot_sky",
            label = "PISTA CYBORG",
            entryPos = Vec2(94f, 345f),
            entryRadius = 25f,
            entryDir = Vec2(-0.10f, -0.99f),
            minSpeed = 245f,
            path = listOf(
                Vec2(94f, 345f), Vec2(62f, 155f), Vec2(175f, 52f),
                Vec2(345f, 62f), Vec2(436f, 180f), Vec2(432f, 445f), Vec2(432f, 695f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 2400,
            color = 0xFF00E5FF.toInt(),
            peakElevation = 0.62f
        )
        return TableDefinition(
            id = "zac_robot",
            name = "Robot Guardián",
            subtitle = "4 Flippers + 2 Robots Móviles + SIN slingshots",
            inspiration = "Inspirada en Zaccaria: Robot",
            description = "Tipología Arena 4 Flippers: sin carriles superiores ni triángulos inferiores. Galería de 6 dianas arriba, 2 objetivos móviles patrullando, 4 flippers en reloj de arena y VUK aéreo.",
            typology = "Arena 4 Flippers + Móviles",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.OCTAGON_ARCADE, lower, extraWalls),
            movingTargets = listOf(
                MovingTargetDef("mt_rob1", "ROBOT ALFA", Vec2(138f, 355f), Vec2(366f, 355f), 48f, 20f, 130f, 1000, 0xFFFF6D00.toInt()),
                MovingTargetDef("mt_rob2", "ROBOT BETA", Vec2(348f, 444f), Vec2(156f, 444f), 46f, 20f, 155f, 1200, 0xFF00E5FF.toInt())
            ),
            posts = buildLowerPosts(lower, 0xFFFF6D00.toInt()) + listOf(
                RubberPostDef(84f, 676f, 9f, 0xFF00E5FF.toInt()),
                RubberPostDef(420f, 676f, 9f, 0xFF00E5FF.toInt()),
                RubberPostDef(128f, 756f, 8f, 0xFFFF6D00.toInt()),
                RubberPostDef(376f, 756f, 8f, 0xFFFF6D00.toInt())
            ),
            ramps = listOf(skyTrack),
            // QUAD FLIPPER ARENA: dual opposing mid-field flippers + dual lower flippers!
            upperFlipper = UpperFlipperDef(Vec2(76f, 504f), length = 58f, isRightSide = false),
            extraUpperFlippers = listOf(UpperFlipperDef(Vec2(428f, 504f), length = 58f, isRightSide = true)),
            bashToy = BashToyDef("bt_mech", "NÚCLEO MECH", 252f, 245f, 82f, 34f, 4, 800, 5500, 0xFFFF6D00.toInt()),
            bumpers = listOf(
                PopBumperDef("rb1", 154f, 268f, 24f, 590f, 350, "BOT", 0xFF00E5FF.toInt()),
                PopBumperDef("rb2", 350f, 268f, 24f, 590f, 350, "BOT", 0xFFFF6D00.toInt())
            ),
            slingshots = emptyList(), // Genuine non-slingshot arena layout!
            // 6-target curved upper drop-target firing range (NO top rollover lanes!)
            dropTargets = listOf(
                DropTargetDef("rt1", "robot_top", Vec2(118f, 140f), Vec2(152f, 118f), 500, 0xFF00E5FF.toInt()),
                DropTargetDef("rt2", "robot_top", Vec2(164f, 112f), Vec2(204f, 102f), 500, 0xFFFF6D00.toInt()),
                DropTargetDef("rt3", "robot_top", Vec2(216f, 100f), Vec2(252f, 98f), 500, 0xFF00E5FF.toInt()),
                DropTargetDef("rt4", "robot_top", Vec2(262f, 98f), Vec2(298f, 102f), 500, 0xFFFF6D00.toInt()),
                DropTargetDef("rt5", "robot_top", Vec2(310f, 106f), Vec2(348f, 118f), 500, 0xFF00E5FF.toInt()),
                DropTargetDef("rt6", "robot_top", Vec2(358f, 124f), Vec2(390f, 144f), 500, 0xFFFF6D00.toInt())
            ),
            rollovers = emptyList(),
            vuks = listOf(
                VukDef("vuk_robot", "VUK CYBORG", 252f, 165f, 20f, 0.48f, "ramp_robot_sky", Vec2(0f, 1f), 660f, 1500, true, true, 0xFF00E5FF.toInt())
            ),
            captiveBalls = listOf(
                CaptiveBallDef("cb_robot", "CÉLULA CAUTIVA", Vec2(406f, 430f), Vec2(436f, 368f), 450, 1800, true, 0xFFFF6D00.toInt())
            ),
            standupTargets = listOf(
                StandupTargetDef("st_rob_l", "ENERGÍA", Vec2(40f, 465f), Vec2(40f, 515f), 500, true, 0xFF00E5FF.toInt()),
                StandupTargetDef("st_rob_r", "ESCUDO", Vec2(464f, 465f), Vec2(464f, 515f), 500, true, 0xFFFF6D00.toInt())
            ),
            kickback = KickbackDef(36f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
        )
    }

    // =========================================================================
    // 12. MÁQUINA DEL TIEMPO (TIPOLOGÍA: DOBLE NIVEL / DISCOS GIRATORIOS)
    //     Inspirada en Zaccaria: Time Machine & Pinball Champ '82.
    //     Balcón elevado de segundo nivel con flipper superior, 2 discos
    //     giratorios motorizados en contra-rotación, túnel temporal, rampa
    //     doble y plano inclinado.
    // =========================================================================
    private fun buildZacTimeMachine(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF0A0D2E.toInt(),
            bgBottom = 0xFF1A0928.toInt(),
            cabinetOuter = 0xFF1B2438.toInt(),
            railColor = 0xFFFFD54F.toInt(),
            railGlow = 0xFF40C4FF.toInt(),
            accentPrimary = 0xFF40C4FF.toInt(),
            accentSecondary = 0xFFFFD54F.toInt(),
            flipperColor = 0xFF40C4FF.toInt(),
            flipperActiveColor = 0xFFFFD54F.toInt(),
            slingshotFill = 0xFF1A1F4B.toInt(),
            slingshotStroke = 0xFF40C4FF.toInt(),
            laneGuideColor = 0xFFFFD54F.toInt(),
            artworkTint = 0x2640C4FF
        )
        val lower = LowerDeckConfig(
            leftFlipperX = 148f, rightFlipperX = 356f,
            leftFlipperY = 846f, rightFlipperY = 846f, flipperLen = 84f,
            inlaneLeftX = 56f, inlaneRightX = 448f,
            inlaneLeftTopY = 668f, inlaneRightTopY = 668f,
            leftSideWallStyle = 3
        )
        val chronoRamp = RampDef(
            id = "ramp_chrono",
            label = "SALTO TEMPORAL",
            entryPos = Vec2(106f, 340f),
            entryRadius = 25f,
            entryDir = Vec2(-0.08f, -0.99f),
            minSpeed = 245f,
            path = listOf(
                Vec2(106f, 340f), Vec2(70f, 160f), Vec2(185f, 54f),
                Vec2(345f, 68f), Vec2(436f, 188f), Vec2(432f, 445f), Vec2(432f, 668f)
            ),
            exitVel = Vec2(0f, 305f),
            points = 2300,
            color = 0xFF40C4FF.toInt(),
            peakElevation = 0.64f
        )
        val deckReturnRamp = RampDef(
            id = "ramp_deck_return",
            label = "ESPIRAL CRONOS",
            entryPos = Vec2(390f, 330f),
            entryRadius = 25f,
            entryDir = Vec2(0.10f, -0.99f),
            minSpeed = 245f,
            path = listOf(
                Vec2(390f, 330f), Vec2(372f, 178f), Vec2(250f, 108f),
                Vec2(118f, 190f), Vec2(72f, 440f), Vec2(72f, 668f)
            ),
            exitVel = Vec2(0f, 300f),
            points = 1950,
            color = 0xFFFFD54F.toInt(),
            peakElevation = 0.38f
        )
        return TableDefinition(
            id = "zac_time_machine",
            name = "Máquina del Tiempo",
            subtitle = "Balcón 2º Nivel + 2 Discos Giratorios",
            inspiration = "Inspirada en Zaccaria: Time Machine",
            description = "Tipología Doble Nivel: cubierta superior elevada sobre pilares, 2 discos giratorios motorizados en contra-rotación, 2 rampas cruzadas, VUK y túnel temporal.",
            typology = "Doble Nivel + Discos",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.WARP_LOOP, lower),
            upperDecks = listOf(
                UpperDeckDef("deck_chrono", "NIVEL 2: CRONOS", 174f, 220f, 176f, 132f, 0.26f, 0xFF40C4FF.toInt())
            ),
            spinningDiscs = listOf(
                SpinningDiscDef("disc_past", 174f, 488f, 48f, 6.2f, 1020f, 0xFF40C4FF.toInt()),
                SpinningDiscDef("disc_future", 330f, 488f, 48f, -6.2f, 1020f, 0xFFFFD54F.toInt())
            ),
            slopeZones = listOf(
                SlopeZoneDef("tm_warp_slope", "IMPULSO TEMPORAL", 252f, 610f, 118f, 68f, 0f, -260f, 0.16f, 0xFF40C4FF.toInt())
            ),
            sinkholes = listOf(
                SinkholeDef("tm_wormhole", "TÚNEL 1983", 174f, 168f, 21f, 368f, 390f, Vec2(-0.85f, 0.52f), 640f, 0.70f, 1850, true, 0xFFFFD54F.toInt())
            ),
            posts = buildLowerPosts(lower, 0xFF40C4FF.toInt()),
            ramps = listOf(chronoRamp, deckReturnRamp),
            upperFlipper = UpperFlipperDef(Vec2(396f, 264f), length = 54f, isRightSide = true),
            bumpers = listOf(
                PopBumperDef("tmb1", 252f, 240f, 25f, 590f, 400, "83", 0xFFFFD54F.toInt()),
                PopBumperDef("tmb2", 316f, 184f, 22f, 560f, 350, "2026", 0xFF40C4FF.toInt())
            ),
            slingshots = listOf(
                SlingshotDef("sling_left", Vec2(88f, 660f), Vec2(88f, 748f), Vec2(150f, 780f), 560f, 175),
                SlingshotDef("sling_right", Vec2(416f, 660f), Vec2(416f, 748f), Vec2(354f, 780f), 560f, 175)
            ),
            dropTargets = listOf(
                DropTargetDef("tmt1", "time_bank", Vec2(42f, 420f), Vec2(42f, 460f), 500, 0xFF40C4FF.toInt()),
                DropTargetDef("tmt2", "time_bank", Vec2(42f, 470f), Vec2(42f, 510f), 500, 0xFFFFD54F.toInt()),
                DropTargetDef("tmt3", "time_bank", Vec2(42f, 520f), Vec2(42f, 560f), 500, 0xFF40C4FF.toInt())
            ),
            rollovers = emptyList(),
            vuks = listOf(
                VukDef("vuk_chrono", "VUK CRONOS", 252f, 362f, 19f, 0.48f, "ramp_chrono", Vec2(0f, -1f), 660f, 1350, true, false, 0xFF40C4FF.toInt())
            ),
            standupTargets = listOf(
                StandupTargetDef("st_tm_r", "REARM", Vec2(460f, 435f), Vec2(460f, 485f), 500, true, 0xFFFFD54F.toInt())
            ),
            kickback = KickbackDef(38f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
        )
    }

    // =========================================================================
    // 13. CIRCO RETRO EM (TIPOLOGÍA: ELECTROMECÁNICA CLÁSICA DE LOS 70)
    //     Inspirada en Zaccaria: Circus & Lucky Fruit.
    //     SIN rampas, SIN triángulos slingshot, SIN carriles superiores:
    //     campo abierto vintage con 7 bumpers seta en constelación, 2 discos
    //     de feria giratorios, 3 hoyos kickout, 2 bolas cautivas y postes
    //     de rebote clásicos.
    // =========================================================================
    private fun buildZacCircusEM(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF3E180B.toInt(),
            bgBottom = 0xFF26120A.toInt(),
            cabinetOuter = 0xFF4E2312.toInt(),
            railColor = 0xFFFFCC80.toInt(),
            railGlow = 0xFFFFAB40.toInt(),
            accentPrimary = 0xFFFFD54F.toInt(),
            accentSecondary = 0xFFFF5252.toInt(),
            flipperColor = 0xFFFFD54F.toInt(),
            flipperActiveColor = 0xFFFF5252.toInt(),
            slingshotFill = 0xFF6D2110.toInt(),
            slingshotStroke = 0xFFFFD54F.toInt(),
            laneGuideColor = 0xFFFFCC80.toInt(),
            artworkTint = 0x26FFD54F
        )
        val lower = LowerDeckConfig(
            leftFlipperX = 148f, rightFlipperX = 356f,
            leftFlipperY = 846f, rightFlipperY = 846f, flipperLen = 84f,
            inlaneLeftX = 50f, inlaneRightX = 454f,
            inlaneLeftTopY = 696f, inlaneRightTopY = 696f,
            leftSideWallStyle = 3,
            centerSavePost = true
        )
        return TableDefinition(
            id = "zac_circus_em",
            name = "Circo Retro EM",
            subtitle = "7 Bumpers + 2 Discos + SIN rampas ni slingshots",
            inspiration = "Inspirada en Zaccaria: Circus / Lucky Fruit",
            description = "Tipología Electromecánica (años 70): tablero abierto sin rampas ni triángulos, constelación de 7 bumpers seta, 2 discos de feria, 3 hoyos kickout y 2 bolas cautivas.",
            typology = "Clásica EM Retro",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.CLASSIC_DOME, lower),
            spinningDiscs = listOf(
                SpinningDiscDef("disc_circus_l", 162f, 545f, 46f, 5.8f, 940f, 0xFFFF5252.toInt()),
                SpinningDiscDef("disc_circus_r", 342f, 545f, 46f, -5.8f, 940f, 0xFFFFD54F.toInt())
            ),
            // Vintage rubber bumper-posts replacing bottom triangular slingshots!
            posts = buildLowerPosts(lower, 0xFFFFD54F.toInt()) + listOf(
                RubberPostDef(108f, 678f, 14f, 0xFFFF5252.toInt()),
                RubberPostDef(142f, 738f, 13f, 0xFFFFD54F.toInt()),
                RubberPostDef(396f, 678f, 14f, 0xFFFF5252.toInt()),
                RubberPostDef(362f, 738f, 13f, 0xFFFFD54F.toInt()),
                RubberPostDef(252f, 632f, 12f, 0xFFFFD54F.toInt())
            ),
            ramps = emptyList(), // Pure authentic EM non-ramp playfield!
            bumpers = listOf(
                PopBumperDef("cb1", 252f, 148f, 25f, 560f, 500, "100", 0xFFFF5252.toInt()),
                PopBumperDef("cb2", 156f, 224f, 24f, 560f, 300, "50", 0xFFFFD54F.toInt()),
                PopBumperDef("cb3", 348f, 224f, 24f, 560f, 300, "50", 0xFFFFD54F.toInt()),
                PopBumperDef("cb4", 252f, 286f, 27f, 600f, 500, "500", 0xFF4CAF50.toInt()),
                PopBumperDef("cb5", 136f, 355f, 23f, 550f, 300, "100", 0xFF40C4FF.toInt()),
                PopBumperDef("cb6", 368f, 355f, 23f, 550f, 300, "100", 0xFF40C4FF.toInt()),
                PopBumperDef("cb7", 252f, 412f, 25f, 580f, 400, "250", 0xFFFF5252.toInt())
            ),
            slingshots = emptyList(), // Pure EM post-bounce lower apron!
            dropTargets = emptyList(),
            rollovers = listOf(
                RolloverDef("em_r1", 108f, 152f, 15f, "★", 300),
                RolloverDef("em_r2", 396f, 152f, 15f, "★", 300),
                RolloverDef("em_r3", 252f, 704f, 15f, "X", 400)
            ),
            saucers = listOf(
                SaucerDef("em_s1", 84f, 272f, 20f, Vec2(0.82f, 0.57f), 580f, 1000, false, 0xFFFFD54F.toInt()),
                SaucerDef("em_s2", 420f, 272f, 20f, Vec2(-0.82f, 0.57f), 580f, 1000, false, 0xFFFF5252.toInt()),
                SaucerDef("em_s3", 252f, 495f, 20f, Vec2(0.15f, -0.98f), 620f, 1500, true, 0xFF4CAF50.toInt())
            ),
            captiveBalls = listOf(
                CaptiveBallDef("cb_em_l", "DIANA CIRCO IZQ", Vec2(72f, 505f), Vec2(56f, 438f), 350, 1400, true, 0xFFFF5252.toInt()),
                CaptiveBallDef("cb_em_r", "DIANA CIRCO DER", Vec2(432f, 505f), Vec2(448f, 438f), 350, 1400, true, 0xFFFFD54F.toInt())
            ),
            standupTargets = listOf(
                StandupTargetDef("st_em_1", "1000", Vec2(40f, 520f), Vec2(40f, 565f), 600, true, 0xFFFFD54F.toInt()),
                StandupTargetDef("st_em_2", "1000", Vec2(464f, 520f), Vec2(464f, 565f), 600, true, 0xFFFF5252.toInt())
            ),
            kickback = KickbackDef(34f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
        )
    }

    // =========================================================================
    // 14. CASTILLO MÁGICO (TIPOLOGÍA: CUÁDRUPLE FLIPPER + PUENTES Y GUARDIÁN)
    //     Inspirada en Zaccaria: Magic Castle & Farfalla.
    //     4 flippers (2 escalonados abajo + 2 superiores cruzados), gárgola
    //     móvil, puente levadizo inclinado hacia VUK -> rampa de almenas,
    //     doble galería lateral de dianas y disco mágico.
    // =========================================================================
    private fun buildZacMagicCastle(): TableDefinition {
        val theme = TableTheme(
            bgTop = 0xFF1A0933.toInt(),
            bgBottom = 0xFF0A1426.toInt(),
            cabinetOuter = 0xFF281845.toInt(),
            railColor = 0xFFB388FF.toInt(),
            railGlow = 0xFF69F0AE.toInt(),
            accentPrimary = 0xFF69F0AE.toInt(),
            accentSecondary = 0xFFFFD740.toInt(),
            flipperColor = 0xFFB388FF.toInt(),
            flipperActiveColor = 0xFF69F0AE.toInt(),
            slingshotFill = 0xFF2B1252.toInt(),
            slingshotStroke = 0xFF69F0AE.toInt(),
            laneGuideColor = 0xFFFFD740.toInt(),
            artworkTint = 0x26B388FF
        )
        val lower = LowerDeckConfig(
            leftFlipperX = 148f, rightFlipperX = 356f,
            leftFlipperY = 850f, rightFlipperY = 842f, flipperLen = 83f,
            inlaneLeftX = 56f, inlaneRightX = 448f,
            inlaneLeftTopY = 668f, inlaneRightTopY = 668f,
            doubleLeftInlane = true,
            leftSideWallStyle = 3
        )
        val battlementRamp = RampDef(
            id = "ramp_magic_wall",
            label = "ALMENAS MÁGICAS",
            entryPos = Vec2(252f, 220f),
            entryRadius = 26f,
            entryDir = Vec2(0f, -1f),
            minSpeed = 240f,
            path = listOf(
                Vec2(252f, 220f), Vec2(252f, 74f), Vec2(368f, 84f),
                Vec2(436f, 195f), Vec2(432f, 450f), Vec2(432f, 668f)
            ),
            exitVel = Vec2(0f, 305f),
            points = 2500,
            color = 0xFF69F0AE.toInt(),
            peakElevation = 0.64f
        )
        return TableDefinition(
            id = "zac_magic_castle",
            name = "Castillo Mágico",
            subtitle = "4 Flippers + Gárgola Móvil + Puente Levadizo",
            inspiration = "Inspirada en Zaccaria: Magic Castle / Farfalla",
            description = "Tipología Cuádruple Flipper: 2 flippers inferiores escalonados + 2 superiores enfrentados, gárgola móvil protegiendo el puente levadizo y VUK a las almenas.",
            typology = "4 Flippers + Puentes",
            theme = theme,
            walls = buildCabinetWalls(UpperArchStyle.GOTHIC_ARCH, lower),
            upperDecks = listOf(
                UpperDeckDef("deck_castle", "TORREÓN", 252f, 148f, 168f, 92f, 0.24f, 0xFFB388FF.toInt())
            ),
            movingTargets = listOf(
                MovingTargetDef("mt_gargoyle", "GÁRGOLA", Vec2(168f, 338f), Vec2(336f, 338f), 50f, 20f, 125f, 1100, 0xFF69F0AE.toInt())
            ),
            spinningDiscs = listOf(
                SpinningDiscDef("disc_wizard", 252f, 575f, 46f, 6.4f, 960f, 0xFFB388FF.toInt())
            ),
            slopeZones = listOf(
                SlopeZoneDef("mc_drawbridge", "PUENTE LEVADIZO", 252f, 435f, 110f, 84f, 0f, 280f, 0.19f, 0xFFFFD740.toInt())
            ),
            sinkholes = listOf(
                SinkholeDef("mc_dungeon", "MAZMORRA", 92f, 255f, 20f, 412f, 255f, Vec2(-0.82f, 0.57f), 640f, 0.68f, 1700, true, 0xFFB388FF.toInt())
            ),
            posts = buildLowerPosts(lower, 0xFF69F0AE.toInt()),
            ramps = listOf(battlementRamp),
            upperFlipper = UpperFlipperDef(Vec2(76f, 502f), length = 54f, isRightSide = false),
            extraUpperFlippers = listOf(UpperFlipperDef(Vec2(428f, 502f), length = 54f, isRightSide = true)),
            bumpers = listOf(
                PopBumperDef("mcb1", 154f, 215f, 22f, 570f, 350, "MAG", 0xFFB388FF.toInt()),
                PopBumperDef("mcb2", 350f, 215f, 22f, 570f, 350, "MAG", 0xFF69F0AE.toInt())
            ),
            slingshots = listOf(
                SlingshotDef("sling_left", Vec2(114f, 672f), Vec2(114f, 750f), Vec2(166f, 782f), 560f, 175),
                SlingshotDef("sling_right", Vec2(414f, 668f), Vec2(414f, 748f), Vec2(352f, 780f), 560f, 175)
            ),
            dropTargets = listOf(
                DropTargetDef("mct1", "magic_l", Vec2(42f, 368f), Vec2(42f, 404f), 450, 0xFF69F0AE.toInt()),
                DropTargetDef("mct2", "magic_l", Vec2(42f, 412f), Vec2(42f, 448f), 450, 0xFFFFD740.toInt()),
                DropTargetDef("mct3", "magic_l", Vec2(42f, 456f), Vec2(42f, 492f), 450, 0xFFB388FF.toInt()),
                DropTargetDef("mct4", "magic_r", Vec2(462f, 368f), Vec2(462f, 404f), 450, 0xFF69F0AE.toInt()),
                DropTargetDef("mct5", "magic_r", Vec2(462f, 412f), Vec2(462f, 448f), 450, 0xFFFFD740.toInt()),
                DropTargetDef("mct6", "magic_r", Vec2(462f, 456f), Vec2(462f, 492f), 450, 0xFFB388FF.toInt())
            ),
            rollovers = emptyList(),
            vuks = listOf(
                VukDef("vuk_magic", "VUK ALMENAS", 252f, 278f, 19f, 0.48f, "ramp_magic_wall", Vec2(0f, -1f), 660f, 1450, true, false, 0xFF69F0AE.toInt())
            ),
            kickback = KickbackDef(36f, 822f),
            leftFlipperX = lower.leftFlipperX, rightFlipperX = lower.rightFlipperX,
            leftFlipperY = lower.leftFlipperY, rightFlipperY = lower.rightFlipperY,
            flipperLen = lower.flipperLen
        )
    }
}
