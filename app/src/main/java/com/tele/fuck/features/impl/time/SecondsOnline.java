package com.tele.fuck.features.impl.time;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 最后上线时间精确到秒。
 *
 * <p>锚点（Telegram 13.4.4，已核对）：</p>
 * <ul>
 *   <li>{@code LocaleController#formatDateOnline(long, boolean[])String} —— LocaleController.java:2634
 *       （调用点 {@code formatUserStatus:2994}、{@code ThemePreviewActivity:1148}）。</li>
 * </ul>
 *
 * <p>每个分支的最终文本都含 {@code getFormatterDay()} 的输出（:2647 / :2660 / :2662 / :2664 / :2667 / :2670），
 * 所以统一用 {@link TimeTexts#injectSeconds} 替换即可，本地化前缀与「最后上线」字样都保留。</p>
 *
 * <p><b>刻意不动</b> {@code chain.getArg(1)}（{@code madeShorter} 出参）：参考实现 C1269 会把它置 true
 * 让宿主走「短格式」分支，但我们保留了「今天 / 昨天」前缀，长度只多 3 个字符，乱置反而可能被
 * ProfileActivity 截断。</p>
 *
 * <p>事实边界：能否给出秒级时间取决于对方是否公开上线状态（{@code user.status.expires}）；
 * 对方隐藏时根本没有时间可显示，客户端只能改「显示精度」，改不了「有没有」。</p>
 */
public final class SecondsOnline extends Feature {

    private static final String ID = "customFormatDateOnline";
    private static final String LOCALE_CONTROLLER = "org.telegram.messenger.LocaleController";

    public SecondsOnline() {
        super(ID, "最后上线时间精确到秒",
                "「最后上线」时间显示到秒（对方未公开上线状态时仍无时间可显示）",
                true, GROUP_TIME);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method method = hooks.method(LOCALE_CONTROLLER, "formatDateOnline", long.class, boolean[].class);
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
