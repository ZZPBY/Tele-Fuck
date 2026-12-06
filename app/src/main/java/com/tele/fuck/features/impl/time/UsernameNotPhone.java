package com.tele.fuck.features.impl.time;

import android.widget.TextView;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 显示用户名而非手机号码。
 *
 * <p><b>参考实现没做这一项</b>：TAuxiliary 里 {@code ShowUsernameInMenu} 只有翻译文案
 * （{@code strings.xml:757} / {@code R.java:2949}），既不在 {@code h1} 功能表、也不在 {@code i8}
 * 设置界面、{@code k8} 里也没有对应 flag —— 是条死字符串。</p>
 *
 * <p><b>本实现选的落点：设置页头部</b>（{@code SettingsActivity#setInfo(TLRPC.User)}，
 * SettingsActivity.java:524-539）。理由：</p>
 * <ol>
 *   <li>13.4.4 的 stock 本来就显示「手机号 • @用户名」（:531-539），所以「显示用户名而非手机号」
 *       只需把手机号那一段去掉，一个 after-hook 改 {@code subtitleView} 即可，改动量最小；</li>
 *   <li>资料页电话行（{@code ProfileActivity:671/11131/13822}）要改的是
 *       {@code ListAdapter#onBindViewHolder} 里 {@code position == phoneRow} 的分支，
 *       属于改行内容而不是删一段文字，侵入性和出错面都更大；</li>
 *   <li>另一条现成的 {@code hidePhoneNumber}（参考实现 w3）是「整行删掉」，与「换成用户名」语义不同。</li>
 * </ol>
 *
 * <p>没有公开用户名时保留原生行为（继续显示手机号）：此时把副标题清空只会让这一行少一条信息，
 * 而用户真正想要隐藏的手机号也没有替代显示物。</p>
 */
public final class UsernameNotPhone extends Feature {

    private static final String ID = "showUsernameInsteadOfPhone";
    private static final String SETTINGS_ACTIVITY = "org.telegram.ui.SettingsActivity";
    private static final String USER_OBJECT = "org.telegram.messenger.UserObject";
    private static final String USER_CLASS = "org.telegram.tgnet.TLRPC$User";

    public UsernameNotPhone() {
        super(ID, "显示用户名而非手机号码",
                "设置页头部副标题显示「@用户名」而不是手机号（没有用户名时保持原样）",
                true, GROUP_TIME);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Class<?> userClass = hooks.cls(USER_CLASS);
            Method setInfo = hooks.method(SETTINGS_ACTIVITY, "setInfo", userClass);
            hooks.hook(setInfo, "tf." + ID, chain -> {
                Object result = chain.proceed();
                if (!hooks.on(ID)) {
                    return result;
                }
                try {
                    Object activity = chain.getThisObject();
                    Object user = chain.getArg(0);
                    if (activity == null || user == null) {
                        return result;
                    }
                    String username = username(hooks, user);
                    if (username == null || username.length() == 0) {
                        return result;
                    }
                    Object subtitle = hooks.get(activity, "subtitleView");
                    if (subtitle instanceof TextView) {
                        ((TextView) subtitle).setText("@" + username);
                    }
                } catch (Throwable ignored) {
                    // 反射失败：保持原生「手机号 • @用户名」
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本项不生效
        }
        return count;
    }

    /** 走宿主自己的 {@code UserObject.getPublicUsername}，可收藏用户名等特例都由它处理。 */
    private String username(Hooks hooks, Object user) {
        Object value = hooks.callStatic(USER_OBJECT, "getPublicUsername", user);
        return value instanceof String ? (String) value : null;
    }
}
