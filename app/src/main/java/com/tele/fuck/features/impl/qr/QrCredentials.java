package com.tele.fuck.features.impl.qr;

import com.tele.fuck.core.Hooks;
import com.tele.fuck.core.Logs;
import com.tele.fuck.core.Prefs;

/**
 * 「自定义 API 凭据」：用户自己的 {@code api_id} / {@code api_hash}。
 *
 * <p><b>为什么需要它</b>：官方/开源客户端编译时写死的 API ID 是公开凭据，Telegram 服务端对
 * {@code auth.exportLoginToken}（以及部分授权方法）直接回
 * {@code API_ID_PUBLISHED_FLOOD: This API id was published somewhere, you can't use it now.}
 * 官方文档给出的解决办法只有一个：到 my.telegram.org 用账号注册自己的应用，换掉这套凭据。</p>
 *
 * <p>启用了自定义凭据时，模块在 {@code Application#onCreate} 里把宿主
 * {@code BuildVars.APP_ID / APP_HASH} 两个静态字段换掉——等价于「用自己的凭据重新打包」。
 * 这样 {@code ConnectionsManager.init} 的连接 api_id、宿主手机号登录的
 * {@code auth.sendCode}、以及我们自己的 {@code auth.exportLoginToken} 用的是同一套凭据，
 * 不会出现「请求用 A、连接用 B」的错位。</p>
 *
 * <p>存的是 Telegram 进程自己的 {@link Prefs}（和开关同一份），所以登录页弹窗里填完即可，
 * 不需要模块 App 跨进程写宿主数据目录。api_hash 是凭据，<b>任何日志都不允许输出</b>；
 * 日志里只出现 api_id。</p>
 */
public final class QrCredentials {

    private static final String TAG = QrSupport.TAG;

    /** 自定义 api_id（int，未配置为 0）。 */
    public static final String PREF_API_ID = "qrApiId";
    /** 自定义 api_hash（32 位十六进制，未配置为 null）。 */
    public static final String PREF_API_HASH = "qrApiHash";

    /** 宿主 {@code BuildVars} 的类名与字段名（只用于反射，不在编译期引用宿主类）。 */
    private static final String BUILD_VARS = "org.telegram.messenger.BuildVars";
    private static final String FIELD_APP_ID = "APP_ID";
    private static final String FIELD_APP_HASH = "APP_HASH";

    /** {@code auth.exportLoginToken} 在 api_id 已公开时返回的错误串。 */
    public static final String ERROR_PUBLISHED = "API_ID_PUBLISHED_FLOOD";

    /** 本次进程是否真的把自定义凭据写进了宿主静态字段（写入失败 / 没配置时为 false）。 */
    private static volatile boolean appliedToHost;

    private QrCredentials() {
    }

    // ------------------------------------------------------------------
    // 读写配置
    // ------------------------------------------------------------------

    /** 已保存的 api_id；未配置返回 0。 */
    public static int apiId() {
        return Prefs.getInt(PREF_API_ID, 0);
    }

    /** 已保存的 api_hash；未配置返回 null。 */
    public static String apiHash() {
        String hash = Prefs.getString(PREF_API_HASH, null);
        return hash == null || hash.isEmpty() ? null : hash;
    }

    /** 两项都合法才算配置完成。 */
    public static boolean configured() {
        return isValidApiId(apiId()) && isValidApiHash(apiHash());
    }

    /**
     * 保存用户输入（容忍首尾空白 / 大写十六进制）。校验失败返回 false，不改动已有配置。
     *
     * @param rawId   用户输入的 api_id 文本
     * @param rawHash 用户输入的 api_hash 文本
     */
    public static boolean save(String rawId, String rawHash) {
        int id = parseInt(rawId);
        String hash = normalizeHash(rawHash);
        if (!isValidApiId(id) || !isValidApiHash(hash)) {
            return false;
        }
        Prefs.setInt(PREF_API_ID, id);
        Prefs.setString(PREF_API_HASH, hash);
        appliedToHost = false;
        return true;
    }

    /** 清除自定义凭据，下次启动回落到宿主自带的 api_id / api_hash。 */
    public static void clear() {
        Prefs.setInt(PREF_API_ID, 0);
        Prefs.setString(PREF_API_HASH, null);
        appliedToHost = false;
    }

    // ------------------------------------------------------------------
    // 校验 / 解析
    // ------------------------------------------------------------------

    public static boolean isValidApiId(int id) {
        return id > 0;
    }

    /** api_hash 是 32 位十六进制（大小写都接受）。 */
    public static boolean isValidApiHash(String hash) {
        if (hash == null || hash.length() != 32) {
            return false;
        }
        for (int i = 0; i < hash.length(); i++) {
            char c = hash.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    /** 解析用户输入的 api_id；非法返回 0。 */
    public static int parseInt(String raw) {
        if (raw == null) {
            return 0;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return 0;
        }
        int value = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return 0;
            }
            // api_id 远小于 int 上限；溢出按非法处理
            if (value > (Integer.MAX_VALUE - (c - '0')) / 10) {
                return 0;
            }
            value = value * 10 + (c - '0');
        }
        return value;
    }

    /** 去掉所有空白（用户常从网页连着空格/换行一起复制）。 */
    public static String normalizeHash(String raw) {
        if (raw == null) {
            return null;
        }
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (!Character.isWhitespace(c)) {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** 错误串是否就是「api_id 已公开」这一类。 */
    public static boolean isPublishedError(String errorText) {
        return errorText != null && errorText.contains(ERROR_PUBLISHED);
    }

    /** 本次进程是否已经成功替换宿主静态字段。 */
    public static boolean appliedToHost() {
        return appliedToHost;
    }

    // ------------------------------------------------------------------
    // 替换宿主凭据
    // ------------------------------------------------------------------

    /**
     * 把自定义凭据写进宿主 {@code BuildVars.APP_ID / APP_HASH}。
     *
     * <p>必须在 {@code Application#onCreate} 阶段（早于 {@code ConnectionsManager} 实例化）调用，
     * 否则宿主的连接已经用旧 api_id 初始化过了。写失败（字段改名 / 被隐藏 API 拦）返回 false，
     * 只记日志，不影响宿主启动。</p>
     *
     * @return 是否确认写成功（会回读校验）
     */
    public static boolean applyToHost(Hooks hooks) {
        if (hooks == null || !configured()) {
            appliedToHost = false;
            return false;
        }
        int id = apiId();
        String hash = apiHash();
        try {
            hooks.setStatic(BUILD_VARS, FIELD_APP_ID, Integer.valueOf(id));
            hooks.setStatic(BUILD_VARS, FIELD_APP_HASH, hash);
        } catch (Throwable t) {
            Logs.w(TAG, "creds: apply to host failed: " + t);
            appliedToHost = false;
            return false;
        }
        Object readId = hooks.getStatic(BUILD_VARS, FIELD_APP_ID);
        Object readHash = hooks.getStatic(BUILD_VARS, FIELD_APP_HASH);
        boolean ok = readId instanceof Number && ((Number) readId).intValue() == id
                && hash.equals(readHash);
        appliedToHost = ok;
        if (ok) {
            Logs.i(TAG, "creds: custom api_id=" + id + " applied to BuildVars");
        } else {
            Logs.w(TAG, "creds: custom api_id=" + id + " NOT applied (BuildVars field missing?)");
        }
        return ok;
    }
}
