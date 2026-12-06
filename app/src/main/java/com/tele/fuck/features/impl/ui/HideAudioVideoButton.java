package com.tele.fuck.features.impl.ui;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 禁用 录音/拍摄 按钮（默认关）：把输入栏右下角的「按住说话/拍摄圆视频」容器压成 0 尺寸。
 *
 * <p>锚点（Telegram 13.4.4）：</p>
 * <ol>
 *   <li>{@code ChatActivityEnterView} 5 参构造器 3941（after）：拿到
 *       {@code audioVideoButtonContainer}（615）后<b>不 removeView</b>——13.4.4 的
 *       1195 / 10174 两处直接 {@code audioVideoButtonContainer.getParent()
 *       .requestDisallowInterceptTouchEvent(true)}，摘掉会让 getParent() 为 null 而 NPE。
 *       这里改成「宽高置 0 + GONE + 吞触摸」，parent 始终保留。</li>
 *   <li>{@code ChatActivityEnterView#getSendButton()} 14916（替换返回值）：官方在发送
 *       按钮不可见时兜底返回 {@code audioVideoButtonContainer}；容器被压扁后这个兜底会
 *       把不可见的 0 尺寸 View 交给调用方，所以直接返回 {@code sendButton} 字段。</li>
 * </ol>
 *
 * <p>关掉开关时时，{@code getSendButton()} 的钩子会顺手把容器尺寸/可见性/触摸还原，
 * 让已有输入栏恢复原生行为（原始 LayoutParams 用 WeakHashMap 记录，值不反向引用
 * 视图，不会把已经销毁的输入栏吊在内存里）。</p>
 */
public final class HideAudioVideoButton extends Feature {

    private static final String ID = "disableAudioVideoButton";

    private static final String ENTER_VIEW = "org.telegram.ui.Components.ChatActivityEnterView";

    private static final View.OnTouchListener TOUCH_SWALLOW = new View.OnTouchListener() {
        @Override
        public boolean onTouch(View view, MotionEvent event) {
            return true;
        }
    };

    /** 容器 -> {原始 LayoutParams 拷贝, 原始 visibility}。key 是弱引用，value 不引用视图。 */
    private final Map<Object, Object[]> original =
            Collections.synchronizedMap(new WeakHashMap<Object, Object[]>());

    public HideAudioVideoButton() {
        super(ID, "禁用 录音/拍摄 按钮",
                "输入栏不再显示「按住说话/拍摄圆视频」按钮（保留视图本身，避免 getParent() 空指针）",
                false, GROUP_UI);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;

        // ① 构造器 after：压扁 audioVideoButtonContainer（保留 parent）
        try {
            List<Constructor<?>> constructors = hooks.ctors(ENTER_VIEW);
            for (final Constructor<?> constructor : constructors) {
                Class<?>[] params = constructor.getParameterTypes();
                if (params.length != 5 || params[3] != boolean.class) {
                    continue;
                }
                try {
                    hooks.hook(constructor, "tf." + ID + "/enterView", chain -> {
                        Object result = chain.proceed();
                        if (hooks.on(ID)) {
                            try {
                                disable(hooks, chain.getThisObject());
                            } catch (Throwable ignored) {
                                // 字段缺失：不影响输入栏本身
                            }
                        }
                        return result;
                    });
                    count++;
                } catch (Throwable ignored) {
                    // 单个构造器装不上不影响其它重载
                }
            }
        } catch (Throwable ignored) {
            // 类缺失：跳过这条锚点
        }

        // ② getSendButton：始终给真实的发送按钮；关开关时顺带恢复容器
        try {
            Method getSendButton = hooks.method(ENTER_VIEW, "getSendButton");
            hooks.hook(getSendButton, "tf." + ID + "/getSendButton", chain -> {
                Object enterView = chain.getThisObject();
                if (hooks.on(ID)) {
                    Object sendButton = hooks.get(enterView, "sendButton");
                    if (sendButton != null) {
                        return sendButton;
                    }
                    return chain.proceed();
                }
                try {
                    restore(hooks, enterView);
                } catch (Throwable ignored) {
                    // 恢复失败就按原生走
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：getSendButton 的兜底会返回被压扁的容器，但功能本身只是少一层保护
        }

        return count;
    }

    private void disable(Hooks hooks, Object enterView) {
        Object container = hooks.get(enterView, "audioVideoButtonContainer");
        if (!(container instanceof View)) {
            return;
        }
        View view = (View) container;
        if (!original.containsKey(container)) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            ViewGroup.LayoutParams copy = params == null
                    ? null
                    : new ViewGroup.LayoutParams(params.width, params.height);
            original.put(container, new Object[]{copy, view.getVisibility()});
        }
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null) {
            params.width = 0;
            params.height = 0;
            view.setLayoutParams(params);
        }
        view.setVisibility(View.GONE);
        view.setOnTouchListener(TOUCH_SWALLOW);
    }

    private void restore(Hooks hooks, Object enterView) {
        Object container = hooks.get(enterView, "audioVideoButtonContainer");
        if (!(container instanceof View)) {
            return;
        }
        Object[] previous = original.remove(container);
        if (previous == null) {
            return;
        }
        View view = (View) container;
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null && previous[0] instanceof ViewGroup.LayoutParams) {
            ViewGroup.LayoutParams source = (ViewGroup.LayoutParams) previous[0];
            params.width = source.width;
            params.height = source.height;
            view.setLayoutParams(params);
        }
        view.setVisibility(previous[1] instanceof Integer ? (Integer) previous[1] : View.VISIBLE);
        view.setOnTouchListener(null);
    }
}
