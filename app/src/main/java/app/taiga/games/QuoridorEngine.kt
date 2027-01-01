package app.taiga.games

import java.util.ArrayDeque

/**
 * Pure-Kotlin Quoridor engine (zero Android imports).
 *
 * - 9×9 grid; each wall blocks 2 adjacent squares (H between rows r & r+1, V between cols c & c+1).
 * - Classic OPPOSITE goal (2P/3P/4P): reach the far edge opposite your starting side.
 * - Optional CENTER goal (3P/4P): race from outer edges to reach the exact center square (4, 4).
 * - Face-to-face jumps: hop straight over an adjacent pawn, or diagonally if a wall/edge/pawn blocks behind.
 * - BFS anti-trap rule: you may NEVER place a wall that cuts off any player's path to their goal.
 */
object QuoridorEngine {
    const val SIZE = 9
    const val MAX_WALL_ANCHOR = SIZE - 2 // 0..7
    const val CENTER = 4

    enum class GoalMode(val label: String) {
        OPPOSITE("OPPOSITE"),
        CENTER("CENTER"),
    }

    enum class WallDir(val code: String) {
        H("H"),
        V("V"),
    }

    data class Cell(val r: Int, val c: Int)

    data class Wall(val r: Int, val c: Int, val dir: WallDir) {
        fun encode(): String = "${dir.code}$r$c"
    }

    enum class GoalSide { TOP, BOTTOM, LEFT, RIGHT, CENTER_CELL }

    data class Pawn(
        val id: String,
        val r: Int,
        val c: Int,
        val goal: GoalSide,
        val wallsLeft: Int,
        val isBot: Boolean = false,
    ) {
        val cell: Cell get() = Cell(r, c)
    }

    data class State(
        val goalMode: GoalMode,
        val pawns: List<Pawn>,
        val walls: List<Wall> = emptyList(),
        val turnIdx: Int = 0,
        val winner: String? = null,
        val moves: Int = 0,
        val lastNote: String = "",
    ) {
        val current: Pawn get() = pawns[turnIdx.mod(pawns.size)]
    }

    sealed interface Action {
        data class Move(val r: Int, val c: Int) : Action
        data class PlaceWall(val wall: Wall) : Action
    }

    fun decodeWall(raw: String): Wall? {
        if (raw.length != 3) return null
        val dir = when (raw[0]) {
            'H' -> WallDir.H
            'V' -> WallDir.V
            else -> return null
        }
        val r = raw[1].digitToIntOrNull() ?: return null
        val c = raw[2].digitToIntOrNull() ?: return null
        if (r !in 0..MAX_WALL_ANCHOR || c !in 0..MAX_WALL_ANCHOR) return null
        return Wall(r, c, dir)
    }

    fun wallsPerPlayer(count: Int): Int = when (count) {
        2 -> 10
        3 -> 7
        else -> 5
    }

    fun newGame(
        players: List<String>,
        goalMode: GoalMode = GoalMode.OPPOSITE,
        botIds: Set<String> = emptySet(),
    ): State {
        val clean = players.take(4).ifEmpty { listOf("ARYR", "ARYK") }
        val effectiveGoal = if (clean.size <= 2) GoalMode.OPPOSITE else goalMode
        val wpp = wallsPerPlayer(clean.size)
        val spawns = when (clean.size) {
            2 -> listOf(
                Triple(8, 4, GoalSide.TOP),
                Triple(0, 4, GoalSide.BOTTOM),
            )
            3 -> listOf(
                Triple(8, 4, if (effectiveGoal == GoalMode.CENTER) GoalSide.CENTER_CELL else GoalSide.TOP),
                Triple(4, 0, if (effectiveGoal == GoalMode.CENTER) GoalSide.CENTER_CELL else GoalSide.RIGHT),
                Triple(0, 4, if (effectiveGoal == GoalMode.CENTER) GoalSide.CENTER_CELL else GoalSide.BOTTOM),
            )
            else -> listOf(
                Triple(8, 4, if (effectiveGoal == GoalMode.CENTER) GoalSide.CENTER_CELL else GoalSide.TOP),
                Triple(4, 0, if (effectiveGoal == GoalMode.CENTER) GoalSide.CENTER_CELL else GoalSide.RIGHT),
                Triple(0, 4, if (effectiveGoal == GoalMode.CENTER) GoalSide.CENTER_CELL else GoalSide.BOTTOM),
                Triple(4, 8, if (effectiveGoal == GoalMode.CENTER) GoalSide.CENTER_CELL else GoalSide.LEFT),
            )
        }
        val pawns = clean.mapIndexed { i, id ->
            val (r, c, g) = spawns[i]
            Pawn(id = id, r = r, c = c, goal = g, wallsLeft = wpp, isBot = id in botIds)
        }
        return State(
            goalMode = effectiveGoal,
            pawns = pawns,
            turnIdx = 0,
            lastNote = "${pawns.first().id} TO MOVE",
        )
    }

    fun isGoal(p: Pawn, r: Int, c: Int): Boolean = when (p.goal) {
        GoalSide.TOP -> r == 0
        GoalSide.BOTTOM -> r == SIZE - 1
        GoalSide.LEFT -> c == 0
        GoalSide.RIGHT -> c == SIZE - 1
        GoalSide.CENTER_CELL -> r == CENTER && c == CENTER
    }

    fun isBlocked(walls: List<Wall>, r1: Int, c1: Int, r2: Int, c2: Int): Boolean {
        if (r2 !in 0 until SIZE || c2 !in 0 until SIZE) return true
        val dr = r2 - r1
        val dc = c2 - c1
        return when {
            dr == -1 && dc == 0 -> walls.any { it.dir == WallDir.H && it.r == r1 - 1 && (it.c == c1 || it.c == c1 - 1) }
            dr == 1 && dc == 0 -> walls.any { it.dir == WallDir.H && it.r == r1 && (it.c == c1 || it.c == c1 - 1) }
            dc == -1 && dr == 0 -> walls.any { it.dir == WallDir.V && it.c == c1 - 1 && (it.r == r1 || it.r == r1 - 1) }
            dc == 1 && dr == 0 -> walls.any { it.dir == WallDir.V && it.c == c1 && (it.r == r1 || it.r == r1 - 1) }
            else -> true
        }
    }

    /** Returns null if legal, or a short reason string why placing [wall] is forbidden. */
    fun wallError(state: State, wall: Wall): String? {
        if (state.winner != null) return "GAME OVER"
        if (state.current.wallsLeft <= 0) return "NO WALLS LEFT"
        if (wall.r !in 0..MAX_WALL_ANCHOR || wall.c !in 0..MAX_WALL_ANCHOR) return "OUT OF BOUNDS"
        for (w in state.walls) {
            if (w.r == wall.r && w.c == wall.c) {
                return if (w.dir == wall.dir) "OVERLAPS" else "CROSSES WALL"
            }
            if (wall.dir == WallDir.H && w.dir == WallDir.H && w.r == wall.r && kotlin.math.abs(w.c - wall.c) == 1) {
                return "OVERLAPS"
            }
            if (wall.dir == WallDir.V && w.dir == WallDir.V && w.c == wall.c && kotlin.math.abs(w.r - wall.r) == 1) {
                return "OVERLAPS"
            }
        }
        val nextWalls = state.walls + wall
        if (state.pawns.any { shortestDistance(it, nextWalls) == null }) {
            return "BLOCKS PATH"
        }
        return null
    }

    private val DIRS = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)

    fun legalMoves(state: State, pawnIdx: Int = state.turnIdx): Set<Cell> {
        if (state.winner != null) return emptySet()
        val me = state.pawns[pawnIdx.mod(state.pawns.size)]
        val occupied = state.pawns.withIndex()
            .filter { it.index != pawnIdx.mod(state.pawns.size) }
            .map { it.value.cell }
            .toSet()
        val out = linkedSetOf<Cell>()
        for ((dr, dc) in DIRS) {
            val nr = me.r + dr
            val nc = me.c + dc
            if (isBlocked(state.walls, me.r, me.c, nr, nc)) continue
            val adj = Cell(nr, nc)
            if (adj !in occupied) {
                out.add(adj)
                continue
            }
            // Adjacent pawn: try jumping straight over first.
            val jr = nr + dr
            val jc = nc + dc
            if (!isBlocked(state.walls, nr, nc, jr, jc) && Cell(jr, jc) !in occupied) {
                out.add(Cell(jr, jc))
            } else {
                // Straight jump blocked (wall, edge, or another pawn): allow orthogonal side steps off the adjacent pawn.
                val sides = if (dr != 0) listOf(0 to -1, 0 to 1) else listOf(-1 to 0, 1 to 0)
                for ((sr, sc) in sides) {
                    val dr2 = nr + sr
                    val dc2 = nc + sc
                    if (!isBlocked(state.walls, nr, nc, dr2, dc2) && Cell(dr2, dc2) !in occupied) {
                        out.add(Cell(dr2, dc2))
                    }
                }
            }
        }
        return out
    }

    /** Shortest path distance (ignoring other pawns) to [pawn]'s goal, or null if trapped. */
    fun shortestDistance(pawn: Pawn, walls: List<Wall>): Int? {
        if (isGoal(pawn, pawn.r, pawn.c)) return 0
        val seen = BooleanArray(SIZE * SIZE)
        val q = ArrayDeque<IntArray>()
        q.add(intArrayOf(pawn.r, pawn.c, 0))
        seen[pawn.r * SIZE + pawn.c] = true
        while (q.isNotEmpty()) {
            val cur = q.removeFirst()
            val r = cur[0]
            val c = cur[1]
            val d = cur[2]
            for ((dr, dc) in DIRS) {
                val nr = r + dr
                val nc = c + dc
                if (nr !in 0 until SIZE || nc !in 0 until SIZE) continue
                val key = nr * SIZE + nc
                if (seen[key] || isBlocked(walls, r, c, nr, nc)) continue
                if (isGoal(pawn, nr, nc)) return d + 1
                seen[key] = true
                q.add(intArrayOf(nr, nc, d + 1))
            }
        }
        return null
    }

    fun apply(state: State, action: Action): State? {
        if (state.winner != null) return null
        val idx = state.turnIdx.mod(state.pawns.size)
        val cur = state.pawns[idx]
        return when (action) {
            is Action.Move -> {
                if (Cell(action.r, action.c) !in legalMoves(state, idx)) return null
                val moved = cur.copy(r = action.r, c = action.c)
                val nextPawns = state.pawns.mapIndexed { i, p -> if (i == idx) moved else p }
                val won = isGoal(moved, moved.r, moved.c)
                val nextTurn = if (won) idx else (idx + 1) % state.pawns.size
                state.copy(
                    pawns = nextPawns,
                    turnIdx = nextTurn,
                    winner = if (won) moved.id else null,
                    moves = state.moves + 1,
                    lastNote = if (won) "${moved.id} WINS" else "${state.pawns[nextTurn].id} TO MOVE",
                )
            }
            is Action.PlaceWall -> {
                if (wallError(state, action.wall) != null) return null
                val updated = cur.copy(wallsLeft = cur.wallsLeft - 1)
                val nextPawns = state.pawns.mapIndexed { i, p -> if (i == idx) updated else p }
                val nextTurn = (idx + 1) % state.pawns.size
                state.copy(
                    pawns = nextPawns,
                    walls = state.walls + action.wall,
                    turnIdx = nextTurn,
                    moves = state.moves + 1,
                    lastNote = "${cur.id} WALLED • ${state.pawns[nextTurn].id} TO MOVE",
                )
            }
        }
    }

    /** Greedy BFS bot: steps along its shortest path, or drops the strongest legal wall when behind/threatened. */
    fun botAction(state: State): Action? {
        if (state.winner != null) return null
        val idx = state.turnIdx.mod(state.pawns.size)
        val me = state.pawns[idx]
        val myDist = shortestDistance(me, state.walls) ?: return null
        val opps = state.pawns.withIndex().filter { it.index != idx }.map { it.value }
        val oppDists = opps.mapNotNull { shortestDistance(it, state.walls) }
        val bestOppDist = oppDists.minOrNull() ?: 99

        val moveOptions = legalMoves(state, idx)
        val bestMove = moveOptions.minByOrNull { cell ->
            shortestDistance(me.copy(r = cell.r, c = cell.c), state.walls) ?: 999
        }
        val bestMoveDist = bestMove?.let { shortestDistance(me.copy(r = it.r, c = it.c), state.walls) } ?: 999

        // Win immediately if possible.
        if (bestMove != null && isGoal(me, bestMove.r, bestMove.c)) {
            return Action.Move(bestMove.r, bestMove.c)
        }

        // Consider placing a wall if the bot has walls and an opponent is close or ahead.
        if (me.wallsLeft > 0 && (bestOppDist <= 4 || bestOppDist <= myDist)) {
            var bestWall: Wall? = null
            var bestGain = 1
            for (r in 0..MAX_WALL_ANCHOR) {
                for (c in 0..MAX_WALL_ANCHOR) {
                    for (dir in WallDir.entries) {
                        val w = Wall(r, c, dir)
                        if (wallError(state, w) != null) continue
                        val nw = state.walls + w
                        val myNew = shortestDistance(me, nw) ?: continue
                        val closest = opps.minByOrNull { shortestDistance(it, state.walls) ?: 99 } ?: continue
                        val oppOld = shortestDistance(closest, state.walls) ?: continue
                        val oppNew = shortestDistance(closest, nw) ?: continue
                        val gain = (oppNew - oppOld) - (myNew - myDist)
                        if (gain > bestGain) {
                            bestGain = gain
                            bestWall = w
                        }
                    }
                }
            }
            if (bestWall != null && (bestMoveDist >= bestOppDist || bestGain >= 2)) {
                return Action.PlaceWall(bestWall)
            }
        }
        return bestMove?.let { Action.Move(it.r, it.c) }
    }

    // ───────── Firestore room serialization ─────────

    data class Room(
        val id: String,
        val host: String,
        val status: String,
        val updatedAt: Long,
        val seen: Map<String, Long>,
        val state: State,
    ) {
        fun isAlive(nowMs: Long = System.currentTimeMillis()): Boolean {
            if (status == "done" || status == "closed" || state.winner != null) return false
            val last = seen.values.maxOrNull() ?: updatedAt
            val ttl = if (state.moves == 0) 90_000L else 10 * 60_000L
            return nowMs - last < ttl
        }
    }

    fun toDoc(host: String, state: State, nowMs: Long = System.currentTimeMillis(), seen: Map<String, Long> = mapOf(host to nowMs)): Map<String, Any> =
        mapOf(
            "host" to host,
            "players" to state.pawns.map { it.id },
            "goalMode" to state.goalMode.name,
            "pawns" to state.pawns.map {
                mapOf(
                    "id" to it.id,
                    "r" to it.r,
                    "c" to it.c,
                    "goal" to it.goal.name,
                    "w" to it.wallsLeft,
                    "bot" to it.isBot,
                )
            },
            "walls" to state.walls.map { it.encode() },
            "turnIdx" to state.turnIdx,
            "winner" to (state.winner ?: ""),
            "moves" to state.moves,
            "lastNote" to state.lastNote,
            "status" to if (state.winner != null) "done" else "play",
            "updatedAt" to nowMs,
            "seen" to seen,
        )

    fun fromDoc(id: String, d: Map<String, Any?>): Room? {
        val host = d["host"]?.toString() ?: return null
        val goalMode = runCatching { GoalMode.valueOf(d["goalMode"]?.toString() ?: "OPPOSITE") }.getOrDefault(GoalMode.OPPOSITE)
        val rawPawns = (d["pawns"] as? List<*>) ?: return null
        val pawns = rawPawns.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val pid = m["id"]?.toString() ?: return@mapNotNull null
            val r = (m["r"] as? Number)?.toInt() ?: return@mapNotNull null
            val c = (m["c"] as? Number)?.toInt() ?: return@mapNotNull null
            val g = runCatching { GoalSide.valueOf(m["goal"]?.toString() ?: "TOP") }.getOrDefault(GoalSide.TOP)
            val w = (m["w"] as? Number)?.toInt() ?: 0
            val bot = m["bot"] as? Boolean ?: false
            Pawn(pid, r, c, g, w, bot)
        }
        if (pawns.size < 2) return null
        val walls = (d["walls"] as? List<*>)?.mapNotNull { decodeWall(it.toString()) }.orEmpty()
        val winner = d["winner"]?.toString()?.takeIf { it.isNotBlank() }
        val state = State(
            goalMode = goalMode,
            pawns = pawns,
            walls = walls,
            turnIdx = ((d["turnIdx"] as? Number)?.toInt() ?: 0).coerceIn(0, pawns.lastIndex),
            winner = winner,
            moves = (d["moves"] as? Number)?.toInt() ?: 0,
            lastNote = d["lastNote"]?.toString() ?: "",
        )
        val seen = (d["seen"] as? Map<*, *>).orEmpty().entries.mapNotNull { (k, v) ->
            val key = k?.toString() ?: return@mapNotNull null
            val ts = (v as? Number)?.toLong() ?: return@mapNotNull null
            key to ts
        }.toMap()
        return Room(
            id = id,
            host = host,
            status = d["status"]?.toString() ?: if (winner != null) "done" else "play",
            updatedAt = (d["updatedAt"] as? Number)?.toLong() ?: 0L,
            seen = seen,
            state = state,
        )
    }
}
