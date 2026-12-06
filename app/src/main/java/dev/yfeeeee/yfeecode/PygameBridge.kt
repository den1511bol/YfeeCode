// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Starts and stops the native pygame window (PygameActivity in process :pygame, module :pygame, docs/pygame).
 * The module may be missing in a build (BuildConfig.PYGAME = false), so its classes are used only by name.
 * One window at a time: a start always kills the old :pygame process first (like BotService does for :bot).
 *
 * PiP mode (Live Preview, Android 8+): the window is a small picture-in-picture window over the editor. An update does NOT kill the
 * process: the script is restarted inside the live :pygame process (the flag file restart.json is written atomically, pg_runner.py
 * sees it within ~200 ms, restarts the script and writes restart.ack.json). If there is no acknowledgement within [HOT_WAIT_MS]
 * (the script sleeps or computes for a long time) or the process is not in PiP mode, the usual hard path is used: kill + new start.
 */
object PygameBridge {
    private const val ACTIVITY = "dev.yfeeeee.yfeecode.pygame.PygameActivity"
    // a newer start/stop cancels an older start that is still waiting for the old process to die (no queue of restarts)
    private val generation = AtomicInteger(0)
    // restarts run strictly one after another on one thread: two launches never overlap (no kill that misses a pid of a starting process)
    private val launcher = Executors.newSingleThreadExecutor { r -> Thread(r, "pygame-launch").apply { isDaemon = true } }

    val available: Boolean get() = BuildConfig.PYGAME

    private const val HOT_WAIT_MS = 3000
    // the running :pygame process was started in PiP mode (only then an in-process restart makes sense); written on the launcher thread
    @Volatile private var pipProcess = false

    private fun root(ctx: Context) = File(ctx.filesDir, "pygame")

    private fun flagFile(ctx: Context) = File(root(ctx), "restart.json")
    private fun ackFile(ctx: Context) = File(root(ctx), "restart.ack.json")

    /** Can the device show the window as PiP: Android 8+, the system feature, and the app is not forbidden to use PiP in the system settings. */
    fun pipSupported(ctx: Context): Boolean = try {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) false
        else if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) false
        else {
            // "Picture-in-picture" special access of the app: when it is switched off the window would take the whole screen.
            // An unknown op on an odd device means "no information": PiP is then assumed to be allowed.
            val mode = runCatching {
                val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
                ops.checkOpNoThrow("android:picture_in_picture", android.os.Process.myUid(), ctx.packageName)
            }.getOrDefault(android.app.AppOpsManager.MODE_ALLOWED)
            mode == android.app.AppOpsManager.MODE_ALLOWED || mode == android.app.AppOpsManager.MODE_DEFAULT
        }
    } catch (_: Throwable) { false }

    fun logFile(ctx: Context) = File(root(ctx), "pygame.log")

    private fun pids(ctx: Context): List<Int> = try {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        am.runningAppProcesses.orEmpty().filter { it.processName?.endsWith(":pygame") == true }.map { it.pid }
    } catch (_: Throwable) { emptyList() }

    fun running(ctx: Context): Boolean = pids(ctx).isNotEmpty()

    private fun kill(ctx: Context) {
        for (pid in pids(ctx)) try { android.os.Process.killProcess(pid) } catch (_: Throwable) {}
    }

    /** Stop = kill the :pygame process; also cancels a start that has not launched yet. */
    fun stop(ctx: Context) {
        generation.incrementAndGet()
        pipProcess = false
        kill(ctx.applicationContext)
    }

    /** True when the editor is shown in split screen / multi-window: the preview can open next to it. */
    fun inSplitScreen(ctx: Context): Boolean {
        var c: Context? = ctx
        while (c is ContextWrapper) {
            if (c is Activity) return c.isInMultiWindowMode
            c = c.baseContext
        }
        return false
    }

    /**
     * Kill the old window (if any), wait until the process is gone, start the script. Restarts are serialized on one thread; only the
     * newest request is executed (older queued ones are dropped). If the old process is still alive after the timeout the new one is
     * NOT started (no retry, no wait: a stale text must never come up) and [onDone] gets an error. [onDone] gets null on success or a
     * short error text (called on the launcher thread).
     * [pip] = show the window as a PiP window: a running PiP process gets the new script in place (no kill, no flash of a full screen);
     * otherwise (or when it does not answer in time) the old process is killed and the new one starts and enters PiP by itself.
     */
    fun restart(ctx: Context, script: File, adjacent: Boolean, pip: Boolean = false, onDone: (String?) -> Unit = {}) {
        val app = ctx.applicationContext
        val my = generation.incrementAndGet()
        launcher.execute {
            try {
                if (generation.get() != my) return@execute
                if (pip) {
                    val hot = hotRestart(app, script, my)
                    if (generation.get() != my) return@execute
                    if (hot) { onDone(null); return@execute }
                }
                pipProcess = false
                kill(app)
                // the killed process must really be gone, otherwise the system may attach the new window to the dying one
                var n = 0
                while (n < 30 && running(app)) { Thread.sleep(100); n++ }
                if (generation.get() != my) return@execute
                if (running(app)) { onDone("старое окно не закрылось"); return@execute }
                prepare(app)
                logFile(app).delete()
                flagFile(app).delete()
                ackFile(app).delete()
                if (generation.get() != my) return@execute
                val i = Intent().setClassName(app.packageName, ACTIVITY)
                    .putExtra("script", script.absolutePath)
                    .putExtra("log", logFile(app).absolutePath)
                    .putExtra("libdir", root(app).absolutePath)
                    .putExtra("mode", if (pip) "pip" else "normal")
                    // CLEAR_TASK: a new run never resumes the old task of the pygame affinity (that would bring the old window back)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        (if (adjacent && !pip) Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT else 0))
                // the restart flag (in-process restarts) only exists for PiP runs; a normal window never watches it
                if (pip) i.putExtra("flag", flagFile(app).absolutePath)
                app.startActivity(i)
                // set before Python is ready on purpose: an edit in the launch window is written to restart.json and pg_runner takes an
                // already existing flag as a pending restart as soon as it starts (the app deleted the old flag before this launch)
                pipProcess = pip
                onDone(null)
            } catch (t: Throwable) {
                onDone(t.message ?: t.javaClass.simpleName)
            }
        }
    }

    /**
     * In-process restart: writes the new script path and a fresh token to restart.json (temp file + rename = atomic) and waits for
     * restart.ack.json with the same token. true = the running script was replaced; false = no PiP process, no answer in time or the
     * runner reported a broken display: the caller falls back to kill + start. Never throws.
     */
    private fun hotRestart(app: Context, script: File, my: Int): Boolean {
        try {
            if (!pipProcess || !running(app)) return false
            val token = System.nanoTime().toString() + "-" + my
            ackFile(app).delete()
            val tmp = File(root(app), "restart.json.tmp")
            tmp.writeText(JSONObject().put("script", script.absolutePath).put("token", token).toString(), Charsets.UTF_8)
            if (!tmp.renameTo(flagFile(app))) return false
            var waited = 0
            while (waited < HOT_WAIT_MS) {
                if (generation.get() != my) return false
                val ack = runCatching { JSONObject(ackFile(app).readText(Charsets.UTF_8)) }.getOrNull()
                if (ack != null && ack.optString("token") == token) return ack.optBoolean("ok", false)
                Thread.sleep(50)
                waited += 50
            }
        } catch (_: Throwable) {}
        return false
    }

    /** Last [max] bytes of the pygame log ("" when there is none). */
    fun logTail(ctx: Context, max: Int = 3000): String = try {
        val f = logFile(ctx)
        if (!f.isFile || f.length() == 0L) "" else RandomAccessFile(f, "r").use { r ->
            val n = minOf(r.length(), max.toLong()).toInt()
            val buf = ByteArray(n)
            r.seek(r.length() - n)
            r.readFully(buf)
            String(buf, Charsets.UTF_8)
        }
    } catch (_: Throwable) { "" }

    /** pg_runner.py, pgkit.py and the demos from the assets of module :pygame go to filesDir/pygame (the process puts it on sys.path). */
    private fun prepare(ctx: Context) {
        copyAssets(ctx, "pygame", root(ctx))
    }

    private fun copyAssets(ctx: Context, assetPath: String, dest: File) {
        val am = ctx.assets
        val children = am.list(assetPath)
        if (children != null && children.isNotEmpty()) {
            dest.mkdirs()
            for (c in children) copyAssets(ctx, "$assetPath/$c", File(dest, c))
            return
        }
        am.open(assetPath).use { input -> FileOutputStream(dest).use { out -> input.copyTo(out) } }
    }
}
