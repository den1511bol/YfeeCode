// YfeeCode pygame prototype — developer: @yfeeeee
package dev.yfeeeee.yfeecode.pygame;

import android.os.Bundle;
import android.os.Process;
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

    // read on SDLThread (getArguments, runPython), written in onCreate
    private static volatile String sScript = "";
    private static volatile String sLog = "";
    private static volatile String sLibDir = "";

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
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        super.onCreate(savedInstanceState);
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
            callAttr.invoke(getModule.invoke(py, "pg_runner"), "run", new Object[] {script, log});
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            appendLog(log, "[error] " + c + "\n");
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
