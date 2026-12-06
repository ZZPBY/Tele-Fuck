package com.tele.fuck.features.impl.message;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;

/**
 * 隐藏代理赞助商：不显示「代理赞助」频道／促销对话框。
 *
 * <p>锚点（Telegram 13.4.4，{@code org/telegram/messenger/MessagesController.java}）：</p>
 * <ul>
 *   <li>构造器 {@code MessagesController(int)}（1601 行）——之后把 {@code promoDialogId}（381 行）置 0；</li>
 *   <li>{@code MessagesController#checkPromoInfoInternal(boolean)}（8923 行）——之前置 0，
 *       让 8939 行的 {@code PROMO_TYPE_PROXY} 分支不成立；</li>
 *   <li>{@code MessagesController#addDialogToItsFolder(int, TLRPC.Dialog)}（20839 行）——之前拦下
 *       「左掉的促销频道」被塞回列表（调用点 20747-20749，index 固定为 -2），并从
 *       {@code allDialogs}（165 行）里移除该 dialog。</li>
 * </ul>
 *
 * <p>只改本地字段与列表，不发任何请求。</p>
 */
public final class HideProxySponsor extends Feature {

    public static final String ID = "hideProxySponsor";

    private static final String MESSAGES_CONTROLLER = "org.telegram.messenger.MessagesController";

    public HideProxySponsor() {
        super(ID, "隐藏代理赞助商",
                "不显示「代理赞助」频道与促销对话框",
                true, GROUP_MESSAGE);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        count += anchor(() -> installConstructor(hooks));
        count += anchor(() -> installCheckPromo(hooks));
        count += anchor(() -> installAddToFolder(hooks));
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
    // 锚点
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
                    hooks.set(target, "promoDialogId", Long.valueOf(0L));
                }
            }
            return result;
        });
        return 1;
    }

    private int installCheckPromo(Hooks hooks) throws Throwable {
        Method method = hooks.anyMethod(MESSAGES_CONTROLLER, "checkPromoInfoInternal", 1);
        hooks.hook(method, "tf." + ID + ".check", chain -> {
            if (hooks.on(ID)) {
                hooks.set(chain.getThisObject(), "promoDialogId", Long.valueOf(0L));
            }
            return chain.proceed();
        });
        return 1;
    }

    private int installAddToFolder(Hooks hooks) throws Throwable {
        Method method = hooks.anyMethod(MESSAGES_CONTROLLER, "addDialogToItsFolder", 2);
        hooks.hook(method, "tf." + ID + ".folder", chain -> {
            if (hooks.on(ID)) {
                Object controller = chain.getThisObject();
                Object index = chain.getArg(0);
                Object dialog = chain.getArg(1);
                Object promo = hooks.get(controller, "promoDialog");
                if (promo != null && promo == dialog
                        && index instanceof Number && ((Number) index).intValue() == -2
                        && hooks.getBool(controller, "isLeftPromoChannel")) {
                    removeFromList(hooks.get(controller, "allDialogs"), promo);
                    return null; // 跳过原方法：不再塞回列表
                }
            }
            return chain.proceed();
        });
        return 1;
    }

    private static void removeFromList(Object list, Object value) {
        if (!(list instanceof List)) {
            return;
        }
        try {
            // 不能用 hooks.call("remove", value)：List 同时有 remove(int)/remove(Object)，
            // 按名字+参数个数会撞车，直接按签名拿 remove(Object)。
            List.class.getMethod("remove", Object.class).invoke(list, value);
        } catch (Throwable ignored) {
            // 移除失败不影响「跳过加入」这一层保护
        }
    }
}
