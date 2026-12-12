package com.tele.fuck.core;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * 把宿主进程里的日志送到模块 App（{@code com.tele.fuck}）。
 *
 * <p><b>通道一：ContentProvider</b>（authority {@code com.tele.fuck.logs}，见 {@code LogProvider}）。
 * 宿主进程只需要 {@code ContentResolver#insert}，不需要读宿主存储、不需要额外权限。
 * 但 Android 11+ 的<b>包可见性（package visibility）</b>会按「调用方 manifest 里声明的
 * {@code <queries>}」过滤 content provider：Telegram 不可能声明指向本模块的 queries，
 * 所以真实设备上 provider 会一直抛 {@code IllegalArgumentException: Unknown URL}。</p>
 *
 * <p><b>通道二：显式广播</b>（{@code com.tele.fuck.LogReceiver}）。显式组件不受包可见性过滤，
 * 因此 provider 第一次报 {@code Unknown URL} 就永久切到广播通道，并把积压的行一次性发出。
 * 广播里用 {@code setPackage/setClassName} 指定组件，避免被当成隐式广播。</p>
 *
 * <p>线程模型：{@link #attach} 起一个 daemon 线程，按退避间隔把 {@link Logs#drainForUpload()}
 * 的新行推一次；{@link Logs#flush()} 结束时会调 {@link #flushNow()}，主动唤醒线程。
 * 失败<b>不会永久停用</b>（13.4.4-2 的教训：App 刚安装 / 进程还没起来时失败几次就永久失联），
 * 而是保留缓冲、按 1.5s → 30s 退避一直重试，送达后自动恢复。</p>
 */
public final class LogBridge {

    private static final String TAG = "Tele-Fuck";
    private static final String AUTHORITY = "com.tele.fuck.logs";
    private static final Uri ENDPOINT = Uri.parse("content://" + AUTHORITY + "/logs");

    private static final String RECEIVER_PACKAGE = "com.tele.fuck";
    private static final String RECEIVER_CLASS = "com.tele.fuck.LogReceiver";
    private static final String ACTION_LOG = "com.tele.fuck.action.LOG";
    private static final String EXTRA_KEY = "key";
    private static final String EXTRA_LINES = "lines";

    private static final long INTERVAL_MS = 1500L;
    private static final long MAX_BACKOFF_MS = 30000L;
    private static final int MAX_BUFFER = 5000;
    /** 一次推送最多带多少字符：ContentValues / Intent extras 都走 Binder，留足余量。 */
    private static final int MAX_PAYLOAD_CHARS = 128 * 1024;
    /** 广播单包上限（Binder 1MB，这里更保守，且按整行切）。 */
    private static final int MAX_CHUNK_CHARS = 24 * 1024;

    private static final int RESULT_OK = 0;
    private static final int RESULT_RETRY = 1;
    private static final int RESULT_NO_PROVIDER = 2;

    /** 待上传的行（发送失败时保留，下次重试）。 */
    private static final List<String> BUFFER = new ArrayList<>();
    /** 唤醒上传线程用。 */
    private static final Object WAKE = new Object();

    private static volatile Context appContext;
    private static volatile boolean attached;
    private static volatile boolean flushing;
    private static volatile boolean disabled;
    private static volatile boolean broadcastOnly;
    private static volatile boolean failureLogged;
    private static volatile int failures;
    private static volatile long retryMs = INTERVAL_MS;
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
                    WAKE.wait(retryMs);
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
            int count;
            synchronized (BUFFER) {
                if (BUFFER.isEmpty()) {
                    // 没有待发送内容：把退避恢复成正常节奏，下一次有日志时能尽快送出去
                    retryMs = INTERVAL_MS;
                    return;
                }
                StringBuilder sb = new StringBuilder(BUFFER.size() * 96);
                int n = 0;
                for (String line : BUFFER) {
                    if (n > 0 && sb.length() + line.length() + 1 > MAX_PAYLOAD_CHARS) {
                        break;
                    }
                    sb.append(line).append('\n');
                    n++;
                }
                payload = sb.toString();
                count = n;
            }

            int result = broadcastOnly ? deliverByBroadcast(payload) : insert(payload);
            if (result == RESULT_NO_PROVIDER) {
                // provider 被包可见性挡住：切显式广播（不受过滤），并把积压一次发完
                broadcastOnly = true;
                note("log bridge: provider unavailable (" + lastError + "); switched to broadcast");
                result = deliverByBroadcast(payload);
            }

            if (result == RESULT_OK) {
                synchronized (BUFFER) {
                    if (count >= BUFFER.size()) {
                        BUFFER.clear();
                    } else {
                        BUFFER.subList(0, count).clear();
                    }
                }
                failures = 0;
                retryMs = INTERVAL_MS;
                if (failureLogged) {
                    failureLogged = false;
                    note("log bridge: delivery recovered");
                }
            } else {
                failures++;
                retryMs = Math.min(Math.max(retryMs * 2, INTERVAL_MS), MAX_BACKOFF_MS);
                if (!failureLogged) {
                    // 只记第一条失败，避免日志通道自己刷屏
                    failureLogged = true;
                    note("log bridge: delivery failed (" + lastError + "); will retry (max "
                            + (MAX_BACKOFF_MS / 1000) + "s)");
                }
            }
        } catch (Throwable t) {
            lastError = String.valueOf(t);
        } finally {
            flushing = false;
        }
    }

    /** 通道一：模块 App 的 ContentProvider。 */
    private static int insert(String lines) {
        Context context = appContext;
        if (context == null) {
            lastError = "no context";
            return RESULT_RETRY;
        }
        try {
            ContentValues values = new ContentValues();
            values.put(EXTRA_KEY, Logs.sessionKey());
            values.put(EXTRA_LINES, lines);
            Uri result = context.getContentResolver().insert(ENDPOINT, values);
            if (result != null) {
                return RESULT_OK;
            }
            lastError = "provider returned null";
            return RESULT_RETRY;
        } catch (IllegalArgumentException e) {
            // Android 11+ 包可见性：Unknown URL content://com.tele.fuck.logs/logs
            lastError = String.valueOf(e);
            return RESULT_NO_PROVIDER;
        } catch (SecurityException e) {
            // provider 存在但调用方无权限：广播通道同样能送达
            lastError = String.valueOf(e);
            return RESULT_NO_PROVIDER;
        } catch (Throwable t) {
            lastError = String.valueOf(t);
            return RESULT_RETRY;
        }
    }

    /** 通道二：显式广播到模块 App 的 LogReceiver（不受包可见性过滤）。 */
    private static int deliverByBroadcast(String payload) {
        Context context = appContext;
        if (context == null) {
            lastError = "no context";
            return RESULT_RETRY;
        }
        try {
            String key = Logs.sessionKey();
            int start = 0;
            while (start < payload.length()) {
                int end = Math.min(payload.length(), start + MAX_CHUNK_CHARS);
                if (end < payload.length()) {
                    int newline = payload.lastIndexOf('\n', end - 1);
                    if (newline > start) {
                        end = newline + 1;
                    }
                }
                Intent intent = new Intent(ACTION_LOG);
                intent.setClassName(RECEIVER_PACKAGE, RECEIVER_CLASS);
                intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
                intent.putExtra(EXTRA_KEY, key);
                intent.putExtra(EXTRA_LINES, payload.substring(start, end));
                context.sendBroadcast(intent);
                start = end;
            }
            return RESULT_OK;
        } catch (Throwable t) {
            lastError = String.valueOf(t);
            return RESULT_RETRY;
        }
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
