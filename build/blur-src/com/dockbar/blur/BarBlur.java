package com.dockbar.blur;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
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
 * 底栏毛玻璃 v2.3（软件实现，不依赖 SurfaceFlinger 背景模糊）。
 *
 * v2.2 实车失败的根因：底图要靠 App 抓图写到 /sdcard/Download/DOCK底图.png，
 * 但 App 是普通第三方 uid（10052），没有外部存储运行时权限 → 写不进去 →
 * 插件只能退回系统壁纸；而桌面是动态壁纸（com.flyme.auto.wallpaperlauncher），
 * WallpaperManager 只能拿到那张默认紫色壁纸 → 底栏一直是紫的。
 *
 * v2.3 改成：App 抓完图后把「缩到 1/4 的 JPEG 字节」直接塞进广播发过来，
 * 插件解码、放大回屏幕尺寸、裁底栏条、模糊、叠浓度色。控制通道不落盘、不要权限。
 * 插件仍然会把底图存一份到 /sdcard/Download/DOCK底图.png（SystemUI uid 能写），
 * 供冷启动复用和排查。
 *
 * 只作用于底栏：顶栏同样是 CarSystemBarView，靠屏幕位置过滤。
 */
public final class BarBlur {

    private static final String TAG = "DockBarBlur";

    private static final String ACTION_CTRL = "com.dockbar.dock.CTRL";
    private static final String ACTION_DIAG = "com.dockbar.dock.DIAG";
    private static final String ACTION_RESULT = "com.dockbar.dock.RESULT";

    /** 底图缓存（插件自己写自己读，冷启动复用） */
    private static final String SHOT_PATH = "/sdcard/Download/DOCK底图.png";
    private static final String LEVEL_PATH = "/sdcard/Download/DOCK浓度.txt";
    private static final String DIAG_PATH = "/sdcard/Download/DOCK毛玻璃诊断.txt";

    private static final int DOWNSCALE = 4;
    private static final int RADIUS = 4;
    private static final int PASSES = 3;
    private static final int DEFAULT_LEVEL = 20;

    private final View mBar;
    private BroadcastReceiver mCtrl;
    private boolean mHidden;
    private int mPct;
    /** 广播送来的底图（已放大到屏幕尺寸） */
    private Bitmap mShot;

    private BarBlur(View bar) {
        mBar = bar;
    }

    public static void install(View bar) {
        if (bar == null) {
            return;
        }
        try {
            BarBlur impl = new BarBlur(bar);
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
                    if ("hide".equals(cmd)) {
                        mHidden = true;
                        mBar.setBackground(null);
                        diag("cmd=hide");
                    } else if ("render".equals(cmd)) {
                        mHidden = false;
                        apply("cmd=render");
                    } else if ("level".equals(cmd)) {
                        int p = intent.getIntExtra("pct", 0);
                        if (p > 0) {
                            mPct = Math.max(1, Math.min(100, p));
                            saveLevel(mPct);
                        }
                        apply("cmd=level pct=" + p);
                    } else if ("shot".equals(cmd)) {
                        int p = intent.getIntExtra("pct", 0);
                        if (p > 0) {
                            mPct = Math.max(1, Math.min(100, p));
                            saveLevel(mPct);
                        }
                        onShot(intent.getByteArrayExtra("jpg"));
                    }
                }
            };
            mBar.getContext().registerReceiver(mCtrl, new IntentFilter(ACTION_CTRL));
            diag("listener ready");
        } catch (Throwable t) {
            Log.w(TAG, "listen failed", t);
            diag("listen fail " + t.getClass().getSimpleName());
        }
    }

    /** App 把 1/4 缩放的 JPEG 塞广播送过来，这里解码成整屏底图再跑老流程 */
    private void onShot(byte[] jpg) {
        try {
            if (jpg == null || jpg.length == 0) {
                diag("shot: empty payload");
                result("抓图失败：没有收到图像数据");
                mHidden = false;
                apply("after-empty-shot");
                return;
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap small = BitmapFactory.decodeByteArray(jpg, 0, jpg.length, o);
            if (small == null) {
                diag("shot: decode null (" + jpg.length + "B)");
                result("抓图失败：图像解码失败");
                mHidden = false;
                apply("after-bad-shot");
                return;
            }
            int sw = mBar.getResources().getDisplayMetrics().widthPixels;
            int sh = mBar.getResources().getDisplayMetrics().heightPixels;
            Bitmap full = Bitmap.createScaledBitmap(small, sw, sh, true);
            if (full != small) {
                small.recycle();
            }
            if (mShot != null && mShot != full) {
                mShot.recycle();
            }
            mShot = full;
            mHidden = false;
            saveShot(full);
            diag("shot: ok " + jpg.length + "B -> " + sw + "x" + sh);
            apply("after-shot");
            result("底图已更新，底栏按当前壁纸重算");
        } catch (Throwable t) {
            diag("shot fail " + t.getClass().getSimpleName() + ": " + t.getMessage());
            result("抓图失败：" + t.getClass().getSimpleName());
            mHidden = false;
            apply("after-shot-error");
        }
    }

    private void apply(String why) {
        try {
            if (mHidden) {
                return;
            }
            int w = mBar.getWidth();
            int h = mBar.getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            int[] loc = new int[2];
            mBar.getLocationOnScreen(loc);
            int screenW = mBar.getResources().getDisplayMetrics().widthPixels;
            int screenH = mBar.getResources().getDisplayMetrics().heightPixels;
            if (loc[1] < screenH / 2) {
                return;
            }

            Bitmap src = mShot;
            String from = "broadcast";
            if (src == null || src.isRecycled()) {
                src = loadShot(screenW, screenH);
                from = "file";
            }
            if (src == null) {
                diag(why + " | no source, keep original");
                return;
            }

            Bitmap out = render(src, w, h, loc[0], loc[1]);
            if (out == null) {
                diag(why + " | render null");
                return;
            }
            mBar.setBackgroundDrawable(new BitmapDrawable(mBar.getResources(), out));
            diag(why + " | ok src=" + from + " bar=" + w + "x" + h + " @" + loc[0] + "," + loc[1]
                    + " pct=" + levelPercent());
        } catch (Throwable t) {
            diag(why + " | fail " + t.getClass().getSimpleName() + ": " + t.getMessage());
            Log.w(TAG, "apply failed", t);
        }
    }

    private void saveShot(Bitmap b) {
        try {
            File f = new File(SHOT_PATH);
            File dir = f.getParentFile();
            if (dir != null && !dir.exists()) {
                dir.mkdirs();
            }
            FileOutputStream os = new FileOutputStream(f, false);
            b.compress(Bitmap.CompressFormat.PNG, 100, os);
            os.flush();
            os.close();
            diag("shot saved " + (f.length() / 1024) + "KB");
        } catch (Throwable t) {
            diag("saveShot fail " + t.getClass().getSimpleName());
        }
    }

    private Bitmap loadShot(int sw, int sh) {
        try {
            File f = new File(SHOT_PATH);
            if (!f.exists() || f.length() == 0) {
                return null;
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (b == null) {
                return null;
            }
            if (b.getWidth() != sw || b.getHeight() != sh) {
                Bitmap s = Bitmap.createScaledBitmap(b, sw, sh, true);
                if (s != b) {
                    b.recycle();
                }
                return s;
            }
            return b;
        } catch (Throwable t) {
            diag("loadShot fail " + t.getClass().getSimpleName());
            return null;
        }
    }

    private Bitmap render(Bitmap full, int w, int h, int sx, int sy) {
        int fw = full.getWidth();
        int fh = full.getHeight();
        if (w > fw || h > fh) {
            return null;
        }
        int x = sx;
        int y = sy;
        if (x < 0) x = 0;
        if (y < 0) y = 0;
        if (x + w > fw) x = Math.max(0, fw - w);
        if (y + h > fh) y = Math.max(0, fh - h);

        Bitmap strip = Bitmap.createBitmap(full, x, y, w, h);
        Bitmap blurred = blur(strip);
        strip.recycle();

        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas oc = new Canvas(out);
        oc.drawBitmap(blurred, 0, 0, null);
        blurred.recycle();

        int pct = levelPercent();
        int alpha = Math.max(0, Math.min(255, Math.round(pct * 255f / 100f)));
        Paint p = new Paint();
        p.setColor((alpha << 24) | 0x202429);
        oc.drawRect(0, 0, w, h, p);
        int edgeA = Math.max(0x18, 0x46 - alpha / 6);
        p.setColor(Color.argb(edgeA, 0xFF, 0xFF, 0xFF));
        oc.drawRect(0, 0, w, Math.max(1.5f, h * 0.014f), p);
        return out;
    }

    private int levelPercent() {
        if (mPct > 0) {
            return mPct;
        }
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

    private static Bitmap blur(Bitmap src) {
        int dw = Math.max(1, src.getWidth() / DOWNSCALE);
        int dh = Math.max(1, src.getHeight() / DOWNSCALE);
        Bitmap small = Bitmap.createScaledBitmap(src, dw, dh, true);

        int n = dw * dh;
        int[] a = new int[n];
        int[] b = new int[n];
        small.getPixels(a, 0, dw, 0, 0, dw, dh);
        small.recycle();

        for (int i = 0; i < PASSES; i++) {
            boxHorizontal(a, b, dw, dh, RADIUS);
            boxVertical(b, a, dw, dh, RADIUS);
        }

        Bitmap tmp = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888);
        tmp.setPixels(a, 0, dw, 0, 0, dw, dh);
        Bitmap out = Bitmap.createScaledBitmap(tmp, src.getWidth(), src.getHeight(), true);
        tmp.recycle();
        return out;
    }

    private static void boxHorizontal(int[] src, int[] dst, int w, int h, int r) {
        int div = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int base = y * w;
            int rs = 0, gs = 0, bs = 0;
            for (int i = -r; i <= r; i++) {
                int ci = i < 0 ? 0 : (i >= w ? w - 1 : i);
                int px = src[base + ci];
                rs += (px >> 16) & 0xFF;
                gs += (px >> 8) & 0xFF;
                bs += px & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                dst[base + x] = 0xFF000000 | ((rs / div) << 16) | ((gs / div) << 8) | (bs / div);
                int co = x - r;
                int ci = x + r + 1;
                if (co < 0) co = 0;
                if (co >= w) co = w - 1;
                if (ci < 0) ci = 0;
                if (ci >= w) ci = w - 1;
                int po = src[base + co];
                int pin = src[base + ci];
                rs += ((pin >> 16) & 0xFF) - ((po >> 16) & 0xFF);
                gs += ((pin >> 8) & 0xFF) - ((po >> 8) & 0xFF);
                bs += (pin & 0xFF) - (po & 0xFF);
            }
        }
    }

    private static void boxVertical(int[] src, int[] dst, int w, int h, int r) {
        int div = 2 * r + 1;
        for (int x = 0; x < w; x++) {
            int rs = 0, gs = 0, bs = 0;
            for (int i = -r; i <= r; i++) {
                int ci = i < 0 ? 0 : (i >= h ? h - 1 : i);
                int px = src[ci * w + x];
                rs += (px >> 16) & 0xFF;
                gs += (px >> 8) & 0xFF;
                bs += px & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = 0xFF000000 | ((rs / div) << 16) | ((gs / div) << 8) | (bs / div);
                int ro = y - r;
                int ri = y + r + 1;
                if (ro < 0) ro = 0;
                if (ro >= h) ro = h - 1;
                if (ri < 0) ri = 0;
                if (ri >= h) ri = h - 1;
                int po = src[ro * w + x];
                int pin = src[ri * w + x];
                rs += ((pin >> 16) & 0xFF) - ((po >> 16) & 0xFF);
                gs += ((pin >> 8) & 0xFF) - ((po >> 8) & 0xFF);
                bs += (pin & 0xFF) - (po & 0xFF);
            }
        }
    }

    private void result(String msg) {
        try {
            Intent i = new Intent(ACTION_RESULT);
            i.putExtra("msg", msg);
            mBar.getContext().sendBroadcast(i);
        } catch (Throwable ignored) {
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