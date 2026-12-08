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
import android.content.pm.Signature;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    private static final String PLUGIN = "com.flyme.auto.systemuiplugin";
    private static final int SRC_VERSION_CODE = 26091070;
    private static final String SRC_VERSION_NAME = "2.0.0.(fs11a3)(26091070)";
    private static final String ACTION_RESULT = "com.dockbar.dock.INSTALL_RESULT";
    private static final String KEY_AGREED = "agreed_v1";

    // {asset, title, subtitle}
    private static final String[][] LEVELS = {
            {"b10.apk", "很轻 10%", "壁纸几乎复原，只留一层薄纱"},
            {"b20.apk", "轻透 20%", "壁纸颜色透得出，白字依然清楚"},
            {"b30.apk", "半透 30%", "典型玻璃感，底栏轮廓可辨"},
            {"b50.apk", "偏实 50%", "只在深色背景上能看出通透"},
            {"b80.apk", "接近原厂 80%", "几乎原厂浓度，仅轻微通透"}
    };

    private TextView checkText;
    private TextView statusText;
    private BroadcastReceiver resultReceiver;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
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

    // ---------------- UI ----------------

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        t.setLineSpacing(dp(3), 1f);
        return t;
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0E1116"));
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(26), dp(18), dp(26), dp(22));
        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        // header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        dot.setBackground(round(Color.parseColor("#3D7BFF"), 8));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(10), dp(10));
        dotLp.rightMargin = dp(10);
        header.addView(dot, dotLp);

        TextView title = text("DOCK 底栏", 23, Color.parseColor("#FFFFFF"), true);
        header.addView(title);

        TextView ver = text("v1.0", 12, Color.parseColor("#7A8798"), false);
        LinearLayout.LayoutParams verLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        verLp.leftMargin = dp(8);
        header.addView(ver, verLp);
        root.addView(header);

        TextView sub = text("仅底栏 · 不含音乐小窗 · 25款星瑞 Flyme Auto 2.3", 12.5f,
                Color.parseColor("#8A98AA"), false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(6);
        root.addView(sub, subLp);

        // 自检卡片
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(Color.parseColor("#171C24"), 12));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(14);
        root.addView(card, cardLp);

        card.addView(text("车机自检", 13.5f, Color.parseColor("#9FB0C7"), true));
        checkText = text("正在读取…", 13.5f, Color.parseColor("#E6EDF5"), false);
        LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        checkLp.topMargin = dp(7);
        card.addView(checkText, checkLp);

        // 档位
        TextView levelTitle = text("选择底栏浓度", 14, Color.parseColor("#9FB0C7"), true);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lt.topMargin = dp(16);
        root.addView(levelTitle, lt);

        for (int i = 0; i < LEVELS.length; i++) {
            final String asset = LEVELS[i][0];
            final String name = LEVELS[i][1];

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(round(Color.parseColor("#171C24"), 12));
            row.setPadding(dp(16), dp(9), dp(12), dp(9));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(8);
            root.addView(row, rowLp);

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.addView(text(name, 16.5f, Color.parseColor("#FFFFFF"), true));
            info.addView(text(LEVELS[i][2], 12, Color.parseColor("#8393A8"), false));
            row.addView(info, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            Button b = new Button(this);
            b.setText("安装");
            b.setAllCaps(false);
            b.setTextSize(14);
            b.setTextColor(Color.parseColor("#0E1116"));
            b.setBackground(round(Color.parseColor("#3D7BFF"), 20));
            b.setPadding(dp(16), 0, dp(16), 0);
            b.setMinWidth(0);
            b.setMinHeight(0);
            b.setHeight(dp(36));
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    startInstall(asset, name);
                }
            });
            row.addView(b, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }

        // 状态
        statusText = text("", 12.5f, Color.parseColor("#8A98AA"), false);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(10);
        root.addView(statusText, stLp);

        // 还原
        Button restore = new Button(this);
        restore.setText("还原原厂底栏");
        restore.setAllCaps(false);
        restore.setTextSize(14);
        restore.setTextColor(Color.parseColor("#C9D4E3"));
        restore.setBackground(round(Color.parseColor("#20262F"), 20));
        restore.setMinWidth(0);
        restore.setMinHeight(0);
        restore.setHeight(dp(40));
        restore.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                doRestore();
            }
        });
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = dp(14);
        root.addView(restore, rLp);

        TextView foot = text("装完重启生效（长按 OK 键 10 秒以上）。\n"
                + "本工具只覆盖底栏插件 com.flyme.auto.systemuiplugin 的更新层，"
                + "不修改任何系统文件；还原即卸载该更新层。", 11.5f, Color.parseColor("#66748A"), false);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(12);
        root.addView(foot, fLp);

        return scroll;
    }

    // ---------------- 自检 ----------------

    private void refreshCheck() {
        if (checkText == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(PLUGIN, 0);
            String vn = pi.versionName == null ? "?" : pi.versionName;
            sb.append("车机插件版本：").append(vn).append('\n');
            sb.append("版本号：" ).append(pi.versionCode).append('\n');

            Matcher m = Pattern.compile("(a\\d{1,2})").matcher(vn);
            if (m.find()) {
                String lv = m.group(1).substring(1);
                sb.append("当前档位：").append(lv).append("%（自定义浓度）\n");
            } else {
                sb.append("当前档位：原厂\n");
            }

            if (pi.versionCode > SRC_VERSION_CODE) {
                sb.append("提示：车机版本比内置包新，覆盖可能被系统拦下，"
                        + "可先点“还原原厂底栏”再装。");
            } else {
                sb.append("状态：可以覆盖安装（内置包 ").append(SRC_VERSION_CODE).append("）。");
            }
        } catch (PackageManager.NameNotFoundException e) {
            sb.append("未检测到 ").append(PLUGIN).append('\n');
            sb.append("请确认车型为星瑞 25 款 Flyme Auto 2.3。");
        } catch (Throwable t) {
            sb.append("读取失败：").append(t.getClass().getSimpleName());
        }
        checkText.setText(sb.toString());
    }

    // ---------------- 安装 ----------------

    private void startInstall(String asset, String name) {
        setStatus("正在解包 " + name + " …");
        final String assetName = asset;
        final String levelName = name;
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
        // 允许“安装未知应用”
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            try {
                if (!getPackageManager().canRequestPackageInstalls()) {
                    Intent iSet = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                    iSet.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(iSet);
                    setStatus("请先允许本应用“安装未知应用”，打开开关后再点一次安装。");
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        // 优先静默安装（有系统权限时）
        if (checkSelfPermission(android.Manifest.permission.INSTALL_PACKAGES)
                == PackageManager.PERMISSION_GRANTED) {
            if (silentInstall(apk, name)) {
                return;
            }
        }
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
            setStatus("已提交静默安装：" + name + "（" + (total / 1048576) + " MB）\n"
                    + "完成回到本页会自动刷新状态；长按 OK 键 10 秒以上重启车机生效。");
            return true;
        } catch (Throwable t) {
            setStatus("静默安装不可用（" + t.getClass().getSimpleName() + "），改走系统安装界面…");
            return false;
        }
    }

    private void openSystemInstaller(File apk, String name) {
        Uri u = Uri.parse("content://com.dockbar.dock.apk/" + apk.getName());
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(u, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            setStatus("已调起系统安装界面：" + name + "\n请在弹窗里点“安装”，"
                    + "装完长按 OK 键 10 秒以上重启车机生效。\n"
                    + "如果提示被应用管家拦截，请到应用管家里允许“第三方调用安装”。");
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
                    setStatus("系统要求你确认安装，请在弹窗里点“安装”。");
                } else {
                    setStatus("安装未成功（状态 " + status + "）"
                            + (msg == null ? "" : "：" + msg)
                            + "\n可点“还原原厂底栏”后重试。");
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
        new AlertDialog.Builder(this)
                .setTitle("还原原厂底栏")
                .setMessage("将卸载 com.flyme.auto.systemuiplugin 的更新层，底栏回到出厂浓度。\n"
                        + "你的其它设置不会受影响。")
                .setPositiveButton("还原", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        execRestore();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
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
            setStatus("已打开插件详情页，请点右上角“卸载更新”，完成后长按 OK 键 10 秒以上重启车机。");
        } catch (Throwable t) {
            try {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                startActivity(i);
                setStatus("请到系统设置 → 应用 → 显示系统应用 → 找到系统界面插件，点“卸载更新”。");
            } catch (Throwable t2) {
                Toast.makeText(this, "打不开设置界面", Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---------------- 其它 ----------------

    private void setStatus(String s) {
        if (statusText != null) {
            statusText.setText(s);
        }
    }

    private boolean agreed() {
        SharedPreferences sp = getSharedPreferences("dock", MODE_PRIVATE);
        return sp.getBoolean(KEY_AGREED, false);
    }

    private void showDisclaimer() {
        String msg = "本工具为个人自用、非官方程序，仅调整底栏底色的不透明度，"
                + "不涉及音乐小窗，也不修改系统文件。\n\n"
                + "原理：以“覆盖更新层”的方式替换 com.flyme.auto.systemuiplugin，"
                + "还原就是卸载该更新层。\n\n"
                + "风险：修改车机原生界面可能导致界面异常、配置丢失，甚至影响质保。"
                + "行车途中请勿操作。所有后果由使用者自行承担。\n\n"
                + "如不同意，请直接退出。";
        new AlertDialog.Builder(this)
                .setTitle("免责声明")
                .setMessage(msg)
                .setCancelable(false)
                .setPositiveButton("同意", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        getSharedPreferences("dock", MODE_PRIVATE).edit()
                                .putBoolean(KEY_AGREED, true).apply();
                    }
                })
                .setNegativeButton("退出", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        finish();
                    }
                })
                .show();
    }
}
