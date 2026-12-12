package com.tele.fuck.features;

import com.tele.fuck.core.Feature;
import com.tele.fuck.features.impl.LocalPremium;
import com.tele.fuck.features.impl.qr.QrLogin;
import com.tele.fuck.features.impl.qr.QrScanLocalFile;
import com.tele.fuck.features.impl.unlock.CopySaveRestriction;
import com.tele.fuck.features.impl.unlock.HideNewsTab;
import com.tele.fuck.features.impl.unlock.LargerImages;
import com.tele.fuck.features.impl.unlock.OpenDialogRestriction;
import com.tele.fuck.features.impl.unlock.SecretMediaDeleteTime;
import com.tele.fuck.features.impl.unlock.SecretMediaTimerButton;
import com.tele.fuck.features.impl.unlock.SecurityWindows;
import com.tele.fuck.features.impl.unlock.StoriesSaveRestriction;

/**
 * 分组「解锁与媒体」。
 *
 * <p>只在这里登记功能；每个功能自己的实现在 {@code features.impl} 下。</p>
 */
public final class GroupUnlock {

    private GroupUnlock() {
    }

    public static Feature[] create() {
        return new Feature[]{
                new LocalPremium(),
                new HideNewsTab(),
                new SecurityWindows(),
                new StoriesSaveRestriction(),
                new OpenDialogRestriction(),
                new CopySaveRestriction(),
                new LargerImages(),
                new SecretMediaTimerButton(),
                new SecretMediaDeleteTime(),
                // 二维码两项：默认开启、不在设置页显示（hidden），仍然安装
                new QrLogin(),
                new QrScanLocalFile(),
        };
    }
}
