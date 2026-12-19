package org.telegram.messenger;

import android.app.Activity;

/**
 * JVM test fake: crash-log upload entry points used by {@code DisableTelegramUploadLogs}.
 */
public class ApplicationLoader {

    public static int appCenterLogCalls;
    public static int startAppCenterCalls;

    public static void appCenterLog(Throwable e) {
        appCenterLogCalls++;
    }

    public static void startAppCenter(Activity context) {
        startAppCenterCalls++;
    }
}
