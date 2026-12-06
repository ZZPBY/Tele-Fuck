package org.telegram.ui.Components;

import org.telegram.messenger.ClassInitProbe;

/** 假 StickersAlert：只提供模块用到的静态开关。 */
public class StickersAlert {

    public static boolean DISABLE_STICKER_EDITOR = false;

    static {
        ClassInitProbe.hit("StickersAlert");
    }
}
