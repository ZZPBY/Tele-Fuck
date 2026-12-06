package com.tele.fuck.features.impl.unlock;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 禁用动态保存限制（对应参考实现的 disableStoriesSaveRestriction / C1824）。
 *
 * <p>锚点：{@code org.telegram.ui.Stories.PeerStoriesView#updatePosition(boolean)}
 * （private，Telegram 13.4.4 在 :4953），after 语义：</p>
 * <pre>
 *   unsupported = false;
 *   allowShare  = true;
 * </pre>
 *
 * <p>用户点「⋯」时菜单是现建的（:2072 的 SaveToGallery 要求
 * {@code !unsupported && allowShare && isPremium}），所以 after 改字段能让保存项重新出现；
 * 但已经渲染好的「不支持」容器/分享按钮不会被这次改写回滚——这是原参考实现就有的 after 时机限制。
 * 依赖「本地会员」把 {@code UserConfig#isPremium()} 置 true。</p>
 */
public final class StoriesSaveRestriction extends Feature {

    private static final String ID = "disableStoriesSaveRestriction";

    public StoriesSaveRestriction() {
        super(ID, "禁用动态保存限制",
                "允许保存/分享公开动态的媒体（需同时开启本地会员；只放开客户端限制）",
                true, GROUP_UNLOCK);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method method = hooks.method("org.telegram.ui.Stories.PeerStoriesView",
                    "updatePosition", boolean.class);
            hooks.hook(method, "tf." + ID, chain -> {
                Object result = chain.proceed();
                if (hooks.on(ID)) {
                    Object self = chain.getThisObject();
                    hooks.setBool(self, "unsupported", false);
                    hooks.setBool(self, "allowShare", true);
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：功能在宿主上不生效，模块照常工作
        }
        return count;
    }
}
