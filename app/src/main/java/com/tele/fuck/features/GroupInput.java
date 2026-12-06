package com.tele.fuck.features;

import com.tele.fuck.core.Feature;
import com.tele.fuck.features.impl.input.ConfirmBotCommand;
import com.tele.fuck.features.impl.input.ConfirmJoinChat;
import com.tele.fuck.features.impl.input.ConfirmScrollDown;
import com.tele.fuck.features.impl.input.ConfirmSendGif;
import com.tele.fuck.features.impl.input.ConfirmSendMessage;
import com.tele.fuck.features.impl.input.ConfirmSendVoice;
import com.tele.fuck.features.impl.input.LinkPreviewOff;
import com.tele.fuck.features.impl.input.SilentSendDefault;
import com.tele.fuck.features.impl.input.SilentSendToggle;

/**
 * 分组「发送确认与发送行为」（{@link Feature#GROUP_INPUT}）。
 *
 * <p>9 个功能都在 {@code features/impl/input/} 下，每条锚点各自 try/catch，装不上只影响自己。
 * 七个确认类功能共用同包的 {@code Confirm} 工具（宿主 AlertDialog.Builder + ORIGIN 重放）。</p>
 */
public final class GroupInput {

    private GroupInput() {
    }

    public static Feature[] create() {
        return new Feature[]{
                new ConfirmJoinChat(),
                new ConfirmScrollDown(),
                new ConfirmSendGif(),
                new LinkPreviewOff(),
                new ConfirmSendMessage(),
                new ConfirmBotCommand(),
                new ConfirmSendVoice(),
                new SilentSendToggle(),
                new SilentSendDefault(),
        };
    }
}
