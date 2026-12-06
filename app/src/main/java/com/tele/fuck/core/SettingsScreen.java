package com.tele.fuck.core;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.tele.fuck.features.Features;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Tele-Fuck 设置面板（跑在 Telegram 进程内）。
 *
 * <p>只用 Android 框架控件 + 反射取 Telegram 主题色：不依赖 Telegram 内部 UI 类，
 * 就不会因为宿主改版而炸；颜色取不到时回落到浅色默认值。</p>
 *
 * <p>功能按分组显示，每个分组的标题可以点击折叠/展开（抽屉式），41 项也不会太吵。</p>
 */
public final class SettingsScreen {

    private static final int GROUP_ORDER = 6;

    private SettingsScreen() {
    }

    public static void show(Activity activity) {
        if (activity == null) {
            return;
        }
        // 面板本身就是最好的 Context 来源，顺便确保开关能落盘
        Prefs.attach(activity);
        Context context = activity;
        float density = context.getResources().getDisplayMetrics().density;
        int background = themeColor("key_windowBackgroundWhite", 0xFFFFFFFF);
        int textPrimary = themeColor("key_windowBackgroundWhiteBlackText", 0xFF000000);
        int textSecondary = themeColor("key_windowBackgroundWhiteGrayText2", 0xFF8A8A8A);
        int headerColor = themeColor("key_windowBackgroundWhiteBlueHeader", 0xFF2F8FD8);
        int divider = blend(background, textPrimary, 0.12f);

        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(density, 10), dp(density, 16), dp(density, 10), dp(density, 16));

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBackground = new GradientDrawable();
        cardBackground.setColor(background);
        cardBackground.setCornerRadius(dp(density, 14));
        card.setBackground(cardBackground);
        root.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- 标题栏 ----
        LinearLayout titleBar = new LinearLayout(context);
        titleBar.setOrientation(LinearLayout.VERTICAL);
        titleBar.setPadding(dp(density, 18), dp(density, 14), dp(density, 18), dp(density, 8));

        TextView title = new TextView(context);
        title.setText("Tele-Fuck");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTextColor(textPrimary);
        title.getPaint().setFakeBoldText(true);
        titleBar.addView(title);

        final TextView subtitle = new TextView(context);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        subtitle.setTextColor(textSecondary);
        subtitle.setPadding(0, dp(density, 3), 0, 0);
        titleBar.addView(subtitle);

        LinearLayout quick = new LinearLayout(context);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        quick.setGravity(Gravity.CENTER_VERTICAL);
        quick.setPadding(0, dp(density, 10), 0, 0);
        TextView enableAll = quickButton(context, density, "全部开启", headerColor);
        TextView disableAll = quickButton(context, density, "全部关闭", headerColor);
        TextView exportLogs = quickButton(context, density, "导出日志", headerColor);
        quick.addView(enableAll);
        quick.addView(spacer(context, density, 16));
        quick.addView(disableAll);
        quick.addView(spacer(context, density, 16));
        quick.addView(exportLogs);
        titleBar.addView(quick);

        card.addView(titleBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(dividerView(context, divider));

        // ---- 可折叠的分组列表 ----
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final List<Runnable> refreshers = new ArrayList<>();
        final List<Section> sections = new ArrayList<>();
        for (int group = 0; group < GROUP_ORDER; group++) {
            List<Feature> groupFeatures = Features.ofGroup(group);
            if (groupFeatures.isEmpty()) {
                continue;
            }
            sections.add(addSection(context, density, list, group, groupFeatures,
                    textPrimary, textSecondary, divider, headerColor, refreshers, subtitle));
        }
        updateCounter(subtitle);

        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        card.addView(dividerView(context, divider));
        TextView footer = new TextView(context);
        footer.setText("Telegram " + safe(Version.hostString()) + " · 模块支持 "
                + Version.format(Version.MIN_SUPPORTED) + " 及以上");
        footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        footer.setTextColor(textSecondary);
        footer.setPadding(dp(density, 18), dp(density, 10), dp(density, 18), dp(density, 14));
        card.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        enableAll.setOnClickListener(v -> {
            setAll(true);
            refreshAll(refreshers);
            updateCounter(subtitle);
        });
        disableAll.setOnClickListener(v -> {
            setAll(false);
            refreshAll(refreshers);
            updateCounter(subtitle);
        });
        exportLogs.setOnClickListener(v -> LogExport.start(activity));

        dialog.setContentView(root);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            }
        }
        dialog.show();
    }

    /** 一个可折叠分组：标题 + 内容。 */
    private static final class Section {
        final LinearLayout body;
        final TextView header;
        final String label;
        final int count;

        Section(LinearLayout body, TextView header, String label, int count) {
            this.body = body;
            this.header = header;
            this.label = label;
            this.count = count;
        }

        void apply(boolean expanded) {
            body.setVisibility(expanded ? View.VISIBLE : View.GONE);
            header.setText((expanded ? "▾  " : "▸  ") + label + "   (" + count + ")");
        }

        boolean expanded() {
            return body.getVisibility() == View.VISIBLE;
        }
    }

    private static Section addSection(Context context, float density, LinearLayout parent, int group,
                                      List<Feature> groupFeatures, int textPrimary, int textSecondary,
                                      int divider, int headerColor, List<Runnable> refreshers,
                                      final TextView counter) {
        LinearLayout section = new LinearLayout(context);
        section.setOrientation(LinearLayout.VERTICAL);

        final String label = groupTitle(group);
        final int count = groupFeatures.size();
        final TextView header = sectionHeader(context, density, headerColor, label, count);
        section.addView(header);

        final LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        for (Feature feature : groupFeatures) {
            body.addView(featureRow(context, density, textPrimary, textSecondary, divider,
                    feature, refreshers, counter));
        }
        section.addView(body);

        final Section model = new Section(body, header, label, count);
        // 默认全部折叠：41 个开关平铺太长，先看到 5 个分组，点哪个展开哪个
        model.apply(false);
        header.setOnClickListener(v -> model.apply(!model.expanded()));

        parent.addView(section);
        return model;
    }

    private static void refreshAll(List<Runnable> refreshers) {
        for (Runnable refresher : refreshers) {
            refresher.run();
        }
    }

    private static void setAll(boolean value) {
        for (Feature feature : Features.visible()) {
            if (feature.versionOk()) {
                Prefs.setBoolean(feature.id, value);
            }
        }
    }

    private static void updateCounter(TextView counter) {
        if (counter == null) {
            return;
        }
        int enabled = 0;
        List<Feature> visible = Features.visible();
        for (Feature feature : visible) {
            if (Prefs.on(feature.id, Features.defaultOn(feature))) {
                enabled++;
            }
        }
        counter.setText("已开启 " + enabled + " / " + visible.size() + " 项 · 点分组标题展开/收起 · 改完立即生效");
    }

    private static View featureRow(Context context, float density, int textPrimary, int textSecondary,
                                   int divider, final Feature feature, final List<Runnable> refreshers,
                                   final TextView counter) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(density, 18), dp(density, 11), dp(density, 14), dp(density, 11));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView label = new TextView(context);
        label.setText(feature.title);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        label.setTextColor(textPrimary);
        texts.addView(label);

        if (!TextUtils.isEmpty(feature.summary)) {
            TextView summary = new TextView(context);
            summary.setText(feature.summary);
            summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            summary.setTextColor(textSecondary);
            summary.setPadding(0, dp(density, 2), dp(density, 8), 0);
            texts.addView(summary);
        }

        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Switch toggle = new Switch(context);
        toggle.setChecked(Prefs.on(feature.id, Features.defaultOn(feature)));
        toggle.setEnabled(feature.versionOk());
        toggle.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                Prefs.setBoolean(feature.id, isChecked);
                Logs.i("Tele-Fuck", "setting " + feature.id + " -> " + isChecked);
                updateCounter(counter);
            }
        });
        row.addView(toggle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        refreshers.add(new Runnable() {
            @Override
            public void run() {
                toggle.setChecked(Prefs.on(feature.id, Features.defaultOn(feature)));
            }
        });

        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrapper.addView(dividerView(context, divider));
        return wrapper;
    }

    private static TextView sectionHeader(Context context, float density, int color, String text, int count) {
        TextView header = new TextView(context);
        header.setText("▾  " + text + "   (" + count + ")");
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        header.setTextColor(color);
        header.getPaint().setFakeBoldText(true);
        header.setPadding(dp(density, 18), dp(density, 16), dp(density, 18), dp(density, 8));
        return header;
    }

    private static TextView quickButton(Context context, float density, String text, int color) {
        TextView button = new TextView(context);
        button.setText(text);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        button.setTextColor(color);
        button.getPaint().setFakeBoldText(true);
        button.setPadding(0, dp(density, 2), 0, dp(density, 2));
        return button;
    }

    private static View spacer(Context context, float density, int widthDp) {
        View view = new View(context);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(density, widthDp), 1));
        return view;
    }

    private static View dividerView(Context context, int color) {
        View view = new View(context);
        view.setBackgroundColor(color);
        view.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return view;
    }

    private static int dp(float density, int value) {
        return (int) (value * density + 0.5f);
    }

    private static int blend(int from, int to, float ratio) {
        int r = (int) (Color.red(from) * (1 - ratio) + Color.red(to) * ratio);
        int g = (int) (Color.green(from) * (1 - ratio) + Color.green(to) * ratio);
        int b = (int) (Color.blue(from) * (1 - ratio) + Color.blue(to) * ratio);
        return Color.rgb(r, g, b);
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

    /** 反射取 Telegram 主题色；失败回落。 */
    private static int themeColor(String key, int fallback) {
        try {
            Class<?> theme = Class.forName("org.telegram.ui.ActionBar.Theme");
            int keyValue = theme.getField(key).getInt(null);
            Method getColor = theme.getMethod("getColor", int.class);
            return (Integer) getColor.invoke(null, keyValue);
        } catch (Throwable ignored) {
            return fallback;
        }
    }
}
