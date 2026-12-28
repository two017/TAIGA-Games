package app.taiga.games

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FirebaseFirestore

/** Short-lived state in Realtime Database: for now, who is online and what they have open. */
object Live {
    private const val URL = "https://taiga-04y17-default-rtdb.asia-southeast1.firebasedatabase.app/"

    private var me: String? = null
    private var game = ""
    private var connected: Pair<DatabaseReference, ValueEventListener>? = null
    private var others: Pair<DatabaseReference, ValueEventListener>? = null

    private val db: FirebaseDatabase?
        get() = runCatching { FirebaseDatabase.getInstance(URL) }.getOrNull()

    /** `online` gets name to game title for everyone else who has the app open. */
    fun start(name: String, online: (Map<String, String>) -> Unit) {
        stop()
        val base = db ?: return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        me = name
        // The invite code this phone claimed its seat with proves membership to the database rules
        FirebaseFirestore.getInstance().collection("names").document(name).get().addOnSuccessListener { doc ->
            val code = doc.getString("code") ?: return@addOnSuccessListener
            if (me != name) return@addOnSuccessListener
            base.getReference("members/$uid").setValue(mapOf("name" to name, "code" to code)).addOnSuccessListener {
                if (me == name) listen(base, name, online)
            }
        }
    }

    private fun listen(base: FirebaseDatabase, name: String, online: (Map<String, String>) -> Unit) {
        val info = base.getReference(".info/connected")
        val onConnect = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.getValue(Boolean::class.java) == true) publish()
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        info.addValueEventListener(onConnect)
        connected = info to onConnect

        val all = base.getReference("presence")
        val onPeople = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                online(
                    snapshot.children.mapNotNull { c ->
                        val who = c.key ?: return@mapNotNull null
                        if (who == name) null else who to (c.child("game").getValue(String::class.java) ?: "")
                    }.toMap(),
                )
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        all.addValueEventListener(onPeople)
        others = all to onPeople
    }

    private fun publish() {
        val name = me ?: return
        val ref = db?.getReference("presence/$name") ?: return
        // Ask the server to remove this entry if the phone drops, before announcing it
        ref.onDisconnect().removeValue()
        ref.setValue(mapOf("game" to game, "at" to ServerValue.TIMESTAMP))
    }

    fun setGame(title: String) {
        game = title
        if (connected != null) publish()
    }

    /** Backgrounded apps go offline, which also frees one of the free plan's connections. */
    fun foreground(on: Boolean) {
        val base = db ?: return
        if (on) base.goOnline() else base.goOffline()
    }

    fun stop() {
        connected?.let { (ref, l) -> ref.removeEventListener(l) }
        others?.let { (ref, l) -> ref.removeEventListener(l) }
        if (connected != null) me?.let { db?.getReference("presence/$it")?.removeValue() }
        connected = null
        others = null
        me = null
    }
}
