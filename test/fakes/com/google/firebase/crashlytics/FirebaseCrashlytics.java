package com.google.firebase.crashlytics;

/**
 * JVM test fake of the Crashlytics facade (optional anchor in DisableTelegramUploadLogs).
 */
public class FirebaseCrashlytics {

    private static final FirebaseCrashlytics INSTANCE = new FirebaseCrashlytics();

    public static int recordExceptionCalls;
    public static int logCalls;
    public static boolean collectionEnabled = true;

    public static FirebaseCrashlytics getInstance() {
        return INSTANCE;
    }

    public void setCrashlyticsCollectionEnabled(boolean enabled) {
        collectionEnabled = enabled;
    }

    public void recordException(Throwable throwable) {
        recordExceptionCalls++;
    }

    public void log(String message) {
        logCalls++;
    }
}
