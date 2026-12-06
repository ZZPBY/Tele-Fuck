package com.tele.fuck.features.impl.message;

import android.view.View;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 禁止 Telegram 检查更新。
 *
 * <p>锚点（Telegram 13.4.4）：</p>
 * <ul>
 *   <li>{@code LaunchActivity#checkAppUpdate(boolean, Browser.Progress)}（6137 行）——
 *       void 方法直接跳过，等于整段不执行；</li>
 *   <li>{@code SharedConfig#setNewAppVersionAvailable(TLRPC.TL_help_appUpdate)}（791 行）——
 *       强制返回 false，从不记录「有可用更新」；</li>
 *   <li>{@code SharedConfig#loadConfig()}（511 行）—— 之后清空静态字段
 *       {@code pendingAppUpdate} / {@code pendingAppUpdateBuildVersion}（331/332 行）；</li>
 *   <li>{@code MainTabsActivity#updateLayout()}（298 行）—— 之后把更新条
 *       {@code updateLayoutWrapper.updateLayout} 置 GONE（13.4.4 的字段链已从
 *       {@code MainTabsActivity.updateLayout: IUpdateLayout} 挪到 wrapper 里）；</li>
 *   <li>{@code MainTabsActivity#didReceivedNotification(int, int, Object[])}（1037 行）——
 *       收到 {@code NotificationCenter.appUpdateAvailable} 时再隐藏一次。</li>
 * </ul>
 *
 * <p>注意：release 构建里 {@code checkAppUpdate} 本来就对非 standalone/beta 构建早退
 * （6138/6141 行），所以本功能实际收益在 beta/standalone 构建上。</p>
 */
public final class DisableUpdateCheck extends Feature {

    public static final String ID = "disableTelegramToCheckForUpdate";

    private static final String SHARED_CONFIG = "org.telegram.messenger.SharedConfig";
    private static final String MAIN_TABS = "org.telegram.ui.MainTabsActivity";

    public DisableUpdateCheck() {
        super(ID, "禁止 Telegram 检查更新",
                "跳过更新检查、清空待安装更新，并隐藏聊天列表里的更新提示条",
                true, GROUP_MESSAGE);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        count += anchor(() -> installSkipCheck(hooks));
        count += anchor(() -> installNoVersionAvailable(hooks));
        count += anchor(() -> installClearPending(hooks));
        count += anchor(() -> installHideUpdateBar(hooks));
        count += anchor(() -> installNotificationHook(hooks));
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
    // 1) 不检查
    // ------------------------------------------------------------------

    private int installSkipCheck(Hooks hooks) throws Throwable {
        Method method = hooks.anyMethod("org.telegram.ui.LaunchActivity", "checkAppUpdate", 2);
        hooks.hook(method, "tf." + ID + ".check", chain ->
                hooks.on(ID) ? null : chain.proceed());
        return 1;
    }

    // ------------------------------------------------------------------
    // 2) 从不记录「有可用更新」
    // ------------------------------------------------------------------

    private int installNoVersionAvailable(Hooks hooks) throws Throwable {
        Method method = hooks.anyMethod(SHARED_CONFIG, "setNewAppVersionAvailable", 1);
        hooks.hook(method, "tf." + ID + ".available", chain ->
                hooks.on(ID) ? Boolean.FALSE : chain.proceed());
        return 1;
    }

    // ------------------------------------------------------------------
    // 3) loadConfig 之后清掉残留
    // ------------------------------------------------------------------

    private int installClearPending(Hooks hooks) throws Throwable {
        Method method = hooks.method(SHARED_CONFIG, "loadConfig");
        hooks.hook(method, "tf." + ID + ".loadConfig", chain -> {
            Object result = chain.proceed();
            if (hooks.on(ID)) {
                clearPending(hooks);
            }
            return result;
        });
        return 1;
    }

    private void clearPending(Hooks hooks) {
        hooks.setStatic(SHARED_CONFIG, "pendingAppUpdate", null);
        hooks.setStatic(SHARED_CONFIG, "pendingAppUpdateBuildVersion", Integer.valueOf(0));
    }

    // ------------------------------------------------------------------
    // 4) 隐藏更新条
    // ------------------------------------------------------------------

    private int installHideUpdateBar(Hooks hooks) throws Throwable {
        Method method = hooks.method(MAIN_TABS, "updateLayout");
        hooks.hook(method, "tf." + ID + ".layout", chain -> {
            Object result = chain.proceed();
            if (hooks.on(ID)) {
                hideUpdateBar(hooks, chain.getThisObject());
            }
            return result;
        });
        return 1;
    }

    private int installNotificationHook(Hooks hooks) throws Throwable {
        // 通知 id 必须运行时读：安装阶段读 NotificationCenter 的静态字段会触发它的 <clinit>，
        // 那时宿主 Application 还没建好（详见 Hooks#installPhase 的注释）。
        final int[] updateNotification = new int[]{Integer.MIN_VALUE};
        Method method = hooks.method(MAIN_TABS, "didReceivedNotification",
                int.class, int.class, Object[].class);
        hooks.hook(method, "tf." + ID + ".notification", chain -> {
            Object result = chain.proceed();
            if (hooks.on(ID)) {
                int target = updateNotification[0];
                if (target == Integer.MIN_VALUE) {
                    target = intStatic(hooks, "org.telegram.messenger.NotificationCenter",
                            "appUpdateAvailable", -1);
                    updateNotification[0] = target;
                }
                Object id = chain.getArg(0);
                if (target < 0
                        || (id instanceof Number && ((Number) id).intValue() == target)) {
                    hideUpdateBar(hooks, chain.getThisObject());
                }
            }
            return result;
        });
        return 1;
    }

    /**
     * 13.4.4 的更新条是 {@code updateLayoutWrapper} 的子 View（{@code UpdateLayoutWrapper.updateLayout}），
     * 高度由 {@code isUpdateLayoutVisible()} 决定 —— 隐藏子 View 才会让整条消失。
     */
    private void hideUpdateBar(Hooks hooks, Object activity) {
        Object wrapper = hooks.get(activity, "updateLayoutWrapper");
        if (wrapper == null) {
            return;
        }
        Object bar = hooks.get(wrapper, "updateLayout");
        if (bar instanceof View) {
            ((View) bar).setVisibility(View.GONE);
        }
    }

    private static int intStatic(Hooks hooks, String className, String fieldName, int def) {
        Object value = hooks.getStatic(className, fieldName);
        return value instanceof Number ? ((Number) value).intValue() : def;
    }
}
