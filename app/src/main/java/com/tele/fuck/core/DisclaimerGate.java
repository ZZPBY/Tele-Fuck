package com.tele.fuck.core;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.tele.fuck.ui.UiTokens;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/**
 * 首次加载模块进入宿主时的免责声明门禁。
 *
 * <p>钩 {@code LaunchActivity#onCreate(Bundle)}，在宿主界面创建完成后、且本机尚未确认时，
 * 弹出不可取消的声明页。用户必须逐字输入 {@link DisclaimerText#CONFIRM_PHRASE}
 * （可点「复制」后粘贴，也可长按声明/确认语选择复制），「同意并继续」才会变为可用。
 * 确认后把 {@link DisclaimerText#PREF_KEY} 写入宿主自己的 {@code telefuck} 偏好，
 * 以后启动不再弹出；清除 Telegram 应用数据后视为重新首次加载，会再次要求确认。</p>
 *
 * <p>这不是功能开关：不进入功能列表，也不在设置面板里显示。弹窗只使用 Android 框架控件与
 * {@link UiTokens}，不依赖宿主 UI 类，也不读取安装期宿主静态成员。</p>
 */
public final class DisclaimerGate {

    private static final String TAG = "Tele-Fuck";
    private static final String LAUNCH_ACTIVITY = "org.telegram.ui.LaunchActivity";

    private static volatile Dialog activeDialog;
    private static volatile WeakReference<Activity> activeOwner;

    private DisclaimerGate() {
    }

    /** 安装首次进入宿主时的声明门禁，返回安装的锚点数。 */
    public static int install(final Hooks hooks) {
        int count = 0;
        try {
            Method onCreate = hooks.method(LAUNCH_ACTIVITY, "onCreate", Bundle.class);
            hooks.hook(onCreate, "tf.disclaimer.onCreate", chain -> {
                Object result = chain.proceed();
                Object self = chain.getThisObject();
                if (self instanceof Activity) {
                    Activity activity = (Activity) self;
                    if (!activity.isFinishing()) {
                        try {
                            ensureAccepted(activity);
                        } catch (Throwable t) {
                            Logs.w(TAG, "disclaimer show failed", t);
                        }
                    }
                }
                return result;
            });
            count++;
        } catch (Throwable t) {
            Logs.w(TAG, "disclaimer onCreate anchor unavailable", t);
        }

        try {
            Method onDestroy = hooks.method(LAUNCH_ACTIVITY, "onDestroy");
            hooks.hook(onDestroy, "tf.disclaimer.onDestroy", chain -> {
                Object self = chain.getThisObject();
                if (self instanceof Activity) {
                    dismissFor((Activity) self);
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable t) {
            Logs.w(TAG, "disclaimer onDestroy anchor unavailable", t);
        }
        return count;
    }

    private static void ensureAccepted(Activity activity) {
        Prefs.attach(activity);
        if (Prefs.on(DisclaimerText.PREF_KEY, false)) {
            return;
        }
        Dialog current = activeDialog;
        if (current != null && current.isShowing()) {
            Activity owner = activeOwner == null ? null : activeOwner.get();
            if (owner == activity) {
                return;
            }
            try {
                current.dismiss();
            } catch (Throwable ignored) {
                // 旧 Activity 已销毁时窗口可能已不存在
            }
        }
        showDialog(activity);
    }

    private static void showDialog(final Activity activity) {
        UiTokens t = UiTokens.forHost(activity);
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(buildView(activity, t, dialog));
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d -> clear(dialog));

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }

        activeDialog = dialog;
        activeOwner = new WeakReference<>(activity);
        try {
            dialog.show();
            Window shown = dialog.getWindow();
            if (shown != null) {
                shown.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT);
            }
        } catch (Throwable error) {
            clear(dialog);
            throw error;
        }
    }

    private static View buildView(final Activity activity, final UiTokens t, final Dialog dialog) {
        final float density = activity.getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(t.bg);
        root.setFitsSystemWindows(true);

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(false);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(density, 16), dp(density, 16), dp(density, 16), dp(density, 12));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView eyebrow = text(activity, "首次使用 · 请仔细阅读",
                10f, UiTokens.medium(), t.accent);
        eyebrow.setLetterSpacing(0.08f);
        content.addView(eyebrow, matchWrap());

        TextView title = text(activity, "免责声明", 24f, UiTokens.bold(), t.text);
        title.setLineSpacing(0f, 1.06f);
        LinearLayout.LayoutParams titleParams = matchWrap();
        titleParams.topMargin = dp(density, 3);
        content.addView(title, titleParams);

        TextView intro = text(activity,
                "Tele-Fuck 会通过 LSPosed 修改 Telegram 客户端的运行行为。"
                        + "继续前请完整阅读以下声明，并手动输入指定确认语；如有异议，请退出并卸载本模块。",
                11f, UiTokens.regular(), t.text2);
        intro.setLineSpacing(dp(density, 2), 1f);
        LinearLayout.LayoutParams introParams = matchWrap();
        introParams.topMargin = dp(density, 6);
        content.addView(intro, introParams);

        TextView body = text(activity, DisclaimerText.BODY, 12f, UiTokens.regular(), t.text);
        body.setTextIsSelectable(true);
        body.setLineSpacing(dp(density, 3), 1.02f);
        body.setPadding(dp(density, 13), dp(density, 12), dp(density, 13), dp(density, 12));
        body.setBackground(t.roundStroke(t.surface, t.divider, 16f, 1f));
        LinearLayout.LayoutParams bodyParams = matchWrap();
        bodyParams.topMargin = dp(density, 12);
        content.addView(body, bodyParams);

        TextView copyAll = smallButton(activity, t, "复制声明全文");
        copyAll.setOnClickListener(v -> copy(activity, "免责声明", DisclaimerText.fullText(), "已复制免责声明全文"));
        LinearLayout.LayoutParams copyParams = matchWrap();
        copyParams.topMargin = dp(density, 10);
        content.addView(copyAll, copyParams);

        LinearLayout bottom = new LinearLayout(activity);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackgroundColor(t.bg);
        bottom.setPadding(dp(density, 16), 0, dp(density, 16), dp(density, 14));
        root.addView(bottom, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View divider = new View(activity);
        divider.setBackgroundColor(t.divider);
        bottom.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(density, 1)));

        TextView need = text(activity, "请手动输入以下确认语（可复制后粘贴）",
                10f, UiTokens.medium(), t.text2);
        need.setPadding(0, dp(density, 10), 0, dp(density, 6));
        bottom.addView(need, matchWrap());

        LinearLayout phraseRow = new LinearLayout(activity);
        phraseRow.setOrientation(LinearLayout.HORIZONTAL);
        phraseRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView phrase = text(activity, DisclaimerText.CONFIRM_PHRASE,
                10.5f, UiTokens.medium(), t.accent);
        phrase.setTextIsSelectable(true);
        phrase.setLineSpacing(dp(density, 2), 1f);
        phrase.setPadding(dp(density, 9), dp(density, 6), dp(density, 9), dp(density, 6));
        phrase.setBackground(t.round(t.chip, 10f));
        phraseRow.addView(phrase, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView copyPhrase = smallButton(activity, t, "复制");
        LinearLayout.LayoutParams copyPhraseParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(density, 34));
        copyPhraseParams.leftMargin = dp(density, 8);
        copyPhrase.setOnClickListener(v -> copy(activity, "确认语",
                DisclaimerText.CONFIRM_PHRASE, "已复制确认语"));
        phraseRow.addView(copyPhrase, copyPhraseParams);
        LinearLayout.LayoutParams phraseRowParams = matchWrap();
        phraseRowParams.topMargin = dp(density, 0);
        bottom.addView(phraseRow, phraseRowParams);

        final EditText input = new EditText(activity);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        input.setTextColor(t.text);
        input.setHintTextColor(t.text2);
        input.setHint("在这里手动输入确认语");
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_NONE);
        input.setSingleLine(false);
        input.setMinLines(2);
        input.setMaxLines(4);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setPadding(dp(density, 10), dp(density, 8), dp(density, 10), dp(density, 8));
        input.setBackground(t.roundStroke(t.surface, t.divider, 12f, 1f));
        input.setSelectAllOnFocus(false);
        LinearLayout.LayoutParams inputParams = matchWrap();
        inputParams.topMargin = dp(density, 8);
        bottom.addView(input, inputParams);

        final TextView status = text(activity, "输入完整确认语后才能继续",
                9.5f, UiTokens.regular(), t.text2);
        status.setPadding(0, dp(density, 5), 0, dp(density, 8));
        bottom.addView(status, matchWrap());

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        TextView decline = actionButton(activity, t, "不同意并退出", false);
        actions.addView(decline, new LinearLayout.LayoutParams(0, dp(density, 44), 1f));

        final TextView accept = actionButton(activity, t, "同意并继续", true);
        accept.setEnabled(false);
        accept.setAlpha(0.38f);
        LinearLayout.LayoutParams acceptParams = new LinearLayout.LayoutParams(0, dp(density, 44), 1f);
        acceptParams.leftMargin = dp(density, 8);
        actions.addView(accept, acceptParams);
        bottom.addView(actions, matchWrap());

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                boolean matched = DisclaimerText.matches(s);
                accept.setEnabled(matched);
                accept.setAlpha(matched ? 1f : 0.38f);
                if (matched) {
                    status.setText("确认语已匹配，可以继续");
                    status.setTextColor(t.ok);
                } else {
                    status.setText("输入完整确认语后才能继续");
                    status.setTextColor(t.text2);
                }
            }
        });

        accept.setOnClickListener(v -> {
            if (!DisclaimerText.matches(input.getText())) {
                return;
            }
            Prefs.setBoolean(DisclaimerText.PREF_KEY, true);
            Logs.i(TAG, "disclaimer accepted");
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
        });
        decline.setOnClickListener(v -> {
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
            activity.finishAffinity();
        });

        return root;
    }

    private static TextView actionButton(Activity activity, UiTokens t, String label, boolean primary) {
        TextView button = text(activity, label, 11.5f, UiTokens.medium(),
                primary ? onAccent(t) : t.text2);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setMinHeight(dp(activity, 44));
        button.setPadding(dp(activity, 10), 0, dp(activity, 10), 0);
        if (primary) {
            button.setBackground(t.rippleWrap(t.round(t.accent, 13f), t.press(), 13f));
        } else {
            button.setBackground(t.rippleWrap(
                    t.roundStroke(t.chip, t.divider, 13f, 1f), t.press(), 13f));
        }
        return button;
    }

    private static TextView smallButton(Activity activity, UiTokens t, String label) {
        TextView button = text(activity, label, 10f, UiTokens.medium(), t.text2);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setMinHeight(dp(activity, 34));
        button.setPadding(dp(activity, 10), 0, dp(activity, 10), 0);
        button.setBackground(t.rippleWrap(
                t.roundStroke(t.surface, t.divider, 11f, 1f), t.press(), 11f));
        return button;
    }

    private static int onAccent(UiTokens t) {
        return UiTokens.luminance(t.accent) > 0.66f ? 0xFF0F1621 : Color.WHITE;
    }

    private static TextView text(Activity activity, String value, float sizeSp,
                                 Typeface typeface, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTypeface(typeface);
        view.setTextColor(color);
        return view;
    }

    private static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static int dp(float density, float value) {
        return (int) (value * density + 0.5f);
    }

    private static int dp(Activity activity, float value) {
        return dp(activity.getResources().getDisplayMetrics().density, value);
    }

    private static void copy(Activity activity, String label, String value, String toast) {
        try {
            ClipboardManager manager =
                    (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (manager == null) {
                Toast.makeText(activity, "剪贴板不可用，请长按文本手动复制", Toast.LENGTH_SHORT).show();
                return;
            }
            manager.setPrimaryClip(ClipData.newPlainText(label, value));
            Toast.makeText(activity, toast, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
            // 剪贴板不可用不影响阅读与手动输入
        }
    }

    private static void dismissFor(Activity activity) {
        Dialog dialog = activeDialog;
        if (dialog == null) {
            return;
        }
        Activity owner = activeOwner == null ? null : activeOwner.get();
        if (owner == null || owner == activity) {
            try {
                if (dialog.isShowing()) {
                    dialog.dismiss();
                }
            } catch (Throwable ignored) {
                // 窗口已经随 Activity 销毁
            }
            if (owner == activity) {
                activeDialog = null;
                activeOwner = null;
            }
        }
    }

    private static void clear(Dialog dialog) {
        if (activeDialog == dialog) {
            activeDialog = null;
            activeOwner = null;
        }
    }
}
