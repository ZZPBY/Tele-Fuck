package com.tele.fuck.features.impl.input;

import com.tele.fuck.core.Logs;

import android.content.Context;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import com.tele.fuck.core.Hooks;
import com.tele.fuck.core.Prefs;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * G2「发送前确认」这一组共用的确认对话框工具。
 *
 * <p>做法与参考实现（TAuxiliary {@code C1557}）等价，但换成 13.4.4 更稳的公共入口：</p>
 * <ol>
 *   <li>反射 {@code org.telegram.ui.ActionBar.AlertDialog$Builder}
 *       （构造器有两个：{@code (Context, Theme.ResourcesProvider)} 与 {@code (Context)}）；</li>
 *   <li>用 {@code java.lang.reflect.Proxy} 实现宿主里的
 *       {@code AlertDialog$OnButtonClickListener} 接口（它是普通方法接口，不能传
 *       {@code DialogInterface.OnClickListener}）；</li>
 *   <li>{@code Builder#show()} 弹出，宿主 AlertDialog 继承自 {@code android.app.Dialog}，
 *       {@code builderClass.getMethod("show")} 调用的是 Builder 自己的 show()。</li>
 * </ol>
 *
 * <p>「先拦下 → 弹窗 → 用 ORIGIN 重放」里的最后一步是 {@link #replay}：
 * {@code Chain} 不能跨 intercept 保存，所以确认后统一走
 * {@code Hooks#invoke(...)}（libxposed {@code Invoker.Type.ORIGIN}）。</p>
 *
 * <p>文案一律用本类里的中文常量，不引用宿主资源：参考实现里的
 * {@code PageDown/SendCommand/SendVoiceMessage/SendVideoMessage/BlockedJoinRequest}
 * 在 Telegram 13.4.4 的 {@code res/} 里并不存在（它们在模块自己的资源里）。</p>
 *
 * <p>弹窗失败（类缺失、窗口 token 失效、Activity 已销毁等）时 {@link #ask} 返回 false，
 * 调用方按「未拦截」处理，直接继续原生逻辑，绝不把异常抛给宿主。</p>
 */
final class Confirm {

    private static final String TAG = "Tele-Fuck";

    private static final String ALERT_DIALOG = "org.telegram.ui.ActionBar.AlertDialog";
    private static final String BUILDER = ALERT_DIALOG + "$Builder";
    private static final String ON_BUTTON_LISTENER = ALERT_DIALOG + "$OnButtonClickListener";
    private static final String RESOURCES_PROVIDER = "org.telegram.ui.ActionBar.Theme$ResourcesProvider";
    private static final String LAUNCH_ACTIVITY = "org.telegram.ui.LaunchActivity";
    private static final String ENTER_VIEW = "org.telegram.ui.Components.ChatActivityEnterView";
    private static final String SEND_HELPER = "org.telegram.messenger.SendMessagesHelper";

    /** 确认 / 取消之后要做的事，通常就是「重放原方法」。 */
    interface Task {
        void run();
    }

    private Confirm() {
    }

    // ------------------------------------------------------------------
    // 弹窗
    // ------------------------------------------------------------------

    /** 默认按钮文案：确定 / 取消。 */
    static boolean ask(Hooks hooks, Object host, String title, String message, Task onConfirm, Task onCancel) {
        return ask(hooks, host, title, message, "确定", "取消", onConfirm, onCancel);
    }

    /**
     * 弹一个「确认 / 取消」对话框。
     *
     * @return true 表示已经成功弹出（调用方应该跳过原方法，等回调重放）；
     *         false 表示弹不出来（调用方应该直接 {@code chain.proceed()}）。
     */
    static boolean ask(final Hooks hooks, final Object host, final String title, final String message,
                       final String positive, final String negative,
                       final Task onConfirm, final Task onCancel) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            // 少数路径（例如录音线程）不在主线程：挪到主线程弹，调用方先按「已拦截」处理
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    showDialog(hooks, host, title, message, positive, negative, onConfirm, onCancel);
                }
            });
            return true;
        }
        return showDialog(hooks, host, title, message, positive, negative, onConfirm, onCancel);
    }

    private static boolean showDialog(final Hooks hooks, Object host, String title, String message,
                                      String positive, String negative,
                                      final Task onConfirm, final Task onCancel) {
        try {
            Class<?> builderClass = hooks.cls(BUILDER);
            Object builder = newBuilder(hooks, builderClass, host);
            if (builder == null) {
                return false;
            }
            builderClass.getMethod("setTitle", CharSequence.class).invoke(builder, title);
            if (message != null) {
                builderClass.getMethod("setMessage", CharSequence.class).invoke(builder, message);
            }

            Class<?> listenerClass = hooks.cls(ON_BUTTON_LISTENER);
            final AtomicBoolean answered = new AtomicBoolean(false);

            Object positiveListener = newButtonListener(hooks, listenerClass, new Task() {
                @Override
                public void run() {
                    if (answered.compareAndSet(false, true)) {
                        runTask(onConfirm);
                    }
                }
            });
            Object negativeListener = newButtonListener(hooks, listenerClass, new Task() {
                @Override
                public void run() {
                    if (answered.compareAndSet(false, true)) {
                        runTask(onCancel);
                    }
                }
            });

            builderClass.getMethod("setPositiveButton", CharSequence.class, listenerClass)
                    .invoke(builder, positive, positiveListener);
            builderClass.getMethod("setNegativeButton", CharSequence.class, listenerClass)
                    .invoke(builder, negative, negativeListener);

            try {
                // 返回键 / 点击外部关闭 = 取消（录音、录像的「取消」要把片段丢掉）
                builderClass.getMethod("setOnDismissListener", DialogInterface.OnDismissListener.class)
                        .invoke(builder, new DialogInterface.OnDismissListener() {
                            @Override
                            public void onDismiss(DialogInterface dialog) {
                                if (answered.compareAndSet(false, true)) {
                                    runTask(onCancel);
                                }
                            }
                        });
            } catch (Throwable ignored) {
                // 没有 dismiss 监听不影响主流程
            }

            builderClass.getMethod("show").invoke(builder);
            return true;
        } catch (Throwable t) {
            Logs.w(TAG, "confirm dialog failed: " + t);
            return false;
        }
    }

    private static Object newBuilder(Hooks hooks, Class<?> builderClass, Object host) {
        Context context = context(hooks, host);
        try {
            Class<?> provider = hooks.cls(RESOURCES_PROVIDER);
            Constructor<?> ctor = builderClass.getConstructor(Context.class, provider);
            return ctor.newInstance(context, null);
        } catch (Throwable ignored) {
            // 老宿主没有 ResourcesProvider 参数
        }
        try {
            return builderClass.getConstructor(Context.class).newInstance(context);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object newButtonListener(final Hooks hooks, Class<?> listenerClass, final Task task) {
        return Proxy.newProxyInstance(hooks.classLoader(), new Class<?>[]{listenerClass},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        String name = method.getName();
                        if ("onClick".equals(name)) {
                            // AlertDialog$OnButtonClickListener#onClick(AlertDialog, int)
                            runTask(task);
                            return null;
                        }
                        if ("equals".equals(name)) {
                            return proxy == (args != null && args.length == 1 ? args[0] : null);
                        }
                        if ("hashCode".equals(name)) {
                            return System.identityHashCode(proxy);
                        }
                        if ("toString".equals(name)) {
                            return "TeleFuckConfirm";
                        }
                        return null;
                    }
                });
    }

    private static void runTask(Task task) {
        if (task == null) {
            return;
        }
        try {
            task.run();
        } catch (Throwable t) {
            Logs.w(TAG, "confirm action failed: " + t);
        }
    }

    // ------------------------------------------------------------------
    // 上下文解析
    // ------------------------------------------------------------------

    /**
     * 找一个能承载 Dialog 的 Context。
     * 依次尝试：宿主对象本身 → View#getContext → {@code getParentActivity} →
     * 当前最上层 Fragment 的 Activity → {@code LaunchActivity.instance} → Application（兜底）。
     */
    static Context context(Hooks hooks, Object host) {
        try {
            if (host instanceof Context) {
                return (Context) host;
            }
            if (host instanceof View) {
                Context context = ((View) host).getContext();
                if (context != null) {
                    return context;
                }
            }
            Context fromHost = asContext(hooks.call(host, "getParentActivity"));
            if (fromHost != null) {
                return fromHost;
            }
            Object fragment = hooks.callStatic(LAUNCH_ACTIVITY, "getSafeLastFragment");
            Context fromFragment = asContext(hooks.call(fragment, "getParentActivity"));
            if (fromFragment != null) {
                return fromFragment;
            }
            Context instance = asContext(hooks.getStatic(LAUNCH_ACTIVITY, "instance"));
            if (instance != null) {
                return instance;
            }
        } catch (Throwable ignored) {
            // 落到 Application
        }
        return Prefs.currentApplication();
    }

    private static Context asContext(Object value) {
        return value instanceof Context ? (Context) value : null;
    }

    // ------------------------------------------------------------------
    // 「先拦下 → 确认 → 用 ORIGIN 重放」的公共工具
    // ------------------------------------------------------------------

    /** 用 libxposed {@code Invoker.Type.ORIGIN} 重放原方法（绕开模块自己的 Hook 链）。 */
    static void replay(Hooks hooks, Executable executable, Object target, Object[] args) {
        try {
            hooks.invoke(executable, target, args == null ? new Object[0] : args);
        } catch (Throwable t) {
            Logs.w(TAG, "replay failed: " + executable + " -> " + t);
        }
    }

    /** {@code SendMessagesHelper#sendMessage(SendMessageParams)}，G2 里三个功能共用这个发送入口。 */
    static Method sendMessageMethod(Hooks hooks) throws Throwable {
        try {
            return hooks.method(SEND_HELPER, "sendMessage",
                    hooks.cls(SEND_HELPER + "$SendMessageParams"));
        } catch (Throwable ignored) {
            return hooks.anyMethod(SEND_HELPER, "sendMessage", 1);
        }
    }

    /** {@code ChatActivityEnterView#isInScheduleMode()}（13.4.4 是 public）。 */
    static boolean inScheduleMode(Hooks hooks, Object enterView) {
        Object value = hooks.call(enterView, "isInScheduleMode");
        return value instanceof Boolean && (Boolean) value;
    }

    /**
     * 从 javac 生成的匿名内部类实例里找出外部类实例（{@code this$0} 字段）。
     * 不依赖字段名：按字段类型匹配，R8 关闭时类型是宿主里的原类。
     */
    static Object outerOf(Object inner, String outerClassName) {
        if (inner == null) {
            return null;
        }
        for (Class<?> type = inner.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!field.getType().getName().equals(outerClassName)) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(inner);
                    if (value != null) {
                        return value;
                    }
                } catch (Throwable ignored) {
                    // 继续找下一个
                }
            }
        }
        return null;
    }

    static int toInt(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    static long toLong(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }
}
