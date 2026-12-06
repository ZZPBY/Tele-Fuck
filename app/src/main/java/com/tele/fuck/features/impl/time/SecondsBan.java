package com.tele.fuck.features.impl.time;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 受限时间（封禁 / 禁言到什么时候）精确到秒。
 *
 * <p>锚点（Telegram 13.4.4，已核对）：</p>
 * <ul>
 *   <li>{@code LocaleController#formatDateForBan(long)String} —— LocaleController.java:2847。</li>
 * </ul>
 *
 * <p>底层 formatter 本来就只有分钟（{@code formatterBannedUntilThisYear} = "MMM dd, HH:mm"，见
 * LocaleController.java:234；跨年 "MMM dd yyyy, HH:mm"，:221），所以只需要把那个时间片段换成带秒的。
 * 参考实现 C1264 在这里复用了「加入频道」的文案模板（会显示成 “joined 2026-12-06 12:34:56”），
 * 是复制粘贴 bug，本实现不照抄：原串里「受限至 ……」的本地化文案原样保留。</p>
 *
 * <p>顺带说明：{@code PassportActivity:4864} 也复用同一个方法，护照文件日期会一起带秒（语义无碍）。</p>
 */
public final class SecondsBan extends Feature {

    private static final String ID = "customFormatDateBan";
    private static final String LOCALE_CONTROLLER = "org.telegram.messenger.LocaleController";

    public SecondsBan() {
        super(ID, "受限时间精确到秒",
                "封禁 / 禁言截止时间显示到秒，保留原有「受限至 ……」文案",
                true, GROUP_TIME);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method method = hooks.method(LOCALE_CONTROLLER, "formatDateForBan", long.class);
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
