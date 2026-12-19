package org.telegram.messenger;

/**
 * 13.4.6 关键方法的假实现：
 * {@code ConnectionsManager} 初始化时用它计算 initConnection.params.data 的证书指纹。
 */
public final class AndroidUtilities {

    public static int statusBarHeight = 24;
    public static int appCenterLogCalls;

    public static String getCertificateSHA256Fingerprint() {
        return "REAL-APP-CERT-FINGERPRINT";
    }

    public static void appCenterLog(Throwable e) {
        appCenterLogCalls++;
    }
}
