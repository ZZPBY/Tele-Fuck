package com.tele.fuck.features.impl.input;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 发送消息前确认。
 *
 * <p>锚点（Telegram 13.4.4）：{@code ChatActivityEnterView#sendMessageInternal(boolean, int, int, long,
 * boolean)}（{@code ChatActivityEnterView.java:11780}，protected）。参数表 {@code (notify, scheduleDate,
 * scheduleRepeatPeriod, payStars, allowConfirm)} 与参考实现完全一致。</p>
 *
 * <p>必须照抄 {@code args[4]}（allowConfirm）判据：只有顶层用户发送是 {@code true}
 * （例如 {@code sendMessage()} → {@code :11776}）；内部重入（{@code :11805} 付费消息二次确认、
 * {@code :11932} 付费确认回调）传的是 {@code false}，若也拦截会对付费消息重复弹窗。</p>
 *
 * <p>取消 = 返回 {@code Boolean.FALSE}（方法返回 boolean）；确认后走
 * {@code Invoker.Type.ORIGIN} 重放原方法。副作用：返回 false 会让调用方按「已发送」收起
 * {@code MessageSendPreview} 动画（{@code :7600-7603}/{@code :7721-7724}），可接受。</p>
 *
 * <p>录像预览（{@code videoToSendMessageObject != null}）发送时若「发送语音/录像前确认」也开着，
 * 就交给那条功能弹窗，避免一次发送弹两个框。</p>
 */
public final class ConfirmSendMessage extends Feature {

    private static final String ID = "confirmBeforeSendingMessage";
    private static final String ENTER_VIEW = "org.telegram.ui.Components.ChatActivityEnterView";

    public ConfirmSendMessage() {
        super(ID, "发送消息前确认",
                "点发送时先弹窗确认，防止误发（定时/在线发送同样确认）",
                false, GROUP_INPUT);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        try {
            final Method method = hooks.anyMethod(ENTER_VIEW, "sendMessageInternal", 5);
            hooks.hook(method, "tf." + ID, chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object allowConfirm = chain.getArg(4);
                if (!(allowConfirm instanceof Boolean) || !((Boolean) allowConfirm)) {
                    // 内部重入：不再弹第二次
                    return chain.proceed();
                }
                final Object self = chain.getThisObject();
                if (hooks.get(self, "videoToSendMessageObject") != null
                        && hooks.on("confirmBeforeSendingVoiceOrVideo")) {
                    // 由「发送语音/录像前确认」的 InstantCameraView2#send 钩子负责弹窗
                    return chain.proceed();
                }
                final Object[] args = chain.getArgs().toArray();
                boolean shown = Confirm.ask(hooks, self, "发送消息", "确定要发送这条消息吗？",
                        () -> Confirm.replay(hooks, method, self, args), null);
                return shown ? Boolean.FALSE : chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }
        return count;
    }
}
