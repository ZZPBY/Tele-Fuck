package org.telegram.ui.ActionBar;

import android.graphics.Paint;

import org.telegram.messenger.ClassInitProbe;

/**
 * 假 Theme：只提供模块反射会用到的静态字段。
 *
 * <p>真实 Theme 的 {@code <clinit>} 依赖 {@code ApplicationLoader.applicationContext}，
 * 在安装阶段被触发会抛 NPE 并把类标成初始化失败。这里的静态块登记到探针，
 * 测试据此断言模块安装阶段没有碰过它。</p>
 */
public class Theme {

    public static Paint chat_adminPaint;
    public static Paint chat_timePaint;
    public static int[] keys_avatar_nameInMessage = new int[]{0, 1, 2};

    public static int key_chat_stickerNameText = 1;
    public static int key_chat_outForwardedNameText = 2;
    public static int key_chat_inForwardedNameText = 3;
    public static int key_chat_messageTextOut = 4;
    public static int key_windowBackgroundWhite = 5;
    public static int key_windowBackgroundWhiteBlackText = 6;
    public static int key_windowBackgroundWhiteGrayText2 = 7;
    public static int key_windowBackgroundWhiteBlueHeader = 8;

    static {
        ClassInitProbe.hit("Theme");
    }

    public static int getColor(int key) {
        return 0xFF000000;
    }
}
