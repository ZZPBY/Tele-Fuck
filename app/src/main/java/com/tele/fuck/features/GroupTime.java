package com.tele.fuck.features;

import com.tele.fuck.core.Feature;
import com.tele.fuck.features.impl.time.FloatingDateWithTime;
import com.tele.fuck.features.impl.time.FullBio;
import com.tele.fuck.features.impl.time.ProfileId;
import com.tele.fuck.features.impl.time.SecondsBan;
import com.tele.fuck.features.impl.time.SecondsInChat;
import com.tele.fuck.features.impl.time.SecondsJoined;
import com.tele.fuck.features.impl.time.SecondsOnline;
import com.tele.fuck.features.impl.time.ShowTimeHint;
import com.tele.fuck.features.impl.time.UsernameNotPhone;

/** 分组「时间与资料」。 */
public final class GroupTime {

    private GroupTime() {
    }

    public static Feature[] create() {
        return new Feature[]{
                new SecondsJoined(),
                new SecondsInChat(),
                new FloatingDateWithTime(),
                new ShowTimeHint(),
                new SecondsBan(),
                new SecondsOnline(),
                new ProfileId(),
                new FullBio(),
                new UsernameNotPhone(),
        };
    }
}
