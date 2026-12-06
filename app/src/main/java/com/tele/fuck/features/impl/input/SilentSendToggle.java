package com.tele.fuck.features.impl.input;

import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;
import com.tele.fuck.core.Prefs;

import java.lang.reflect.Method;

/**
 * 静音发送消息（按会话切换）。
 *
 * <p>13.4.4 自带的「静音发送」按钮 {@code ChatActivityEnterView#notifyButton}
 * （{@code ChatActivityEnterView.java:753/4177}）只在「频道管理员」会话里可见
 * （{@code :4185}、{@code updateScheduleButton} 的 {@code canWriteToChannel} 判据 {@code :15793}）。
 * 本功能把它在所有会话里放开，并按会话记在模块自己的偏好里
 * （{@code Prefs}，key 前缀 {@code tf.silent.}），不复用 Telegram 的 {@code silent_<dialog_id>}，
 * 因为那个 pref 每次发送都会被 {@code :11790-11795} 覆写成 {@code !notify}。</p>
 *
 * <p>两条锚点：</p>
 * <ol>
 *   <li>after 钩 {@code ChatActivityEnterView#updateScheduleButton(boolean)}（{@code :15788}）：
 *       把 {@code notifyButton} 设为 VISIBLE、按模块偏好更新 {@code CrossOutDrawable}，并接管点击；</li>
 *   <li>before 钩 {@code SendMessagesHelper#sendMessage(SendMessageParams)}（{@code :4441}）：
 *       该会话被标记静音时把 {@code params.notify=false}——这是唯一真正影响发送的层，
 *       {@code newMsg.silent = !notify || …}（{@code :5006}）由此落成协议里的 {@code silent}。</li>
 * </ol>
 *
 * <p>点按钮只改模块偏好，不碰 Telegram 的 {@code silent_} pref，也不调
 * {@code NotificationsController#updateServerNotificationsSettings}，避免把用户对某个会话的
 * 通知设置改掉。只有「功能已在输入栏生效后又把总开关关掉」的极端情况，点击才回退成和原生
 * 静音按钮等价的行为（写 {@code silent_} pref + 推送服务器），保证关掉开关时不是死按钮。</p>
 */
public final class SilentSendToggle extends Feature {

    private static final String ID = "silentSendMessage";
    private static final String ENTER_VIEW = "org.telegram.ui.Components.ChatActivityEnterView";
    private static final String SILENT_PREFIX = "tf.silent.";

    public SilentSendToggle() {
        super(ID, "静音发送消息",
                "在输入框显示「静音发送」按钮，按会话记住状态，开启后该会话发出的消息不带提示音",
                false, GROUP_INPUT);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;

        // 1) 发送参数层：真正让消息静音
        try {
            final Method method = Confirm.sendMessageMethod(hooks);
            hooks.hook(method, "tf." + ID + ".send", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object params = chain.getArg(0);
                if (params == null) {
                    return chain.proceed();
                }
                long peer = Confirm.toLong(hooks.get(params, "peer"));
                if (peer != 0 && Prefs.on(silentKey(peer), false)) {
                    hooks.setBool(params, "notify", false);
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }

        // 2) 输入栏按钮：所有会话可见 + 接管点击
        try {
            final Method method = hooks.anyMethod(ENTER_VIEW, "updateScheduleButton", 1);
            hooks.hook(method, "tf." + ID + ".button", chain -> {
                Object result = chain.proceed();
                if (hooks.on(ID)) {
                    try {
                        decorate(hooks, chain.getThisObject());
                    } catch (Throwable ignored) {
                        // 布局细节失败不影响发送层
                    }
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        return count;
    }

    private static String silentKey(long dialogId) {
        return SILENT_PREFIX + dialogId;
    }

    /** 让静音按钮在所有会话里可见，并按模块偏好刷新图标与点击行为。 */
    private void decorate(final Hooks hooks, final Object enterView) {
        Object buttonObject = hooks.get(enterView, "notifyButton");
        if (!(buttonObject instanceof View)) {
            return;
        }
        final View button = (View) buttonObject;

        // 定时按钮占位时先不抢位置（原生也是这个优先级）
        Object scheduled = hooks.get(enterView, "scheduledButton");
        if (scheduled instanceof View && ((View) scheduled).getVisibility() == View.VISIBLE) {
            return;
        }

        final long dialogId = Confirm.toLong(hooks.get(enterView, "dialog_id"));
        if (dialogId == 0) {
            return;
        }
        boolean silent = Prefs.on(silentKey(dialogId), false);
        updateIcon(hooks, enterView, silent);
        button.setContentDescription(silent ? "静音发送：开" : "静音发送：关");
        if (button.getVisibility() != View.VISIBLE) {
            button.setVisibility(View.VISIBLE);
        }
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    long id = Confirm.toLong(hooks.get(enterView, "dialog_id"));
                    if (id == 0) {
                        return;
                    }
                    boolean now = !Prefs.on(silentKey(id), false);
                    if (hooks.on(ID)) {
                        Prefs.setBoolean(silentKey(id), now);
                        updateIcon(hooks, enterView, now);
                        v.setContentDescription(now ? "静音发送：开" : "静音发送：关");
                    } else {
                        nativeToggle(hooks, enterView, v, id, now);
                    }
                } catch (Throwable ignored) {
                    // 点击失败不影响发送
                }
            }
        });

        // 让输入框给多出来的按钮让位（原生用同一个方法算右边距）
        Object attach = hooks.get(enterView, "attachLayout");
        int attachVisible = attach instanceof View && ((View) attach).getVisibility() == View.VISIBLE ? 1 : 0;
        hooks.call(enterView, "updateFieldRight", attachVisible);
    }

    private void updateIcon(Hooks hooks, Object enterView, boolean silent) {
        Object drawable = hooks.get(enterView, "notifySilentDrawable");
        if (drawable == null) {
            return;
        }
        hooks.call(drawable, "setCrossOut", silent, false);
        Object button = hooks.get(enterView, "notifyButton");
        if (button instanceof ImageView && drawable instanceof Drawable) {
            ((ImageView) button).setImageDrawable((Drawable) drawable);
        }
    }

    /** 总开关在按钮已生效后被关掉时，退化成 Telegram 原生静音按钮的行为。 */
    private void nativeToggle(Hooks hooks, Object enterView, View button, long dialogId, boolean silent) {
        try {
            hooks.setBool(enterView, "silent", silent);
            int account = Confirm.toInt(hooks.get(enterView, "currentAccount"));
            Object settings = hooks.callStatic("org.telegram.messenger.MessagesController",
                    "getNotificationsSettings", account);
            if (settings instanceof SharedPreferences) {
                ((SharedPreferences) settings).edit()
                        .putBoolean("silent_" + dialogId, silent)
                        .commit();
            }
            Object notifications = hooks.callStatic("org.telegram.messenger.NotificationsController",
                    "getInstance", account);
            hooks.call(notifications, "updateServerNotificationsSettings", dialogId, 0L);
            updateIcon(hooks, enterView, silent);
            button.setContentDescription(silent ? "静音发送：开" : "静音发送：关");
            hooks.call(enterView, "updateFieldHint", true);
        } catch (Throwable ignored) {
            // 回退失败不影响其它功能
        }
    }
}
