package com.tele.fuck;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 接收宿主进程（Telegram）通过<b>显式广播</b>推来的日志。
 *
 * <p>为什么不用 ContentProvider：Android 11+ 的包可见性（package visibility）会按调用方
 * manifest 里的 {@code <queries>} 过滤 content provider。Telegram 不可能声明指向本模块的
 * queries，所以宿主里的 {@code ContentResolver.insert} 会一直报
 * {@code IllegalArgumentException: Unknown URL content://com.tele.fuck.logs/logs}。
 * 显式广播（{@code setClassName} 指定组件）不受包可见性过滤，所以作为 Android 11+ 的通道。</p>
 *
 * <p>只接受 {@value #ACTION_LOG} 且带 {@code lines} 的显式广播；写入与
 * {@link LogProvider#insert} 共用 {@link LogProvider#write}，所以两种通道落到同一份
 * {@code files/logs/<session>.log}，模块 App 的「日志导出」读的就是它。</p>
 */
public final class LogReceiver extends BroadcastReceiver {

    /** 与 {@code core.LogBridge} 里的常量保持一致。 */
    public static final String ACTION_LOG = "com.tele.fuck.action.LOG";
    public static final String EXTRA_KEY = "key";
    public static final String EXTRA_LINES = "lines";

    private static final String TAG = "Tele-Fuck";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (action != null && !ACTION_LOG.equals(action)) {
            return;
        }
        String lines = intent.getStringExtra(EXTRA_LINES);
        if (lines == null || lines.isEmpty()) {
            return;
        }
        String key = intent.getStringExtra(EXTRA_KEY);
        // 直接同步写：一包最多 24KB，远低于 onReceive 的 10 秒上限；
        // 用 goAsync 反而可能让连续几包写盘乱序。
        if (!LogProvider.write(context, key, lines)) {
            Log.w(TAG, "log receiver: append failed");
        }
    }
}
