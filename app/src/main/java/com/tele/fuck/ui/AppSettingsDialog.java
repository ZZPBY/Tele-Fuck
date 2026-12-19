package com.tele.fuck.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 模块 App 的「设置」弹窗。
 *
 * <p>目前只有一项：隐藏手机桌面上的应用图标。启动入口独立成 {@code LauncherAlias}，
 * 这里只开关这个 alias；{@code MainActivity} 仍保留 LSPosed / Vector 的模块设置入口，
 * 所以隐藏桌面图标后仍可从模块管理器打开本应用恢复。</p>
 */
public final class AppSettingsDialog {

    private static final String LAUNCHER_ALIAS = "com.tele.fuck.LauncherAlias";

    private AppSettingsDialog() {
    }

    /** 桌面图标当前是否被隐藏。 */
    public static boolean isLauncherHidden(Context context) {
        if (context == null) {
            return false;
        }
        try {
            int state = context.getPackageManager().getComponentEnabledSetting(
                    new ComponentName(context.getPackageName(), LAUNCHER_ALIAS));
            return state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                    || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void setLauncherHidden(Activity activity, boolean hidden) {
        PackageManager pm = activity.getPackageManager();
        ComponentName alias = new ComponentName(activity.getPackageName(), LAUNCHER_ALIAS);
        int state = hidden
                ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                : PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        pm.setComponentEnabledSetting(alias, state, PackageManager.DONT_KILL_APP);
    }

    public static void show(final Activity activity, final UiTokens t) {
        if (activity == null) {
            return;
        }
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout wrapper = new FrameLayout(activity);
        int margin = dp(activity, 22);
        wrapper.setPadding(margin, 0, margin, 0);

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 18), dp(activity, 18), dp(activity, 18), dp(activity, 14));
        card.setBackground(t.roundStroke(t.surface, t.divider, 22f, 1f));
        card.setElevation(dp(activity, 8));
        wrapper.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = text(activity, "设置", 16f, UiTokens.bold(), t.text);
        card.addView(title, matchWrap());
        TextView hint = text(activity, "仅修改本机桌面显示，可随时恢复", 9.5f,
                UiTokens.regular(), t.text2);
        hint.setPadding(0, dp(activity, 4), 0, dp(activity, 14));
        card.addView(hint, matchWrap());

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(activity, 12), dp(activity, 11), dp(activity, 12), dp(activity, 11));
        row.setBackground(t.rippleRound(t.surface2, t.press(), 14f));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView label = text(activity, "隐藏桌面图标", 12f, UiTokens.medium(), t.text);
        texts.addView(label, matchWrap());
        TextView desc = text(activity, "不在手机桌面显示 Tele-Fuck 图标", 9.5f,
                UiTokens.regular(), t.text2);
        desc.setPadding(0, dp(activity, 2), 0, 0);
        texts.addView(desc, matchWrap());
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TfSwitch toggle = new TfSwitch(activity).colors(t.switchOff, t.switchOn);
        toggle.setCheckedSilently(isLauncherHidden(activity));
        toggle.setContentDescription("隐藏桌面图标");
        toggle.listener((view, checked) -> {
            try {
                setLauncherHidden(activity, checked);
                Toast.makeText(activity,
                        checked
                                ? "桌面图标已隐藏；可从 LSPosed / Vector 的模块设置打开本应用"
                                : "桌面图标已恢复",
                        Toast.LENGTH_LONG).show();
            } catch (Throwable t2) {
                toggle.setCheckedSilently(!checked);
                Toast.makeText(activity, "修改桌面图标失败：" + t2, Toast.LENGTH_LONG).show();
            }
        });
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(
                dp(activity, 46), dp(activity, 27));
        toggleParams.leftMargin = dp(activity, 12);
        row.addView(toggle, toggleParams);
        row.setOnClickListener(v -> toggle.performClick());
        card.addView(row, matchWrap());

        TextView note = text(activity,
                "隐藏后仍可从 LSPosed / Vector 的模块设置打开本应用恢复。",
                9f, UiTokens.regular(), t.text2);
        note.setPadding(dp(activity, 2), dp(activity, 10), dp(activity, 2), 0);
        card.addView(note, matchWrap());

        TextView done = text(activity, "完成", 12f, UiTokens.medium(), t.accent);
        done.setGravity(Gravity.CENTER);
        done.setPadding(dp(activity, 14), dp(activity, 8), dp(activity, 14), dp(activity, 8));
        done.setBackground(t.rippleRound(t.chip, t.press(), 12f));
        done.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams doneParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        doneParams.gravity = Gravity.END;
        doneParams.topMargin = dp(activity, 12);
        card.addView(done, doneParams);

        dialog.setContentView(wrapper);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.45f;
            window.setAttributes(lp);
        }
        dialog.show();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private static TextView text(Context context, String value, float sizeSp, Typeface tf,
                                 int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTypeface(tf);
        view.setTextColor(color);
        return view;
    }

    private static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static int dp(Context context, float value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }
}
