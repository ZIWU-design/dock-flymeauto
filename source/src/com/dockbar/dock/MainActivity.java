package com.dockbar.dock;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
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
    private static final String ACTION_RESULT = "com.dockbar.dock.INSTALL_RESULT";
    private static final String KEY_AGREED = "agreed_v1";

    private static final int C_BG_TOP = 0xFF0A0E13;
    private static final int C_BG_BOTTOM = 0xFF111A25;
    private static final int C_CARD = 0xFF151B25;
    private static final int C_STROKE = 0xFF222C3A;
    private static final int C_TXT = 0xFFE9F0F7;
    private static final int C_TXT2 = 0xFF9AAABF;
    private static final int C_MUTED = 0xFF6C7A8E;
    private static final int C_ACCENT = 0xFF3D7BFF;
    private static final int C_CHIP = 0xFF1B2331;
    private static final int C_ACCENT_SOFT = 0xFF16233B;

    // 档位：{asset, 百分比, 名称, 说明}
    private static final String[][] LEVELS = {
            {"b10.apk", "10", "很轻", "桌面几乎复原，只留一层薄纱"},
            {"b20.apk", "20", "轻透", "桌面颜色透得出，图标依然清楚"},
            {"b30.apk", "30", "半透", "典型玻璃感，底栏轮廓可辨"},
            {"b50.apk", "50", "偏实", "只在深色背景上能看出通透"},
            {"b80.apk", "80", "接近原厂", "几乎原厂浓度，仅轻微通透"}
    };

    private TextView checkText;
    private TextView statusText;
    private TextView descText;
    private TextView installBtn;
    private DockPreview bigPreview;
    private final TextView[] chipViews = new TextView[LEVELS.length];
    private int selectedIndex = 1;
    private int currentLevel = -1;
    private int lastBottomInset = -1;
    private float uiScale = 1f;
    private boolean autoSelected = false;
    private String beforeInstallVer = null;
    private boolean verifyingInstall = false;

    private BroadcastReceiver resultReceiver;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        float density = getResources().getDisplayMetrics().density;
        uiScale = density < 1.4f ? 1.18f : 1f;

        Window w = getWindow();
        w.setStatusBarColor(C_BG_TOP);
        w.setNavigationBarColor(C_BG_BOTTOM);
        setContentView(buildRoot());
        registerResultReceiver();
        if (!agreed()) {
            showDisclaimer();
        }
        refreshCheck();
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
        content.setPadding(dp(24), dp(16), dp(24), dp(14));
        scroll.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        content.addView(buildHeader());
        content.addView(buildCheckCard());
        content.addView(sectionLabel("选择底栏浓度"));
        content.addView(buildSelectCard());

        TextView note = label("", 11, C_MUTED, false);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = dp(14);
        noteLp.leftMargin = dp(2);
        noteLp.rightMargin = dp(2);
        content.addView(note, noteLp);

        // 底部固定操作区
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(24), dp(4), dp(24), dp(12));
        root.addView(bottom, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        statusText = label("", 12, C_TXT2, false);
        statusText.setVisibility(View.GONE);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.bottomMargin = dp(8);
        bottom.addView(statusText, stLp);

        installBtn = buildInstallButton();
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ibLp.bottomMargin = dp(10);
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
        restore.setHeight(dp(46));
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
        return root;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        topRow.addView(label("DOCK 底栏", 24, C_TXT, true));

        TextView ver = chip("v1.3", C_CHIP, C_MUTED, 10);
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
        b.setHeight(dp(50));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startInstall(LEVELS[selectedIndex][0], LEVELS[selectedIndex][1]);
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
        card.setPadding(dp(16), dp(13), dp(16), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        card.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label("车机自检", 12, C_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView diagBtn = chip("诊断", C_CHIP, C_TXT2, 10);
        diagBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showDiag();
            }
        });
        head.addView(diagBtn);
        card.addView(head);

        checkText = label("正在读取…", 12.5f, C_TXT, false);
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
        card.setPadding(dp(14), dp(14), dp(14), dp(14));

        // 档位胶囊
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < LEVELS.length; i++) {
            final int idx = i;
            TextView c = label(LEVELS[i][2], 12, C_TXT2, true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(2), dp(9), dp(2), dp(9));
            c.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    selectLevel(idx);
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
                LinearLayout.LayoutParams.MATCH_PARENT, dp(92));
        pvLp.topMargin = dp(12);
        card.addView(bigPreview, pvLp);

        descText = label("", 11.5f, C_MUTED, false);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(10);
        card.addView(descText, descLp);

        selectLevel(selectedIndex);
        return card;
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
            c.setText(LEVELS[i][2]);
        }
        if (bigPreview != null) {
            bigPreview.setAlphaValue(alphaOf(LEVELS[index][1]));
        }
        if (descText != null) {
            descText.setText(LEVELS[index][3] + "  ·  不透明度 " + LEVELS[index][1] + "%");
        }
        if (installBtn != null) {
            installBtn.setText("安装「" + LEVELS[index][2] + " " + LEVELS[index][1] + "%」");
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

        sb.append('\n').append("车机相关包：").append('\n');
        List<String> lines = new ArrayList<>();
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

    private void showDiag() {
        LinearLayout card = new LinearLayout(this);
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
            int maxW = getResources().getDisplayMetrics().widthPixels - dp(72);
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
            PackageInfo pi = getPackageManager().getPackageInfo(PLUGIN, 0);
            String vn = pi.versionName == null ? "?" : pi.versionName;
            sb.append(vn).append("  ·  ").append(pi.versionCode).append('\n');

            Matcher m = Pattern.compile("(a(\\d{1,2}))").matcher(vn);
            if (m.find()) {
                currentLevel = Integer.parseInt(m.group(2));
                sb.append("当前  自定义 ").append(currentLevel).append("% 浓度");
            } else {
                sb.append("当前  原厂浓度");
            }

            if (verifyingInstall && beforeInstallVer != null) {
                String now = vn + "/" + pi.versionCode;
                if (now.equals(beforeInstallVer)) {
                    sb.append('\n').append("⚠ 安装看似完成，但插件版本没变（")
                            .append(beforeInstallVer).append("）");
                } else {
                    sb.append('\n').append("✔ 插件已被替换为 ").append(vn);
                }
                verifyingInstall = false;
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
                if (Integer.parseInt(LEVELS[i][1]) == currentLevel) {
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
        card.setPadding(dp(20), dp(18), dp(20), dp(8));
        card.setBackground(round(0xFF161C27, 20, C_STROKE, 1));

        card.addView(label(title, 17, C_TXT, true));

        TextView msg = label(body, 13, C_TXT2, false);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = dp(10);
        card.addView(msg, mLp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(16);
        card.addView(btns, bLp);

        final AlertDialog dlg = new AlertDialog.Builder(this).setView(card).create();

        if (!TextUtils.isEmpty(negText)) {
            TextView neg = label(negText, 14, C_TXT2, false);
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

        TextView pos = label(posText, 14, C_ACCENT, true);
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
            int maxW = getResources().getDisplayMetrics().widthPixels - dp(72);
            dlg.getWindow().setLayout(Math.min(dp(460), maxW), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    // ---------------- 其它 ----------------

    private void setStatus(String s) {
        if (statusText == null) {
            return;
        }
        statusText.setText(s);
        statusText.setVisibility(TextUtils.isEmpty(s) ? View.GONE : View.VISIBLE);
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
