package com.tele.fuck.core;

/**
 * 版本识别与版本门控。
 *
 * <p>版本号从 Telegram 自己的 {@code BuildVars.BUILD_VERSION_STRING} 读取（无混淆构建里是
 * {@code "13.4.4"} 这种形式），换算成 {@code major * 10000 + minor * 100 + patch}
 * 的整数便于比较：13.4.4 → 13404。</p>
 *
 * <p>模块的支持范围由 {@link #MIN_SUPPORTED} / {@link #MAX_TESTED} 声明，
 * 每个功能另有自己的 {@code minVersion}：宿主版本不满足时该功能只在日志里记一条跳过信息，
 * 不影响其它功能。</p>
 */
public final class Version {

    /** 模块声明支持的最低宿主版本（按「功能优先」原则定，见 docs/VERSION-SUPPORT.md）。 */
    public static final int MIN_SUPPORTED = 130201;

    /** 逐项核对锚点所用、也是构建目标的上限版本。 */
    public static final int MAX_TESTED = 130404;

    /** 模块所面向的 Telegram 版本名，与 version.properties 保持一致。 */
    public static final String TELEGRAM_VERSION = "13.4.4";

    /** 模块自身版本（发布时与 version.properties 的 telegramVersion + revision 同步）。 */
    public static final String MODULE_VERSION = "2026.12.06.1";

    private static volatile int host;
    private static volatile String hostString;
    private static volatile ClassLoader hostLoader;

    private Version() {
    }

    /** 安装时注入宿主 ClassLoader —— 否则 Class.forName 看不到 Telegram 的类。 */
    public static void attach(ClassLoader loader) {
        if (loader != null) {
            hostLoader = loader;
            host = 0;
            hostString = null;
        }
    }

    /** 用宿主 ClassLoader 加载类；未注入时退回默认 ClassLoader。 */
    public static Class<?> load(String name) throws ClassNotFoundException {
        ClassLoader loader = hostLoader;
        return loader == null ? Class.forName(name) : Class.forName(name, false, loader);
    }

    /** 宿主版本整数值；读不到时返回 0。 */
    public static int host() {
        int local = host;
        if (local != 0) {
            return local;
        }
        synchronized (Version.class) {
            if (host == 0) {
                String text = hostString();
                host = parse(text);
            }
            return host;
        }
    }

    /** 宿主版本字符串；读不到时返回 null。 */
    public static String hostString() {
        String local = hostString;
        if (local != null) {
            return local;
        }
        synchronized (Version.class) {
            if (hostString == null) {
                hostString = readBuildVersion();
            }
            return hostString;
        }
    }

    private static String readBuildVersion() {
        try {
            Class<?> buildVars = load("org.telegram.messenger.BuildVars");
            Object value = buildVars.getField("BUILD_VERSION_STRING").get(null);
            if (value != null) {
                String text = String.valueOf(value).trim();
                if (!text.isEmpty()) {
                    return text;
                }
            }
        } catch (Throwable ignored) {
            // 某些 fork 没有 BuildVars，或者尚未初始化
        }
        return null;
    }

    /** "13.4.4" / "13.4.4 (7407)" → 13404；解析失败返回 0。 */
    public static int parse(String text) {
        if (text == null) {
            return 0;
        }
        int[] parts = new int[]{0, 0, 0};
        int index = 0;
        int value = 0;
        boolean any = false;
        for (int i = 0; i < text.length() && index < 3; i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                value = value * 10 + (c - '0');
                any = true;
            } else if (c == '.') {
                if (!any) {
                    return 0;
                }
                parts[index++] = value;
                value = 0;
                any = false;
            } else {
                break;
            }
        }
        if (!any && index == 0) {
            return 0;
        }
        if (index < 3) {
            parts[index] = value;
        }
        return parts[0] * 10000 + parts[1] * 100 + parts[2];
    }

    public static String format(int code) {
        if (code <= 0) {
            return "unknown";
        }
        return (code / 10000) + "." + (code / 100 % 100) + "." + (code % 100);
    }

    /** 宿主是否落在模块声明的支持范围内。 */
    public static boolean supported() {
        int code = host();
        return code == 0 || (code >= MIN_SUPPORTED && code <= MAX_TESTED + 99);
    }
}
