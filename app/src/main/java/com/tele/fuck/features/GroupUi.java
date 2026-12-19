package com.tele.fuck.features;

import com.tele.fuck.core.Feature;
import com.tele.fuck.features.impl.ui.ExactNumbers;
import com.tele.fuck.features.impl.ui.HideAudioVideoButton;
import com.tele.fuck.features.impl.ui.HideInstantCamera;
import com.tele.fuck.features.impl.ui.HighlightAdmin;
import com.tele.fuck.features.impl.ui.NoActionVibration;
import com.tele.fuck.features.impl.ui.NoSwipeReplyVibration;
import com.tele.fuck.features.impl.ui.RemoveShowUnreadOption;
import com.tele.fuck.features.impl.ui.ShowDownloadsButton;
import com.tele.fuck.features.impl.ui.ShowMessageId;

/** 分组「界面」。 */
public final class GroupUi {

    private GroupUi() {
    }

    public static Feature[] create() {
        return new Feature[]{
                new HighlightAdmin(),
                new ShowMessageId(),
                new ShowDownloadsButton(),
                new ExactNumbers(),
                new NoSwipeReplyVibration(),
                new NoActionVibration(),
                new HideInstantCamera(),
                new HideAudioVideoButton(),
                new RemoveShowUnreadOption(),
        };
    }
}
