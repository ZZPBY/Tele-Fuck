package com.tele.fuck.features.impl.time;

import android.content.Context;
import android.content.res.Resources;
import android.view.View;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 在浮动日期后附上具体时间（聊天里那条「12月6日」灰条）。
 *
 * <p>锚点（Telegram 13.4.4，已核对）：</p>
 * <ul>
 *   <li>{@code ChatActionCell#setCustomDate(int, boolean, boolean)} —— ChatActionCell.java:586</li>
 *   <li>私有字段 {@code customDate:406}、{@code customText:407}、{@code accessibilityText:4379}</li>
 *   <li>私有方法 {@code updateTextInternal(boolean)} —— :609</li>
 * </ul>
 *
 * <p>为什么不改 {@code LocaleController#formatDateChat}：那是 28 处 UI 的公共出口
 * （会话列表灰条 {@code MessageObject:2227}、浏览器历史 {@code HistoryFragment:245/257}、
 * Stars 订阅 {@code StarsIntroActivity} 6 处……），会把一堆不该带时间的标签一起改掉。</p>
 *
 * <p>为什么不照抄参考实现 C1105：它把整段换成 {@code yyyy-MM-dd HH:mm:ss}，
 * 会吞掉 {@code scheduled} 时的 {@code MessageScheduledOn}（「定于 ……」）前缀。
 * 这里保留宿主 {@code formatDateChat} 的本地化日期，只在其后追加宿主的带秒时间，
 * 并在 scheduled 时补回 {@code "MessageScheduledOn"} 模板。</p>
 *
 * <p>与原生的差异只有一处：宿主用 {@code customDate / 3600 == date / 3600} 做「同小时不刷新」
 * 的节流（:587），带秒后同小时内文本确实会变，所以这一层节流由本 Hook 接管 ——
 * 日期相同且文本相同才跳过，保证显示的秒数是当前这条消息的秒数。</p>
 */
public final class FloatingDateWithTime extends Feature {

    private static final String ID = "setCustomDateAndTime";
    private static final String CELL = "org.telegram.ui.Cells.ChatActionCell";
    private static final String LOCALE_CONTROLLER = "org.telegram.messenger.LocaleController";
    private static final String R_STRING = "org.telegram.messenger.R$string";
    /** 「定于对方上线时发送」的日期哨兵：宿主文案里没有日期，交回宿主处理。 */
    private static final int DATE_UNTIL_ONLINE = 0x7ffffffe;

    private volatile boolean resourceResolved;
    private volatile int resourceId;

    public FloatingDateWithTime() {
        super(ID, "在浮动日期后附上具体时间",
                "聊天里浮动日期条显示成「日期 + 时分秒」，定时消息保留「定于 ……」前缀",
                true, GROUP_TIME);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            installCustomDate(hooks);
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本项不生效，模块照常工作
        }
        return count;
    }

    private void installCustomDate(final Hooks hooks) throws Throwable {
        // 先确认 3 个私有字段 + 1 个私有方法都在，缺任何一个就整条放弃：
        // 这一项是 before-hook（要跳过原方法），只装半个会留下一条空白日期条。
        final Field customDate = requireField(hooks, "customDate");
        final Field customText = requireField(hooks, "customText");
        final Field accessibilityText = requireField(hooks, "accessibilityText");
        final Method updateTextInternal = hooks.method(CELL, "updateTextInternal", boolean.class);
        Method setCustomDate = hooks.method(CELL, "setCustomDate", int.class, boolean.class, boolean.class);

        hooks.hook(setCustomDate, "tf." + ID, chain -> {
            Object cell = chain.getThisObject();
            if (cell == null || !hooks.on(ID)) {
                return chain.proceed();
            }
            int date = ((Number) chain.getArg(0)).intValue();
            boolean scheduled = Boolean.TRUE.equals(chain.getArg(1));
            boolean inLayout = Boolean.TRUE.equals(chain.getArg(2));
            if (date == 0 || date == DATE_UNTIL_ONLINE) {
                return chain.proceed();
            }
            String text = null;
            try {
                text = buildText(hooks, cell, date, scheduled);
            } catch (Throwable ignored) {
                // 组装失败：退回原生
            }
            if (text == null) {
                return chain.proceed();
            }
            Object currentText = null;
            int currentDate = -1;
            try {
                currentText = customText.get(cell);
                currentDate = customDate.getInt(cell);
            } catch (Throwable ignored) {
                // 读不到就当作需要刷新
            }
            if (currentDate == date && currentText != null && text.contentEquals((CharSequence) currentText)) {
                // 和宿主同样的判重：同一个日期、同一条文本，什么都不用做
                return null;
            }
            boolean written = false;
            try {
                customText.set(cell, text);
                written = true;
                accessibilityText.set(cell, null);
                customDate.setInt(cell, date);
                updateTextInternal.invoke(cell, inLayout);
            } catch (Throwable ignored) {
                // 写失败：已经写过文本就跳过原方法（避免宿主按旧 customDate 判重留下旧文本）
            }
            return written ? null : chain.proceed();
        });
    }

    /** 「d MMMM (yyyy)」+「HH:mm:ss」，scheduled 时套宿主自己的「定于 ……」模板。 */
    private String buildText(Hooks hooks, Object cell, int date, boolean scheduled) {
        Object formattedDate = hooks.callStatic(LOCALE_CONTROLLER, "formatDateChat", Long.valueOf(date));
        if (!(formattedDate instanceof String) || ((String) formattedDate).length() == 0) {
            return null;
        }
        String time = TimeTexts.longTime(hooks, date * 1000L);
        if (time == null || time.length() == 0) {
            return null;
        }
        String text = formattedDate + " " + time;
        if (!scheduled) {
            return text;
        }
        String scheduledText = scheduledOn(hooks, cell, text);
        // 拿不到「定于 ……」模板就宁可退回原生（少个秒，但不能丢定时语义）
        return scheduledText;
    }

    private String scheduledOn(Hooks hooks, Object cell, String text) {
        int resourceId = scheduledResourceId(hooks, cell);
        if (resourceId == 0) {
            return null;
        }
        Object formatted = hooks.callStatic(LOCALE_CONTROLLER, "formatString",
                "MessageScheduledOn", Integer.valueOf(resourceId), new Object[]{text});
        if (formatted instanceof String) {
            String value = (String) formatted;
            if (value.length() > 0 && !value.startsWith("LOC_ERR")) {
                return value;
            }
        }
        return null;
    }

    /** 资源 id 只解析一次（release 包常量已内联，按名字查也拿得到）。 */
    private int scheduledResourceId(Hooks hooks, Object cell) {
        if (resourceResolved) {
            return resourceId;
        }
        int id = 0;
        Object constant = hooks.getStatic(R_STRING, "MessageScheduledOn");
        if (constant instanceof Integer) {
            id = (Integer) constant;
        }
        if (id == 0) {
            id = findResourceId(cell);
        }
        resourceId = id;
        resourceResolved = true;
        return id;
    }

    /**
     * release 包通常会把 {@code R$string} 整个裁掉（常量已内联），所以再按资源名查一次 id，
     * 这样 {@code LocaleController.formatString} 才能走语言包 + 内置串的正常路径。
     */
    private int findResourceId(Object cell) {
        try {
            if (!(cell instanceof View)) {
                return 0;
            }
            Context context = ((View) cell).getContext();
            if (context == null) {
                return 0;
            }
            Resources resources = context.getResources();
            int id = resources.getIdentifier("MessageScheduledOn", "string", context.getPackageName());
            if (id == 0) {
                id = resources.getIdentifier("MessageScheduledOn", "string", "org.telegram.messenger");
            }
            return id;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static Field requireField(Hooks hooks, String name) throws NoSuchFieldException {
        Field field = hooks.field(CELL, name);
        if (field == null) {
            throw new NoSuchFieldException(CELL + "#" + name);
        }
        return field;
    }
}
