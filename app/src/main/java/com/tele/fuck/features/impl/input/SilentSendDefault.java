package com.tele.fuck.features.impl.input;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 默认静音发送消息。
 *
 * <p>锚点（Telegram 13.4.4）：before 钩
 * {@code SendMessagesHelper#sendMessage(SendMessageParams)}（{@code SendMessagesHelper.java:4441}），
 * 把 {@code sendMessageParams.notify = false}。</p>
 *
 * <p>传递链：{@code notify} → {@code :4466} 读出 → {@code :5006}
 * {@code newMsg.silent = !notify || getNotificationsSettings(...)} →
 * {@code reqSend.silent = newMsg.silent}（{@code :5397} 等，媒体/定时同理）。
 * {@code silent} 是标准协议字段，服务器接受，无被拒风险。</p>
 *
 * <p>注意副作用（功能语义本身）：<b>所有</b>经这个方法发出的内容都会静音，包括文件、贴纸、
 * 定时消息，以及 {@code ChatActivity} 给 bot 发的 {@code /start}（{@code ChatActivity.java:8719/8736}）。
 * 与参考实现一致。</p>
 */
public final class SilentSendDefault extends Feature {

    private static final String ID = "defaultSilentSendMessage";

    public SilentSendDefault() {
        super(ID, "默认静音发送消息",
                "所有消息默认静音发送（不响铃通知）；发文件、贴纸、定时消息同样生效",
                false, GROUP_INPUT);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        try {
            final Method method = Confirm.sendMessageMethod(hooks);
            hooks.hook(method, "tf." + ID, chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object params = chain.getArg(0);
                if (params != null) {
                    hooks.setBool(params, "notify", false);
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }
        return count;
    }
}
