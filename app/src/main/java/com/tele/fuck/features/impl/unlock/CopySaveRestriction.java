package com.tele.fuck.features.impl.unlock;

import android.view.View;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * 解除复制和保存限制（对应参考实现的 disableCopyAndSaveRestriction / C1400）。
 *
 * <p>参考实现的 5 个锚点在 13.4.4 全部存在，但 13.4.4 还有直接读
 * {@code messageOwner.noforwards} / {@code isPeerNoForwards()} / {@code isUserNoForwards()}
 * 的路径，只做那 5 条会漏。这里在参考实现基础上补了两类锚点：</p>
 * <ul>
 *   <li>参考实现的 5 条：{@code MessageObject#canForwardMessage}→true、
 *       {@code ChatActivity#hasSelectedNoforwardsMessage}→false、
 *       {@code SharedMediaLayout#hasNoforwardsMessage}→false、
 *       {@code MessagesController#isChatNoForwards} 全部重载→false、
 *       {@code PhotoViewer#setIsAboutToSwitchToIndex(int,boolean,boolean,boolean)}（after）
 *       恢复 galleryButton/galleryGap；</li>
 *   <li>补充：{@code MessagesController#isPeerNoForwards(long)}、
 *       {@code isUserNoForwards(long/UserFull)} 全部→false（私聊路径）；</li>
 *   <li>补充：{@code MessageObject} 全部构造器（after）把
 *       {@code messageOwner.noforwards} 置 false（消息级路径，直接读字段的地方）。</li>
 * </ul>
 *
 * <p>限制：<b>转发</b>仍由服务器判定（CHAT_FORWARDS_RESTRICTED），本功能只解除客户端
 * 的复制/保存门禁，不能承诺「转发解禁」。</p>
 */
public final class CopySaveRestriction extends Feature {

    private static final String ID = "disableCopyAndSaveRestriction";

    private static final String MESSAGE_OBJECT = "org.telegram.messenger.MessageObject";
    private static final String CHAT_ACTIVITY = "org.telegram.ui.ChatActivity";
    private static final String SHARED_MEDIA_LAYOUT = "org.telegram.ui.Components.SharedMediaLayout";
    private static final String CONTROLLER = "org.telegram.messenger.MessagesController";
    private static final String PHOTO_VIEWER = "org.telegram.ui.PhotoViewer";

    public CopySaveRestriction() {
        super(ID, "解除复制和保存限制",
                "允许复制、保存受保护的消息与媒体；转发仍由服务器判定，可能被拒绝",
                true, GROUP_UNLOCK);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;

        // 1) 参考实现：MessageObject#canForwardMessage() → true。
        count += constantMethod(hooks, MESSAGE_OBJECT, "canForwardMessage",
                null, Boolean.TRUE, "canForwardMessage");
        // 2) ChatActivity#hasSelectedNoforwardsMessage() → false。
        count += constantMethod(hooks, CHAT_ACTIVITY, "hasSelectedNoforwardsMessage",
                null, Boolean.FALSE, "hasSelectedNoforwardsMessage");
        // 3) SharedMediaLayout#hasNoforwardsMessage() → false。
        count += constantMethod(hooks, SHARED_MEDIA_LAYOUT, "hasNoforwardsMessage",
                null, Boolean.FALSE, "hasNoforwardsMessage");
        // 4) MessagesController#isChatNoForwards 全部重载 → false。
        count += constantAllOverloads(hooks, CONTROLLER, "isChatNoForwards",
                Boolean.FALSE, "isChatNoForwards");
        // 5) 补：私聊/用户维度（13.4.4 私聊走 isUserNoForwards，参考实现漏了）。
        count += constantMethod(hooks, CONTROLLER, "isPeerNoForwards",
                new Class<?>[]{long.class}, Boolean.FALSE, "isPeerNoForwards");
        count += constantAllOverloads(hooks, CONTROLLER, "isUserNoForwards",
                Boolean.FALSE, "isUserNoForwards");

        // 6) PhotoViewer#setIsAboutToSwitchToIndex(...)（after）：恢复「保存到相册」入口。
        try {
            Method method = hooks.method(PHOTO_VIEWER, "setIsAboutToSwitchToIndex",
                    int.class, boolean.class, boolean.class, boolean.class);
            hooks.hook(method, "tf." + ID + ".gallery", chain -> {
                Object result = chain.proceed();
                if (hooks.on(ID) && !hooks.getBool(chain.getThisObject(), "isEmbedVideo")) {
                    Object self = chain.getThisObject();
                    Object galleryButton = hooks.get(self, "galleryButton");
                    if (galleryButton != null) {
                        hooks.call(galleryButton, "setVisibility", View.VISIBLE);
                    }
                    Object galleryGap = hooks.get(self, "galleryGap");
                    if (galleryGap != null) {
                        hooks.call(galleryGap, "setVisibility", View.VISIBLE);
                    }
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        // 7) 补：消息级 noforwards 清零（群/频道/私聊都直接读 messageOwner.noforwards）。
        try {
            Field ownerField = hooks.field(MESSAGE_OBJECT, "messageOwner");
            Field noforwardsField = hooks.field("org.telegram.tgnet.TLRPC$Message", "noforwards");
            List<Constructor<?>> constructors = hooks.ctors(MESSAGE_OBJECT);
            if (ownerField == null || noforwardsField == null || constructors.isEmpty()) {
                throw new NoSuchFieldException("MessageObject#messageOwner");
            }
            final Field owner = ownerField;
            final Field noforwards = noforwardsField;
            int index = 0;
            int installed = 0;
            for (Constructor<?> constructor : constructors) {
                final int hookIndex = index++;
                try {
                    hooks.hook(constructor, "tf." + ID + ".messageCtor." + hookIndex, chain -> {
                        Object result = chain.proceed();
                        if (hooks.on(ID)) {
                            try {
                                Object message = owner.get(chain.getThisObject());
                                if (message != null) {
                                    noforwards.setBoolean(message, false);
                                }
                            } catch (Throwable ignored) {
                                // 单条消息改写失败不影响其它消息
                            }
                        }
                        return result;
                    });
                    installed++;
                } catch (Throwable ignored) {
                    // 单个构造器装不上不影响其它构造器
                }
            }
            if (installed > 0) {
                count++;
            }
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        return count;
    }

    /** 精确签名的方法：命中开关时强制返回常量，否则原生行为。 */
    private int constantMethod(final Hooks hooks, String className, String methodName,
                               Class<?>[] params, Boolean value, String tag) {
        try {
            Method method = params == null
                    ? hooks.method(className, methodName)
                    : hooks.method(className, methodName, params);
            hooks.hook(method, "tf." + ID + "." + tag,
                    chain -> hooks.on(ID) ? value : chain.proceed());
            return 1;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** 同名方法的全部重载：每个都强制返回常量。 */
    private int constantAllOverloads(final Hooks hooks, String className, String methodName,
                                     Boolean value, String tag) {
        try {
            List<Method> methods = hooks.methods(className, methodName);
            if (methods.isEmpty()) {
                return 0;
            }
            int index = 0;
            int installed = 0;
            for (Method method : methods) {
                final int hookIndex = index++;
                try {
                    hooks.hook(method, "tf." + ID + "." + tag + "." + hookIndex,
                            chain -> hooks.on(ID) ? value : chain.proceed());
                    installed++;
                } catch (Throwable ignored) {
                    // 单个重载装不上不影响其它重载
                }
            }
            return installed > 0 ? 1 : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
