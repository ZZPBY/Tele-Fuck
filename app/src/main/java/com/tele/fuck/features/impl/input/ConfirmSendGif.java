package com.tele.fuck.features.impl.input;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 发送 GIF 或贴纸前确认。
 *
 * <p>两条锚点（Telegram 13.4.4）：</p>
 * <ol>
 *   <li><b>贴纸</b>：{@code ChatActivityEnterView#onStickerSelected(TLRPC.Document, String, Object,
 *       MessageObject.SendAnimationData, boolean, boolean, int, int)}（{@code ChatActivityEnterView.java:17369}）。
 *       真正的发送在 {@code SendMessagesHelper#sendSticker}，取消这个方法就完全阻止发送。</li>
 *   <li><b>GIF</b>：13.4.4 里 {@code onGifSelected} 不在 {@code ChatActivityEnterView} 上，
 *       而是 {@code createEmojiView()}（{@code :16604}）里匿名 {@code EmojiView.EmojiViewDelegate}
 *       的 7 参重载（{@code :17018}，转发给同类 9 参 {@code :17022}）。所以先 after 钩
 *       {@code createEmojiView}，从 {@code emojiView.delegate} 拿到运行期类，再钩它的
 *       <b>7 参</b> {@code onGifSelected}——只钩 7 参不会重复弹窗（9 参是内部实现，
 *       定时发送时会从时间选择器回调直接调 9 参，正好不经过我们的钩子）。</li>
 * </ol>
 *
 * <p>「定时模式 + scheduleDate==0」对贴纸要放行：那一次只是先弹时间选择器，
 * 选择器的回调会再调同一个 8 参方法（{@code :17376}），到那时再确认，避免弹两次。</p>
 */
public final class ConfirmSendGif extends Feature {

    private static final String ID = "confirmBeforeSendingGif";
    private static final String ENTER_VIEW = "org.telegram.ui.Components.ChatActivityEnterView";

    /** 已经钩过的 delegate 运行期类（EmojiView 可能被重建，同一个类只钩一次）。 */
    private final Set<String> hookedDelegates = Collections.synchronizedSet(new HashSet<String>());

    public ConfirmSendGif() {
        super(ID, "发送 GIF 或贴图前确认",
                "发送贴纸、GIF 之前先弹窗确认，避免误发（定时发送在选完时间后确认）",
                false, GROUP_INPUT);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;

        // 1) 贴纸
        try {
            final Method method = hooks.anyMethod(ENTER_VIEW, "onStickerSelected", 8);
            hooks.hook(method, "tf." + ID + ".sticker", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                int scheduleDate = Confirm.toInt(chain.getArg(6));
                if (scheduleDate == 0 && Confirm.inScheduleMode(hooks, chain.getThisObject())) {
                    // 定时模式：这次只会弹时间选择器，选完时间后同一个方法会被再调一次
                    return chain.proceed();
                }
                final Object self = chain.getThisObject();
                final Object[] args = chain.getArgs().toArray();
                boolean shown = Confirm.ask(hooks, self, "发送贴纸", "确定要发送这个贴纸吗？",
                        () -> Confirm.replay(hooks, method, self, args), null);
                return shown ? null : chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }

        // 2) GIF：createEmojiView 之后钩运行期 delegate 的 7 参 onGifSelected
        try {
            final Method create = hooks.anyMethod(ENTER_VIEW, "createEmojiView", 0);
            hooks.hook(create, "tf." + ID + ".emoji", chain -> {
                Object result = chain.proceed();
                if (hooks.on(ID)) {
                    try {
                        hookGifDelegate(hooks, chain.getThisObject());
                    } catch (Throwable ignored) {
                        // 动态锚点失败不影响贴纸确认
                    }
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        return count;
    }

    /** 从 EnterView 的 emojiView.delegate 取运行期类，钩它的 7 参 onGifSelected（幂等）。 */
    private void hookGifDelegate(final Hooks hooks, Object enterView) throws Throwable {
        Object emojiView = hooks.get(enterView, "emojiView");
        if (emojiView == null) {
            return;
        }
        Object delegate = hooks.get(emojiView, "delegate");
        if (delegate == null) {
            return;
        }
        final Class<?> delegateClass = delegate.getClass();
        if (!hookedDelegates.add(delegateClass.getName())) {
            return;
        }
        final Method target;
        try {
            Method found = null;
            for (Method candidate : delegateClass.getDeclaredMethods()) {
                if (!candidate.getName().equals("onGifSelected") || candidate.isSynthetic()) {
                    continue;
                }
                if (candidate.getParameterTypes().length != 7) {
                    continue;
                }
                candidate.setAccessible(true);
                found = candidate;
                break;
            }
            if (found == null) {
                hookedDelegates.remove(delegateClass.getName());
                return;
            }
            target = found;
        } catch (Throwable t) {
            hookedDelegates.remove(delegateClass.getName());
            throw t;
        }

        hooks.hook(target, "tf." + ID + ".gif", chain -> {
            if (!hooks.on(ID)) {
                return chain.proceed();
            }
            // 只处理当前 EmojiView 的 delegate（同一匿名类可能有旧实例）
            final Object self = chain.getThisObject();
            Object outer = Confirm.outerOf(self, ENTER_VIEW);
            if (outer == null) {
                return chain.proceed();
            }
            Object current = hooks.get(hooks.get(outer, "emojiView"), "delegate");
            if (current != null && current != self) {
                return chain.proceed();
            }
            // 慢速模式下选了也不会发出去，不打扰用户
            if (!Confirm.inScheduleMode(hooks, outer) && Confirm.toInt(hooks.get(outer, "slowModeTimer")) > 0) {
                return chain.proceed();
            }
            final Object[] args = chain.getArgs().toArray();
            boolean shown = Confirm.ask(hooks, outer, "发送 GIF", "确定要发送这个 GIF 吗？",
                    () -> Confirm.replay(hooks, target, self, args), null);
            return shown ? null : chain.proceed();
        });
    }
}
