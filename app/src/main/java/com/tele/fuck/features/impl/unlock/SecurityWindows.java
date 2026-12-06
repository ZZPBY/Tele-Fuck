package com.tele.fuck.features.impl.unlock;

import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 禁用安全窗口（对应参考实现的 disableSecurityWindows / C1461）。
 *
 * <p>Telegram 用 {@code WindowManager.LayoutParams.FLAG_SECURE} 阻止截图/录屏。
 * 这里在以下落点清掉该标记，缺一不可：</p>
 * <ul>
 *   <li>{@code android.view.Window#setFlags(int,int)} —— addFlags/clearFlags 的共同落点，
 *       覆盖 FlagSecureReason 这类走活动窗口的路径；</li>
 *   <li>{@code android.view.Window#setAttributes(LayoutParams)} —— PasscodeViewDialog 等
 *       先 {@code params.flags |= FLAG_SECURE} 再 setAttributes 的路径；</li>
 *   <li>{@code android.view.WindowManagerImpl#addView(View,ViewGroup.LayoutParams)} ——
 *       PhotoViewer / SecretMediaViewer 是自建窗口，不经过 Window；</li>
 *   <li>{@code android.view.WindowManagerImpl#updateViewLayout(...)} —— 窗口参数更新时的同类路径；</li>
 *   <li>{@code android.view.SurfaceView#setSecure(boolean)} —— StoryViewer 等视频 Surface 层。</li>
 * </ul>
 *
 * <p>注意：这是全局放开（Passcode、支付页、私密聊天都能截图/录屏），正是本功能的本意。
 * {@code WindowManagerImpl} 是 hidden API，失败时退回 {@code WindowManagerGlobal} 的同名方法；
 * 两者都不可用时其余锚点仍然生效。</p>
 */
public final class SecurityWindows extends Feature {

    private static final String ID = "disableSecurityWindows";
    /** {@code WindowManager.LayoutParams.FLAG_SECURE}，= 0x2000。 */
    private static final int FLAG_SECURE = WindowManager.LayoutParams.FLAG_SECURE;

    public SecurityWindows() {
        super(ID, "禁用安全窗口",
                "移除窗口的防截屏/录屏标记（含私密聊天、动态、Passcode、支付页）",
                true, GROUP_UNLOCK);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;

        // 1) Window#setFlags(int flags, int mask)：addFlags / clearFlags 最终都走这里。
        try {
            Method setFlags = hooks.method("android.view.Window", "setFlags", int.class, int.class);
            hooks.hook(setFlags, "tf." + ID + ".setFlags", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object[] args = chain.getArgs().toArray();
                if (args.length > 0 && args[0] instanceof Integer) {
                    args[0] = ((Integer) args[0]) & ~FLAG_SECURE;
                }
                return chain.proceed(args);
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：其它锚点继续
        }

        // 2) Window#setAttributes(LayoutParams)：PasscodeViewDialog 等是「先 |= FLAG_SECURE
        //    再 setAttributes」，不经过 setFlags，必须单独清。
        try {
            Method setAttributes = hooks.method("android.view.Window", "setAttributes",
                    WindowManager.LayoutParams.class);
            hooks.hook(setAttributes, "tf." + ID + ".setAttributes", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object arg = chain.getArg(0);
                if (arg instanceof WindowManager.LayoutParams) {
                    ((WindowManager.LayoutParams) arg).flags &= ~FLAG_SECURE;
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：其它锚点继续
        }

        // 3/4) 自建窗口：直接改 LayoutParams.flags。
        count += installWindowManager(hooks, "addView");
        count += installWindowManager(hooks, "updateViewLayout");

        // 5) SurfaceView#setSecure(boolean)：强制 false。
        try {
            Method setSecure = hooks.method("android.view.SurfaceView", "setSecure", boolean.class);
            hooks.hook(setSecure, "tf." + ID + ".setSecure", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                return chain.proceed(new Object[]{Boolean.FALSE});
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        return count;
    }

    /**
     * Hook {@code android.view.WindowManagerImpl} 的同名方法；类/签名不可用时退回
     * {@code android.view.WindowManagerGlobal}（不同 Android 版本参数个数不同，全部 Hook）。
     */
    private int installWindowManager(final Hooks hooks, String name) {
        try {
            Method method = hooks.method("android.view.WindowManagerImpl", name,
                    View.class, ViewGroup.LayoutParams.class);
            hookWindowMethod(hooks, method, name);
            return 1;
        } catch (Throwable ignored) {
            // hidden 类或签名不一致：继续尝试 WindowManagerGlobal
        }
        try {
            int index = 0;
            int installed = 0;
            for (Method method : hooks.methods("android.view.WindowManagerGlobal", name)) {
                try {
                    hookWindowMethod(hooks, method, name + index);
                    installed++;
                } catch (Throwable ignored) {
                    // 单个重载装不上不影响其它重载
                }
                index++;
            }
            return installed > 0 ? 1 : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private void hookWindowMethod(final Hooks hooks, Method method, String tag) {
        hooks.hook(method, "tf." + ID + "." + tag, chain -> {
            if (!hooks.on(ID)) {
                return chain.proceed();
            }
            Object[] args = chain.getArgs().toArray();
            for (Object arg : args) {
                if (arg instanceof WindowManager.LayoutParams) {
                    WindowManager.LayoutParams params = (WindowManager.LayoutParams) arg;
                    if ((params.flags & FLAG_SECURE) != 0) {
                        params.flags &= ~FLAG_SECURE;
                    }
                }
            }
            return chain.proceed(args);
        });
    }
}
