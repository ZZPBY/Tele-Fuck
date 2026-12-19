package com.tele.fuck.features;

import com.tele.fuck.core.Feature;
import com.tele.fuck.features.impl.message.BlockRecall;
import com.tele.fuck.features.impl.message.ContactSharePhone;
import com.tele.fuck.features.impl.message.DeleteForBoth;
import com.tele.fuck.features.impl.message.DisableTelegramUploadLogs;
import com.tele.fuck.features.impl.message.DisableUpdateCheck;
import com.tele.fuck.features.impl.message.DoubleTapReaction;
import com.tele.fuck.features.impl.message.HideProxySponsor;
import com.tele.fuck.features.impl.message.NoJumpNextChannel;
import com.tele.fuck.features.impl.message.RecentStickersCount;

/**
 * 分组「消息与隐私」。
 *
 * <p>顺序与产品清单一致；每项实现在 {@code features.impl.message} 包下，
 * 各自只负责装自己的 Hook（开关判断在 Hook 内部）。</p>
 */
public final class GroupMessage {

    private GroupMessage() {
    }

    public static Feature[] create() {
        return new Feature[]{
                new ContactSharePhone(),
                new DisableUpdateCheck(),
                new DoubleTapReaction(),
                new DeleteForBoth(),
                new HideProxySponsor(),
                new NoJumpNextChannel(),
                new RecentStickersCount(),
                new BlockRecall(),
                // 强制开启、不在设置页显示：禁止 Telegram 自动上传崩溃/异常日志
                new DisableTelegramUploadLogs(),
        };
    }
}
