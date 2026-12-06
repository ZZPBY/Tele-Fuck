package com.tele.fuck.features.impl.qr;

import com.tele.fuck.core.Logs;

import android.content.Context;
import android.util.Log;
import android.util.TypedValue;
import android.widget.TextView;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 已登录状态下「扫一扫」支持从本地相册选图片识别二维码。
 *
 * <p>13.4.4 的 {@code CameraScanActivity} 已经内置了整条本地解码链路：
 * {@code galleryButton} → {@code PhotoAlbumPickerActivity} → {@code tryReadQr(bitmap)}
 * （{@code org/telegram/ui/CameraScanActivity.java:682-760、716}），唯一的开关是
 * {@code needGalleryButton}，而 {@code showAsSheet(..., gallery, ...)} 在二维码登录场景传的是
 * {@code false}（{@code SessionsActivity:1275}、{@code QrShareActivity:364}、
 * {@code NewContactBottomSheet:670}、{@code ActionIntroActivity:739}、
 * {@code BotWebViewContainer:3493} 全部传 false）。</p>
 *
 * <p>所以只做两件事（都不复制宿主的解码逻辑，参考实现那个
 * {@code CameraScanActivity$5#didSelectPhotos} 钩子在 13.4.4 已经过时，照抄会双解码）：</p>
 * <ol>
 *   <li>{@code CameraScanActivity#createView(Context)}（:291）before：
 *       {@code needGalleryButton = true}。必须在 before 做——:630/:675/:682/:388 在
 *       createView 里就根据这个值决定标题文案、加不加相册按钮、按钮怎么排布。</li>
 *   <li>{@code CameraScanActivity#tryReadQr(...)}（:1247，6 参数）after：
 *       {@code needGalleryButton = true} 会让宿主跳过一个校验（:1394-1402 里
 *       {@code TYPE_QR_LOGIN} 不再检查 {@code tg://login?token=} 前缀），
 *       这里补回来：二维码登录场景下不是 login token 就当作「没找到」，
 *       与「原生没开相册按钮」时行为一致。</li>
 * </ol>
 *
 * <p>副作用修正：{@code needGalleryButton == true} 时宿主不再设置中间的大标题
 * （:630-668）和「未找到」提示（:675-679），这里在 createView after 用
 * {@code LocaleController.getString(String)} 把等价文案补回去。</p>
 *
 * <p>注意：{@code showAsSheet} 造出来的是 {@code CameraScanActivity} 的**匿名子类**
 * （{@code CameraScanActivity$1}），所以宿主字段一律用 {@link Hooks#field} 拿到的
 * {@link Field} 直接读写，不按实例类的名字去找。</p>
 */
public final class QrScanLocalFile extends Feature {

    private static final String ID = "qrScanFromLocalFile";

    private static final String CAMERA_SCAN = "org.telegram.ui.CameraScanActivity";
    private static final String CONNECTIONS_MANAGER = "org.telegram.tgnet.ConnectionsManager";
    private static final String REQUEST_DELEGATE = "org.telegram.tgnet.RequestDelegate";
    private static final String ACCEPT_LOGIN_TOKEN = "org.telegram.tgnet.TLRPC$TL_auth_acceptLoginToken";

    /** 宿主常量惰性缓存（安装阶段绝不读取）。 */
    private static final int[] TYPE_MRZ = new int[]{Integer.MIN_VALUE};
    private static final int[] TYPE_QR_LOGIN = new int[]{Integer.MIN_VALUE};

    public QrScanLocalFile() {
        super(ID, "扫码支持选择本地文件", "扫一扫页面可以从相册选图片识别二维码", true, GROUP_UNLOCK, 0, true);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        final Field galleryField = hooks.field(CAMERA_SCAN, "needGalleryButton");
        final Field typeField = hooks.field(CAMERA_SCAN, "currentType");

        // 1) before createView：打开相册按钮（TYPE_QR / TYPE_QR_LOGIN / TYPE_QR_WEB_BOT 都适用）
        if (galleryField != null) {
            try {
                Method createView = hooks.method(CAMERA_SCAN, "createView", Context.class);
                hooks.hook(createView, "tf." + ID + "/createView", chain -> {
                    if (!hooks.on(ID)) {
                        return chain.proceed();
                    }
                    Object self = chain.getThisObject();
                    boolean forced = false;
                    try {
                        forced = forceGalleryButton(hooks, self, galleryField, typeField);
                    } catch (Throwable t) {
                        Logs.w(QrSupport.TAG, "qr gallery button failed: " + t);
                    }
                    Object result = chain.proceed();
                    // 扫码页确实被打开过（区分「没打开扫码页」和「打开了但解不出码」）
                    try {
                        Logs.i(QrSupport.TAG, "scan: page opened type="
                                + readType(typeField, self) + " forcedGallery=" + forced);
                    } catch (Throwable ignored) {
                        // 诊断日志失败不影响扫码
                    }
                    // 扫码登录：把宿主那个 delegate 的 processQr / didFindQr 钩起来，
                    // 这样「有没有提交 token」「提交回什么」都能在日志里看到。
                    try {
                        if (readType(typeField, self) == typeQrLogin(hooks)) {
                            installDelegateProbe(hooks, hooks.get(self, "delegate"));
                        }
                    } catch (Throwable t) {
                        Logs.w(QrSupport.TAG, "scan: delegate probe failed: " + t);
                    }
                    if (forced) {
                        try {
                            restoreMissingTexts(hooks, self, typeField);
                        } catch (Throwable t) {
                            Logs.w(QrSupport.TAG, "qr gallery texts failed: " + t);
                        }
                    }
                    return result;
                });
                count++;
            } catch (Throwable ignored) {
                // 锚点缺失：本功能在宿主上不生效，模块照常工作
            }
        }

        // 2) after tryReadQr：补回宿主因为 needGalleryButton=true 而跳过的 login token 校验
        if (typeField != null) {
            try {
                Method tryReadQr = hooks.anyMethod(CAMERA_SCAN, "tryReadQr", 6);
                hooks.hook(tryReadQr, "tf." + ID + "/tryReadQr", chain -> {
                    Object result = chain.proceed();
                    // 扫码端诊断：宿主到底解出了什么（对排查「扫了没反应」很有用）
                    try {
                        Object decoded = result == null ? null : hooks.get(result, "text");
                        if (decoded instanceof String) {
                            String text = (String) decoded;
                            Logs.i(QrSupport.TAG, "scan: type=" + readType(typeField, chain.getThisObject())
                                    + " decodedLen=" + text.length() + " head=" + headOf(text));
                        }
                    } catch (Throwable ignored) {
                        // 诊断日志失败不影响扫码
                    }
                    if (result == null || !hooks.on(ID)) {
                        return result;
                    }
                    try {
                        if (rejectNonLoginToken(hooks, chain.getThisObject(), result, typeField)) {
                            return null;
                        }
                    } catch (Throwable t) {
                        Logs.w(QrSupport.TAG, "qr gallery validate failed: " + t);
                    }
                    // 相册/图片路径的漏洞：宿主只调 didFindQr，永远不调 processQr，
                    // 于是扫码登录的 acceptLoginToken 根本不会发出（相机路径才会调）。
                    // 这里替宿主补上：先 processQr 提交 token，等它返回后再 didFindQr 呈现结果。
                    try {
                        submitGalleryLoginToken(hooks, chain.getThisObject(), chain.getArg(1), result);
                    } catch (Throwable t) {
                        Logs.w(QrSupport.TAG, "scan: gallery submit failed: " + t);
                    }
                    return result;
                });
                count++;
            } catch (Throwable ignored) {
                // 解码校验拿不到：最坏情况是扫到非登录二维码时宿主弹自己的错误提示
            }
        }

        // 3) 扫描端提交 token 的结果（关键诊断）：钩 sendRequest，遇到 acceptLoginToken 就包一层 delegate
        try {
            if (installAcceptLoginLogger(hooks)) {
                count++;
            }
        } catch (Throwable t) {
            Logs.w(QrSupport.TAG, "scan: accept logger unavailable: " + t);
        }

        // 4) Base64 解码探针：扫描端把 token 还原成字节时到底成功没有
        try {
            Method decode = hooks.method("android.util.Base64", "decode", String.class, int.class);
            hooks.hook(decode, "tf." + ID + "/b64", chain -> {
                Object input = chain.getArg(0);
                Object result;
                try {
                    result = chain.proceed();
                } catch (Throwable t) {
                    int len = input instanceof String ? ((String) input).length() : -1;
                    Logs.w(QrSupport.TAG, "scan: base64 FAILED len=" + len + " · " + t);
                    throw t;
                }
                try {
                    int len = input instanceof String ? ((String) input).length() : -1;
                    if (len >= 30 && len <= 80) {
                        int bytes = result instanceof byte[] ? ((byte[]) result).length : -1;
                        boolean padded = input instanceof String && ((String) input).contains("=");
                        Logs.i(QrSupport.TAG, "scan: base64 ok len=" + len + " bytes=" + bytes
                                + " padded=" + padded);
                    }
                } catch (Throwable ignored) {
                    // 探针失败不影响宿主
                }
                return result;
            });
            count++;
            Logs.d(QrSupport.TAG, "scan: base64 probe hooked");
        } catch (Throwable t) {
            Logs.w(QrSupport.TAG, "scan: base64 probe unavailable: " + t);
        }

        // 5) setDelegate：createView 时 delegate 还是 null（宿主在 showAsSheet 里 addFragment 之后才 set），
        //    所以在这里拿到真正的 delegate 再挂钩子。
        try {
            Method setDelegate = hooks.anyMethod(CAMERA_SCAN, "setDelegate", 1);
            hooks.hook(setDelegate, "tf." + ID + "/setDelegate", chain -> {
                Object result = chain.proceed();
                try {
                    Object activity = chain.getThisObject();
                    if (typeField != null && readType(typeField, activity) == typeQrLogin(hooks)) {
                        installDelegateProbe(hooks, chain.getArg(0));
                    }
                } catch (Throwable t) {
                    Logs.w(QrSupport.TAG, "scan: setDelegate probe failed: " + t);
                }
                return result;
            });
            count++;
        } catch (Throwable t) {
            Logs.w(QrSupport.TAG, "scan: setDelegate hook failed: " + t);
        }

        // 6) acceptLoginToken 请求构造探针：解码成功、真的走到发请求这一步时才会出现
        try {
            Constructor<?> acceptCtor = hooks.ctor("org.telegram.tgnet.TLRPC$TL_auth_acceptLoginToken");
            hooks.hook(acceptCtor, "tf." + ID + "/acceptCtor", chain -> {
                Logs.i(QrSupport.TAG, "scan: accept request created");
                return chain.proceed();
            });
            count++;
        } catch (Throwable t) {
            Logs.w(QrSupport.TAG, "scan: accept ctor probe failed: " + t);
        }

        return count;
    }

    /**
     * 相册（本地图片）扫码登录的补丁。
     *
     * <p>宿主两条路径的差异（{@code CameraScanActivity}）：</p>
     * <ul>
     *   <li>相机：{@code tryReadQr(data,size,...)} → {@code delegate.processQr(...)}
     *       → 发 {@code auth.acceptLoginToken} → 回来后 {@code didFindQr}；</li>
     *   <li>相册：{@code tryReadQr(null,null,0,0,0,bitmap)} → <b>直接</b> {@code didFindQr}，
     *       从不调 {@code processQr}（:716-722、:1036-1042）。</li>
     * </ul>
     *
     * <p>所以从相册扫登录码时 accept 永远发不出去。这里按相机那套补一次：
     * 先 {@code processQr(text, onLoadEnd)}，在 onLoadEnd（UI 线程）里再 {@code didFindQr(text)}，
     * 让 {@code SessionsActivity$6} 的 delegate 能读到 response/error 并弹出「成功授权」。</p>
     *
     * <p>{@code sizeArg == null} 用来区分相册调用（相机调用一定带 Size）。</p>
     */
    private static void submitGalleryLoginToken(Hooks hooks, Object activity, Object sizeArg,
                                                Object qrResult) throws Throwable {
        if (activity == null || sizeArg != null || qrResult == null) {
            return;
        }
        Field typeField = hooks.field(CAMERA_SCAN, "currentType");
        if (typeField == null || readType(typeField, activity) != typeQrLogin(hooks)) {
            return;
        }
        Object text = hooks.get(qrResult, "text");
        if (!(text instanceof String) || !((String) text).startsWith("tg://login?token=")) {
            return;
        }
        Object delegate = hooks.get(activity, "delegate");
        if (delegate == null) {
            Logs.w(QrSupport.TAG, "scan: gallery submit skipped (delegate null)");
            return;
        }
        Object loading = hooks.get(activity, "qrLoading");
        if (loading instanceof Boolean && (Boolean) loading) {
            return; // 相机路径已经提交过
        }
        try {
            hooks.set(activity, "qrLoading", Boolean.TRUE);
        } catch (Throwable ignored) {
            // 字段读写失败不影响提交
        }
        final String link = (String) text;
        final Object target = delegate;
        final Hooks h = hooks;
        Runnable onLoadEnd = new Runnable() {
            @Override
            public void run() {
                try {
                    Logs.i(QrSupport.TAG, "scan: gallery accept done, presenting result");
                    h.call(target, "didFindQr", link);
                } catch (Throwable t) {
                    Logs.w(QrSupport.TAG, "scan: gallery didFindQr failed: " + t);
                }
            }
        };
        Object submitted = hooks.call(delegate, "processQr", link, onLoadEnd);
        Logs.i(QrSupport.TAG, "scan: gallery token submitted, processQr=" + submitted);
    }

    /** 已钩过的 delegate 类（同一个扫码 delegate 可能被复用）。 */
    private static final java.util.Set<String> PROBED_DELEGATES = new java.util.HashSet<>();

    /**
     * 钩住宿主扫码 delegate 的 {@code processQr} / {@code didFindQr}：
     * 前者确认「有没有真的提交 token」，后者能读到 delegate 里的 response / error 字段。
     */
    private static void installDelegateProbe(Hooks hooks, Object delegate) throws Throwable {
        if (delegate == null) {
            return;
        }
        Class<?> cls = delegate.getClass();
        String name = cls.getName();
        Logs.d(QrSupport.TAG, "scan: delegate=" + name);
        synchronized (PROBED_DELEGATES) {
            if (!PROBED_DELEGATES.add(name)) {
                return;
            }
        }
        final String methodName = "processQr";
        final String findName = "didFindQr";
        try {
            hooks.hook(hooks.method(name, methodName, String.class, Runnable.class),
                    "tf." + ID + "/processQr", chain -> {
                        Object link = chain.getArg(0);
                        Logs.i(QrSupport.TAG, "scan: processQr enter len="
                                + (link instanceof String ? ((String) link).length() : -1));
                        try {
                            Object out = chain.proceed();
                            Logs.i(QrSupport.TAG, "scan: processQr returned " + out);
                            return out;
                        } catch (Throwable t) {
                            Logs.e(QrSupport.TAG, "scan: processQr THREW", t);
                            throw t;
                        }
                    });
        } catch (Throwable t) {
            Logs.w(QrSupport.TAG, "scan: processQr hook failed: " + t);
        }
        try {
            hooks.hook(hooks.method(name, findName, String.class),
                    "tf." + ID + "/didFindQr", chain -> {
                        Object out = chain.proceed();
                        try {
                            Object response = hooks.get(chain.getThisObject(), "response");
                            Object error = hooks.get(chain.getThisObject(), "error");
                            Object errorText = error == null ? null : hooks.get(error, "text");
                            Logs.i(QrSupport.TAG, "scan: didFindQr response="
                                    + QrSupport.nameOf(response) + " error=" + errorText);
                        } catch (Throwable ignored) {
                            // 字段读不到不影响流程
                        }
                        return out;
                    });
        } catch (Throwable t) {
            Logs.w(QrSupport.TAG, "scan: didFindQr hook failed: " + t);
        }
    }

    /** 监听 auth.acceptLoginToken 的响应/错误，日志里记成 {@code accept: ...}。 */
    private static boolean installAcceptLoginLogger(Hooks hooks) throws Throwable {
        Class<?> requestDelegate = hooks.cls(REQUEST_DELEGATE);
        boolean hooked = false;
        for (int arity : new int[]{2, 3}) {
            Method method;
            try {
                method = hooks.anyMethod(CONNECTIONS_MANAGER, "sendRequest", arity);
            } catch (Throwable notFound) {
                continue;
            }
            Class<?>[] params = method.getParameterTypes();
            if (params.length < 2
                    || !"org.telegram.tgnet.TLObject".equals(params[0].getName())
                    || params[1] != requestDelegate) {
                continue;
            }
            hooks.hook(method, "tf." + ID + "/accept/" + arity, chain -> {
                Object request = chain.getArg(0);
                if (request == null || !ACCEPT_LOGIN_TOKEN.equals(request.getClass().getName())) {
                    return chain.proceed();
                }
                Object delegate = chain.getArg(1);
                Object proxy = wrapDelegate(hooks, requestDelegate, delegate);
                if (proxy == null) {
                    return chain.proceed();
                }
                try {
                    List<Object> args = new ArrayList<>(chain.getArgs());
                    args.set(1, proxy);
                    return chain.proceed(args.toArray());
                } catch (Throwable t) {
                    return chain.proceed();
                }
            });
            Logs.d(QrSupport.TAG, "scan: sendRequest(" + arity + ") accept-logger hooked");
            hooked = true;
        }
        return hooked;
    }

    private static Object wrapDelegate(final Hooks hooks, Class<?> requestDelegate, final Object original) {
        try {
            return java.lang.reflect.Proxy.newProxyInstance(
                    requestDelegate.getClassLoader(),
                    new Class<?>[]{requestDelegate},
                    (proxy, method, args) -> {
                        if ("run".equals(method.getName()) && args != null && args.length == 2) {
                            try {
                                Object error = args[1];
                                String errorText = error == null ? null
                                        : String.valueOf(hooks.get(error, "text"));
                                Logs.i(QrSupport.TAG, "accept: response="
                                        + QrSupport.nameOf(args[0]) + " error=" + errorText);
                            } catch (Throwable ignored) {
                                // 诊断日志失败不影响原流程
                            }
                            if (original != null) {
                                try {
                                    hooks.call(original, "run", args[0], args[1]);
                                } catch (Throwable t) {
                                    Logs.w(QrSupport.TAG, "accept: delegate failed: " + t);
                                }
                            }
                            return null;
                        }
                        return null;
                    });
        } catch (Throwable t) {
            Logs.w(QrSupport.TAG, "accept: wrap delegate failed: " + t);
            return null;
        }
    }

    /** @return true 表示这次是我们把相册按钮打开的（调用方据此决定是否补文案） */
    private static boolean forceGalleryButton(Hooks hooks, Object activity, Field galleryField, Field typeField) {
        if (activity == null) {
            return false;
        }
        // 调用方已经传了 gallery=true：保持原样
        if (readBoolean(galleryField, activity, false)) {
            return false;
        }
        // 护照 MRZ 扫描没有二维码，也没相册按钮这条路径
        if (readType(typeField, activity) == typeMrz(hooks)) {
            return false;
        }
        // 扫码登录（TYPE_QR_LOGIN）也要能选本地图片：宿主在 needGalleryButton=true 时
        // 只是跳过了 :1397 的前缀校验（下面的 after 钩子会补回来），登录流程本身不受影响。
        try {
            galleryField.setBoolean(activity, true);
        } catch (Throwable t) {
            return false;
        }
        return readBoolean(galleryField, activity, false);
    }

    /**
     * 宿主开了相册按钮后会跳过「非 login token 就不算找到」的校验，
     * 这里补回来，避免把任意二维码当成登录 token 交给调用方（:1394-1402）。
     */
    private static String headOf(String text) {
        if (text == null) {
            return "null";
        }
        return text.length() <= 40 ? text : text.substring(0, 40) + "...";
    }
    private static boolean rejectNonLoginToken(Hooks hooks, Object activity, Object qrResult, Field typeField) {
        if (activity == null || readType(typeField, activity) != typeQrLogin(hooks)) {
            return false;
        }
        Object text = hooks.get(qrResult, "text");
        if (!(text instanceof String)) {
            return false;
        }
        if (((String) text).startsWith("tg://login?token=")) {
            return false;
        }
        hooks.call(activity, "onNoQrFound");
        return true;
    }

    /**
     * 补回宿主在 {@code needGalleryButton == true} 时故意不设置的文案：
     * 中间大标题（:630-668）与「未找到」（:675-679）。
     * 只在原生确实为空时填，绝不覆盖宿主自己设置的文案。
     */
    private static void restoreMissingTexts(Hooks hooks, Object activity, Field typeField) {
        int type = readType(typeField, activity);
        Object title = readObject(hooks.field(CAMERA_SCAN, "titleTextView"), activity);
        if (title instanceof TextView) {
            TextView titleView = (TextView) title;
            if (isEmpty(titleView)) {
                if (type == typeQrLogin(hooks)) {
                    String info = QrSupport.string(hooks, "AuthAnotherClientInfo5");
                    if (info != null) {
                        // 原生文案用 * 包住链接（:639-658 会替换成 span），这里退化成纯文本
                        titleView.setText(info.replace("*", ""));
                        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
                    }
                } else {
                    String scan = QrSupport.string(hooks, "AuthAnotherClientScan");
                    if (scan != null) {
                        titleView.setText(scan);
                    }
                }
            }
        }
        Object notFound = readObject(hooks.field(CAMERA_SCAN, "recognizedMrzView"), activity);
        if (notFound instanceof TextView && isEmpty((TextView) notFound)) {
            String text = QrSupport.string(hooks, "AuthAnotherClientNotFound");
            if (text != null) {
                ((TextView) notFound).setText(text);
            }
        }
    }

    private static boolean readBoolean(Field field, Object target, boolean fallback) {
        if (field == null || target == null) {
            return fallback;
        }
        try {
            return field.getBoolean(target);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static int readType(Field typeField, Object target) {
        if (typeField == null || target == null) {
            return -1;
        }
        try {
            return typeField.getInt(target);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static Object readObject(Field field, Object target) {
        if (field == null || target == null) {
            return null;
        }
        try {
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isEmpty(TextView view) {
        CharSequence text = view.getText();
        return text == null || text.length() == 0;
    }

    private static int typeMrz(Hooks hooks) {
        if (TYPE_MRZ[0] == Integer.MIN_VALUE) {
            TYPE_MRZ[0] = QrSupport.staticInt(hooks, CAMERA_SCAN, "TYPE_MRZ", 0);
        }
        return TYPE_MRZ[0];
    }

    private static int typeQrLogin(Hooks hooks) {
        if (TYPE_QR_LOGIN[0] == Integer.MIN_VALUE) {
            TYPE_QR_LOGIN[0] = QrSupport.staticInt(hooks, CAMERA_SCAN, "TYPE_QR_LOGIN", 2);
        }
        return TYPE_QR_LOGIN[0];
    }
}
