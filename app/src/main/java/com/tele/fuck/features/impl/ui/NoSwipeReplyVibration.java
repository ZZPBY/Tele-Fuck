package com.tele.fuck.features.impl.ui;

import android.view.HapticFeedbackConstants;
import android.view.View;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 禁用滑动回复时的震动反馈。
 *
 * <p>锚点（Telegram 13.4.4）：{@code android.view.View#performHapticFeedback(int,int)}，
 * 拦截 {@code (KEYBOARD_TAP, FLAG_IGNORE_GLOBAL_SETTING)} = {@code (3,2)} 且命中以下任一门控：</p>
 * <ol>
 *   <li><b>聊天内左滑回复</b>：{@code ChatActivity} 里匿名 {@code ChatListRecyclerView} 在
 *       5197 调 {@code performHapticFeedback(3,2)}。门控 = 接收者就是
 *       {@code ChatActivity#chatListView} 那个列表（字段身份比对），或该字段不存在时
 *       退化为「外层实例是 ChatActivity 且接收者是 RecyclerListView」。<b>参考实现只拦
 *       会话列表，这里必须补上这条。</b></li>
 *   <li><b>会话列表下拉归档</b>：{@code DialogsActivity} 4251 的同一组 (3,2)，
 *       门控与参考实现一致 = {@code canShowHiddenArchive == true} 时才拦（即下拉到
 *       归档提示出现的那一刻），不是整个列表的震动都关。</li>
 * </ol>
 *
 * <p>「外层实例」通过合成字段 {@code this$0} 读取（不是 {@code getParent()}）。
 * 只有 (3,2) 这一组常量、且命中上述页面时返回 false；其它振动原样放行。</p>
 */
public final class NoSwipeReplyVibration extends Feature {

    private static final String ID = "plusDisableSwipeToReplyVibration";

    private static final String CHAT_ACTIVITY = "org.telegram.ui.ChatActivity";
    private static final String DIALOGS_ACTIVITY = "org.telegram.ui.DialogsActivity";
    private static final String RECYCLER_LIST_VIEW = "org.telegram.ui.Components.RecyclerListView";

    /** 合成外层引用字段缓存：Class -> Field，或 NO_FIELD 表示该类没有。 */
    private static final Object NO_FIELD = new Object();
    private final Map<Class<?>, Object> outerCache = new ConcurrentHashMap<>();

    private Class<?> chatActivityClass;
    private Class<?> dialogsActivityClass;
    private Class<?> recyclerListViewClass;

    public NoSwipeReplyVibration() {
        super(ID, "禁用滑动回复时的震动反馈",
                "聊天内左滑回复（以及会话列表下拉到归档提示）时不再震动",
                true, GROUP_UI);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        try {
            chatActivityClass = hooks.cls(CHAT_ACTIVITY);
        } catch (Throwable ignored) {
            chatActivityClass = null;
        }
        try {
            dialogsActivityClass = hooks.cls(DIALOGS_ACTIVITY);
        } catch (Throwable ignored) {
            dialogsActivityClass = null;
        }
        try {
            recyclerListViewClass = hooks.cls(RECYCLER_LIST_VIEW);
        } catch (Throwable ignored) {
            recyclerListViewClass = null;
        }

        int count = 0;
        try {
            Method haptic = hooks.method("android.view.View", "performHapticFeedback",
                    int.class, int.class);
            hooks.hook(haptic, "tf." + ID, chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object kindArg = chain.getArg(0);
                Object flagArg = chain.getArg(1);
                if (!(kindArg instanceof Integer) || !(flagArg instanceof Integer)) {
                    return chain.proceed();
                }
                if ((Integer) kindArg != HapticFeedbackConstants.KEYBOARD_TAP
                        || (Integer) flagArg != HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING) {
                    return chain.proceed();
                }
                Object self = chain.getThisObject();
                if (!(self instanceof View) || !isList(self)) {
                    return chain.proceed();
                }
                Object outer = outerOf(self);
                if (outer == null) {
                    return chain.proceed();
                }
                if (chatActivityClass != null && chatActivityClass.isInstance(outer)
                        && isChatList(hooks, outer, self)) {
                    // 聊天内左滑回复（ChatActivity 5197）
                    return Boolean.FALSE;
                }
                if (dialogsActivityClass != null && dialogsActivityClass.isInstance(outer)
                        && hooks.getBool(outer, "canShowHiddenArchive")) {
                    // 会话列表下拉到归档提示（DialogsActivity 4251，参考实现行为）
                    return Boolean.FALSE;
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }
        return count;
    }

    private boolean isList(Object view) {
        return recyclerListViewClass != null && recyclerListViewClass.isInstance(view);
    }

    /** 接收者是否就是当前 ChatActivity 的聊天列表；字段读不到时按「是」处理（已满足 isList）。 */
    private boolean isChatList(Hooks hooks, Object activity, Object self) {
        Object listView = hooks.get(activity, "chatListView");
        return listView == null || listView == self;
    }

    /** 读匿名/内部类的合成外层引用：this$0（沿继承链），没有就返回 null。 */
    private Object outerOf(Object self) {
        for (Class<?> type = self.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            Object cached = outerCache.get(type);
            if (cached == null) {
                Field found = null;
                try {
                    found = type.getDeclaredField("this$0");
                    found.setAccessible(true);
                } catch (Throwable ignored) {
                    found = null;
                }
                cached = found != null ? found : NO_FIELD;
                outerCache.put(type, cached);
            }
            if (cached == NO_FIELD) {
                continue;
            }
            try {
                return ((Field) cached).get(self);
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }
}
