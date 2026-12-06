package org.telegram.messenger;

/** 假 MediaDataController：只提供模块用到的类型常量。 */
public class MediaDataController {

    public static final int TYPE_PREMIUM_STICKERS = 7;

    static {
        ClassInitProbe.hit("MediaDataController");
    }
}
