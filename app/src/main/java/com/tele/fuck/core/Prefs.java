package com.tele.fuck.core;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 模块设置存储。
 *
 * <p>全部开关存在 Telegram 自己的 {@code SharedPreferences} 里（文件名 {@value #NAME}）。
 * 设置界面与 Hook 都跑在 Telegram 进程内，所以是同一个进程内的读写，不需要跨进程通道。</p>
 *
 * <p>上下文来源按优先级：{@link #attach(Context)}（由 {@code Application#onCreate} 的钩子
 * 与设置面板主动注入）→ hidden API {@code ActivityThread.currentApplication()} 兜底。
 * 不依赖 hidden API 也能正常工作。</p>
 *
 * <p>读值带一层内存缓存：部分功能（例如逐帧绘制的钩子）会在很热的路径上查开关，
 * 不能每次都走 SharedPreferences 的锁。切换开关时由 {@link #setBoolean} 同步更新缓存。</p>
 */
public final class Prefs {

    /** Telegram 数据目录下的偏好文件名。 */
    public static final String NAME = "telefuck";

    private static final Map<String, Boolean> CACHE = new ConcurrentHashMap<>();
    private static volatile SharedPreferences sp;
    private static volatile Context appContext;

    private Prefs() {
    }

    /** 注入宿主 Context（Application 或 Activity），并刷新 SharedPreferences。 */
    public static void attach(Context context) {
        if (context == null) {
            return;
        }
        try {
            Context app = context.getApplicationContext();
            if (app == null) {
                app = context;
            }
            appContext = app;
            synchronized (Prefs.class) {
                sp = app.getSharedPreferences(NAME, Context.MODE_PRIVATE);
                // 之前可能是按默认值读的，重新从磁盘加载一次
                CACHE.clear();
            }
            // 日志跨进程送到模块 App（幂等；失败会在 LogBridge 里降级）
            try {
                LogBridge.attach(app);
            } catch (Throwable ignored) {
                // 跨进程通道不可用不影响 Telegram 本身
            }
        } catch (Throwable ignored) {
            // 注入失败就保持现状，读开关仍会回落到默认值
        }
    }

    /** 宿主进程的 Application（或等价 Context）；拿不到返回 null。 */
    public static Context appContext() {
        Context local = appContext;
        if (local != null) {
            return local;
        }
        return currentApplication();
    }

    /**
     * 取 Telegram 进程的 {@link SharedPreferences}。
     * 拿不到（早期初始化、宿主尚未就绪）时返回 null，调用方按默认值处理。
     */
    public static SharedPreferences get() {
        SharedPreferences local = sp;
        if (local != null) {
            return local;
        }
        synchronized (Prefs.class) {
            if (sp != null) {
                return sp;
            }
            Context context = appContext();
            if (context != null) {
                try {
                    sp = context.getSharedPreferences(NAME, Context.MODE_PRIVATE);
                } catch (Throwable ignored) {
                    // 保持 null，下次再试
                }
            }
            return sp;
        }
    }

    /**
     * 通过 hidden API 拿当前 Application，作为 {@link #attach} 的兜底。
     * LSPosed 环境一般可用；某些 ROM 限制 hidden API 时只会返回 null。
     */
    public static Context currentApplication() {
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Object app = activityThread.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) {
                return (Context) app;
            }
        } catch (Throwable ignored) {
            // 落到下面
        }
        return null;
    }

    /** 读一个开关；首次读会走 SharedPreferences，之后走缓存。 */
    public static boolean on(String id, boolean def) {
        Boolean cached = CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        boolean value = def;
        try {
            SharedPreferences local = get();
            if (local != null) {
                value = local.getBoolean(id, def);
            }
        } catch (Throwable ignored) {
            // 读失败按默认值
        }
        CACHE.put(id, value);
        return value;
    }

    /** 写开关并同步缓存。 */
    public static void setBoolean(String id, boolean value) {
        CACHE.put(id, value);
        try {
            SharedPreferences local = get();
            if (local != null) {
                local.edit().putBoolean(id, value).apply();
            }
        } catch (Throwable ignored) {
            // 写失败时内存里仍然生效
        }
    }

    public static int getInt(String id, int def) {
        try {
            SharedPreferences local = get();
            if (local != null) {
                return local.getInt(id, def);
            }
        } catch (Throwable ignored) {
            // 读失败按默认值
        }
        return def;
    }

    public static void setInt(String id, int value) {
        try {
            SharedPreferences local = get();
            if (local != null) {
                local.edit().putInt(id, value).apply();
            }
        } catch (Throwable ignored) {
            // 写失败忽略
        }
    }

    public static String getString(String id, String def) {
        try {
            SharedPreferences local = get();
            if (local != null) {
                return local.getString(id, def);
            }
        } catch (Throwable ignored) {
            // 读失败按默认值
        }
        return def;
    }

    /** 写字符串；{@code null} 等价于删除这个键。 */
    public static void setString(String id, String value) {
        try {
            SharedPreferences local = get();
            if (local != null) {
                if (value == null) {
                    local.edit().remove(id).apply();
                } else {
                    local.edit().putString(id, value).apply();
                }
            }
        } catch (Throwable ignored) {
            // 写失败忽略
        }
    }

    /** 丢掉缓存，下次读回落到 SharedPreferences（设置界面全量刷新时用）。 */
    public static void invalidate() {
        CACHE.clear();
    }
}
