package com.tele.fuck.features.impl.unlock;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 始终显示私密媒体按钮（对应参考实现的 alwaysShowSecretMediaTimerButton / C1652）。
 *
 * <p>锚点：{@code org.telegram.ui.PhotoViewer#onPhotoShow(...9 参)}（private，13.4.4 :14010），
 * after 语义。原生在 :14574-14586 用 {@code allowTimeItem} 决定计时按钮是否可见，并把
 * 加密对话、机器人、收藏夹、定时发送等场景排除掉；这里在 after 强制
 * {@code setTimerVisible(true, false)}。</p>
 *
 * <p>13.4.4 有两个 {@code CaptionPhotoViewer}：{@code captionEdit} 与 {@code topCaptionEdit}
 * （字幕在顶部时的实例），两个都要处理，否则「字幕在上」布局下按钮仍不显示。</p>
 *
 * <p>条件与参考实现一致：不是视频自动播放、有本地待发图片、且从私聊（含机器人/收藏夹/
 * 加密对话）打开——这些场景 {@code parentChatActivity.getCurrentUser() != null}；
 * 群组/频道里原生本来也不显示，保持不显示。</p>
 */
public final class SecretMediaTimerButton extends Feature {

    private static final String ID = "alwaysShowSecretMediaTimerButton";

    public SecretMediaTimerButton() {
        super(ID, "始终显示私密媒体按钮",
                "编辑媒体时在加密对话、收藏夹、机器人对话也显示私密媒体（自毁计时）按钮",
                true, GROUP_UNLOCK);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method method = hooks.anyMethod("org.telegram.ui.PhotoViewer", "onPhotoShow", 9);
            hooks.hook(method, "tf." + ID, chain -> {
                Object result = chain.proceed();
                if (hooks.on(ID)) {
                    forceTimerVisible(hooks, chain.getThisObject());
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：功能在宿主上不生效，模块照常工作
        }
        return count;
    }

    private void forceTimerVisible(Hooks hooks, Object viewer) {
        if (viewer == null || hooks.getBool(viewer, "playerAutoStarted")) {
            return;
        }
        if (hooks.getBool(viewer, "isDocumentsPicker")) {
            return;
        }
        if (!hasLocalImages(hooks, viewer)) {
            return;
        }
        Object parent = hooks.get(viewer, "parentChatActivity");
        if (parent == null || hooks.call(parent, "getCurrentUser") == null) {
            return;
        }
        // 编辑已发媒体时不显示（原生同样排除，避免把 TTL 改到历史消息上）。
        if (Boolean.TRUE.equals(hooks.call(parent, "isEditingMessageMedia"))) {
            return;
        }
        Object captionEdit = hooks.get(viewer, "captionEdit");
        if (captionEdit != null) {
            hooks.call(captionEdit, "setTimerVisible", Boolean.TRUE, Boolean.FALSE);
        }
        Object topCaptionEdit = hooks.get(viewer, "topCaptionEdit");
        if (topCaptionEdit != null) {
            hooks.call(topCaptionEdit, "setTimerVisible", Boolean.TRUE, Boolean.FALSE);
        }
    }

    /** 正在显示的是本地待发媒体（13.4.4 用 imagesArrLocals；旧布局仍有 ownImagesArrLocals）。 */
    private boolean hasLocalImages(Hooks hooks, Object viewer) {
        Object locals = hooks.get(viewer, "imagesArrLocals");
        if (locals instanceof List && !((List<?>) locals).isEmpty()) {
            return true;
        }
        Object own = hooks.get(viewer, "ownImagesArrLocals");
        return own instanceof List && !((List<?>) own).isEmpty();
    }
}
