package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BattleshipEngineTest {

    private fun simpleFleet(mode: BattleshipEngine.Mode): BattleshipEngine.Fleet {
        val ships = mode.fleet.mapIndexed { row, spec ->
            BattleshipEngine.PlacedShip(spec.code, spec.name, spec.length, 0, row, true)
        }
        return BattleshipEngine.Fleet(ships)
    }

    @Test
    fun placementBoundsAndOverlapValidation() {
        val mode = BattleshipEngine.Mode.CLASSIC
        val carrier = mode.fleet.first { it.code == "CV" }
        val cruiser = mode.fleet.first { it.code == "CR" }

        // Out of bounds horizontal and vertical
        assertFalse(BattleshipEngine.canPlaceShip(mode, emptyList(), carrier, 6, 0, true))
        assertFalse(BattleshipEngine.canPlaceShip(mode, emptyList(), carrier, 0, 6, false))
        assertFalse(BattleshipEngine.canPlaceShip(mode, emptyList(), carrier, -1, 0, true))
        assertFalse(BattleshipEngine.canPlaceShip(mode, emptyList(), carrier, 0, -1, false))

        // Valid edge placements
        assertTrue(BattleshipEngine.canPlaceShip(mode, emptyList(), carrier, 5, 9, true))
        assertTrue(BattleshipEngine.canPlaceShip(mode, emptyList(), carrier, 9, 5, false))

        val f1 = BattleshipEngine.placeShip(BattleshipEngine.Fleet(), mode, carrier, 2, 2, true)
        assertNotNull(f1)

        // Overlapping perpendicular ship rejected
        assertFalse(BattleshipEngine.canPlaceShip(mode, f1!!.ships, cruiser, 4, 1, false))
        assertNull(BattleshipEngine.placeShip(f1, mode, cruiser, 4, 1, false))

        // Adjacent non-overlapping ship allowed
        val f2 = BattleshipEngine.placeShip(f1, mode, cruiser, 2, 3, true)
        assertNotNull(f2)
        assertEquals(2, f2!!.ships.size)

        // Repositioning the same ship code replaces it cleanly
        val f3 = BattleshipEngine.placeShip(f2, mode, carrier, 0, 0, false)
        assertNotNull(f3)
        assertEquals(2, f3!!.ships.size)
        assertEquals(0, f3.shipByCode("CV")!!.x)
        assertFalse(f3.shipByCode("CV")!!.horizontal)
    }

    @Test
    fun randomizeProducesCompleteNonOverlappingFleets() {
        for (mode in BattleshipEngine.Mode.entries) {
            val expectedCells = mode.fleet.sumOf { it.length }
            for (seed in 1..25) {
                val fleet = BattleshipEngine.randomizeFleet(mode, Random(seed))
                assertTrue("Mode $mode seed $seed must be complete", fleet.isComplete(mode))
                assertEquals(mode.fleet.size, fleet.ships.size)
                val occupied = fleet.occupiedIndices(mode.size)
                assertEquals("No overlapping cells allowed", expectedCells, occupied.size)
                for (ship in fleet.ships) {
                    for ((cx, cy) in ship.cells) {
                        assertTrue("x=$cx out of bounds", cx in 0 until mode.size)
                        assertTrue("y=$cy out of bounds", cy in 0 until mode.size)
                    }
                }
            }
        }
    }

    @Test
    fun hitMissSunkAndTurnProgressionWorkCorrectly() {
        val mode = BattleshipEngine.Mode.BLITZ
        val f0 = simpleFleet(mode)
        val f1 = simpleFleet(mode)
        val m0 = BattleshipEngine.Match(
            mode = mode,
            players = listOf("ARYR", "ARYK"),
            phase = BattleshipEngine.Phase.PLAYING,
            turnIdx = 0,
            fleets = listOf(f0, f1),
            vsBot = false,
            online = false,
        )

        // Hit destroyer first cell (row 3, col 0) -> HIT, keeps turn
        val hit1 = BattleshipEngine.fireShot(m0, 0, 0, 3)
        assertNotNull(hit1)
        assertEquals(BattleshipEngine.ShotOutcome.HIT, hit1!!.outcome)
        assertEquals(0, hit1.match.turnIdx)
        assertEquals(BattleshipEngine.Phase.PLAYING, hit1.match.phase)
        assertNull(hit1.sunkShip)
        assertEquals(1, hit1.match.streak)

        // Hit destroyer second cell (row 3, col 1) -> SUNK, keeps turn
        val sunk = BattleshipEngine.fireShot(hit1.match, 0, 1, 3)
        assertNotNull(sunk)
        assertEquals(BattleshipEngine.ShotOutcome.SUNK, sunk!!.outcome)
        assertEquals("DD", sunk.sunkShip?.code)
        assertEquals(0, sunk.match.turnIdx)
        assertEquals(2, sunk.match.streak)

        // Miss at (7, 7) -> MISS, switches turn and triggers privacy curtain in Pass & Play
        val miss = BattleshipEngine.fireShot(sunk.match, 0, 7, 7)
        assertNotNull(miss)
        assertEquals(BattleshipEngine.ShotOutcome.MISS, miss!!.outcome)
        assertEquals(1, miss.match.turnIdx)
        assertEquals(BattleshipEngine.Phase.CURTAIN_TO_TURN, miss.match.phase)
        assertEquals(0, miss.match.streak)
    }

    @Test
    fun repeatShotOutOfBoundsAndWrongTurnRejected() {
        val mode = BattleshipEngine.Mode.BLITZ
        val m0 = BattleshipEngine.Match(
            mode = mode,
            players = listOf("ARYR", "ARYK"),
            phase = BattleshipEngine.Phase.PLAYING,
            turnIdx = 0,
            fleets = listOf(simpleFleet(mode), simpleFleet(mode)),
            vsBot = true,
        )

        assertNull(BattleshipEngine.fireShot(m0, 1, 0, 0)) // wrong turn
        assertNull(BattleshipEngine.fireShot(m0, 0, -1, 0)) // out of bounds
        assertNull(BattleshipEngine.fireShot(m0, 0, mode.size, 0)) // out of bounds

        val after = BattleshipEngine.fireShot(m0, 0, 0, 0)!!.match
        assertNull(BattleshipEngine.fireShot(after, 0, 0, 0)) // repeat hit rejected

        val afterMiss = BattleshipEngine.fireShot(after, 0, 7, 7)!!.match
        // Switch back to player 0 manually via player 1 missing to test repeat miss rejection
        val backTo0 = BattleshipEngine.fireShot(afterMiss, 1, 7, 7)!!.match
        assertNull(BattleshipEngine.fireShot(backTo0, 0, 7, 7)) // repeat miss rejected
    }

    @Test
    fun sinkingFinalShipTriggersVictoryAndEndsMatch() {
        val mode = BattleshipEngine.Mode.BLITZ
        var m = BattleshipEngine.Match(
            mode = mode,
            players = listOf("ARYR", "ARYK"),
            phase = BattleshipEngine.Phase.PLAYING,
            turnIdx = 0,
            fleets = listOf(simpleFleet(mode), simpleFleet(mode)),
            vsBot = true,
        )
        val enemyCells = m.fleets[1].ships.flatMap { it.cells }
        var lastOutcome: BattleshipEngine.ShotOutcome? = null
        for ((x, y) in enemyCells) {
            val res = BattleshipEngine.fireShot(m, 0, x, y)
            assertNotNull(res)
            lastOutcome = res!!.outcome
            m = res.match
        }
        assertEquals(BattleshipEngine.ShotOutcome.WIN, lastOutcome)
        assertEquals(BattleshipEngine.Phase.DONE, m.phase)
        assertEquals(0, m.winnerIdx)
        assertEquals(100, m.accuracyPercent(0))
        // No shots allowed after win
        assertNull(BattleshipEngine.fireShot(m, 0, 7, 7))
        assertNull(BattleshipEngine.pickBotShot(m, 1))
    }

    @Test
    fun passAndPlayPrivacyCurtainTransitionsCleanly() {
        val mode = BattleshipEngine.Mode.BLITZ
        val start = BattleshipEngine.newMatch(mode, listOf("ARYR", "ARYK"), vsBot = false)
        assertEquals(BattleshipEngine.Phase.SETUP_P0, start.phase)

        val p0Locked = BattleshipEngine.confirmFleet(start.copy(fleets = listOf(simpleFleet(mode), BattleshipEngine.Fleet())), 0)
        assertEquals(BattleshipEngine.Phase.CURTAIN_TO_P1, p0Locked.phase)

        val p1Setup = BattleshipEngine.dismissCurtain(p0Locked)
        assertEquals(BattleshipEngine.Phase.SETUP_P1, p1Setup.phase)

        val p1Locked = BattleshipEngine.confirmFleet(p1Setup.copy(fleets = listOf(p1Setup.fleets[0], simpleFleet(mode))), 1)
        assertEquals(BattleshipEngine.Phase.CURTAIN_TO_TURN, p1Locked.phase)

        val playing = BattleshipEngine.dismissCurtain(p1Locked)
        assertEquals(BattleshipEngine.Phase.PLAYING, playing.phase)
        assertEquals(0, playing.turnIdx)
    }

    @Test
    fun botHuntAndTargetTargetsAdjacentAndCollinearHitsLegally() {
        val mode = BattleshipEngine.Mode.CLASSIC
        val p0Fleet = BattleshipEngine.Fleet(
            listOf(
                BattleshipEngine.PlacedShip("CV", "CARRIER", 5, 2, 4, true),
                BattleshipEngine.PlacedShip("BS", "BATTLESHIP", 4, 0, 0, true),
                BattleshipEngine.PlacedShip("CR", "CRUISER", 3, 0, 2, true),
                BattleshipEngine.PlacedShip("SB", "SUB", 3, 6, 1, false),
                BattleshipEngine.PlacedShip("DD", "DESTROYER", 2, 8, 8, true),
            ),
        )
        // Single active hit at (4,4) -> bot MUST shoot an orthogonal neighbor of (4,4)
        val mSingleHit = BattleshipEngine.Match(
            mode = mode,
            players = listOf("ARYR", "BOT"),
            phase = BattleshipEngine.Phase.PLAYING,
            turnIdx = 1,
            fleets = listOf(p0Fleet, simpleFleet(mode)),
            shotsBy = listOf(emptySet(), setOf(4 * 10 + 4)),
            vsBot = true,
        )
        val pick1 = BattleshipEngine.pickBotShot(mSingleHit, botIdx = 1, rng = Random(42))
        assertNotNull(pick1)
        val neighbors = setOf(3 to 4, 5 to 4, 4 to 3, 4 to 5)
        assertTrue("Expected neighbor of (4,4), got $pick1", pick1 in neighbors)

        // Two horizontal hits at (3,4) and (4,4) -> bot MUST continue along row 4 at (2,4) or (5,4)
        val mTwoHits = mSingleHit.copy(shotsBy = listOf(emptySet(), setOf(4 * 10 + 3, 4 * 10 + 4)))
        val pick2 = BattleshipEngine.pickBotShot(mTwoHits, botIdx = 1, rng = Random(7))
        assertNotNull(pick2)
        assertTrue("Expected collinear continuation at (2,4) or (5,4), got $pick2", pick2 == (2 to 4) || pick2 == (5 to 4))

        // Full simulated bot game must finish cleanly with zero illegal/repeated shots
        var sim = BattleshipEngine.Match(
            mode = BattleshipEngine.Mode.BLITZ,
            players = listOf("ARYR", "BOT"),
            phase = BattleshipEngine.Phase.PLAYING,
            turnIdx = 1,
            fleets = listOf(BattleshipEngine.randomizeFleet(BattleshipEngine.Mode.BLITZ, Random(11)), simpleFleet(BattleshipEngine.Mode.BLITZ)),
            vsBot = true,
        )
        val seen = HashSet<Pair<Int, Int>>()
        var steps = 0
        while (sim.winnerIdx == null && steps < 100) {
            val s = BattleshipEngine.pickBotShot(sim, botIdx = 1, rng = Random(steps + 100))
            assertNotNull(s)
            assertTrue("Bot repeated shot $s", seen.add(s!!))
            val res = BattleshipEngine.fireShot(sim.copy(turnIdx = 1), 1, s.first, s.second)
            assertNotNull(res)
            sim = res!!.match
            steps++
        }
        assertEquals(1, sim.winnerIdx)
    }

    @Test
    fun encodeDecodeRoundTripAndMalformedRejection() {
        val mode = BattleshipEngine.Mode.CLASSIC
        val f0 = BattleshipEngine.randomizeFleet(mode, Random(99))
        val f1 = BattleshipEngine.randomizeFleet(mode, Random(123))

        val encodedFleet = BattleshipEngine.encodeFleet(f0)
        val decodedFleet = BattleshipEngine.decodeFleet(encodedFleet, mode)
        assertEquals(f0, decodedFleet)

        // Malformed / overlapping / out-of-bounds entries ignored safely
        val dirty = BattleshipEngine.decodeFleet("CV:0,0,H;BS:2,0,V;ZZ:1,1,H;DD:9,9,H;BAD", mode)
        assertEquals(1, dirty.ships.size)
        assertEquals("CV", dirty.ships.first().code)

        val shots = setOf(0, 12, 55, 99)
        assertEquals(shots, BattleshipEngine.decodeShots(BattleshipEngine.encodeShots(shots), mode))
        assertEquals(setOf(0, 99), BattleshipEngine.decodeShots("-1,0,99,100,abc", mode))

        val shot = BattleshipEngine.ShotRecord(0, 4, 7, BattleshipEngine.ShotOutcome.SUNK, "CR", "CRUISER")
        assertEquals(shot, BattleshipEngine.decodeLastShot(BattleshipEngine.encodeLastShot(shot)))

        val original = BattleshipEngine.Match(
            mode = mode,
            players = listOf("ARYR", "ARYK"),
            phase = BattleshipEngine.Phase.PLAYING,
            turnIdx = 1,
            fleets = listOf(f0, f1),
            shotsBy = listOf(shots, setOf(3, 4)),
            lastShot = shot,
            winnerIdx = null,
            moveCount = 6,
            streak = 2,
            vsBot = false,
            online = true,
            lastNote = "E8 SUNK CRUISER!",
        )
        val doc = BattleshipEngine.toDoc("ARYR", original, nowMs = 1700000000000L)
        val restored = BattleshipEngine.fromDoc(doc)
        assertNotNull(restored)
        assertEquals(original, restored)
    }
}
