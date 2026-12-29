package app.taiga.games

import kotlin.math.max
import kotlin.random.Random

/**
 * Pure-Kotlin deterministic Battleship naval strategy engine.
 * Zero Android dependencies so placement, hit/miss/sunk, victory, repeat-shot rejection,
 * probability-weighted hunt-and-target bot AI, and Firestore encoding are all unit-tested.
 */
object BattleshipEngine {

    data class ShipSpec(
        val code: String,
        val name: String,
        val length: Int,
    )

    enum class Mode(val label: String, val size: Int, val fleet: List<ShipSpec>) {
        BLITZ(
            label = "8×8",
            size = 8,
            fleet = listOf(
                ShipSpec("BS", "BATTLESHIP", 4),
                ShipSpec("CR", "CRUISER", 3),
                ShipSpec("SB", "SUB", 3),
                ShipSpec("DD", "DESTROYER", 2),
            ),
        ),
        CLASSIC(
            label = "10×10",
            size = 10,
            fleet = listOf(
                ShipSpec("CV", "CARRIER", 5),
                ShipSpec("BS", "BATTLESHIP", 4),
                ShipSpec("CR", "CRUISER", 3),
                ShipSpec("SB", "SUB", 3),
                ShipSpec("DD", "DESTROYER", 2),
            ),
        ),
    }

    data class PlacedShip(
        val code: String,
        val name: String,
        val length: Int,
        val x: Int,
        val y: Int,
        val horizontal: Boolean,
    ) {
        val cells: List<Pair<Int, Int>>
            get() = List(length) { i ->
                if (horizontal) (x + i) to y else x to (y + i)
            }

        fun occupies(cx: Int, cy: Int): Boolean =
            if (horizontal) cy == y && cx in x until (x + length)
            else cx == x && cy in y until (y + length)

        fun cellIndices(boardSize: Int): List<Int> =
            cells.map { (cx, cy) -> cy * boardSize + cx }

        fun hitCount(incomingShots: Set<Int>, boardSize: Int): Int =
            cellIndices(boardSize).count { it in incomingShots }

        fun isSunk(incomingShots: Set<Int>, boardSize: Int): Boolean =
            cellIndices(boardSize).all { it in incomingShots }
    }

    data class Fleet(val ships: List<PlacedShip> = emptyList()) {
        fun occupiedIndices(boardSize: Int): Set<Int> {
            val out = HashSet<Int>(ships.sumOf { it.length })
            for (s in ships) {
                for (idx in s.cellIndices(boardSize)) out.add(idx)
            }
            return out
        }

        fun shipAt(x: Int, y: Int): PlacedShip? = ships.firstOrNull { it.occupies(x, y) }

        fun shipByCode(code: String): PlacedShip? = ships.firstOrNull { it.code == code }

        fun isComplete(mode: Mode): Boolean {
            if (ships.size != mode.fleet.size) return false
            val expected = mode.fleet.map { it.code }.toSet()
            return ships.map { it.code }.toSet() == expected
        }

        fun allSunk(incomingShots: Set<Int>, boardSize: Int): Boolean =
            ships.isNotEmpty() && ships.all { it.isSunk(incomingShots, boardSize) }

        fun sunkShips(incomingShots: Set<Int>, boardSize: Int): List<PlacedShip> =
            ships.filter { it.isSunk(incomingShots, boardSize) }

        fun unsunkShips(incomingShots: Set<Int>, boardSize: Int): List<PlacedShip> =
            ships.filterNot { it.isSunk(incomingShots, boardSize) }

        fun remainingCells(incomingShots: Set<Int>, boardSize: Int): Int =
            ships.sumOf { it.length - it.hitCount(incomingShots, boardSize) }
    }

    enum class Phase {
        SETUP_P0,
        CURTAIN_TO_P1,
        SETUP_P1,
        CURTAIN_TO_TURN,
        PLAYING,
        DONE,
    }

    enum class ShotOutcome {
        MISS,
        HIT,
        SUNK,
        WIN,
    }

    data class ShotRecord(
        val shooterIdx: Int,
        val x: Int,
        val y: Int,
        val outcome: ShotOutcome,
        val sunkCode: String = "",
        val sunkName: String = "",
    )

    data class ShotResult(
        val match: Match,
        val outcome: ShotOutcome,
        val x: Int,
        val y: Int,
        val sunkShip: PlacedShip?,
        val winnerIdx: Int?,
    )

    data class Match(
        val mode: Mode = Mode.CLASSIC,
        val players: List<String> = listOf("ARYR", "ARYK"),
        val phase: Phase = Phase.SETUP_P0,
        val turnIdx: Int = 0,
        val fleets: List<Fleet> = listOf(Fleet(), Fleet()),
        val shotsBy: List<Set<Int>> = listOf(emptySet(), emptySet()),
        val lastShot: ShotRecord? = null,
        val winnerIdx: Int? = null,
        val moveCount: Int = 0,
        val streak: Int = 0,
        val vsBot: Boolean = false,
        val online: Boolean = false,
        val lastNote: String = "DEPLOY YOUR FLEET",
    ) {
        val currentPlayer: String
            get() = players.getOrElse(turnIdx) { players.firstOrNull() ?: "ARYR" }

        fun opponentOf(idx: Int): Int = 1 - idx.coerceIn(0, 1)

        fun cellIndex(x: Int, y: Int): Int = y * mode.size + x

        fun coordOf(idx: Int): Pair<Int, Int> = (idx % mode.size) to (idx / mode.size)

        fun coordLabel(x: Int, y: Int): String {
            val col = ('A' + x.coerceIn(0, 25))
            return "$col${y + 1}"
        }

        fun isHit(shooterIdx: Int, x: Int, y: Int): Boolean {
            val idx = cellIndex(x, y)
            if (idx !in shotsBy[shooterIdx]) return false
            return fleets[opponentOf(shooterIdx)].shipAt(x, y) != null
        }

        fun isMiss(shooterIdx: Int, x: Int, y: Int): Boolean {
            val idx = cellIndex(x, y)
            if (idx !in shotsBy[shooterIdx]) return false
            return fleets[opponentOf(shooterIdx)].shipAt(x, y) == null
        }

        fun sunkShipAt(shooterIdx: Int, x: Int, y: Int): PlacedShip? {
            val ship = fleets[opponentOf(shooterIdx)].shipAt(x, y) ?: return null
            return if (ship.isSunk(shotsBy[shooterIdx], mode.size)) ship else null
        }

        fun accuracyPercent(shooterIdx: Int): Int {
            val fired = shotsBy[shooterIdx]
            if (fired.isEmpty()) return 0
            val occ = fleets[opponentOf(shooterIdx)].occupiedIndices(mode.size)
            val hits = fired.count { it in occ }
            return ((hits * 100f) / fired.size).toInt().coerceIn(0, 100)
        }

        fun hitTotal(shooterIdx: Int): Int {
            val occ = fleets[opponentOf(shooterIdx)].occupiedIndices(mode.size)
            return shotsBy[shooterIdx].count { it in occ }
        }

        fun nextShipToPlace(playerIdx: Int): ShipSpec? {
            val placedCodes = fleets[playerIdx].ships.map { it.code }.toSet()
            return mode.fleet.firstOrNull { it.code !in placedCodes }
        }
    }

    fun newMatch(
        mode: Mode,
        players: List<String>,
        vsBot: Boolean = false,
        online: Boolean = false,
        rng: Random = Random.Default,
    ): Match {
        val cleaned = if (players.size >= 2) players.take(2) else listOf(players.firstOrNull() ?: "ARYR", if (vsBot) "BOT" else "ARYK")
        val p1Fleet = if (vsBot) randomizeFleet(mode, rng) else Fleet()
        return Match(
            mode = mode,
            players = cleaned,
            phase = Phase.SETUP_P0,
            turnIdx = 0,
            fleets = listOf(Fleet(), p1Fleet),
            shotsBy = listOf(emptySet(), emptySet()),
            vsBot = vsBot,
            online = online,
            lastNote = "${cleaned[0]} — DEPLOY FLEET",
        )
    }

    fun canPlaceShip(
        mode: Mode,
        existing: List<PlacedShip>,
        spec: ShipSpec,
        x: Int,
        y: Int,
        horizontal: Boolean,
    ): Boolean {
        if (spec.length <= 0) return false
        val endX = if (horizontal) x + spec.length - 1 else x
        val endY = if (horizontal) y else y + spec.length - 1
        if (x < 0 || y < 0 || endX >= mode.size || endY >= mode.size) return false
        val candidate = PlacedShip(spec.code, spec.name, spec.length, x, y, horizontal)
        val candCells = candidate.cells.toSet()
        for (ship in existing) {
            if (ship.code == spec.code) continue
            for (c in ship.cells) {
                if (c in candCells) return false
            }
        }
        return true
    }

    fun placeShip(
        fleet: Fleet,
        mode: Mode,
        spec: ShipSpec,
        x: Int,
        y: Int,
        horizontal: Boolean,
    ): Fleet? {
        if (!canPlaceShip(mode, fleet.ships, spec, x, y, horizontal)) return null
        val filtered = fleet.ships.filterNot { it.code == spec.code }
        return Fleet(filtered + PlacedShip(spec.code, spec.name, spec.length, x, y, horizontal))
    }

    fun removeShip(fleet: Fleet, code: String): Fleet =
        Fleet(fleet.ships.filterNot { it.code == code })

    fun randomizeFleet(mode: Mode, rng: Random = Random.Default): Fleet {
        repeat(200) {
            val placed = ArrayList<PlacedShip>(mode.fleet.size)
            var ok = true
            for (spec in mode.fleet.sortedByDescending { it.length }) {
                var didPlace = false
                for (attempt in 0 until 80) {
                    val horizontal = rng.nextBoolean()
                    val maxX = if (horizontal) mode.size - spec.length else mode.size - 1
                    val maxY = if (horizontal) mode.size - 1 else mode.size - spec.length
                    if (maxX < 0 || maxY < 0) break
                    val x = rng.nextInt(0, maxX + 1)
                    val y = rng.nextInt(0, maxY + 1)
                    if (canPlaceShip(mode, placed, spec, x, y, horizontal)) {
                        placed.add(PlacedShip(spec.code, spec.name, spec.length, x, y, horizontal))
                        didPlace = true
                        break
                    }
                }
                if (!didPlace) {
                    ok = false
                    break
                }
            }
            if (ok && placed.size == mode.fleet.size) {
                // Keep canonical fleet ordering
                val byCode = placed.associateBy { it.code }
                return Fleet(mode.fleet.mapNotNull { byCode[it.code] })
            }
        }
        // Deterministic row-packed fallback guaranteeing completeness
        val fallback = mode.fleet.mapIndexed { row, spec ->
            PlacedShip(spec.code, spec.name, spec.length, 0, row % mode.size, true)
        }
        return Fleet(fallback)
    }

    fun confirmFleet(match: Match, playerIdx: Int): Match {
        if (!match.fleets[playerIdx].isComplete(match.mode)) return match
        return when {
            match.online -> {
                val otherReady = match.fleets[match.opponentOf(playerIdx)].isComplete(match.mode)
                if (otherReady) {
                    match.copy(phase = Phase.PLAYING, turnIdx = 0, lastNote = "${match.players[0]}'S TURN")
                } else {
                    match.copy(lastNote = "WAITING FOR ${match.players[match.opponentOf(playerIdx)]}")
                }
            }
            match.vsBot -> {
                match.copy(
                    phase = Phase.PLAYING,
                    turnIdx = 0,
                    lastNote = "FIRE AT WILL, ${match.players[0]}",
                )
            }
            playerIdx == 0 && match.phase == Phase.SETUP_P0 -> {
                match.copy(
                    phase = Phase.CURTAIN_TO_P1,
                    lastNote = "HAND PHONE TO ${match.players[1]}",
                )
            }
            playerIdx == 1 && match.phase == Phase.SETUP_P1 -> {
                match.copy(
                    phase = Phase.CURTAIN_TO_TURN,
                    turnIdx = 0,
                    lastNote = "HAND PHONE TO ${match.players[0]}",
                )
            }
            else -> match
        }
    }

    fun dismissCurtain(match: Match): Match = when (match.phase) {
        Phase.CURTAIN_TO_P1 -> match.copy(phase = Phase.SETUP_P1, lastNote = "${match.players[1]} — DEPLOY FLEET")
        Phase.CURTAIN_TO_TURN -> match.copy(phase = Phase.PLAYING, lastNote = "${match.currentPlayer} — FIRE!")
        else -> match
    }

    /** Fires a single salvo at (x, y). Returns null if shot is illegal or repeated. */
    fun fireShot(match: Match, shooterIdx: Int, x: Int, y: Int): ShotResult? {
        if (match.phase != Phase.PLAYING || match.winnerIdx != null) return null
        if (shooterIdx != match.turnIdx) return null
        val size = match.mode.size
        if (x !in 0 until size || y !in 0 until size) return null
        val idx = match.cellIndex(x, y)
        if (idx in match.shotsBy[shooterIdx]) return null

        val oppIdx = match.opponentOf(shooterIdx)
        val oppFleet = match.fleets[oppIdx]
        val nextMyShots = match.shotsBy[shooterIdx] + idx
        val nextShotsBy = if (shooterIdx == 0) listOf(nextMyShots, match.shotsBy[1]) else listOf(match.shotsBy[0], nextMyShots)

        val hitShip = oppFleet.shipAt(x, y)
        val coord = match.coordLabel(x, y)

        if (hitShip == null) {
            val record = ShotRecord(shooterIdx, x, y, ShotOutcome.MISS)
            val nextTurn = oppIdx
            val nextPhase = if (!match.vsBot && !match.online) Phase.CURTAIN_TO_TURN else Phase.PLAYING
            val nextMatch = match.copy(
                phase = nextPhase,
                turnIdx = nextTurn,
                shotsBy = nextShotsBy,
                lastShot = record,
                moveCount = match.moveCount + 1,
                streak = 0,
                lastNote = "$coord MISS · ${match.players[nextTurn]}'S TURN",
            )
            return ShotResult(nextMatch, ShotOutcome.MISS, x, y, null, null)
        }

        val sunkNow = hitShip.isSunk(nextMyShots, size)
        val wonNow = sunkNow && oppFleet.allSunk(nextMyShots, size)
        val outcome = when {
            wonNow -> ShotOutcome.WIN
            sunkNow -> ShotOutcome.SUNK
            else -> ShotOutcome.HIT
        }
        val record = ShotRecord(
            shooterIdx = shooterIdx,
            x = x,
            y = y,
            outcome = outcome,
            sunkCode = if (sunkNow) hitShip.code else "",
            sunkName = if (sunkNow) hitShip.name else "",
        )
        val nextStreak = match.streak + 1
        val note = when (outcome) {
            ShotOutcome.WIN -> "${match.players[shooterIdx]} SUNK THE FLEET!"
            ShotOutcome.SUNK -> "$coord SUNK ${hitShip.name}! FIRE AGAIN"
            ShotOutcome.HIT -> if (nextStreak >= 2) "$coord HIT ×$nextStreak! FIRE AGAIN" else "$coord HIT! FIRE AGAIN"
            ShotOutcome.MISS -> "$coord MISS"
        }
        val nextMatch = match.copy(
            phase = if (wonNow) Phase.DONE else Phase.PLAYING,
            turnIdx = shooterIdx,
            shotsBy = nextShotsBy,
            lastShot = record,
            winnerIdx = if (wonNow) shooterIdx else null,
            moveCount = match.moveCount + 1,
            streak = nextStreak,
            lastNote = note,
        )
        return ShotResult(
            match = nextMatch,
            outcome = outcome,
            x = x,
            y = y,
            sunkShip = if (sunkNow) hitShip else null,
            winnerIdx = if (wonNow) shooterIdx else null,
        )
    }

    /**
     * Fair probability-density Hunt-and-Target Bot AI.
     * NEVER peeks at un-shot cells of the opponent fleet — it inspects only its own fired shots
     * and the public fact of which shots were hits / which ships have been completely sunk.
     */
    fun pickBotShot(match: Match, botIdx: Int = 1, rng: Random = Random.Default): Pair<Int, Int>? {
        if (match.phase != Phase.PLAYING || match.winnerIdx != null) return null
        val size = match.mode.size
        val shots = match.shotsBy[botIdx]
        val oppFleet = match.fleets[match.opponentOf(botIdx)]

        val available = ArrayList<Pair<Int, Int>>(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                if ((y * size + x) !in shots) available.add(x to y)
            }
        }
        if (available.isEmpty()) return null

        // Derive strictly public radar information from shots already fired
        val sunkCells = HashSet<Int>()
        val activeHits = HashSet<Int>()
        val misses = HashSet<Int>()
        for (idx in shots) {
            val (sx, sy) = match.coordOf(idx)
            val ship = oppFleet.shipAt(sx, sy)
            when {
                ship == null -> misses.add(idx)
                ship.isSunk(shots, size) -> sunkCells.add(idx)
                else -> activeHits.add(idx)
            }
        }

        val sunkCodes = oppFleet.sunkShips(shots, size).map { it.code }.toSet()
        val remainingSpecs = match.mode.fleet.filter { it.code !in sunkCodes }
        val targetLengths = if (remainingSpecs.isNotEmpty()) remainingSpecs.map { it.length } else listOf(2)

        // Blocked cells for placement simulation = known misses + already-sunk ship cells
        val blocked = HashSet<Int>(misses.size + sunkCells.size)
        blocked.addAll(misses)
        blocked.addAll(sunkCells)

        val scores = IntArray(size * size)

        if (activeHits.isNotEmpty()) {
            // TARGET MODE: score every valid placement of remaining ships that covers >=1 active hit
            for (specLen in targetLengths) {
                for (y in 0 until size) {
                    for (x in 0..size - specLen) {
                        var valid = true
                        var hitsCovered = 0
                        for (i in 0 until specLen) {
                            val idx = y * size + (x + i)
                            if (idx in blocked) {
                                valid = false
                                break
                            }
                            if (idx in activeHits) hitsCovered++
                        }
                        if (valid && hitsCovered > 0) {
                            val weight = hitsCovered * hitsCovered * 25
                            for (i in 0 until specLen) {
                                val idx = y * size + (x + i)
                                if (idx !in shots) scores[idx] += weight
                            }
                        }
                    }
                }
                for (x in 0 until size) {
                    for (y in 0..size - specLen) {
                        var valid = true
                        var hitsCovered = 0
                        for (i in 0 until specLen) {
                            val idx = (y + i) * size + x
                            if (idx in blocked) {
                                valid = false
                                break
                            }
                            if (idx in activeHits) hitsCovered++
                        }
                        if (valid && hitsCovered > 0) {
                            val weight = hitsCovered * hitsCovered * 25
                            for (i in 0 until specLen) {
                                val idx = (y + i) * size + x
                                if (idx !in shots) scores[idx] += weight
                            }
                        }
                    }
                }
            }
            // Extra adjacency boost for orthogonal neighbors of active hits
            for (hIdx in activeHits) {
                val hx = hIdx % size
                val hy = hIdx / size
                val dirs = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
                for ((dx, dy) in dirs) {
                    val nx = hx + dx
                    val ny = hy + dy
                    if (nx in 0 until size && ny in 0 until size) {
                        val ni = ny * size + nx
                        if (ni !in shots) {
                            scores[ni] += 40
                            // Line continuation bonus when opposite side is also an active hit
                            val ox = hx - dx
                            val oy = hy - dy
                            if (ox in 0 until size && oy in 0 until size && (oy * size + ox) in activeHits) {
                                scores[ni] += 120
                            }
                        }
                    }
                }
            }
        } else {
            // HUNT MODE: probability density over remaining ship lengths + checkerboard parity bonus
            val minLen = max(2, targetLengths.minOrNull() ?: 2)
            for (specLen in targetLengths) {
                for (y in 0 until size) {
                    for (x in 0..size - specLen) {
                        var valid = true
                        for (i in 0 until specLen) {
                            if ((y * size + x + i) in blocked) {
                                valid = false
                                break
                            }
                        }
                        if (valid) {
                            for (i in 0 until specLen) {
                                val idx = y * size + x + i
                                if (idx !in shots) scores[idx] += 1
                            }
                        }
                    }
                }
                for (x in 0 until size) {
                    for (y in 0..size - specLen) {
                        var valid = true
                        for (i in 0 until specLen) {
                            if (((y + i) * size + x) in blocked) {
                                valid = false
                                break
                            }
                        }
                        if (valid) {
                            for (i in 0 until specLen) {
                                val idx = (y + i) * size + x
                                if (idx !in shots) scores[idx] += 1
                            }
                        }
                    }
                }
            }
            // Subtle parity tie-break to sweep efficiently
            for ((x, y) in available) {
                if ((x + y) % minLen == 0) {
                    scores[y * size + x] += 1
                }
            }
        }

        val bestScore = available.maxOf { (x, y) -> scores[y * size + x] }
        val tied = available.filter { (x, y) -> scores[y * size + x] == bestScore }
        return tied[rng.nextInt(tied.size)]
    }

    // ───────── Compact Firestore Serialization ─────────

    /** Format: `"CV:0,0,H;BS:2,3,V"` */
    fun encodeFleet(fleet: Fleet): String =
        fleet.ships.joinToString(";") { s ->
            "${s.code}:${s.x},${s.y},${if (s.horizontal) "H" else "V"}"
        }

    fun decodeFleet(raw: String, mode: Mode): Fleet {
        if (raw.isBlank()) return Fleet()
        val specs = mode.fleet.associateBy { it.code }
        val out = ArrayList<PlacedShip>(mode.fleet.size)
        for (tok in raw.split(';')) {
            val parts = tok.split(':')
            if (parts.size != 2) continue
            val spec = specs[parts[0].trim()] ?: continue
            val coords = parts[1].split(',')
            if (coords.size != 3) continue
            val x = coords[0].toIntOrNull() ?: continue
            val y = coords[1].toIntOrNull() ?: continue
            val horiz = coords[2].trim().equals("H", ignoreCase = true)
            if (canPlaceShip(mode, out, spec, x, y, horiz)) {
                out.add(PlacedShip(spec.code, spec.name, spec.length, x, y, horiz))
            }
        }
        return Fleet(out)
    }

    /** Format: `"0,5,12,44"` */
    fun encodeShots(shots: Set<Int>): String =
        shots.sorted().joinToString(",")

    fun decodeShots(raw: String, mode: Mode): Set<Int> {
        if (raw.isBlank()) return emptySet()
        val maxIdx = mode.size * mode.size
        return raw.split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 0 until maxIdx }
            .toSet()
    }

    fun encodeLastShot(shot: ShotRecord?): String {
        if (shot == null) return ""
        return "${shot.shooterIdx},${shot.x},${shot.y},${shot.outcome.name},${shot.sunkCode},${shot.sunkName}"
    }

    fun decodeLastShot(raw: String): ShotRecord? {
        if (raw.isBlank()) return null
        val p = raw.split(',', limit = 6)
        if (p.size < 4) return null
        val shooter = p[0].toIntOrNull() ?: return null
        val x = p[1].toIntOrNull() ?: return null
        val y = p[2].toIntOrNull() ?: return null
        val outcome = runCatching { ShotOutcome.valueOf(p[3]) }.getOrNull() ?: return null
        return ShotRecord(
            shooterIdx = shooter,
            x = x,
            y = y,
            outcome = outcome,
            sunkCode = p.getOrElse(4) { "" },
            sunkName = p.getOrElse(5) { "" },
        )
    }

    fun toDoc(
        host: String,
        match: Match,
        status: String = if (match.winnerIdx != null) "done" else "open",
        nowMs: Long = System.currentTimeMillis(),
    ): Map<String, Any> = mapOf(
        "host" to host,
        "status" to status,
        "mode" to match.mode.name,
        "players" to match.players,
        "phase" to match.phase.name,
        "turnIdx" to match.turnIdx,
        "p0Ships" to encodeFleet(match.fleets[0]),
        "p1Ships" to encodeFleet(match.fleets[1]),
        "p0Ready" to match.fleets[0].isComplete(match.mode),
        "p1Ready" to match.fleets[1].isComplete(match.mode),
        "shots0" to encodeShots(match.shotsBy[0]),
        "shots1" to encodeShots(match.shotsBy[1]),
        "lastShot" to encodeLastShot(match.lastShot),
        "winnerIdx" to (match.winnerIdx ?: -1),
        "moveCount" to match.moveCount,
        "streak" to match.streak,
        "lastNote" to match.lastNote,
        "at" to nowMs,
    )

    fun fromDoc(d: Map<String, Any?>): Match? {
        val players = (d["players"] as? List<*>)?.mapNotNull { it?.toString() } ?: return null
        if (players.size < 2) return null
        val mode = runCatching { Mode.valueOf(d["mode"]?.toString() ?: "") }.getOrDefault(Mode.CLASSIC)
        val p0 = decodeFleet(d["p0Ships"]?.toString().orEmpty(), mode)
        val p1 = decodeFleet(d["p1Ships"]?.toString().orEmpty(), mode)
        val s0 = decodeShots(d["shots0"]?.toString().orEmpty(), mode)
        val s1 = decodeShots(d["shots1"]?.toString().orEmpty(), mode)
        val phaseRaw = runCatching { Phase.valueOf(d["phase"]?.toString() ?: "") }.getOrDefault(Phase.SETUP_P0)
        val wRaw = (d["winnerIdx"] as? Number)?.toInt() ?: -1
        return Match(
            mode = mode,
            players = players.take(2),
            phase = phaseRaw,
            turnIdx = ((d["turnIdx"] as? Number)?.toInt() ?: 0).coerceIn(0, 1),
            fleets = listOf(p0, p1),
            shotsBy = listOf(s0, s1),
            lastShot = decodeLastShot(d["lastShot"]?.toString().orEmpty()),
            winnerIdx = if (wRaw in 0..1) wRaw else null,
            moveCount = (d["moveCount"] as? Number)?.toInt() ?: 0,
            streak = (d["streak"] as? Number)?.toInt() ?: 0,
            vsBot = false,
            online = true,
            lastNote = d["lastNote"]?.toString().orEmpty(),
        )
    }
}
