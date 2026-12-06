package com.tele.fuck.features.impl.ui;

import android.text.SpannableStringBuilder;
import android.text.TextPaint;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 显示消息 ID：在消息时间那一行末尾追加 {@code " 消息ID"}。
 *
 * <p>锚点（Telegram 13.4.4）：{@code ChatMessageCell#measureTime(MessageObject)} 15696
 * （包可见，after 语义）。官方在该方法末尾把 {@code currentTimeString} 定稿，并用
 * {@code Theme.chat_timePaint.measureText} 算出 {@code timeTextWidth/timeWidth}（15806）；
 * 文本消息的 {@code backgroundWidth} 是在 measureTime 返回之后才用这两个宽度计算的
 * （11561-11573），所以在这里补宽度能一并撑开气泡；媒体类消息气泡宽度先定，
 * 时间会整体左移，不会溢出。</p>
 *
 * <p>只在开关打开、时间串非空、且这条消息确实画时间（{@code !notime}）时才追加；
 * 关掉开关时原生重算，等价原行为。</p>
 */
public final class ShowMessageId extends Feature {

    private static final String ID = "showMessageId";

    private static final String CELL = "org.telegram.ui.Cells.ChatMessageCell";
    private static final String THEME = "org.telegram.ui.ActionBar.Theme";

    public ShowMessageId() {
        super(ID, "显示消息 ID",
                "在消息时间旁显示该消息的 ID（长 ID 会稍微加宽气泡）",
                true, GROUP_UI);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method measureTime = hooks.method(CELL, "measureTime",
                    hooks.cls("org.telegram.messenger.MessageObject"));
            hooks.hook(measureTime, "tf." + ID, chain -> {
                Object result = chain.proceed();
                if (hooks.on(ID)) {
                    try {
                        decorate(hooks, chain.getThisObject(), chain.getArg(0));
                    } catch (Throwable ignored) {
                        // 读取字段失败静默跳过
                    }
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }
        return count;
    }

    private void decorate(Hooks hooks, Object cell, Object message) {
        if (cell == null || message == null) {
            return;
        }
        if (hooks.getBool(message, "notime")) {
            // 这类消息不画时间行，追加只会留下看不见的宽度
            return;
        }
        Object current = hooks.get(cell, "currentTimeString");
        if (!(current instanceof CharSequence)) {
            return;
        }
        Object owner = hooks.get(message, "messageOwner");
        Object id = owner == null ? null : hooks.get(owner, "id");
        if (!(id instanceof Integer)) {
            return;
        }
        String suffix = " " + id;
        SpannableStringBuilder builder = new SpannableStringBuilder((CharSequence) current);
        builder.append(suffix);
        int extra = (int) Math.ceil(measure(hooks, suffix));
        hooks.set(cell, "currentTimeString", builder);
        hooks.setInt(cell, "timeTextWidth", hooks.getInt(cell, "timeTextWidth", 0) + extra);
        hooks.setInt(cell, "timeWidth", hooks.getInt(cell, "timeWidth", 0) + extra);
    }

    /** 每次现读 Theme.chat_timePaint（主题切换时这个静态字段会被换成新对象）。 */
    private float measure(Hooks hooks, String text) {
        try {
            Object paint = hooks.getStatic(THEME, "chat_timePaint");
            if (paint instanceof TextPaint) {
                return ((TextPaint) paint).measureText(text);
            }
        } catch (Throwable ignored) {
            // 退回近似值
        }
        return text.length() * 7f;
    }
}
