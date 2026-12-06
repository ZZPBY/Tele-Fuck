package com.tele.fuck.features.impl.message;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 禁止双击表情回应。
 *
 * <p>锚点（Telegram 13.4.4）：</p>
 * <ul>
 *   <li>{@code ChatActivity#selectReaction(View, MessageObject, ReactionsContainerLayout, View,
 *       float, float, ReactionsLayoutInBubble.VisibleReaction, boolean, boolean, boolean, boolean)}
 *       （34460 行）—— 第 8 个参数 {@code fromDoubleTap}（下标 7）为 true 时整段跳过；</li>
 *   <li>{@code MessageObject#selectReaction(ReactionsLayoutInBubble.VisibleReaction, boolean, boolean)}
 *       （12759 行）—— 第 3 个参数（下标 2）为 true 时返回 false。</li>
 * </ul>
 *
 * <p>双击路径全部传 {@code fromDoubleTap=true}（ChatActivity 2029/2042 行），
 * 长按表情面板传 false（33802 行）—— 所以只杀双击，不动长按选择。</p>
 */
public final class DoubleTapReaction extends Feature {

    public static final String ID = "disableDoubleTapSelectReaction";

    public DoubleTapReaction() {
        super(ID, "禁止双击表情回应",
                "双击消息时不再自动添加表情回应（长按选择表情仍然可用）",
                true, GROUP_MESSAGE);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        try {
            Method method = hooks.anyMethod("org.telegram.ui.ChatActivity", "selectReaction", 11);
            hooks.hook(method, "tf." + ID + ".chat", chain -> {
                if (hooks.on(ID) && Boolean.TRUE.equals(chain.getArg(7))) {
                    return null; // void：跳过原方法，不添加回应
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }
        try {
            Method method = hooks.anyMethod("org.telegram.messenger.MessageObject", "selectReaction", 3);
            hooks.hook(method, "tf." + ID + ".message", chain -> {
                if (hooks.on(ID) && Boolean.TRUE.equals(chain.getArg(2))) {
                    return Boolean.FALSE; // 返回 boolean，调用方只把它当 added 用
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }
        return count;
    }
}
