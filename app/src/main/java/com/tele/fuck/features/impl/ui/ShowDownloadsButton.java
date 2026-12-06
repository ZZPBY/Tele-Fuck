package com.tele.fuck.features.impl.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 始终显示下载按钮：让会话列表右上角的「下载」菜单项常显。
 *
 * <p>锚点（Telegram 13.4.4）：{@code DialogsActivity#checkUi_itemDownloadsVisibility()} 14063
 * （before 语义）。官方只在这个方法里读 {@code downloadsItemVisible} 决定 factor0；
 * 而 {@code updateProxyButton()}（10413）每次重算后都会立刻调它，所以在它执行前把
 * {@code downloadsItemVisible} 写成 true 就能持续压住。注意这个方法也会被
 * {@code onFactorChanged}（13797-13818）在动画期间逐帧调用，所以这里不做每帧
 * 反射扫描：Method 只解析一次，图标只在「下载状态 / 菜单项实例」变化时才动。</p>
 *
 * <p>图标处理与参考实现一致：没有正在下载的文件时把进度圈从菜单项上摘掉、换成
 * {@code msg_download} 图标；有下载时保留进度圈。全部反射失败都静默跳过，
 * 至少「常显」仍成立。</p>
 */
public final class ShowDownloadsButton extends Feature {

    private static final String ID = "forceShowDownloadsButton";

    private static final String DIALOGS = "org.telegram.ui.DialogsActivity";
    private static final String MENU_ITEM = "org.telegram.ui.ActionBar.ActionBarMenuItem";
    private static final String MESSAGE = "org.telegram.messenger.MessageObject";
    private static final String FILE_LOADER = "org.telegram.messenger.FileLoader";

    /** 每个窗口上一次的图标状态：[downloading ? 1 : 0, identityHashCode(downloadsItem)]。 */
    private final Map<Object, int[]> iconState =
            Collections.synchronizedMap(new WeakHashMap<Object, int[]>());

    /** ActionBarMenuItem#setIcon(Drawable)，精确签名，避免和 setIcon(int) 重载混淆。 */
    private Method setIcon;
    private Method getDownloadController;
    private Method getFileLoader;
    private Method isLoadingFile;
    private Method getFileName;

    public ShowDownloadsButton() {
        super(ID, "始终显示下载按钮",
                "会话列表右上角的下载按钮不再因为「没有下载任务」而隐藏",
                true, GROUP_UI);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        try {
            setIcon = hooks.method(MENU_ITEM, "setIcon", Drawable.class);
        } catch (Throwable ignored) {
            setIcon = null;
        }
        try {
            getDownloadController = hooks.anyMethod(DIALOGS, "getDownloadController", 0);
            getFileLoader = hooks.anyMethod(DIALOGS, "getFileLoader", 0);
        } catch (Throwable ignored) {
            getDownloadController = null;
            getFileLoader = null;
        }
        try {
            isLoadingFile = hooks.anyMethod(FILE_LOADER, "isLoadingFile", 1);
        } catch (Throwable ignored) {
            isLoadingFile = null;
        }
        try {
            getFileName = hooks.anyMethod(MESSAGE, "getFileName", 0);
        } catch (Throwable ignored) {
            getFileName = null;
        }

        int count = 0;
        try {
            Method visibility = hooks.method(DIALOGS, "checkUi_itemDownloadsVisibility");
            hooks.hook(visibility, "tf." + ID, chain -> {
                if (hooks.on(ID)) {
                    try {
                        force(hooks, chain.getThisObject());
                    } catch (Throwable ignored) {
                        // 字段缺失：至少不影响原方法
                    }
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }
        return count;
    }

    private void force(Hooks hooks, Object activity) {
        if (activity == null || hooks.get(activity, "proxyDrawable") == null) {
            return;
        }
        Object done = hooks.get(activity, "doneItem");
        if (done instanceof View && ((View) done).getVisibility() == View.VISIBLE) {
            // 多选（Done 按钮可见）时和官方一样让位
            return;
        }
        // factor0 的来源：必须在原方法读取之前写 true
        hooks.setBool(activity, "downloadsItemVisible", true);

        Object itemObject = hooks.get(activity, "downloadsItem");
        if (!(itemObject instanceof ViewGroup)) {
            return;
        }
        ViewGroup item = (ViewGroup) itemObject;
        boolean downloading = isDownloading(hooks, activity);
        int state = (downloading ? 1 : 0);
        int itemHash = System.identityHashCode(item);
        int[] previous = iconState.get(activity);
        if (previous != null && previous[0] == state && previous[1] == itemHash) {
            return;
        }
        iconState.put(activity, new int[]{state, itemHash});

        Object progressObject = hooks.get(activity, "downloadProgressIcon");
        View progress = progressObject instanceof View ? (View) progressObject : null;
        if (downloading) {
            if (progress != null && progress.getParent() == null) {
                try {
                    item.addView(progress);
                } catch (Throwable ignored) {
                    // 加回去失败只影响进度圈
                }
            }
            applyIcon(item, null);
        } else {
            if (progress != null && progress.getParent() == item) {
                try {
                    item.removeView(progress);
                } catch (Throwable ignored) {
                    // 摘除失败只影响进度圈
                }
            }
            Drawable icon = downloadIcon(item);
            if (icon != null) {
                applyIcon(item, icon);
            }
        }
    }

    /** 是否有正在下载的文件：getDownloadController().downloadingFiles + FileLoader.isLoadingFile。 */
    private boolean isDownloading(Hooks hooks, Object activity) {
        if (getDownloadController == null || getFileLoader == null
                || isLoadingFile == null || getFileName == null) {
            return false;
        }
        try {
            Object controller = invoke(getDownloadController, activity);
            Object files = hooks.get(controller, "downloadingFiles");
            Object loader = invoke(getFileLoader, activity);
            if (files instanceof List && loader != null) {
                for (Object file : (List<?>) files) {
                    Object name = invoke(getFileName, file);
                    if (name != null && Boolean.TRUE.equals(invoke(isLoadingFile, loader, name))) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 判断失败按「没有下载」处理
        }
        return false;
    }

    private void applyIcon(ViewGroup item, Drawable drawable) {
        if (setIcon == null) {
            return;
        }
        try {
            setIcon.invoke(item, drawable);
        } catch (Throwable ignored) {
            // 图标设置失败不影响常显
        }
    }

    private Drawable downloadIcon(View view) {
        try {
            Context context = view.getContext();
            int resId = context.getResources().getIdentifier(
                    "msg_download", "drawable", context.getPackageName());
            if (resId == 0) {
                return null;
            }
            return context.getResources().getDrawable(resId);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object invoke(Method method, Object target, Object... args) {
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(target, args);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
