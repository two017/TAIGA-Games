package app.taiga.games

/**
 * Firestore persistence & room sync for Carrom 3D (`carrom/{id}`).
 * Stores compact disc coordinates + the latest ShotInput so every phone deterministically
 * replays the exact 60 fps physics stroke in sync.
 */
object CarromOnline {
    data class OnlineRoom(
        val id: String,
        val host: String,
        val status: String,
        val updatedAt: Long,
        val match: CarromEngine.Match,
        val lastShot: CarromEngine.ShotInput?,
        val presence: Map<String, Long>,
    )

    private const val STALE_LOBBY_MS = 90_000L
    private const val STALE_MATCH_MS = 2 * 60_000L

    fun isRoomAlive(r: OnlineRoom, now: Long = System.currentTimeMillis()): Boolean {
        if (r.status == "closed") return false
        if (r.match.winnerTeam != null) return (now - r.updatedAt) < 10 * 60_000L
        val lastSeen = r.presence.values.maxOrNull() ?: r.updatedAt
        val ttl = if (r.match.shotCount == 0) STALE_LOBBY_MS else STALE_MATCH_MS
        return (now - maxOf(lastSeen, r.updatedAt)) < ttl
    }

    private fun discToMap(d: CarromEngine.Disc): Map<String, Any> = mapOf(
        "id" to d.id,
        "c" to d.color.name,
        "x" to d.x.toDouble(),
        "y" to d.y.toDouble(),
        "p" to d.pocketed,
    )

    private fun discFromMap(m: Map<*, *>): CarromEngine.Disc? {
        val id = (m["id"] as? Number)?.toInt() ?: return null
        val color = runCatching { CarromEngine.DiscColor.valueOf(m["c"]?.toString() ?: "") }.getOrNull() ?: return null
        val x = (m["x"] as? Number)?.toFloat() ?: 0f
        val y = (m["y"] as? Number)?.toFloat() ?: 0f
        val p = m["p"] == true
        return CarromEngine.Disc(id = id, color = color, x = x, y = y, pocketed = p, dropProgress = if (p) 1f else 0f)
    }

    fun toDoc(
        host: String,
        match: CarromEngine.Match,
        lastShot: CarromEngine.ShotInput? = null,
        status: String = if (match.winnerTeam != null) "done" else "open",
        presence: Map<String, Long> = mapOf(host to System.currentTimeMillis()),
    ): Map<String, Any> {
        val map = mutableMapOf<String, Any>(
            "host" to host,
            "status" to status,
            "mode" to match.mode.name,
            "players" to match.players,
            "turnIdx" to match.turnIdx,
            "queenStatus" to match.queenStatus.name,
            "queenTeam" to match.queenTeam,
            "scores" to match.scores,
            "fouls" to match.fouls,
            "strikerPos" to match.strikerPos.toDouble(),
            "shotCount" to match.shotCount,
            "lastNote" to match.lastNote,
            "lastEvents" to match.lastEvents,
            "discs" to match.discs.map(::discToMap),
            "presence" to presence,
            "at" to System.currentTimeMillis(),
        )
        if (match.winnerTeam != null) map["winnerTeam"] = match.winnerTeam
        if (lastShot != null) {
            map["lastShot"] = mapOf(
                "seat" to lastShot.seat,
                "pos" to lastShot.strikerPos.toDouble(),
                "yaw" to lastShot.yawRad.toDouble(),
                "power" to lastShot.power.toDouble(),
            )
        }
        return map
    }

    fun fromDoc(id: String, d: Map<String, Any?>): OnlineRoom? {
        val players = (d["players"] as? List<*>)?.mapNotNull { it?.toString() } ?: return null
        if (players.size < 2) return null
        val mode = runCatching { CarromEngine.Mode.valueOf(d["mode"]?.toString() ?: "") }.getOrDefault(CarromEngine.Mode.TWO_PLAYER)
        val qStatus = runCatching { CarromEngine.QueenStatus.valueOf(d["queenStatus"]?.toString() ?: "") }.getOrDefault(CarromEngine.QueenStatus.ON_BOARD)
        val discsRaw = (d["discs"] as? List<*>)?.mapNotNull { (it as? Map<*, *>)?.let(::discFromMap) } ?: CarromEngine.initialDiscs()
        val scores = (d["scores"] as? List<*>)?.map { (it as? Number)?.toInt() ?: 0 }?.takeIf { it.size == 2 } ?: listOf(0, 0)
        val fouls = (d["fouls"] as? List<*>)?.map { (it as? Number)?.toInt() ?: 0 }?.takeIf { it.size == 2 } ?: listOf(0, 0)
        val shotMap = d["lastShot"] as? Map<*, *>
        val lastShot = if (shotMap != null) {
            CarromEngine.ShotInput(
                seat = (shotMap["seat"] as? Number)?.toInt() ?: 0,
                strikerPos = (shotMap["pos"] as? Number)?.toFloat() ?: 0f,
                yawRad = (shotMap["yaw"] as? Number)?.toFloat() ?: 0f,
                power = (shotMap["power"] as? Number)?.toFloat() ?: 0.5f,
            )
        } else null
        val pres = (d["presence"] as? Map<*, *>)?.mapNotNull { (k, v) ->
            val ks = k?.toString() ?: return@mapNotNull null
            val vl = (v as? Number)?.toLong() ?: return@mapNotNull null
            ks to vl
        }?.toMap() ?: emptyMap()
        val events = (d["lastEvents"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()

        val match = CarromEngine.Match(
            mode = mode,
            players = players,
            turnIdx = (d["turnIdx"] as? Number)?.toInt() ?: 0,
            discs = discsRaw,
            queenStatus = qStatus,
            queenTeam = (d["queenTeam"] as? Number)?.toInt() ?: -1,
            scores = scores,
            fouls = fouls,
            strikerPos = (d["strikerPos"] as? Number)?.toFloat() ?: 0f,
            shotCount = (d["shotCount"] as? Number)?.toInt() ?: 0,
            winnerTeam = (d["winnerTeam"] as? Number)?.toInt(),
            lastNote = d["lastNote"]?.toString() ?: "",
            lastEvents = events,
        )
        return OnlineRoom(
            id = id,
            host = d["host"]?.toString() ?: players.first(),
            status = d["status"]?.toString() ?: "open",
            updatedAt = (d["at"] as? Number)?.toLong() ?: 0L,
            match = match,
            lastShot = lastShot,
            presence = pres,
        )
    }

    fun listenRooms(onError: (String) -> Unit = {}, onChange: (List<OnlineRoom>) -> Unit): () -> Unit =
        GamesCloud.listenCollection(GamesCloud.COL_CARROM, onError) { docs ->
            val rooms = docs.mapNotNull { (id, d) -> fromDoc(id, d) }
                .filter { isRoomAlive(it) }
                .sortedByDescending { it.updatedAt }
            onChange(rooms)
        }

    fun createRoom(host: String, mode: CarromEngine.Mode, players: List<String>, onDone: (String?) -> Unit) {
        val id = "crm_${System.currentTimeMillis()}"
        val match = CarromEngine.newMatch(mode, players)
        GamesCloud.setDocument(GamesCloud.COL_CARROM, id, toDoc(host, match)) { err ->
            if (err == null) Live.notifyMatchStart(players, host, "Carrom 3D", id)
            onDone(if (err == null) id else null)
        }
    }

    fun saveShot(room: OnlineRoom, next: CarromEngine.Match, shot: CarromEngine.ShotInput) {
        val now = System.currentTimeMillis()
        val pres = room.presence.toMutableMap().apply { put(next.currentPlayer, now) }
        GamesCloud.setDocument(
            GamesCloud.COL_CARROM,
            room.id,
            toDoc(room.host, next, shot, if (next.winnerTeam != null) "done" else "open", pres),
        )
    }

    fun heartbeat(roomId: String, who: String) {
        GamesCloud.updateDocument(GamesCloud.COL_CARROM, roomId, mapOf("presence.$who" to System.currentTimeMillis()))
    }

    fun closeRoom(roomId: String) {
        GamesCloud.updateDocument(GamesCloud.COL_CARROM, roomId, mapOf("status" to "closed", "at" to System.currentTimeMillis()))
    }
}
