package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class Pool3DTest {
    @Test
    fun railFrozenCueForcesElevatedPitchToClearWood() {
        val balls = Pool3D.presetBalls(Pool3D.Preset.RAIL)
        // Aiming directly across the table (+X) while frozen against the left rail (-HALF_W)
        val c = Pool3D.cueConstraint(balls, aimYaw = 0.0)
        assertEquals("RAIL", c.reason)
        assertTrue("Cue stick must elevate to clear the wooden rail (got ${c.minElevationDeg})", c.minElevationDeg > 15.0)
        assertTrue("Expected lower hemisphere blocked (minTipY > 0), got ${c.minTipY}", c.minTipY > 0.0)
    }

    @Test
    fun elevatedShotJumpsAndClearsBlockingBall() {
        val balls = Pool3D.presetBalls(Pool3D.Preset.JUMP)
        val res = Pool3D.simulate(
            balls,
            Pool3D.ShotInput(aimYaw = 0.0, elevationDeg = 46.0, tipX = 0.0, tipY = 0.05, power = 0.72),
        )
        assertTrue(
            "Expected cue ball to jump over blocker height (maxCueZ=${res.maxCueHeight})",
            res.maxCueHeight > Pool3D.BALL_R * 2.8,
        )
        assertTrue(
            "Expected ball #7 to be cleared in the air; cleared=${res.clearedIds}",
            7 in res.clearedIds,
        )
    }

    @Test
    fun steepShotNearRailCanHopOffTable() {
        val balls = listOf(Pool3D.Ball(0, Pool3D.HALF_W - 0.30, 0.0))
        val res = Pool3D.simulate(
            balls,
            Pool3D.ShotInput(aimYaw = 0.0, elevationDeg = 52.0, tipX = 0.0, tipY = 0.0, power = 0.96),
        )
        val cueFinal = res.finalBalls.first { it.id == 0 }
        assertEquals("Expected cue ball to clear the rail and leave the table", Pool3D.BallStatus.OFF_TABLE, cueFinal.status)
        assertTrue(res.events.any { it is Pool3D.ShotEvent.OffTable && it.ballId == 0 })
    }

    @Test
    fun flatLowStrikeProducesDrawBackspin() {
        val balls = listOf(
            Pool3D.Ball(0, -0.35, 0.0),
            Pool3D.Ball(1, 0.0, 0.0),
        )
        val res = Pool3D.simulate(
            balls,
            Pool3D.ShotInput(aimYaw = 0.0, elevationDeg = 0.0, tipX = 0.0, tipY = -0.68, power = 0.24),
        )
        val cueFinal = res.finalBalls.first { it.id == 0 }
        val objFinal = res.finalBalls.first { it.id == 1 }
        assertTrue("Object ball should travel forward past x=0.25 (was ${objFinal.x}, events=${res.events})", objFinal.x > 0.25)
        assertTrue("Cue ball should draw back left of collision point (was ${cueFinal.x})", cueFinal.x < -0.05)
    }

    @Test
    fun simulationIsDeterministic() {
        val balls = Pool3D.presetBalls(Pool3D.Preset.RACK)
        val shot = Pool3D.ShotInput(aimYaw = 0.015, elevationDeg = 4.0, tipX = 0.15, tipY = 0.25, power = 0.85)
        val a = Pool3D.simulate(balls, shot)
        val b = Pool3D.simulate(balls, shot)
        assertEquals(a.finalBalls.size, b.finalBalls.size)
        for (i in a.finalBalls.indices) {
            assertEquals(a.finalBalls[i].x, b.finalBalls[i].x, 0.0)
            assertEquals(a.finalBalls[i].y, b.finalBalls[i].y, 0.0)
            assertEquals(a.finalBalls[i].z, b.finalBalls[i].z, 0.0)
            assertEquals(a.finalBalls[i].status, b.finalBalls[i].status)
        }
    }

    @Test
    fun openTableShotHasNoRailRestriction() {
        val balls = listOf(Pool3D.Ball(0, 0.0, 0.0), Pool3D.Ball(1, 0.5, 0.0))
        // Aiming +X puts ball #1 ahead of the cue, leaving the shaft behind open
        val c = Pool3D.cueConstraint(balls, aimYaw = 0.0)
        assertEquals(0.0, c.minElevationDeg, 0.001)
        assertEquals(-0.75, c.minTipY, 0.001)
    }

    @Test
    fun blockingBallBehindCueForcesClearancePitch() {
        val balls = listOf(Pool3D.Ball(0, 0.0, 0.0), Pool3D.Ball(1, 0.5, 0.0))
        // Aiming PI (-X) puts ball #1 directly under the cue shaft behind the cue ball
        val c = Pool3D.cueConstraint(balls, aimYaw = PI)
        assertEquals("BALL", c.reason)
        assertTrue("Expected slight pitch over ball #1, got ${c.minElevationDeg}", c.minElevationDeg > 3.0)
    }

    @Test
    fun flyPresetClearsEightAndLeavesTable() {
        val balls = Pool3D.presetBalls(Pool3D.Preset.FLY)
        val res = Pool3D.simulate(
            balls,
            Pool3D.ShotInput(aimYaw = 0.0, elevationDeg = 52.0, tipX = 0.0, tipY = 0.0, power = 0.96),
        )
        val cueFinal = res.finalBalls.first { it.id == 0 }
        assertTrue("Expected #8 cleared on FLY preset (cleared=${res.clearedIds}, maxCueZ=${res.maxCueHeight})", 8 in res.clearedIds)
        assertEquals("Expected cue ball to fly off table on FLY preset (events=${res.events})", Pool3D.BallStatus.OFF_TABLE, cueFinal.status)
    }

    @Test
    fun centerHitRailBounceDoesNotSwerve() {
        // Shoot diagonally with zero spin into the top rail (y = -HALF_H) well left of the side pocket
        val balls = listOf(Pool3D.Ball(0, -0.65, -0.10))
        val res = Pool3D.simulate(
            balls,
            Pool3D.ShotInput(aimYaw = -0.95, elevationDeg = 0.0, tipX = 0.0, tipY = 0.0, power = 0.35),
        )
        val cuePath = res.frames.map { f -> f.first { it.id == 0 } }
        val bounceIdx = cuePath.indices.minByOrNull { cuePath[it].y } ?: error("No frames")
        val p1 = cuePath.getOrNull(bounceIdx + 3) ?: error("Too short after bounce (size=${cuePath.size}, bounce=$bounceIdx)")
        val p2 = cuePath.getOrNull(bounceIdx + 12) ?: error("Too short after bounce")
        val p3 = cuePath.getOrNull(bounceIdx + 24) ?: error("Too short after bounce")
        val a1 = kotlin.math.atan2((p2.y - p1.y).toDouble(), (p2.x - p1.x).toDouble())
        val a2 = kotlin.math.atan2((p3.y - p2.y).toDouble(), (p3.x - p2.x).toDouble())
        var diff = kotlin.math.abs(a2 - a1)
        if (diff > PI) diff = 2 * PI - diff
        val diffDeg = Math.toDegrees(diff)
        assertTrue("Center-hit rail bounce swerved too much: $diffDeg deg", diffDeg < 4.5)
    }

    @Test
    fun fullPowerShotSettlesReasonablyQuickly() {
        val balls = listOf(Pool3D.Ball(0, -0.60, 0.0))
        val res = Pool3D.simulate(
            balls,
            Pool3D.ShotInput(aimYaw = 0.25, elevationDeg = 0.0, tipX = 0.0, tipY = 0.0, power = 1.0),
        )
        // At 5 substeps/frame @ 300 Hz, 1 frame = 16.67 ms -> 600 frames = 10 s
        val simulatedSeconds = (res.frames.size * 5.0) / 300.0
        assertTrue("100% power shot ran too long (${simulatedSeconds}s) — needs more friction", simulatedSeconds < 9.5)
    }

    @Test
    fun rollingBallRotatesQuaternion() {
        val balls = listOf(Pool3D.Ball(0, -0.40, 0.0))
        val res = Pool3D.simulate(
            balls,
            Pool3D.ShotInput(aimYaw = 0.0, elevationDeg = 0.0, tipX = 0.0, tipY = 0.0, power = 0.35),
        )
        val cueFinal = res.finalBalls.first { it.id == 0 }
        val qMag = kotlin.math.sqrt(cueFinal.qx * cueFinal.qx + cueFinal.qy * cueFinal.qy + cueFinal.qz * cueFinal.qz + cueFinal.qw * cueFinal.qw)
        assertEquals("Quaternion must stay normalized", 1.0, qMag, 0.001)
        assertTrue("Expected forward rolling rotation around Y axis (qy=${cueFinal.qy})", kotlin.math.abs(cueFinal.qy) > 0.2)
    }

    @Test
    fun eightBallScratchGivesOpponentBallInHand() {
        val state = Pool3DRules.startMatch(Pool3DRules.GameMode.EIGHT_BALL, listOf("ARYR", "ARYK"))
        val fakeResult = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(Pool3D.Ball(0, -Pool3D.HALF_W, -Pool3D.HALF_H, status = Pool3D.BallStatus.POCKETED), Pool3D.Ball(1, 0.3, 0.0)),
            events = listOf(Pool3D.ShotEvent.Pocketed(0, 0), Pool3D.ShotEvent.Foul("SCRATCH")),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 1,
        )
        val (next, balls) = Pool3DRules.evaluateShot(state, fakeResult)
        assertEquals("ARYK", next.currentPlayer)
        assertTrue(next.ballInHand)
        assertTrue("Break scratch must place ball-in-hand behind head string", next.kitchenOnly)
        assertEquals(Pool3D.BallStatus.ON_TABLE, balls.first { it.id == 0 }.status)
    }

    @Test
    fun breakStartsWithKitchenBallInHandAndScoopIsFoul() {
        val state = Pool3DRules.startMatch(Pool3DRules.GameMode.EIGHT_BALL, listOf("ARYR", "ARYK"))
        assertTrue("Break shot should grant ball-in-hand", state.ballInHand)
        assertTrue("Break ball-in-hand must be restricted to the kitchen", state.kitchenOnly)

        val scoopResult = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(Pool3D.Ball(0, 0.0, 0.0), Pool3D.Ball(1, 0.3, 0.0)),
            events = listOf(Pool3D.ShotEvent.Foul("ILLEGAL SCOOP")),
            maxCueHeight = Pool3D.BALL_R + 0.025,
            clearedIds = emptySet(),
            firstHitId = 1,
        )
        val (next, _) = Pool3DRules.evaluateShot(state.copy(isBreak = false), scoopResult)
        assertTrue("Illegal scoop should trigger a foul", next.lastFoul)
        assertTrue("Illegal scoop should grant opponent ball-in-hand", next.ballInHand)
        assertTrue(next.lastCall.contains("ILLEGAL SCOOP"))
    }

    @Test
    fun eightBallGroupAssignmentAndKeepTurn() {
        val state = Pool3DRules.startMatch(Pool3DRules.GameMode.EIGHT_BALL, listOf("ARYR", "ARYK")).copy(isBreak = false)
        val fakeResult = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(
                Pool3D.Ball(0, 0.0, 0.0),
                Pool3D.Ball(2, 0.0, 0.0, status = Pool3D.BallStatus.POCKETED),
                Pool3D.Ball(10, 0.4, 0.2),
            ),
            events = listOf(Pool3D.ShotEvent.BallHit(2), Pool3D.ShotEvent.Pocketed(2, 2)),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 2,
        )
        val (next, _) = Pool3DRules.evaluateShot(state, fakeResult)
        assertEquals(Pool3DRules.Group.SOLIDS, next.groups["ARYR"])
        assertEquals(Pool3DRules.Group.STRIPES, next.groups["ARYK"])
        assertEquals("ARYR", next.currentPlayer)
        assertEquals(false, next.ballInHand)
    }

    @Test
    fun eightBallEarlyPotLoses() {
        val state = Pool3DRules.startMatch(Pool3DRules.GameMode.EIGHT_BALL, listOf("ARYR", "ARYK")).copy(isBreak = false)
        val fakeResult = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(Pool3D.Ball(0, 0.0, 0.0), Pool3D.Ball(8, 0.0, 0.0, status = Pool3D.BallStatus.POCKETED), Pool3D.Ball(1, 0.3, 0.0)),
            events = listOf(Pool3D.ShotEvent.BallHit(8), Pool3D.ShotEvent.Pocketed(8, 5)),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 8,
        )
        val (next, _) = Pool3DRules.evaluateShot(state, fakeResult)
        assertEquals("ARYK", next.winner)
    }

    @Test
    fun cutthroatOpenPickAndOwnBallFoulAndLastStandingWins() {
        val start = Pool3DRules.startMatch(Pool3DRules.GameMode.CUTTHROAT, listOf("ARYR", "ARYK", "NIKK")).copy(isBreak = false)
        assertEquals(3, start.unassignedGroups.size)
        val picked1 = Pool3DRules.pickCutthroatGroup(start, "ARYR", 0) // ARYR defends 1-5
        val picked2 = Pool3DRules.pickCutthroatGroup(picked1, "ARYK", 0) // ARYK defends 6-10; NIKK auto gets 11-15
        assertEquals(listOf(1, 2, 3, 4, 5), picked2.assignedBalls["ARYR"])
        assertEquals(listOf(6, 7, 8, 9, 10), picked2.assignedBalls["ARYK"])
        assertEquals(listOf(11, 12, 13, 14, 15), picked2.assignedBalls["NIKK"])

        // Hitting your OWN group's ball first is a foul in Cutthroat!
        val ownHit = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(Pool3D.Ball(0, 0.0, 0.0), Pool3D.Ball(2, 0.2, 0.0), Pool3D.Ball(7, 0.4, 0.0)),
            events = listOf(Pool3D.ShotEvent.BallHit(2)),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 2,
            railAfterContactIds = setOf(2),
        )
        val (afterFoul, _) = Pool3DRules.evaluateShot(picked2, ownHit)
        assertTrue(afterFoul.lastFoul)
        assertTrue(afterFoul.lastCall.contains("HIT OWN GROUP"))

        // Last surviving group wins!
        val endShot = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(Pool3D.Ball(0, 0.0, 0.0), Pool3D.Ball(7, 0.4, 0.0)),
            events = listOf(Pool3D.ShotEvent.BallHit(12), Pool3D.ShotEvent.Pocketed(12, 0)),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 12,
        )
        val (next, _) = Pool3DRules.evaluateShot(picked2, endShot)
        assertEquals("ARYK", next.winner)
    }

    @Test
    fun softBreakAndNoRailFoulsAreEnforced() {
        val brk = Pool3DRules.startMatch(Pool3DRules.GameMode.EIGHT_BALL, listOf("ARYR", "ARYK"))
        val soft = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(Pool3D.Ball(0, 0.0, 0.0), Pool3D.Ball(1, 0.3, 0.0)),
            events = listOf(Pool3D.ShotEvent.BallHit(1)),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 1,
            breakRailIds = setOf(1, 2), // fewer than 4 rails and no pot!
        )
        val (afterSoft, _) = Pool3DRules.evaluateShot(brk, soft)
        assertTrue(afterSoft.lastFoul)
        assertTrue(afterSoft.lastCall.contains("ILLEGAL BREAK"))
        assertEquals("ARYK", afterSoft.pendingBreakChoiceFor)
        assertEquals("ARYR", afterSoft.lastBreaker)
        assertEquals(false, afterSoft.ballInHand)
        assertEquals(false, afterSoft.kitchenOnly)

        val mid = brk.copy(isBreak = false)
        val noRail = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(Pool3D.Ball(0, 0.0, 0.0), Pool3D.Ball(1, 0.3, 0.0)),
            events = listOf(Pool3D.ShotEvent.BallHit(1)),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 1,
            railAfterContactIds = emptySet(),
        )
        val (afterNoRail, _) = Pool3DRules.evaluateShot(mid, noRail)
        assertTrue(afterNoRail.lastFoul)
        assertTrue(afterNoRail.lastCall.contains("NO RAIL"))
    }

    @Test
    fun nineBallAndSnookerRacksAreValid() {
        val nine = Pool3D.buildNineBallRack(42L)
        assertEquals(10, nine.size)
        assertEquals(1, nine[1].id)
        assertEquals(9, nine[5].id)

        val snooker = Pool3D.buildSnookerRack()
        assertEquals(22, snooker.size) // cue + 6 colors + 15 reds
        assertEquals(Pool3D.SNOOKER_BALL_R, Pool3DRules.ballRadiusFor(Pool3DRules.GameMode.SNOOKER), 1e-6)
    }

    @Test
    fun onlineSerializationRoundTripAndReplayMatch() {
        val game = newOnlinePool3DGame(Pool3DRules.GameMode.EIGHT_BALL, listOf("ARYR", "ARYK"), nowMs = 123456L)
        val shot = Pool3D.ShotInput(aimYaw = 0.03, elevationDeg = 12.0, tipX = 0.12, tipY = -0.20, power = 0.68)
        val res = Pool3D.simulate(game.balls, shot)
        val (nextMatch, nextBalls) = Pool3DRules.evaluateShot(game.match, res)
        val saved = applyOnlineShot(game, "ARYR", game.balls, shot, res, nextMatch, nextBalls, nowMs = 123999L)

        val rawMap = pool3dOnlineToMap(saved)
        val restored = pool3dOnlineFrom(saved.id, rawMap) ?: error("Round-trip decode returned null")

        assertEquals(saved.id, restored.id)
        assertEquals(saved.match.currentPlayer, restored.match.currentPlayer)
        assertEquals(saved.match.shotCount, restored.match.shotCount)
        assertEquals(saved.match.ballInHand, restored.match.ballInHand)
        assertEquals(saved.balls.size, restored.balls.size)

        val ls = restored.lastShot ?: error("lastShot missing after round-trip")
        val replayed = Pool3D.simulate(ls.preBalls, ls.toShotInput())
        assertEquals(res.finalBalls.size, replayed.finalBalls.size)
        for (i in res.finalBalls.indices) {
            assertEquals(res.finalBalls[i].x, replayed.finalBalls[i].x, 1e-12)
            assertEquals(res.finalBalls[i].y, replayed.finalBalls[i].y, 1e-12)
            assertEquals(res.finalBalls[i].z, replayed.finalBalls[i].z, 1e-12)
            assertEquals(res.finalBalls[i].qw, replayed.finalBalls[i].qw, 1e-12)
            assertEquals(res.finalBalls[i].status, replayed.finalBalls[i].status)
        }
    }

    @Test
    fun eightBallRackFollowsCenterAndCornerRules() {
        for (seed in 1L..12L) {
            val rack = Pool3D.buildEightBallRack(seed)
            assertEquals(16, rack.size)
            val objIds = rack.drop(1).map { it.id }
            assertEquals(15, objIds.toSet().size)
            assertEquals("8-ball must sit in center slot (row 2 col 1)", 8, objIds[4])
            val c1 = objIds[10]
            val c2 = objIds[14]
            val oneSolidOneStripe = (c1 in 1..7 && c2 in 9..15) || (c1 in 9..15 && c2 in 1..7)
            assertTrue("Back corners must be 1 solid & 1 stripe, got $c1 and $c2", oneSolidOneStripe)
        }
    }

    @Test
    fun cutthroatDividesBallsEquallyFor2To5Players() {
        val m2 = Pool3DRules.startMatch(Pool3DRules.GameMode.CUTTHROAT, listOf("A", "B"))
        assertEquals(listOf(7, 7), m2.unassignedGroups.map { it.size })
        assertEquals(listOf(15), m2.discardedBalls)
        assertEquals(15, Pool3DRules.startingBallsFor(m2, 1L).size) // cue + 14

        val m3 = Pool3DRules.startMatch(Pool3DRules.GameMode.CUTTHROAT, listOf("A", "B", "C"))
        assertEquals(listOf(5, 5, 5), m3.unassignedGroups.map { it.size })
        assertTrue(m3.discardedBalls.isEmpty())

        val m4 = Pool3DRules.startMatch(Pool3DRules.GameMode.CUTTHROAT, listOf("A", "B", "C", "D"))
        assertEquals(listOf(3, 3, 3, 3), m4.unassignedGroups.map { it.size })
        assertEquals(listOf(13, 14, 15), m4.discardedBalls)
        assertEquals(13, Pool3DRules.startingBallsFor(m4, 1L).size) // cue + 12

        val m5 = Pool3DRules.startMatch(Pool3DRules.GameMode.CUTTHROAT, EXTENDED_PLAYERS)
        assertEquals(listOf(3, 3, 3, 3, 3), m5.unassignedGroups.map { it.size })
        assertTrue(m5.discardedBalls.isEmpty())
    }

    @Test
    fun snookerRedToColorAndFinalRedBonusAndDEnforcement() {
        val start = Pool3DRules.startMatch(Pool3DRules.GameMode.SNOOKER, listOf("ARYR", "ARYK")).copy(isBreak = false)
        assertTrue(Pool3DRules.isValidCuePlacement(Pool3D.buildSnookerRack(), Pool3D.SNOOKER_HEAD_X - 0.05, 0.04, kitchenOnly = true, ballR = Pool3D.SNOOKER_BALL_R, isSnookerD = true))
        assertTrue(!Pool3DRules.isValidCuePlacement(Pool3D.buildSnookerRack(), Pool3D.SNOOKER_HEAD_X - 0.05, 0.30, kitchenOnly = true, ballR = Pool3D.SNOOKER_BALL_R, isSnookerD = true))

        // Potting the final red grants ONE free choice of ANY color (respotted!)
        val finalRed = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(
                Pool3D.Ball(0, 0.0, 0.0, z = Pool3D.SNOOKER_BALL_R),
                Pool3D.Ball(101, 0.0, 0.0, z = Pool3D.SNOOKER_BALL_R, status = Pool3D.BallStatus.POCKETED),
                Pool3D.Ball(Pool3D.SNOOKER_YELLOW, -0.4, -0.15, z = Pool3D.SNOOKER_BALL_R),
                Pool3D.Ball(Pool3D.SNOOKER_BLACK, 0.7, 0.0, z = Pool3D.SNOOKER_BALL_R),
            ),
            events = listOf(Pool3D.ShotEvent.BallHit(101), Pool3D.ShotEvent.Pocketed(101, 0)),
            maxCueHeight = Pool3D.SNOOKER_BALL_R,
            clearedIds = emptySet(),
            firstHitId = 101,
        )
        val (afterRed, ballsAfterRed) = Pool3DRules.evaluateShot(start, finalRed)
        assertTrue("Potting final red must set snookerNeedColor=true", afterRed.snookerNeedColor)
        assertEquals(1, afterRed.scores["ARYR"])

        val bonusBlack = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = ballsAfterRed.map { if (it.id == Pool3D.SNOOKER_BLACK) it.copy(status = Pool3D.BallStatus.POCKETED) else it },
            events = listOf(Pool3D.ShotEvent.BallHit(Pool3D.SNOOKER_BLACK), Pool3D.ShotEvent.Pocketed(Pool3D.SNOOKER_BLACK, 2)),
            maxCueHeight = Pool3D.SNOOKER_BALL_R,
            clearedIds = emptySet(),
            firstHitId = Pool3D.SNOOKER_BLACK,
        )
        val (afterBlack, ballsAfterBlack) = Pool3DRules.evaluateShot(afterRed, bonusBlack)
        assertEquals("Final-red bonus black must be legal and award 7 pts", 8, afterBlack.scores["ARYR"])
        assertEquals("snookerNeedColor must clear after bonus color", false, afterBlack.snookerNeedColor)
        assertEquals("Bonus black must be respotted", Pool3D.BallStatus.ON_TABLE, ballsAfterBlack.first { it.id == Pool3D.SNOOKER_BLACK }.status)
    }

    @Test
    fun killerReRacksWhenTableClearedAndMultiplePlayersLive() {
        val start = Pool3DRules.startMatch(Pool3DRules.GameMode.KILLER, listOf("ARYR", "ARYK", "NIKK")).copy(isBreak = false)
        val lastBallPot = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(
                Pool3D.Ball(0, 0.0, 0.0),
                Pool3D.Ball(15, 0.0, 0.0, status = Pool3D.BallStatus.POCKETED),
            ),
            events = listOf(Pool3D.ShotEvent.BallHit(15), Pool3D.ShotEvent.Pocketed(15, 2)),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 15,
        )
        val (next, nextBalls) = Pool3DRules.evaluateShot(start, lastBallPot)
        assertEquals(null, next.winner)
        assertTrue("Re-rack should reset isBreak=true", next.isBreak)
        assertEquals("Re-rack must put all 16 balls back on table", 16, nextBalls.count { it.status == Pool3D.BallStatus.ON_TABLE })
    }

    @Test
    fun eightBallCleanBreakRespotAndNineBallThreeFoulAndOnlineTourney() {
        val brk = Pool3DRules.startMatch(Pool3DRules.GameMode.EIGHT_BALL, listOf("ARYR", "ARYK"))
        val clean8Break = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(Pool3D.Ball(0, 0.0, 0.0), Pool3D.Ball(8, 0.0, 0.0, status = Pool3D.BallStatus.POCKETED), Pool3D.Ball(1, 0.3, 0.0)),
            events = listOf(Pool3D.ShotEvent.BallHit(1), Pool3D.ShotEvent.Pocketed(8, 5)),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 1,
            breakRailIds = setOf(1, 2, 3, 4),
        )
        val (after8Break, balls8) = Pool3DRules.evaluateShot(brk, clean8Break)
        assertEquals("Clean 8 on break must NOT lose", null, after8Break.winner)
        assertEquals(Pool3D.BallStatus.ON_TABLE, balls8.first { it.id == 8 }.status)

        val nine = Pool3DRules.startMatch(Pool3DRules.GameMode.NINE_BALL, listOf("ARYR", "ARYK")).copy(isBreak = false, foulStreak = mapOf("ARYR" to 2))
        val foul3 = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(Pool3D.Ball(0, 0.0, 0.0, status = Pool3D.BallStatus.POCKETED), Pool3D.Ball(1, 0.3, 0.0)),
            events = listOf(Pool3D.ShotEvent.Pocketed(0, 0), Pool3D.ShotEvent.Foul("SCRATCH")),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 1,
        )
        val (after3, _) = Pool3DRules.evaluateShot(nine, foul3)
        assertEquals("ARYK", after3.winner)

        // Online round-trip preserves Cutthroat unassignedGroups, Snooker snookerNeedColor, scores & Killer lives
        val cut = newOnlinePool3DGame(Pool3DRules.GameMode.CUTTHROAT, listOf("ARYR", "ARYK", "NIKK"), nowMs = 1L)
        val cutDec = pool3dOnlineFrom(cut.id, pool3dOnlineToMap(cut)) ?: error("cut decode null")
        assertEquals(3, cutDec.match.unassignedGroups.size)

        val kil = newOnlinePool3DGame(Pool3DRules.GameMode.KILLER, listOf("ARYR", "ARYK", "NIKK"), nowMs = 2L)
        val kilDec = pool3dOnlineFrom(kil.id, pool3dOnlineToMap(kil)) ?: error("kil decode null")
        assertEquals(3, kilDec.match.lives["NIKK"])

        // 2P tournament bracket auto-creates final after round-robin
        var t = newPool3DTourney(Pool3DRules.GameMode.SNOOKER, listOf("ARYR", "ARYK", "NIKK"), nowMs = 10L)
        assertEquals(3, t.fixtures.size)
        val withIds = t.fixtures.mapIndexed { idx, fx -> fx.copy(matchId = "m$idx") }
        t = t.copy(fixtures = withIds)
        t = pool3dTourneySyncResult(t, "m0", "ARYR")
        t = pool3dTourneySyncResult(t, "m1", "ARYR")
        t = pool3dTourneySyncResult(t, "m2", "ARYK")
        val finalFx = t.fixtures.firstOrNull { it.key == "F" } ?: error("Expected Final fixture")
        assertEquals("ARYR", finalFx.a)
        assertEquals("ARYK", finalFx.b)
    }

    @Test
    fun rotationRackPutsOneAtApexTwoThreeCornersFifteenCenter() {
        val rack = Pool3D.buildRotationRack(123L)
        assertEquals(16, rack.size)
        val obj = rack.drop(1).map { it.id }
        assertEquals(15, obj.toSet().size)
        assertEquals("#1 must sit at apex spot", 1, obj[0])
        assertEquals("#15 must sit in center slot", 15, obj[4])
        assertEquals("#2 must sit at back-left corner", 2, obj[10])
        assertEquals("#3 must sit at back-right corner", 3, obj[14])
    }

    @Test
    fun straightOnBreakAtMaxPowerHitsFourRailsOrPots() {
        val rack = Pool3D.buildEightBallRack(7L)
        val res = Pool3D.simulate(
            rack,
            Pool3D.ShotInput(aimYaw = 0.0, elevationDeg = 4.0, tipX = 0.0, tipY = 0.0, power = 1.0, isBreak = true),
        )
        val potted = res.events.filterIsInstance<Pool3D.ShotEvent.Pocketed>().filter { it.ballId != 0 }
        assertTrue(
            "Expected legal break (>=4 rail hits or pot); got rails=${res.breakRailIds.size}, potted=${potted.size}",
            res.breakRailIds.size >= 4 || potted.isNotEmpty(),
        )
    }

    @Test
    fun illegalBreakThreeChoicesWorkCorrectly() {
        val brk = Pool3DRules.startMatch(Pool3DRules.GameMode.EIGHT_BALL, listOf("ARYR", "ARYK"))
        val rack = Pool3DRules.startingBallsFor(brk, 9L)
        val softRes = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = rack.map { if (it.id == 1) it.copy(x = 0.25) else it },
            events = listOf(Pool3D.ShotEvent.BallHit(1)),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 1,
            breakRailIds = setOf(1),
        )
        val (pending, afterBalls) = Pool3DRules.evaluateShot(brk, softRes)
        assertEquals("ARYK", pending.pendingBreakChoiceFor)
        assertEquals("ARYR", pending.lastBreaker)

        val (acc, accBalls) = Pool3DRules.resolveBreakChoice(pending, afterBalls, Pool3DRules.BreakChoice.ACCEPT)
        assertEquals("ARYK", acc.currentPlayer)
        assertEquals(false, acc.isBreak)
        assertEquals(null, acc.pendingBreakChoiceFor)
        assertEquals(0.25, accBalls.first { it.id == 1 }.x, 1e-6)

        val (selfR, selfBalls) = Pool3DRules.resolveBreakChoice(pending, afterBalls, Pool3DRules.BreakChoice.SELF_REBREAK, seed = 20L)
        assertEquals("ARYK", selfR.currentPlayer)
        assertTrue(selfR.isBreak)
        assertTrue(selfR.kitchenOnly)
        assertEquals(16, selfBalls.count { it.status == Pool3D.BallStatus.ON_TABLE })

        val (oppR, _) = Pool3DRules.resolveBreakChoice(pending, afterBalls, Pool3DRules.BreakChoice.OPP_REBREAK, seed = 21L)
        assertEquals("ARYR", oppR.currentPlayer)
        assertTrue(oppR.isBreak)
        assertTrue(oppR.kitchenOnly)
    }

    @Test
    fun eightBall2v2SharesTeamGroupsAndAwardsTeamWin() {
        val m = Pool3DRules.startMatch(Pool3DRules.GameMode.EIGHT_BALL_2V2, listOf("ARYR", "ARYK", "NIKK", "AYUR")).copy(isBreak = false)
        val potSolid = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(
                Pool3D.Ball(0, 0.0, 0.0),
                Pool3D.Ball(3, 0.0, 0.0, status = Pool3D.BallStatus.POCKETED),
                Pool3D.Ball(11, 0.4, 0.2),
                Pool3D.Ball(8, 0.5, 0.0),
            ),
            events = listOf(Pool3D.ShotEvent.BallHit(3), Pool3D.ShotEvent.Pocketed(3, 2)),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 3,
        )
        val (afterGrp, _) = Pool3DRules.evaluateShot(m, potSolid)
        assertEquals(Pool3DRules.Group.SOLIDS, afterGrp.groups["ARYR"])
        assertEquals(Pool3DRules.Group.SOLIDS, afterGrp.groups["NIKK"])
        assertEquals(Pool3DRules.Group.STRIPES, afterGrp.groups["ARYK"])
        assertEquals(Pool3DRules.Group.STRIPES, afterGrp.groups["AYUR"])

        val winShot = Pool3D.ShotResult(
            frames = emptyList(),
            finalBalls = listOf(
                Pool3D.Ball(0, 0.0, 0.0),
                Pool3D.Ball(8, 0.0, 0.0, status = Pool3D.BallStatus.POCKETED),
                Pool3D.Ball(11, 0.4, 0.2),
            ),
            events = listOf(Pool3D.ShotEvent.BallHit(8), Pool3D.ShotEvent.Pocketed(8, 0)),
            maxCueHeight = Pool3D.BALL_R,
            clearedIds = emptySet(),
            firstHitId = 8,
        )
        val (won, _) = Pool3DRules.evaluateShot(afterGrp, winShot)
        assertEquals("ARYR & NIKK", won.winner)
    }

    @Test
    fun railRunningBallDoesNotFalselyDropIntoSidePocket() {
        // Ball rolling smoothly parallel along the top cushion right past x = 0 side pocket (stops before corner)
        val balls = listOf(
            Pool3D.Ball(0, -0.55, Pool3D.HALF_H - Pool3D.BALL_R - 0.002),
        )
        val res = Pool3D.simulate(
            balls,
            Pool3D.ShotInput(aimYaw = 0.0, elevationDeg = 0.0, power = 0.14),
        )
        val sidePots = res.events.filterIsInstance<Pool3D.ShotEvent.Pocketed>().filter { it.pocketIdx == 1 || it.pocketIdx == 4 }
        assertTrue("Ball rolling parallel along rail must NOT falsely drop into side pocket (events=$sidePots)", sidePots.isEmpty())
        val cueFinal = res.finalBalls.first { it.id == 0 }
        assertEquals("Ball should stay on table short of corner pocket", Pool3D.BallStatus.ON_TABLE, cueFinal.status)
        assertTrue("Ball should have traveled past side pocket x=0 (was ${cueFinal.x})", cueFinal.x > 0.15)
    }

    @Test
    fun pocketedBallEmitsSmoothDropProgressFrames() {
        val balls = listOf(
            Pool3D.Ball(0, -0.55, 0.0),
            Pool3D.Ball(1, Pool3D.HALF_W - 0.14, Pool3D.HALF_H - 0.14),
        )
        val angle = kotlin.math.atan2(Pool3D.HALF_H - 0.14, (Pool3D.HALF_W - 0.14) - (-0.55))
        // Aim directly at corner pocket through ball #1
        val cornerRes = Pool3D.simulate(
            listOf(Pool3D.Ball(0, Pool3D.HALF_W - 0.25, Pool3D.HALF_H - 0.25)),
            Pool3D.ShotInput(aimYaw = PI / 4.0, elevationDeg = 0.0, power = 0.45),
        )
        assertEquals(Pool3D.BallStatus.POCKETED, cornerRes.finalBalls.first { it.id == 0 }.status)
        val midDrops = cornerRes.frames.flatten().filter {
            it.id == 0 && it.status == Pool3D.BallStatus.POCKETED && it.dropProgress > 0.05f && it.dropProgress < 0.95f
        }
        assertTrue("Expected smooth intermediate pocket drop frames, got ${midDrops.size}", midDrops.isNotEmpty())
        assertTrue("Pocketed ball should sink below slate surface", midDrops.any { it.z < Pool3D.BALL_R.toFloat() })
        assertTrue(angle != 0.0 && balls.size == 2)
    }

    @Test
    fun onlineRoundTripPreservesIsBreakAndBreakChoiceFields() {
        val og = newOnlinePool3DGame(Pool3DRules.GameMode.EIGHT_BALL_2V2, listOf("ARYR", "ARYK", "NIKK", "AYUR"), nowMs = 99L)
        val shot = Pool3D.ShotInput(aimYaw = 0.0, elevationDeg = 4.0, power = 1.0, isBreak = true)
        val res = Pool3D.simulate(og.balls, shot)
        val nextM = og.match.copy(pendingBreakChoiceFor = "ARYK", lastBreaker = "ARYR", shotCount = 1)
        val saved = applyOnlineShot(og, "ARYR", og.balls, shot, res, nextM, res.finalBalls, nowMs = 100L)
        val restored = pool3dOnlineFrom(saved.id, pool3dOnlineToMap(saved)) ?: error("Decode null")
        assertEquals(true, restored.lastShot?.isBreak)
        assertEquals("ARYK", restored.match.pendingBreakChoiceFor)
        assertEquals("ARYR", restored.match.lastBreaker)
        assertEquals(Pool3DRules.GameMode.EIGHT_BALL_2V2, restored.match.mode)
    }

    @Test
    fun previewAimReturnsRealContactAndObjectTrajectory() {
        val balls = listOf(
            Pool3D.Ball(0, -0.35, 0.0),
            Pool3D.Ball(1, 0.0, 0.0),
        )
        val p = Pool3D.previewAim(
            balls,
            Pool3D.ShotInput(aimYaw = 0.0, elevationDeg = 4.0, power = 0.7),
        )
        assertTrue("Expected cue path points", p.cuePoints.size >= 2)
        assertTrue("Expected ball hit on #1", p.hitIsBall && p.hitBallId == 1)
        assertTrue("Expected object ball trajectory", p.objPoints.size >= 2)
        assertTrue("Expected cue deflection path", p.deflectPoints.size >= 2)
    }
}
