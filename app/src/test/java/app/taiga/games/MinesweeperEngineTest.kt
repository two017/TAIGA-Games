package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MinesweeperEngineTest {

    @Test
    fun difficultySpecsMatchRequirements() {
        val easy = MinesweeperEngine.Difficulty.EASY
        assertEquals(8, easy.cols)
        assertEquals(10, easy.rows)
        assertEquals(12, easy.mines)
        assertEquals(68, easy.safeCount)

        val med = MinesweeperEngine.Difficulty.MED
        assertEquals(10, med.cols)
        assertEquals(14, med.rows)
        assertEquals(24, med.mines)
        assertEquals(116, med.safeCount)

        val hard = MinesweeperEngine.Difficulty.HARD
        assertEquals(12, hard.cols)
        assertEquals(16, hard.rows)
        assertEquals(42, hard.mines)
        assertEquals(150, hard.safeCount)
    }

    @Test
    fun exactMineCountForAllDifficulties() {
        for (diff in MinesweeperEngine.Difficulty.entries) {
            val cells = MinesweeperEngine.placeMines(diff, seed = 4242L, safeX = diff.cols / 2, safeY = diff.rows / 2)
            assertEquals(diff.cellCount, cells.size)
            assertEquals(diff.mines, cells.count { it.isMine })
        }
    }

    @Test
    fun safeFirstClickGuarantees3x3OpeningPocket() {
        for (diff in MinesweeperEngine.Difficulty.entries) {
            val clickX = diff.cols / 2
            val clickY = diff.rows / 2
            val initial = MinesweeperEngine.newClassic(diff, seed = 9911L)
            assertFalse(initial.minesPlaced)

            val outcome = MinesweeperEngine.reveal(initial, clickX, clickY)
            assertTrue(outcome.changed)
            assertFalse(outcome.hitMine)
            assertTrue(outcome.state.minesPlaced)
            assertEquals(MinesweeperEngine.GameStatus.PLAYING, outcome.state.status)

            // Every cell in the 3x3 pocket around the first click must be mine-free & revealed
            for (dy in -1..1) {
                for (dx in -1..1) {
                    val nx = clickX + dx
                    val ny = clickY + dy
                    if (outcome.state.inBounds(nx, ny)) {
                        val c = outcome.state.cellAt(nx, ny)
                        assertFalse("($nx,$ny) should not be a mine", c.isMine)
                        assertTrue("($nx,$ny) should be revealed by flood fill", c.isRevealed)
                    }
                }
            }
            assertEquals(0, outcome.state.cellAt(clickX, clickY).adjacent)
            assertEquals(diff.mines, outcome.state.cells.count { it.isMine })
        }
    }

    @Test
    fun deterministicDailySeedMatchesAcrossCallsAndDiffersAcrossDates() {
        val dayA = MinesweeperEngine.newDaily("2026-12-29", MinesweeperEngine.Difficulty.MED)
        val dayARepeat = MinesweeperEngine.newDaily("2026-12-29", MinesweeperEngine.Difficulty.MED)
        val dayB = MinesweeperEngine.newDaily("2026-12-30", MinesweeperEngine.Difficulty.MED)

        assertEquals(dayA.seed, dayARepeat.seed)
        assertEquals(dayA.startCell, dayARepeat.startCell)
        assertEquals(dayA.cells, dayARepeat.cells)

        assertNotEquals(dayA.seed, dayB.seed)
        assertNotEquals(dayA.cells, dayB.cells)

        // Daily startCell must have a guaranteed safe 3x3 opening pocket
        val start = dayA.startCell
        assertNotNull(start)
        for (dy in -1..1) {
            for (dx in -1..1) {
                val nx = start!!.first + dx
                val ny = start.second + dy
                assertFalse("Daily start pocket ($nx,$ny) must be safe", dayA.cellAt(nx, ny).isMine)
            }
        }
        val opened = MinesweeperEngine.startDaily(dayA)
        assertFalse(opened.hitMine)
        assertTrue(opened.revealedCoords.size >= 9)
    }

    @Test
    fun neighborCountsAreExact() {
        val diff = MinesweeperEngine.Difficulty.EASY
        // Place mines in an L around (1,1): (0,0), (1,0), (2,0), (0,1)
        val mines = setOf(0 to 0, 1 to 0, 2 to 0, 0 to 1)
        val state = MinesweeperEngine.fromMineSet(diff, mines)

        assertEquals(4, state.cellAt(1, 1).adjacent)
        assertEquals(2, state.cellAt(2, 1).adjacent)
        assertEquals(1, state.cellAt(3, 0).adjacent)
        assertEquals(1, state.cellAt(0, 2).adjacent)
        assertEquals(0, state.cellAt(5, 5).adjacent)
        assertTrue(state.cellAt(0, 0).isMine)
    }

    @Test
    fun floodFillRevealsConnectedZerosAndNumberFrontierWithoutCrossingMines() {
        val diff = MinesweeperEngine.Difficulty.EASY
        // Vertical mine wall at x = 3 for all y in 0..9
        val mines = (0 until diff.rows).map { 3 to it }.toSet()
        val state = MinesweeperEngine.fromMineSet(diff, mines)

        val outcome = MinesweeperEngine.reveal(state, 0, 5)
        assertTrue(outcome.changed)
        assertFalse(outcome.hitMine)
        // Left side columns 0, 1, 2 (3 * 10 = 30 cells) should all be revealed; wall & right side remain hidden
        assertEquals(30, outcome.state.revealedCount)
        assertTrue(outcome.state.cellAt(2, 5).isRevealed)
        assertEquals(3, outcome.state.cellAt(2, 5).adjacent)
        assertFalse(outcome.state.cellAt(3, 5).isRevealed)
        assertFalse(outcome.state.cellAt(4, 5).isRevealed)
    }

    @Test
    fun flagToggleUpdatesRemainingCountAndBlocksReveal() {
        val diff = MinesweeperEngine.Difficulty.EASY
        val mines = setOf(0 to 0, 1 to 0)
        val state = MinesweeperEngine.fromMineSet(diff, mines)

        val flagged = MinesweeperEngine.toggleFlag(state, 0, 0)
        assertTrue(flagged.cellAt(0, 0).isFlagged)
        assertEquals(1, flagged.flaggedCount)
        assertEquals(diff.mines - 1, flagged.remainingMines)

        // Flagged cell cannot be revealed until unflagged
        val blocked = MinesweeperEngine.reveal(flagged, 0, 0)
        assertFalse(blocked.changed)
        assertFalse(blocked.hitMine)

        val unflagged = MinesweeperEngine.toggleFlag(flagged, 0, 0)
        assertFalse(unflagged.cellAt(0, 0).isFlagged)
        assertEquals(0, unflagged.flaggedCount)
        assertEquals(diff.mines, unflagged.remainingMines)
    }

    @Test
    fun chordRevealOpensSatisfiedNeighborsAndDetonatesOnWrongFlag() {
        val diff = MinesweeperEngine.Difficulty.EASY
        val mines = setOf(0 to 0, 2 to 0)
        val s0 = MinesweeperEngine.fromMineSet(diff, mines)
        val s1 = MinesweeperEngine.reveal(s0, 1, 1).state
        assertEquals(2, s1.cellAt(1, 1).adjacent)
        assertFalse(MinesweeperEngine.isChordReady(s1, 1, 1))

        // Flag only one -> not satisfied yet
        val s2 = MinesweeperEngine.toggleFlag(s1, 0, 0)
        assertFalse(MinesweeperEngine.isChordReady(s2, 1, 1))
        assertFalse(MinesweeperEngine.chord(s2, 1, 1).changed)

        // Flag second correctly -> chord reveals all remaining safe neighbors cleanly
        val s3 = MinesweeperEngine.toggleFlag(s2, 2, 0)
        assertTrue(MinesweeperEngine.isChordReady(s3, 1, 1))
        val chordWin = MinesweeperEngine.chord(s3, 1, 1)
        assertTrue(chordWin.changed)
        assertFalse(chordWin.hitMine)
        assertTrue(chordWin.state.cellAt(1, 0).isRevealed)
        assertTrue(chordWin.state.cellAt(0, 1).isRevealed)

        // Wrong flag chord -> detonates unflagged mine and marks wrong flag
        val wrong = MinesweeperEngine.toggleFlag(s2, 1, 0)
        assertTrue(MinesweeperEngine.isChordReady(wrong, 1, 1))
        val chordBoom = MinesweeperEngine.chord(wrong, 1, 1)
        assertTrue(chordBoom.hitMine)
        assertEquals(MinesweeperEngine.GameStatus.LOST, chordBoom.state.status)
        assertTrue(chordBoom.state.cellAt(2, 0).isDetonated)
        assertTrue(chordBoom.state.cellAt(1, 0).isWrongFlag)
    }

    @Test
    fun winDetectionAutoFlagsAllMinesAndLossRevealsAllMines() {
        val diff = MinesweeperEngine.Difficulty.EASY
        val mines = (0 until diff.mines).map { it % diff.cols to it / diff.cols }.toSet()
        var state = MinesweeperEngine.fromMineSet(diff, mines)

        // Win by clearing all safe cells
        for (y in 0 until diff.rows) {
            for (x in 0 until diff.cols) {
                if ((x to y) in mines) continue
                val res = MinesweeperEngine.reveal(state, x, y)
                state = res.state
                if (res.won) break
            }
            if (state.status == MinesweeperEngine.GameStatus.WON) break
        }
        assertEquals(MinesweeperEngine.GameStatus.WON, state.status)
        assertEquals(diff.safeCount, state.revealedCount)
        assertEquals(0, state.remainingMines)
        for ((mx, my) in mines) {
            assertTrue(state.cellAt(mx, my).isFlagged)
        }

        // Loss by hitting a mine directly
        val fresh = MinesweeperEngine.fromMineSet(diff, mines)
        val firstMine = mines.first()
        val lost = MinesweeperEngine.reveal(fresh, firstMine.first, firstMine.second)
        assertTrue(lost.hitMine)
        assertEquals(MinesweeperEngine.GameStatus.LOST, lost.state.status)
        assertEquals(firstMine, lost.state.boomAt)
        assertTrue(lost.state.cellAt(firstMine.first, firstMine.second).isDetonated)
        for ((mx, my) in mines) {
            assertTrue(lost.state.cellAt(mx, my).isRevealed)
        }
        assertNull(MinesweeperEngine.reveal(lost.state, 7, 9).revealedCoords.firstOrNull())
    }

    @Test
    fun timerFormattingProducesFixedWidthClockAndShortTime() {
        assertEquals("00:00.000", MinesweeperEngine.formatClock(0L))
        assertEquals("00:14.238", MinesweeperEngine.formatClock(14_238L))
        assertEquals("02:05.007", MinesweeperEngine.formatClock(125_007L))
        assertEquals("14.238s", MinesweeperEngine.formatShortTime(14_238L))
        assertEquals("1:12.045", MinesweeperEngine.formatShortTime(72_045L))

        val daySeed = MinesweeperEngine.dateSeed("2026-12-29", MinesweeperEngine.Difficulty.EASY)
        val badge = MinesweeperEngine.seedBadge(daySeed)
        assertEquals(4, badge.length)
        assertTrue(badge.all { it in '0'..'9' || it in 'A'..'F' })
        assertTrue(abs(MinesweeperEngine.neighbors8(MinesweeperEngine.Difficulty.EASY, 0, 0).size) == 3)
    }
}
