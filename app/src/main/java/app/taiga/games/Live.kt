package app.taiga.games

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FirebaseFirestore

/** Short-lived live state in Realtime Database: presence, challenges, reactions, and per-game live signals. */
object Live {
    private const val TAG = "TaigaLive"
    private const val URL = "https://taiga-04y17-default-rtdb.asia-southeast1.firebasedatabase.app/"

    data class PresenceEntry(val game: String, val room: String = "")
    data class Challenge(val id: String, val from: String, val game: String, val room: String, val at: Long)
    data class Reaction(val id: String, val from: String, val kind: String, val value: String, val at: Long)
    data class SoundEvent(val id: String, val from: String, val soundId: String, val at: Long)
    data class PoolCue(
        val by: String,
        val yaw: Float,
        val elev: Float,
        val tipX: Float,
        val tipY: Float,
        val power: Float,
        val pull: Float,
        val bx: Float,
        val byBall: Float,
        val ballInHand: Boolean,
        val at: Long,
    )
    data class LudoSignal(val by: String, val phase: String, val value: Int, val tokenId: String, val at: Long)
    data class DotsHover(val by: String, val isH: Boolean, val idx: Int, val at: Long)
    data class MarbleRoom(
        val host: String,
        val preset: String,
        val seed: Long,
        val status: String,
        val startAt: Long,
        val picks: Map<String, String>,
    )
    data class WordProgress(val count: Int, val done: Boolean, val won: Boolean)

    var isConnected by mutableStateOf(false)
        private set
    var statusError by mutableStateOf<String?>(null)
        private set

    private var me: String? = null
    private var game = ""
    private var room = ""
    private var sessionGen = 0
    private var allowRoomField = true
    private var connected: Pair<DatabaseReference, ValueEventListener>? = null
    private var others: Pair<DatabaseReference, ValueEventListener>? = null
    private var challengeSub: (() -> Unit)? = null

    private val db: FirebaseDatabase?
        get() = runCatching { FirebaseDatabase.getInstance(URL) }
            .onFailure { Log.w(TAG, "FirebaseDatabase.getInstance failed: ${it.message}", it) }
            .getOrNull()

    fun currentName(): String? = me

    /** `online` gets name to game title for everyone else who has the app open. */
    fun start(name: String, online: (Map<String, String>) -> Unit) {
        startDetailed(name) { map -> online(map.mapValues { it.value.game }) }
    }

    /** `online` gets name to game title + optional room id for everyone else who has the app open. */
    fun startDetailed(
        name: String,
        onChallenges: ((List<Challenge>) -> Unit)? = null,
        online: (Map<String, PresenceEntry>) -> Unit,
    ) {
        stop()
        val gen = sessionGen
        val base = db ?: run {
            statusError = "Realtime Database unavailable."
            return
        }
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: run {
            statusError = "Not signed in to Firebase Auth."
            return
        }
        me = name
        statusError = null
        allowRoomField = true
        if (name == "ANON") {
            base.getReference("members/$uid")
                .setValue(mapOf("name" to "ANON", "code" to ""))
                .addOnSuccessListener {
                    if (gen == sessionGen && me == name) listen(base, name, gen, online, onChallenges)
                }
                .addOnFailureListener { e ->
                    if (gen != sessionGen) return@addOnFailureListener
                    Log.w(TAG, "RTDB members write (ANON) failed: ${e.message}", e)
                    statusError = "RTDB ANON rejected: ${e.message ?: "publish database.rules.json"}"
                }
            return
        }
        // The invite code this phone claimed its seat with proves membership to the database rules
        FirebaseFirestore.getInstance().collection("names").document(name).get()
            .addOnSuccessListener { doc ->
                if (gen != sessionGen || me != name) return@addOnSuccessListener
                val code = doc.getString("code")
                if (code.isNullOrBlank()) {
                    statusError = "Missing invite code for $name in Firestore names/$name."
                    return@addOnSuccessListener
                }
                base.getReference("members/$uid")
                    .setValue(mapOf("name" to name, "code" to code))
                    .addOnSuccessListener {
                        if (gen == sessionGen && me == name) listen(base, name, gen, online, onChallenges)
                    }
                    .addOnFailureListener { e ->
                        if (gen != sessionGen) return@addOnFailureListener
                        Log.w(TAG, "RTDB members write failed for $name: ${e.message}", e)
                        statusError = "RTDB auth failed for $name: ${e.message ?: "check codes/$name & rules"}"
                    }
            }
            .addOnFailureListener { e ->
                if (gen != sessionGen) return@addOnFailureListener
                Log.w(TAG, "Firestore names/$name read failed: ${e.message}", e)
                statusError = "Couldn't verify $name for live presence: ${e.message ?: "unknown"}"
            }
    }

    private fun listen(
        base: FirebaseDatabase,
        name: String,
        gen: Int,
        online: (Map<String, PresenceEntry>) -> Unit,
        onChallenges: ((List<Challenge>) -> Unit)?,
    ) {
        val info = base.getReference(".info/connected")
        val onConnect = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (gen != sessionGen) return
                val up = snapshot.getValue(Boolean::class.java) == true
                isConnected = up
                if (up) publish()
            }
            override fun onCancelled(error: DatabaseError) {
                if (gen != sessionGen) return
                isConnected = false
                Log.w(TAG, ".info/connected cancelled: ${error.message}")
                statusError = "RTDB connection check failed: ${error.message}"
            }
        }
        info.addValueEventListener(onConnect)
        connected = info to onConnect

        val all = base.getReference("presence")
        val onPeople = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (gen != sessionGen) return
                if (allowRoomField && statusError?.startsWith("Presence") == true) {
                    statusError = null
                }
                online(
                    snapshot.children.mapNotNull { c ->
                        val who = c.key ?: return@mapNotNull null
                        if (who == name) null else {
                            val g = c.child("game").getValue(String::class.java) ?: ""
                            val r = c.child("room").getValue(String::class.java) ?: ""
                            who to PresenceEntry(g, r)
                        }
                    }.toMap(),
                )
            }
            override fun onCancelled(error: DatabaseError) {
                if (gen != sessionGen) return
                Log.w(TAG, "presence listener cancelled: ${error.message}")
                statusError = "Presence read failed: ${error.message}"
            }
        }
        all.addValueEventListener(onPeople)
        others = all to onPeople

        // Attach challenges only after members/$uid exists so RTDB rules don't cancel it immediately.
        challengeSub?.invoke()
        challengeSub = onChallenges?.let { cb ->
            listenChallenges(name, gen, cb)
        }
    }

    private fun publish(withRoom: Boolean = allowRoomField) {
        val name = me ?: return
        val ref = db?.getReference("presence/$name") ?: return
        val gen = sessionGen
        // Ask the server to remove this entry if the phone drops, before announcing it
        ref.onDisconnect().removeValue()
        val data = HashMap<String, Any>(3)
        data["game"] = game.take(39)
        val sendRoom = withRoom && room.isNotBlank()
        if (sendRoom) data["room"] = room.take(64)
        data["at"] = ServerValue.TIMESTAMP
        ref.setValue(data)
            .addOnSuccessListener {
                if (gen != sessionGen) return@addOnSuccessListener
                if (allowRoomField && statusError?.startsWith("Presence write") == true) {
                    statusError = null
                }
            }
            .addOnFailureListener { e ->
                if (gen != sessionGen) return@addOnFailureListener
                Log.w(TAG, "presence write failed (sendRoom=$sendRoom): ${e.message}", e)
                val isDenied = e.message?.contains("Permission denied", ignoreCase = true) == true
                if (sendRoom && isDenied) {
                    allowRoomField = false
                    statusError = "Update database.rules.json in Firebase Console (room field rejected)."
                    publish(withRoom = false)
                } else {
                    statusError = "Presence write failed: ${e.message ?: "unknown"}"
                }
            }
    }

    fun setGame(title: String, roomId: String = "", clearRoom: Boolean = true) {
        game = title
        if (roomId.isNotBlank()) {
            room = roomId
        } else if (clearRoom || title.isBlank()) {
            room = ""
        }
        if (connected != null) publish()
    }

    fun setRoom(roomId: String) {
        if (room == roomId) return
        room = roomId
        if (connected != null) publish()
    }

    /** Backgrounded apps go offline, which also frees one of the free plan's connections. */
    fun foreground(on: Boolean) {
        val base = db ?: return
        if (on) {
            base.goOnline()
            if (connected != null && isConnected) publish()
        } else {
            base.goOffline()
        }
    }

    fun stop() {
        sessionGen++
        connected?.let { (ref, l) -> ref.removeEventListener(l) }
        others?.let { (ref, l) -> ref.removeEventListener(l) }
        challengeSub?.invoke()
        if (connected != null) me?.let { db?.getReference("presence/$it")?.removeValue() }
        connected = null
        others = null
        challengeSub = null
        isConnected = false
        me = null
        room = ""
    }

    // ───────── In-app challenges ─────────

    fun sendChallenge(to: String, gameTitle: String, roomId: String = "") {
        val from = me ?: return
        val ref = db?.getReference("challenges/$to")?.push() ?: return
        ref.setValue(
            mapOf(
                "from" to from,
                "game" to gameTitle.take(40),
                "room" to roomId.take(64),
                "at" to ServerValue.TIMESTAMP,
            ),
        ).addOnFailureListener { e ->
            Log.w(TAG, "challenge write failed to $to: ${e.message}", e)
            if (statusError == null) statusError = "Challenge write failed: ${e.message ?: "unknown"}"
        }
    }

    /** Notifies every other human seat in a newly opened online match or tourney so they get an immediate JOIN banner. */
    fun notifyMatchStart(players: Collection<String>, host: String, gameTitle: String, roomId: String) {
        if (roomId.isBlank() || gameTitle.isBlank()) return
        players.distinct()
            .filter { it.isNotBlank() && it != host && !it.startsWith("BOT") }
            .forEach { seat -> sendChallenge(seat, gameTitle, roomId) }
    }

    fun clearChallenge(id: String) {
        val name = me ?: return
        db?.getReference("challenges/$name/$id")?.removeValue()
    }

    fun listenChallenges(name: String, onChange: (List<Challenge>) -> Unit): () -> Unit =
        listenChallenges(name, sessionGen, onChange)

    private fun listenChallenges(name: String, gen: Int, onChange: (List<Challenge>) -> Unit): () -> Unit {
        val ref = db?.getReference("challenges/$name") ?: return {}
        val l = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (gen != sessionGen) return
                val now = System.currentTimeMillis()
                val items = snapshot.children.mapNotNull { c ->
                    val from = c.child("from").getValue(String::class.java) ?: return@mapNotNull null
                    val g = c.child("game").getValue(String::class.java) ?: return@mapNotNull null
                    val r = c.child("room").getValue(String::class.java) ?: ""
                    val at = c.child("at").getValue(Long::class.java) ?: 0L
                    if (at > 0L && now - at > 10 * 60_000L) null
                    else Challenge(c.key ?: return@mapNotNull null, from, g, r, at)
                }.sortedByDescending { it.at }
                onChange(items)
            }
            override fun onCancelled(error: DatabaseError) {
                if (gen != sessionGen) return
                Log.w(TAG, "challenges listener cancelled: ${error.message}")
                if (statusError == null) statusError = "Challenges read failed: ${error.message}"
            }
        }
        ref.addValueEventListener(l)
        return { ref.removeEventListener(l) }
    }

    // ───────── Ephemeral reactions (emoji & hand stickers) ─────────

    fun sendReaction(roomKey: String, kind: String, value: String) {
        val from = me ?: return
        if (roomKey.isBlank()) return
        val ref = db?.getReference("reactions/$roomKey")?.push() ?: return
        ref.setValue(
            mapOf(
                "from" to from,
                "kind" to if (kind == "hand") "hand" else "emoji",
                "v" to value.take(12),
                "at" to ServerValue.TIMESTAMP,
            ),
        )
    }

    fun listenReactions(roomKey: String, sinceMs: Long, onNew: (Reaction) -> Unit): () -> Unit {
        if (roomKey.isBlank()) return {}
        val ref = db?.getReference("reactions/$roomKey") ?: return {}
        val l = object : ChildEventListener {
            override fun onChildAdded(c: DataSnapshot, prev: String?) {
                val at = c.child("at").getValue(Long::class.java) ?: 0L
                if (at > 0L && at < sinceMs - 2000L) return
                val from = c.child("from").getValue(String::class.java) ?: return
                val kind = c.child("kind").getValue(String::class.java) ?: return
                val v = c.child("v").getValue(String::class.java) ?: return
                onNew(Reaction(c.key ?: return, from, kind, v, at))
            }
            override fun onChildChanged(s: DataSnapshot, p: String?) {}
            override fun onChildRemoved(s: DataSnapshot) {}
            override fun onChildMoved(s: DataSnapshot, p: String?) {}
            override fun onCancelled(e: DatabaseError) {}
        }
        ref.limitToLast(12).addChildEventListener(l)
        return { ref.removeEventListener(l) }
    }

    // ───────── Live room meme soundboard (references Firestore `sounds/{id}`) ─────────

    fun sendSound(roomKey: String, soundId: String) {
        val from = me ?: return
        if (roomKey.isBlank() || soundId.isBlank()) return
        val ref = db?.getReference("soundBoard/$roomKey")?.push() ?: return
        ref.setValue(
            mapOf(
                "from" to from,
                "soundId" to soundId.take(40),
                "at" to ServerValue.TIMESTAMP,
            ),
        )
    }

    fun listenSounds(roomKey: String, sinceMs: Long, onNew: (SoundEvent) -> Unit): () -> Unit {
        if (roomKey.isBlank()) return {}
        val ref = db?.getReference("soundBoard/$roomKey") ?: return {}
        val l = object : ChildEventListener {
            override fun onChildAdded(c: DataSnapshot, prev: String?) {
                val at = c.child("at").getValue(Long::class.java) ?: 0L
                if (at > 0L && at < sinceMs - 2000L) return
                val from = c.child("from").getValue(String::class.java) ?: return
                val soundId = c.child("soundId").getValue(String::class.java) ?: return
                onNew(SoundEvent(c.key ?: return, from, soundId, at))
            }
            override fun onChildChanged(s: DataSnapshot, p: String?) {}
            override fun onChildRemoved(s: DataSnapshot) {}
            override fun onChildMoved(s: DataSnapshot, p: String?) {}
            override fun onCancelled(e: DatabaseError) {}
        }
        ref.limitToLast(8).addChildEventListener(l)
        return { ref.removeEventListener(l) }
    }

    // ───────── Pool 3D live cue (~4 Hz throttled, cue + ball-in-hand only) ─────────

    fun publishPoolCue(
        roomId: String,
        yaw: Float,
        elev: Float,
        tipX: Float,
        tipY: Float,
        power: Float,
        pull: Float,
        bx: Float,
        byBall: Float,
        ballInHand: Boolean,
    ) {
        val by = me ?: return
        if (roomId.isBlank()) return
        val ref = db?.getReference("poolCue/$roomId") ?: return
        ref.onDisconnect().removeValue()
        ref.setValue(
            mapOf(
                "by" to by,
                "yaw" to yaw.toDouble(),
                "elev" to elev.toDouble().coerceIn(0.0, 80.0),
                "tipX" to tipX.toDouble().coerceIn(-1.0, 1.0),
                "tipY" to tipY.toDouble().coerceIn(-1.0, 1.0),
                "power" to power.toDouble().coerceIn(0.0, 1.0),
                "pull" to pull.toDouble().coerceIn(0.0, 1.0),
                "bx" to bx.toDouble().coerceIn(-2.0, 2.0),
                "byBall" to byBall.toDouble().coerceIn(-2.0, 2.0),
                "bih" to ballInHand,
                "at" to ServerValue.TIMESTAMP,
            ),
        )
    }

    fun clearPoolCue(roomId: String) {
        if (roomId.isBlank()) return
        db?.getReference("poolCue/$roomId")?.removeValue()
    }

    fun listenPoolCue(roomId: String, onChange: (PoolCue?) -> Unit): () -> Unit {
        if (roomId.isBlank()) return {}
        val ref = db?.getReference("poolCue/$roomId") ?: return {}
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                if (!s.exists()) { onChange(null); return }
                val by = s.child("by").getValue(String::class.java) ?: run { onChange(null); return }
                onChange(
                    PoolCue(
                        by = by,
                        yaw = (s.child("yaw").getValue(Double::class.java) ?: 0.0).toFloat(),
                        elev = (s.child("elev").getValue(Double::class.java) ?: 6.0).toFloat(),
                        tipX = (s.child("tipX").getValue(Double::class.java) ?: 0.0).toFloat(),
                        tipY = (s.child("tipY").getValue(Double::class.java) ?: 0.0).toFloat(),
                        power = (s.child("power").getValue(Double::class.java) ?: 0.6).toFloat(),
                        pull = (s.child("pull").getValue(Double::class.java) ?: 0.0).toFloat(),
                        bx = (s.child("bx").getValue(Double::class.java) ?: 0.0).toFloat(),
                        byBall = (s.child("byBall").getValue(Double::class.java) ?: 0.0).toFloat(),
                        ballInHand = s.child("bih").getValue(Boolean::class.java) ?: false,
                        at = s.child("at").getValue(Long::class.java) ?: 0L,
                    ),
                )
            }
            override fun onCancelled(e: DatabaseError) {}
        }
        ref.addValueEventListener(l)
        return { ref.removeEventListener(l) }
    }

    // ───────── Ludo live die & token preview ─────────

    fun publishLudo(roomId: String, phase: String, value: Int = 0, tokenId: String = "") {
        val by = me ?: return
        if (roomId.isBlank()) return
        val ref = db?.getReference("ludoLive/$roomId") ?: return
        ref.onDisconnect().removeValue()
        ref.setValue(
            mapOf(
                "by" to by,
                "phase" to if (phase == "moving") "moving" else "rolling",
                "val" to value.coerceIn(0, 6),
                "tokenId" to tokenId.take(16),
                "at" to ServerValue.TIMESTAMP,
            ),
        )
    }

    fun clearLudo(roomId: String) {
        if (roomId.isBlank()) return
        db?.getReference("ludoLive/$roomId")?.removeValue()
    }

    fun listenLudo(roomId: String, onChange: (LudoSignal?) -> Unit): () -> Unit {
        if (roomId.isBlank()) return {}
        val ref = db?.getReference("ludoLive/$roomId") ?: return {}
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                if (!s.exists()) { onChange(null); return }
                val by = s.child("by").getValue(String::class.java) ?: run { onChange(null); return }
                val phase = s.child("phase").getValue(String::class.java) ?: run { onChange(null); return }
                onChange(
                    LudoSignal(
                        by = by,
                        phase = phase,
                        value = (s.child("val").getValue(Long::class.java) ?: 0L).toInt(),
                        tokenId = s.child("tokenId").getValue(String::class.java) ?: "",
                        at = s.child("at").getValue(Long::class.java) ?: 0L,
                    ),
                )
            }
            override fun onCancelled(e: DatabaseError) {}
        }
        ref.addValueEventListener(l)
        return { ref.removeEventListener(l) }
    }

    // ───────── Dots & Boxes hover line preview ─────────

    fun publishDotsHover(roomId: String, isH: Boolean, idx: Int) {
        val by = me ?: return
        if (roomId.isBlank() || idx < 0) return
        val ref = db?.getReference("dotsHover/$roomId") ?: return
        ref.onDisconnect().removeValue()
        ref.setValue(mapOf("by" to by, "isH" to isH, "idx" to idx.coerceIn(0, 80), "at" to ServerValue.TIMESTAMP))
    }

    fun clearDotsHover(roomId: String) {
        if (roomId.isBlank()) return
        db?.getReference("dotsHover/$roomId")?.removeValue()
    }

    fun listenDotsHover(roomId: String, onChange: (DotsHover?) -> Unit): () -> Unit {
        if (roomId.isBlank()) return {}
        val ref = db?.getReference("dotsHover/$roomId") ?: return {}
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                if (!s.exists()) { onChange(null); return }
                val by = s.child("by").getValue(String::class.java) ?: run { onChange(null); return }
                onChange(
                    DotsHover(
                        by = by,
                        isH = s.child("isH").getValue(Boolean::class.java) ?: true,
                        idx = (s.child("idx").getValue(Long::class.java) ?: -1L).toInt(),
                        at = s.child("at").getValue(Long::class.java) ?: 0L,
                    ),
                )
            }
            override fun onCancelled(e: DatabaseError) {}
        }
        ref.addValueEventListener(l)
        return { ref.removeEventListener(l) }
    }

    // ───────── Marble Race shared countdown & marble picks ─────────

    fun publishMarbleRoom(roomId: String, host: String, preset: String, seed: Long, status: String, startAtMs: Long) {
        if (roomId.isBlank()) return
        db?.getReference("marble/$roomId")?.updateChildren(
            mapOf(
                "host" to host.take(16),
                "preset" to preset.take(24),
                "seed" to seed,
                "status" to status,
                "startAt" to startAtMs,
                "at" to ServerValue.TIMESTAMP,
            ),
        )
    }

    fun pickMarble(roomId: String, marbleName: String) {
        val name = me ?: return
        if (roomId.isBlank()) return
        db?.getReference("marble/$roomId/picks/$name")?.setValue(marbleName.take(16))
    }

    fun listenMarbleRoom(roomId: String, onChange: (MarbleRoom?) -> Unit): () -> Unit {
        if (roomId.isBlank()) return {}
        val ref = db?.getReference("marble/$roomId") ?: return {}
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                if (!s.exists()) { onChange(null); return }
                val picks = s.child("picks").children.mapNotNull { c ->
                    val k = c.key ?: return@mapNotNull null
                    val v = c.getValue(String::class.java) ?: return@mapNotNull null
                    k to v
                }.toMap()
                onChange(
                    MarbleRoom(
                        host = s.child("host").getValue(String::class.java) ?: "",
                        preset = s.child("preset").getValue(String::class.java) ?: "HAIRPIN",
                        seed = s.child("seed").getValue(Long::class.java) ?: 2026L,
                        status = s.child("status").getValue(String::class.java) ?: "lobby",
                        startAt = s.child("startAt").getValue(Long::class.java) ?: 0L,
                        picks = picks,
                    ),
                )
            }
            override fun onCancelled(e: DatabaseError) {}
        }
        ref.addValueEventListener(l)
        return { ref.removeEventListener(l) }
    }

    // ───────── Daily Word live guess counts (NO letters ever!) ─────────

    fun publishDailyWordCount(dayKey: String, count: Int, done: Boolean, won: Boolean) {
        val name = me ?: return
        db?.getReference("dailyWord/$dayKey/$name")?.setValue(
            mapOf(
                "count" to count.coerceIn(0, 6),
                "done" to done,
                "won" to won,
                "at" to ServerValue.TIMESTAMP,
            ),
        )
    }

    fun listenDailyWordCounts(dayKey: String, onChange: (Map<String, WordProgress>) -> Unit): () -> Unit {
        val ref = db?.getReference("dailyWord/$dayKey") ?: return {}
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                val out = s.children.mapNotNull { c ->
                    val name = c.key ?: return@mapNotNull null
                    val count = (c.child("count").getValue(Long::class.java) ?: 0L).toInt()
                    val done = c.child("done").getValue(Boolean::class.java) ?: false
                    val won = c.child("won").getValue(Boolean::class.java) ?: false
                    name to WordProgress(count, done, won)
                }.toMap()
                onChange(out)
            }
            override fun onCancelled(e: DatabaseError) {}
        }
        ref.addValueEventListener(l)
        return { ref.removeEventListener(l) }
    }

    // ───────── Hand Cricket "picking now" indicator (NEVER leaks the number!) ─────────

    fun setHandPicking(roomId: String, picking: Boolean) {
        val name = me ?: return
        if (roomId.isBlank()) return
        val ref = db?.getReference("handPick/$roomId/$name") ?: return
        ref.onDisconnect().removeValue()
        ref.setValue(mapOf("picking" to picking, "at" to ServerValue.TIMESTAMP))
    }

    fun clearHandPicking(roomId: String) {
        val name = me ?: return
        if (roomId.isBlank()) return
        db?.getReference("handPick/$roomId/$name")?.removeValue()
    }

    fun listenHandPicking(roomId: String, onChange: (Set<String>) -> Unit): () -> Unit {
        if (roomId.isBlank()) return {}
        val ref = db?.getReference("handPick/$roomId") ?: return {}
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                val now = System.currentTimeMillis()
                val set = s.children.mapNotNull { c ->
                    val name = c.key ?: return@mapNotNull null
                    val picking = c.child("picking").getValue(Boolean::class.java) ?: false
                    val at = c.child("at").getValue(Long::class.java) ?: 0L
                    if (picking && (at == 0L || now - at < 30_000L)) name else null
                }.toSet()
                onChange(set)
            }
            override fun onCancelled(e: DatabaseError) {}
        }
        ref.addValueEventListener(l)
        return { ref.removeEventListener(l) }
    }

    // ───────── Carrom 3D live striker position & aim preview (~6 Hz) ─────────

    data class CarromCue(val by: String, val pos: Float, val yaw: Float, val power: Float, val at: Long)

    fun publishCarromCue(roomId: String, pos: Float, yaw: Float, power: Float) {
        val by = me ?: return
        if (roomId.isBlank()) return
        val ref = db?.getReference("carromCue/$roomId") ?: return
        ref.onDisconnect().removeValue()
        ref.setValue(
            mapOf(
                "by" to by,
                "pos" to pos.toDouble().coerceIn(-0.25, 0.25),
                "yaw" to yaw.toDouble(),
                "power" to power.toDouble().coerceIn(0.0, 1.0),
                "at" to ServerValue.TIMESTAMP,
            ),
        )
    }

    fun clearCarromCue(roomId: String) {
        if (roomId.isBlank()) return
        db?.getReference("carromCue/$roomId")?.removeValue()
    }

    fun listenCarromCue(roomId: String, onChange: (CarromCue?) -> Unit): () -> Unit {
        if (roomId.isBlank()) return {}
        val ref = db?.getReference("carromCue/$roomId") ?: return {}
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) {
                if (!s.exists()) { onChange(null); return }
                val by = s.child("by").getValue(String::class.java) ?: run { onChange(null); return }
                onChange(
                    CarromCue(
                        by = by,
                        pos = (s.child("pos").getValue(Double::class.java) ?: 0.0).toFloat(),
                        yaw = (s.child("yaw").getValue(Double::class.java) ?: 0.0).toFloat(),
                        power = (s.child("power").getValue(Double::class.java) ?: 0.5).toFloat(),
                        at = s.child("at").getValue(Long::class.java) ?: 0L,
                    ),
                )
            }
            override fun onCancelled(e: DatabaseError) {}
        }
        ref.addValueEventListener(l)
        return { ref.removeEventListener(l) }
    }
}
