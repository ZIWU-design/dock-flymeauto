package com.dockbar.tint;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.Log;
import android.view.View;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 底栏轻透 v1.16（实时档位，走广播，不依赖 App 写文件）。
 *
 * v1.15 实车失败的根因：App 是普通第三方 uid，没拿到外部存储运行时权限，
 * 写 /sdcard/Download 直接 EACCES（界面弹「写入浓度失败」），广播压根没发出去。
 * 现在改成：App 只发广播（带 pct 整数），插件自己落盘（SystemUI uid 有 sdcard 写权限）。
 *
 * 只作用于底栏：顶栏同样是 CarSystemBarView，靠屏幕位置过滤。
 */
public final class BarTint {

    private static final String TAG = "DockBarTint";

    private static final String ACTION_CTRL = "com.dockbar.dock.CTRL";
    private static final String ACTION_DIAG = "com.dockbar.dock.DIAG";

    private static final String LEVEL_PATH = "/sdcard/Download/DOCK浓度.txt";
    private static final String DIAG_PATH = "/sdcard/Download/DOCK轻透诊断.txt";

    private static final int BASE_R = 0x20;
    private static final int BASE_G = 0x24;
    private static final int BASE_B = 0x29;
    private static final int DEFAULT_LEVEL = 20;

    private final View mBar;
    private BroadcastReceiver mCtrl;
    private int mPct;

    private BarTint(View bar) {
        mBar = bar;
    }

    public static void install(View bar) {
        if (bar == null) {
            return;
        }
        try {
            BarTint impl = new BarTint(bar);
            impl.schedule();
            impl.listen();
        } catch (Throwable t) {
            Log.w(TAG, "install failed", t);
        }
    }

    private void schedule() {
        mBar.post(new Runnable() {
            public void run() {
                apply("post");
            }
        });
        mBar.postDelayed(new Runnable() {
            public void run() {
                apply("post+1200ms");
            }
        }, 1200L);
    }

    private void listen() {
        try {
            mCtrl = new BroadcastReceiver() {
                public void onReceive(Context context, Intent intent) {
                    if (intent == null) {
                        return;
                    }
                    String cmd = intent.getStringExtra("cmd");
                    if ("level".equals(cmd)) {
                        int p = intent.getIntExtra("pct", 0);
                        if (p > 0) {
                            mPct = Math.max(1, Math.min(100, p));
                            saveLevel(mPct);
                        }
                        apply("cmd=level pct=" + p);
                    } else if ("render".equals(cmd)) {
                        apply("cmd=render");
                    }
                }
            };
            mBar.getContext().registerReceiver(mCtrl,
                    new IntentFilter(ACTION_CTRL));
            diag("listener ready");
        } catch (Throwable t) {
            Log.w(TAG, "listen failed", t);
        }
    }

    private void apply(String why) {
        try {
            int w = mBar.getWidth();
            int h = mBar.getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            int[] loc = new int[2];
            mBar.getLocationOnScreen(loc);
            int screenH = mBar.getResources().getDisplayMetrics().heightPixels;
            // 顶栏贴着 y=0，底栏在屏幕下半部
            if (loc[1] < screenH / 2) {
                return;
            }
            int pct = mPct > 0 ? mPct : readLevel();
            int alpha = Math.round(pct * 255f / 100f);
            mBar.setBackgroundDrawable(new ColorDrawable(
                    Color.argb(alpha, BASE_R, BASE_G, BASE_B)));
            diag(why + " | ok bar=" + w + "x" + h + " @" + loc[0] + "," + loc[1]
                    + " pct=" + pct + " a=" + alpha);
        } catch (Throwable t) {
            diag(why + " | fail " + t.getClass().getSimpleName() + ": " + t.getMessage());
            Log.w(TAG, "apply failed", t);
        }
    }

    /** 浓度来源：插件内存（广播来的）→ 落盘文件 → 默认 20% */
    private int readLevel() {
        try {
            File f = new File(LEVEL_PATH);
            if (f.exists()) {
                BufferedReader br = new BufferedReader(
                        new InputStreamReader(new FileInputStream(f), "UTF-8"));
                String s = br.readLine();
                br.close();
                if (s != null) {
                    int v = Integer.parseInt(s.trim());
                    return Math.max(1, Math.min(100, v));
                }
            }
        } catch (Throwable ignored) {
        }
        return DEFAULT_LEVEL;
    }

    private void saveLevel(int pct) {
        try {
            File f = new File(LEVEL_PATH);
            File dir = f.getParentFile();
            if (dir != null && !dir.exists()) {
                dir.mkdirs();
            }
            FileOutputStream fos = new FileOutputStream(f, false);
            OutputStreamWriter w = new OutputStreamWriter(fos, "UTF-8");
            w.write(String.valueOf(pct));
            w.close();
        } catch (Throwable t) {
            diag("saveLevel fail " + t.getClass().getSimpleName());
        }
    }

    private void diag(String line) {
        String ts = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date());
        String full = ts + "  " + line;
        try {
            FileOutputStream fos = new FileOutputStream(new File(DIAG_PATH), true);
            OutputStreamWriter w = new OutputStreamWriter(fos, "UTF-8");
            w.write(full + "\n");
            w.close();
        } catch (Throwable ignored) {
        }
        try {
            Intent i = new Intent(ACTION_DIAG);
            i.putExtra("line", full);
            mBar.getContext().sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }
}