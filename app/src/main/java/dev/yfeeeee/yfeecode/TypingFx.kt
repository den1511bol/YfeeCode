// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Matrix
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Typing effects (like VS Code "Ridiculous Coding"): settings, particles, big words, shake, sounds. */

/** Keys that trigger effects. */
enum class FxKind { KEY, SPACE, BACK, ENTER }

/** Prefs live in SharedPreferences "session": typing_fx and typing_sfx, both ON by default. */
object TypingFxPrefs {
    var enabled by mutableStateOf(true)
    var sfx by mutableStateOf(true)

    fun load(ctx: Context) {
        val sp = ctx.getSharedPreferences("session", Context.MODE_PRIVATE)
        enabled = sp.getBoolean("typing_fx", true)
        sfx = sp.getBoolean("typing_sfx", true)
    }

    fun save(ctx: Context) {
        ctx.getSharedPreferences("session", Context.MODE_PRIVATE).edit()
            .putBoolean("typing_fx", enabled).putBoolean("typing_sfx", sfx).apply()
    }
}

private const val MAX_P = 60
private const val WORD_MS = 500f
private const val SHAKE_MS = 150f
private val sparkColors = intArrayOf(
    0xFFFF3B3B.toInt(), 0xFFFFB02E.toInt(), 0xFFFFE94A.toInt(), 0xFF4ADE80.toInt(),
    0xFF38BDF8.toInt(), 0xFFA78BFA.toInt(), 0xFFF472B6.toInt()
)

/** Animation state: fixed arrays for particles, so a key press does not allocate. */
class TypingFxState {
    /** Returns caret position inside the editor box in px, or null (set by CodeEditor). */
    var caretFn: (() -> Offset?)? = null

    /** Spawn point (px) when there is no caret, set by TypingFxBox; null means a fixed default point. */
    var fallback: Offset? = null

    /** Spawns particles for the pending key using the current caretFn (null caret: fallback point). */
    fun spawnPending() { if (pending != null) spawnAt(caretFn?.invoke()) }

    var frame by mutableLongStateOf(0L)
        private set
    var version by mutableIntStateOf(0)
        private set

    private var px = FloatArray(0)
    private var py = FloatArray(0)
    private var vx = FloatArray(0)
    private var vy = FloatArray(0)
    private var age = FloatArray(0)
    private var life = FloatArray(0)
    private var size = FloatArray(0)
    private var col = IntArray(0)
    private var count = 0
    private var seed = 12345
    private var dens = 1f
    private var lastNanos = 0L
    private var pending: FxKind? = null

    var word: String? = null
        private set
    var wordAge = 0f
        private set
    private var shakeAmp = 0f
    private var shakeAge = SHAKE_MS

    val active: Boolean get() = count > 0 || word != null || shakeAge < SHAKE_MS

    private fun rnd(): Float {
        seed = seed * 1103515245 + 12345
        return ((seed ushr 8) and 0xFFFF) / 65535f
    }

    fun fire(kind: FxKind, density: Float) {
        if (px.isEmpty()) {
            px = FloatArray(MAX_P); py = FloatArray(MAX_P); vx = FloatArray(MAX_P); vy = FloatArray(MAX_P)
            age = FloatArray(MAX_P); life = FloatArray(MAX_P); size = FloatArray(MAX_P); col = IntArray(MAX_P)
        }
        dens = density
        pending = kind
        val big = kind != FxKind.KEY
        if (big) {
            word = when (kind) { FxKind.BACK -> "BACKSPACE"; FxKind.SPACE -> "SPACE"; else -> "ENTER" }
            wordAge = 0f
        }
        shakeAmp = (if (big) 4f else 2f) * density
        shakeAge = 0f
        version++
    }

    /** Spawns particles for the pending key at the actual caret position (called after layout update). */
    fun spawnAt(caret: Offset?) {
        val kind = pending ?: return
        pending = null
        val density = dens
        val c = caret ?: fallback ?: Offset(120f * density, 120f * density)
        val big = kind != FxKind.KEY
        val n = if (big) 14 else 7
        for (i in 0 until n) {
            if (count >= MAX_P) break
            val a = (-PI.toFloat() * (0.15f + 0.7f * rnd())) // upward fan
            val sp = (90f + 170f * rnd()) * density
            px[count] = c.x; py[count] = c.y
            vx[count] = cos(a) * sp
            vy[count] = sin(a) * sp
            age[count] = 0f
            life[count] = 400f + 200f * rnd()
            size[count] = (3f + 2f * rnd()) * density
            col[count] = sparkColors[(rnd() * sparkColors.size).toInt().coerceIn(0, sparkColors.lastIndex)]
            count++
        }
        version++
    }

    /** One animation step; returns true while there is something to draw. */
    fun step(nowNanos: Long): Boolean {
        val dtMs = if (lastNanos == 0L) 16f else ((nowNanos - lastNanos) / 1_000_000f).coerceIn(0f, 50f)
        lastNanos = nowNanos
        val dt = dtMs / 1000f
        var i = 0
        while (i < count) {
            age[i] += dtMs
            if (age[i] >= life[i]) {
                count--
                px[i] = px[count]; py[i] = py[count]; vx[i] = vx[count]; vy[i] = vy[count]
                age[i] = age[count]; life[i] = life[count]; size[i] = size[count]; col[i] = col[count]
                continue
            }
            vy[i] += 900f * dens * dt // gravity
            px[i] += vx[i] * dt
            py[i] += vy[i] * dt
            i++
        }
        if (word != null) { wordAge += dtMs; if (wordAge >= WORD_MS) word = null }
        if (shakeAge < SHAKE_MS) shakeAge += dtMs
        frame++
        if (!active) lastNanos = 0L
        return active
    }

    fun shakeX(): Float = if (shakeAge >= SHAKE_MS) 0f else sin(shakeAge * 0.9f) * shakeAmp * (1f - shakeAge / SHAKE_MS)
    fun shakeY(): Float = if (shakeAge >= SHAKE_MS) 0f else cos(shakeAge * 1.3f) * shakeAmp * (1f - shakeAge / SHAKE_MS)

    fun drawParticles(scope: androidx.compose.ui.graphics.drawscope.DrawScope) {
        for (i in 0 until count) {
            val t = age[i] / life[i]
            val s = size[i]
            scope.drawRect(Color(col[i]).copy(alpha = (1f - t * t).coerceIn(0f, 1f)), Offset(px[i] - s / 2, py[i] - s / 2), Size(s, s))
        }
    }
}

/** Overlay with particles and the big word. It does not intercept touches (no pointerInput/clickable). */
@Composable
fun TypingFxOverlay(fx: TypingFxState, modifier: Modifier = Modifier.fillMaxSize()) {
    // one loop coroutine per fx: runs frames while there is something to animate, then waits for the next key press
    LaunchedEffect(fx) {
        var seen = -1
        while (true) {
            if (!fx.active && fx.version == seen) {
                snapshotFlow { fx.version }.first { it != seen }
            }
            seen = fx.version
            withFrameNanos { fx.step(it) }
        }
    }
    val shader = remember {
        LinearGradient(
            0f, 0f, 1f, 0f,
            intArrayOf(0xFFFF3B3B.toInt(), 0xFFFFE94A.toInt(), 0xFF4ADE80.toInt(), 0xFF38BDF8.toInt(), 0xFFA78BFA.toInt(), 0xFFFF3B3B.toInt()),
            null, Shader.TileMode.MIRROR
        )
    }
    val shaderMatrix = remember { Matrix() }
    val paint = androidx.compose.runtime.remember {
        Paint().apply {
            isAntiAlias = false
            isFilterBitmap = false
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
    }
    Canvas(modifier.clipToBounds()) {
        fx.frame // read: redraw on each step
        fx.drawParticles(this)
        val w = fx.word
        if (w != null) {
            val p = (fx.wordAge / WORD_MS).coerceIn(0f, 1f)
            val grow = 1f - exp(-7f * p)
            val scale = 0.6f + 0.7f * grow
            val alpha = (1f - p * p * p).coerceIn(0f, 1f)
            val base = minOf(56f.dpPx(this), size.width / (w.length * 0.6f * 1.3f))
            paint.textSize = base
            val tw = paint.measureText(w)
            val shift = fx.wordAge * 0.6f
            paint.style = Paint.Style.FILL
            drawIntoCanvas { c ->
                val nc = c.nativeCanvas
                nc.save()
                nc.scale(scale, scale, size.width / 2, size.height / 3)
                val x = (size.width - tw) / 2
                val y = size.height / 3 + base / 3
                // dark pixel shadow under the fill
                paint.shader = null
                paint.color = Color(0xFF000000).copy(alpha = alpha).toArgb()
                nc.drawText(w, x + 4f, y + 4f, paint)
                shaderMatrix.setScale(tw, 1f)
                shaderMatrix.postTranslate(x + shift, 0f)
                shader.setLocalMatrix(shaderMatrix)
                paint.shader = shader
                paint.alpha = (alpha * 255).toInt()
                nc.drawText(w, x, y, paint)
                nc.restore()
            }
            paint.shader = null
        }
    }
}

private fun Float.dpPx(scope: androidx.compose.ui.unit.Density): Float = this * scope.density

/** Short synthesized key sounds: one static AudioTrack per key kind, created lazily, released in release(). */
class TypingSounds {
    private val rate = 22050
    private val tracks = arrayOfNulls<AudioTrack>(4)
    private var failed = false

    fun play(kind: FxKind) {
        if (failed) return
        val i = kind.ordinal
        var t = tracks[i]
        if (t == null) {
            t = try { build(kind) } catch (e: Throwable) { failed = true; return }
            if (t == null) return // not initialized: skip this time, nothing is stored
            tracks[i] = t
        }
        try {
            t.stop()
            t.reloadStaticData()
            t.play()
        } catch (e: Throwable) {
            // one-off failure: drop this track, it is rebuilt on the next press
            try { t.release() } catch (e2: Throwable) { }
            tracks[i] = null
        }
    }

    fun release() {
        for (i in tracks.indices) {
            try { tracks[i]?.release() } catch (e: Throwable) { }
            tracks[i] = null
        }
    }

    private fun build(kind: FxKind): AudioTrack? {
        val pcm = synth(kind)
        val bytes = pcm.size * 2
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        val written = t.write(pcm, 0, pcm.size)
        if (written <= 0 || t.state != AudioTrack.STATE_INITIALIZED) {
            try { t.release() } catch (e: Throwable) { }
            return null
        }
        return t
    }

    /** Chiptune-like tone with attack/decay envelope (no clicks at start or end). */
    private fun synth(kind: FxKind): ShortArray {
        val ms = when (kind) { FxKind.KEY -> 45; FxKind.SPACE -> 70; FxKind.BACK -> 95; FxKind.ENTER -> 140 }
        val n = rate * ms / 1000
        val out = ShortArray(n)
        var phase = 0.0
        val atk = (rate * 0.004).toInt().coerceAtLeast(1)
        val rel = (rate * 0.010).toInt().coerceAtLeast(1)
        for (i in 0 until n) {
            val p = i.toDouble() / n
            val f = when (kind) {
                FxKind.KEY -> 880.0 + 120.0 * (1.0 - p)
                FxKind.SPACE -> 330.0
                FxKind.BACK -> 360.0 - 190.0 * p
                FxKind.ENTER -> if (p < 0.45) 523.0 else 784.0
            }
            phase += 2.0 * PI * f / rate
            val s = sin(phase)
            val sq = if (s >= 0) 1.0 else -1.0
            var env = exp(-4.0 * p)
            if (i < atk) env *= i.toDouble() / atk
            if (i >= n - rel) env *= (n - 1 - i).toDouble() / rel
            val v = (0.7 * s + 0.3 * sq) * env * 0.30
            out[i] = (v * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }
}


/**
 * Shared hook-up of typing effects for any screen with DevKeyboard (developer: @yfeeeee).
 * Create with rememberTypingFxController(), call typed(kind) after a key really changed something,
 * and wrap the content in TypingFxBox(controller) to get shake and particles.
 */
class TypingFxController internal constructor(
    val fx: TypingFxState,
    private val sounds: TypingSounds,
    private val density: Float
) {
    /** Effect and sound for one key (does nothing while effects are off). */
    fun typed(kind: FxKind) {
        if (!TypingFxPrefs.enabled) return
        fx.fire(kind, density)
        if (TypingFxPrefs.sfx) sounds.play(kind)
        // no editor caret on this screen: spawn particles right away at the fallback point
        if (fx.caretFn == null) fx.spawnAt(null)
    }

    /** Runs [action] and fires the effect only if the editor text or cursor really changed. */
    fun track(state: EditorState, kind: FxKind, action: () -> Unit) {
        val t0 = state.text
        val c0 = state.cursor
        action()
        if (state.text != t0 || state.cursor != c0) typed(kind)
    }

    /** Key kind for a typed string: a single space is SPACE, anything else KEY. */
    fun kindOf(t: String): FxKind = if (t == " ") FxKind.SPACE else FxKind.KEY
}

@Composable
fun rememberTypingFxController(): TypingFxController {
    val fx = remember { TypingFxState() }
    val sounds = remember { TypingSounds() }
    val density = LocalDensity.current.density
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    // release audio tracks when the app goes to background; they are rebuilt lazily on the next key press
    DisposableEffect(lifecycle, sounds) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_STOP) sounds.release()
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); sounds.release() }
    }
    return remember(fx, sounds, density) { TypingFxController(fx, sounds, density) }
}

/** Box with shake and particle overlay over [content]. Give it a definite size (weight, height, fillMaxSize). */
@Composable
fun TypingFxBox(
    fxc: TypingFxController,
    modifier: Modifier = Modifier,
    shake: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val fx = fxc.fx
    val on = TypingFxPrefs.enabled
    val edge = with(LocalDensity.current) { 24.dp.toPx() }
    Box(modifier.onSizeChanged { fx.fallback = Offset(it.width * 0.3f, (it.height - edge).coerceAtLeast(0f)) }) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            if (on && shake) { translationX = fx.shakeX(); translationY = fx.shakeY(); fx.frame }
        }) { content() }
        if (on) TypingFxOverlay(fx, Modifier.fillMaxSize())
    }
}
