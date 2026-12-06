package com.tele.fuck.features.impl.input;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 向下翻页前确认：点「回到底部」按钮时先弹窗。
 *
 * <p>锚点（Telegram 13.4.4）：{@code ChatActivity#onPageDownClicked()}（{@code ChatActivity.java:11298}，
 * public、无参、纯 UI 行为）。调用点在侧边「翻到底」按钮 {@code ChatActivity.java:48351}、
 * {@code CommunityUtils.java:576}、{@code DialogsActivity.java:8115}。</p>
 *
 * <p>取消 = 不调用原方法直接返回 null；确认后用
 * {@code Invoker.Type.ORIGIN} 重放 {@code onPageDownClicked()}。
 * 不碰协议、不影响其它功能，关掉开关时直接 {@code chain.proceed()} 等价原生。</p>
 */
public final class ConfirmScrollDown extends Feature {

    private static final String ID = "confirmBeforeScrollDown";
    private static final String CHAT_ACTIVITY = "org.telegram.ui.ChatActivity";

    public ConfirmScrollDown() {
        super(ID, "向下翻页前确认",
                "点击「回到底部」按钮时先弹窗确认，防止误触跳到最新消息",
                false, GROUP_INPUT);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        try {
            final Method method = hooks.anyMethod(CHAT_ACTIVITY, "onPageDownClicked", 0);
            hooks.hook(method, "tf." + ID, chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                final Object self = chain.getThisObject();
                final Object[] args = chain.getArgs().toArray();
                boolean shown = Confirm.ask(hooks, self, "向下翻页", "确定要跳到最新消息吗？",
                        () -> Confirm.replay(hooks, method, self, args), null);
                return shown ? null : chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }
        return count;
    }
}
