package com.tele.fuck.features.impl.input;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 加入聊天前确认：点击「加入」时先弹窗，取消则不发送加入请求。
 *
 * <p>锚点（Telegram 13.4.4）：{@code MessagesController#addUserToChat(long, TLRPC.User, int,
 * String, BaseFragment, boolean, Runnable, ErrorDelegate, Utilities.Callback, boolean)}
 * （{@code MessagesController.java:13739}，10 参工作方法；6/8/9 参重载都会转发到这里）。</p>
 *
 * <p>为什么不用参考实现（TAuxiliary {@code C1165}）的「改底部按钮文字当标记」那一套：
 * 13.4.4 的底部按钮 {@code ChatActivity#bottomOverlayChatText} 是自定义 View
 * {@code UnreadCounterTextView}（{@code ChatActivity.java:492/8662}），换文字会直接改到
 * 用户可见文案，还得碰 3 个私有字段；拦 {@code addUserToChat} 只有一条锚点，
 * 而且天然覆盖 {@code ChatActivity}/{@code TopicsFragment}/{@code ProfileActivity} 全部入口。</p>
 *
 * <p>只对「加的是自己」的情况弹窗（{@code user.self} 或 id 等于当前账号 clientUserId）；
 * 管理员把别人拉进群时 {@code args[1]} 不是自己，直接放行。</p>
 *
 * <p>取消时的回滚：{@code ChatActivity} 在调用 {@code addUserToChat} 之前已经
 * {@code showBottomOverlayProgress(true, true)}（{@code ChatActivity.java:8746/8773}），
 * 所以取消后反射调它的 {@code showBottomOverlayProgress(false, true)} 把转圈收起来；
 * 拿不到 fragment（join_request 分支传的是 null）时退到
 * {@code LaunchActivity.getSafeLastFragment()}。</p>
 */
public final class ConfirmJoinChat extends Feature {

    private static final String ID = "confirmBeforeJoinChat";
    private static final String CONTROLLER = "org.telegram.messenger.MessagesController";
    private static final String LAUNCH_ACTIVITY = "org.telegram.ui.LaunchActivity";

    public ConfirmJoinChat() {
        super(ID, "加入聊天前确认",
                "点击「加入」群组/频道时先弹窗确认；取消则不发送加入请求",
                false, GROUP_INPUT);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        try {
            final Method method = hooks.anyMethod(CONTROLLER, "addUserToChat", 10);
            hooks.hook(method, "tf." + ID, chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                final Object controller = chain.getThisObject();
                Object user = chain.getArg(1);
                if (!isSelf(hooks, controller, user)) {
                    return chain.proceed();
                }
                final Object[] args = chain.getArgs().toArray();
                Object fragment = args.length > 4 ? args[4] : null;
                Object host = fragment != null ? fragment : controller;
                boolean shown = Confirm.ask(hooks, host, "加入聊天", "确定要加入该聊天吗？", "加入", "取消",
                        () -> Confirm.replay(hooks, method, controller, args),
                        () -> rollback(hooks, fragment));
                return shown ? null : chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }
        return count;
    }

    /** 判断被加入的是不是当前账号自己。 */
    private boolean isSelf(Hooks hooks, Object controller, Object user) {
        if (user == null) {
            return false;
        }
        try {
            Object self = hooks.get(user, "self");
            if (self instanceof Boolean && (Boolean) self) {
                return true;
            }
            long id = Confirm.toLong(hooks.get(user, "id"));
            if (id == 0) {
                return false;
            }
            int account = Confirm.toInt(hooks.get(controller, "currentAccount"));
            Object config = hooks.callStatic("org.telegram.messenger.UserConfig", "getInstance", account);
            long ownId = Confirm.toLong(hooks.get(config, "clientUserId"));
            return ownId != 0 && ownId == id;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 取消后把 ChatActivity 的「加入中」进度圈收起来（拿不到就尽力而为）。 */
    private void rollback(Hooks hooks, Object fragment) {
        try {
            Object target = fragment;
            if (target == null) {
                target = hooks.callStatic(LAUNCH_ACTIVITY, "getSafeLastFragment");
            }
            if (target != null) {
                hooks.call(target, "showBottomOverlayProgress", false, true);
            }
        } catch (Throwable ignored) {
            // 回滚失败不影响其它功能
        }
    }
}
