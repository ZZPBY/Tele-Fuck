package com.tele.fuck.features.impl.qr;

import com.tele.fuck.core.Logs;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.util.Log;

import com.tele.fuck.core.Hooks;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/**
 * 「二维码」两项功能共用的小工具。
 *
 * <p>只做这些事：</p>
 * <ol>
 *   <li>宿主静态常量（{@code BuildVars.APP_ID / APP_HASH}、
 *       {@code ConnectionsManager.RequestFlag*}、{@code Theme.key_*}）的**惰性**读取：
 *       安装阶段（{@code onPackageLoaded}）绝不碰宿主静态成员，第一次 Hook 执行时才解析。</li>
 *   <li>用 {@code org.telegram.messenger.TelegramQRCodeWriter} 生成二维码 Bitmap：
 *       13.4.4 里 {@code encode}/{@code setCenterDrawable} 都是**实例**方法，
 *       参数与宿主自己的 {@code QRCodeBottomSheet}(:154-158) 一致：
 *       hints = {@code ERROR_CORRECTION=M, MARGIN=0}，尺寸 768，第 5 个参数 oldBitmap 传 null。</li>
 *   <li>中心 logo：优先 {@code PackageManager#getApplicationIcon}（就是「蓝底白色纸飞机」的
 *       Telegram 应用图标，和参考截图一致），失败退回宿主
 *       {@code res/drawable/telegram_logo}；两者都拿不到就不设，宿主会用自己的 {@code R.raw.qr_logo}。</li>
 *   <li>用 {@code java.lang.reflect.Proxy} 实现宿主接口
 *       {@code org.telegram.tgnet.RequestDelegate}——它是接口，但不能在编译期引用。</li>
 *   <li>主题取色 {@code Theme.getColor(Theme.key_*)}、资源 id、{@code dp()}、错误串提取等杂项。</li>
 * </ol>
 *
 * <p>注意：{@code RequestDelegate} 的回调跑在 {@code Utilities.stageQueue} 线程，
 * 不是 UI 线程，调用方必须自己切回主线程（{@link QrLogin} 里用 Handler post）。</p>
 */
final class QrSupport {

    static final String TAG = "Tele-Fuck";

    private static final String BUILD_VARS = "org.telegram.messenger.BuildVars";
    private static final String QR_WRITER = "org.telegram.messenger.TelegramQRCodeWriter";
    private static final String CONNECTIONS_MANAGER = "org.telegram.tgnet.ConnectionsManager";
    private static final String REQUEST_DELEGATE = "org.telegram.tgnet.RequestDelegate";
    private static final String TL_OBJECT = "org.telegram.tgnet.TLObject";
    private static final String LOCALE_CONTROLLER = "org.telegram.messenger.LocaleController";
    private static final String THEME = "org.telegram.ui.ActionBar.Theme";

    /** 宿主静态常量的惰性缓存：-1 / null 表示还没解析。 */
    private static final int[] APP_ID = new int[]{-1};
    private static final Object[] APP_HASH = new Object[1];
    private static final int[] REQUEST_FLAGS = new int[]{-1};

    /** 请求回调（任意线程，调用方自己切主线程）。 */
    interface Result {
        void onResult(Object response, Object error);
    }

    private QrSupport() {
    }

    // ------------------------------------------------------------------
    // 宿主静态常量（只在 Hook 执行期读，安装期绝不读）
    // ------------------------------------------------------------------

    static int appId(Hooks hooks) {
        if (APP_ID[0] < 0) {
            Object value = hooks.getStatic(BUILD_VARS, "APP_ID");
            APP_ID[0] = value instanceof Number ? ((Number) value).intValue() : 0;
        }
        return APP_ID[0];
    }

    static String appHash(Hooks hooks) {
        if (APP_HASH[0] == null) {
            Object value = hooks.getStatic(BUILD_VARS, "APP_HASH");
            APP_HASH[0] = value instanceof String ? value : "";
        }
        String hash = (String) APP_HASH[0];
        return hash.isEmpty() ? null : hash;
    }

    /**
     * 与参考实现（TAuxiliary）一致的请求 flag：27 =
     * {@code EnableUnauthorized | FailOnServerErrors | WithoutLogin | TryDifferentDc}。
     * 用反射读常量而不是写死数字，宿主改值时不用改代码。
     */
    static int requestFlags(Hooks hooks) {
        if (REQUEST_FLAGS[0] < 0) {
            int flags = 0;
            flags |= staticInt(hooks, CONNECTIONS_MANAGER, "RequestFlagEnableUnauthorized", 1);
            flags |= staticInt(hooks, CONNECTIONS_MANAGER, "RequestFlagFailOnServerErrors", 2);
            flags |= staticInt(hooks, CONNECTIONS_MANAGER, "RequestFlagWithoutLogin", 8);
            flags |= staticInt(hooks, CONNECTIONS_MANAGER, "RequestFlagTryDifferentDc", 16);
            REQUEST_FLAGS[0] = flags;
        }
        return REQUEST_FLAGS[0];
    }

    /** 读一个宿主 {@code static int} 常量；读不到用 fallback。 */
    static int staticInt(Hooks hooks, String className, String fieldName, int fallback) {
        try {
            Object value = hooks.getStatic(className, fieldName);
            return value instanceof Number ? ((Number) value).intValue() : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------
    // 主题 / 资源
    // ------------------------------------------------------------------

    /**
     * {@code Theme.getColor(Theme.key_xxx)}：主题取色。
     * 宿主改 key 或 Theme 不在时返回 fallback（白底黑字那套默认色）。
     */
    static int themeColor(Hooks hooks, String keyName, int fallback) {
        try {
            Object key = hooks.getStatic(THEME, keyName);
            if (!(key instanceof Integer)) {
                return fallback;
            }
            for (Method method : hooks.methods(THEME, "getColor")) {
                Class<?>[] params = method.getParameterTypes();
                if (params.length == 1 && params[0] == int.class) {
                    Object color = method.invoke(null, key);
                    if (color instanceof Integer) {
                        return (Integer) color;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 取不到就用默认色
        }
        return fallback;
    }

    /** {@code res/drawable/<name>} 的 id；取不到返回 0。 */
    static int iconResource(Context context, String name) {
        if (context == null || name == null) {
            return 0;
        }
        try {
            return context.getResources().getIdentifier(name, "drawable", context.getPackageName());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /**
     * 二维码中心 logo：优先应用图标（蓝底白色纸飞机，与参考截图一致），
     * 失败退回 {@code telegram_logo}；都失败返回 null（宿主会画它自己的 {@code R.raw.qr_logo}）。
     */
    static Drawable centerDrawable(Context context) {
        if (context == null) {
            return null;
        }
        try {
            PackageManager manager = context.getPackageManager();
            if (manager != null) {
                Drawable icon = manager.getApplicationIcon(context.getPackageName());
                if (icon != null) {
                    return icon;
                }
            }
        } catch (Throwable ignored) {
            // 落到资源兜底
        }
        try {
            int id = iconResource(context, "telegram_logo");
            if (id != 0) {
                return context.getResources().getDrawable(id);
            }
        } catch (Throwable ignored) {
            // 没有 logo 也能扫
        }
        return null;
    }

    // ------------------------------------------------------------------
    // 网络请求
    // ------------------------------------------------------------------

    /**
     * 发一个不需要登录的请求。
     *
     * @return false 表示没发出去（连 {@code ConnectionsManager} 都没拿到）
     */
    static boolean send(Hooks hooks, Object connectionsManager, Object request, Result callback) {
        if (connectionsManager == null || request == null) {
            return false;
        }
        try {
            Object delegate = newRequestDelegate(hooks, callback);
            Method method = hooks.method(CONNECTIONS_MANAGER, "sendRequest",
                    hooks.cls(TL_OBJECT), hooks.cls(REQUEST_DELEGATE), int.class);
            method.invoke(connectionsManager, request, delegate, Integer.valueOf(requestFlags(hooks)));
            return true;
        } catch (Throwable t) {
            Logs.w(TAG, "qr request failed: " + t);
            return false;
        }
    }

    /**
     * 两步验证（2FA）的请求标志：宿主 {@code LoginActivity:3262} 用的是
     * {@code RequestFlagFailOnServerErrors | RequestFlagWithoutLogin}。
     */
    static int passwordFlags(Hooks hooks) {
        int flags = 0;
        flags |= staticInt(hooks, CONNECTIONS_MANAGER, "RequestFlagFailOnServerErrors", 2);
        flags |= staticInt(hooks, CONNECTIONS_MANAGER, "RequestFlagWithoutLogin", 8);
        return flags;
    }

    /** 与 {@link #send} 相同，但可以自定义请求标志。 */
    static boolean sendWithFlags(Hooks hooks, Object connectionsManager, Object request,
                                 Result callback, int flags) {
        if (connectionsManager == null || request == null) {
            return false;
        }
        try {
            Object delegate = newRequestDelegate(hooks, callback);
            Method method = hooks.method(CONNECTIONS_MANAGER, "sendRequest",
                    hooks.cls(TL_OBJECT), hooks.cls(REQUEST_DELEGATE), int.class);
            method.invoke(connectionsManager, request, delegate, Integer.valueOf(flags));
            return true;
        } catch (Throwable t) {
            Logs.w(TAG, "qr request failed: " + t);
            return false;
        }
    }

    private static Object newRequestDelegate(Hooks hooks, final Result callback) throws Throwable {
        Class<?> delegateClass = hooks.cls(REQUEST_DELEGATE);
        return Proxy.newProxyInstance(hooks.classLoader(), new Class<?>[]{delegateClass},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        String name = method.getName();
                        if ("run".equals(name) && args != null && args.length == 2) {
                            try {
                                callback.onResult(args[0], args[1]);
                            } catch (Throwable t) {
                                Logs.w(TAG, "qr request callback failed: " + t);
                            }
                            return null;
                        }
                        if ("equals".equals(name)) {
                            return proxy == (args != null && args.length == 1 ? args[0] : null);
                        }
                        if ("hashCode".equals(name)) {
                            return System.identityHashCode(proxy);
                        }
                        if ("toString".equals(name)) {
                            return "TeleFuckQrRequest";
                        }
                        return null;
                    }
                });
    }

    /** {@code TLRPC.TL_error#text}（取不到就 {@code String.valueOf}，永不抛）。 */
    static String errorText(Hooks hooks, Object error) {
        if (error == null) {
            return null;
        }
        Object text = hooks.get(error, "text");
        if (text instanceof String) {
            return (String) text;
        }
        return String.valueOf(error);
    }

    // ------------------------------------------------------------------
    // 二维码
    // ------------------------------------------------------------------

    /**
     * 用宿主的 {@code TelegramQRCodeWriter} 生成二维码（居中带应用图标 logo）。
     * 参数与宿主 {@code QRCodeBottomSheet:154-158} 一致；失败返回 null。
     */
    static Bitmap encodeQr(Hooks hooks, Context context, String contents, int size) {
        if (contents == null || contents.isEmpty() || size <= 0) {
            return null;
        }
        try {
            Object writer = hooks.ctor(QR_WRITER).newInstance();
            // 中心 logo 不要自己 setCenterDrawable：
            // 宿主的 TelegramQRCodeWriter 在 centerDrawable == null 时会用自带的
            // R.raw.qr_logo（蓝底白色纸飞机，尺寸/留白都是按可识别性调好的）。
            // 之前传 PackageManager 拿到的应用图标是「整块方形位图」，会盖掉
            // 中心更多模块，实测真机/模拟器的扫码器识别不出来 —— 参考实现也没有设。
            Method encode = null;
            for (Method method : hooks.methods(QR_WRITER, "encode")) {
                Class<?>[] params = method.getParameterTypes();
                if (params.length == 5 && params[0] == String.class && params[3] == Map.class) {
                    encode = method;
                    break;
                }
            }
            if (encode == null) {
                return null;
            }
            Map<Object, Object> hints = new HashMap<Object, Object>();
            Object correctionKey = enumConstant(hooks, "com.google.zxing.EncodeHintType", "ERROR_CORRECTION");
            Object correctionLevel = enumConstant(hooks, "com.google.zxing.qrcode.decoder.ErrorCorrectionLevel", "M");
            if (correctionKey != null && correctionLevel != null) {
                hints.put(correctionKey, correctionLevel);
            }
            Object marginKey = enumConstant(hooks, "com.google.zxing.EncodeHintType", "MARGIN");
            if (marginKey != null) {
                hints.put(marginKey, Integer.valueOf(0));
            }
            Object bitmap = encode.invoke(writer, contents, Integer.valueOf(size), Integer.valueOf(size),
                    hints, null);
            return bitmap instanceof Bitmap ? (Bitmap) bitmap : null;
        } catch (Throwable t) {
            Logs.w(TAG, "qr encode failed: " + t);
            return null;
        }
    }

    /**
     * 自检：用宿主自带的 zxing 把刚生成的 Bitmap 再解一遍。
     *
     * <p>这一步能在真机上直接回答「码到底能不能被扫」——解不出来说明是我们的渲染问题，
     * 解得出来但设备扫不动就是设备/扫描入口的问题，日志里能一眼分开。</p>
     *
     * @return 解出的文本；失败返回 null
     */
    static String decodeQr(Hooks hooks, Bitmap bitmap) {
        if (bitmap == null || bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
            return null;
        }
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        try {
            int[] pixels = new int[width * height];
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height);

            Class<?> rgbSource = hooks.cls("com.google.zxing.RGBLuminanceSource");
            // zxing 的签名是 RGBLuminanceSource(int width, int height, int[] pixels)
            Object source = rgbSource.getConstructor(int.class, int.class, int[].class)
                    .newInstance(Integer.valueOf(width), Integer.valueOf(height), pixels);

            Class<?> luminanceSource = hooks.cls("com.google.zxing.LuminanceSource");
            Class<?> binarizerClass = hooks.cls("com.google.zxing.Binarizer");
            Class<?> histogram = hooks.cls("com.google.zxing.common.GlobalHistogramBinarizer");
            Object binarizer = histogram.getConstructor(luminanceSource).newInstance(source);

            Class<?> binaryClass = hooks.cls("com.google.zxing.BinaryBitmap");
            Object binary = binaryClass.getConstructor(binarizerClass).newInstance(binarizer);

            Object reader = hooks.cls("com.google.zxing.qrcode.QRCodeReader")
                    .getConstructor().newInstance();
            Object result = reader.getClass().getMethod("decode", binaryClass)
                    .invoke(reader, binary);
            Object text = result.getClass().getMethod("getText").invoke(result);
            return text instanceof String ? (String) text : null;
        } catch (Throwable t) {
            Logs.w(TAG, "qr self-check failed: " + t);
            return null;
        }
    }

    private static Object enumConstant(Hooks hooks, String className, String name) {
        try {
            return hooks.method(className, "valueOf", String.class).invoke(null, name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 杂项
    // ------------------------------------------------------------------

    /** {@code LocaleController.getString(String)}：按资源名取宿主本地化文案；取不到返回 null。 */
    /** 类名（日志用）：{@code null} 显示 null，否则取简单类名。 */
    static String nameOf(Object value) {
        return value == null ? "null" : value.getClass().getSimpleName();
    }
    static String string(Hooks hooks, String key) {
        if (key == null) {
            return null;
        }
        try {
            for (Method method : hooks.methods(LOCALE_CONTROLLER, "getString")) {
                Class<?>[] params = method.getParameterTypes();
                if (params.length == 1 && params[0] == String.class) {
                    Object value = method.invoke(null, key);
                    if (value instanceof String) {
                        String text = (String) value;
                        if (text.length() > 0 && !text.startsWith("LOC_ERR")) {
                            return text;
                        }
                    }
                    return null;
                }
            }
        } catch (Throwable ignored) {
            // 宿主没有这个重载：当作取不到
        }
        return null;
    }

    static int dp(Context context, float value) {
        float density = context.getResources().getDisplayMetrics().density;
        return (int) (value * density + 0.5f);
    }

    static int intOf(Object value, int fallback) {
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }
}
