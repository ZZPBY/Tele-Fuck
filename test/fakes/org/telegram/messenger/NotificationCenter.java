package org.telegram.messenger;

/** 假 NotificationCenter：只提供模块用到的通知 id 常量。 */
public class NotificationCenter {

    public static int chatInfoCantLoad = 1234;

    static {
        ClassInitProbe.hit("NotificationCenter");
    }
}
