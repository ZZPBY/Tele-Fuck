package com.tele.fuck.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.TouchDelegate;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import com.tele.fuck.core.Feature;
import com.tele.fuck.features.Features;
import com.tele.fuck.core.LogExport;
import com.tele.fuck.core.Logs;
import com.tele.fuck.core.Prefs;
import com.tele.fuck.core.Version;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 方案 A「原生 · Telegram」设置面板。
 *
 * <p>全部用 Android 框架控件 + 手绘 View：跑在 Telegram 进程里，不依赖宿主 UI 类、
 * 不依赖插件 drawable（宿主进程拿不到模块资源）。颜色由 {@link UiTokens} 从宿主主题读取。</p>
 */
public final class TfSettingsDialog {

    private final Activity activity;
    private final UiTokens t;
    private final float density;

    private Dialog dialog;
    private ScrollView scroll;
    private EditText search;
    private LinearLayout filterChip;
    private TfIconView filterIcon;
    private TextView filterLabel;
    private TextView summaryValue;
    private TfRingView ring;
    private LinearLayout list;
    private TextView empty;
    private final List<GroupSection> sections = new ArrayList<>();

    private boolean onlyEnabled;

    private TfSettingsDialog(Activity activity) {
        this.activity = activity;
        this.t = UiTokens.forHost(activity);
        this.density = activity.getResources().getDisplayMetrics().density;
    }

    public static void show(Activity activity) {
        Prefs.attach(activity);
        new TfSettingsDialog(activity).open();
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
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.show();
        Window shown = dialog.getWindow();
        if (shown != null) {
            shown.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
        }
    }

    // ------------------------------------------------------------------
    // 根布局
    // ------------------------------------------------------------------

    private View buildRoot() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(t.bg);

        root.addView(buildTopBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));

        scroll = new ScrollView(activity);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), 0, dp(14), dp(20));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        content.addView(buildSummary(), margins(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, dp(4), 0, dp(11)));
        content.addView(buildSearchRow(), margins(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, 0, 0, dp(11)));

        list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        content.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int index = 0;
        for (int group = 0; group < 6; group++) {
            List<Feature> features = Features.ofGroup(group);
            if (features.isEmpty()) {
                continue;
            }
            GroupSection section = new GroupSection(group, features, index == 0);
            sections.add(section);
            list.addView(section.card);
            index++;
        }

        empty = text("没有匹配的功能", 11f, UiTokens.regular(), t.text2);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, dp(26), 0, dp(20));
        empty.setVisibility(View.GONE);
        content.addView(empty, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView foot = text("Telegram " + safe(Version.hostString()) + " · 模块 "
                        + Version.MODULE_VERSION + "\n修改立即生效，不需要重启 Telegram",
                8f, UiTokens.regular(), t.text2);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(dp(2), 1f);
        foot.setPadding(0, dp(12), 0, 0);
        content.addView(foot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(buildBottomBar(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(67)));

        refreshAll();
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

        TextView title = text("Tele-Fuck", 16f, UiTokens.medium(), t.text);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        bar.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TfIconView more = icon(TfIcons.MORE, t.text, 19);
        more.setPadding(dp(9.5f), dp(9.5f), dp(9.5f), dp(9.5f));
        more.setBackground(t.rippleCircle(t.press()));
        more.setOnClickListener(this::showMenu);
        bar.addView(more, new LinearLayout.LayoutParams(dp(38), dp(38)));
        return bar;
    }

    private View buildSummary() {
        TfGradientCard card = new TfGradientCard(activity, t.hero, 22f, 5f);
        LinearLayout inner = new LinearLayout(activity);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        inner.setPadding(dp(16), dp(15), dp(15), dp(15));

        LinearLayout left = new LinearLayout(activity);
        left.setOrientation(LinearLayout.VERTICAL);

        TextView eyebrow = text("TELE-FUCK · 模块 " + Version.MODULE_VERSION,
                9f, UiTokens.medium(), UiTokens.withAlpha(t.heroInk, 0.74f));
        eyebrow.setLetterSpacing(0.12f);
        left.addView(eyebrow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        summaryValue = new TextView(activity);
        summaryValue.setIncludeFontPadding(false);
        summaryValue.setTextColor(t.heroInk);
        summaryValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        summaryValue.setLineSpacing(0f, 1f);
        summaryValue.setPadding(0, dp(5), 0, 0);
        left.addView(summaryValue, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView sub = text("支持 Telegram " + Version.format(Version.MIN_SUPPORTED)
                + " – " + Version.format(Version.MAX_TESTED), 9f, UiTokens.regular(), t.heroMeta);
        sub.setPadding(0, dp(6), 0, 0);
        left.addView(sub, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        inner.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        int center = t.heroInk == Color.WHITE
                ? UiTokens.withAlpha(UiTokens.mix(t.hero[2], 0xFF000000, 0.2f), 0.5f)
                : UiTokens.withAlpha(Color.WHITE, 0.55f);
        ring = new TfRingView(activity);
        ring.colors(t.heroInk, UiTokens.withAlpha(t.heroInk, 0.26f), center, t.heroInk);
        LinearLayout.LayoutParams ringParams = new LinearLayout.LayoutParams(dp(62), dp(62));
        ringParams.leftMargin = dp(10);
        inner.addView(ring, ringParams);

        card.addView(inner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private View buildSearchRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(13), 0, dp(12), 0);
        box.setBackground(t.round(t.surface, 20.5f));
        box.setElevation(dp(1));
        box.setMinimumHeight(dp(41));

        TfIconView searchIcon = icon(TfIcons.SEARCH, t.text2, 15);
        LinearLayout.LayoutParams sip = new LinearLayout.LayoutParams(dp(15), dp(15));
        sip.rightMargin = dp(8);
        box.addView(searchIcon, sip);

        search = new EditText(activity);
        search.setBackground(null);
        search.setSingleLine(true);
        search.setIncludeFontPadding(false);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        search.setTextColor(t.text);
        search.setHintTextColor(t.text2);
        search.setHint("搜索 " + Features.visible().size() + " 项功能");
        search.setPadding(0, 0, 0, 0);
        search.setMinimumHeight(0);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        box.addView(search, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        row.addView(box, new LinearLayout.LayoutParams(0, dp(41), 1f));

        filterChip = new LinearLayout(activity);
        filterChip.setOrientation(LinearLayout.HORIZONTAL);
        filterChip.setGravity(Gravity.CENTER);
        filterChip.setPadding(dp(11), 0, dp(11), 0);
        filterChip.setBackground(t.chipBg(false));
        filterChip.setOnClickListener(v -> {
            onlyEnabled = !onlyEnabled;
            applyFilter();
        });
        filterIcon = icon(TfIcons.CHECK, t.text2, 12);
        LinearLayout.LayoutParams fip = new LinearLayout.LayoutParams(dp(12), dp(12));
        fip.rightMargin = dp(5);
        filterChip.addView(filterIcon, fip);
        filterLabel = text("已开启", 10f, UiTokens.medium(), t.text2);
        filterLabel.setSingleLine(true);
        filterChip.addView(filterLabel);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(41));
        fp.leftMargin = dp(8);
        row.addView(filterChip, fp);

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                applyFilter();
            }
        });
        updateFilterChip();
        return row;
    }

    private View buildBottomBar() {
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(t.surface);

        View divider = new View(activity);
        divider.setBackgroundColor(t.divider);
        wrap.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));

        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        wrap.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(66)));

        bar.addView(action("全部开启", TfIcons.CHECK, t.accent, true,
                v -> confirmSetAll(true)), new LinearLayout.LayoutParams(0, dp(42), 1f));
        bar.addView(verticalDivider(), verticalDividerParams());
        bar.addView(action("全部关闭", TfIcons.CLOSE, t.text2, false,
                v -> confirmSetAll(false)), new LinearLayout.LayoutParams(0, dp(42), 1f));
        bar.addView(verticalDivider(), verticalDividerParams());
        bar.addView(action("导出日志", TfIcons.DOWNLOAD, t.text2, false,
                v -> exportLogs()), new LinearLayout.LayoutParams(0, dp(42), 1f));
        return wrap;
    }

    private View action(String label, int iconId, int color, boolean primary,
                        View.OnClickListener click) {
        LinearLayout action = new LinearLayout(activity);
        action.setOrientation(LinearLayout.HORIZONTAL);
        action.setGravity(Gravity.CENTER);
        action.setBackground(t.rippleRound(t.press(), 12f));
        action.setOnClickListener(click);

        TfIconView icon = icon(iconId, color, 14);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(14), dp(14));
        ip.rightMargin = dp(5);
        action.addView(icon, ip);

        TextView text = text(label, 10.5f, primary ? UiTokens.medium() : UiTokens.regular(), color);
        text.setSingleLine(true);
        action.addView(text);
        return action;
    }

    private View verticalDivider() {
        View view = new View(activity);
        view.setBackgroundColor(t.divider);
        return view;
    }

    private LinearLayout.LayoutParams verticalDividerParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(1), dp(24));
        p.leftMargin = dp(2);
        p.rightMargin = dp(2);
        return p;
    }

    // ------------------------------------------------------------------
    // 过滤 / 刷新
    // ------------------------------------------------------------------

    private void applyFilter() {
        if (search == null) {
            return;
        }
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        boolean filtering = !query.isEmpty() || onlyEnabled;
        int visibleRows = 0;

        for (GroupSection section : sections) {
            int matches = 0;
            for (RowView row : section.rows) {
                boolean match = query.isEmpty()
                        || (row.feature.title + " " + (row.summaryText == null ? "" : row.summaryText))
                        .toLowerCase(Locale.ROOT).contains(query);
                if (onlyEnabled) {
                    match = match && Prefs.on(row.feature.id, Features.defaultOn(row.feature));
                }
                row.matched = match;
                if (match) {
                    matches++;
                }
            }
            section.hasMatches = matches > 0;
            if (filtering) {
                section.card.setVisibility(section.hasMatches ? View.VISIBLE : View.GONE);
                section.setOpen(section.hasMatches, false);
                section.applyRows(true);
            } else {
                section.card.setVisibility(View.VISIBLE);
                section.setOpen(section.userOpen, false);
                section.applyRows(false);
            }
            visibleRows += matches;
        }

        if (empty != null) {
            empty.setVisibility(filtering && visibleRows == 0 ? View.VISIBLE : View.GONE);
        }
        updateFilterChip();
    }

    private void updateFilterChip() {
        if (filterChip == null) {
            return;
        }
        filterChip.setBackground(t.chipBg(onlyEnabled));
        filterLabel.setTextColor(onlyEnabled ? t.accent : t.text2);
        filterIcon.color(onlyEnabled ? t.accent : t.text2);
    }

    private void refreshAll() {
        updateSummary();
        for (GroupSection section : sections) {
            section.syncSwitches();
            section.updateSub();
        }
        updateFilterChip();
    }

    private void afterToggle() {
        updateSummary();
        for (GroupSection section : sections) {
            section.updateSub();
        }
        if (onlyEnabled) {
            applyFilter();
        }
    }

    private void updateSummary() {
        int total = Features.visible().size();
        int enabled = enabledCount();
        if (summaryValue != null) {
            String number = String.valueOf(enabled);
            float scaled = activity.getResources().getDisplayMetrics().scaledDensity;
            int bigPx = Math.round(33f * scaled);
            int smallPx = Math.round(10f * scaled);
            SpannableString text = new SpannableString(number + " / " + total + " 项已开启");
            text.setSpan(new AbsoluteSizeSpan(bigPx), 0, number.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new ForegroundColorSpan(t.heroInk), 0, number.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new AbsoluteSizeSpan(smallPx), number.length(), text.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new ForegroundColorSpan(t.heroSub), number.length(), text.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            summaryValue.setText(text);
        }
        if (ring != null) {
            ring.setProgress(enabled, total);
        }
    }

    private int enabledCount() {
        int enabled = 0;
        for (Feature feature : Features.visible()) {
            if (Prefs.on(feature.id, Features.defaultOn(feature))) {
                enabled++;
            }
        }
        return enabled;
    }

    // ------------------------------------------------------------------
    // 批量操作 / 菜单
    // ------------------------------------------------------------------

    private void confirmSetAll(boolean value) {
        int total = Features.visible().size();
        int supported = 0;
        for (Feature feature : Features.visible()) {
            if (feature.versionOk()) {
                supported++;
            }
        }
        String title = value ? "全部开启？" : "全部关闭？";
        String message = value
                ? "将打开 " + supported + " 项可见功能"
                + (supported < total ? "（另有 " + (total - supported) + " 项不支持当前 Telegram 版本，会跳过）" : "")
                + "。\n\n这些功能会立即生效，可随时单独关闭。"
                : "将关闭全部 " + total + " 项可见功能。\n\n不会影响两个默认开启的二维码能力。";
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, which) -> {
                    for (Feature feature : Features.visible()) {
                        if (value && !feature.versionOk()) {
                            continue;
                        }
                        Prefs.setBoolean(feature.id, value);
                        feature.onToggle();
                    }
                    refreshAll();
                    applyFilter();
                })
                .show();
    }

    private void exportLogs() {
        try {
            LogExport.start(activity);
        } catch (Throwable t) {
            Logs.w("Tele-Fuck", "export logs from settings failed", t);
        }
    }

    private void showMenu(View anchor) {
        PopupMenu menu = new PopupMenu(activity, anchor);
        menu.getMenu().add(0, 1, 0, "全部开启");
        menu.getMenu().add(0, 2, 1, "全部关闭");
        menu.getMenu().add(0, 3, 2, "导出日志");
        menu.getMenu().add(0, 4, 3, "关于");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    confirmSetAll(true);
                    return true;
                case 2:
                    confirmSetAll(false);
                    return true;
                case 3:
                    exportLogs();
                    return true;
                case 4:
                    showAbout();
                    return true;
                default:
                    return false;
            }
        });
        menu.show();
    }

    private void showAbout() {
        String message = "Tele-Fuck " + Version.MODULE_VERSION
                + "\n支持 Telegram " + Version.format(Version.MIN_SUPPORTED)
                + " – " + Version.format(Version.MAX_TESTED)
                + (Version.hostString() == null ? "" : "\n当前宿主 " + Version.hostString())
                + "\n\n44 项增强（42 个可见开关 + 2 个二维码能力）"
                + "\n所有可见功能默认关闭，修改立即生效。";
        new AlertDialog.Builder(activity)
                .setTitle("关于 Tele-Fuck")
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
    }

    // ------------------------------------------------------------------
    // 小组件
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

    private View divider() {
        View view = new View(activity);
        view.setBackgroundColor(t.divider);
        return view;
    }

    private int dp(float value) {
        return (int) (value * density + 0.5f);
    }

    private LinearLayout.LayoutParams margins(int width, int height,
                                              int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.setMargins(left, top, right, bottom);
        return params;
    }

    private static String safe(String text) {
        return text == null ? Version.TELEGRAM_VERSION : text;
    }

    private static String groupTitle(int group) {
        switch (group) {
            case Feature.GROUP_UNLOCK:
                return "解锁与媒体";
            case Feature.GROUP_MESSAGE:
                return "消息与隐私";
            case Feature.GROUP_TIME:
                return "时间与资料";
            case Feature.GROUP_UI:
                return "界面";
            case Feature.GROUP_INPUT:
                return "发送与输入";
            default:
                return "其它";
        }
    }

    private static int groupIcon(int group) {
        switch (group) {
            case Feature.GROUP_MESSAGE:
                return TfIcons.SHIELD;
            case Feature.GROUP_TIME:
                return TfIcons.CLOCK;
            case Feature.GROUP_UI:
                return TfIcons.LAYOUT;
            case Feature.GROUP_INPUT:
                return TfIcons.SEND;
            default:
                return TfIcons.UNLOCK;
        }
    }

    // ------------------------------------------------------------------
    // 分组
    // ------------------------------------------------------------------

    private final class GroupSection {
        final int group;
        final List<Feature> features;
        final List<RowView> rows = new ArrayList<>();
        final LinearLayout card;
        final LinearLayout body;
        final LinearLayout rowBox;
        final TextView sub;
        final TextView showAll;
        final TfIconView chevron;
        boolean userOpen;
        boolean expandedAll;
        boolean hasMatches = true;

        GroupSection(int group, List<Feature> features, boolean defaultOpen) {
            this.group = group;
            this.features = features;
            this.userOpen = defaultOpen;

            card = new LinearLayout(activity);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(t.cardBg());
            card.setClipToOutline(true);
            card.setElevation(dp(2));
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardParams.bottomMargin = dp(8);
            card.setLayoutParams(cardParams);

            LinearLayout header = new LinearLayout(activity);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setMinimumHeight(dp(55));
            header.setPadding(dp(10), dp(6), dp(12), dp(6));
            header.setBackground(t.rippleRound(t.press(), 18f));
            header.setOnClickListener(v -> {
                if (isFiltering()) {
                    return;
                }
                userOpen = !userOpen;
                setOpen(userOpen, true);
                applyRows(false);
            });

            FrameLayout tile = new FrameLayout(activity);
            tile.setBackground(t.round(t.groupIconBg(group), 11f));
            TfIconView groupIconView = icon(groupIcon(group), t.groupColor(group), 17);
            tile.addView(groupIconView, new FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER));
            LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(dp(35), dp(35));
            tileParams.rightMargin = dp(10);
            header.addView(tile, tileParams);

            LinearLayout texts = new LinearLayout(activity);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView title = text(groupTitle(group), 13.5f, UiTokens.medium(), t.text);
            texts.addView(title, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            sub = text("", 9.5f, UiTokens.regular(), t.text2);
            sub.setPadding(0, dp(2), 0, 0);
            texts.addView(sub, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            header.addView(texts, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            chevron = icon(TfIcons.CHEVRON, t.text2, 15);
            chevron.setRotation(defaultOpen ? 180f : 0f);
            LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(dp(15), dp(15));
            chevronParams.leftMargin = dp(8);
            header.addView(chevron, chevronParams);

            body = new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setVisibility(defaultOpen ? View.VISIBLE : View.GONE);
            rowBox = new LinearLayout(activity);
            rowBox.setOrientation(LinearLayout.VERTICAL);
            body.addView(rowBox, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            showAll = text("", 10f, UiTokens.medium(), t.accent);
            showAll.setGravity(Gravity.CENTER);
            showAll.setMinHeight(dp(33));
            showAll.setBackground(t.rippleRound(t.press(), 0f));
            showAll.setOnClickListener(v -> {
                expandedAll = true;
                applyRows(false);
            });
            showAll.setVisibility(View.GONE);
            body.addView(showAll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(33)));

            card.addView(header, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            card.addView(body, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            for (int i = 0; i < features.size(); i++) {
                RowView row = new RowView(features.get(i), i == features.size() - 1);
                rows.add(row);
                rowBox.addView(row.wrapper, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            updateSub();
            applyRows(false);
        }

        void setOpen(boolean open, boolean animate) {
            if ((body.getVisibility() == View.VISIBLE) == open) {
                return;
            }
            if (animate) {
                try {
                    TransitionManager.beginDelayedTransition(card, new AutoTransition()
                            .setDuration(180));
                } catch (Throwable ignored) {
                    // 没有动画环境时直接切
                }
            }
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            if (animate) {
                chevron.animate().rotation(open ? 180f : 0f).setDuration(180).start();
            } else {
                chevron.setRotation(open ? 180f : 0f);
            }
        }

        void applyRows(boolean filtering) {
            if (filtering) {
                for (RowView row : rows) {
                    row.wrapper.setVisibility(row.matched ? View.VISIBLE : View.GONE);
                }
                showAll.setVisibility(View.GONE);
                return;
            }
            if (!userOpen) {
                for (RowView row : rows) {
                    row.wrapper.setVisibility(View.GONE);
                }
                showAll.setVisibility(View.GONE);
                return;
            }
            int hidden = Math.max(0, rows.size() - 4);
            for (int i = 0; i < rows.size(); i++) {
                rows.get(i).wrapper.setVisibility(expandedAll || i < 4 ? View.VISIBLE : View.GONE);
            }
            boolean canExpand = !expandedAll && hidden > 0;
            showAll.setVisibility(canExpand ? View.VISIBLE : View.GONE);
            if (hidden > 0) {
                showAll.setText("展开其余 " + hidden + " 项 ›");
            }
        }

        void updateSub() {
            int enabled = 0;
            for (Feature feature : features) {
                if (Prefs.on(feature.id, Features.defaultOn(feature))) {
                    enabled++;
                }
            }
            sub.setText(features.size() + " 项 · " + enabled + " 项已开启");
        }

        void syncSwitches() {
            for (RowView row : rows) {
                row.sync();
            }
        }
    }

    private boolean isFiltering() {
        return onlyEnabled || (search != null
                && search.getText().toString().trim().length() > 0);
    }

    // ------------------------------------------------------------------
    // 行
    // ------------------------------------------------------------------

    private final class RowView {
        final Feature feature;
        final LinearLayout wrapper;
        final TfSwitch toggle;
        final String summaryText;
        final TextView titleView;
        final TextView summaryView;
        boolean matched = true;

        RowView(Feature feature, boolean last) {
            this.feature = feature;
            this.summaryText = feature.summary == null ? "" : feature.summary;

            wrapper = new LinearLayout(activity);
            wrapper.setOrientation(LinearLayout.VERTICAL);

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(55));
            row.setPadding(dp(12), dp(8), dp(12), dp(8));

            LinearLayout texts = new LinearLayout(activity);
            texts.setOrientation(LinearLayout.VERTICAL);
            titleView = text(feature.title, 13f, UiTokens.medium(), t.text);
            texts.addView(titleView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            String detail = summaryText;
            if (!feature.versionOk()) {
                String need = "需要 Telegram ≥ " + Version.format(feature.minVersion);
                detail = detail.isEmpty() ? need : detail + " · " + need;
            }
            summaryView = text(detail, 9.5f, UiTokens.regular(), t.text2);
            summaryView.setLineSpacing(dp(2), 1f);
            summaryView.setMaxLines(2);
            summaryView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (!detail.isEmpty()) {
                summaryView.setPadding(0, dp(2), 0, 0);
                texts.addView(summaryView, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            row.addView(texts, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            toggle = new TfSwitch(activity);
            toggle.colors(t.switchOff, t.switchOn);
            toggle.setContentDescription(feature.title);
            toggle.setCheckedSilently(Prefs.on(feature.id, Features.defaultOn(feature)));
            if (!feature.versionOk()) {
                toggle.setEnabled(false);
                toggle.setAlpha(0.45f);
                titleView.setAlpha(0.55f);
            }
            toggle.listener((view, checked) -> {
                Prefs.setBoolean(feature.id, checked);
                Logs.i("Tele-Fuck", "setting " + feature.id + " -> " + checked);
                feature.onToggle();
                afterToggle();
            });
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(46), dp(27));
            tp.leftMargin = dp(10);
            row.addView(toggle, tp);

            row.post(() -> {
                Rect rect = new Rect();
                toggle.getHitRect(rect);
                rect.inset(-dp(10), -dp(10));
                row.setTouchDelegate(new TouchDelegate(rect, toggle));
            });

            wrapper.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (!last) {
                wrapper.addView(divider(), new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 1));
            }
        }

        void sync() {
            toggle.setCheckedSilently(Prefs.on(feature.id, Features.defaultOn(feature)));
        }
    }
}
