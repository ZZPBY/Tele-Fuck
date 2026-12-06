package com.tele.fuck.features.impl.ui;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * 禁止群组人数四舍五入：{@code formatShortNumber} 一律返回完整千分位数字。
 *
 * <p>锚点（Telegram 13.4.4）：{@code LocaleController#formatShortNumber(int, int[])} 2892
 * （public static，替换返回值 = 跳过原方法）。</p>
 *
 * <p>关键点：出参 {@code rounded[0]} 必须同时写回原数，因为调用方普遍是
 * {@code formatShortNumber(count, result)} + {@code formatPluralString("Members", result[0])
 * .replace(String.valueOf(result[0]), shortNumber)}，不改出参会拼出「1,234 人」里套「1.2K」。
 * 官方自己的无障碍分支（ChatAvatarContainer 1341）就是同样写法。</p>
 *
 * <p>副作用与参考实现一致：阅读量/回复数/投票人数等所有走这个入口的短数字都会一起变长，
 * 可能引起换行。</p>
 */
public final class ExactNumbers extends Feature {

    private static final String ID = "disableShortNumberFormat";

    public ExactNumbers() {
        super(ID, "禁止群组人数四舍五入",
                "人数/阅读数等一律显示完整数字（如 1,234 而不是 1.2K），长数字可能换行",
                true, GROUP_UI);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method format = hooks.method("org.telegram.messenger.LocaleController",
                    "formatShortNumber", int.class, int[].class);
            hooks.hook(format, "tf." + ID, chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object numberArg = chain.getArg(0);
                if (!(numberArg instanceof Integer)) {
                    return chain.proceed();
                }
                int number = (Integer) numberArg;
                Object roundedArg = chain.getArg(1);
                if (roundedArg instanceof int[]) {
                    int[] rounded = (int[]) roundedArg;
                    if (rounded.length > 0) {
                        // 调用方用它拼 "Members"，必须同步成原数
                        rounded[0] = number;
                    }
                }
                return String.format(Locale.US, "%,d", number);
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }
        return count;
    }
}
