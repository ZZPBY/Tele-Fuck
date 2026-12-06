package com.tele.fuck.features.impl.message;

import android.view.View;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 禁止跳转到下一个频道。
 *
 * <p>Telegram 的交互是：在频道聊天列表底部继续下拉 → 逐渐露出「下一个频道」卡片 → 松手跳转。
 * 涉及两段代码（Telegram 13.4.4，{@code org/telegram/ui/ChatActivity.java}）：</p>
 * <ul>
 *   <li>下拉累积：{@code GridLayoutManagerFixed} 的匿名子类（6665 行创建）里的
 *       {@code scrollVerticallyBy}(6804 行)，6862 行 {@code pullingDownOffset += dy * k}；</li>
 *   <li>松手跳转：{@code ChatActivity#animateToNextChat()}（11823 行），
 *       由 5269-5284 行在 {@code progress == 1} 时调用。</li>
 * </ul>
 *
 * <p>两个锚点：</p>
 * <ol>
 *   <li><b>主锚点</b> {@code ChatActivity#animateToNextChat()}：开关打开时直接跳过，
 *       无论下拉进度如何都不会切频道（最可靠，写死的方法名不受匿名类编号影响）；</li>
 *   <li><b>补充锚点</b> 匿名 LayoutManager 的 {@code scrollVerticallyBy}：原方法跑完后把
 *       {@code pullingDownOffset}（1210 行）清零，于是 5268 行的 {@code progress} 永远是 0，
 *       连「下拉露出下一频道」的视觉反馈都不会出现。</li>
 * </ol>
 *
 * <p>匿名类不能写死 {@code ChatActivity$24}：先扫 {@code getDeclaredClasses()}（未来版本若把
 * LayoutManager 提成命名内部类也能命中），再按二进制名 {@code ChatActivity$1..$200} 逐个探测
 * 父类为 {@code GridLayoutManagerFixed} 且声明了 {@code scrollVerticallyBy} 的那个 ——
 * 全程不依赖具体序号。</p>
 */
public final class NoJumpNextChannel extends Feature {

    public static final String ID = "disableJumpingToNextChannel";

    private static final String CHAT_ACTIVITY = "org.telegram.ui.ChatActivity";
    private static final String GRID_LAYOUT_MANAGER = "androidx.recyclerview.widget.GridLayoutManagerFixed";
    /** 匿名类扫描上限：13.4.4 的 ChatActivity.java 里匿名类表达式约 186 个，留足余量。 */
    private static final int MAX_ANONYMOUS_SCAN = 300;

    public NoJumpNextChannel() {
        super(ID, "禁止跳转到下一个频道",
                "在频道底部继续下拉时不再切换到下一个频道",
                true, GROUP_MESSAGE);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        count += anchor(() -> installAnimateToNextChat(hooks));
        count += anchor(() -> installPullingDownReset(hooks));
        return count;
    }

    private interface Anchor {
        int run() throws Throwable;
    }

    private int anchor(Anchor action) {
        try {
            return action.run();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // 锚点 1：松手后的跳转
    // ------------------------------------------------------------------

    private int installAnimateToNextChat(Hooks hooks) throws Throwable {
        Method method = hooks.method(CHAT_ACTIVITY, "animateToNextChat");
        hooks.hook(method, "tf." + ID + ".animate", chain -> {
            if (!hooks.on(ID)) {
                return chain.proceed();
            }
            // 不跳转；顺手复位下拉状态，否则界面会停在「卡片已露出、松手没反应」的姿势
            resetPullingDown(hooks, chain.getThisObject());
            return null;
        });
        return 1;
    }

    // ------------------------------------------------------------------
    // 锚点 2：下拉累积归零
    // ------------------------------------------------------------------

    private int installPullingDownReset(Hooks hooks) throws Throwable {
        Class<?> chatActivity = hooks.cls(CHAT_ACTIVITY);
        Class<?> base = hooks.cls(GRID_LAYOUT_MANAGER);
        Method scroll = findScrollVerticallyBy(hooks, chatActivity, base);
        if (scroll == null) {
            throw new NoSuchMethodException(CHAT_ACTIVITY + "$*#scrollVerticallyBy");
        }
        hooks.hook(scroll, "tf." + ID + ".scroll", chain -> {
            Object scrolled = chain.proceed();
            if (hooks.on(ID)) {
                resetPullingDown(hooks, hooks.get(chain.getThisObject(), "this$0"));
            }
            return scrolled;
        });
        return 1;
    }

    /** 运行时定位 ChatActivity 里那个继承 GridLayoutManagerFixed 的匿名类。 */
    private Method findScrollVerticallyBy(Hooks hooks, Class<?> chatActivity, Class<?> base) {
        // 1) 命名成员类（若未来版本把 LayoutManager 提炼出来）
        Class<?>[] declared;
        try {
            declared = chatActivity.getDeclaredClasses();
        } catch (Throwable ignored) {
            declared = new Class<?>[0];
        }
        for (Class<?> candidate : declared) {
            if (!base.isAssignableFrom(candidate)) {
                continue;
            }
            Method method = scrollMethod(candidate);
            if (method != null) {
                return method;
            }
        }
        // 2) 匿名类不在 getDeclaredClasses() 里，按 $N 探测（编号随版本变，所以不写死）
        String prefix = chatActivity.getName() + "$";
        for (int i = 1; i <= MAX_ANONYMOUS_SCAN; i++) {
            Class<?> candidate;
            try {
                candidate = hooks.cls(prefix + i);
            } catch (ClassNotFoundException notFound) {
                break; // 匿名类编号连续，断了就没必要继续
            } catch (Throwable ignored) {
                continue;
            }
            if (!base.isAssignableFrom(candidate)) {
                continue;
            }
            Method method = scrollMethod(candidate);
            if (method != null) {
                return method;
            }
        }
        return null;
    }

    private static Method scrollMethod(Class<?> type) {
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().equals("scrollVerticallyBy")
                    && method.getParameterTypes().length == 3) {
                method.setAccessible(true);
                return method;
            }
        }
        return null;
    }

    /** 把 {@code pullingDownOffset} 归零，并同步原生在 6866-6872 行基于它做的两处状态。 */
    private void resetPullingDown(Hooks hooks, Object activity) {
        if (activity == null) {
            return;
        }
        Object offset = hooks.get(activity, "pullingDownOffset");
        if (offset instanceof Number && ((Number) offset).floatValue() == 0f) {
            return;
        }
        hooks.set(activity, "pullingDownOffset", Float.valueOf(0f));
        Object animator = hooks.get(activity, "animatorPullingDownContainerVisibility");
        if (animator != null) {
            hooks.call(animator, "setValue", Boolean.FALSE, Boolean.TRUE);
        }
        Object listView = hooks.get(activity, "chatListView");
        if (listView instanceof View) {
            ((View) listView).setOverScrollMode(View.OVER_SCROLL_ALWAYS);
            ((View) listView).invalidate();
        }
    }
}
