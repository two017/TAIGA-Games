package app.taiga.games

/**
 * Pure-Kotlin Firestore model and deterministic shot-replay serialization for Pool 3D async matches.
 * Zero Android/Firebase imports so round-trip serialization and cross-device determinism are unit-tested.
 */
data class Pool3DShotRecord(
    val by: String,
    val shotNumber: Int,
    val aimYaw: Double,
    val elevationDeg: Double,
    val tipX: Double,
    val tipY: Double,
    val power: Double,
    val preBalls: List<Pool3D.Ball>,
    val isBreak: Boolean = false,
) {
    fun toShotInput(): Pool3D.ShotInput = Pool3D.ShotInput(
        aimYaw = aimYaw,
        elevationDeg = elevationDeg,
        tipX = tipX,
        tipY = tipY,
        power = power,
        isBreak = isBreak,
    )
}

data class Pool3DOnlineGame(
    val id: String,
    val match: Pool3DRules.MatchState,
    val balls: List<Pool3D.Ball>,
    val lastShot: Pool3DShotRecord? = null,
    val updatedAt: Long = 0L,
    val status: String = "play",
    val seen: Map<String, Long> = emptyMap(),
) {
    /**
     * Pool is played in sync — close rooms once finished or once everyone has left
     * and nobody sends a heartbeat (90s idle on shot #0, 2m idle mid-match).
     */
    fun isRoomAlive(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (status == "closed" || status == "done") return false
        if (match.winner != null) return false
        val lastSeen = seen.values.maxOrNull() ?: updatedAt
        if (lastSeen <= 0L) return false
        val ttl = if (match.shotCount == 0) 90_000L else 120_000L
        return nowMs - lastSeen < ttl
    }
}

fun newOnlinePool3DGame(
    mode: Pool3DRules.GameMode,
    players: List<String>,
    nowMs: Long = System.currentTimeMillis(),
    useLag: Boolean = false,
): Pool3DOnlineGame {
    val m = Pool3DRules.startMatch(mode, players, starter = (0..7).random(), useLag = useLag)
    val host = players.firstOrNull()
    return Pool3DOnlineGame(
        id = "p3d_$nowMs",
        match = m,
        balls = Pool3DRules.startingBallsFor(m, nowMs),
        lastShot = null,
        updatedAt = nowMs,
        status = "play",
        seen = if (host != null) mapOf(host to nowMs) else emptyMap(),
    )
}

fun applyOnlineShot(
    game: Pool3DOnlineGame,
    shooter: String,
    preBalls: List<Pool3D.Ball>,
    shot: Pool3D.ShotInput,
    result: Pool3D.ShotResult,
    nextMatch: Pool3DRules.MatchState,
    nextBalls: List<Pool3D.Ball>,
    nowMs: Long = System.currentTimeMillis(),
): Pool3DOnlineGame = game.copy(
    match = nextMatch,
    balls = nextBalls,
    lastShot = Pool3DShotRecord(
        by = shooter,
        shotNumber = nextMatch.shotCount,
        aimYaw = shot.aimYaw,
        elevationDeg = shot.elevationDeg,
        tipX = shot.tipX,
        tipY = shot.tipY,
        power = shot.power,
        preBalls = preBalls,
        isBreak = shot.isBreak,
    ),
    updatedAt = nowMs,
    status = if (nextMatch.winner != null) "done" else "play",
    seen = game.seen + (shooter to nowMs),
)

private fun ballToMap(b: Pool3D.Ball): Map<String, Any> = mapOf(
    "id" to b.id,
    "x" to b.x,
    "y" to b.y,
    "z" to b.z,
    "qx" to b.qx,
    "qy" to b.qy,
    "qz" to b.qz,
    "qw" to b.qw,
    "st" to b.status.name,
)

private fun ballFromMap(raw: Any?, defaultZ: Double = Pool3D.BALL_R): Pool3D.Ball? {
    val m = raw as? Map<*, *> ?: return null
    val id = (m["id"] as? Number)?.toInt() ?: return null
    val x = (m["x"] as? Number)?.toDouble() ?: return null
    val y = (m["y"] as? Number)?.toDouble() ?: return null
    val z = (m["z"] as? Number)?.toDouble() ?: defaultZ
    val qx = (m["qx"] as? Number)?.toDouble() ?: 0.0
    val qy = (m["qy"] as? Number)?.toDouble() ?: 0.0
    val qz = (m["qz"] as? Number)?.toDouble() ?: 0.0
    val qw = (m["qw"] as? Number)?.toDouble() ?: 1.0
    val stName = m["st"]?.toString() ?: Pool3D.BallStatus.ON_TABLE.name
    val status = runCatching { Pool3D.BallStatus.valueOf(stName) }.getOrDefault(Pool3D.BallStatus.ON_TABLE)
    return Pool3D.Ball(id = id, x = x, y = y, z = z, qx = qx, qy = qy, qz = qz, qw = qw, status = status)
}

fun pool3dOnlineToMap(g: Pool3DOnlineGame): Map<String, Any> {
    val m = linkedMapOf<String, Any>(
        "docType" to "match",
        "mode" to g.match.mode.name,
        "players" to g.match.players,
        "turnIdx" to g.match.turnIdx,
        "groups" to g.match.groups.mapValues { it.value.name },
        "assignedBalls" to g.match.assignedBalls,
        // Firestore forbids nested arrays — wrap each unassigned group in a map!
        "unassignedGroups" to g.match.unassignedGroups.map { mapOf("b" to it) },
        "discardedBalls" to g.match.discardedBalls,
        "pendingGroupPicker" to (g.match.pendingGroupPicker ?: ""),
        "pendingBreakChoiceFor" to (g.match.pendingBreakChoiceFor ?: ""),
        "lastBreaker" to (g.match.lastBreaker ?: ""),
        "scores" to g.match.scores,
        "lives" to g.match.lives,
        "snookerNeedColor" to g.match.snookerNeedColor,
        "foulStreak" to g.match.foulStreak,
        "isBreak" to g.match.isBreak,
        "ballInHand" to g.match.ballInHand,
        "kitchenOnly" to g.match.kitchenOnly,
        "isLag" to g.match.isLag,
        "lagPlayers" to g.match.lagPlayers,
        "lagIdx" to g.match.lagIdx,
        "lagResults" to g.match.lagResults,
        "lagLabels" to g.match.lagLabels,
        "winner" to (g.match.winner ?: ""),
        "lastCall" to g.match.lastCall,
        "lastFoul" to g.match.lastFoul,
        "shotCount" to g.match.shotCount,
        "updatedAt" to g.updatedAt,
        "status" to if (g.match.winner != null) "done" else g.status,
        "seen" to g.seen,
        "balls" to g.balls.map { ballToMap(it) },
    )
    g.lastShot?.let { s ->
        m["lastShot"] = mapOf(
            "by" to s.by,
            "shotNumber" to s.shotNumber,
            "aimYaw" to s.aimYaw,
            "elevationDeg" to s.elevationDeg,
            "tipX" to s.tipX,
            "tipY" to s.tipY,
            "power" to s.power,
            "isBreak" to s.isBreak,
            "preBalls" to s.preBalls.map { ballToMap(it) },
        )
    }
    return m
}

private fun intMapFrom(raw: Any?): Map<String, Int> {
    val src = raw as? Map<*, *> ?: return emptyMap()
    return src.entries.mapNotNull { (k, v) ->
        val key = k?.toString() ?: return@mapNotNull null
        val n = (v as? Number)?.toInt() ?: return@mapNotNull null
        key to n
    }.toMap()
}

private fun doubleMapFrom(raw: Any?): Map<String, Double> {
    val src = raw as? Map<*, *> ?: return emptyMap()
    return src.entries.mapNotNull { (k, v) ->
        val key = k?.toString() ?: return@mapNotNull null
        val n = (v as? Number)?.toDouble() ?: return@mapNotNull null
        key to n
    }.toMap()
}

private fun stringMapFrom(raw: Any?): Map<String, String> {
    val src = raw as? Map<*, *> ?: return emptyMap()
    return src.entries.mapNotNull { (k, v) ->
        val key = k?.toString() ?: return@mapNotNull null
        val s = v?.toString() ?: return@mapNotNull null
        key to s
    }.toMap()
}

fun pool3dOnlineFrom(id: String, d: Map<String, Any?>): Pool3DOnlineGame? {
    if (d["docType"]?.toString() == "tourney") return null
    val modeName = d["mode"]?.toString() ?: Pool3DRules.GameMode.EIGHT_BALL.name
    val mode = runCatching { Pool3DRules.GameMode.valueOf(modeName) }.getOrDefault(Pool3DRules.GameMode.EIGHT_BALL)
    val defaultZ = Pool3DRules.ballRadiusFor(mode)
    val players = (d["players"] as? List<*>)?.map { it.toString() }?.filter { it in EXTENDED_PLAYERS }.orEmpty()
    if (players.size < 2) return null

    val rawGroups = (d["groups"] as? Map<*, *>).orEmpty()
    val groups = players.associateWith { p ->
        val gName = rawGroups[p]?.toString() ?: Pool3DRules.Group.OPEN.name
        runCatching { Pool3DRules.Group.valueOf(gName) }.getOrDefault(Pool3DRules.Group.OPEN)
    }

    val rawAssigned = (d["assignedBalls"] as? Map<*, *>).orEmpty()
    val assignedBalls = rawAssigned.entries.mapNotNull { (k, v) ->
        val key = k?.toString() ?: return@mapNotNull null
        val list = (v as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }.orEmpty()
        if (list.isEmpty()) null else key to list
    }.toMap()
    val unassignedGroups = (d["unassignedGroups"] as? List<*>)?.mapNotNull { raw ->
        val list = when (raw) {
            is Map<*, *> -> (raw["b"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }
            is List<*> -> raw.mapNotNull { (it as? Number)?.toInt() }
            else -> null
        }
        list?.takeIf { it.isNotEmpty() }
    }.orEmpty()
    val discardedBalls = (d["discardedBalls"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }.orEmpty()
    val pendingGroupPicker = d["pendingGroupPicker"]?.toString()?.takeIf { it.isNotBlank() }
    val pendingBreakChoiceFor = d["pendingBreakChoiceFor"]?.toString()?.takeIf { it.isNotBlank() }
    val lastBreaker = d["lastBreaker"]?.toString()?.takeIf { it.isNotBlank() }

    val scores = intMapFrom(d["scores"]).let { if (it.isEmpty()) players.associateWith { 0 } else it }
    val lives = intMapFrom(d["lives"]).let {
        if (it.isEmpty() && mode == Pool3DRules.GameMode.KILLER) players.associateWith { 3 } else it
    }
    val foulStreak = intMapFrom(d["foulStreak"])
    val snookerNeedColor = d["snookerNeedColor"] as? Boolean ?: false

    val isLag = d["isLag"] as? Boolean ?: false
    val lagPlayers = (d["lagPlayers"] as? List<*>)?.map { it.toString() }?.filter { it in EXTENDED_PLAYERS }.orEmpty()
    val lagIdx = ((d["lagIdx"] as? Number)?.toInt() ?: 0).coerceAtLeast(0)
    val lagResults = doubleMapFrom(d["lagResults"])
    val lagLabels = stringMapFrom(d["lagLabels"])

    val balls = (d["balls"] as? List<*>)?.mapNotNull { ballFromMap(it, defaultZ) }.orEmpty()
        .ifEmpty { Pool3DRules.startingBallsFor(Pool3DRules.startMatch(mode, players)) }

    val lastShot = (d["lastShot"] as? Map<*, *>)?.let { sm ->
        val pre = (sm["preBalls"] as? List<*>)?.mapNotNull { ballFromMap(it, defaultZ) }.orEmpty()
        if (pre.isEmpty()) return@let null
        Pool3DShotRecord(
            by = sm["by"]?.toString() ?: "",
            shotNumber = (sm["shotNumber"] as? Number)?.toInt() ?: 0,
            aimYaw = (sm["aimYaw"] as? Number)?.toDouble() ?: 0.0,
            elevationDeg = (sm["elevationDeg"] as? Number)?.toDouble() ?: 0.0,
            tipX = (sm["tipX"] as? Number)?.toDouble() ?: 0.0,
            tipY = (sm["tipY"] as? Number)?.toDouble() ?: 0.0,
            power = (sm["power"] as? Number)?.toDouble() ?: 0.5,
            preBalls = pre,
            isBreak = sm["isBreak"] as? Boolean ?: false,
        )
    }

    val winner = d["winner"]?.toString()?.takeIf { it.isNotBlank() }
    val match = Pool3DRules.MatchState(
        mode = mode,
        players = players,
        turnIdx = ((d["turnIdx"] as? Number)?.toInt() ?: 0).coerceIn(0, players.lastIndex),
        groups = groups,
        assignedBalls = assignedBalls,
        unassignedGroups = unassignedGroups,
        discardedBalls = discardedBalls,
        pendingGroupPicker = pendingGroupPicker,
        pendingBreakChoiceFor = pendingBreakChoiceFor,
        lastBreaker = lastBreaker,
        scores = scores,
        lives = lives,
        snookerNeedColor = snookerNeedColor,
        isBreak = d["isBreak"] as? Boolean ?: false,
        ballInHand = d["ballInHand"] as? Boolean ?: false,
        kitchenOnly = d["kitchenOnly"] as? Boolean ?: false,
        foulStreak = foulStreak,
        winner = winner,
        lastCall = d["lastCall"]?.toString() ?: "",
        lastFoul = d["lastFoul"] as? Boolean ?: false,
        shotCount = (d["shotCount"] as? Number)?.toInt() ?: 0,
        isLag = isLag,
        lagPlayers = lagPlayers,
        lagIdx = lagIdx,
        lagResults = lagResults,
        lagLabels = lagLabels,
    )
    val status = d["status"]?.toString()?.takeIf { it.isNotBlank() } ?: if (winner != null) "done" else "play"
    val seen = (d["seen"] as? Map<*, *>).orEmpty().entries.mapNotNull { (k, v) ->
        val key = k?.toString() ?: return@mapNotNull null
        val ts = (v as? Number)?.toLong() ?: return@mapNotNull null
        key to ts
    }.toMap()
    return Pool3DOnlineGame(
        id = id,
        match = match,
        balls = balls,
        lastShot = lastShot,
        updatedAt = (d["updatedAt"] as? Number)?.toLong() ?: 0L,
        status = status,
        seen = seen,
    )
}

// ───────── Online 2P-variant Tournament Bracket (stored in pool3d with docType="tourney") ─────────

data class Pool3DTourneyFixture(
    val key: String,
    val a: String,
    val b: String,
    val matchId: String = "",
    val winner: String = "",
)

data class Pool3DTourney(
    val id: String,
    val mode: Pool3DRules.GameMode,
    val players: List<String>,
    val fixtures: List<Pool3DTourneyFixture>,
    val champion: String = "",
    val updatedAt: Long = 0L,
)

fun newPool3DTourney(
    mode: Pool3DRules.GameMode,
    players: List<String>,
    nowMs: Long = System.currentTimeMillis(),
): Pool3DTourney {
    val clean = players.distinct().take(5)
    val fixtures = mutableListOf<Pool3DTourneyFixture>()
    var idx = 1
    for (i in clean.indices) {
        for (j in i + 1 until clean.size) {
            fixtures.add(Pool3DTourneyFixture(key = "R${idx++}", a = clean[i], b = clean[j]))
        }
    }
    return Pool3DTourney(
        id = "p3t_$nowMs",
        mode = mode,
        players = clean,
        fixtures = fixtures,
        updatedAt = nowMs,
    )
}

fun pool3dTourneyStandings(t: Pool3DTourney): List<Pair<String, Int>> {
    val wins = t.players.associateWith { 0 }.toMutableMap()
    t.fixtures.forEach { f ->
        if (f.winner.isNotBlank()) wins[f.winner] = (wins[f.winner] ?: 0) + 1
    }
    return t.players.map { it to (wins[it] ?: 0) }.sortedByDescending { it.second }
}

fun pool3dTourneySyncResult(t: Pool3DTourney, matchId: String, winner: String, nowMs: Long = System.currentTimeMillis()): Pool3DTourney {
    val nextFx = t.fixtures.map { f ->
        if (f.matchId == matchId && f.winner.isBlank() && winner.isNotBlank()) f.copy(winner = winner) else f
    }.toMutableList()
    val groupDone = nextFx.filter { it.key.startsWith("R") }.all { it.winner.isNotBlank() }
    var champ = t.champion
    val finalFx = nextFx.firstOrNull { it.key == "F" }
    if (finalFx != null && finalFx.winner.isNotBlank()) {
        champ = finalFx.winner
    } else if (groupDone && finalFx == null) {
        val ranked = pool3dTourneyStandings(t.copy(fixtures = nextFx))
        if (ranked.size >= 2) {
            nextFx.add(Pool3DTourneyFixture(key = "F", a = ranked[0].first, b = ranked[1].first))
        } else if (ranked.size == 1) {
            champ = ranked[0].first
        }
    }
    return t.copy(fixtures = nextFx, champion = champ, updatedAt = nowMs)
}

fun pool3dTourneyToMap(t: Pool3DTourney): Map<String, Any> = mapOf(
    "docType" to "tourney",
    "mode" to t.mode.name,
    "players" to t.players,
    "champion" to t.champion,
    "updatedAt" to t.updatedAt,
    "fixtures" to t.fixtures.map { f ->
        mapOf("key" to f.key, "a" to f.a, "b" to f.b, "matchId" to f.matchId, "winner" to f.winner)
    },
)

fun pool3dTourneyFrom(id: String, d: Map<String, Any?>): Pool3DTourney? {
    if (d["docType"]?.toString() != "tourney") return null
    val modeName = d["mode"]?.toString() ?: Pool3DRules.GameMode.EIGHT_BALL.name
    val mode = runCatching { Pool3DRules.GameMode.valueOf(modeName) }.getOrDefault(Pool3DRules.GameMode.EIGHT_BALL)
    val players = (d["players"] as? List<*>)?.map { it.toString() }?.filter { it in EXTENDED_PLAYERS }.orEmpty()
    if (players.size < 2) return null
    val fixtures = (d["fixtures"] as? List<*>)?.mapNotNull { raw ->
        val m = raw as? Map<*, *> ?: return@mapNotNull null
        Pool3DTourneyFixture(
            key = m["key"]?.toString() ?: return@mapNotNull null,
            a = m["a"]?.toString() ?: return@mapNotNull null,
            b = m["b"]?.toString() ?: return@mapNotNull null,
            matchId = m["matchId"]?.toString() ?: "",
            winner = m["winner"]?.toString() ?: "",
        )
    }.orEmpty()
    return Pool3DTourney(
        id = id,
        mode = mode,
        players = players,
        fixtures = fixtures,
        champion = d["champion"]?.toString() ?: "",
        updatedAt = (d["updatedAt"] as? Number)?.toLong() ?: 0L,
    )
}
