package com.tele.fuck.features.impl.ui;

import android.view.MotionEvent;
import android.view.View;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 禁用 录音/拍摄 按钮（默认关）：输入栏右下角不再出现「按住说话 / 拍摄圆视频」按钮，
 * 但发送文本按钮保持原生行为。
 *
 * <p><b>为什么不能把容器 setVisibility(GONE)</b>：{@code ChatActivityEnterView#checkSendButton}
 * 的「输入框有文字」分支用 {@code audioVideoButtonContainer.getVisibility() == VISIBLE}
 * 当门槛（13.4.6 约 12649 行），通过了才启动发送按钮的入场动画。容器提前 GONE 时门槛为
 * false，{@code shownSendButton} 虽然被置 true 却不会真正显示发送按钮——这就是旧版
 * 「录音/拍摄按钮一关，发送按钮一起空白、点击没反应」的原因。</p>
 *
 * <p>现在的做法：容器的可见性与尺寸<b>完全交给宿主</b>，只在开关打开时把它变成
 * 「透明 + 吞掉触摸 + 无障碍隐藏」：alpha 置 0 让圆形底和麦克风/相机图标都看不见；
 * {@code OnTouchListener} 恒返回 true，避免触发容器的录音 onTouchEvent。发送按钮在
 * {@code sendButtonContainer} 里比容器后添加（z 序在上），可见时先拿到触摸，不受影响。</p>
 *
 * <p>锚点（Telegram 13.4.6 已核对；签名按名字 + 参数个数匹配，兼容 13.2.1 – 13.4.6）：</p>
 * <ol>
 *   <li>{@code ChatActivityEnterView} 5 参构造器（after）：新建输入栏时隐藏；</li>
 *   <li>{@code ChatActivityEnterView#checkSendButton(boolean)}（after）：文字/表情等状态变化后
 *       重新压回透明（也是开关即时生效点）；</li>
 *   <li>{@code ChatActivityEnterView#updateRecordButton(Chat, UserFull)}（after）：它会重设容器
 *       alpha（0.5 / 1.0），这里再压回 0；</li>
 *   <li>{@code ChatActivityEnterView#onResume()}（after）：从设置页返回聊天时立即同步开关；</li>
 *   <li>{@code ChatActivityEnterView#getSendButton()}：宿主在发送按钮不可见时会兜底返回
 *       {@code audioVideoButtonContainer}，而部分调用方（转发预览的 {@code didSendPressed}）
 *       直接 {@code callOnClick()}；开启时统一返回 {@code sendButton} 字段，保证发送路径还在。</li>
 * </ol>
 *
 * <p>关掉开关时恢复容器的 alpha / 触摸监听 / 可聚焦 / 无障碍，原生行为完全一致。
 * 原始值用 {@link WeakHashMap} 记录（key 是容器，value 不反向引用视图，不会吊住已销毁的输入栏）。</p>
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

    /**
     * 容器 → {原始 alpha, 原始 focusable, 原始 accessibility}。
     *
     * <p>不记录原始 OnTouchListener：Telegram 13.4.6 里容器的触摸逻辑写在匿名类的
     * {@code onTouchEvent} 里（带 {@code setOnTouchListener} 的旧代码已注释），没有 listener；
     * {@code View#getOnTouchListener} 又是 hidden API，编译期不可用，所以恢复时统一置 null。</p>
     */
    private final Map<Object, Object[]> original =
            Collections.synchronizedMap(new WeakHashMap<Object, Object[]>());

    public HideAudioVideoButton() {
        super(ID, "禁用 录音/拍摄 按钮",
                "输入栏不再显示「按住说话/拍摄圆视频」按钮；发送文本按钮保持正常",
                false, GROUP_UI);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;

        // ① 构造器 after：新输入栏建好就隐藏（只改 alpha/触摸，不动 visibility/尺寸）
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
                        sync(hooks, chain.getThisObject());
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

        // ② checkSendButton / updateRecordButton / onResume：宿主改状态后重新同步
        count += hookSync(hooks, "checkSendButton", 1);
        count += hookSync(hooks, "updateRecordButton", 2);
        count += hookSync(hooks, "onResume", 0);

        // ③ getSendButton：始终给真实的发送按钮；关开关时顺带恢复容器
        try {
            Method getSendButton = hooks.method(ENTER_VIEW, "getSendButton");
            hooks.hook(getSendButton, "tf." + ID + "/getSendButton", chain -> {
                Object enterView = chain.getThisObject();
                if (hooks.on(ID)) {
                    apply(hooks, enterView);
                    Object sendButton = hooks.get(enterView, "sendButton");
                    if (sendButton != null) {
                        return sendButton;
                    }
                    return chain.proceed();
                }
                restore(hooks, enterView);
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：下方发送逻辑仍按原生走
        }

        return count;
    }

    /** 钩一个「方法执行完后重新同步容器状态」的锚点；装不上返回 0。 */
    private int hookSync(final Hooks hooks, String methodName, int params) {
        try {
            Method method = hooks.anyMethod(ENTER_VIEW, methodName, params);
            hooks.hook(method, "tf." + ID + "/" + methodName, chain -> {
                Object result = chain.proceed();
                sync(hooks, chain.getThisObject());
                return result;
            });
            return 1;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private void sync(Hooks hooks, Object enterView) {
        if (hooks.on(ID)) {
            apply(hooks, enterView);
        } else {
            restore(hooks, enterView);
        }
    }

    private void apply(Hooks hooks, Object enterView) {
        Object container = hooks.get(enterView, "audioVideoButtonContainer");
        if (!(container instanceof View)) {
            return;
        }
        View view = (View) container;
        if (!original.containsKey(container)) {
            original.put(container, new Object[]{
                    view.getAlpha(),
                    view.isFocusable(),
                    view.getImportantForAccessibility()
            });
        }
        if (view.getAlpha() != 0f) {
            view.setAlpha(0f);
        }
        // setOnTouchListener 只是字段赋值，重复设置没有副作用；读回来需要 hidden API，所以不做比较
        view.setOnTouchListener(TOUCH_SWALLOW);
        if (view.isFocusable()) {
            view.setFocusable(false);
        }
        if (view.getImportantForAccessibility() != View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
            view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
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
        view.setAlpha(previous[0] instanceof Float ? (Float) previous[0] : 1f);
        view.setOnTouchListener(null);
        view.setFocusable(previous[1] instanceof Boolean ? (Boolean) previous[1] : true);
        view.setImportantForAccessibility(previous[2] instanceof Integer
                ? (Integer) previous[2] : View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
}
