package com.tele.fuck.features.impl.message;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 禁止 Telegram 上传日志（强制开启、不在设置页显示）。
 *
 * <p>参考 TAuxiliary 13.4.6.5 的 {@code DisableTelegramUploadCrashes}
 * （{@code C1487}：强制初始化、从设置列表隐藏），目标是阻止 Telegram 自动把包含
 * Xposed / 模块调用栈的崩溃与异常日志上传给 Crashlytics / App Center。</p>
 *
 * <p>锚点与处理：</p>
 * <ol>
 *   <li>{@code ApplicationLoader#appCenterLog(Throwable)}（13.2.1 – 13.4.6 均存在）——
 *       FileLog 的 {@code e(Throwable)} / {@code fatal(Throwable)} 最终都走这里，直接跳过；</li>
 *   <li>{@code AndroidUtilities#appCenterLog(Throwable)}（13.2.1 – 13.4.6 均存在）——
 *       与上一条互为兜底，避免宿主直接调用包装方法；</li>
 *   <li>{@code ApplicationLoader#startAppCenter(Activity)}（13.2.1 – 13.4.6 均存在）——
 *       不初始化崩溃上报组件，避免设置 Crashlytics 启用标记 / 用户信息；</li>
 *   <li>Firebase Crashlytics（类存在才装，类名属于第三方库，不进入 Telegram 锚点核对）：
 *       {@code setCrashlyticsCollectionEnabled} 强制改为 false，
 *       {@code recordException(Throwable)} / {@code log(String)} 与
 *       {@code CrashlyticsCore#logException(Throwable)} 直接返回；</li>
 *   <li>App Center {@code Crashes#trackError} 全部重载（类存在才装）直接返回。</li>
 * </ol>
 *
 * <p><b>强制语义</b>：本功能没有开关，Hook 内部不读取 {@code hooks.on(id)}；即使有人往
 * {@code telefuck} 偏好里写入 false 也仍然拦截。这对应参考实现的「强制开启，防止日志内容
 * 包含 Xposed 模块信息」。Telegram 里由用户手动触发的「发送日志 / Share logs」只是导出压缩包
 * 后交给系统分享，不经过上述崩溃上报通道，不在本功能的拦截范围内。</p>
 */
public final class DisableTelegramUploadLogs extends Feature {

    public static final String ID = "disableTelegramUploadLogs";

    private static final String APPLICATION_LOADER = "org.telegram.messenger.ApplicationLoader";
    private static final String ANDROID_UTILITIES = "org.telegram.messenger.AndroidUtilities";
    private static final String FIREBASE_CRASHLYTICS = "com.google.firebase.crashlytics.FirebaseCrashlytics";
    private static final String CRASHLYTICS_CORE =
            "com.google.firebase.crashlytics.internal.common.CrashlyticsCore";
    private static final String APP_CENTER_CRASHES = "com.microsoft.appcenter.crashes.Crashes";

    public DisableTelegramUploadLogs() {
        super(ID, "禁止 Telegram 上传日志",
                "强制开启：拦截自动崩溃与异常日志上报，避免日志带上 Xposed 模块信息",
                true, GROUP_MESSAGE, 0, true);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        // 强制功能：不判断 Prefs，装上的 Hook 永远拦截。
        count += anchor(() -> {
            Method method = hooks.method(APPLICATION_LOADER, "appCenterLog", Throwable.class);
            hooks.hook(method, "tf." + ID + ".appCenterLog", chain -> null);
            return 1;
        });
        count += anchor(() -> {
            Method method = hooks.method(ANDROID_UTILITIES, "appCenterLog", Throwable.class);
            hooks.hook(method, "tf." + ID + ".android.appCenterLog", chain -> null);
            return 1;
        });
        count += anchor(() -> {
            Method method = hooks.anyMethod(APPLICATION_LOADER, "startAppCenter", 1);
            hooks.hook(method, "tf." + ID + ".startAppCenter", chain -> null);
            return 1;
        });
        count += installCrashlytics(hooks);
        return count;
    }

    private interface Anchor {
        int run() throws Throwable;
    }

    private int anchor(Anchor action) {
        try {
            return action.run();
        } catch (Throwable ignored) {
            // 单条锚点缺失不影响同功能其它兜底
            return 0;
        }
    }

    private int installCrashlytics(Hooks hooks) {
        int count = 0;
        // 可选锚点：Telegram 的崩溃上报库在不同构建里可能启用或禁用，类不存在就跳过。
        count += optional(() -> {
            Method method = hooks.method(FIREBASE_CRASHLYTICS,
                    "setCrashlyticsCollectionEnabled", boolean.class);
            hooks.hook(method, "tf." + ID + ".crashlytics.collection", chain -> {
                Object[] args = chain.getArgs().toArray();
                if (args.length > 0) {
                    args[0] = Boolean.FALSE;
                }
                return chain.proceed(args);
            });
            return 1;
        });
        count += optional(() -> {
            Method method = hooks.method(FIREBASE_CRASHLYTICS,
                    "recordException", Throwable.class);
            hooks.hook(method, "tf." + ID + ".crashlytics.record", chain -> null);
            return 1;
        });
        count += optional(() -> {
            Method method = hooks.method(FIREBASE_CRASHLYTICS, "log", String.class);
            hooks.hook(method, "tf." + ID + ".crashlytics.log", chain -> null);
            return 1;
        });
        count += optional(() -> {
            Method method = hooks.method(CRASHLYTICS_CORE, "logException", Throwable.class);
            hooks.hook(method, "tf." + ID + ".crashlytics.core", chain -> null);
            return 1;
        });
        count += optional(() -> {
            int overloads = 0;
            for (Method method : hooks.methods(APP_CENTER_CRASHES, "trackError")) {
                hooks.hook(method, "tf." + ID + ".appCenter.trackError/"
                        + method.getParameterTypes().length, chain -> null);
                overloads++;
            }
            if (overloads == 0) {
                throw new NoSuchMethodException(APP_CENTER_CRASHES + "#trackError");
            }
            return overloads;
        });
        return count;
    }

    private int optional(Anchor action) {
        try {
            return action.run();
        } catch (Throwable ignored) {
            // 第三方库不存在 / 版本签名变化：保持拦截主路径，不阻塞功能安装
            return 0;
        }
    }
}
