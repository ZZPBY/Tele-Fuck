package com.tele.fuck.features.impl.unlock;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 发送更大的图片（参考实现是 alwaysSentHighQuality / C1895，但「更大」没有现成功能键）。
 *
 * <p>Telegram 官方高质量档就是 <b>2560px + JPEG 99</b>（{@code AndroidUtilities#getPhotoSize(true)}
 * 写死 2560），所以现实上限就是这一档。两条锚点把它强制打开：</p>
 * <ol>
 *   <li>{@code MediaController$MediaEditState#isHighQuality()} → true（在
 *       {@code PhotoEntry} 上取方法，跨继承链）：这样 {@code ChatActivity} 组装
 *       {@code SendingMediaInfo} 时才会克隆 {@code originalPhotoEntry} 并置
 *       {@code info.highQuality=true}（13.4.4 :13326/:13348）；</li>
 *   <li>{@code SendMessagesHelper#generatePhotoSizes(TL_photo,String,Uri,boolean)}
 *       —— 真正压图时把 highQuality 参数改成 true（兜底，其它拼装路径也覆盖）。</li>
 * </ol>
 *
 * <p>刻意<b>不</b> Hook {@code AndroidUtilities#getPhotoSize(boolean)}：13.4.4 里
 * highQuality=true 本来就返回 2560，把 false 分支也改成 2560 只会让 135 处缩略图/浏览
 * 加载按 2560 选图，增加流量和内存，对发送端没有增益。</p>
 *
 * <p>限制：服务器端会重编码 {@code TL_photo}，&gt;2560 没有官方档位、不可控；要原图请用
 * 「以文件发送」，那是另一个功能。</p>
 */
public final class LargerImages extends Feature {

    private static final String ID = "sendLargerImages";

    public LargerImages() {
        super(ID, "发送更大的图片",
                "图片按官方高质量档发送（2560px / JPEG 99，非原图；原图请用「以文件发送」）",
                true, GROUP_UNLOCK);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;

        // 1) 选图/编辑阶段就认为「高质量」，发送链路才会保留并重建原图。
        try {
            Method method = hooks.anyMethod("org.telegram.messenger.MediaController$PhotoEntry",
                    "isHighQuality", 0);
            hooks.hook(method, "tf." + ID + ".isHighQuality",
                    chain -> hooks.on(ID) ? Boolean.TRUE : chain.proceed());
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：兜底锚点仍可让输出更清晰
        }

        // 2) 兜底：压图时强制 highQuality 参数为 true（2560px + JPEG 99）。
        try {
            Method method = hooks.anyMethod("org.telegram.messenger.SendMessagesHelper",
                    "generatePhotoSizes", 4);
            hooks.hook(method, "tf." + ID + ".generatePhotoSizes", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object[] args = chain.getArgs().toArray();
                if (args.length > 3) {
                    args[3] = Boolean.TRUE;
                }
                return chain.proceed(args);
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        return count;
    }
}
