package com.dockbar.dock;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.app.WallpaperManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    private static final String PLUGIN = "com.flyme.auto.systemuiplugin";
    private static final int SRC_VERSION_CODE = 26091070;
    /** 毛玻璃（v2.x）为 true；轻透实时版（v1.15）为 false：不抓底图、不显示毛玻璃诊断 */
    private static final boolean BLUR_ON = true;
    private static final String ACTION_RESULT = "com.dockbar.dock.INSTALL_RESULT";
    private static final String KEY_AGREED = "agreed_v1";

    private static final int C_BG_TOP = 0xFF0A0E13;
    private static final int C_BG_BOTTOM = 0xFF111A25;
    private static final int C_CARD = 0xFF151B25;
    private static final int C_STROKE = 0xFF222C3A;
    private static final int C_TXT = 0xFFE9F0F7;
    private static final int C_TXT2 = 0xFF9AAABF;
    private static final int C_MUTED = 0xFF6C7A8E;
    private static final int C_ACCENT = 0xFF65B5F0;
    private static final int C_CHIP = 0xFF1B2331;
    private static final int C_ACCENT_SOFT = 0xFF16233B;

    // 档位：{百分比, 名称, 说明}；内置包名 = b + 百分比 + .apk
    private static final String[][] LEVELS = {
            {"5", "极轻", "几乎完全复原，只剩一点影子"},
            {"10", "很轻", "桌面几乎复原，只留一层薄纱"},
            {"20", "轻透", "桌面颜色透得出，图标依然清楚"},
            {"80", "接近原厂", "几乎原厂浓度，仅轻微通透"}
    };

    private String assetOf(int idx) {
        return "b" + LEVELS[idx][0] + ".apk";
    }

    private TextView checkText;
    private TextView statusText;
    private boolean statusBusy = false;
    private TextView descText;
    private TextView installBtn;
    private TextView grabBtn;
    private String lastGrabError = "-";
    private String lastGrabResult = "-";
    private DockPreview bigPreview;
    private final TextView[] chipViews = new TextView[LEVELS.length];
    private int selectedIndex = 1;
    private int currentLevel = -1;
    private int lastBottomInset = -1;
    private float uiScale = 1f;
    private float contentRatio = 0.88f;
    private boolean autoSelected = false;
    private String beforeInstallVer = null;
    private boolean verifyingInstall = false;

    private BroadcastReceiver resultReceiver;
    private BroadcastReceiver diagReceiver;
    /** 插件回传的日志（插件进程写文件、App 这边没存储权限，所以走广播） */
    private final List<String> diagLines = new ArrayList<>();
    private String pluginResult = null;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        android.util.DisplayMetrics dm0 = getResources().getDisplayMetrics();
        float wDp = dm0.widthPixels / dm0.density;
        float hDp = dm0.heightPixels / dm0.density;
        uiScale = Math.max(0.85f, Math.min(1.45f, Math.min(wDp / 1000f, hDp / 640f)));

        Window w = getWindow();
        w.setStatusBarColor(C_BG_TOP);
        w.setNavigationBarColor(C_BG_BOTTOM);
        setContentView(buildRoot());
        registerResultReceiver();
        registerDiagReceiver();
        if (!agreed()) {
            showDisclaimer();
        }
        refreshCheck();
        ui.postDelayed(new Runnable() {
            public void run() {
                pushLevelOnStart();
            }
        }, 800L);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshCheck();
    }

    @Override
    protected void onDestroy() {
        if (resultReceiver != null) {
            try {
                unregisterReceiver(resultReceiver);
            } catch (Throwable ignored) {
            }
            resultReceiver = null;
        }
        if (diagReceiver != null) {
            try {
                unregisterReceiver(diagReceiver);
            } catch (Throwable ignored) {
            }
            diagReceiver = null;
        }
        super.onDestroy();
    }

    // ---------------- 基础绘制 ----------------

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v * uiScale,
                getResources().getDisplayMetrics());
    }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private GradientDrawable round(int color, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable g = round(color, radiusDp);
        g.setStroke(dp(strokeDp), strokeColor);
        return g;
    }

    private TextView label(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size * uiScale);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        t.setLineSpacing(dp(4), 1f);
        return t;
    }

    private TextView chip(String s, int bgColor, int textColor, float size) {
        TextView t = label(s, size, textColor, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        t.setBackground(round(bgColor, 20));
        return t;
    }

    private int alphaOf(String percent) {
        return Math.round(255f * Integer.parseInt(percent) / 100f);
    }

    // ---------------- 布局 ----------------

    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{C_BG_TOP, C_BG_BOTTOM}));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);

        FrameLayout wrap = new FrameLayout(this);
        wrap.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        View fade = new View(this);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xFF101822, 0x00101822}));
        fade.setClickable(false);
        fade.setFocusable(false);
        wrap.addView(fade, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(14), Gravity.BOTTOM));

        root.addView(wrap, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(3), dp(20), dp(1));

        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setGravity(Gravity.CENTER_HORIZONTAL);
        int screenWpx = getResources().getDisplayMetrics().widthPixels;
        int contentW = (int) (screenWpx * contentRatio);
        int hardMax = screenWpx - dp(36);
        if (contentW > hardMax) {
            contentW = hardMax;
        }
        holder.addView(new View(this), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        holder.addView(content, new LinearLayout.LayoutParams(
                contentW, LinearLayout.LayoutParams.WRAP_CONTENT));
        holder.addView(new View(this), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        scroll.addView(holder, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.MATCH_PARENT));

        content.addView(buildHeader());
        content.addView(buildCheckCard());
        content.addView(sectionLabel("选择底栏浓度"));
        content.addView(buildSelectCard());

        TextView note = label("", 11, C_MUTED, false);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = dp(8);
        noteLp.leftMargin = dp(2);
        noteLp.rightMargin = dp(2);
        content.addView(note, noteLp);

        // 底部固定操作区
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(24), dp(2), dp(24), dp(4));
        LinearLayout.LayoutParams bottomLp = new LinearLayout.LayoutParams(
                contentW, LinearLayout.LayoutParams.WRAP_CONTENT);
        bottomLp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(bottom, bottomLp);

        statusText = label("", 11.5f, C_TXT2, false);
        statusText.setMaxLines(2);
        statusText.setLines(2);
        statusText.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.bottomMargin = dp(6);
        stLp.leftMargin = dp(2);
        stLp.rightMargin = dp(2);
        bottom.addView(statusText, stLp);

        installBtn = buildInstallButton();
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ibLp.bottomMargin = dp(6);
        bottom.addView(installBtn, ibLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        TextView restore = new TextView(this);
        restore.setText("还原原厂");
        restore.setTextSize(14 * uiScale);
        restore.setTextColor(0xFFC6D2E2);
        restore.setGravity(Gravity.CENTER);
        restore.setTypeface(Typeface.DEFAULT_BOLD);
        restore.setBackground(round(0xFF1C232E, 12, C_STROKE, 1));
        restore.setHeight(dp(38));
        restore.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                doRestore();
            }
        });
        actions.addView(restore, new LinearLayout.LayoutParams(dp(150), LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView hint = label("只覆盖插件更新层不改系统文件 · 装完长按 OK 键 10 秒以上重启生效", 11.5f, C_TXT2, false);
        hint.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        hintLp.leftMargin = dp(14);
        actions.addView(hint, hintLp);

        bottom.addView(actions, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        root.setPadding(0, 0, 0, dp(10));
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                int b = 0;
                try {
                    b = insets.getSystemWindowInsetBottom();
                } catch (Throwable ignored) {
                }
                int pad = b > 0 ? b + dp(4) : dp(10);
                if (pad != lastBottomInset) {
                    lastBottomInset = pad;
                    v.setPadding(0, 0, 0, pad);
                }
                return insets;
            }
        });

        selectLevel(selectedIndex);
        setStatus("");
        return root;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        topRow.addView(label("DOCK 底栏", 20, C_TXT, true));

        String selfVer = "v?";
        try {
            PackageInfo spi = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (spi.versionName != null) {
                selfVer = "v" + spi.versionName;
            }
        } catch (Throwable ignored) {
        }
        TextView ver = chip(selfVer, C_CHIP, C_MUTED, 10);
        LinearLayout.LayoutParams verLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        verLp.leftMargin = dp(10);
        topRow.addView(ver, verLp);

        header.addView(topRow);

        TextView sub = label("25 款星瑞 Flyme Auto 2.3", 12, C_MUTED, false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(6);
        header.addView(sub, subLp);

        return header;
    }

    private View sectionLabel(String s) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        lp.bottomMargin = dp(9);

        View bar = new View(this);
        bar.setBackground(round(C_ACCENT, 2));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(3), dp(13));
        barLp.rightMargin = dp(8);
        row.addView(bar, barLp);
        row.addView(label(s, 13, C_TXT2, true));

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return wrapper;
    }

    private TextView buildInstallButton() {
        TextView b = label("", 15, 0xFF0B1220, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(C_ACCENT, 14));
        b.setHeight(dp(38));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startInstall(assetOf(selectedIndex), LEVELS[selectedIndex][0]);
            }
        });
        b.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                v.setAlpha(e.getAction() == MotionEvent.ACTION_DOWN ? 0.78f : 1f);
                return false;
            }
        });
        return b;
    }

    private View buildCheckCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(C_CARD, 16, C_STROKE, 1));
        card.setPadding(dp(16), dp(8), dp(16), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        card.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label("车机自检", 12, C_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView diagBtn = chip("诊断", C_CHIP, C_TXT2, 12.5f);
        diagBtn.setPadding(dp(16), dp(6), dp(16), dp(6));
        diagBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showDiag();
            }
        });
        head.addView(diagBtn);
        card.addView(head);

        checkText = label("正在读取…", 12.5f, C_TXT, false);
        checkText.setMinLines(3);
        LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        checkLp.topMargin = dp(7);
        card.addView(checkText, checkLp);

        return card;
    }

    private View buildSelectCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(C_CARD, 16, C_STROKE, 1));
        card.setPadding(dp(12), dp(10), dp(12), dp(12));

        // 档位胶囊
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < LEVELS.length; i++) {
            final int idx = i;
            TextView c = label(LEVELS[i][1], 14.5f, C_TXT2, true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(2), dp(6), dp(2), dp(6));
            c.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    selectLevel(idx);
                    applyLevelLive(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) {
                lp.leftMargin = dp(6);
            }
            chips.addView(c, lp);
            chipViews[i] = c;
        }
        card.addView(chips);

        bigPreview = new DockPreview(this);
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        pvLp.topMargin = dp(7);
        card.addView(bigPreview, pvLp);

        descText = label("", 11, C_MUTED, false);
        descText.setSingleLine(true);
        descText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(4);
        card.addView(descText, descLp);

        // v2.0 毛玻璃：抓一张真实桌面当模糊底图（不抓就只能拿系统壁纸，通常是默认图）
        if (BLUR_ON) {
            grabBtn = label("⤓ 抓取当前桌面作底图（换壁纸后需要重抓）", 11.5f, C_ACCENT, true);
            grabBtn.setGravity(Gravity.CENTER);
            grabBtn.setBackground(round(0xFF101A26, 9, C_STROKE, 1));
            grabBtn.setPadding(dp(4), dp(7), dp(4), dp(7));
            grabBtn.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    grabDesk();
                }
            });
            LinearLayout.LayoutParams grabLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            grabLp.topMargin = dp(8);
            card.addView(grabBtn, grabLp);
        }

        return card;
    }

    // ---------------- 与插件通信（广播，不落盘） ----------------

    private void sendCtrl(String cmd) {
        sendCtrl(cmd, 0);
    }

    private void sendCtrl(String cmd, int pct) {
        try {
            Intent i = new Intent("com.dockbar.dock.CTRL");
            i.putExtra("cmd", cmd);
            if (pct > 0) {
                i.putExtra("pct", pct);
            }
            sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }

    private Bitmap grabScreen() {
        try {
            Class<?> sc = Class.forName("android.view.SurfaceControl");
            java.lang.reflect.Method m = sc.getMethod("screenshot", int.class, int.class);
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            Object o = m.invoke(null, dm.widthPixels, dm.heightPixels);
            if (o instanceof Bitmap) {
                return (Bitmap) o;
            }
            lastGrabError = "返回不是 Bitmap";
            return null;
        } catch (Throwable t) {
            lastGrabError = t.getClass().getSimpleName() + ": " + t.getMessage();
            return null;
        }
    }

    /**
     * 抓当前桌面当底图。
     * App 没有外部存储权限（写 /sdcard 会 EACCES），所以图像不走文件：
     * 缩到 1/4 → JPEG → 塞进广播给插件，插件自己解码、放大、裁条、模糊。
     */
    private void grabDesk() {
        if (grabBtn != null) {
            grabBtn.setText("正在抓取：先收起底栏…");
        }
        sendCtrl("hide");
        moveTaskToBack(true);
        ui.postDelayed(new Runnable() {
            public void run() {
                Bitmap bmp = grabScreen();
                if (bmp == null) {
                    lastGrabResult = "抓取失败（" + lastGrabError + "）";
                    sendCtrl("render");
                    restoreApp("抓取失败：" + lastGrabError);
                    return;
                }
                try {
                    int w = bmp.getWidth();
                    int h = bmp.getHeight();
                    Bitmap small = Bitmap.createScaledBitmap(bmp,
                            Math.max(1, w / 4), Math.max(1, h / 4), true);
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    small.compress(Bitmap.CompressFormat.JPEG, 88, bos);
                    byte[] jpg = bos.toByteArray();
                    bos.close();
                    if (small != bmp) {
                        small.recycle();
                    }
                    bmp.recycle();

                    Intent i = new Intent("com.dockbar.dock.CTRL");
                    i.putExtra("cmd", "shot");
                    i.putExtra("pct", Integer.parseInt(LEVELS[selectedIndex][0]));
                    i.putExtra("jpg", jpg);
                    sendBroadcast(i);
                    lastGrabResult = "已发送 " + w + "x" + h + "（" + (jpg.length / 1024) + "KB）";
                } catch (Throwable t) {
                    lastGrabResult = "发送失败：" + t.getClass().getSimpleName();
                    sendCtrl("render");
                }
                restoreApp(lastGrabResult);
            }
        }, 1200L);
    }

    /** 从后台回到前台，并把结果告诉用户 */
    private void restoreApp(final String fallback) {
        ui.postDelayed(new Runnable() {
            public void run() {
                Intent back = new Intent(MainActivity.this, MainActivity.class);
                back.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(back);
                String msg = pluginResult != null ? pluginResult : fallback;
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                if (grabBtn != null) {
                    grabBtn.setText("⤓ 抓取当前桌面作底图（换壁纸后需要重抓）");
                }
                refreshCheck();
            }
        }, 1600L);
    }

    private String idleLine() {
        if (BLUR_ON) {
            return "准备就绪 · 插件装一次即可，之后切浓度/换壁纸都实时生效";
        }
        return "准备就绪 · 插件装一次即可，之后切浓度实时生效，不用重启";
    }

    /**
     * 实时档位：只发广播（带 pct），插件自己应用 + 自己落盘。
     * App 是普通第三方 uid，没有外部存储运行时权限，写 /sdcard 必然 EACCES，
     * 所以这里绝不能再依赖写文件成功与否。
     */
    private void applyLevelLive(int index) {
        int pct = Integer.parseInt(LEVELS[index][0]);
        sendCtrl("level", pct);
        saveLevelPref(pct);
        Toast.makeText(this, "已实时应用 " + pct + "%（无需重装/重启）", Toast.LENGTH_SHORT).show();
    }

    private void saveLevelPref(int pct) {
        try {
            getSharedPreferences("dock", MODE_PRIVATE).edit().putInt("pct", pct).apply();
        } catch (Throwable ignored) {
        }
    }

    private int levelPref() {
        try {
            return getSharedPreferences("dock", MODE_PRIVATE).getInt("pct", 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 启动时把上次选的档位再推一次，保证开 App 后底栏和界面一致 */
    private void pushLevelOnStart() {
        int pct = levelPref();
        if (pct > 0) {
            sendCtrl("level", pct);
        }
    }

    private void selectLevel(int index) {
        if (index < 0 || index >= LEVELS.length) {
            return;
        }
        selectedIndex = index;
        for (int i = 0; i < LEVELS.length; i++) {
            boolean on = i == index;
            TextView c = chipViews[i];
            if (c == null) {
                continue;
            }
            c.setBackground(round(on ? C_ACCENT : C_CHIP, 10));
            c.setTextColor(on ? 0xFF0B1220 : C_TXT2);
            c.setText(LEVELS[i][1]);
        }
        if (bigPreview != null) {
            bigPreview.setAlphaValue(alphaOf(LEVELS[index][0]));
        }
        if (installBtn != null) {
            installBtn.setText("安装插件 · " + LEVELS[index][1] + "（仅需一次）");
        }
        if (descText != null) {
            descText.setText(LEVELS[index][2] + "  ·  不透明度 " + LEVELS[index][0] + "%");
        }
    }

    // ---------------- 诊断 ----------------

    private String sigOf(PackageInfo pi) {
        try {
            if (pi.signatures == null || pi.signatures.length == 0) {
                return "无签名信息";
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(pi.signatures[0].toByteArray());
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6 && i < d.length; i++) {
                sb.append(String.format("%02x", d[i]));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "读取失败";
        }
    }

    private String timeOf(long ms) {
        if (ms <= 0) {
            return "-";
        }
        return new SimpleDateFormat("MM-dd HH:mm").format(new Date(ms));
    }

    private String buildDiagText() {
        StringBuilder sb = new StringBuilder();
        PackageInfo self = null;
        try {
            self = getPackageManager().getPackageInfo(getPackageName(), 0);
        } catch (Throwable ignored) {
        }
        sb.append("应用  ").append(getPackageName()).append(' ')
                .append(self == null ? "?" : self.versionName).append(" / ")
                .append(self == null ? 0 : self.versionCode).append('\n');
        sb.append("UID   ").append(android.os.Process.myUid())
                .append("（用户 ").append(android.os.Process.myUid() / 100000).append("）\n");
        sb.append("静默  INSTALL_PACKAGES ")
                .append(checkSelfPermission(android.Manifest.permission.INSTALL_PACKAGES)
                        == PackageManager.PERMISSION_GRANTED ? "有" : "无").append('\n');
        sb.append("车机  ").append(android.os.Build.MANUFACTURER).append(' ')
                .append(android.os.Build.MODEL).append("  API ")
                .append(android.os.Build.VERSION.SDK_INT).append('\n');
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        sb.append("屏幕  ").append(dm.widthPixels).append('x').append(dm.heightPixels)
                .append(" @").append(dm.densityDpi).append("dpi  ")
                .append(Math.round(dm.widthPixels / dm.density)).append('x')
                .append(Math.round(dm.heightPixels / dm.density)).append("dp  缩放 ")
                .append(String.format("%.2f", uiScale)).append('\n');

        sb.append('\n').append(BLUR_ON ? "毛玻璃：" : "轻透：").append('\n');
        if (BLUR_ON) {
            try {
                WallpaperManager wm = WallpaperManager.getInstance(this);
                android.app.WallpaperInfo wi = wm.getWallpaperInfo();
                sb.append("· 动态壁纸  ").append(wi == null ? "否" : wi.getPackageName()).append('\n');
                sb.append("· 截屏权限  ").append(checkSelfPermission(
                        "android.permission.READ_FRAME_BUFFER") == PackageManager.PERMISSION_GRANTED
                        ? "有" : "无").append('\n');
            } catch (Throwable t) {
                sb.append("· 壁纸读取失败  ").append(t.getClass().getSimpleName()).append('\n');
            }
            sb.append("· 本次抓取  ").append(lastGrabResult).append('\n');
            sb.append("· 插件反馈  ").append(pluginResult == null ? "-" : pluginResult).append('\n');
        }
        sb.append("· 当前档位  ").append(levelPref() > 0 ? levelPref() + "%（实时）" : "未选").append('\n');
        if (diagLines.isEmpty()) {
            sb.append("· 插件日志  无（App 启动后还没收到插件广播；重启车机后先开一次 App）").append('\n');
        } else {
            int from = Math.max(0, diagLines.size() - 8);
            sb.append("· 插件日志  共 ").append(diagLines.size()).append(" 行，最近：").append('\n');
            for (int i = from; i < diagLines.size(); i++) {
                sb.append("   ").append(diagLines.get(i)).append('\n');
            }
        }

        sb.append('\n').append("车机相关包：").append('\n');        List<String> lines = new ArrayList<>();
        try {
            List<PackageInfo> all = getPackageManager()
                    .getInstalledPackages(PackageManager.GET_SIGNATURES);
            for (PackageInfo pi : all) {
                String n = pi.packageName;
                if (n == null) {
                    continue;
                }
                if (!(n.startsWith("com.flyme") || n.startsWith("com.geely")
                        || n.startsWith("com.ecarx") || n.contains("launcher")
                        || n.contains("systemui") || n.contains("mediacontrol"))) {
                    continue;
                }
                boolean sys = (pi.applicationInfo != null)
                        && ((pi.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0);
                StringBuilder b = new StringBuilder();
                b.append("· ").append(n).append('\n');
                b.append("   ").append(pi.versionName == null ? "?" : pi.versionName)
                        .append(" · ").append(pi.versionCode)
                        .append(" · ").append(sys ? "系统" : "第三方").append('\n');
                b.append("   ").append(sigOf(pi)).append(" · 更新 ").append(timeOf(pi.lastUpdateTime));
                if (n.contains("systemuiplugin") || n.contains("launcher")) {
                    String dir = pi.applicationInfo == null ? null : pi.applicationInfo.sourceDir;
                    b.append('\n').append("   ").append(dir == null ? "-" : dir);
                }
                lines.add(b.toString());
            }
        } catch (Throwable t) {
            sb.append("列举失败：").append(t.getClass().getSimpleName()).append('\n');
        }
        java.util.Collections.sort(lines);
        for (String l : lines) {
            sb.append(l).append('\n');
        }
        if (lines.isEmpty()) {
            sb.append("（没有匹配到相关包）").append('\n');
        }
        return sb.toString();
    }

    private void exportPlugin() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(PLUGIN, 0);
            String src = pi.applicationInfo == null ? null : pi.applicationInfo.sourceDir;
            if (TextUtils.isEmpty(src)) {
                Toast.makeText(this, "读不到插件文件", Toast.LENGTH_SHORT).show();
                return;
            }
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File systemApk = new File("/system/app/GeelyAutoSystemUIPlugin/GeelyAutoSystemUIPlugin.apk");
            File srcFile = (systemApk.exists() && systemApk.canRead()) ? systemApk : new File(src);
            String tag = srcFile == systemApk ? "原厂" : "当前";
            int vc = pi.versionCode;
            try {
                PackageInfo ap = getPackageManager().getPackageArchiveInfo(srcFile.getAbsolutePath(), 0);
                if (ap != null) {
                    vc = ap.versionCode;
                }
            } catch (Throwable ignored) {
            }
            File out = new File(dir, "DOCK" + tag + "插件_" + vc + ".apk");
            FileInputStream in = new FileInputStream(srcFile);
            FileOutputStream os = new FileOutputStream(out);
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
            }
            os.flush();
            os.close();
            in.close();
            Toast.makeText(this, "已导出到 下载/" + out.getName() + "（" + srcFile.getAbsolutePath() + "）",
                    Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            Toast.makeText(this, "导出失败：" + t.getClass().getSimpleName() + " " + t.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showDiag() {        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(8));
        card.setBackground(round(0xFF161C27, 20, C_STROKE, 1));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label("环境诊断", 17, C_TXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView copy = label("复制", 11, C_TXT2, false);
        copy.setPadding(dp(10), dp(5), dp(10), dp(5));
        copy.setBackground(round(C_CHIP, 12));
        copy.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("diag", buildDiagText()));
                Toast.makeText(MainActivity.this, "已复制诊断信息", Toast.LENGTH_SHORT).show();
            }
        });
        head.addView(copy);

        TextView exp = label("导出原厂插件", 11, C_TXT2, false);
        exp.setPadding(dp(10), dp(5), dp(10), dp(5));
        exp.setBackground(round(C_CHIP, 12));
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        eLp.rightMargin = dp(8);
        exp.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 9001);
                    Toast.makeText(MainActivity.this, "请允许存储权限，再点一次导出", Toast.LENGTH_SHORT).show();
                    return;
                }
                exportPlugin();
            }
        });
        head.addView(exp, eLp);
        card.addView(head);

        final TextView t = new TextView(this);
        t.setText(buildDiagText());
        t.setTextSize(11 * uiScale);
        t.setTextColor(C_TXT);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setLineSpacing(dp(3), 1f);
        t.setPadding(dp(2), dp(12), dp(2), dp(10));

        ScrollView sv = new ScrollView(this);
        sv.addView(t, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        int hPx = (int) (getResources().getDisplayMetrics().heightPixels * 0.58f);
        card.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, hPx));

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(6);
        card.addView(btns, bLp);

        final AlertDialog dlg = new AlertDialog.Builder(this).setView(card).create();
        TextView close = label("关闭", 14, C_ACCENT, true);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(18), dp(10), dp(14), dp(12));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        btns.addView(close);

        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenW = getResources().getDisplayMetrics().widthPixels;
            int maxW = Math.min((int) (screenW * 0.68f), dp(780));
            dlg.getWindow().setLayout(Math.min(dp(520), maxW), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    // ---------------- 自检 ----------------

    private void refreshCheck() {
        if (checkText == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        currentLevel = -1;
        try {
            PackageInfo pi = getPackageManager()
                    .getPackageInfo(PLUGIN, PackageManager.GET_SIGNATURES);
            String vn = pi.versionName == null ? "?" : pi.versionName;
            sb.append(vn).append("  ·  ").append(pi.versionCode).append('\n');

            Matcher m = Pattern.compile("\\(a(\\d{1,2})\\)").matcher(vn);
            if (m.find()) {
                currentLevel = Integer.parseInt(m.group(1));
                String lvName = null;
                for (int i = 0; i < LEVELS.length; i++) {
                    if (LEVELS[i][0].equals(String.valueOf(currentLevel))) {
                        lvName = LEVELS[i][1];
                    }
                }
                sb.append("当前  ").append(lvName == null ? "自定义 " : lvName + " ")
                        .append(currentLevel).append("% 浓度");
            } else {
                sb.append("当前  原厂浓度");
            }
            int live = levelPref();
            if (live > 0) {
                sb.append('\n').append("实时  ").append(live).append("%（App 广播下发，点档位即生效）");
            }

            if (verifyingInstall && beforeInstallVer != null) {
                String now = vn + "/" + pi.versionCode;
                verifyingInstall = false;
                if (now.equals(beforeInstallVer)) {
                    setStatus("⚠ 安装看似完成，但插件版本没变（" + beforeInstallVer
                            + "）。长按 OK 键 10 秒以上重启再看一次。");
                } else {
                    setStatus("✔ 插件已被替换为 " + vn + "，长按 OK 键 10 秒以上重启车机后底栏生效。");
                }
            }

            sb.append('\n').append("签名  ").append(sigOf(pi)).append(" · 更新 ")
                    .append(timeOf(pi.lastUpdateTime));

            if (pi.versionCode > SRC_VERSION_CODE) {
                sb.append('\n').append("注意  车机版本比内置包新（").append(SRC_VERSION_CODE)
                        .append("），可能被拦，先还原再装");
            }
        } catch (PackageManager.NameNotFoundException e) {
            sb.append("未检测到 ").append(PLUGIN).append('\n')
                    .append("请确认车型为星瑞 25 款 Flyme Auto 2.3");
        } catch (Throwable t) {
            sb.append("读取失败：").append(t.getClass().getSimpleName());
        }
        checkText.setText(sb.toString());

        if (!autoSelected && currentLevel > 0) {
            for (int i = 0; i < LEVELS.length; i++) {
                if (Integer.parseInt(LEVELS[i][0]) == currentLevel) {
                    selectLevel(i);
                    break;
                }
            }
        }
        autoSelected = true;

    }

    // ---------------- 安装 ----------------

    private void startInstall(String asset, String percent) {
        setStatus("正在解包 " + percent + "% 档位包…");
        saveLevelPref(Integer.parseInt(percent));
        final String assetName = asset;
        final String levelName = percent + "%";
        new Thread(new Runnable() {
            public void run() {
                try {
                    final File apk = copyAsset(assetName);
                    ui.post(new Runnable() {
                        public void run() {
                            doInstall(apk, levelName);
                        }
                    });
                } catch (Throwable t) {
                    final String msg = "解包失败：" + t.getClass().getSimpleName();
                    ui.post(new Runnable() {
                        public void run() {
                            setStatus(msg);
                        }
                    });
                }
            }
        }).start();
    }

    private File copyAsset(String asset) throws Exception {
        File out = new File(getCacheDir(), asset);
        InputStream in = getAssets().open(asset);
        OutputStream os = new FileOutputStream(out);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) {
            os.write(buf, 0, n);
        }
        os.flush();
        os.close();
        in.close();
        return out;
    }

    private void doInstall(File apk, String name) {
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            try {
                if (!getPackageManager().canRequestPackageInstalls()) {
                    Intent iSet = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                    iSet.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(iSet);
                    setStatus("请先允许本应用「安装未知应用」，打开开关后再点一次安装。");
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        if (checkSelfPermission(android.Manifest.permission.INSTALL_PACKAGES)
                == PackageManager.PERMISSION_GRANTED) {
            if (silentInstall(apk, name)) {
                return;
            }
        }
        rememberPluginState();
        openSystemInstaller(apk, name);
    }

    private boolean silentInstall(File apk, String name) {
        try {
            PackageInstaller pi = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams sp =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(PLUGIN);
            int id = pi.createSession(sp);
            PackageInstaller.Session s = pi.openSession(id);
            InputStream in = new java.io.FileInputStream(apk);
            OutputStream os = s.openWrite("base.apk", 0L, apk.length());
            byte[] buf = new byte[65536];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
                total += n;
            }
            s.fsync(os);
            os.close();
            in.close();
            PendingIntent cb = PendingIntent.getBroadcast(this, 100,
                    new Intent(ACTION_RESULT).setPackage(getPackageName()),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            s.commit(cb.getIntentSender());
            setStatus("已提交静默安装 " + name + "（" + (total / 1048576) + " MB），回到本页会自动刷新。\n"
                    + "长按 OK 键 10 秒以上重启车机生效。");
            return true;
        } catch (Throwable t) {
            setStatus("静默安装不可用（" + t.getClass().getSimpleName() + "），改走系统安装界面…");
            return false;
        }
    }

    private void rememberPluginState() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(PLUGIN, 0);
            beforeInstallVer = pi.versionName + "/" + pi.versionCode;
        } catch (Throwable t) {
            beforeInstallVer = null;
        }
        verifyingInstall = true;
    }

    private void openSystemInstaller(File apk, String name) {
        Uri u = Uri.parse("content://com.dockbar.dock.apk/" + apk.getName());
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(u, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            setStatus("已调起系统安装界面（" + name + "），请在弹窗里点「安装」。\n"
                    + "装完长按 OK 键 10 秒以上重启车机；被拦就去应用管家允许「第三方调用安装」。");
        } catch (ActivityNotFoundException e) {
            setStatus("这台车没有系统安装界面。" + name + " 已放到\n"
                    + apk.getAbsolutePath() + "\n请用应用管家/文件管理器手动安装。");
        } catch (Throwable t) {
            setStatus("调起安装失败：" + t.getClass().getSimpleName() + "\n安装包："
                    + apk.getAbsolutePath());
        }
    }

    private void registerResultReceiver() {
        resultReceiver = new BroadcastReceiver() {
            public void onReceive(Context context, Intent intent) {
                int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
                String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                if (status == PackageInstaller.STATUS_SUCCESS) {
                    setStatus("安装完成。长按 OK 键 10 秒以上重启车机后底栏生效。");
                } else if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    setStatus("系统要求你确认安装，请在弹窗里点「安装」。");
                } else {
                    setStatus("安装未成功（状态 " + status + "）"
                            + (msg == null ? "" : "：" + msg)
                            + "\n可先还原原厂后重试。");
                }
                refreshCheck();
            }
        };
        IntentFilter f = new IntentFilter(ACTION_RESULT);
        try {
            registerReceiver(resultReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable t) {
            registerReceiver(resultReceiver, f);
        }
    }

    /** 插件把每次 apply 的日志和抓图结果广播回来，App 存内存里给诊断面板看 */
    private void registerDiagReceiver() {
        diagReceiver = new BroadcastReceiver() {
            public void onReceive(Context context, Intent intent) {
                if (intent == null) {
                    return;
                }
                String line = intent.getStringExtra("line");
                String msg = intent.getStringExtra("msg");
                if (line != null) {
                    diagLines.add(line);
                    while (diagLines.size() > 200) {
                        diagLines.remove(0);
                    }
                }
                if (msg != null) {
                    pluginResult = msg;
                }
            }
        };
        IntentFilter f = new IntentFilter("com.dockbar.dock.DIAG");
        f.addAction("com.dockbar.dock.RESULT");
        try {
            registerReceiver(diagReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable t) {
            registerReceiver(diagReceiver, f);
        }
    }

    // ---------------- 还原 ----------------

    private void doRestore() {
        cardDialog("还原原厂底栏",
                "将卸载 com.flyme.auto.systemuiplugin 的更新层，底栏回到出厂浓度。\n"
                        + "其它设置不受影响，还原后需要重启车机。",
                "还原", "取消",
                new Runnable() {
                    public void run() {
                        execRestore();
                    }
                }, null);
    }

    private void execRestore() {
        if (checkSelfPermission(android.Manifest.permission.DELETE_PACKAGES)
                == PackageManager.PERMISSION_GRANTED) {
            try {
                PackageInstaller pi = getPackageManager().getPackageInstaller();
                PendingIntent cb = PendingIntent.getBroadcast(this, 101,
                        new Intent(ACTION_RESULT).setPackage(getPackageName()),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                pi.uninstall(PLUGIN, cb.getIntentSender());
                setStatus("已提交还原，长按 OK 键 10 秒以上重启车机后生效。");
                return;
            } catch (Throwable ignored) {
            }
        }
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + PLUGIN));
            startActivity(i);
            setStatus("已打开插件详情页，请点「卸载更新」，然后长按 OK 键 10 秒以上重启车机。");
        } catch (Throwable t) {
            try {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                startActivity(i);
                setStatus("请到 设置 → 应用 → 显示系统应用 → 系统界面插件，点「卸载更新」。");
            } catch (Throwable t2) {
                Toast.makeText(this, "打不开设置界面", Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---------------- 自定义弹窗 ----------------

    private void cardDialog(String title, String body, String posText, String negText,
                            final Runnable onPos, final Runnable onNeg) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(26), dp(22), dp(26), dp(10));
        card.setBackground(round(0xFF161C27, 20, C_STROKE, 1));

        card.addView(label(title, 22 / uiScale, C_TXT, true));

        TextView msg = label(body, 17 / uiScale, C_TXT2, false);
        msg.setLineSpacing(dp(10), 1f);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = dp(16);
        ScrollView msgScroll = new ScrollView(this);
        msgScroll.setVerticalScrollBarEnabled(false);
        msgScroll.addView(msg);
        int maxMsg = (int) (getResources().getDisplayMetrics().heightPixels * 0.58f);
        card.addView(msgScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(16);
        card.addView(btns, bLp);

        final AlertDialog dlg = new AlertDialog.Builder(this).setView(card).create();

        if (!TextUtils.isEmpty(negText)) {
            TextView neg = label(negText, 17 / uiScale, C_TXT2, false);
            neg.setGravity(Gravity.CENTER);
            neg.setPadding(dp(16), dp(10), dp(16), dp(10));
            neg.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    dlg.dismiss();
                    if (onNeg != null) {
                        onNeg.run();
                    }
                }
            });
            btns.addView(neg);
        }

        TextView pos = label(posText, 17 / uiScale, C_ACCENT, true);
        pos.setGravity(Gravity.CENTER);
        pos.setPadding(dp(18), dp(10), dp(14), dp(10));
        pos.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dlg.dismiss();
                if (onPos != null) {
                    onPos.run();
                }
            }
        });
        btns.addView(pos);

        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenW = getResources().getDisplayMetrics().widthPixels;
            int maxW = Math.min((int) (screenW * 0.68f), dp(780));
            dlg.getWindow().setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    // ---------------- 其它 ----------------

    private void setStatus(String s) {
        if (statusText == null) {
            return;
        }
        boolean empty = TextUtils.isEmpty(s);
        statusBusy = !empty;
        statusText.setText(empty ? idleLine() : s);
        statusText.setTextColor(empty ? C_MUTED : C_TXT2);
    }

    private boolean agreed() {
        SharedPreferences sp = getSharedPreferences("dock", MODE_PRIVATE);
        return sp.getBoolean(KEY_AGREED, false);
    }

    private void showDisclaimer() {
        cardDialog("使用前请确认",
                "本工具为个人自用、非官方程序，仅调整底栏底色的不透明度，不涉及播放小窗、地图组件、应用建议小卡片，也不修改系统文件。\n\n"
                        + "原理：以「覆盖更新层」的方式替换 com.flyme.auto.systemuiplugin，还原即卸载该层。\n\n"
                        + "风险：修改车机原生界面可能导致界面异常、配置丢失，甚至影响质保。行车途中请勿操作，后果自负。",
                "同意", "退出",
                new Runnable() {
                    public void run() {
                        getSharedPreferences("dock", MODE_PRIVATE).edit()
                                .putBoolean(KEY_AGREED, true).apply();
                    }
                }, new Runnable() {
                    public void run() {
                        finish();
                    }
                });
    }
}
