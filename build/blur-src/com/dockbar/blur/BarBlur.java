package com.dockbar.blur;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/**
 * 底栏毛玻璃 v2.4（自抓底图版）。
 *
 * v2.2 失败：App 写 /sdcard 无权限 → 没底图 → 退回 WallpaperManager → 动态壁纸只能拿到默认紫图。
 * v2.3 改成 App 抓图走广播，但还是要用户在 App 里点按钮，且抓的是「App 自己在前台」的画面。
 * v2.4 换成插件自己抓：注入代码本来就跑在 SystemUI 进程（uid 1000，持 READ_FRAME_BUFFER），
 * 直接问 SurfaceFlinger 要一帧，不需要 App、不需要存储权限、不受 1MB binder 限制。
 *
 * 抓图三条路，按顺序试，日志里会写用的是哪条：
 *   1) 反射 android.view.SurfaceControl.screenshot(...)   —— API 28 就有，进程内有权限即可
 *   2) Runtime.exec("/system/bin/screencap -p") 读 stdout  —— AOSP 标准二进制
 *   3) App 广播送来的 jpg 字节 / 上次落盘的底图          —— 老路子，兜底
 *
 * 抓图瞬间把底栏背景置空约 90ms，这样截到的是「底栏后面真正的壁纸」，而不是它自己。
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

    /** 模糊：先缩 1/8，再跑 4 遍盒式（等效半径约为半径的 8*R*sqrt(4/3)） */
    private static final int DOWNSCALE = 8;
    private static final int RADIUS = 5;
    private static final int PASSES = 4;

    private static final int DEFAULT_LEVEL = 20;
    /** 底栏底色（Flyme 的 #202429），浓度直接当 alpha */
    private static final int BASE_COLOR = 0x202429;

    private final View mBar;
    private BroadcastReceiver mCtrl;
    private BroadcastReceiver mWall;
    private boolean mHidden;
    private int mPct;
    /** 抓到的整屏底图 */
    private Bitmap mShot;
    private long mLastCaptureAt;
    private boolean mCapturing;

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
                captureAndApply("post", false);
            }
        });
        mBar.postDelayed(new Runnable() {
            public void run() {
                captureAndApply("post+2500ms", false);
            }
        }, 2500L);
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
                        captureAndApply("cmd=render", true);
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
                        byte[] jpg = intent.getByteArrayExtra("jpg");
                        if (jpg != null && jpg.length > 0) {
                            onShotPayload(jpg);
                        }
                        // 不管 App 有没有给图，插件自己重抓一次（这才是 v2.4 的主路径）
                        captureAndApply("cmd=shot", true);
                    }
                }
            };
            mBar.getContext().registerReceiver(mCtrl, new IntentFilter(ACTION_CTRL));

            // 换壁纸就重抓（动态壁纸/轮播未必发这个广播，但发了就赚到）
            mWall = new BroadcastReceiver() {
                public void onReceive(Context context, Intent intent) {
                    diag("wallpaper changed -> recapture");
                    captureAndApply("wallpaper", true);
                }
            };
            IntentFilter wf = new IntentFilter("android.intent.action.WALLPAPER_CHANGED");
            mBar.getContext().registerReceiver(mWall, wf);
            diag("listener ready (v2.4 selfcap)");
        } catch (Throwable t) {
            Log.w(TAG, "listen failed", t);
            diag("listen fail " + t.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------ 抓图

    /**
     * 抓一帧整屏，抓完重画底栏。
     *
     * @param force 忽略 3 秒节流
     */
    private void captureAndApply(final String why, boolean force) {
        int sw = mBar.getResources().getDisplayMetrics().widthPixels;
        int sh = mBar.getResources().getDisplayMetrics().heightPixels;
        if (sw <= 0 || sh <= 0) {
            diag(why + " | bad metrics");
            return;
        }
        if (mCapturing) {
            diag(why + " | busy, skip");
            return;
        }
        if (!force && System.currentTimeMillis() - mLastCaptureAt < 3000) {
            diag(why + " | throttled");
            return;
        }
        mCapturing = true;
        mLastCaptureAt = System.currentTimeMillis();

        final Drawable saved = mBar.getBackground();
        // 先把底栏自己的背景摘掉，截到的才是它后面的壁纸
        mBar.setBackground(null);
        mBar.postDelayed(new Runnable() {
            public void run() {
                new Thread(new Runnable() {
                    public void run() {
                        Bitmap full = null;
                        String how = "-";
                        try {
                            full = shotBySurfaceControl();
                            if (full != null) {
                                how = "surfacecontrol";
                            }
                        } catch (Throwable t) {
                            diag("cap sc fail " + t.getClass().getSimpleName()
                                    + (t.getMessage() == null ? "" : ": " + t.getMessage()));
                        }
                        if (full == null) {
                            try {
                                full = shotByScreencap();
                                if (full != null) {
                                    how = "screencap";
                                }
                            } catch (Throwable t) {
                                diag("cap exec fail " + t.getClass().getSimpleName()
                                        + (t.getMessage() == null ? "" : ": " + t.getMessage()));
                            }
                        }
                        final Bitmap got = full;
                        final String mode = how;
                        mBar.post(new Runnable() {
                            public void run() {
                                mCapturing = false;
                                if (saved != null) {
                                    mBar.setBackgroundDrawable(saved);
                                }
                                if (got == null) {
                                    diag(why + " | capture fail, fallback to cached");
                                    result("自抓底图失败，用缓存的底图");
                                    apply(why + " | fallback");
                                    return;
                                }
                                replaceShot(got);
                                saveShot(got);
                                diag(why + " | capture ok via " + mode
                                        + " " + got.getWidth() + "x" + got.getHeight());
                                apply(why + " | cap=" + mode);
                            }
                        });
                    }
                }).start();
            }
        }, 90L);
    }

    /** 路 1：SurfaceControl.screenshot（API 28 隐藏静态方法，靠反射） */
    private Bitmap shotBySurfaceControl() throws Exception {
        int sw = mBar.getResources().getDisplayMetrics().widthPixels;
        int sh = mBar.getResources().getDisplayMetrics().heightPixels;
        int rot = 0;
        try {
            if (mBar.getDisplay() != null) {
                rot = mBar.getDisplay().getRotation();
            }
        } catch (Throwable ignored) {
        }
        Class<?> cls = Class.forName("android.view.SurfaceControl");
        Rect crop = new Rect(0, 0, sw, sh);
        try {
            Method m = cls.getMethod("screenshot", Rect.class, int.class, int.class, int.class);
            return (Bitmap) m.invoke(null, crop, sw, sh, rot);
        } catch (NoSuchMethodException e) {
            Method m = cls.getMethod("screenshot", Rect.class, int.class, int.class,
                    int.class, int.class);
            return (Bitmap) m.invoke(null, crop, sw, sh, rot, 0);
        }
    }

    /** 路 2：直接跑系统的 screencap，读它的 stdout（继承 SystemUI 的 uid=1000） */
    private Bitmap shotByScreencap() throws Exception {
        Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/screencap", "-p"});
        Bitmap b;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            b = BitmapFactory.decodeStream(p.getInputStream(), null, o);
        } finally {
            try {
                p.getErrorStream().close();
            } catch (Throwable ignored) {
            }
            try {
                p.waitFor();
            } catch (Throwable ignored) {
            }
        }
        return b;
    }

    /** 路 3：App 广播送来的 1/4 JPEG */
    private void onShotPayload(byte[] jpg) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap small = BitmapFactory.decodeByteArray(jpg, 0, jpg.length, o);
            if (small == null) {
                diag("payload: decode null (" + jpg.length + "B)");
                return;
            }
            int sw = mBar.getResources().getDisplayMetrics().widthPixels;
            int sh = mBar.getResources().getDisplayMetrics().heightPixels;
            Bitmap full = Bitmap.createScaledBitmap(small, sw, sh, true);
            if (full != small) {
                small.recycle();
            }
            replaceShot(full);
            saveShot(full);
            diag("payload: ok " + jpg.length + "B -> " + sw + "x" + sh);
        } catch (Throwable t) {
            diag("payload fail " + t.getClass().getSimpleName());
        }
    }

    private void replaceShot(Bitmap b) {
        if (mShot != null && mShot != b && !mShot.isRecycled()) {
            mShot.recycle();
        }
        mShot = b;
    }

    // ------------------------------------------------------------------ 渲染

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
            String from = "captured";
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

    private Bitmap render(Bitmap full, int w, int h, int sx, int sy) {
        int fw = full.getWidth();
        int fh = full.getHeight();
        if (w > fw || h > fh) {
            return null;
        }
        int x = Math.max(0, Math.min(sx, fw - w));
        int y = Math.max(0, Math.min(sy, fh - h));

        Bitmap strip = Bitmap.createBitmap(full, x, y, w, h);
        Bitmap blurred = blur(strip);
        strip.recycle();

        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas oc = new Canvas(out);
        oc.drawBitmap(blurred, 0, 0, null);
        blurred.recycle();

        int pct = levelPercent();
        int alpha = Math.max(0, Math.min(255, Math.round(pct * 255f / 100f)));

        // 1) 主色调：Flyme 的 #202429，浓度当 alpha
        Paint p = new Paint();
        p.setColor((alpha << 24) | BASE_COLOR);
        oc.drawRect(0, 0, w, h, p);

        // 2) 一点点提亮，玻璃后面不该是灰的
        p.setColor(Color.argb(Math.max(6, 20 - alpha / 12), 0xFF, 0xFF, 0xFF));
        oc.drawRect(0, 0, w, h, p);

        // 3) 顶部内高光：1.5px 实线 + 往下 10px 渐隐，制造玻璃厚度
        float line = Math.max(1.5f, h * 0.013f);
        p.setColor(Color.argb(0x5A, 0xFF, 0xFF, 0xFF));
        oc.drawRect(0, 0, w, line, p);
        int fade = Math.max(6, Math.round(h * 0.09f));
        p.setShader(new LinearGradient(0, 0, 0, fade,
                Color.argb(0x30, 0xFF, 0xFF, 0xFF), Color.TRANSPARENT, Shader.TileMode.CLAMP));
        oc.drawRect(0, 0, w, fade, p);
        p.setShader(null);

        // 4) 底部内阴影：让底栏压得住屏幕边缘
        int shadow = Math.max(8, Math.round(h * 0.12f));
        p.setShader(new LinearGradient(0, h - shadow, 0, h,
                Color.TRANSPARENT, Color.argb(0x1C, 0x00, 0x00, 0x00), Shader.TileMode.CLAMP));
        oc.drawRect(0, h - shadow, w, h, p);
        p.setShader(null);

        // 5) 极细描边（只画上边，左右下贴边没必要）
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f);
        p.setColor(Color.argb(0x22, 0x00, 0x00, 0x00));
        oc.drawRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, p);
        p.setStyle(Paint.Style.FILL);

        // 6) 抖一点噪点，防止大面积渐变出现色带
        dither(out, w, h);

        return out;
    }

    /** 极轻的噪点：±2 灰阶，肉眼看不见，但能压掉 banding */
    private void dither(Bitmap bmp, int w, int h) {
        try {
            int[] px = new int[w * h];
            bmp.getPixels(px, 0, w, 0, 0, w, h);
            Random r = new Random(7);
            for (int i = 0; i < px.length; i++) {
                int c = px[i];
                int n = r.nextInt(5) - 2;
                int a = (c >>> 24) & 0xFF;
                int rr = clamp(((c >> 16) & 0xFF) + n);
                int gg = clamp(((c >> 8) & 0xFF) + n);
                int bb = clamp((c & 0xFF) + n);
                px[i] = (a << 24) | (rr << 16) | (gg << 8) | bb;
            }
            bmp.setPixels(px, 0, w, 0, 0, w, h);
        } catch (Throwable ignored) {
        }
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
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

    // ------------------------------------------------------------------ 落盘/日志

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