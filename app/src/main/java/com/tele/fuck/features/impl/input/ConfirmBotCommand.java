package com.tele.fuck.features.impl.input;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 发送 Bot 指令前确认。
 *
 * <p>锚点（Telegram 13.4.4）：{@code ChatActivityEnterView#setCommand(MessageObject, String, boolean,
 * boolean)}（{@code ChatActivityEnterView.java:14394}，public）。13.4.4 比参考实现多一个
 * {@code username} 参数，但前 3 参索引不变。</p>
 *
 * <p>放行条件（照抄参考实现 {@code C1177}）：</p>
 * <ul>
 *   <li>{@code longPress=true}：只是把指令填进输入框，不发送（{@code :14398-14415}）；</li>
 *   <li>指令为 null 或不以 {@code /} 开头；</li>
 *   <li>{@code messageObject == null}，或它不是超级群消息（{@code peer_id.channel_id == 0}，
 *       或静态 {@code ChatObject.isMegagroup(account, channelId)} 为 false）——
 *       这样私聊、机器人界面完全不受影响。</li>
 * </ul>
 *
 * <p>命中后取消 = 返回 null，确认后 {@code Invoker.Type.ORIGIN} 重放原方法。
 * {@code longPress=false} 分支会直接 {@code SendMessagesHelper#sendMessage}（{@code :14434}），
 * 取消 {@code setCommand} 就完全阻止发送。</p>
 */
public final class ConfirmBotCommand extends Feature {

    private static final String ID = "confirmBeforeSendingBotCommand";
    private static final String ENTER_VIEW = "org.telegram.ui.Components.ChatActivityEnterView";
    private static final String CHAT_OBJECT = "org.telegram.messenger.ChatObject";

    public ConfirmBotCommand() {
        super(ID, "发送 Bot 指令前确认",
                "在超级群里点机器人指令时先确认，避免误发（私聊/机器人界面不受影响）",
                false, GROUP_INPUT);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        try {
            final Method method = hooks.anyMethod(ENTER_VIEW, "setCommand", 4);
            hooks.hook(method, "tf." + ID, chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object longPress = chain.getArg(2);
                if (longPress instanceof Boolean && (Boolean) longPress) {
                    // 长按只是填输入框，不发送
                    return chain.proceed();
                }
                Object command = chain.getArg(1);
                if (!(command instanceof String) || !((String) command).startsWith("/")) {
                    return chain.proceed();
                }
                Object messageObject = chain.getArg(0);
                if (messageObject == null) {
                    return chain.proceed();
                }
                if (!isMegagroupMessage(hooks, chain.getThisObject(), messageObject)) {
                    return chain.proceed();
                }
                final Object self = chain.getThisObject();
                final Object[] args = chain.getArgs().toArray();
                boolean shown = Confirm.ask(hooks, self, "发送 Bot 指令", "确定要发送该机器人指令吗？",
                        () -> Confirm.replay(hooks, method, self, args), null);
                return shown ? null : chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }
        return count;
    }

    /** 参考实现的 {@code l0.m1211}：messageOwner.peer_id.channel_id != 0 且是 megagroup。 */
    private boolean isMegagroupMessage(Hooks hooks, Object enterView, Object messageObject) {
        try {
            Object owner = hooks.get(messageObject, "messageOwner");
            Object peer = hooks.get(owner, "peer_id");
            long channelId = Confirm.toLong(hooks.get(peer, "channel_id"));
            if (channelId == 0) {
                return false;
            }
            int account = Confirm.toInt(hooks.get(enterView, "currentAccount"));
            Object megagroup = hooks.callStatic(CHAT_OBJECT, "isMegagroup", account, channelId);
            return megagroup instanceof Boolean && (Boolean) megagroup;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
