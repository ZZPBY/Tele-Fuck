package com.tele.fuck.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.tele.fuck.core.LogExport;
import com.tele.fuck.core.Logs;

import java.io.File;
import java.util.List;

/**
 * 设置面板里的「查看日志」页：在 Telegram 进程内实时显示模块日志。
 *
 * <p>与模块 App 的日志页同一套体验，但数据源不同：这里直接读 {@link Logs#snapshot()}
 * 的内存环形缓冲（同一进程，零延迟、不依赖跨进程广播），每秒刷新一次；底部可以
 * 「导出」（复用 {@link LogExport} 的 SAF 通道）和「清空当前日志」（同时清内存与文件）。
 * 自动跟随最新日志，往上翻时出现「↓ 最新」按钮。</p>
 *
 * <p>UI 与设置面板一致：宿主主题色（{@link UiTokens#forHost}）+ 自绘图标，
 * 不依赖模块资源，也不会被 Telegram 的混淆/资源修改影响。</p>
 */
public final class TfLogDialog {

    private static final long POLL_MS = 1000L;

    private final Activity activity;
    private final UiTokens t;

    private Dialog dialog;
    private ScrollView scroll;
    private TextView logView;
    private TextView emptyView;
    private TextView jumpLatest;
    private TextView fileLabel;
    private TextView sizeLabel;
    private TextView liveDot;
    private TextView liveText;

    private Handler handler;
    private String shownText = "";
    private int shownCount = -1;
    private String shownLast = "";
    private boolean follow = true;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh(false);
            if (handler != null) {
                handler.postDelayed(this, POLL_MS);
            }
        }
    };

    private TfLogDialog(Activity activity) {
        this.activity = activity;
        this.t = UiTokens.forHost(activity);
    }

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        new TfLogDialog(activity).open();
    }

    private void open() {
        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(buildRoot());
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.setOnDismissListener(d -> stop());
        dialog.show();
        Window shown = dialog.getWindow();
        if (shown != null) {
            shown.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
        }
        handler = new Handler(Looper.getMainLooper());
        refresh(true);
        handler.post(tick);
    }

    private void stop() {
        if (handler != null) {
            handler.removeCallbacks(tick);
            handler = null;
        }
    }

    // ------------------------------------------------------------------
    // 布局
    // ------------------------------------------------------------------

    private View buildRoot() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(t.bg);

        root.addView(buildTopBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), 0, dp(14), dp(12));
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        content.addView(buildFileRow(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(buildLogCard(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(buildActions(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), 0, dp(10), 0);

        TfIconView back = icon(TfIcons.BACK, t.text, 19);
        back.setPadding(dp(9.5f), dp(9.5f), dp(9.5f), dp(9.5f));
        back.setBackground(t.rippleCircle(t.press()));
        back.setOnClickListener(v -> {
            if (dialog != null) {
                dialog.dismiss();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("日志", 16f, UiTokens.medium(), t.text);
        texts.addView(title, matchWrap());
        TextView sub = text("实时查看 · 每秒刷新", 8.5f, UiTokens.regular(), t.text2);
        sub.setPadding(0, dp(1), 0, 0);
        texts.addView(sub, matchWrap());
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(10);
        bar.addView(texts, tp);

        LinearLayout live = new LinearLayout(activity);
        live.setOrientation(LinearLayout.HORIZONTAL);
        live.setGravity(Gravity.CENTER_VERTICAL);
        live.setPadding(dp(8), dp(4), dp(9), dp(4));
        live.setBackground(t.round(t.chip, 999f));
        liveDot = text("●", 7f, UiTokens.regular(), t.ok);
        liveDot.setPadding(0, 0, dp(4), 0);
        live.addView(liveDot);
        liveText = text("实时", 9f, UiTokens.medium(), t.text2);
        live.addView(liveText);
        bar.addView(live, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return bar;
    }

    private View buildFileRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(2), dp(4), dp(8));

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
        return row;
    }

    private View buildLogCard() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(t.cardBg());
        card.setClipToOutline(true);
        card.setElevation(dp(1));

        FrameLayout inner = new FrameLayout(activity);

        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        logView = new TextView(activity);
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

        emptyView = text("还没有日志\n\nTelegram 里的模块日志会实时显示在这里。",
                10.5f, UiTokens.regular(), t.text2);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setLineSpacing(dp(3), 1.15f);
        emptyView.setPadding(dp(24), dp(24), dp(24), dp(24));
        emptyView.setVisibility(View.GONE);
        inner.addView(emptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        jumpLatest = text("↓ 最新", 9f, UiTokens.medium(), t.accent);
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

        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            View child = scroll.getChildAt(0);
            boolean bottom = child == null
                    || child.getBottom() - (scroll.getHeight() + scrollY) <= dp(24);
            follow = bottom;
            jumpLatest.setVisibility(bottom ? View.GONE : View.VISIBLE);
        });

        card.addView(inner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return card;
    }

    private View buildActions() {
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(dp(14), dp(10), dp(14), dp(14));

        TextView export = actionButton("导出", true, v -> exportLogs());
        actions.addView(export, new LinearLayout.LayoutParams(0, dp(42), 1f));

        TextView clear = actionButton("清空当前日志", false, v -> confirmClear());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        cp.leftMargin = dp(8);
        actions.addView(clear, cp);
        return actions;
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
    // 实时刷新 / 导出 / 清空
    // ------------------------------------------------------------------

    private void refresh(boolean force) {
        List<String> lines = Logs.snapshot();
        int count = lines.size();
        String last = count == 0 ? "" : lines.get(count - 1);
        if (!force && count == shownCount && last.equals(shownLast)) {
            return;
        }
        shownCount = count;
        shownLast = last;

        StringBuilder sb = new StringBuilder(count * 96);
        for (String line : lines) {
            sb.append(line).append('\n');
        }
        String text = sb.toString();
        if (!text.equals(shownText)) {
            if (!shownText.isEmpty() && text.startsWith(shownText)) {
                logView.append(text.substring(shownText.length()));
            } else {
                logView.setText(text);
            }
            shownText = text;
        }

        boolean empty = text.isEmpty();
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        scroll.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            jumpLatest.setVisibility(View.GONE);
            fileLabel.setText("等待日志…");
            sizeLabel.setText("");
            setLive(false);
            return;
        }

        File file = Logs.sessionFile();
        fileLabel.setText(file == null ? Logs.DEFAULT_KEY + ".log" : file.getName());
        sizeLabel.setText(count + " 行");
        setLive(true);
        if (follow) {
            scrollToLatest();
        }
    }

    private void setLive(boolean live) {
        liveDot.setTextColor(live ? t.ok : t.text2);
        liveText.setText(live ? "实时" : "空闲");
    }

    private void scrollToLatest() {
        follow = true;
        jumpLatest.setVisibility(View.GONE);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void exportLogs() {
        try {
            LogExport.start(activity);
        } catch (Throwable t2) {
            Logs.w("Tele-Fuck", "export logs from log dialog failed", t2);
            toast("导出失败：" + t2);
        }
    }

    private void confirmClear() {
        new AlertDialog.Builder(activity)
                .setTitle("清空当前日志？")
                .setMessage("将清空内存里的日志和当前日志文件。之后的日志仍会继续记录，"
                        + "不会影响 Telegram 和模块功能。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (dialog, which) -> clearLogs())
                .show();
    }

    private void clearLogs() {
        try {
            Logs.clear();
        } catch (Throwable t2) {
            Logs.w("Tele-Fuck", "clear logs failed", t2);
        }
        shownText = "";
        shownCount = -1;
        shownLast = "";
        logView.setText("");
        refresh(true);
        toast("已清空当前日志");
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------

    private TextView text(String value, float sizeSp, Typeface typeface, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTypeface(typeface);
        view.setTextColor(color);
        return view;
    }

    private TfIconView icon(int icon, int color, int sizeDp) {
        return new TfIconView(activity).icon(icon).color(color).size(sizeDp);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(float value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String text) {
        try {
            Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
            // Toast 失败不影响主流程
        }
    }
}
