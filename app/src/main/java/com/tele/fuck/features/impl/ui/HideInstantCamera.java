package com.tele.fuck.features.impl.ui;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Constructor;
import java.util.List;

/**
 * 禁用即时相机：附件面板里不再创建「即时相机」格子。
 *
 * <p>锚点（Telegram 13.4.4）：{@code ChatAttachAlertPhotoLayout} 唯一构造器 760
 * {@code (ChatAttachAlert, Context, boolean forceDarkTheme, boolean needCamera,
 * Theme.ResourcesProvider)}。构造前把第 4 个参数 {@code needCamera} 换成 false，
 * 相机格不再生成；不影响相册选择与拍照权限。</p>
 *
 * <p>不写死参数类型：遍历全部构造器，只认 5 参、且第 3/4 位都是 boolean 的那个，
 * 这样跨版本也只在签名对上时才动手；找不到就返回 0（安静跳过）。</p>
 */
public final class HideInstantCamera extends Feature {

    private static final String ID = "hideInstantCamera";

    private static final String PHOTO_LAYOUT = "org.telegram.ui.Components.ChatAttachAlertPhotoLayout";

    public HideInstantCamera() {
        super(ID, "禁用即时相机",
                "附件面板里不再出现「即时相机」入口",
                true, GROUP_UI);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            List<Constructor<?>> constructors = hooks.ctors(PHOTO_LAYOUT);
            for (final Constructor<?> constructor : constructors) {
                Class<?>[] params = constructor.getParameterTypes();
                if (params.length != 5
                        || params[2] != boolean.class
                        || params[3] != boolean.class) {
                    continue;
                }
                try {
                    hooks.hook(constructor, "tf." + ID + "/" + params.length, chain -> {
                        if (!hooks.on(ID)) {
                            return chain.proceed();
                        }
                        Object[] args = chain.getArgs().toArray();
                        if (args.length == 5 && Boolean.TRUE.equals(args[3])) {
                            args[3] = Boolean.FALSE;
                            return chain.proceed(args);
                        }
                        return chain.proceed();
                    });
                    count++;
                } catch (Throwable ignored) {
                    // 单个构造器装不上不影响其它重载
                }
            }
        } catch (Throwable ignored) {
            // 类缺失：本功能在宿主上不生效，模块照常工作
        }
        return count;
    }
}
