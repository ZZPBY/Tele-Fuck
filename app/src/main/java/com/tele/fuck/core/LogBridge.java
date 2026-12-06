package com.tele.fuck.core;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * 把宿主进程里的日志送到模块 App（{@code com.tele.fuck}）。
 *
 * <p>跨进程通道用模块 App 的 {@code ContentProvider}
 * （authority {@code com.tele.fuck.logs}，见 {@code LogProvider}）：
 * 宿主进程只需要 {@code ContentResolver#insert}，不需要读宿主存储、不需要额外权限。</p>
 *
 * <p>线程模型：{@link #attach} 起一个 daemon 线程，每 1.5 秒把 {@link Logs#drainForUpload()}
 * 的新行推一次；{@link Logs#flush()} 结束时也会调 {@link #flushNow()}，保证「导出日志」那一刻
 * 内存里的行也已经在 App 侧。</p>
 *
 * <p>降级：连续失败 {@value #MAX_FAILURES} 次（例如 ROM 禁止跨应用 provider、
 * 或模块 App 未安装）就永久停用并在模块日志里记一条，不影响 Telegram 本身。</p>
 */
public final class LogBridge {

    private static final String TAG = "Tele-Fuck";
    private static final String AUTHORITY = "com.tele.fuck.logs";
    private static final Uri ENDPOINT = Uri.parse("content://" + AUTHORITY + "/logs");
    private static final long INTERVAL_MS = 1500L;
    private static final int MAX_FAILURES = 5;
    private static final int MAX_BUFFER = 5000;
    private static final String KEY_SESSION = "key";
    private static final String KEY_LINES = "lines";

    /** 待上传的行（插入失败时保留，下次重试）。 */
    private static final List<String> BUFFER = new ArrayList<>();
    /** 唤醒上传线程用。 */
    private static final Object WAKE = new Object();

    private static volatile Context appContext;
    private static volatile boolean attached;
    private static volatile boolean disabled;
    private static volatile boolean flushing;
    private static volatile int failures;
    private static volatile String lastError;

    private LogBridge() {
    }

    /** 注入宿主 Context 并启动上传线程；幂等，重复调用无副作用。 */
    public static synchronized void attach(Context context) {
        if (attached || context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        appContext = app != null ? app : context;
        attached = true;
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "tele-fuck-log-bridge");
        worker.setDaemon(true);
        try {
            worker.start();
            Log.println(Log.INFO, TAG, "log bridge started");
        } catch (Throwable t) {
            disabled = true;
            note("log bridge disabled: " + t);
        }
    }

    /** 立即尝试同步一次；主线程上只唤醒后台线程，绝不在这里做跨进程 IO。 */
    public static void flushNow() {
        if (!attached || disabled) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            wake();
            return;
        }
        pushPending();
    }

    /** 唤醒后台线程。 */
    public static void wake() {
        synchronized (WAKE) {
            WAKE.notifyAll();
        }
    }

    /** 是否还可用的（给 UI 提示用）。 */
    public static boolean isAvailable() {
        return attached && !disabled;
    }

    private static void loop() {
        while (!disabled) {
            synchronized (WAKE) {
                try {
                    WAKE.wait(INTERVAL_MS);
                } catch (InterruptedException ignored) {
                    // 被中断就继续跑，退出条件只看 disabled
                }
            }
            pushPending();
        }
    }

    private static void pushPending() {
        if (!attached || disabled || flushing) {
            return;
        }
        flushing = true;
        try {
            List<String> fresh = Logs.drainForUpload();
            if (!fresh.isEmpty()) {
                synchronized (BUFFER) {
                    BUFFER.addAll(fresh);
                    if (BUFFER.size() > MAX_BUFFER) {
                        BUFFER.subList(0, BUFFER.size() - MAX_BUFFER).clear();
                    }
                }
            }
            String payload;
            synchronized (BUFFER) {
                if (BUFFER.isEmpty()) {
                    return;
                }
                payload = join(BUFFER);
            }
            if (insert(payload)) {
                synchronized (BUFFER) {
                    BUFFER.clear();
                }
                failures = 0;
            } else {
                failures++;
                if (failures >= MAX_FAILURES) {
                    disabled = true;
                    note("log bridge disabled: provider insert failed " + failures
                            + " times" + (lastError == null ? "" : " · " + lastError));
                }
            }
        } catch (Throwable t) {
            lastError = String.valueOf(t);
        } finally {
            flushing = false;
        }
    }

    private static boolean insert(String lines) {
        Context context = appContext;
        if (context == null) {
            lastError = "no context";
            return false;
        }
        try {
            ContentResolver resolver = context.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(KEY_SESSION, Logs.sessionKey());
            values.put(KEY_LINES, lines);
            Uri result = resolver.insert(ENDPOINT, values);
            return result != null;
        } catch (Throwable t) {
            lastError = t.toString();
            return false;
        }
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder(lines.size() * 96);
        for (String line : lines) {
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    /** 记一条到模块日志（同时写 logcat），自身出错时不能再抛。 */
    private static void note(String message) {
        try {
            Log.w(TAG, message);
        } catch (Throwable ignored) {
            // logcat 不可用就只走模块日志
        }
        try {
            Logs.emit(Log.WARN, TAG, message, null);
        } catch (Throwable ignored) {
            // 模块日志也不可用时放弃
        }
    }
}
