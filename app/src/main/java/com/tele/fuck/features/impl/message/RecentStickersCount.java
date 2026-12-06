package com.tele.fuck.features.impl.message;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 最近贴纸数量：把「最近使用」贴纸的显示/存储上限从原生 20/30 提到 {@link #COUNT}。
 *
 * <p>锚点（Telegram 13.4.4）：</p>
 * <ul>
 *   <li>{@code MessagesController} 构造器 {@code (int)}（1601 行）——之后把
 *       {@code maxRecentStickersCount}（513 行）设为 {@link #COUNT}，先把<b>存储</b>上限撑开
 *       （1634 行从偏好读默认 30）；</li>
 *   <li>{@code MessagesController#updateConfig(TLRPC.TL_config)}（3547 行）——之后重设一次，
 *       否则 3558 行会被服务器的 {@code stickers_recent_limit} 覆盖回 30；</li>
 *   <li>{@code MediaDataController#getRecentStickers(int, boolean)}（915 行）——替换返回值：
 *       920 行原生把显示上限硬编码成 20，这里按 {@link #COUNT} 重新切片，
 *       并复刻 921-923 行「firstEmpty 时头部插 {@code TLRPC.TL_documentEmpty}」的逻辑。
 *       {@code TYPE_PREMIUM_STICKERS}（253 行，值 7）保持原样返回。</li>
 * </ul>
 *
 * <p>{@link #COUNT} 先作为常量（100）；以后接设置项时把它换成读偏好即可，
 * 三条锚点的结构不用动。</p>
 */
public final class RecentStickersCount extends Feature {

    public static final String ID = "customRecentStickersNumber";

    /** 最近贴纸的显示/存储上限。留成常量，后续接可配置项时只改这里。 */
    static final int COUNT = 100;

    private static final String MESSAGES_CONTROLLER = "org.telegram.messenger.MessagesController";
    private static final String MEDIA_DATA_CONTROLLER = "org.telegram.messenger.MediaDataController";
    private static final int DEFAULT_PREMIUM_STICKERS_TYPE = 7;

    public RecentStickersCount() {
        super(ID, "最近贴纸数量",
                "把「最近使用」的贴纸数量上限从 20 提升到 " + COUNT + "（本地）",
                true, GROUP_MESSAGE);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        count += anchor(() -> installConstructor(hooks));
        count += anchor(() -> installUpdateConfig(hooks));
        count += anchor(() -> installGetRecentStickers(hooks));
        return count;
    }

    private interface Anchor {
        int run() throws Throwable;
    }

    private int anchor(Anchor action) {
        try {
            return action.run();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // 存储上限
    // ------------------------------------------------------------------

    private int installConstructor(Hooks hooks) throws Throwable {
        Constructor<?> constructor = hooks.ctor(MESSAGES_CONTROLLER, int.class);
        hooks.hook(constructor, "tf." + ID + ".ctor", chain -> {
            // 构造器的 proceed() 恒返回 null（libxposed API 102 约定），实例从 getThisObject() 取
            Object instance = chain.getThisObject();
            Object result = chain.proceed();
            if (hooks.on(ID)) {
                Object target = instance != null ? instance : chain.getThisObject();
                if (target != null) {
                    hooks.setInt(target, "maxRecentStickersCount", COUNT);
                }
            }
            return result;
        });
        return 1;
    }

    private int installUpdateConfig(Hooks hooks) throws Throwable {
        Method method = hooks.anyMethod(MESSAGES_CONTROLLER, "updateConfig", 1);
        hooks.hook(method, "tf." + ID + ".config", chain -> {
            Object result = chain.proceed();
            if (hooks.on(ID)) {
                hooks.setInt(chain.getThisObject(), "maxRecentStickersCount", COUNT);
            }
            return result;
        });
        return 1;
    }

    // ------------------------------------------------------------------
    // 显示上限
    // ------------------------------------------------------------------

    private int installGetRecentStickers(final Hooks hooks) throws Throwable {
        Method method = hooks.anyMethod(MEDIA_DATA_CONTROLLER, "getRecentStickers", 2);
        final Constructor<?> emptyDocument = emptyDocumentConstructor(hooks);
        hooks.hook(method, "tf." + ID + ".list", chain -> {
            if (!hooks.on(ID)) {
                return chain.proceed();
            }
            try {
                // 这两个常量必须在运行时读：安装阶段读静态字段会触发宿主类的 <clinit>，
                // 那时 Application 还没建好，初始化失败会把类永久标记为错误。
                int premiumType = intStatic(hooks, MEDIA_DATA_CONTROLLER,
                        "TYPE_PREMIUM_STICKERS", DEFAULT_PREMIUM_STICKERS_TYPE);
                boolean stickerEditorDisabled = Boolean.TRUE.equals(hooks.getStatic(
                        "org.telegram.ui.Components.StickersAlert", "DISABLE_STICKER_EDITOR"));
                List<Object> result = buildRecentStickers(hooks, chain.getThisObject(), chain.getArg(0),
                        Boolean.TRUE.equals(chain.getArg(1)), emptyDocument, premiumType, stickerEditorDisabled);
                return result != null ? result : chain.proceed();
            } catch (Throwable ignored) {
                return chain.proceed(); // 任何意外都退回原生行为
            }
        });
        return 1;
    }

    /** 复刻 {@code getRecentStickers(int, boolean)}（915-925 行），只把 20 换成 {@link #COUNT}。 */
    private static List<Object> buildRecentStickers(Hooks hooks, Object controller, Object typeArg,
                                                    boolean firstEmpty, Constructor<?> emptyDocument,
                                                    int premiumType, boolean stickerEditorDisabled) throws Throwable {
        int type = typeArg instanceof Number ? ((Number) typeArg).intValue() : -1;
        if (type < 0 || type == premiumType) {
            return null; // 高级贴纸及其它未知类型保持原样
        }
        List<?> source = recentStickers(hooks, controller, type);
        if (source == null) {
            return null;
        }
        int limit = Math.min(source.size(), COUNT);
        ArrayList<Object> result = new ArrayList<>(limit + 1);
        for (int i = 0; i < limit; i++) {
            result.add(source.get(i));
        }
        if (firstEmpty && !result.isEmpty() && !stickerEditorDisabled && emptyDocument != null) {
            result.add(0, emptyDocument.newInstance());
        }
        return result;
    }

    private static List<?> recentStickers(Hooks hooks, Object controller, int type) {
        Object arrays = hooks.get(controller, "recentStickers");
        if (!(arrays instanceof Object[])) {
            return null;
        }
        Object[] byType = (Object[]) arrays;
        if (type >= byType.length) {
            return null;
        }
        Object list = byType[type];
        return list instanceof List ? (List<?>) list : null;
    }

    private static Constructor<?> emptyDocumentConstructor(Hooks hooks) {
        try {
            return hooks.ctor("org.telegram.tgnet.TLRPC$TL_documentEmpty");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int intStatic(Hooks hooks, String className, String fieldName, int def) {
        Object value = hooks.getStatic(className, fieldName);
        return value instanceof Number ? ((Number) value).intValue() : def;
    }
}
