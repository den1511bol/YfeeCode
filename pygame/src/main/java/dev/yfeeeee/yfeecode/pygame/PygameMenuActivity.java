// YfeeCode pygame prototype — developer: @yfeeeee
package dev.yfeeeee.yfeecode.pygame;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Demo entry point (Settings, Graphics, shown when module :pygame is part of the build): lists the demo scripts from assets,
 * starts one in PygameActivity (process :pygame), stops it (kills the process) and shows the end of the log.
 */
public class PygameMenuActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView logView;
    private File root;
    /** Human readable names of the games from assets/pygame/games (file name without .py -> title). */
    private static final Map<String, String> GAME_TITLES = new HashMap<String, String>();
    static {
        GAME_TITLES.put("snake", "Змейка");
        GAME_TITLES.put("flappy", "Flappy");
        GAME_TITLES.put("platformer", "Платформер");
        GAME_TITLES.put("shooter", "Шутер");
        GAME_TITLES.put("breakout", "Арканоид");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        root = new File(getFilesDir(), "pygame");
        String[] demos;
        String[] games;
        try {
            copyAssets("pygame", root);
            demos = getAssets().list("pygame/demos");
        } catch (Throwable t) {
            demos = new String[0];
        }
        try {
            games = getAssets().list("pygame/games");
        } catch (Throwable t) {
            games = new String[0];
        }
        if (demos == null) demos = new String[0];
        if (games == null) games = new String[0];
        Arrays.sort(demos);
        Arrays.sort(games);

        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad * 2, pad, pad);
        col.setBackgroundColor(Color.rgb(13, 4, 4));

        TextView title = new TextView(this);
        title.setText("Демо Pygame");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        col.addView(title);
        TextView sub = new TextView(this);
        sub.setText("Окно запускается в отдельном процессе. Назад — вернуться, «Стоп» — завершить процесс.");
        sub.setTextColor(Color.rgb(168, 127, 129));
        sub.setPadding(0, pad / 2, 0, pad);
        col.addView(sub);

        for (final String name : demos) {
            if (!name.endsWith(".py")) continue;
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setText(name.substring(0, name.length() - 3).replace('_', ' '));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    start(new File(new File(root, "demos"), name));
                }
            });
            col.addView(b);
        }

        TextView gamesTitle = new TextView(this);
        gamesTitle.setText("Игры");
        gamesTitle.setTextColor(Color.WHITE);
        gamesTitle.setTextSize(20);
        gamesTitle.setPadding(0, pad, 0, pad / 4);
        col.addView(gamesTitle);
        for (final String name : games) {
            if (!name.endsWith(".py")) continue;
            String key = name.substring(0, name.length() - 3);
            String label = GAME_TITLES.get(key);
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setText(label != null ? label : key.replace('_', ' '));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    // cwd of the run = the games folder (files/pygame/games, writable): .save.json of the game is written there
                    start(new File(new File(root, "games"), name));
                }
            });
            col.addView(b);
        }

        Button stop = new Button(this);
        stop.setAllCaps(false);
        stop.setText("Стоп (завершить :pygame)");
        stop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopPygame();
                refreshLog();
            }
        });
        col.addView(stop);

        TextView logTitle = new TextView(this);
        logTitle.setText("Лог");
        logTitle.setTextColor(Color.WHITE);
        logTitle.setPadding(0, pad, 0, pad / 4);
        col.addView(logTitle);
        logView = new TextView(this);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextSize(11);
        logView.setTextColor(Color.rgb(208, 215, 222));
        logView.setGravity(Gravity.START);
        col.addView(logView);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.addView(col);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshLog();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private File logFile() {
        return new File(root, "pygame.log");
    }

    private void start(final File script) {
        try {
            stopPygame();
            // the killed process must really be gone, otherwise the system may attach the new window to the dying one
            waitProcessGone(script, 0);
        } catch (Throwable t) {
            logView.setText("[error] " + t);
        }
    }

    private boolean pygameRunning() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> list = am.getRunningAppProcesses();
            if (list == null) return false;
            for (ActivityManager.RunningAppProcessInfo p : list) {
                if (p.processName != null && p.processName.endsWith(":pygame")) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Polls every 100 ms (up to 3 s) until :pygame is gone, then launches the script. */
    private void waitProcessGone(final File script, final int attempt) {
        if (attempt < 30 && pygameRunning()) {
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    waitProcessGone(script, attempt + 1);
                }
            }, 100);
            return;
        }
        launch(script);
    }

    private void launch(File script) {
        try {
            logFile().delete();
            Intent i = new Intent(this, PygameActivity.class);
            i.putExtra(PygameActivity.EXTRA_SCRIPT, script.getAbsolutePath());
            i.putExtra(PygameActivity.EXTRA_LOG, logFile().getAbsolutePath());
            i.putExtra(PygameActivity.EXTRA_LIB_DIR, root.getAbsolutePath());
            startActivity(i);
        } catch (Throwable t) {
            logView.setText("[error] " + t);
        }
    }

    /** Stop = kill the :pygame process (the same way BotService stops the :bot process). */
    private void stopPygame() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> list = am.getRunningAppProcesses();
            if (list == null) return;
            for (ActivityManager.RunningAppProcessInfo p : list) {
                if (p.processName != null && p.processName.endsWith(":pygame")) Process.killProcess(p.pid);
            }
        } catch (Throwable ignored) {
        }
    }

    private void refreshLog() {
        String text = "(лог пуст)";
        try {
            File f = logFile();
            if (f.isFile() && f.length() > 0) {
                try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
                    int n = (int) Math.min(r.length(), 3000);
                    byte[] buf = new byte[n];
                    r.seek(r.length() - n);
                    r.readFully(buf);
                    text = new String(buf, "UTF-8");
                }
            }
        } catch (Throwable t) {
            text = "[error] " + t;
        }
        logView.setText(text);
    }

    private void copyAssets(String assetPath, File dest) throws Exception {
        AssetManager am = getAssets();
        String[] children = am.list(assetPath);
        if (children != null && children.length > 0) {
            dest.mkdirs();
            for (String c : children) copyAssets(assetPath + "/" + c, new File(dest, c));
            return;
        }
        try (InputStream in = am.open(assetPath); OutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }
}
