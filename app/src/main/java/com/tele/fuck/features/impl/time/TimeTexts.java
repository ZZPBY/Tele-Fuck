package com.tele.fuck.features.impl.time;

import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;
import java.util.Date;

/**
 * 「精确到秒」这几项功能共用的时间工具。
 *
 * <p>核心思路（见可行性报告 03-time-profile.md §3）：<b>不自己造 formatter</b>。
 * 宿主的 {@code LocaleController} 在 13.4.4 里已经自带
 * {@code getFormatterDay()}（"HH:mm" / "h:mm a"）与
 * {@code getFormatterDayWithSeconds()}（"HH:mm:ss" / "h:mm:ss a"），
 * 两者只有「秒」这一处差别。所以把宿主算好的时间串里那段 "HH:mm" 换成
 * "HH:mm:ss" 即可：既保留「今天 / 昨天 / 12月6日」等本地化写法，
 * 也不会像参考实现那样自己在 APK 里塞一份 LocaleController 克隆。</p>
 *
 * <p>全部失败路径都退回原生文本（返回传入的 stock），绝不抛异常给宿主。</p>
 */
final class TimeTexts {

    private static final String LOCALE_CONTROLLER = "org.telegram.messenger.LocaleController";
    /** 解析失败最多重试几次（LocaleController 可能比模块 Hook 晚初始化）。 */
    private static final int MAX_ATTEMPTS = 8;

    private static volatile boolean prepared;
    private static int attempts;
    private static Method getInstance;
    private static Method getFormatterDay;
    private static Method getFormatterDayWithSeconds;
    private static Method formatMillis;
    private static Method formatDate;

    private TimeTexts() {
    }

    /** 解析宿主的 formatter 出口；拿不到就保持 null，所有调用方自动退回原生行为。 */
    static synchronized void prepare(Hooks hooks) {
        if (prepared || hooks == null || attempts >= MAX_ATTEMPTS) {
            return;
        }
        attempts++;
        try {
            Class<?> controller = hooks.cls(LOCALE_CONTROLLER);
            Method instance = declared(controller, "getInstance");
            Method day = declared(controller, "getFormatterDay");
            Method dayWithSeconds = declared(controller, "getFormatterDayWithSeconds");
            if (instance == null || day == null || dayWithSeconds == null) {
                return;
            }
            Object controllerInstance = instance.invoke(null);
            if (controllerInstance == null) {
                return;
            }
            Object formatter = dayWithSeconds.invoke(controllerInstance);
            if (formatter == null) {
                return;
            }
            Method millis = declared(formatter.getClass(), "format", long.class);
            Method date = declared(formatter.getClass(), "format", Date.class);
            if (millis == null && date == null) {
                return;
            }
            getInstance = instance;
            getFormatterDay = day;
            getFormatterDayWithSeconds = dayWithSeconds;
            formatMillis = millis;
            formatDate = date;
            prepared = true;
        } catch (Throwable ignored) {
            // 宿主还没初始化 / 改版：下一次调用再试，期间所有功能都是原生行为
        }
    }

    /** 宿主 "HH:mm" 格式的时间串；失败返回 null。 */
    static String shortTime(Hooks hooks, long millis) {
        return time(hooks, millis, false);
    }

    /** 宿主 "HH:mm:ss" 格式的时间串；失败返回 null。 */
    static String longTime(Hooks hooks, long millis) {
        return time(hooks, millis, true);
    }

    /**
     * 把 {@code stock} 里属于 {@code millis} 这段的 "HH:mm" 升级成 "HH:mm:ss"。
     *
     * <p>幂等（已经带秒就原样返回）、locale 安全（12/24 小时制都由宿主 formatter 决定）。
     * 找不到对应片段时原样返回 —— 说明这段文字里的时间不是这个时间点
     * （例如「已编辑」用的是编辑时间、转发用的是原始时间），此时不猜、不改。</p>
     */
    static String injectSeconds(Hooks hooks, String stock, long millis) {
        if (stock == null || stock.length() == 0) {
            return stock;
        }
        String shortTime = shortTime(hooks, millis);
        String longTime = longTime(hooks, millis);
        if (shortTime == null || longTime == null || shortTime.length() == 0 || shortTime.equals(longTime)) {
            return stock;
        }
        if (stock.contains(longTime)) {
            return stock;
        }
        int index = stock.indexOf(shortTime);
        if (index < 0) {
            return stock;
        }
        return stock.substring(0, index) + longTime + stock.substring(index + shortTime.length());
    }

    private static String time(Hooks hooks, long millis, boolean withSeconds) {
        prepare(hooks);
        Method getter = withSeconds ? getFormatterDayWithSeconds : getFormatterDay;
        if (getter == null) {
            return null;
        }
        try {
            Object controller = getInstance.invoke(null);
            if (controller == null) {
                return null;
            }
            Object formatter = getter.invoke(controller);
            if (formatter == null) {
                return null;
            }
            if (formatMillis != null) {
                Object value = formatMillis.invoke(formatter, millis);
                if (value instanceof String) {
                    return (String) value;
                }
            }
            if (formatDate != null) {
                Object value = formatDate.invoke(formatter, new Date(millis));
                if (value instanceof String) {
                    return (String) value;
                }
            }
        } catch (Throwable ignored) {
            // 退回原生文本
        }
        return null;
    }

    private static Method declared(Class<?> type, String name, Class<?>... params) {
        try {
            Method method = type.getDeclaredMethod(name, params);
            method.setAccessible(true);
            return method;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
