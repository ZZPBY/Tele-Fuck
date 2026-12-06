package com.tele.fuck.features.impl.ui;

import android.graphics.Canvas;
import android.text.StaticLayout;
import android.text.TextPaint;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 高亮显示管理员头衔：管理员/头衔标签改用「发件人名称」的颜色。
 *
 * <p>锚点（Telegram 13.4.4）：{@code ChatMessageCell#drawNamesLayout(Canvas,float)} 19469
 * （before 语义）。官方在 {@code measureTime} 里用共享的 {@code Theme.chat_adminPaint}
 * 建 {@code adminLayout}，绘制前又把这份共享 paint 设成「管理员标签色」（19752）。
 * 所以要让标签跟随名称颜色，必须给 {@code adminLayout} 换一份独立的 paint，
 * 并在绘制前按官方逻辑算出名称颜色。</p>
 *
 * <p>取色分支严格复刻 13.4.4 {@code drawNamesLayout} 19554-19588：
 * 出方向 → outForwardedNameText / messageTextOut（channel + 渐变形气泡）；
 * 入方向优先 {@code overrideLinkColor}、{@code UserObject.getColorId} /
 * {@code ChatObject.getColorId}，&lt;7 走 {@code Theme.keys_avatar_nameInMessage}，
 * &gt;=7 走自定义配色 {@code MessagesController.peerColors}；都没有则
 * inForwardedNameText；贴纸消息走 stickerNameText。</p>
 *
 * <p>为不拖慢绘制：所有 Method 在 install 时解析一次，绘制路径只做 Method.invoke +
 * 字段读；同一 Cell 颜色/布局没变就不重建 StaticLayout（每帧 new 一份是参考实现
 * 的性能问题）。任意反射失败都静默跳过（保持原生颜色），关掉开关时把之前换掉的
 * 布局还原成共享 paint 版本，等价原生行为。</p>
 */
public final class HighlightAdmin extends Feature {

    private static final String ID = "highLightAdminLabel";

    /**
     * 每个 Cell 上一次重建的结果：[layoutIdentityHash, color]，避免每帧重建。
     * 故意只存 int：StaticLayout 的文本里可能带 BoostCounterSpan 这类持有 Cell 引用的
     * span，若把 layout 存进 value 会让 WeakHashMap 的 key 无法回收（内存泄漏）。
     */
    private static final Map<Object, int[]> CACHE =
            Collections.synchronizedMap(new WeakHashMap<Object, int[]>());

    private static final String CELL = "org.telegram.ui.Cells.ChatMessageCell";
    private static final String THEME = "org.telegram.ui.ActionBar.Theme";
    private static final String MESSAGE = "org.telegram.messenger.MessageObject";
    private static final String USER = "org.telegram.tgnet.TLRPC$User";
    private static final String CHAT = "org.telegram.tgnet.TLRPC$Chat";
    private static final String MESSAGE_DRAWABLE = "org.telegram.ui.ActionBar.MessageDrawable";
    private static final String PEER_COLORS = "org.telegram.messenger.MessagesController$PeerColors";
    private static final String PEER_COLOR = "org.telegram.messenger.MessagesController$PeerColor";
    private static final String RESOURCES_PROVIDER = "org.telegram.ui.ActionBar.Theme$ResourcesProvider";

    /** Theme.chat_adminPaint（TextPaint，只用来复制/还原）。 */
    private TextPaint adminPaint;
    private int[] nameKeys;
    private int stickerNameKey = -1;
    private int outForwardedKey = -1;
    private int inForwardedKey = -1;
    private int messageTextOutKey = -1;

    // install 时解析一次的反射句柄，绘制路径上不再做名字扫描
    private Method isCompactIn;
    private Method shouldDrawWithoutBackground;
    private Method isOutOwner;
    private Method isFromUser;
    private Method isFromChannel;
    private Method getThemedColor;
    private Method userGetColorId;
    private Method chatGetColorId;
    private Method chatIsChannel;
    private Method hasGradient;
    private Method peerColorsGetColor;
    private Method peerColorGetColor;
    private Method messagesControllerGetInstance;

    public HighlightAdmin() {
        super(ID, "高亮显示管理员头衔",
                "管理员/头衔标签改用发件人名称的颜色，更容易辨认",
                true, GROUP_UI);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method draw = hooks.method(CELL, "drawNamesLayout", Canvas.class, float.class);
            hooks.hook(draw, "tf." + ID, chain -> {
                // 必须等到第一次真正绘制时才读 Theme 的静态字段：
                // 安装阶段（onPackageLoaded）Application 还没创建，触发 Theme.<clinit>
                // 会抛 NPE 并把该类永久标记为初始化失败，之后宿主一用 Theme 就崩。
                ensurePrepared(hooks);
                Object cell = chain.getThisObject();
                if (hooks.on(ID)) {
                    try {
                        apply(hooks, cell);
                    } catch (Throwable ignored) {
                        // 绘制路径上任何反射失败都静默跳过
                    }
                } else {
                    try {
                        revert(hooks, cell);
                    } catch (Throwable ignored) {
                        // 还原失败时继续用当前布局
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

    private volatile boolean prepared;

    /** 惰性准备：第一次绘制时才读 Theme 常量（此时宿主的 Application 已经就绪）。 */
    private void ensurePrepared(Hooks hooks) {
        if (prepared) {
            return;
        }
        synchronized (this) {
            if (prepared) {
                return;
            }
            try {
                prepare(hooks);
                prepared = true;
            } catch (Throwable ignored) {
                // 主题常量还拿不到：下次绘制再试
            }
        }
    }

    private void prepare(Hooks hooks) {
        Object paint = hooks.getStatic(THEME, "chat_adminPaint");
        if (paint instanceof TextPaint) {
            adminPaint = (TextPaint) paint;
        }
        Object keys = hooks.getStatic(THEME, "keys_avatar_nameInMessage");
        if (keys instanceof int[]) {
            nameKeys = (int[]) keys;
        }
        stickerNameKey = key(hooks, "key_chat_stickerNameText", stickerNameKey);
        outForwardedKey = key(hooks, "key_chat_outForwardedNameText", outForwardedKey);
        inForwardedKey = key(hooks, "key_chat_inForwardedNameText", inForwardedKey);
        messageTextOutKey = key(hooks, "key_chat_messageTextOut", messageTextOutKey);

        Class<?> cell = tryClass(hooks, CELL);
        Class<?> message = tryClass(hooks, MESSAGE);
        Class<?> user = tryClass(hooks, USER);
        Class<?> chat = tryClass(hooks, CHAT);
        Class<?> drawable = tryClass(hooks, MESSAGE_DRAWABLE);
        Class<?> peerColors = tryClass(hooks, PEER_COLORS);
        Class<?> peerColor = tryClass(hooks, PEER_COLOR);
        Class<?> provider = tryClass(hooks, RESOURCES_PROVIDER);
        Class<?> controller = tryClass(hooks, "org.telegram.messenger.MessagesController");
        Class<?> userObject = tryClass(hooks, "org.telegram.messenger.UserObject");
        Class<?> chatObject = tryClass(hooks, "org.telegram.messenger.ChatObject");

        isCompactIn = method(cell, "isCompactIn");
        getThemedColor = method(cell, "getThemedColor", int.class);
        shouldDrawWithoutBackground = method(message, "shouldDrawWithoutBackground");
        isOutOwner = method(message, "isOutOwner");
        isFromUser = method(message, "isFromUser");
        isFromChannel = method(message, "isFromChannel");
        hasGradient = method(drawable, "hasGradient");
        userGetColorId = method(userObject, "getColorId", user);
        chatGetColorId = method(chatObject, "getColorId", chat);
        chatIsChannel = method(chatObject, "isChannel", chat);
        peerColorsGetColor = method(peerColors, "getColor", int.class);
        peerColorGetColor = method(peerColor, "getColor", int.class, provider);
        messagesControllerGetInstance = method(controller, "getInstance", int.class);
    }

    private void apply(Hooks hooks, Object cell) {
        if (cell == null || adminPaint == null || isCompactIn == null || getThemedColor == null) {
            return;
        }
        Object admin = hooks.get(cell, "adminLayout");
        if (!(admin instanceof StaticLayout)) {
            return;
        }
        if (hooks.get(cell, "nameLayout") == null) {
            return;
        }
        Object transition = hooks.get(cell, "transitionParams");
        boolean drawing = hooks.getBool(cell, "drawNameLayout")
                || (transition != null && hooks.getBool(transition, "animateDrawNameLayout"));
        if (!drawing) {
            return;
        }
        Object message = hooks.get(cell, "currentMessageObject");
        if (message == null) {
            return;
        }
        // 与官方 19477 的提前返回一致：这类 Cell 本次不会画名字/头衔
        if (hooks.getBool(message, "deleted") && hooks.get(cell, "currentMessagesGroup") != null) {
            return;
        }
        int color = nameColor(hooks, cell, message);
        if (color == 0) {
            return;
        }
        int[] cached = CACHE.get(cell);
        if (cached != null
                && cached[1] == color
                && cached[0] == System.identityHashCode(admin)) {
            return;
        }
        try {
            StaticLayout source = (StaticLayout) admin;
            TextPaint copy = new TextPaint(adminPaint);
            copy.setColor(color);
            StaticLayout rebuilt = new StaticLayout(source.getText(), copy, source.getWidth(),
                    source.getAlignment(), source.getSpacingMultiplier(), source.getSpacingAdd(), false);
            hooks.set(cell, "adminLayout", rebuilt);
            CACHE.put(cell, new int[]{System.identityHashCode(rebuilt), color});
        } catch (Throwable ignored) {
            // 重建失败：继续用原生头衔颜色
        }
    }

    /** 关掉开关：把换掉的布局还原成共享 paint 版本（与官方构造方式完全一致）。 */
    private void revert(Hooks hooks, Object cell) {
        if (CACHE.remove(cell) == null || adminPaint == null) {
            return;
        }
        Object admin = hooks.get(cell, "adminLayout");
        if (!(admin instanceof StaticLayout)) {
            return;
        }
        try {
            StaticLayout source = (StaticLayout) admin;
            StaticLayout restored = new StaticLayout(source.getText(), adminPaint, source.getWidth(),
                    source.getAlignment(), source.getSpacingMultiplier(), source.getSpacingAdd(), false);
            hooks.set(cell, "adminLayout", restored);
        } catch (Throwable ignored) {
            // 还原失败不影响主流程
        }
    }

    /** 复刻 13.4.4 drawNamesLayout 里的名称取色逻辑。返回 0 表示无法确定（不处理）。 */
    private int nameColor(Hooks hooks, Object cell, Object message) {
        boolean compact = bool(invoke(isCompactIn, cell));
        if (bool(invoke(shouldDrawWithoutBackground, message)) && !compact) {
            return themed(cell, stickerNameKey);
        }
        if (bool(invoke(isOutOwner, message))) {
            Object chat = hooks.get(cell, "currentChat");
            if (chat != null && bool(invoke(chatIsChannel, null, chat))) {
                Object background = hooks.get(cell, "currentBackgroundDrawable");
                if (background != null && bool(invoke(hasGradient, background))) {
                    return themed(cell, messageTextOutKey);
                }
            }
            return themed(cell, outForwardedKey);
        }
        Object user = hooks.get(cell, "currentUser");
        Object chat = hooks.get(cell, "currentChat");
        int override = hooks.getInt(message, "overrideLinkColor", -1);
        int colorId = -1;
        if (override >= 0) {
            colorId = override;
        } else if (bool(invoke(isFromUser, message)) && user != null) {
            Integer id = asInt(invoke(userGetColorId, null, user));
            if (id != null) {
                colorId = id;
            }
        } else if (bool(invoke(isFromChannel, message)) && chat != null) {
            Integer id = asInt(invoke(chatGetColorId, null, chat));
            if (id != null) {
                colorId = id;
            }
        }
        if (colorId >= 0) {
            if (nameKeys != null && colorId < nameKeys.length) {
                return themed(cell, nameKeys[colorId]);
            }
            Integer custom = peerColor(hooks, cell, message, colorId);
            if (custom != null) {
                return custom;
            }
        }
        return themed(cell, inForwardedKey);
    }

    /** colorId &gt;= 7 的自定义配色：MessagesController.getInstance(account).peerColors.getColor(id).getColor(0, provider)。 */
    private Integer peerColor(Hooks hooks, Object cell, Object message, int colorId) {
        if (peerColorsGetColor == null || peerColorGetColor == null || messagesControllerGetInstance == null) {
            return null;
        }
        try {
            int account = hooks.getInt(message, "currentAccount", 0);
            Object controller = invoke(messagesControllerGetInstance, null, account);
            Object peerColors = hooks.get(controller, "peerColors");
            if (peerColors == null) {
                return null;
            }
            Object color = invoke(peerColorsGetColor, peerColors, colorId);
            if (color == null) {
                return null;
            }
            Object provider = hooks.get(cell, "resourcesProvider");
            return asInt(invoke(peerColorGetColor, color, 0, provider));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int themed(Object cell, int key) {
        if (key < 0 || getThemedColor == null) {
            return 0;
        }
        Integer color = asInt(invoke(getThemedColor, cell, key));
        return color == null ? 0 : color;
    }

    private static int key(Hooks hooks, String name, int fallback) {
        Object value = hooks.getStatic(THEME, name);
        return value instanceof Integer ? (Integer) value : fallback;
    }

    private static Class<?> tryClass(Hooks hooks, String name) {
        try {
            return hooks.cls(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Method method(Class<?> type, String name, Class<?>... params) {
        if (type == null) {
            return null;
        }
        try {
            Method method = type.getDeclaredMethod(name, params);
            method.setAccessible(true);
            return method;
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

    private static Integer asInt(Object value) {
        return value instanceof Integer ? (Integer) value : null;
    }

    private static boolean bool(Object value) {
        return value instanceof Boolean && (Boolean) value;
    }
}
