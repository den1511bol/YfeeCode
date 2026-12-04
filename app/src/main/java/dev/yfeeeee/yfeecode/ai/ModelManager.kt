// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Downloads and keeps the AI model file through the system DownloadManager (resume, survives process death).
 * The file lives in the app's external files dir: models/<fileName>, no permissions needed.
 */
object ModelManager {
    sealed class State {
        object NotDownloaded : State()
        object Queued : State()
        object WaitingWifi : State()
        data class Downloading(val percent: Int, val bytes: Long, val total: Long) : State()
        object Verifying : State()
        object Ready : State()
        data class Failed(val message: String) : State()
    }

    var state: State by mutableStateOf<State>(State.NotDownloaded)
        private set

    private const val PREFS = "session"
    private const val K_DL_ID = "ai_dl_id"
    private const val K_DL_WIFI = "ai_dl_wifi"
    private const val K_READY = "ai_ready_"

    private val main = Handler(Looper.getMainLooper())
    private val verifying = AtomicBoolean(false)
    private var receiverOn = false

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun dm(ctx: Context) = ctx.applicationContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private fun modelsDir(ctx: Context): File? = ctx.applicationContext.getExternalFilesDir(null)?.let { File(it, "models") }
    private fun fileOf(ctx: Context, m: ModelInfo): File? = modelsDir(ctx)?.let { File(it, m.fileName) }
    private fun dlId(ctx: Context): Long = sp(ctx).getLong(K_DL_ID, -1L)
    private fun setState(s: State) { if (Looper.myLooper() == Looper.getMainLooper()) state = s else main.post { state = s } }

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        AiPrefs.load(app)
        if (!receiverOn) {
            try {
                ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
                    override fun onReceive(c: Context, i: Intent) { refresh(c) }
                }, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED)
                receiverOn = true
            } catch (_: Exception) { }
        }
        refresh(app)
    }

    /** Is the selected model fully downloaded and verified (marker + size match)? */
    private fun readyFile(ctx: Context, m: ModelInfo): File? {
        val f = fileOf(ctx, m) ?: return null
        if (!sp(ctx).getBoolean(K_READY + m.id, false)) return null
        if (f.isFile && f.length() == m.sizeBytes) return f
        sp(ctx).edit().remove(K_READY + m.id).apply() // file vanished or changed: marker is stale
        return null
    }

    fun modelFile(ctx: Context): File? = try { readyFile(ctx, AiPrefs.selected(ctx)) } catch (_: Exception) { null }

    fun isReady(ctx: Context): Boolean = modelFile(ctx) != null

    /** Re-reads the real situation (marker, file, DownloadManager row) into [state]. */
    fun refresh(ctx: Context) {
        try {
            val app = ctx.applicationContext
            val m = AiPrefs.selected(app)
            if (verifying.get()) { setState(State.Verifying); return }
            if (readyFile(app, m) != null) { setState(State.Ready); return }
            val f = fileOf(app, m)
            val id = dlId(app)
            if (id >= 0) {
                val v = query(app, id, m)
                if (v == null) { // row is gone (user cleared it)
                    sp(app).edit().remove(K_DL_ID).apply()
                } else {
                    when (v.kind) {
                        ModelLogic.Kind.QUEUED -> setState(State.Queued)
                        ModelLogic.Kind.WAITING_WIFI -> setState(State.WaitingWifi)
                        ModelLogic.Kind.DOWNLOADING -> setState(State.Downloading(v.percent, v.bytes, v.total))
                        ModelLogic.Kind.FAILED -> setState(State.Failed(v.message))
                        ModelLogic.Kind.DONE -> verify(app, m)
                    }
                    return
                }
            }
            // no download row: a finished file may be lying around (download completed in the background)
            if (f != null && f.isFile && f.length() == m.sizeBytes) verify(app, m) else setState(State.NotDownloaded)
        } catch (_: Exception) { setState(State.NotDownloaded) }
    }

    private fun query(ctx: Context, id: Long, m: ModelInfo): ModelLogic.View? {
        val c = dm(ctx).query(DownloadManager.Query().setFilterById(id)) ?: return null
        c.use {
            if (!it.moveToFirst()) return null
            val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            val bytes = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            return ModelLogic.classify(status, reason, bytes, total, sp(ctx).getBoolean(K_DL_WIFI, true), m.sizeBytes)
        }
    }

    /** Size check right away, sha256 in a background thread (about 1 GB). */
    private fun verify(ctx: Context, m: ModelInfo) {
        val f = fileOf(ctx, m)
        if (f == null || !f.isFile) { setState(State.NotDownloaded); return }
        if (f.length() != m.sizeBytes) { corrupted(ctx, m, f); return }
        if (!verifying.compareAndSet(false, true)) return
        setState(State.Verifying)
        Thread({
            var ok = false
            try { ok = m.sha256.isEmpty() || sha256(f).equals(m.sha256, ignoreCase = true) } catch (_: Exception) { } catch (_: OutOfMemoryError) { }
            try {
                if (ok) {
                    sp(ctx).edit().putBoolean(K_READY + m.id, true).apply()
                    verifying.set(false)
                    setState(State.Ready)
                } else {
                    verifying.set(false)
                    corrupted(ctx, m, f)
                }
            } finally { verifying.set(false) }
        }, "ai-model-verify").apply { isDaemon = true; start() }
    }

    private fun corrupted(ctx: Context, m: ModelInfo, f: File) {
        try { f.delete() } catch (_: Exception) { }
        dropDownload(ctx)
        sp(ctx).edit().remove(K_READY + m.id).apply()
        setState(State.Failed(ModelLogic.CORRUPTED))
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Removes the DownloadManager row (this also deletes its file) and forgets the id. */
    private fun dropDownload(ctx: Context) {
        val id = dlId(ctx)
        if (id >= 0) try { dm(ctx).remove(id) } catch (_: Exception) { }
        sp(ctx).edit().remove(K_DL_ID).apply()
    }

    /** Deletes every .gguf in models/ except [keep] (old or other model after a changed choice). */
    private fun cleanModels(ctx: Context, keep: ModelInfo?) {
        val dir = modelsDir(ctx) ?: return
        dir.listFiles()?.forEach { f ->
            if (f.isFile && (keep == null || f.name != keep.fileName) && (f.name.endsWith(".gguf") || f.name.endsWith(".gguf.tmp"))) {
                try { f.delete() } catch (_: Exception) { }
            }
        }
        sp(ctx).edit().apply { ModelCatalog.models.filter { it.id != keep?.id }.forEach { remove(K_READY + it.id) } }.apply()
    }

    /** Explicit start (button). Resets the opt-out flag. */
    fun startDownload(ctx: Context, model: ModelInfo, wifiOnly: Boolean) {
        val app = ctx.applicationContext
        AiPrefs.userOptOut = false
        AiPrefs.modelId = model.id
        AiPrefs.save(app)
        enqueue(app, model, wifiOnly)
    }

    private fun enqueue(app: Context, model: ModelInfo, wifiOnly: Boolean) {
        try {
            if (verifying.get()) return
            if (readyFile(app, model) != null) { setState(State.Ready); return }
            val dir = modelsDir(app)
            if (dir == null) { setState(State.Failed("Нет доступа к памяти устройства")); return }
            dropDownload(app)
            cleanModels(app, null) // also removes the old partial file of this model: DownloadManager would rename the new one
            dir.mkdirs()
            val free = try { StatFs(dir.path).availableBytes } catch (_: Exception) { Long.MAX_VALUE }
            if (free < ModelLogic.neededBytes(model.sizeBytes)) {
                setState(State.Failed(ModelLogic.noSpaceMessage(model.sizeBytes)))
                return
            }
            val req = DownloadManager.Request(Uri.parse(model.url))
                .setTitle("ИИ-помощник YfeeCode")
                .setDescription(model.title)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedNetworkTypes(
                    if (wifiOnly) DownloadManager.Request.NETWORK_WIFI
                    else DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE
                )
                .setDestinationInExternalFilesDir(app, null, "models/" + model.fileName)
            val id = dm(app).enqueue(req)
            sp(app).edit().putLong(K_DL_ID, id).putBoolean(K_DL_WIFI, wifiOnly).apply()
            setState(if (wifiOnly) State.WaitingWifi else State.Queued)
            refresh(app)
        } catch (e: Exception) {
            setState(State.Failed("Не удалось начать загрузку"))
        }
    }

    /** Stops the download and removes the partial file; auto-download will not restart it. */
    fun cancel(ctx: Context) {
        val app = ctx.applicationContext
        if (verifying.get()) return
        dropDownload(app)
        cleanModels(app, null)
        AiPrefs.userOptOut = true
        AiPrefs.save(app)
        setState(State.NotDownloaded)
    }

    /** Deletes the model file(s) and the ready marker; auto-download will not fetch it again. */
    fun delete(ctx: Context) {
        val app = ctx.applicationContext
        dropDownload(app)
        cleanModels(app, null)
        AiPrefs.userOptOut = true
        AiPrefs.save(app)
        setState(State.NotDownloaded)
    }

    /** For UI, about once per second: refreshes progress while a download is active. */
    fun poll(ctx: Context) {
        val s = state
        if (s is State.Queued || s is State.WaitingWifi || s is State.Downloading) refresh(ctx)
    }

    /** Call on every app start. */
    fun autoDownloadIfNeeded(ctx: Context) {
        try {
            val app = ctx.applicationContext
            refresh(app)
            val s = state
            val busy = s is State.Queued || s is State.WaitingWifi || s is State.Downloading || s is State.Verifying
            if (!ModelLogic.shouldAutoDownload(AiPrefs.enabled, AiPrefs.autoDownload, AiPrefs.userOptOut, busy, s is State.Ready)) return
            enqueue(app, AiPrefs.selected(app), AiPrefs.wifiOnly)
        } catch (_: Exception) { }
    }
}

/** Russian text for the state, for the UI. */
fun ModelManager.State.label(): String = when (this) {
    is ModelManager.State.NotDownloaded -> "Модель не загружена"
    is ModelManager.State.Queued -> "В очереди на загрузку"
    is ModelManager.State.WaitingWifi -> "Ждём Wi-Fi для загрузки"
    is ModelManager.State.Downloading -> ModelLogic.progressText(percent, bytes, total)
    is ModelManager.State.Verifying -> "Проверка файла…"
    is ModelManager.State.Ready -> "Модель готова"
    is ModelManager.State.Failed -> message
}
