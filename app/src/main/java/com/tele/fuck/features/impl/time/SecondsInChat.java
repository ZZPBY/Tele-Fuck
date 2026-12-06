package com.tele.fuck.features.impl.time;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 在对话中显示时间精确到秒（气泡右下角那条时间）。
 *
 * <p>锚点（Telegram 13.4.4，已核对）：</p>
 * <ul>
 *   <li>{@code ChatMessageCell#timeString(MessageObject, MessageObject, boolean, int)String}
 *       —— ChatMessageCell.java:15667，{@code public static}；全源码只有两个调用点，
 *       {@code measureTime:15762}（消息气泡）和 {@code RichWidgetBlock:152}（小组件气泡角宽度估算）。</li>
 * </ul>
 *
 * <p>为什么挂这里而不是参考实现 C1100 的 {@code measureTime} after-hook：
 * 13.4.4 里 {@code timeString} 的返回值先写进 {@code currentTimeString}（:15775），
 * 之后宿主自己在 :15806 统一量宽（{@code timeTextWidth = timeWidth = measureText(currentTimeString)}），
 * 所以这里只改文本即可，参考实现那套「手工给 timeTextWidth/timeWidth 加 ":00" 宽度」的 20 行可以整段不要。</p>
 *
 * <p>取哪个时间点：优先 {@code MessageObject.realDate}（转发/原始消息，:15673 用的就是它），
 * 否则用真正计时的那条消息的 {@code messageOwner.date}（:15693）。
 * 若这段文字里的时间不是这个时间点（已编辑时间、Saved Messages 的 formatSeenDate 等），
 * {@link TimeTexts#injectSeconds} 匹配不到就原样返回，不猜不改。</p>
 */
public final class SecondsInChat extends Feature {

    private static final String ID = "addSecondsToTime";
    private static final String CHAT_MESSAGE_CELL = "org.telegram.ui.Cells.ChatMessageCell";
    private static final String MESSAGE_OBJECT = "org.telegram.messenger.MessageObject";

    public SecondsInChat() {
        super(ID, "在对话中显示时间精确到秒",
                "消息气泡上的时间显示到秒（自己会重新量宽，不需要额外补宽度）",
                true, GROUP_TIME,
                // ChatMessageCell#timeString 从 Telegram 13.2.1 起才有；
                // 更老的版本只有 measureTime，靠手工补宽度，风险太大，直接跳过本功能。
                130201);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Class<?> messageObject = hooks.cls(MESSAGE_OBJECT);
            Method method = hooks.method(CHAT_MESSAGE_CELL, "timeString",
                    messageObject, messageObject, boolean.class, int.class);
            hooks.hook(method, "tf." + ID, chain -> {
                Object stock = chain.proceed();
                if (!hooks.on(ID) || !(stock instanceof String)) {
                    return stock;
                }
                long seconds = secondsOf(hooks, chain.getArg(0), chain.getArg(1));
                if (seconds <= 0) {
                    return stock;
                }
                return TimeTexts.injectSeconds(hooks, (String) stock, seconds * 1000L);
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本项不生效，模块照常工作
        }
        return count;
    }

    private static long secondsOf(Hooks hooks, Object current, Object message) {
        long value = realDate(hooks, current);
        if (value == 0) {
            value = date(hooks, message);
        }
        if (value == 0) {
            value = date(hooks, current);
        }
        return value;
    }

    /** {@code MessageObject#realDate}（int，0 表示没有转发/原始时间）。 */
    private static long realDate(Hooks hooks, Object messageObject) {
        return hooks.getInt(messageObject, "realDate", 0);
    }

    /** {@code MessageObject#messageOwner.date}（秒）。 */
    private static long date(Hooks hooks, Object messageObject) {
        Object owner = hooks.get(messageObject, "messageOwner");
        return hooks.getInt(owner, "date", 0);
    }
}
