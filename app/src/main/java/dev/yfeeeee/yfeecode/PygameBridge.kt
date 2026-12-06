// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Starts and stops the native pygame window (PygameActivity in process :pygame, module :pygame, docs/pygame).
 * The module may be missing in a build (BuildConfig.PYGAME = false), so its classes are used only by name.
 * One window at a time: a start always kills the old :pygame process first (like BotService does for :bot).
 */
object PygameBridge {
    private const val ACTIVITY = "dev.yfeeeee.yfeecode.pygame.PygameActivity"
    // a newer start/stop cancels an older start that is still waiting for the old process to die (no queue of restarts)
    private val generation = AtomicInteger(0)
    // restarts run strictly one after another on one thread: two launches never overlap (no kill that misses a pid of a starting process)
    private val launcher = Executors.newSingleThreadExecutor { r -> Thread(r, "pygame-launch").apply { isDaemon = true } }

    val available: Boolean get() = BuildConfig.PYGAME

    private fun root(ctx: Context) = File(ctx.filesDir, "pygame")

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
     */
    fun restart(ctx: Context, script: File, adjacent: Boolean, onDone: (String?) -> Unit = {}) {
        val app = ctx.applicationContext
        val my = generation.incrementAndGet()
        launcher.execute {
            try {
                if (generation.get() != my) return@execute
                kill(app)
                // the killed process must really be gone, otherwise the system may attach the new window to the dying one
                var n = 0
                while (n < 30 && running(app)) { Thread.sleep(100); n++ }
                if (generation.get() != my) return@execute
                if (running(app)) { onDone("старое окно не закрылось"); return@execute }
                prepare(app)
                logFile(app).delete()
                if (generation.get() != my) return@execute
                val i = Intent().setClassName(app.packageName, ACTIVITY)
                    .putExtra("script", script.absolutePath)
                    .putExtra("log", logFile(app).absolutePath)
                    .putExtra("libdir", root(app).absolutePath)
                    // CLEAR_TASK: a new run never resumes the old task of the pygame affinity (that would bring the old window back)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        (if (adjacent) Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT else 0))
                app.startActivity(i)
                onDone(null)
            } catch (t: Throwable) {
                onDone(t.message ?: t.javaClass.simpleName)
            }
        }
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
