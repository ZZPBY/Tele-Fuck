package com.tele.fuck.features.impl.ui;

import android.view.HapticFeedbackConstants;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 操作中禁用振动（默认关）。
 *
 * <p>锚点（Telegram 13.4.4）：{@code android.view.View#performHapticFeedback(int,int)}，
 * 只拦「点击类」反馈 {@code (KEYBOARD_TAP, FLAG_IGNORE_GLOBAL_SETTING)} = {@code (3,2)}，
 * 命中即返回 false（不震动），其它常量/参数原样放行。</p>
 *
 * <p>刻意保守：参考实现还钩了隐藏类 {@code android.os.SystemVibrator} 的全部 vibrate
 * 重载并 {@code setResult(null)}，那等于把应用内所有振动（WebView 机器人回调、媒体、
 * 投票等）全部静音，且依赖 ROM 实现类，风险最高。这里不做，只保留最可靠的一层；
 * 系统通知/其它反馈不受影响。</p>
 */
public final class NoActionVibration extends Feature {

    private static final String ID = "disableActionsVibrations";

    public NoActionVibration() {
        super(ID, "操作中禁用振动",
                "关闭点击类触感反馈（KEYBOARD_TAP）；不拦截其它振动",
                false, GROUP_UI);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method haptic = hooks.method("android.view.View", "performHapticFeedback",
                    int.class, int.class);
            hooks.hook(haptic, "tf." + ID, chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object kindArg = chain.getArg(0);
                Object flagArg = chain.getArg(1);
                if (kindArg instanceof Integer && flagArg instanceof Integer
                        && (Integer) kindArg == HapticFeedbackConstants.KEYBOARD_TAP
                        && (Integer) flagArg == HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING) {
                    return Boolean.FALSE;
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }
        return count;
    }
}
