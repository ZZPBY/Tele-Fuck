package com.tele.fuck.features.impl.unlock;

import android.app.Dialog;
import android.os.Bundle;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;
import java.util.ArrayList;

/**
 * 禁用打开对话限制（对应参考实现的 disableOpenDialogRestriction / C1440）。
 *
 * <p>参考实现用 5 条 before 钩子（其中 2 条要自建对话框）。这里改用更稳的等价组合：</p>
 * <ol>
 *   <li>{@code MessagesController#getRestrictionReason(ArrayList)} 恒返回 null —— 所有
 *       「按 restriction_reason 拦截」的分支自然失效，包括参考实现里要整段重写的
 *       {@code openChatOrProfileWith}，因此不需要复制那段导航逻辑；</li>
 *   <li>{@code MessagesController#checkCanOpenChat(Bundle, BaseFragment, MessageObject, Browser.Progress)}
 *       —— peer 带 {@code restriction_reason} 时直接放行；没有限制的 peer 保持原生
 *       （包括 access_hash==0 的异步加载分支）；</li>
 *   <li>{@code MessagesController#showCantOpenAlert(BaseFragment, String)} —— 不再弹
 *       「不可用」对话框（参考实现是换成自建 Open/OpenProfile 框，这里降级为静默）；</li>
 *   <li>{@code ChatActivity#onDialogDismiss(Dialog)} —— 关掉的若是 closeChatDialog，
 *       不执行 deleteDialog（避免一关闭就被踢回）；</li>
 *   <li>{@code ChatActivity#didReceivedNotification(int,int,Object[])} —— 吞掉
 *       {@code NotificationCenter.chatInfoCantLoad}（服务器判定无法加载，例如被封频道），
 *       并复刻原分支的 loading/progress 收尾，避免一直转圈。</li>
 * </ol>
 *
 * <p>限制：服务器侧拒绝的内容（被封频道等）仍然打不开，本功能只去掉客户端门禁。</p>
 */
public final class OpenDialogRestriction extends Feature {

    private static final String ID = "disableOpenDialogRestriction";
    private static final String CONTROLLER = "org.telegram.messenger.MessagesController";

    public OpenDialogRestriction() {
        super(ID, "禁用打开对话限制",
                "去掉「对话不可用」的客户端拦截，受限对话/频道也尝试直接打开（服务器封禁除外）",
                true, GROUP_UNLOCK);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;

        // 1) restriction_reason → null（按限制原因拦截的客户端分支全部失效）。
        try {
            Method method = hooks.method(CONTROLLER, "getRestrictionReason", ArrayList.class);
            hooks.hook(method, "tf." + ID + ".restrictionReason",
                    chain -> hooks.on(ID) ? null : chain.proceed());
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：其它锚点继续
        }

        // 2) checkCanOpenChat(4 参)：peer 带 restriction_reason 时直接放行。
        try {
            Method method = hooks.anyMethod(CONTROLLER, "checkCanOpenChat", 4);
            final Method getUser = hooks.method(CONTROLLER, "getUser", Long.class);
            final Method getChat = hooks.method(CONTROLLER, "getChat", Long.class);
            hooks.hook(method, "tf." + ID + ".checkCanOpenChat", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object bundleArg = chain.getArg(0);
                if (!(bundleArg instanceof Bundle)) {
                    return chain.proceed();
                }
                Bundle bundle = (Bundle) bundleArg;
                long userId = bundle.getLong("user_id", 0);
                long chatId = bundle.getLong("chat_id", 0);
                if (userId == 0 && chatId == 0) {
                    return chain.proceed();
                }
                Object controller = chain.getThisObject();
                Object peer = null;
                try {
                    peer = userId != 0
                            ? getUser.invoke(controller, Long.valueOf(userId))
                            : getChat.invoke(controller, Long.valueOf(chatId));
                } catch (Throwable ignored) {
                    // 取不到 peer：交回原方法
                }
                if (peer == null) {
                    return chain.proceed();
                }
                Object reasons = hooks.get(peer, "restriction_reason");
                if (!(reasons instanceof java.util.List) || ((java.util.List<?>) reasons).isEmpty()) {
                    // 没有任何 restriction_reason：保持原生（包括 access_hash==0 的异步加载分支）
                    return chain.proceed();
                }
                // 有 restriction_reason：直接放行，跳过客户端的「不可用」分支。
                return Boolean.TRUE;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        // 3) showCantOpenAlert：不再弹「不可用」。
        try {
            Method method = hooks.anyMethod(CONTROLLER, "showCantOpenAlert", 2);
            hooks.hook(method, "tf." + ID + ".showCantOpenAlert", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                return null;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        // 4) 关掉「对话不可用」对话框时不要顺手删对话。
        try {
            Method method = hooks.method("org.telegram.ui.ChatActivity",
                    "onDialogDismiss", Dialog.class);
            hooks.hook(method, "tf." + ID + ".onDialogDismiss", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object dialog = chain.getArg(0);
                if (dialog != null && dialog == hooks.get(chain.getThisObject(), "closeChatDialog")) {
                    return null;
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        // 5) chatInfoCantLoad：吞通知 + 补做原分支的收尾（loading=false / 隐藏进度条）。
        try {
            // 通知 id 必须运行时读：安装阶段读 NotificationCenter 的静态字段会触发它的 <clinit>，
            // 而那时宿主 Application 还没就绪，初始化失败会把类永久标记为错误（见 HighlightAdmin）。
            final int[] cantLoad = new int[]{Integer.MIN_VALUE};
            Method method = hooks.method("org.telegram.ui.ChatActivity",
                    "didReceivedNotification", int.class, int.class, Object[].class);
            hooks.hook(method, "tf." + ID + ".chatInfoCantLoad", chain -> {
                Object idArg = chain.getArg(0);
                if (!(idArg instanceof Integer) || !hooks.on(ID)) {
                    return chain.proceed();
                }
                int target = cantLoad[0];
                if (target == Integer.MIN_VALUE) {
                    Object value = hooks.getStatic("org.telegram.messenger.NotificationCenter",
                            "chatInfoCantLoad");
                    target = value instanceof Integer ? (Integer) value : -1;
                    cantLoad[0] = target;
                }
                if ((Integer) idArg != target) {
                    return chain.proceed();
                }
                Object self = chain.getThisObject();
                hooks.setBool(self, "loading", false);
                hooks.call(self, "showProgressView", Boolean.FALSE);
                hooks.call(hooks.get(self, "chatAdapter"), "notifyDataSetChanged", Boolean.FALSE);
                return null;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        return count;
    }
}
