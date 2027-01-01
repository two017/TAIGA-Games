package app.taiga.games

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException

/**
 * Shared Firebase backend wrapper matching TAIGA's exact Firestore collections & security rules:
 * (`members/{uid}`, `names/{name}`, `codes/{name}`, `pool3d`, `dotsboxes`, `handlive`, `handtour`, `dailyword`, `ludolive`).
 *
 * Identity matches TAIGA: every phone signs in anonymously, then claims a seat with that member's
 * invite code. Firestore rules verify `codes/{name}` server-side and bind `members/{uid} -> name`
 * and `names/{name} -> uid`.
 */
object GamesCloud {
    data class SeatCheck(
        val name: String? = null,
        val takenElsewhere: Boolean = false,
        val error: String? = null,
    )

    private val db: FirebaseFirestore?
        get() = runCatching {
            FirebaseApp.getInstance()
            FirebaseFirestore.getInstance()
        }.getOrNull()

    fun hasFirebase(ctx: Context): Boolean = runCatching {
        FirebaseApp.getApps(ctx).isNotEmpty()
    }.getOrDefault(false)

    fun available(ctx: Context): Boolean = runCatching {
        FirebaseApp.getApps(ctx).isNotEmpty() && FirebaseAuth.getInstance().currentUser != null
    }.getOrDefault(false)

    fun currentUid(): String? = runCatching {
        FirebaseAuth.getInstance().currentUser?.uid
    }.getOrNull()

    private fun signIn(done: (String?, String?) -> Unit) {
        val auth = runCatching { FirebaseAuth.getInstance() }.getOrNull()
            ?: run { done(null, "Firebase not configured."); return }
        val u = auth.currentUser
        if (u != null) {
            done(u.uid, null)
            return
        }
        auth.signInAnonymously().addOnCompleteListener { t ->
            if (t.isSuccessful) {
                done(t.result?.user?.uid, null)
            } else {
                done(null, t.exception?.message ?: "Anonymous sign-in failed.")
            }
        }
    }

    /** Signs in anonymously, reads `members/{uid}`, and checks whether `names/{name}` still belongs to this phone. */
    fun checkSeat(done: (SeatCheck) -> Unit) = signIn { uid, authErr ->
        val store = db
        if (uid == null || store == null) {
            done(SeatCheck(error = authErr ?: "Offline."))
            return@signIn
        }
        store.collection("members").document(uid).get()
            .addOnSuccessListener { doc ->
                val name = doc.getString("name")
                if (name.isNullOrBlank()) {
                    done(SeatCheck(name = null))
                } else {
                    // Check if a newer device re-claimed this exact seat name
                    store.collection("names").document(name).get()
                        .addOnSuccessListener { nameDoc ->
                            val ownerUid = nameDoc.getString("uid")
                            done(SeatCheck(name = name, takenElsewhere = ownerUid != null && ownerUid != uid))
                        }
                        .addOnFailureListener {
                            // `allow get` on names/{name} denies non-owners (PERMISSION_DENIED) — which proves another device claimed it!
                            val denied = (it as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                            done(SeatCheck(name = name, takenElsewhere = denied))
                        }
                }
            }
            .addOnFailureListener { e ->
                done(SeatCheck(error = e.message ?: "Couldn't read member record."))
            }
    }

    /** Claims [name] using TAIGA's invite [code]. Calls back with null on success or a user-facing error. */
    fun claimSeat(name: String, code: String, done: (String?) -> Unit) = signIn { uid, authErr ->
        val store = db
        if (uid == null || store == null) {
            done(authErr ?: "Couldn't reach Firebase.")
            return@signIn
        }
        val b = store.batch()
        b.set(store.collection("names").document(name), mapOf("uid" to uid, "code" to code.trim()))
        b.set(store.collection("members").document(uid), mapOf("name" to name))
        b.commit()
            .addOnSuccessListener { done(null) }
            .addOnFailureListener { e ->
                val denied = (e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                done(
                    if (denied) "That code doesn't match $name."
                    else (e.message ?: "Couldn't reach the server. Check your connection."),
                )
            }
    }

    /** Signs in anonymously as the open guest seat `ANON` (no invite code required). */
    fun joinAnon(done: (String?) -> Unit) = signIn { uid, authErr ->
        if (uid == null) {
            done(authErr ?: "Couldn't reach Firebase.")
            return@signIn
        }
        val store = db
        if (store != null) {
            // Best-effort member write; if Firestore rules still require a code for ANON, guest mode stays active locally & in RTDB.
            store.collection("members").document(uid).set(mapOf("name" to "ANON"))
        }
        done(null)
    }

    fun listenCollection(
        collection: String,
        onError: (String) -> Unit = {},
        onChange: (List<Pair<String, Map<String, Any?>>>) -> Unit,
    ): () -> Unit {
        val store = db ?: run { onError("Offline"); return {} }
        val reg = store.collection(collection).addSnapshotListener { snap, err ->
            if (err != null) {
                onError(err.message ?: err.code.name)
                return@addSnapshotListener
            }
            if (snap == null) return@addSnapshotListener
            onChange(snap.documents.mapNotNull { d -> d.data?.let { d.id to it } })
        }
        return { reg.remove() }
    }

    fun listenDocument(
        collection: String,
        id: String,
        onError: (String) -> Unit = {},
        onChange: (Map<String, Any?>?) -> Unit,
    ): () -> Unit {
        val store = db ?: run { onError("Offline"); return {} }
        val reg = store.collection(collection).document(id).addSnapshotListener { snap, err ->
            if (err != null) {
                onError(err.message ?: err.code.name)
                return@addSnapshotListener
            }
            onChange(snap?.data)
        }
        return { reg.remove() }
    }

    fun setDocument(collection: String, id: String, data: Map<String, Any>, onDone: (String?) -> Unit = {}) {
        val store = db ?: run { onDone("offline"); return }
        store.collection(collection).document(id).set(data)
            .addOnCompleteListener { onDone(if (it.isSuccessful) null else (it.exception?.message ?: "error")) }
    }

    fun updateDocument(collection: String, id: String, fields: Map<String, Any>, onDone: (String?) -> Unit = {}) {
        val store = db ?: run { onDone("offline"); return }
        store.collection(collection).document(id).update(fields)
            .addOnCompleteListener { onDone(if (it.isSuccessful) null else (it.exception?.message ?: "error")) }
    }

    fun deleteDocument(collection: String, id: String, onDone: (String?) -> Unit = {}) {
        val store = db ?: run { onDone("offline"); return }
        store.collection(collection).document(id).delete()
            .addOnCompleteListener { onDone(if (it.isSuccessful) null else (it.exception?.message ?: "error")) }
    }

    // ---- Shared collection names matching TAIGA ----
    const val COL_POOL3D = "pool3d"
    const val COL_DOTS = "dotsboxes"
    const val COL_HAND_LIVE = "handlive"
    const val COL_HAND_TOUR = "handtour"
    const val COL_DAILY_WORD = "dailyword"
    const val COL_LUDO_LIVE = "ludolive"
    const val COL_SOUNDS = "sounds"
    const val COL_CARROM = "carrom"
    const val COL_CHAIN_RX = "chainrx"
    const val COL_CONNECT4 = "connect4"
    const val COL_LIARS_DICE = "liarsdice"
    const val COL_UTTT = "uttt"
    const val COL_BATTLESHIP = "battleship"
    const val COL_MINESWEEPER = "minesweeper"
    const val COL_MANCALA = "mancala"
    const val COL_BLACKJACK = "blackjack"
    const val COL_HIGH_LOW = "highlow"
    const val COL_BSHIP_TOUR = "bship_tour"
    const val COL_CHAIN_TOUR = "chain_tour"
    const val COL_QUORIDOR = "quoridor"
}

/**
 * Compatibility facade mirroring TAIGA's `Cloud` room API so HandCricket & HandTour
 * run unmodified against the exact same `handlive` Firestore collection.
 */
object Cloud {
    private val db: FirebaseFirestore?
        get() = runCatching {
            FirebaseApp.getInstance()
            FirebaseFirestore.getInstance()
        }.getOrNull()

    private fun room(id: String) = db?.collection(GamesCloud.COL_HAND_LIVE)?.document(id)

    fun available(ctx: Context): Boolean = GamesCloud.available(ctx)

    fun listenRooms(onChange: (List<Pair<String, Map<String, Any?>>>) -> Unit): () -> Unit {
        val store = db ?: return {}
        val r = store.collection(GamesCloud.COL_HAND_LIVE)
            .whereGreaterThan("at", System.currentTimeMillis() - 12L * 3600_000L)
            .addSnapshotListener { s, _ ->
                if (s != null) onChange(s.documents.mapNotNull { d -> d.data?.let { d.id to it } })
            }
        return { r.remove() }
    }

    fun listenRoom(id: String, onChange: (Map<String, Any?>?) -> Unit): () -> Unit {
        val ref = room(id) ?: return {}
        val r = ref.addSnapshotListener { s, _ -> if (s != null) onChange(s.data) }
        return { r.remove() }
    }

    fun createRoom(id: String, data: Map<String, Any>) {
        room(id)?.set(data)
    }

    fun roomUpdate(id: String, apply: (Map<String, Any?>) -> Map<String, Any>?) {
        val store = db ?: return
        val ref = store.collection(GamesCloud.COL_HAND_LIVE).document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(ref).data ?: return@runTransaction false
            val up = apply(cur) ?: return@runTransaction false
            tx.update(ref, up)
            true
        }
    }
}
