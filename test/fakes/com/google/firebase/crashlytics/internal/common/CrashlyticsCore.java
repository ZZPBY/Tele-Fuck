package com.google.firebase.crashlytics.internal.common;

/**
 * JVM test fake for the Crashlytics internal exception path.
 */
public class CrashlyticsCore {

    public static int logExceptionCalls;

    public void logException(Throwable throwable) {
        logExceptionCalls++;
    }
}
