package com.tele.fuck.features.impl.time;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 其他用户订阅加入频道时间精确到秒。
 *
 * <p>锚点（Telegram 13.4.4，已核对）：</p>
 * <ul>
 *   <li>{@code LocaleController#formatJoined(long)String} —— LocaleController.java:2926，
 *       唯一出口（调用点 {@code ChatUsersActivity:3530}、{@code InviteLinkBottomSheet:1258}）。</li>
 * </ul>
 *
 * <p>不整串重写（参考实现 C1266 那样会把「今天 / 昨天 / 12月6日」的本地化前缀丢掉），
 * 而是走 {@link TimeTexts#injectSeconds} 只把时间片段升级成带秒：
 * {@code LocaleController.java:2931/2933} 里那段 {@code getFormatterDay()} 的输出就是替换目标。</p>
 */
public final class SecondsJoined extends Feature {

    private static final String ID = "customFormatDateJoined";
    private static final String LOCALE_CONTROLLER = "org.telegram.messenger.LocaleController";

    public SecondsJoined() {
        super(ID, "其他用户订阅加入频道时间精确到秒",
                "「加入频道」提示里的时间显示到秒，保留「今天 / 昨天 / 日期」等本地化写法",
                true, GROUP_TIME);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method method = hooks.method(LOCALE_CONTROLLER, "formatJoined", long.class);
            hooks.hook(method, "tf." + ID, chain -> {
                Object stock = chain.proceed();
                if (!hooks.on(ID) || !(stock instanceof String)) {
                    return stock;
                }
                Object arg = chain.getArg(0);
                if (!(arg instanceof Number)) {
                    return stock;
                }
                long date = ((Number) arg).longValue();
                return TimeTexts.injectSeconds(hooks, (String) stock, date * 1000L);
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本项不生效，模块照常工作
        }
        return count;
    }
}
