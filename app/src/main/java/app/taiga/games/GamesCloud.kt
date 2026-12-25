package app.taiga.games

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Shared Firebase backend wrapper matching TAIGA's exact Firestore collections
 * (`pool3d`, `dotsboxes`, `handlive`, `handtour`, `dailyword`, `ludolive`).
 * Degrades cleanly to offline/local mode when `google-services.json` is not bundled.
 */
object GamesCloud {
    private val db: FirebaseFirestore?
        get() = runCatching {
            FirebaseApp.getInstance()
            FirebaseFirestore.getInstance()
        }.getOrNull()

    fun available(ctx: Context): Boolean = runCatching {
        if (FirebaseApp.getApps(ctx).isEmpty()) return false
        FirebaseAuth.getInstance().currentUser != null
    }.getOrDefault(false)

    fun hasFirebase(ctx: Context): Boolean = runCatching {
        FirebaseApp.getApps(ctx).isNotEmpty()
    }.getOrDefault(false)

    fun listenCollection(
        collection: String,
        onChange: (List<Pair<String, Map<String, Any?>>>) -> Unit,
    ): () -> Unit {
        val store = db ?: return {}
        val reg = store.collection(collection).addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            onChange(snap.documents.mapNotNull { d -> d.data?.let { d.id to it } })
        }
        return { reg.remove() }
    }

    fun listenDocument(
        collection: String,
        id: String,
        onChange: (Map<String, Any?>?) -> Unit,
    ): () -> Unit {
        val store = db ?: return {}
        val reg = store.collection(collection).document(id).addSnapshotListener { snap, _ ->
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
