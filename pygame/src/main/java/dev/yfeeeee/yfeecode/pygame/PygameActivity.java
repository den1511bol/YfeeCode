// YfeeCode pygame prototype — developer: @yfeeeee
package dev.yfeeeee.yfeecode.pygame;

import android.app.PictureInPictureParams;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.util.DisplayMetrics;
import android.util.Rational;
import android.view.View;
import android.view.WindowManager;

import org.libsdl.app.SDLActivity;

import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Method;

/**
 * SDL2 window for a pygame script. Runs in its own process (:pygame, see AndroidManifest), so a hung or crashed game never
 * touches the editor, and "stop" simply kills the process (like BotService does for bots).
 *
 * Flow: SDLActivity -> SDLThread -> libyfeepg.so SDL_main -> runPython() -> Chaquopy -> pg_runner.run(script, log).
 * The Chaquopy classes are used through reflection so this module compiles without the Chaquopy runtime dependency.
 */
public class PygameActivity extends SDLActivity {
    public static final String EXTRA_SCRIPT = "script";
    public static final String EXTRA_LOG = "log";
    public static final String EXTRA_LIB_DIR = "libdir";
    /** "pip": the window enters picture-in-picture by itself (Live Preview); anything else: normal full window. */
    public static final String EXTRA_MODE = "mode";
    /** Path of the restart flag file (restart.json) that pg_runner.py watches for in-process script restarts. */
    public static final String EXTRA_FLAG = "flag";

    // read on SDLThread (getArguments, runPython), written in onCreate
    private static volatile String sScript = "";
    private static volatile String sLog = "";
    private static volatile String sLibDir = "";
    private static volatile String sFlag = "";
    // PiP start: 0 = not wanted, 1 = waiting for the window to shrink, 2 = settled (entered PiP or gave up): runPython waits for it, so the
    // script reads the size of the small window (scripts usually read the display size once at the start)
    private static volatile int sPipState = 0;

    private boolean mPip = false;        // started in PiP mode
    private boolean mStarted = false;    // between onStart and onStop (Activity has no getLifecycle here: no androidx in this module)
    private boolean mPipSeen = false;    // PiP mode really started at least once (only then "leaving it" can mean "closed")
    private boolean mPipTried = false;   // entering PiP is tried once per start (when it fails the window stays full screen)

    @Override
    protected String[] getLibraries() {
        // the last entry is the library with SDL_main (see SDLActivity.getMainSharedObject)
        // order matters: SDL2 first, then the media libraries (NEEDED libSDL2.so of pygame.font/image/mixer is already loaded), then ours
        return new String[] {"SDL2", "SDL2_ttf", "SDL2_image", "SDL2_mixer", "yfeepg"};
    }

    @Override
    protected String[] getArguments() {
        return new String[] {sScript};
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        String script = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_SCRIPT);
        String log = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_LOG);
        String libDir = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_LIB_DIR);
        if (script == null || script.isEmpty()) {
            super.onCreate(savedInstanceState);
            finish();
            return;
        }
        sScript = script;
        sLog = log == null ? "" : log;
        sLibDir = libDir == null ? "" : libDir;
        String flag = getIntent().getStringExtra(EXTRA_FLAG);
        sFlag = flag == null ? "" : flag;
        mPip = "pip".equals(getIntent().getStringExtra(EXTRA_MODE)) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O;
        sPipState = mPip ? 1 : 0;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        super.onCreate(savedInstanceState);
    }

    // ---- picture-in-picture (Live Preview) ----
    // SDL2 on API 24+ pauses the native thread only in onStop (SDLActivity.mHasMultiWindow), not in onPause, and a PiP window is paused but
    // visible: the game keeps drawing in the corner. SDL2 handles the size change itself (surface resize -> SDL_WINDOWEVENT_RESIZED).
    // Touches do not reach a PiP window (view only): a tap shows the system controls, their "expand" button (or a double tap) returns it
    // to full screen, where touches work again.

    @Override
    protected void onResume() {
        super.onResume();
        if (mPip && !mPipTried) {
            mPipTried = true;
            // not in onCreate: the activity must be resumed and have a window; post lets the first frame come first
            View decor = getWindow().getDecorView();
            decor.post(new Runnable() {
                @Override
                public void run() {
                    enterPip();
                }
            });
        }
    }

    @Override
    protected void onStart() {
        mStarted = true;
        super.onStart();
    }

    @Override
    protected void onStop() {
        mStarted = false;
        super.onStop();
    }

    /** Enters PiP; any failure (not allowed, no feature, wrong state) leaves the window full screen. */
    private void enterPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || isFinishing() || isDestroyed()) return;
        try {
            if (!enterPictureInPictureMode(pipParams())) {
                sPipState = 2;
                appendLog(sLog, "[pip] система отказала во входе в окошко, остаюсь на весь экран\n");
            }
        } catch (Throwable t) {
            sPipState = 2;
            appendLog(sLog, "[pip] не удалось войти в окошко, остаюсь на весь экран: " + t + "\n");
        }
    }

    private PictureInPictureParams pipParams() {
        PictureInPictureParams.Builder b = new PictureInPictureParams.Builder().setAspectRatio(pipAspect());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                b.setAutoEnterEnabled(true);      // Home from the full-screen preview shrinks it again
                b.setSeamlessResizeEnabled(true); // the window changes size without a visible jump
            } catch (Throwable ignored) {
            }
        }
        return b.build();
    }

    /** Home / app switch before API 31 (no auto-enter): the preview window shrinks to PiP again. */
    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (mPip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            try {
                if (!isInPictureInPictureMode()) enterPip();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Frame of the PiP window by the orientation of the game window: 9:16 (portrait) or 16:9 (landscape); inside the system limits 1:2.39..2.39:1.
     * The manifest locks the activity to portrait, so today only the 9:16 branch runs; the 16:9 branch is kept correct for the day the lock goes.
     */
    private Rational pipAspect() {
        int w = 0, h = 0;
        try {
            View decor = getWindow().getDecorView();
            w = decor.getWidth();
            h = decor.getHeight();
            if (w <= 0 || h <= 0) {
                DisplayMetrics dm = getResources().getDisplayMetrics();
                w = dm.widthPixels;
                h = dm.heightPixels;
            }
        } catch (Throwable ignored) {
        }
        return (w > h && h > 0) ? new Rational(16, 9) : new Rational(9, 16);
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (isInPictureInPictureMode) sPipState = 2;
        appendLog(sLog, "[pip] " + (isInPictureInPictureMode ? "окошко" : "полный экран") + "\n");
        // PiP left while the activity is no longer started = the user closed the window (X). A screen lock keeps the PiP mode and
        // only stops the activity (no mode change), so it never gets here and the game process stays alive.
        if (!isInPictureInPictureMode && mPip && mPipSeen
                && !mStarted) {
            finish();
        }
        if (isInPictureInPictureMode) mPipSeen = true;
    }

    // Back is handled by SDLActivity.onBackPressed: it honours the hint SDL_ANDROID_TRAP_BACK_BUTTON (off by default,
    // then back closes the window and Python gets QUIT in onDestroy; if the script sets it, back goes to SDL as a key).
    @Override
    protected void onDestroy() {
        // SDLActivity.onDestroy joins SDLThread; if the script ignores QUIT it would hang: kill the process after a short wait
        Thread killer = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException ignored) {
                }
                Process.killProcess(Process.myPid());
            }
        });
        killer.setDaemon(true);
        killer.start();
        try {
            super.onDestroy();
        } finally {
            Process.killProcess(Process.myPid());
        }
    }

    /** Called from libyfeepg.so (SDLThread). Blocks until the script ends. */
    public static void runPython(String script) {
        String log = sLog;
        String flag = sFlag;
        waitForPip();
        try {
            Class<?> pythonCls = Class.forName("com.chaquo.python.Python");
            Class<?> pyObjectCls = Class.forName("com.chaquo.python.PyObject");
            Object py = pythonCls.getMethod("getInstance").invoke(null);
            Method getModule = pythonCls.getMethod("getModule", String.class);
            Method callAttr = pyObjectCls.getMethod("callAttr", String.class, Object[].class);
            // pg_runner.py and pgkit.py are copied to filesDir/pygame by PygameMenuActivity: put that folder on sys.path
            if (!sLibDir.isEmpty()) {
                Object sysPath = pyObjectCls.getMethod("get", Object.class).invoke(getModule.invoke(py, "sys"), "path");
                callAttr.invoke(sysPath, "insert", new Object[] {0, sLibDir});
            }
            // the flag file (may be empty) switches on in-process restarts of the script (Live Preview in PiP)
            callAttr.invoke(getModule.invoke(py, "pg_runner"), "run", new Object[] {script, log, flag.isEmpty() ? null : flag});
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            appendLog(log, "[error] " + c + "\n");
        }
    }

    /** In PiP mode: wait (at most ~3 s) until the window has shrunk, then a little for the surface to settle. SDLThread only. */
    private static void waitForPip() {
        try {
            int n = 0;
            while (sPipState == 1 && n < 120) {
                Thread.sleep(25);
                n++;
            }
            if (sPipState == 2) Thread.sleep(350);
        } catch (InterruptedException ignored) {
        }
    }

    private static void appendLog(String log, String text) {
        if (log == null || log.isEmpty()) return;
        try (FileWriter w = new FileWriter(new File(log), true)) {
            w.write(text);
        } catch (Throwable ignored) {
        }
    }
}
