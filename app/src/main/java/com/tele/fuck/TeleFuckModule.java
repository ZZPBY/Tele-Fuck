package com.tele.fuck;

import android.util.Log;

import com.tele.fuck.core.DisclaimerGate;
import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;
import com.tele.fuck.core.LogExport;
import com.tele.fuck.core.Logs;
import com.tele.fuck.core.Prefs;
import com.tele.fuck.core.SettingsEntry;
import com.tele.fuck.core.Version;
import com.tele.fuck.features.Features;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * Tele-Fuck —— Telegram 客户端增强模块（LSPosed / libxposed API 102）。
 *
 * <p>模块能力分两部分：</p>
 * <ol>
 *   <li><b>本地会员</b>：让客户端认为当前账号是 Premium（仅客户端侧）；</li>
 *   <li><b>一组可开关的增强</b>：配置在 Telegram 设置里的「Tele-Fuck」一行，点开是开关面板。</li>
 * </ol>
 *
 * <p>只作用于 <b>无混淆</b> 构建（R8 关闭，类名/方法名保持原样）。每个功能在
 * {@code onPackageLoaded} 阶段各自安装、各自 try/catch，单条失败只记日志；
 * 开关值在 Hook 内部实时读取，所以改设置立刻生效、不需要重启。</p>
 */
public final class TeleFuckModule extends XposedModule {

    private static final String TAG = "Tele-Fuck";

    private final Object installLock = new Object();

    private volatile boolean installed;

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        mirror(Log.INFO, TAG, "loaded into " + param.getProcessName() + " (api=" + getApiVersion() + ")");
    }

    /** 默认 ClassLoader 就绪时触发（早于 Application 实例化），此时装 Hook 最稳。 */
    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        if (!isTargetPackage(param.getPackageName())) {
            return;
        }
        try {
            install(param.getDefaultClassLoader());
        } catch (Throwable t) {
            mirror(Log.ERROR, TAG, "onPackageLoaded failed: " + t, t);
        }
    }

    /** 作为兜底：如果 onPackageLoaded 阶段一个功能都没装上，这里再试一次。 */
    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!isTargetPackage(param.getPackageName()) || installed) {
            return;
        }
        try {
            install(param.getClassLoader());
        } catch (Throwable t) {
            mirror(Log.ERROR, TAG, "onPackageReady failed: " + t, t);
        }
    }

    private void install(ClassLoader classLoader) {
        if (classLoader == null) {
            return;
        }
        synchronized (installLock) {
            if (installed) {
                return;
            }
            // 先注入宿主 ClassLoader，否则下面读 BuildVars 读不到版本（会打 "version unknown"）
            Version.attach(classLoader);
            logVersion();

            Hooks hooks = new Hooks(this, classLoader, Features.defaults());

            // 安装阶段内禁止一切宿主静态访问（详见 Hooks#installPhase 的注释）
            hooks.enterInstallPhase();
            try {
                // 0) 拿到宿主 Context，供开关存储使用（不依赖 hidden API）
                installContextHook(hooks);

                // 0.5) 导出日志用得到的 onActivityResult 钩子（SAF 选目录后写文件）
                try {
                    LogExport.install(hooks);
                } catch (Throwable t) {
                    log(Log.WARN, TAG, "log export install failed: " + t);
                }
                // 0.6) 首次进入 Telegram 时的免责声明门禁（手动输入确认语后才允许继续）
                try {
                    int n = DisclaimerGate.install(hooks);
                    mirror(Log.INFO, TAG, "disclaimer gate installed (" + n + " anchors)");
                } catch (Throwable t) {
                    mirror(Log.WARN, TAG, "disclaimer gate unavailable: " + t);
                }
                // 1) 设置入口（Telegram 设置列表里的一行 + 开关面板）
                try {
                    int n = SettingsEntry.install(hooks, getModuleApplicationInfo());
                    mirror(Log.INFO, TAG, "settings entry installed (" + n + " anchors)");
                } catch (Throwable t) {
                    mirror(Log.WARN, TAG, "settings entry unavailable: " + t);
                }

                // 2) 逐个功能安装
                int ok = 0;
                int skipped = 0;
                int total = 0;
                for (Feature feature : Features.all()) {
                    total++;
                    if (!feature.versionOk()) {
                        skipped++;
                        mirror(Log.INFO, TAG, "skip " + feature.id + " (needs Telegram "
                                + Version.format(feature.minVersion) + "+)");
                        continue;
                    }
                    try {
                        int anchors = feature.install(hooks);
                        if (anchors > 0) {
                            ok++;
                            mirror(Log.INFO, TAG, "  + " + feature.id + " (" + anchors + " anchors)");
                        } else {
                            mirror(Log.WARN, TAG, "  ! " + feature.id + " installed 0 anchors");
                        }
                    } catch (Throwable t) {
                        mirror(Log.ERROR, TAG, "  ! " + feature.id + " failed: " + t);
                    }
                }

                mirror(Log.INFO, TAG, "features installed " + ok + "/" + total
                        + (skipped > 0 ? " (skipped " + skipped + " by version)" : ""));

                // 一个都没装上通常是 ClassLoader 还不完整：留待 onPackageReady 重试
                installed = ok > 0;
            } finally {
                hooks.leaveInstallPhase();
                for (String warning : Hooks.drainInstallWarnings()) {
                    mirror(Log.WARN, TAG, warning);
                }
            }
        }
    }

    /**
     * 钩 {@code Application#onCreate} 拿宿主 Context，交给 {@link com.tele.fuck.core.Prefs}。
     * 这样开关存储不需要依赖 hidden API（ActivityThread.currentApplication）。
     */
    private void installContextHook(Hooks hooks) {
        try {
            java.lang.reflect.Method onCreate = hooks.method("android.app.Application", "onCreate");
            hooks.hook(onCreate, "tf.prefs.context", chain -> {
                Object app = chain.getThisObject();
                if (app instanceof android.content.Context) {
                    Prefs.attach((android.content.Context) app);
                }
                return chain.proceed();
            });
            mirror(Log.INFO, TAG, "prefs context hook installed");
        } catch (Throwable t) {
            mirror(Log.WARN, TAG, "prefs context hook unavailable: " + t);
        }
    }

    /** 同时写框架日志与模块自己的日志缓冲（真机上框架日志常被裁掉）。 */
    private void mirror(int priority, String tag, String msg) {
        log(priority, tag, msg);
        Logs.emit(priority, tag, msg, null);
    }

    private void mirror(int priority, String tag, String msg, Throwable t) {
        log(priority, tag, msg, t);
        Logs.emit(priority, tag, msg, t);
    }
    private void logVersion() {
        String version = Version.hostString();
        if (version == null) {
            mirror(Log.INFO, TAG, "Telegram version unknown; module expects "
                    + Version.format(Version.MIN_SUPPORTED) + "+");
        } else if (!Version.supported()) {
            mirror(Log.WARN, TAG, "Telegram " + version + " is outside supported range (needs "
                    + Version.format(Version.MIN_SUPPORTED) + "+); hooks will still be attempted");
        } else {
            mirror(Log.INFO, TAG, "Telegram " + version + " (module supports "
                    + Version.format(Version.MIN_SUPPORTED) + "+)");
        }
    }

    private static boolean isTargetPackage(String packageName) {
        if (packageName == null) {
            return false;
        }
        // 只支持三个客户端、两个包名：主版 / 华为版（同为 org.telegram.messenger）、web 版
        return packageName.equals("org.telegram.messenger")
                || packageName.equals("org.telegram.messenger.web");
    }
}
