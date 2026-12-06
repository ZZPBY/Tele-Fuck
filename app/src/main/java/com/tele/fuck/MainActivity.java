package com.tele.fuck;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.method.LinkMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 模块自己的界面：顶部插件名 + 右上角「更新日志」+ 状态卡 + 几张短卡片（含导出日志）。
 *
 * <p>刻意保持精简：功能开关都在 Telegram 设置 → Tele-Fuck 里，这里只负责
 * 「装好了没有 / 怎么用 / 日志怎么导出 / 更新了什么」。</p>
 */
public class MainActivity extends Activity {

    private static final int REQ_EXPORT = 0x5F0C3001;

    private static final int BG = 0xFFF2F3F5;
    private static final int CARD = 0xFFFFFFFF;
    private static final int TEXT = 0xFF111111;
    private static final int MUTED = 0xFF6B7280;
    private static final int ACCENT = 0xFF2563EB;
    private static final int OK_BG = 0xFFDCF3D3;
    private static final int OK_TEXT = 0xFF1F7A32;

    private String pendingExport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        root.setPadding(pad, dp(22), pad, dp(28));
        scroll.addView(root, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);

        // 顶部：插件名 + 右上角「更新日志」
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("Tele-Fuck");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        title.setTextColor(TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView changelog = new TextView(this);
        changelog.setText("更新日志");
        changelog.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        changelog.setTextColor(ACCENT);
        changelog.setPadding(dp(8), dp(6), 0, dp(6));
        changelog.setOnClickListener(v -> {
            try {
                startActivity(new Intent(MainActivity.this, ChangelogActivity.class));
            } catch (Throwable ignored) {
                // 更新日志页打不开不影响主界面
            }
        });
        header.addView(changelog);
        root.addView(header);

        // 状态卡
        LinearLayout status = new LinearLayout(this);
        status.setOrientation(LinearLayout.HORIZONTAL);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setBackground(round(OK_BG, 16));
        int sp = dp(16);
        status.setPadding(sp, sp, sp, sp);
        status.setLayoutParams(margins(-1, -2, 0, dp(6), 0, dp(14)));

        TextView check = new TextView(this);
        check.setText("✔");
        check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        check.setTextColor(OK_TEXT);
        check.setGravity(Gravity.CENTER);
        check.setBackground(round(0xFFBFE8B0, 17));
        LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(dp(34), dp(34));
        checkParams.rightMargin = dp(12);
        status.addView(check, checkParams);

        LinearLayout statusTexts = new LinearLayout(this);
        statusTexts.setOrientation(LinearLayout.VERTICAL);
        TextView statusTitle = new TextView(this);
        statusTitle.setText("已安装");
        statusTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        statusTitle.setTextColor(OK_TEXT);
        statusTitle.setTypeface(Typeface.DEFAULT_BOLD);
        statusTexts.addView(statusTitle);

        TextView statusSub = new TextView(this);
        statusSub.setText(moduleVersion() + " · Telegram 13.2.1–13.4.4");
        statusSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusSub.setTextColor(OK_TEXT);
        statusSub.setPadding(0, dp(3), 0, 0);
        statusTexts.addView(statusSub);
        status.addView(statusTexts);
        root.addView(status);

        addCard(root, "简介",
                "Telegram 增强模块：43 项功能可单独开关（默认全部关闭），"
                        + "另外支持登录页二维码登录（含两步验证）与扫码选相册图片。", 14);

        addCard(root, "使用步骤",
                "1. LSPosed 里启用本模块，勾选 Telegram 作用域\n"
                        + "2. 强制停止 Telegram 再打开\n"
                        + "3. Telegram 设置 → Tele-Fuck → 按需打开功能", 14);

        addLogCard(root);

        addCard(root, "作用域",
                "主版 / 华为版：org.telegram.messenger\nweb 版：org.telegram.messenger.web\n（三个客户端、两个包名）", 13);

        addCard(root, "说明",
                "「本地会员」只改客户端展示，服务器校验的能力（上传上限、云端翻译等）仍可能被拒绝。\n"
                        + "需要无混淆的 Telegram 构建（R8 关闭、类名保留）。", 13);
    }

    /** 日志卡片：只提供导出（不在 App 内查看）。 */
    private void addLogCard(LinearLayout root) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(CARD, 16));
        int sp = dp(16);
        card.setPadding(sp, sp, sp, sp);
        card.setLayoutParams(margins(-1, -2, 0, 0, 0, dp(12)));

        TextView titleView = new TextView(this);
        titleView.setText("日志");
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        titleView.setTextColor(TEXT);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(titleView);

        TextView body = new TextView(this);
        body.setText("按「平台 + 账号」分文件保存（web 版 / 主版、账号 1 / 账号 2 各一份），"
                + "导出时自动合并，文件名可改、目录自选。");
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        body.setTextColor(MUTED);
        body.setLineSpacing(dp(3), 1f);
        body.setPadding(0, dp(6), 0, dp(10));
        card.addView(body);

        TextView export = new TextView(this);
        export.setText("导出日志");
        export.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        export.setTextColor(ACCENT);
        export.setGravity(Gravity.CENTER);
        export.setBackground(round(0xFFEDF2FF, 12));
        export.setPadding(0, dp(10), 0, dp(10));
        export.setOnClickListener(v -> exportLogs());
        card.addView(export);

        root.addView(card);
    }

    private void exportLogs() {
        String text = buildLogText();
        if (text == null) {
            toast("还没有日志：先在 LSPosed 启用模块、勾选 Telegram 并打开一次 Telegram");
            return;
        }
        pendingExport = text;
        try {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TITLE, "tele-fuck-" + stamp() + ".txt");
            startActivityForResult(intent, REQ_EXPORT);
        } catch (Throwable t) {
            pendingExport = null;
            toast("打不开文件选择器：" + t);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_EXPORT) {
            return;
        }
        String text = pendingExport;
        pendingExport = null;
        if (resultCode != RESULT_OK || data == null || data.getData() == null || text == null) {
            return;
        }
        try {
            java.io.OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt");
            if (out == null) {
                toast("无法写入所选位置");
                return;
            }
            try {
                out.write(text.getBytes("UTF-8"));
                out.flush();
            } finally {
                out.close();
            }
            toast("日志已导出");
        } catch (Throwable t) {
            toast("导出失败：" + t);
        }
    }

    /** 合并 files/logs/*.log；没有日志返回 null。 */
    private String buildLogText() {
        java.io.File dir = new java.io.File(getFilesDir(), "logs");
        java.io.File[] files = dir.listFiles((d, name) -> name.endsWith(".log"));
        if (files == null || files.length == 0) {
            return null;
        }
        java.util.Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        StringBuilder sb = new StringBuilder();
        sb.append("Tele-Fuck log export\n");
        sb.append("module  : ").append(moduleVersion()).append('\n');
        sb.append("export  : ").append(timeStamp()).append("\n\n");
        for (java.io.File file : files) {
            sb.append("===== ").append(file.getName()).append(" =====\n");
            try {
                java.io.InputStream in = new java.io.FileInputStream(file);
                try {
                    byte[] buffer = new byte[8192];
                    int read;
                    int total = 0;
                    while ((read = in.read(buffer)) > 0 && total < 2 * 1024 * 1024) {
                        sb.append(new String(buffer, 0, read, "UTF-8"));
                        total += read;
                    }
                } finally {
                    in.close();
                }
            } catch (Throwable t) {
                sb.append("(读取失败: ").append(t).append(")\n");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private void addCard(LinearLayout root, String title, String body, float bodySizeSp) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(CARD, 16));
        int sp = dp(16);
        card.setPadding(sp, sp, sp, sp);
        card.setLayoutParams(margins(-1, -2, 0, 0, 0, dp(12)));

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        titleView.setTextColor(TEXT);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(titleView);

        TextView bodyView = new TextView(this);
        bodyView.setText(body);
        bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodySizeSp);
        bodyView.setTextColor(MUTED);
        bodyView.setLineSpacing(dp(3), 1f);
        bodyView.setPadding(0, dp(6), 0, 0);
        card.addView(bodyView);

        root.addView(card);
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private LinearLayout.LayoutParams margins(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(w, h);
        params.setMargins(l, t, r, b);
        return params;
    }

    private String moduleVersion() {
        try {
            android.content.pm.PackageInfo info =
                    getPackageManager().getPackageInfo(getPackageName(), 0);
            return "v" + info.versionName;
        } catch (Throwable t) {
            return "v?";
        }
    }

    private String stamp() {
        return new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
                .format(new java.util.Date());
    }

    private String timeStamp() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date());
    }

    private void toast(String text) {
        try {
            android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
            // Toast 失败不影响主流程
        }
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }
}
