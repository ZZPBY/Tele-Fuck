package com.tele.fuck;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.tele.fuck.core.Version;
import com.tele.fuck.ui.EdgeToEdge;
import com.tele.fuck.ui.TfIconView;
import com.tele.fuck.ui.TfIcons;
import com.tele.fuck.ui.UiTokens;

import java.io.File;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * 「查看日志」页：实时显示模块 App 收到的当前日志。
 *
 * <p>日志由宿主进程（Telegram）通过 {@code LogReceiver} 的显式广播写进
 * {@code files/logs/<session>.log}。这里每秒对比一次最新文件的长度/修改时间，
 * 有变化就增量追加；同时注册同一条广播，收到推送立刻刷新，做到「实时」。</p>
 *
 * <p>底部提供「导出」（SAF 选保存位置）和「清空当前日志」（二次确认后删除当前文件）。
 * 只看最新的一份日志；不同客户端/账号会各自生成文件，最新写入的那份就是当前日志。</p>
 */
public class LogViewActivity extends Activity {

    private static final int REQ_EXPORT = 0x5F0C3002;
    private static final long POLL_MS = 1000L;
    private static final int MAX_READ_BYTES = 384 * 1024;

    private static final SimpleDateFormat CLOCK =
            new SimpleDateFormat("HH:mm:ss", Locale.US);
    private static final SimpleDateFormat EXPORT_STAMP =
            new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US);
    private static final SimpleDateFormat EXPORT_TIME =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

    private UiTokens t;
    private ScrollView scroll;
    private TextView logView;
    private TextView emptyView;
    private TextView fileLabel;
    private TextView sizeLabel;
    private TextView liveDot;
    private TextView liveText;
    private TextView jumpLatest;

    private Handler handler;
    private File current;
    private String shown = "";
    private long lastLength = -1;
    private long lastModified = -1;
    private boolean follow = true;
    private boolean receiverRegistered;
    private String pendingExport;

    private final BroadcastReceiver logReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh(true);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh(false);
            if (handler != null) {
                handler.postDelayed(this, POLL_MS);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        t = UiTokens.forApp(this);
        handler = new Handler(Looper.getMainLooper());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(t.bg);
        root.setPadding(dp(16), dp(14), dp(16), dp(14));

        buildHeader(root);
        buildFileRow(root);
        buildLogCard(root);
        buildActions(root);

        // 外层 shell 负责避让系统栏，root 自己保留 14dp 内容边距
        FrameLayout shell = new FrameLayout(this);
        shell.setBackgroundColor(t.bg);
        shell.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(shell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        EdgeToEdge.apply(this, shell, t);

        refresh(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(tick);
        handler.post(tick);
        registerLogReceiver();
        refresh(true);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        if (receiverRegistered) {
            try {
                unregisterReceiver(logReceiver);
            } catch (Throwable ignored) {
                // 已经注销过就忽略
            }
            receiverRegistered = false;
        }
        super.onPause();
    }

    // ------------------------------------------------------------------
    // 布局
    // ------------------------------------------------------------------

    private void buildHeader(LinearLayout root) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout back = new FrameLayout(this);
        back.setBackground(t.rippleCircle(t.press()));
        back.setContentDescription("返回");
        TfIconView backIcon = new TfIconView(this).icon(TfIcons.BACK).color(t.text).size(19);
        backIcon.setPadding(dp(9.5f), dp(9.5f), dp(9.5f), dp(9.5f));
        back.addView(backIcon, new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER));
        back.setOnClickListener(v -> finish());
        head.addView(back, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("日志", 20f, UiTokens.bold(), t.text);
        titleBlock.addView(title, matchWrap());
        TextView sub = text("实时查看 · 每秒刷新", 9f, UiTokens.regular(), t.text2);
        sub.setPadding(0, dp(1), 0, 0);
        titleBlock.addView(sub, matchWrap());
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(10);
        head.addView(titleBlock, tp);

        LinearLayout live = new LinearLayout(this);
        live.setOrientation(LinearLayout.HORIZONTAL);
        live.setGravity(Gravity.CENTER_VERTICAL);
        live.setPadding(dp(8), dp(4), dp(9), dp(4));
        live.setBackground(t.round(t.chip, 999f));
        liveDot = new TextView(this);
        liveDot.setText("●");
        liveDot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 7f);
        liveDot.setTextColor(t.ok);
        liveDot.setPadding(0, 0, dp(4), 0);
        live.addView(liveDot);
        liveText = text("实时", 9f, UiTokens.medium(), t.text2);
        live.addView(liveText);
        head.addView(live, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildFileRow(LinearLayout root) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(7));

        fileLabel = text("等待日志…", 9f, UiTokens.medium(), t.text2);
        fileLabel.setSingleLine(true);
        fileLabel.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        row.addView(fileLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sizeLabel = text("", 8.5f, UiTokens.regular(), t.text2);
        sizeLabel.setGravity(Gravity.RIGHT);
        sizeLabel.setSingleLine(true);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.leftMargin = dp(10);
        row.addView(sizeLabel, sp);

        root.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildLogCard(LinearLayout root) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(t.cardBg());
        card.setClipToOutline(true);
        card.setElevation(dp(1));

        FrameLayout inner = new FrameLayout(this);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        logView = new TextView(this);
        logView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextColor(t.text2);
        logView.setTextIsSelectable(true);
        logView.setLineSpacing(dp(2), 1.05f);
        logView.setPadding(dp(12), dp(10), dp(12), dp(12));
        scroll.addView(logView, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        inner.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        emptyView = new TextView(this);
        emptyView.setText("还没有日志\n\n打开 Telegram 后，模块会把日志自动同步到这里。\n"
                + "首次安装建议先打开一次本应用。");
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        emptyView.setTextColor(t.text2);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setLineSpacing(dp(3), 1.15f);
        emptyView.setPadding(dp(24), dp(24), dp(24), dp(24));
        inner.addView(emptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        jumpLatest = new TextView(this);
        jumpLatest.setText("↓ 最新");
        jumpLatest.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        jumpLatest.setTypeface(UiTokens.medium());
        jumpLatest.setTextColor(t.accent);
        jumpLatest.setPadding(dp(9), dp(4), dp(9), dp(4));
        jumpLatest.setBackground(t.rippleWrap(
                t.roundStroke(t.surface, t.divider, 999f, 1f), t.press(), 999f));
        jumpLatest.setVisibility(View.GONE);
        jumpLatest.setOnClickListener(v -> scrollToLatest());
        FrameLayout.LayoutParams jp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.RIGHT);
        jp.rightMargin = dp(10);
        jp.bottomMargin = dp(10);
        inner.addView(jumpLatest, jp);

        card.addView(inner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            View child = scroll.getChildAt(0);
            boolean bottom = child == null
                    || child.getBottom() - (scroll.getHeight() + scrollY) <= dp(24);
            follow = bottom;
            jumpLatest.setVisibility(bottom ? View.GONE : View.VISIBLE);
        });

        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        cp.topMargin = dp(2);
        root.addView(card, cp);
    }

    private void buildActions(LinearLayout root) {
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(10), 0, 0);

        TextView export = actionButton("导出", true, v -> exportLogs());
        actions.addView(export, new LinearLayout.LayoutParams(0, dp(40), 1f));

        TextView clear = actionButton("清空当前日志", false, v -> confirmClear());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        cp.leftMargin = dp(8);
        actions.addView(clear, cp);

        root.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private TextView actionButton(String label, boolean primary, View.OnClickListener click) {
        TextView button = text(label, 11f, UiTokens.medium(),
                primary ? Color.WHITE : t.text2);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        android.graphics.drawable.Drawable bg = primary
                ? t.round(t.accent, 12f)
                : t.roundStroke(t.surface, t.divider, 12f, 1f);
        button.setBackground(t.rippleWrap(bg, primary ? 0x33FFFFFF : t.press(), 12f));
        button.setOnClickListener(click);
        return button;
    }

    // ------------------------------------------------------------------
    // 实时刷新
    // ------------------------------------------------------------------

    private void registerLogReceiver() {
        if (receiverRegistered) {
            return;
        }
        try {
            IntentFilter filter = new IntentFilter(LogReceiver.ACTION_LOG);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(logReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(logReceiver, filter);
            }
            receiverRegistered = true;
        } catch (Throwable ignored) {
            // 注册失败还有 1 秒轮询兜底
        }
    }

    private void refresh(boolean force) {
        File latest = latestLog();
        if (latest == null) {
            if (current != null || force) {
                current = null;
                shown = "";
                lastLength = -1;
                lastModified = -1;
                logView.setText("");
                showEmpty(true);
                fileLabel.setText("等待日志…");
                sizeLabel.setText("");
                setLive(false);
            }
            return;
        }

        if (!latest.equals(current)) {
            current = latest;
            shown = "";
            lastLength = -1;
            lastModified = -1;
            force = true;
        }

        long length = latest.length();
        long modified = latest.lastModified();
        fileLabel.setText(latest.getName());
        if (!force && length == lastLength && modified == lastModified) {
            return;
        }
        lastLength = length;
        lastModified = modified;

        String text = readTail(latest, MAX_READ_BYTES);
        if (!text.equals(shown)) {
            if (!shown.isEmpty() && text.startsWith(shown)) {
                logView.append(text.substring(shown.length()));
            } else {
                logView.setText(text);
            }
            shown = text;
        }
        showEmpty(text.isEmpty());
        sizeLabel.setText(formatSize(length) + " · " + CLOCK.format(new Date(modified)));
        setLive(true);
        if (follow) {
            scrollToLatest();
        }
    }

    private void setLive(boolean live) {
        liveDot.setTextColor(live ? t.ok : t.text2);
        liveText.setText(live ? "实时" : "空闲");
    }

    private void showEmpty(boolean empty) {
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        scroll.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            jumpLatest.setVisibility(View.GONE);
        }
    }

    private void scrollToLatest() {
        follow = true;
        jumpLatest.setVisibility(View.GONE);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private File latestLog() {
        File dir = new File(getFilesDir(), "logs");
        File[] files = dir.listFiles((d, name) -> name.endsWith(".log"));
        if (files == null || files.length == 0) {
            return null;
        }
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return files[0];
    }

    private static String readTail(File file, int maxBytes) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(file, "r");
            long length = raf.length();
            long start = Math.max(0, length - maxBytes);
            raf.seek(start);
            byte[] buffer = new byte[(int) (length - start)];
            raf.readFully(buffer);
            String text = new String(buffer, "UTF-8");
            if (start > 0) {
                int newline = text.indexOf('\n');
                if (newline >= 0) {
                    text = text.substring(newline + 1);
                }
                text = "…（文件较大，仅显示最后 " + (maxBytes / 1024) + " KB）\n" + text;
            }
            return text;
        } catch (Throwable ignored) {
            return "";
        } finally {
            if (raf != null) {
                try {
                    raf.close();
                } catch (Throwable ignored) {
                    // 关闭失败不影响展示
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 导出 / 清空
    // ------------------------------------------------------------------

    private void exportLogs() {
        if (current == null || !current.isFile()) {
            toast("还没有日志可导出");
            return;
        }
        pendingExport = buildExportText(current);
        try {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TITLE,
                    "telefuck-" + baseName(current) + "-"
                            + EXPORT_STAMP.format(new Date()) + ".txt");
            startActivityForResult(intent, REQ_EXPORT);
        } catch (Throwable t2) {
            pendingExport = null;
            toast("打不开文件选择器：" + t2);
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
            java.io.OutputStream out = getContentResolver()
                    .openOutputStream(data.getData(), "wt");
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
        } catch (Throwable t2) {
            toast("导出失败：" + t2);
        }
    }

    private String buildExportText(File file) {
        StringBuilder sb = new StringBuilder();
        sb.append("Tele-Fuck log\n");
        sb.append("module  : v").append(Version.MODULE_VERSION).append('\n');
        sb.append("file    : ").append(file.getName()).append('\n');
        sb.append("export  : ").append(EXPORT_TIME.format(new Date())).append("\n\n");
        sb.append(readTail(file, 2 * 1024 * 1024));
        return sb.toString();
    }

    private void confirmClear() {
        if (current == null || !current.isFile()) {
            toast("当前没有日志");
            return;
        }
        final File target = current;
        new AlertDialog.Builder(this)
                .setTitle("清空当前日志？")
                .setMessage("将删除 " + target.getName()
                        + "。之后的日志仍会继续记录，不会影响 Telegram 和模块功能。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (dialog, which) -> clearCurrent(target))
                .show();
    }

    private void clearCurrent(File target) {
        boolean deleted = target.delete();
        current = null;
        shown = "";
        lastLength = -1;
        lastModified = -1;
        logView.setText("");
        refresh(true);
        toast(deleted ? "已清空当前日志" : "清空失败，文件可能正被写入");
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------

    private static String baseName(File file) {
        String name = file.getName();
        return name.endsWith(".log") ? name.substring(0, name.length() - 4) : name;
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private TextView text(String value, float sizeSp, Typeface typeface, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTypeface(typeface);
        view.setTextColor(color);
        return view;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String text) {
        try {
            Toast.makeText(this, text, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
            // Toast 失败不影响主流程
        }
    }
}
