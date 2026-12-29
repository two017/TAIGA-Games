package app.taiga.games

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlin.concurrent.thread

data class MemeSound(
    val id: String,
    val label: String,
    val trigger: String,
    val mime: String,
    val by: String,
    val at: Long,
    val sizeBytes: Int,
)

val MEME_TRIGGERS: List<Pair<String, String>> = listOf(
    "boom" to "BOOM / REACTION",
    "scratch" to "POOL SCRATCH",
    "soft_break" to "SOFT BREAK",
    "jump" to "JUMP SHOT",
    "win" to "WIN",
    "duck" to "CRICKET DUCK",
    "wicket" to "WICKET",
    "capture" to "LUDO CAPTURE",
    "forfeit" to "3 SIXES",
    "bumper" to "MARBLE HIT",
    "word_fail" to "WORD FAIL",
    "board" to "SOUNDBOARD",
)

/**
 * Shared meme audio pack stored in Firestore `sounds/{id}` (base64, max 330 KB raw per clip).
 * Downloads each clip once into `cacheDir/sounds/` and plays it via MediaPlayer.
 */
object MemeAudio {
    const val MAX_RAW_BYTES = 330_000
    private val ALLOWED_MIMES = setOf(
        "audio/mpeg", "audio/ogg", "audio/mp4", "audio/wav", "audio/x-wav", "audio/aac", "audio/webm",
    )

    val sounds = mutableStateListOf<MemeSound>()
    var muted by mutableStateOf(false)
        private set

    private var appCtx: Context? = null
    private var stopListen: (() -> Unit)? = null
    private var player: MediaPlayer? = null
    private val lastPlayedByKey = HashMap<String, Long>()
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun extForMime(mime: String): String = when (mime) {
        "audio/ogg" -> "ogg"
        "audio/mp4", "audio/aac" -> "m4a"
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/webm" -> "webm"
        else -> "mp3"
    }

    private fun cacheFile(ctx: Context, id: String, mime: String, at: Long): File {
        val dir = File(ctx.cacheDir, "sounds").apply { mkdirs() }
        return File(dir, "${id}_${at}.${extForMime(mime)}")
    }

    fun start(ctx: Context) {
        val app = ctx.applicationContext
        appCtx = app
        muted = app.getSharedPreferences("meme_audio", Context.MODE_PRIVATE).getBoolean("muted", false)
        if (stopListen != null || !GamesCloud.available(app)) return
        stopListen = GamesCloud.listenCollection(GamesCloud.COL_SOUNDS) { docs ->
            val parsed = mutableListOf<MemeSound>()
            docs.forEach { (id, d) ->
                val label = d["label"]?.toString()?.trim().orEmpty()
                val trigger = d["trigger"]?.toString()?.trim().orEmpty()
                val mime = d["mime"]?.toString()?.trim().orEmpty().ifBlank { "audio/mpeg" }
                val b64 = d["audio"]?.toString().orEmpty()
                val by = d["by"]?.toString().orEmpty()
                val at = (d["at"] as? Number)?.toLong() ?: 0L
                if (label.isEmpty() || b64.isEmpty()) return@forEach
                val approxBytes = (b64.length * 3) / 4
                parsed.add(MemeSound(id, label, trigger, mime, by, at, approxBytes))
                val out = cacheFile(app, id, mime, at)
                if (!out.exists()) {
                    thread {
                        runCatching {
                            val bytes = Base64.decode(b64, Base64.DEFAULT)
                            out.writeBytes(bytes)
                        }
                    }
                }
            }
            sounds.clear()
            sounds.addAll(parsed.sortedByDescending { it.at })
        }
    }

    fun stop() {
        stopListen?.invoke()
        stopListen = null
        mainHandler.post { releasePlayer() }
    }

    fun setMuted(value: Boolean) {
        muted = value
        appCtx?.getSharedPreferences("meme_audio", Context.MODE_PRIVATE)
            ?.edit()?.putBoolean("muted", value)?.apply()
        if (value) mainHandler.post { releasePlayer() }
    }

    fun labelFor(id: String): String = sounds.firstOrNull { it.id == id }?.label ?: "SOUND"

    fun playTrigger(trigger: String, cooldownMs: Long = 800L) {
        if (muted) return
        val now = SystemClock.uptimeMillis()
        val prev = lastPlayedByKey[trigger] ?: 0L
        if (now - prev < cooldownMs) return
        val exact = sounds.filter { it.trigger == trigger }
        val pool = if (exact.isNotEmpty()) exact else if (trigger in listOf("scratch", "soft_break", "duck", "wicket", "capture", "forfeit", "word_fail", "boom")) {
            sounds.filter { it.trigger == "boom" }
        } else {
            emptyList()
        }
        val chosen = pool.randomOrNull() ?: return
        lastPlayedByKey[trigger] = now
        playById(chosen.id, cooldownMs = 0L)
    }

    fun playById(soundId: String, cooldownMs: Long = 500L) {
        if (muted) return
        val ctx = appCtx ?: return
        val now = SystemClock.uptimeMillis()
        if (cooldownMs > 0L) {
            val prev = lastPlayedByKey["id:$soundId"] ?: 0L
            if (now - prev < cooldownMs) return
            lastPlayedByKey["id:$soundId"] = now
        }
        val s = sounds.firstOrNull { it.id == soundId } ?: return
        val f = cacheFile(ctx, s.id, s.mime, s.at)
        if (!f.exists()) return
        mainHandler.post {
            runCatching {
                releasePlayer()
                player = MediaPlayer().apply {
                    setDataSource(f.absolutePath)
                    setOnCompletionListener { mp ->
                        mp.release()
                        if (player === mp) player = null
                    }
                    setOnErrorListener { mp, _, _ ->
                        mp.release()
                        if (player === mp) player = null
                        true
                    }
                    prepare()
                    start()
                }
            }
        }
    }

    private fun releasePlayer() {
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
    }

    fun displayNameForUri(ctx: Context, uri: Uri): String {
        val raw = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "Clip"
        return raw.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim().take(28).ifBlank { "Clip" }
    }

    fun upload(
        ctx: Context,
        uri: Uri,
        label: String,
        trigger: String,
        by: String,
        onDone: (String?) -> Unit,
    ) {
        val app = ctx.applicationContext
        val cleanLabel = label.trim().take(40)
        if (cleanLabel.isEmpty()) {
            onDone("Give the clip a name first.")
            return
        }
        thread {
            val result = runCatching {
                val rawMime = app.contentResolver.getType(uri)?.lowercase()?.trim() ?: "audio/mpeg"
                val mime = if (rawMime in ALLOWED_MIMES) rawMime else "audio/mpeg"
                val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Couldn't read that file.")
                if (bytes.isEmpty()) error("That audio file is empty.")
                if (bytes.size > MAX_RAW_BYTES) {
                    error("File is ${bytes.size / 1024} KB. Keep meme clips under 320 KB.")
                }
                val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                if (b64.length >= 460_000) error("Clip is too large after encoding.")
                val now = System.currentTimeMillis()
                val id = "fx_$now"
                val data = mapOf<String, Any>(
                    "label" to cleanLabel,
                    "trigger" to trigger.take(24),
                    "mime" to mime,
                    "audio" to b64,
                    "by" to by,
                    "at" to now,
                )
                // Cache locally immediately so preview is instant
                runCatching { cacheFile(app, id, mime, now).writeBytes(bytes) }
                id to data
            }
            mainHandler.post {
                result.onSuccess { (id, data) ->
                    GamesCloud.setDocument(GamesCloud.COL_SOUNDS, id, data) { err ->
                        onDone(err)
                    }
                }.onFailure { e ->
                    onDone(e.message ?: "Upload failed.")
                }
            }
        }
    }

    fun delete(id: String, onDone: (String?) -> Unit = {}) {
        GamesCloud.deleteDocument(GamesCloud.COL_SOUNDS, id) { err ->
            if (err == null) {
                appCtx?.let { ctx ->
                    File(ctx.cacheDir, "sounds").listFiles()?.filter { it.name.startsWith("${id}_") }?.forEach { it.delete() }
                }
            }
            onDone(err)
        }
    }
}
