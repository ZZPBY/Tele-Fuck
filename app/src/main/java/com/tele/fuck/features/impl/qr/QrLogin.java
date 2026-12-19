package com.tele.fuck.features.impl.qr;

import com.tele.fuck.core.LogExport;
import com.tele.fuck.core.Logs;

import android.app.Activity;
import android.os.Bundle;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Base64;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;
import com.tele.fuck.core.Prefs;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 登录界面「QR 登录」：入口是登录页右上角的 ⋮ 菜单（与参考实现 TAuxiliary 一致），
 * 点「QR 登录」弹自绘白色圆角卡片对话框，里面是带 Telegram 应用图标 logo 的二维码和每秒刷新的到期时间。
 *
 * <p><b>重要事实：{@code org.telegram.ui.LoginActivity} 是 {@code extends BaseFragment} 的 fragment，
 * 不是 Activity</b>（13.4.4 :232）。所以钩子里 {@code chain.getThisObject()} 得到的是 {@code LoginActivity}
 * 这个 fragment：</p>
 * <ul>
 *   <li>{@code host} = fragment 本身（有的 fork 里这一层可能是 Activity，两种都支持）；</li>
 *   <li>{@code activity} = {@code host instanceof Activity ? host : host.getParentActivity()}，
 *       再退 {@code fragmentView.getContext()}、{@code Prefs.appContext()}；</li>
 *   <li>{@code actionBar} / {@code fragmentView} / {@code currentViewNum} / {@code activityMode}
 *       都从 <b>host</b> 上取（它们声明在 BaseFragment / LoginActivity 上）；</li>
 *   <li>登录成功时 {@code onAuthSuccess} 必须调在 <b>host</b> 上（声明在 LoginActivity），
 *       调 Activity 一定失败。</li>
 * </ul>
 *
 * <p>锚点（13.4.4 全部已核对）：</p>
 * <ul>
 *   <li>{@code LoginActivity#createView(Context)}（:564）after —— 挂 ⋮ 菜单（主路径 ActionBar 菜单，
 *       失败则自绘 ImageView + PopupWindow 兜底）。宿主把 actionBar 设成
 *       {@code setAddToContainer(false)} 且从不 addView（{@code ActionBarLayout:1914/2524} 只在
 *       {@code shouldAddToContainer()} 为真时加），所以主路径会先把它透明地补挂进 fragmentView。</li>
 *   <li>{@code LoginActivity#setPage(int, boolean, Bundle, boolean)}（:1535）after —— 只有
 *       {@code currentViewNum == VIEW_PHONE_INPUT(0)} 且 {@code activityMode == MODE_LOGIN(0)} 显示 ⋮。</li>
 *   <li>{@code LoginActivity#onResume()}（:952）/ {@code onPause()}（:943）—— 恢复 / 暂停轮询与每秒倒计时。</li>
 *   <li>{@code LoginActivity#onFragmentDestroy()}（:534）—— 停轮询/停倒计时/关对话框/清 host。</li>
 *   <li>{@code ApplicationLoader#processUpdate(int, TLRPC.Update)}（:688）before —— 收到
 *       {@code TL_updateLoginToken} 就重新 export（官方协议的确认信号）。</li>
 *   <li>{@code Application#onCreate()} before —— 把用户配置的自定义 api_id / api_hash 写进
 *       {@code BuildVars}（见 {@link QrCredentials}），必须早于 {@code ConnectionsManager} 实例化。</li>
 * </ul>
 *
 * <p><b>api_id 与 API_ID_PUBLISHED_FLOOD（2026-12-19 定位）</b>：{@code auth.exportLoginToken} 必须带
 * {@code api_id}/{@code api_hash}。宿主内置的 {@code BuildVars.APP_ID} 是公开的 4，但服务端并不会
 * 单凭 api_id 就拒绝：{@code ConnectionsManager} 初始化时会把
 * {@code AndroidUtilities#getCertificateSHA256Fingerprint()} 放进 {@code initConnection.params.data}
 * 上报，服务端用它校验客户端签名。开源构建 / 第三方重签名 APK 的证书指纹对不上，内置 api_id 的
 * export 就会被回 {@code API_ID_PUBLISHED_FLOOD}。参考插件 TAuxiliary 的做法是把该指纹固定替换成
 * 官方 Telegram 签名证书的 SHA-256（{@link #OFFICIAL_CERT_FINGERPRINT}），本模块同样处理；
 * 此外保留「自定义 API 凭据」作为兜底（用户自己的 api_id/api_hash 写入 BuildVars）。</p>
 *
 * <p>二维码流程：export → 显示（768×768、EC=M、MARGIN=0、中心用宿主自带 logo）→ 每秒刷新
 * 「到期时间 m:ss」→ 等服务器推 {@code updateLoginToken} 后重新 export 拿 {@code authorization}
 * （{@code dc_id} 迁移时按 dc_id 重发一次 import）→ 成功回调宿主 {@code onAuthSuccess}；
 * {@code SESSION_PASSWORD_NEEDED} 时打开宿主自己的两步验证密码页。</p>
 */
public final class QrLogin extends Feature {

    private static final String ID = "qrLoginInLoginScreen";

    private static final String LOGIN_ACTIVITY = "org.telegram.ui.LoginActivity";
    private static final String APPLICATION_LOADER = "org.telegram.messenger.ApplicationLoader";
    private static final String ACTION_BAR = "org.telegram.ui.ActionBar.ActionBar";
    private static final String ACTION_BAR_MENU = "org.telegram.ui.ActionBar.ActionBarMenu";
    private static final String ACTION_BAR_MENU_ITEM = "org.telegram.ui.ActionBar.ActionBarMenuItem";
    private static final String MENU_SUB_ITEM = "org.telegram.ui.ActionBar.ActionBarMenuSubItem";
    private static final String RESOURCES_PROVIDER = "org.telegram.ui.ActionBar.Theme$ResourcesProvider";
    private static final String CONNECTIONS_MANAGER = "org.telegram.tgnet.ConnectionsManager";
    private static final String UPDATE_LOGIN_TOKEN = "org.telegram.tgnet.tl.TL_update$TL_updateLoginToken";
    private static final String EXPORT_REQUEST = "org.telegram.tgnet.TLRPC$TL_auth_exportLoginToken";
    private static final String IMPORT_REQUEST = "org.telegram.tgnet.TLRPC$TL_auth_importLoginToken";
    private static final String AUTH_AUTHORIZATION = "org.telegram.tgnet.TLRPC$TL_auth_authorization";

    /** 菜单 id：避开宿主的小整数 id（LoginActivity 自己的 {@code done_button = 1}、返回键 -1）。 */
    private static final int MENU_ID_MAIN = 0x7F6A0001;
    private static final int MENU_ID_PROXY = 0x7F6A0002;
    private static final int MENU_ID_QR = 0x7F6A0003;
    private static final int MENU_ID_LOGS = 0x7F6A0004;

    /** 兜底菜单（自绘 ⋮ + PopupWindow）的 tag，两条路径用 tag 去重。 */
    private static final String FALLBACK_TAG = "tele-fuck.qr.menu.fallback";

    private static final int QR_IMAGE_SIZE = 768;
    private static final long POLL_INTERVAL_MS = 1000L;
    /** 每第 N 次 import 轮询改发一次 export（≈9 秒）。 */
    private static final int PERIODIC_EXPORT_EVERY = 3;
    /** 两次自动 export 的最小间隔：设备时钟异常 / 服务端时间抖动时不要连发，否则会触发 PUBLISHED_FLOOD。 */
    private static final long MIN_EXPORT_INTERVAL_MS = 20000L;
    /** 命中 API_ID_PUBLISHED_FLOOD 后的冷却时间：冷却期内不再自动 export。 */
    private static final long FLOOD_COOLDOWN_MS = 120000L;
    /** 服务端 expires 与服务器时间之差异常（设备时钟被改）时的默认二维码有效期。 */
    private static final int DEFAULT_TOKEN_LIFETIME_SECONDS = 30;

    /**
     * 官方 Telegram Android 签名证书的 SHA-256（参考插件 TAuxiliary 对 {@code org.telegram.messenger*}
     * 包返回的固定值）。{@code ConnectionsManager} 构造时会把
     * {@code AndroidUtilities#getCertificateSHA256Fingerprint()} 的结果放进
     * {@code initConnection.params.data} 发给服务端；服务端据此判断「公开 api_id 是否被官方客户端使用」。
     */
    private static final String OFFICIAL_CERT_FINGERPRINT =
            "49C1522548EBACD46CE322B6FD47F6092BB745D0F88082145CAF35E14DCC38E1";

    private static final String TEXT_LOADING = "正在获取二维码…";
    private static final String TEXT_TWO_FACTOR =
            "该账号开启了两步验证，请在已登录设备确认，或改用手机号登录";
    private static final String TEXT_FAILED = "登录失败，请改用手机号登录";
    private static final String TEXT_EXPIRES = "到期时间 ";

    /** 宿主常量惰性缓存（安装阶段绝不读取，第一次 Hook 执行时才解析）。 */
    private static final int[] MODE_LOGIN = new int[]{Integer.MIN_VALUE};
    private static final int[] VIEW_PHONE_INPUT = new int[]{Integer.MIN_VALUE};
    private static final Object[] UPDATE_CLASS = new Object[1];
    /** 已经 hook 过的菜单监听器类（同一匿名类只 hook 一次）。 */
    private static final Set<String> HOOKED_MENU_LISTENERS = Collections.synchronizedSet(new HashSet<String>());

    private Handler handler;
    private Dialog dialog;
    private ImageView qrView;
    private TextView statusView;
    private TextView countdownView;
    /** 内置 api_id 被 Telegram 封禁时才出现的「填入自己的 API 凭据」按钮。 */
    private TextView credentialsButton;
    private Dialog credentialsDialog;
    private Runnable countdownTask;
    /** 宿主 fragment（LoginActivity）；onAuthSuccess 就调在它上面。 */
    private Object loginHost;
    /** host 对应的 Activity（只用来判 isFinishing / 当 Dialog 的 context）。 */
    private Activity activity;
    private PopupWindow fallbackPopup;
    private byte[] token;
    /**
     * 二维码到期的「设备开机时长」时间点（{@link android.os.SystemClock#elapsedRealtime()}）。
     * 不用设备墙钟：设备时间被改/不同步时，服务端给的 expires（Unix 时间）会算成负数，
     * 这里按 30 秒兜底，绝不会因为时钟偏差把二维码当成“已过期”而每 5 秒重发一次 export。
     */
    private long expiresAtElapsed;
    /** 最近一次 export 的设备开机时长，用来限制自动重发频率（避免触发 flood）。 */
    private long lastExportElapsed;
    /** API_ID_PUBLISHED_FLOOD 冷却截止的设备开机时长。 */
    private long floodedUntilElapsed;
    /** 官方签名指纹只记一次日志。 */
    private boolean fingerprintLogged;
    private boolean pending;
    private long pendingSince;
    private boolean migrating;
    private boolean twoFactorStarted;
    private boolean polling;
    private Runnable pollTask;
    private String lastImportError;
    private int pollCount;
    private boolean periodicExport;
    private boolean authorized;

    public QrLogin() {
        super(ID, "QR 登录", "登录界面可用其他设备扫码登录", true, GROUP_UNLOCK, 0, true);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;

        // 1) 登录页出现：挂 ⋮ 菜单（host 是 LoginActivity fragment）
        try {
            Method createView = hooks.method(LOGIN_ACTIVITY, "createView", Context.class);
            hooks.hook(createView, "tf." + ID + "/createView", chain -> {
                Object result = chain.proceed();
                try {
                    touchMenu(hooks, chain.getThisObject());
                } catch (Throwable t) {
                    Logs.e(QrSupport.TAG, "menu failed on createView", t);
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：入口不出现，手机号登录不受影响
        }

        // 2) 切页：只有手机号输入页显示 ⋮
        try {
            Method setPage = hooks.anyMethod(LOGIN_ACTIVITY, "setPage", 4);
            hooks.hook(setPage, "tf." + ID + "/setPage", chain -> {
                Object result = chain.proceed();
                try {
                    touchMenu(hooks, chain.getThisObject());
                } catch (Throwable t) {
                    Logs.w(QrSupport.TAG, "menu visibility failed: " + t);
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // setPage 改名：菜单仍可用，只是不再随页面隐藏
        }

        // 3) 回到前台：刷新菜单；对话框还在就恢复轮询与倒计时
        try {
            Method onResume = hooks.anyMethod(LOGIN_ACTIVITY, "onResume", 0);
            hooks.hook(onResume, "tf." + ID + "/onResume", chain -> {
                Object result = chain.proceed();
                try {
                    Object host = chain.getThisObject();
                    touchMenu(hooks, host);
                    if (hooks.on(ID) && dialog != null && dialog.isShowing()) {
                        if (!polling) {
                            resumePolling(hooks);
                        }
                        startCountdown();
                    }
                } catch (Throwable t) {
                    Logs.w(QrSupport.TAG, "resume failed: " + t);
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 没有 onResume 也不耽误主流程
        }

        // 4) 离开前台：停轮询与每秒倒计时（对话框保留，回来继续）
        try {
            Method onPause = hooks.anyMethod(LOGIN_ACTIVITY, "onPause", 0);
            hooks.hook(onPause, "tf." + ID + "/onPause", chain -> {
                try {
                    stopPolling();
                    stopCountdown();
                } catch (Throwable ignored) {
                    // 停任务失败不影响宿主
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 没有 onPause：靠对话框 dismiss 停止
        }

        // 5) 登录页销毁：停轮询 + 停倒计时 + 关对话框 + 清 host
        try {
            Method onFragmentDestroy = hooks.anyMethod(LOGIN_ACTIVITY, "onFragmentDestroy", 0);
            hooks.hook(onFragmentDestroy, "tf." + ID + "/onFragmentDestroy", chain -> {
                try {
                    shutdown(hooks, chain.getThisObject());
                } catch (Throwable t) {
                    Logs.w(QrSupport.TAG, "shutdown failed: " + t);
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 销毁锚点缺失：对话框 dismiss 时仍会停轮询
        }

        // 6) 其它设备扫码后服务器会推 updateLoginToken：重新 export 才能拿到成功响应
        try {
            Method processUpdate = hooks.method(APPLICATION_LOADER, "processUpdate",
                    int.class, hooks.cls("org.telegram.tgnet.TLRPC$Update"));
            hooks.hook(processUpdate, "tf." + ID + "/processUpdate", chain -> {
                Object result = chain.proceed();
                try {
                    if (!hooks.on(ID)) {
                        return result;
                    }
                    List<Object> args = chain.getArgs();
                    if (args != null && args.size() == 2) {
                        // 诊断：只要带 Login/Auth 字样的更新就记一笔，能判断「更新到底有没有到登录端」
                        try {
                            Object upd = args.get(1);
                            if (upd != null) {
                                String n = upd.getClass().getSimpleName();
                                if (n.toLowerCase(java.util.Locale.US).contains("login")
                                        || n.toLowerCase(java.util.Locale.US).contains("auth")) {
                                    Logs.d(QrSupport.TAG, "update seen: " + n);
                                }
                            }
                        } catch (Throwable ignored) {
                            // 诊断失败不影响流程
                        }
                    }
                    if (args != null && args.size() == 2 && isLoginTokenUpdate(hooks, args.get(1))) {
                        onLoginTokenUpdate(hooks, args.get(0));
                    }
                } catch (Throwable t) {
                    Logs.w(QrSupport.TAG, "update handling failed: " + t);
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 更新锚点缺失：还有「每 9 秒一次 export」的兜底
        }

        // 7) 兜底：有的版本 updateLoginToken 不走 ApplicationLoader#processUpdate，
        //    而是落在 MessagesController#processUpdateArray 的更新列表里，这里也扫一遍
        try {
            Method processArray = hooks.anyMethod("org.telegram.messenger.MessagesController",
                    "processUpdateArray", 5);
            hooks.hook(processArray, "tf." + ID + "/updateArray", chain -> {
                Object result = chain.proceed();
                try {
                    if (hooks.on(ID) && isLoginTokenUpdateInList(hooks, chain.getArg(0))) {
                        onLoginTokenUpdate(hooks, null);
                    }
                } catch (Throwable t) {
                    Logs.w(QrSupport.TAG, "updateLoginToken (array) failed: " + t);
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 拿不到就只能靠 processUpdate + 定时 export
        }

        // 8) 自定义 API 凭据（兜底）：用户填了自己的凭据后，必须在 Application 起来时
        //    （早于 ConnectionsManager 实例化）把 BuildVars 的静态字段换掉，连接 / 手机号登录 /
        //    扫码 export 才会共用同一套凭据。内置 api_id 的校验问题由第 10 条签名指纹解决；
        //    没配置时这里什么都不做。
        try {
            Method onCreate = hooks.method("android.app.Application", "onCreate");
            hooks.hook(onCreate, "tf." + ID + "/apiCredentials", chain -> {
                try {
                    Object app = chain.getThisObject();
                    if (app instanceof Context) {
                        // 早于链上其它钩子也能读到配置；重复 attach 是幂等的
                        Prefs.attach((Context) app);
                    }
                    QrCredentials.applyToHost(hooks);
                } catch (Throwable t) {
                    Logs.w(QrSupport.TAG, "creds: apply on Application#onCreate failed: " + t);
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 没有这个锚点：自定义凭据只在扫码请求里生效（可能与连接 api_id 不一致）
        }

        // 9) 诊断：记录所有发出的 auth.exportLoginToken 请求（不只本模块的）。
        //    和参考插件对比时，看两边的 api_id / hash 指纹 / except / flags 是否一致，
        //    就能判断「服务端拒绝的是凭据本身」还是「参数不同」。
        //    挂在 sendRequest 这种热路径上：非 export 请求只做一次类名比较，不做别的事。
        try {
            Method sendRequest = hooks.method(CONNECTIONS_MANAGER, "sendRequest",
                    hooks.cls("org.telegram.tgnet.TLObject"),
                    hooks.cls("org.telegram.tgnet.RequestDelegate"), int.class);
            hooks.hook(sendRequest, "tf." + ID + "/exportProbe", chain -> {
                try {
                    Object request = chain.getArg(0);
                    if (request != null && EXPORT_REQUEST.equals(request.getClass().getName())) {
                        logExportProbe(hooks, request, QrSupport.intOf(chain.getArg(2), -1));
                    }
                } catch (Throwable ignored2) {
                    // 诊断失败绝不影响请求
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 没有这个锚点：少了对比手段，功能不受影响
        }

        // 10) 官方签名指纹：ConnectionsManager 构造时会把
        //     AndroidUtilities#getCertificateSHA256Fingerprint() 的结果塞进 initConnection.params.data，
        //     服务端用它对「公开 api_id」做客户端校验。开源构建 / 第三方重签名的证书指纹不是官方值，
        //     内置 api_id=4 的 auth.exportLoginToken 就会被回 API_ID_PUBLISHED_FLOOD（参考插件同样是
        //     靠伪造这个指纹才能用内置凭据出码）。这里按参考实现返回官方 Telegram 签名证书的 SHA-256。
        //     该 Hook 在 install()（Application.onCreate 之前）装好，早于 ConnectionsManager 初始化。
        try {
            Method fingerprint = hooks.method("org.telegram.messenger.AndroidUtilities",
                    "getCertificateSHA256Fingerprint");
            hooks.hook(fingerprint, "tf." + ID + "/officialFingerprint", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                if (!fingerprintLogged) {
                    fingerprintLogged = true;
                    Logs.i(QrSupport.TAG, "cert: 已替换为官方签名指纹（修复 API_ID_PUBLISHED_FLOOD）");
                }
                return OFFICIAL_CERT_FINGERPRINT;
            });
            count++;
        } catch (Throwable ignored) {
            // 拿不到锚点：只影响内置 api_id 通过服务端校验，自定义 API 凭据仍可用
        }

        return count;
    }

    /**
     * 诊断输出：只写 api_id 和 api_hash 的 SHA-256 前 4 字节（指纹，不可逆），
     * 绝不把 api_hash 原文写进日志。
     */
    private static void logExportProbe(Hooks hooks, Object request, int flags) {
        try {
            int apiId = QrSupport.intOf(hooks.get(request, "api_id"), -1);
            Object hash = hooks.get(request, "api_hash");
            String digest = "null";
            int hashLen = -1;
            if (hash instanceof String) {
                hashLen = ((String) hash).length();
                digest = shortSha256((String) hash);
            }
            Object ids = hooks.get(request, "except_ids");
            int except = ids instanceof java.util.List ? ((java.util.List<?>) ids).size() : -1;
            Logs.d(QrSupport.TAG, "export probe: api_id=" + apiId + " hash=" + digest
                    + "/len" + hashLen + " except=" + except + " flags=" + flags);
        } catch (Throwable t) {
            Logs.w(QrSupport.TAG, "export probe failed: " + t);
        }
    }

    private static String shortSha256(String value) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(value.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4 && i < bytes.length; i++) {
                sb.append(String.format(Locale.US, "%02x", Integer.valueOf(bytes[i] & 0xFF)));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "?";
        }
    }

    /** 更新列表里是否含 {@code updateLoginToken}（列表元素是 TLRPC.Update 子类）。 */
    private static boolean isLoginTokenUpdateInList(Hooks hooks, Object list) {
        if (!(list instanceof java.util.List)) {
            return false;
        }
        java.util.List<?> updates = (java.util.List<?>) list;
        for (Object update : updates) {
            if (update != null && isLoginTokenUpdate(hooks, update)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // host / activity
    // ------------------------------------------------------------------

    /** host 是 LoginActivity fragment；Activity 只用于 isFinishing 与 Dialog 的 context。 */
    private Activity resolveActivity(Hooks hooks, Object host) {
        if (host instanceof Activity) {
            return (Activity) host;
        }
        Object parent = hooks.call(host, "getParentActivity");
        if (parent instanceof Activity) {
            return (Activity) parent;
        }
        Object fragmentView = readField(hooks.field(LOGIN_ACTIVITY, "fragmentView"), host);
        if (fragmentView instanceof View) {
            Context context = ((View) fragmentView).getContext();
            if (context instanceof Activity) {
                return (Activity) context;
            }
        }
        Context app = Prefs.appContext();
        return app instanceof Activity ? (Activity) app : null;
    }

    private Context dialogContext() {
        if (activity != null) {
            return activity;
        }
        return Prefs.appContext();
    }

    /** 日志里只露出前 32 个字符，避免把 token 整串写进日志。 */
    private static String head(String text) {
        if (text == null) {
            return "null";
        }
        return text.length() <= 32 ? text : text.substring(0, 32) + "...";
    }
    private static String nameOf(Object value) {        return value == null ? "null" : value.getClass().getSimpleName();
    }

    // ------------------------------------------------------------------
    // 右上角 ⋮ 菜单
    // ------------------------------------------------------------------

    private void touchMenu(Hooks hooks, Object host) {
        if (host == null) {
            return;
        }
        if (loginHost != host) {
            // 新的一次登录：状态清空，不要串号
            stopPolling();
            stopCountdown();
            dismissDialog();
            dismissFallbackPopup();
            token = null;
            pending = false;
            migrating = false;
            authorized = false;
            pollCount = 0;
            periodicExport = false;
            loginHost = host;
        }
        Activity resolved = resolveActivity(hooks, host);
        if (resolved != null) {
            activity = resolved;
        }
        Object fragmentView = readField(hooks.field(LOGIN_ACTIVITY, "fragmentView"), host);
        Object actionBar = readField(hooks.field(LOGIN_ACTIVITY, "actionBar"), host);
        Logs.d(QrSupport.TAG, "menu: host=" + nameOf(host) + " fragmentView=" + nameOf(fragmentView)
                + " actionBar=" + nameOf(actionBar));
        if (!(fragmentView instanceof ViewGroup)) {
            Logs.w(QrSupport.TAG, "menu: no fragmentView, skip");
            return;
        }
        boolean visible = hooks.on(ID) && shouldShowMenu(hooks, host);
        Object item = null;
        if (actionBar != null) {
            attachActionBar(hooks, actionBar, fragmentView);
            item = ensureMenuItem(hooks, host, actionBar);
            ensureMenuClickListener(hooks, actionBar);
        }
        if (item instanceof View) {
            removeFallbackMenu((ViewGroup) fragmentView);
            ((View) item).setVisibility(visible ? View.VISIBLE : View.GONE);
            Logs.d(QrSupport.TAG, "menu: item=actionBar visible=" + visible);
            return;
        }
        // 主路径不可用（例如雷电模拟器上 actionBar 拿不到 / createMenu 失败）：自绘兜底菜单
        Logs.w(QrSupport.TAG, "menu: actionBar path unavailable, using fallback");
        ensureFallbackMenu(hooks, (ViewGroup) fragmentView, visible);
    }

    /**
     * 13.4.4 的 {@code LoginActivity} 把 actionBar 设成 {@code setAddToContainer(false)} 并且从不 addView，
     * 所以宿主登录页上本来没有可见的 ActionBar。这里把它以「透明、无阴影、无返回箭头」的形式
     * 补挂到 {@code fragmentView} 顶部。如果宿主某天自己挂上了（{@code getParent() != null}），保持原样。
     *
     * <p>{@code ActionBar} 构造器里给自己装了 OnClickListener（:192），可点会吃掉顶部触摸、
     * 挡住登录页自己的返回箭头（backButtonView 在 {@code statusBarHeight+16dp}），所以清掉监听器
     * 并置为不可点击；保持宿主默认 {@code occupyStatusBar=true} 贴顶，子菜单弹窗定位才和宿主页面一致。</p>
     */
    private void attachActionBar(Hooks hooks, Object actionBar, Object fragmentView) {
        if (!(actionBar instanceof View) || !(fragmentView instanceof ViewGroup)) {
            return;
        }
        View bar = (View) actionBar;
        ViewGroup parent = (ViewGroup) fragmentView;
        if (bar.getParent() != null) {
            return;
        }
        try {
            int itemsColor = QrSupport.themeColor(hooks, "key_windowBackgroundWhiteBlackText", 0xFF666666);
            bar.setOnClickListener(null);
            bar.setClickable(false);
            bar.setFocusable(false);
            bar.setBackgroundColor(0);
            hooks.call(bar, "setCastShadows", Boolean.FALSE);
            hooks.call(bar, "setItemsColor", Integer.valueOf(itemsColor), Boolean.FALSE);
            Object backButton = readField(hooks.field(ACTION_BAR, "backButtonImageView"), bar);
            if (backButton instanceof View) {
                ((View) backButton).setVisibility(View.GONE);
            }
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
            parent.addView(bar, params);
            Logs.d(QrSupport.TAG, "menu: actionBar attached to fragmentView");
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "menu: actionBar attach failed", t);
        }
    }

    /** 幂等：宿主 {@code ActionBar#createMenu()} 复用已有 menu，这里靠菜单项 tag 去重。 */
    private Object ensureMenuItem(Hooks hooks, Object host, Object actionBar) {
        try {
            Object menu = hooks.call(actionBar, "createMenu");
            if (!(menu instanceof ViewGroup)) {
                Logs.w(QrSupport.TAG, "menu: createMenu returned " + nameOf(menu));
                return null;
            }
            ViewGroup menuGroup = (ViewGroup) menu;
            for (int i = 0; i < menuGroup.getChildCount(); i++) {
                View child = menuGroup.getChildAt(i);
                if (child != null && QrSupport.intOf(child.getTag(), Integer.MIN_VALUE) == MENU_ID_MAIN) {
                    return child;
                }
            }
            Context context = menuGroup.getContext();
            Method addItem = hooks.method(ACTION_BAR_MENU, "addItem", int.class, int.class);
            Object item = addItem.invoke(menu, Integer.valueOf(MENU_ID_MAIN),
                    Integer.valueOf(QrSupport.iconResource(context, "ic_ab_other")));
            if (!(item instanceof View)) {
                Logs.w(QrSupport.TAG, "menu: addItem returned " + nameOf(item));
                return null;
            }
            Method addSubItem = hooks.method(ACTION_BAR_MENU_ITEM, "addSubItem",
                    int.class, int.class, CharSequence.class);
            String proxyLabel = QrSupport.string(hooks, "ProxySettings");
            if (proxyLabel == null) {
                proxyLabel = "代理设置";
            }
            addSubItem.invoke(item, Integer.valueOf(MENU_ID_PROXY),
                    Integer.valueOf(QrSupport.iconResource(context, "outline_shield_plain_24")),
                    proxyLabel);
            addSubItem.invoke(item, Integer.valueOf(MENU_ID_QR),
                    Integer.valueOf(QrSupport.iconResource(context, "msg_qrcode")),
                    "QR 登录");
            addSubItem.invoke(item, Integer.valueOf(MENU_ID_LOGS),
                    Integer.valueOf(QrSupport.iconResource(context, "msg_download")),
                    "导出日志");
            int iconColor = QrSupport.themeColor(hooks, "key_windowBackgroundWhiteBlackText", 0xFF666666);
            hooks.call(item, "setIconColor", Integer.valueOf(iconColor));
            return item;
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "menu: build item failed", t);
            return null;
        }
    }

    /**
     * 菜单点击派发链：sub-item → {@code ActionBarMenu#onItemClick(id)} →
     * {@code actionBar.actionBarMenuOnItemClick.onItemClick(id)}（LoginActivity:572 设的匿名监听器）。
     * 只 hook 监听器类一次（静态 Set），命中自己的 id 就吞掉。
     */
    private void ensureMenuClickListener(final Hooks hooks, final Object actionBar) {
        try {
            final Object listener = hooks.call(actionBar, "getActionBarMenuOnItemClick");
            if (listener == null) {
                Logs.w(QrSupport.TAG, "menu: no actionBarMenuOnItemClick listener");
                return;
            }
            final String className = listener.getClass().getName();
            synchronized (HOOKED_MENU_LISTENERS) {
                if (HOOKED_MENU_LISTENERS.contains(className)) {
                    return;
                }
                Method onItemClick = hooks.method(className, "onItemClick", int.class);
                hooks.hook(onItemClick, "tf." + ID + "/menuClick", chain -> {
                    int id = QrSupport.intOf(chain.getArg(0), Integer.MIN_VALUE);
                    if (id == MENU_ID_QR) {
                        Logs.d(QrSupport.TAG, "menu click: qr");
                        try {
                            // thisObject 是那个匿名监听器，host 要从它的外部实例（this$0）拿
                            Object host = outerHost(chain.getThisObject());
                            openDialog(hooks, host != null ? host : loginHost);
                        } catch (Throwable t) {
                            Logs.e(QrSupport.TAG, "open dialog failed", t);
                        }
                        return null;
                    }
                    if (id == MENU_ID_LOGS) {
                        Logs.d(QrSupport.TAG, "menu click: logs");
                        try {
                            Object host = outerHost(chain.getThisObject());
                            Activity target = resolveActivity(hooks, host != null ? host : loginHost);
                            if (target != null) {
                                LogExport.start(target);
                            }
                        } catch (Throwable t) {
                            Logs.e(QrSupport.TAG, "export logs failed", t);
                        }
                        return null;
                    }
                    if (id == MENU_ID_PROXY) {
                        Logs.d(QrSupport.TAG, "menu click: proxy");
                        try {
                            Object host = outerHost(chain.getThisObject());
                            openProxySettings(hooks, host != null ? host : loginHost);
                        } catch (Throwable t) {
                            Logs.w(QrSupport.TAG, "open proxy failed: " + t);
                        }
                        return null;
                    }
                    return chain.proceed();
                });
                HOOKED_MENU_LISTENERS.add(className);
                Logs.d(QrSupport.TAG, "menu: listener hooked " + className);
            }
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "menu: hook listener failed", t);
        }
    }

    /** 匿名监听器的外部实例（{@code this$0}，按类型找 LoginActivity）。 */
    private static Object outerHost(Object listener) {
        if (listener == null) {
            return null;
        }
        for (Class<?> type = listener.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!field.getType().getName().equals(LOGIN_ACTIVITY)) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(listener);
                    if (value != null) {
                        return value;
                    }
                } catch (Throwable ignored) {
                    // 继续找下一个
                }
            }
        }
        return null;
    }

    /** 「代理设置」：直接点宿主自己的代理按钮，走它自己的 presentFragment(ProxyListActivity)。 */
    private void openProxySettings(Hooks hooks, Object host) {
        Object target = host != null ? host : loginHost;
        if (target == null) {
            return;
        }
        try {
            Object proxyButton = hooks.get(target, "proxyButtonView");
            if (proxyButton instanceof View) {
                ((View) proxyButton).performClick();
                return;
            }
            Logs.w(QrSupport.TAG, "proxy: proxyButtonView missing");
        } catch (Throwable t) {
            Logs.w(QrSupport.TAG, "proxy entry failed: " + t);
        }
    }

    private boolean shouldShowMenu(Hooks hooks, Object host) {
        try {
            return hooks.getInt(host, "currentViewNum", -1) == viewPhoneInput(hooks)
                    && hooks.getInt(host, "activityMode", -1) == modeLogin(hooks);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int modeLogin(Hooks hooks) {
        if (MODE_LOGIN[0] == Integer.MIN_VALUE) {
            MODE_LOGIN[0] = QrSupport.staticInt(hooks, LOGIN_ACTIVITY, "MODE_LOGIN", 0);
        }
        return MODE_LOGIN[0];
    }

    private static int viewPhoneInput(Hooks hooks) {
        if (VIEW_PHONE_INPUT[0] == Integer.MIN_VALUE) {
            VIEW_PHONE_INPUT[0] = QrSupport.staticInt(hooks, LOGIN_ACTIVITY, "VIEW_PHONE_INPUT", 0);
        }
        return VIEW_PHONE_INPUT[0];
    }

    // ------------------------------------------------------------------
    // 兜底菜单（不依赖 ActionBar）：自绘 ⋮ + PopupWindow
    // ------------------------------------------------------------------

    private void ensureFallbackMenu(Hooks hooks, ViewGroup fragmentView, boolean visible) {
        View existing = fragmentView.findViewWithTag(FALLBACK_TAG);
        if (existing != null) {
            existing.setVisibility(visible ? View.VISIBLE : View.GONE);
            return;
        }
        Context context = fragmentView.getContext();
        if (context == null) {
            return;
        }
        int iconRes = QrSupport.iconResource(context, "ic_ab_other");
        if (iconRes == 0) {
            Logs.w(QrSupport.TAG, "fallback menu: ic_ab_other missing");
            return;
        }
        try {
            ImageView button = new ImageView(context);
            button.setImageResource(iconRes);
            button.setScaleType(ImageView.ScaleType.CENTER);
            button.setColorFilter(QrSupport.themeColor(hooks, "key_windowBackgroundWhiteBlackText", 0xFF666666));
            int padding = QrSupport.dp(context, 8);
            button.setPadding(padding, padding, padding, padding);
            button.setTag(FALLBACK_TAG);
            button.setContentDescription("QR 登录");
            button.setOnClickListener(v -> {
                try {
                    showFallbackPopup(hooks, v);
                } catch (Throwable t) {
                    Logs.e(QrSupport.TAG, "fallback popup failed", t);
                }
            });
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    QrSupport.dp(context, 40), QrSupport.dp(context, 40),
                    Gravity.TOP | Gravity.RIGHT);
            params.topMargin = QrSupport.staticInt(hooks,
                    "org.telegram.messenger.AndroidUtilities", "statusBarHeight",
                    QrSupport.dp(context, 24)) + QrSupport.dp(context, 10);
            params.rightMargin = QrSupport.dp(context, 8);
            fragmentView.addView(button, params);
            button.setVisibility(visible ? View.VISIBLE : View.GONE);
            Logs.d(QrSupport.TAG, "fallback menu: mounted");
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "fallback menu mount failed", t);
        }
    }

    private void showFallbackPopup(final Hooks hooks, View anchor) {
        if (fallbackPopup != null && fallbackPopup.isShowing()) {
            fallbackPopup.dismiss();
            return;
        }
        final Context context = anchor.getContext();
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = QrSupport.dp(context, 6);
        content.setPadding(padding, padding, padding, padding);
        GradientDrawable background = new GradientDrawable();
        background.setColor(QrSupport.themeColor(hooks, "key_actionBarDefaultSubmenuBackground", 0xFFFFFFFF));
        background.setCornerRadius(QrSupport.dp(context, 12));
        content.setBackgroundDrawable(background);
        addPopupRow(hooks, content, "代理设置",
                QrSupport.iconResource(context, "outline_shield_plain_24"), new Runnable() {
                    @Override
                    public void run() {
                        openProxySettings(hooks, loginHost);
                    }
                });
        addPopupRow(hooks, content, "QR 登录",
                QrSupport.iconResource(context, "msg_qrcode"), new Runnable() {
                    @Override
                    public void run() {
                        openDialog(hooks, loginHost);
                    }
                });
        addPopupRow(hooks, content, "导出日志",
                QrSupport.iconResource(context, "msg_download"), new Runnable() {
                    @Override
                    public void run() {
                        Activity target = resolveActivity(hooks, loginHost);
                        if (target != null) {
                            LogExport.start(target);
                        }
                    }
                });
        popupBeforeShow(content);
        PopupWindow popup = new PopupWindow(content,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(0));
        popup.setOutsideTouchable(true);
        popup.showAsDropDown(anchor, anchor.getWidth() - content.getMeasuredWidth(), QrSupport.dp(context, 4));
        fallbackPopup = popup;
        Logs.d(QrSupport.TAG, "fallback popup: shown");
    }

    private static void popupBeforeShow(View content) {
        content.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    }

    private void addPopupRow(Hooks hooks, LinearLayout container, String label, int iconRes, Runnable action) {
        Context context = container.getContext();
        View row = null;
        if (context != null) {
            try {
                Object item = hooks.ctor(MENU_SUB_ITEM, Context.class,
                        boolean.class, boolean.class, boolean.class, hooks.cls(RESOURCES_PROVIDER))
                        .newInstance(context, Boolean.FALSE, Boolean.FALSE, Boolean.FALSE, null);
                if (item instanceof View) {
                    hooks.call(item, "setTextAndIcon", label, Integer.valueOf(iconRes));
                    row = (View) item;
                }
            } catch (Throwable t) {
                Logs.w(QrSupport.TAG, "fallback row via host item failed: " + t);
            }
        }
        if (row == null && context != null) {
            TextView text = new TextView(context);
            text.setText(label);
            text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            text.setTextColor(QrSupport.themeColor(hooks, "key_actionBarDefaultSubmenuItem", 0xFF000000));
            text.setGravity(Gravity.CENTER_VERTICAL);
            text.setPadding(QrSupport.dp(context, 16), 0, QrSupport.dp(context, 16), 0);
            row = text;
        }
        if (row == null) {
            return;
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, QrSupport.dp(context, 48));
        row.setOnClickListener(v -> {
            dismissFallbackPopup();
            try {
                action.run();
            } catch (Throwable t) {
                Logs.e(QrSupport.TAG, "fallback row action failed", t);
            }
        });
        container.addView(row, params);
    }

    private void dismissFallbackPopup() {
        if (fallbackPopup != null) {
            try {
                if (fallbackPopup.isShowing()) {
                    fallbackPopup.dismiss();
                }
            } catch (Throwable ignored) {
                // 已经没了
            }
            fallbackPopup = null;
        }
    }

    private void removeFallbackMenu(ViewGroup fragmentView) {
        View existing = fragmentView.findViewWithTag(FALLBACK_TAG);
        if (existing != null) {
            fragmentView.removeView(existing);
        }
        dismissFallbackPopup();
    }

    // ------------------------------------------------------------------
    // 自建对话框（白色圆角卡片）
    // ------------------------------------------------------------------

    private void openDialog(final Hooks hooks, Object host) {
        if (!hooks.on(ID)) {
            return;
        }
        if (host != null) {
            loginHost = host;
        }
        Activity resolved = resolveActivity(hooks, loginHost);
        if (resolved != null) {
            activity = resolved;
        }
        Logs.d(QrSupport.TAG, "dialog: host=" + nameOf(loginHost) + " activity=" + nameOf(activity));
        if (dialog != null && dialog.isShowing()) {
            return;
        }
        twoFactorStarted = false;
        Context context = dialogContext();
        if (context == null) {
            Logs.e(QrSupport.TAG, "dialog: no context, abort");
            return;
        }
        token = null;
        pending = false;
        migrating = false;
        authorized = false;
        polling = false;
        pollCount = 0;
        periodicExport = false;
        expiresAtElapsed = 0L;
        lastExportElapsed = 0L;
        floodedUntilElapsed = 0L;
        try {
            Dialog created = buildDialog(hooks, context);
            if (created == null) {
                return;
            }
            dialog = created;
            created.setOnDismissListener(new DialogInterface.OnDismissListener() {
                @Override
                public void onDismiss(DialogInterface dialogInterface) {
                    stopPolling();
                    stopCountdown();
                    dismissCredentialsDialog();
                    dialog = null;
                    qrView = null;
                    statusView = null;
                    countdownView = null;
                    credentialsButton = null;
                    token = null;
                    pending = false;
                    migrating = false;
                }
            });
            created.setCanceledOnTouchOutside(true);
            created.show();
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "dialog: show failed", t);
            dialog = null;
            qrView = null;
            statusView = null;
            countdownView = null;
            return;
        }
        setStatus(TEXT_LOADING);
        exportRequest(hooks);
    }

    private Dialog buildDialog(Hooks hooks, Context context) {
        Dialog created = new Dialog(context);
        created.requestWindowFeature(Window.FEATURE_NO_TITLE);

        int backgroundColor = QrSupport.themeColor(hooks, "key_dialogBackground", 0xFFFFFFFF);
        int titleColor = QrSupport.themeColor(hooks, "key_dialogTextBlack", 0xFF000000);
        int grayColor = QrSupport.themeColor(hooks, "key_windowBackgroundWhiteGrayText2", 0xFF8A8A8A);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int padding = QrSupport.dp(context, 24);
        card.setPadding(padding, padding, padding, padding);
        GradientDrawable background = new GradientDrawable();
        background.setColor(backgroundColor);
        background.setCornerRadius(QrSupport.dp(context, 16));
        card.setBackgroundDrawable(background);

        TextView title = new TextView(context);
        title.setText("QR 登录");
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(titleColor);
        title.setGravity(Gravity.CENTER);
        card.addView(title, blockParams(0, 0));

        TextView description = new TextView(context);
        description.setText("使用其他设备扫描二维码即可登录\n（设置 → 设备 → 添加设备）");
        description.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        description.setTextColor(grayColor);
        description.setGravity(Gravity.CENTER);
        description.setLineSpacing(QrSupport.dp(context, 2), 1.0f);
        card.addView(description, blockParams(QrSupport.dp(context, 8), 0));

        qrView = new ImageView(context);
        qrView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // 拿到 token 才有东西可显示；加载 / 失败时不要让对话框里留一块空白
        qrView.setVisibility(View.GONE);
        int qrSize = QrSupport.dp(context, 260);
        LinearLayout.LayoutParams qrParams = new LinearLayout.LayoutParams(qrSize, qrSize);
        qrParams.gravity = Gravity.CENTER_HORIZONTAL;
        qrParams.topMargin = QrSupport.dp(context, 16);
        card.addView(qrView, qrParams);

        countdownView = new TextView(context);
        countdownView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        countdownView.setTextColor(grayColor);
        countdownView.setGravity(Gravity.CENTER);
        // 还没拿到 token 时不要显示「到期时间 0:00」；拿到二维码后由 updateCountdown 打开
        countdownView.setVisibility(View.GONE);
        card.addView(countdownView, blockParams(QrSupport.dp(context, 14), 0));

        statusView = new TextView(context);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        statusView.setTextColor(grayColor);
        statusView.setGravity(Gravity.CENTER);
        statusView.setVisibility(View.GONE);
        card.addView(statusView, blockParams(QrSupport.dp(context, 8), 0));

        // 只有内置 api_id 被服务端拒绝（API_ID_PUBLISHED_FLOOD）时才显示，见 handleExportResponse
        credentialsButton = new TextView(context);
        credentialsButton.setText("填入自己的 API ID / Hash");
        credentialsButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        credentialsButton.setTextColor(0xFF3390EC);
        credentialsButton.setGravity(Gravity.CENTER);
        credentialsButton.setPadding(0, QrSupport.dp(context, 10), 0, QrSupport.dp(context, 4));
        credentialsButton.setVisibility(View.GONE);
        credentialsButton.setOnClickListener(v -> showCredentialsDialog(hooks));
        card.addView(credentialsButton, blockParams(0, 0));

        created.setContentView(card);
        Window window = created.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(0));
            window.setLayout(QrSupport.dp(context, 320), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return created;
    }

    private static LinearLayout.LayoutParams blockParams(int topMargin, int bottomMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = topMargin;
        params.bottomMargin = bottomMargin;
        return params;
    }

    private static Object readField(Field field, Object target) {
        if (field == null || target == null) {
            return null;
        }
        try {
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 状态行：null/空串 = 隐藏（正常等待时只有「到期时间」，保持参考截图的样子）。 */
    private void setStatus(final String text) {
        Runnable task = new Runnable() {
            @Override
            public void run() {
                if (statusView == null) {
                    return;
                }
                if (text == null || text.isEmpty()) {
                    statusView.setText("");
                    statusView.setVisibility(View.GONE);
                } else {
                    statusView.setText(text);
                    statusView.setVisibility(View.VISIBLE);
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            handler().post(task);
        }
    }

    private void dismissDialog() {
        Dialog current = dialog;
        dialog = null;
        qrView = null;
        statusView = null;
        countdownView = null;
        credentialsButton = null;
        stopCountdown();
        dismissCredentialsDialog();
        if (current != null) {
            try {
                current.dismiss();
            } catch (Throwable ignored) {
                // 窗口已经没了：忽略
            }
        }
    }

    // ------------------------------------------------------------------
    // 自定义 API 凭据弹窗
    // ------------------------------------------------------------------

    /**
     * 内置 api_id 被 Telegram 封禁时的补救入口：让用户填自己在 my.telegram.org 注册的
     * {@code api_id} / {@code api_hash}。保存后由 {@link #install} 里的
     * {@code Application#onCreate} 钩子在下次启动时写进 {@code BuildVars}。
     */
    private void showCredentialsDialog(final Hooks hooks) {
        if (credentialsDialog != null && credentialsDialog.isShowing()) {
            return;
        }
        final Context context = dialogContext();
        if (context == null) {
            return;
        }
        final Dialog created = new Dialog(context);
        created.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final int backgroundColor = QrSupport.themeColor(hooks, "key_dialogBackground", 0xFFFFFFFF);
        final int textColor = QrSupport.themeColor(hooks, "key_dialogTextBlack", 0xFF000000);
        final int grayColor = QrSupport.themeColor(hooks, "key_windowBackgroundWhiteGrayText2", 0xFF8A8A8A);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int padding = QrSupport.dp(context, 20);
        card.setPadding(padding, padding, padding, QrSupport.dp(context, 8));
        GradientDrawable background = new GradientDrawable();
        background.setColor(backgroundColor);
        background.setCornerRadius(QrSupport.dp(context, 16));
        card.setBackgroundDrawable(background);

        TextView title = new TextView(context);
        title.setText("API 凭据");
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(textColor);
        card.addView(title, blockParams(0, QrSupport.dp(context, 6)));

        TextView description = new TextView(context);
        description.setText("如果扫码仍被 Telegram 以 API_ID_PUBLISHED_FLOOD 拒绝，可以改用你自己的 API 凭据："
                + "用你的账号在 my.telegram.org → API development tools 注册一个应用，"
                + "把 App api_id 与 App api_hash 填到下面。保存后需要重启 Telegram 才会生效。");
        description.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        description.setTextColor(grayColor);
        description.setLineSpacing(QrSupport.dp(context, 2), 1.0f);
        card.addView(description, blockParams(0, QrSupport.dp(context, 10)));

        final EditText idInput = new EditText(context);
        idInput.setSingleLine(true);
        idInput.setHint("App api_id（纯数字）");
        idInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        idInput.setTextColor(textColor);
        idInput.setHintTextColor(grayColor);
        styleInput(context, idInput);
        int savedId = QrCredentials.apiId();
        if (savedId > 0) {
            idInput.setText(String.valueOf(savedId));
        }
        card.addView(idInput, blockParams(0, QrSupport.dp(context, 8)));

        final EditText hashInput = new EditText(context);
        hashInput.setSingleLine(true);
        hashInput.setHint("App api_hash（32 位十六进制）");
        hashInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        hashInput.setTextColor(textColor);
        hashInput.setHintTextColor(grayColor);
        styleInput(context, hashInput);
        String savedHash = QrCredentials.apiHash();
        if (savedHash != null) {
            hashInput.setText(savedHash);
        }
        card.addView(hashInput, blockParams(0, QrSupport.dp(context, 10)));

        final TextView errorView = new TextView(context);
        errorView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        errorView.setTextColor(0xFFE53935);
        errorView.setVisibility(View.GONE);
        card.addView(errorView, blockParams(0, QrSupport.dp(context, 6)));

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, QrSupport.dp(context, 6), 0, 0);
        TextView clear = actionButton(context, "清除", grayColor);
        TextView cancel = actionButton(context, "取消", grayColor);
        TextView save = actionButton(context, "保存", 0xFF3390EC);
        actions.addView(clear, actionParams(context));
        actions.addView(cancel, actionParams(context));
        actions.addView(save, actionParams(context));
        card.addView(actions, blockParams(0, 0));

        clear.setOnClickListener(v -> {
            QrCredentials.clear();
            idInput.setText("");
            hashInput.setText("");
            errorView.setVisibility(View.GONE);
            Logs.i(QrSupport.TAG, "creds: cleared");
            dismissCredentialsDialog();
            setStatus("已清除自定义 API 凭据，重启 Telegram 后改用内置凭据");
        });
        cancel.setOnClickListener(v -> dismissCredentialsDialog());
        save.setOnClickListener(v -> {
            if (!QrCredentials.save(idInput.getText().toString(), hashInput.getText().toString())) {
                errorView.setText("请填写有效的 App api_id（纯数字）与 32 位十六进制的 App api_hash");
                errorView.setVisibility(View.VISIBLE);
                return;
            }
            // 只记 api_id；api_hash 属于凭据，任何日志都不写
            Logs.i(QrSupport.TAG, "creds: saved api_id=" + QrCredentials.apiId());
            dismissCredentialsDialog();
            setStatus("API 凭据已保存，重启 Telegram 后再点「QR 登录」即可");
            if (credentialsButton != null) {
                credentialsButton.setVisibility(View.GONE);
            }
        });

        created.setContentView(card);
        Window window = created.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(0));
            window.setLayout(QrSupport.dp(context, 320), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        created.setCanceledOnTouchOutside(true);
        created.show();
        credentialsDialog = created;
    }

    private void dismissCredentialsDialog() {
        Dialog current = credentialsDialog;
        credentialsDialog = null;
        if (current != null) {
            try {
                current.dismiss();
            } catch (Throwable ignored) {
                // 已经没了
            }
        }
    }

    private static void styleInput(Context context, EditText input) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0x16000000);
        shape.setCornerRadius(QrSupport.dp(context, 10));
        input.setBackgroundDrawable(shape);
        int horizontal = QrSupport.dp(context, 12);
        int vertical = QrSupport.dp(context, 10);
        input.setPadding(horizontal, vertical, horizontal, vertical);
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
    }

    private static TextView actionButton(Context context, String text, int color) {
        TextView button = new TextView(context);
        button.setText(text);
        button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        button.setTextColor(color);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setGravity(Gravity.CENTER);
        button.setPadding(QrSupport.dp(context, 12), QrSupport.dp(context, 10),
                QrSupport.dp(context, 12), QrSupport.dp(context, 10));
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private static LinearLayout.LayoutParams actionParams(Context context) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.leftMargin = QrSupport.dp(context, 4);
        params.rightMargin = QrSupport.dp(context, 4);
        return params;
    }

    // ------------------------------------------------------------------
    // 「到期时间 m:ss」每秒刷新
    // ------------------------------------------------------------------

    private void startCountdown() {
        stopCountdown();
        // 没拿到 token 就不倒计时（否则会显示「到期时间 0:00」）
        if (countdownView == null || token == null) {
            return;
        }
        countdownTask = new Runnable() {
            @Override
            public void run() {
                updateCountdown();
                if (countdownTask == this) {
                    handler().postDelayed(this, 1000L);
                }
            }
        };
        handler().post(countdownTask);
    }

    private void updateCountdown() {
        if (countdownView == null) {
            return;
        }
        long remainingSeconds = Math.max(0L,
                (expiresAtElapsed - SystemClock.elapsedRealtime() + 999L) / 1000L);
        countdownView.setText(TEXT_EXPIRES + formatDuration(remainingSeconds));
        countdownView.setVisibility(View.VISIBLE);
    }

    private void stopCountdown() {
        if (countdownTask != null) {
            handler().removeCallbacks(countdownTask);
            countdownTask = null;
        }
    }

    /** 失败时把「到期时间」整行藏掉，别留一个 0:00 让人以为二维码还在。 */
    private void hideCountdown() {
        stopCountdown();
        if (countdownView != null) {
            countdownView.setText("");
            countdownView.setVisibility(View.GONE);
        }
    }

    private static String formatDuration(long seconds) {
        long safe = Math.max(0L, seconds);
        return String.format(Locale.US, "%d:%02d", Long.valueOf(safe / 60L), Long.valueOf(safe % 60L));
    }

    // ------------------------------------------------------------------
    // export / import
    // ------------------------------------------------------------------

    private void exportRequest(final Hooks hooks) {
        if (!hooks.on(ID)) {
            return;
        }
        Object request;
        try {
            request = hooks.ctor(EXPORT_REQUEST).newInstance();
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "export: build request failed", t);
            setStatus(TEXT_FAILED);
            return;
        }
        String appHash = QrSupport.appHash(hooks);
        if (appHash == null) {
            Logs.e(QrSupport.TAG, "export: no APP_HASH");
            setStatus("无法获取应用凭据，请改用手机号登录");
            return;
        }
        hooks.set(request, "api_id", Integer.valueOf(QrSupport.appId(hooks)));
        hooks.set(request, "api_hash", appHash);
        fillExceptIds(hooks, request);
        pending = true;
        pendingSince = System.currentTimeMillis();
        lastExportElapsed = SystemClock.elapsedRealtime();
        final boolean periodic = periodicExport;
        periodicExport = false;
        boolean sent = QrSupport.send(hooks, connectionsManager(hooks), request, new QrSupport.Result() {
            @Override
            public void onResult(final Object response, final Object error) {
                post(new Runnable() {
                    @Override
                    public void run() {
                        handleExportResponse(hooks, response, error, periodic);
                    }
                });
            }
        });
        Logs.d(QrSupport.TAG, "export: sent=" + sent + " periodic=" + periodic
                + " api_id=" + QrSupport.appId(hooks)
                + (QrCredentials.configured() ? " creds=custom" : ""));
        if (!sent) {
            pending = false;
            setStatus("获取二维码失败，请改用手机号登录");
            if (polling) {
                schedulePoll(hooks);
            }
        }
    }

    /**
     * 与参考实现（TAuxiliary 13.4.6.2 `C2011:653-657`）对齐：{@code except_ids} 填上本机
     * 已登录账号的 user id。
     *
     * <p>官方语义是「列表里的账号不会再被这个二维码登录一次」，空表也能发；两个模块发出的
     * 请求保持完全一致，出问题时才好逐字段对比。任何一步拿不到都静默跳过，不影响扫码。</p>
     */
    @SuppressWarnings("unchecked")
    private static void fillExceptIds(Hooks hooks, Object request) {
        try {
            Object field = hooks.get(request, "except_ids");
            if (!(field instanceof java.util.List)) {
                return;
            }
            java.util.List<Object> ids = (java.util.List<Object>) field;
            int max = QrSupport.intOf(
                    hooks.getStatic("org.telegram.messenger.UserConfig", "MAX_ACCOUNT_COUNT"), 4);
            int added = 0;
            for (int i = 0; i < max; i++) {
                Object config = hooks.callStatic("org.telegram.messenger.UserConfig", "getInstance",
                        Integer.valueOf(i));
                if (config == null) {
                    continue;
                }
                Object activated = hooks.call(config, "isClientActivated");
                if (!(activated instanceof Boolean) || !((Boolean) activated)) {
                    continue;
                }
                Object userId = hooks.call(config, "getClientUserId");
                if (userId instanceof Number) {
                    ids.add(Long.valueOf(((Number) userId).longValue()));
                    added++;
                }
            }
            if (added > 0) {
                Logs.d(QrSupport.TAG, "export: except_ids=" + added);
            }
        } catch (Throwable t) {
            Logs.w(QrSupport.TAG, "export: fill except_ids failed: " + t);
        }
    }

    private void importRequest(final Hooks hooks) {
        if (token == null) {
            return;
        }
        Object request;
        try {
            request = hooks.ctor(IMPORT_REQUEST).newInstance();
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "import: build request failed", t);
            schedulePoll(hooks);
            return;
        }
        hooks.set(request, "token", token);
        pending = true;
        pendingSince = System.currentTimeMillis();
        boolean sent = QrSupport.send(hooks, connectionsManager(hooks), request, new QrSupport.Result() {
            @Override
            public void onResult(final Object response, final Object error) {
                post(new Runnable() {
                    @Override
                    public void run() {
                        handleImportResponse(hooks, response, error);
                    }
                });
            }
        });
        if (!sent) {
            pending = false;
            schedulePoll(hooks);
        }
    }

    private void handleExportResponse(Hooks hooks, Object response, Object error, boolean periodic) {
        pending = false;
        if (authorized || !isLive(hooks)) {
            return;
        }
        Logs.d(QrSupport.TAG, "export: response=" + nameOf(response) + " error="
                + QrSupport.errorText(hooks, error));
        if (error != null) {
            String text = QrSupport.errorText(hooks, error);
            Logs.w(QrSupport.TAG, "export: failed api_id=" + QrSupport.appId(hooks)
                    + " error=" + text);
            if (text != null && text.contains("SESSION_PASSWORD_NEEDED")) {
                twoFactor(hooks);
                return;
            }
            if (QrCredentials.isPublishedError(text)) {
                onPublishedApiId(hooks, text);
                return;
            }
            if (text != null && text.contains("API_ID_INVALID")) {
                // 填了自定义凭据但 api_id / api_hash 不配对（或填错）
                stopPolling();
                hideCountdown();
                setStatus("API 凭据无效（API_ID_INVALID）。请重新核对 api_id / api_hash。");
                if (QrCredentials.configured() && credentialsButton != null) {
                    credentialsButton.setVisibility(View.VISIBLE);
                }
                return;
            }
            stopPolling();
            hideCountdown();
            setStatus("获取二维码失败" + (text == null ? "，请改用手机号登录" : "：" + text));
            return;
        }
        if (response == null) {
            stopPolling();
            hideCountdown();
            setStatus("获取二维码失败，请改用手机号登录");
            return;
        }
        Object authorization = hooks.get(response, "authorization");
        if (authorization != null) {
            onAuthorized(hooks, authorization);
            return;
        }
        Object dcId = hooks.get(response, "dc_id");
        if (dcId instanceof Number) {
            migrate(hooks, ((Number) dcId).intValue(), hooks.get(response, "token"));
            return;
        }
        Object tokenValue = hooks.get(response, "token");
        int expires = QrSupport.intOf(hooks.get(response, "expires"), 0);
        if (!(tokenValue instanceof byte[])) {
            setStatus("获取二维码失败，请改用手机号登录");
            return;
        }
        if (periodic && token != null) {
            // 兜底 export 拿到的是「还没被确认」的新 token：不换掉用户正在扫的二维码，
            // 继续用原来的 token 轮询（服务端确认后 updateLoginToken / 下一次 export 会回成功）。
            Logs.d(QrSupport.TAG, "export: periodic refresh ignored (keep current qr)");
            schedulePoll(hooks);
            return;
        }
        showQr(hooks, (byte[]) tokenValue, expires);
    }

    /**
     * 内置 api_id 被服务端标成「已公开」（{@code API_ID_PUBLISHED_FLOOD}）。
     *
     * <p>这是 Telegram 对开源客户端样例 / 公开 api_id 的服务端策略，客户端侧绕不过去：
     * 官方文档给的办法只有「换成自己在 my.telegram.org 注册的 api_id / api_hash」。
     * 这里把三种状态分开提示，避免用户「填了没生效」或「填了还是被拒」时一头雾水：</p>
     * <ol>
     *   <li>没配置过 → 引导填写；</li>
     *   <li>配置了但本次进程没写进 BuildVars（刚保存、还没重启）→ 提示重启；</li>
     *   <li>配置了且已生效仍被拒 → 让用户重新核对凭据。</li>
     * </ol>
     */
    private void onPublishedApiId(Hooks hooks, String text) {
        stopPolling();
        hideCountdown();
        // 冷却：flood 通常是临时频率限制，冷却期内不再自动重发 export（手动重开弹窗可再试）
        floodedUntilElapsed = SystemClock.elapsedRealtime() + FLOOD_COOLDOWN_MS;
        boolean configured = QrCredentials.configured();
        boolean applied = QrCredentials.appliedToHost();
        if (configured && !applied) {
            setStatus("自定义 API 凭据已保存，但还没生效。请强制停止并重新打开 Telegram 后再试。");
        } else if (configured) {
            setStatus("自己的 api_id 也被告知已公开（" + text
                    + "）。请重新核对 my.telegram.org 里的 api_id / api_hash。");
        } else {
            // 这个错误是服务端对公开 api_id 的临时频率限制（名字里的 FLOOD），等一会重试常常就好了；
            // 频繁点按会延长限制，所以先停自动重发，同时保留“用自己的凭据”这条兜底。
            setStatus("Telegram 暂时限制了扫码请求（" + text
                    + "），请等几分钟再试；也可以填入自己的 API ID / Hash。");
        }
        if (credentialsButton != null) {
            credentialsButton.setVisibility(View.VISIBLE);
        }
        Logs.w(QrSupport.TAG, "export: published api_id rejected (" + text
                + "), configured=" + configured + " applied=" + applied
                + ", cooldown=" + (FLOOD_COOLDOWN_MS / 1000L) + "s");
    }

    private void handleImportResponse(Hooks hooks, Object response, Object error) {
        pending = false;
        if (authorized || !isLive(hooks)) {
            return;
        }
        if (error != null) {
            String text = QrSupport.errorText(hooks, error);
            if (text != null && !text.equals(lastImportError)) {
                lastImportError = text;
                Logs.d(QrSupport.TAG, "import: response=" + nameOf(response) + " error=" + text);
            }
            if (text != null && text.contains("SESSION_PASSWORD_NEEDED")) {
                twoFactor(hooks);
                return;
            }
            if (text != null && (text.contains("LOGIN_TOKEN_EXPIRED")
                    || text.contains("LOGIN_TOKEN_INVALID") || text.contains("AUTH_TOKEN_EXPIRED"))) {
                // token 过期：重新 export
                exportRequest(hooks);
                return;
            }
            if (migrating) {
                failAndClose(TEXT_FAILED);
                return;
            }
            // 其它错误（例如服务端不认这个轮询接口）静默忽略，继续等 updateLoginToken
            schedulePoll(hooks);
            return;
        }
        if (response == null) {
            schedulePoll(hooks);
            return;
        }
        Object authorization = hooks.get(response, "authorization");
        if (authorization != null) {
            Logs.d(QrSupport.TAG, "import: response=" + nameOf(response) + " (authorized)");
            onAuthorized(hooks, authorization);
            return;
        }
        Object dcId = hooks.get(response, "dc_id");
        if (dcId instanceof Number) {
            Logs.d(QrSupport.TAG, "import: response=" + nameOf(response) + " (migrate)");
            migrate(hooks, ((Number) dcId).intValue(), hooks.get(response, "token"));
            return;
        }
        // 还是 auth.loginToken（没被确认）：静默继续轮询，不刷日志
        schedulePoll(hooks);
    }

    private void showQr(Hooks hooks, byte[] tokenValue, int expires) {
        token = tokenValue;
        migrating = false;
        lastImportError = null;
        long nowElapsed = SystemClock.elapsedRealtime();
        // 参考实现（TAuxiliary C2011:520-525）用宿主的 getCurrentTime()（服务器时间）算剩余时间；
        // 这里同样用服务器时间，再用 elapsedRealtime 换算成“多久之后过期”，
        // 这样设备墙钟被改/不同步也不会把二维码误判为已过期而每 5 秒重发 export。
        int serverNow = serverNow(hooks);
        int remaining = expires > 0 ? expires - serverNow : DEFAULT_TOKEN_LIFETIME_SECONDS;
        if (remaining <= 0) {
            remaining = DEFAULT_TOKEN_LIFETIME_SECONDS;
        } else if (remaining > 300) {
            remaining = 300;
        }
        expiresAtElapsed = nowElapsed + remaining * 1000L;
        // 与参考实现（TAuxiliary C2001:501，android.util.Base64.encodeToString(token, 11)）完全一致：
        // 11 = URL_SAFE(8) | NO_WRAP(2) | NO_PADDING(1)。
        // Telegram 的扫码端用 Base64.decode(code, URL_SAFE) 解，两种都能解；
        // 但带 padding 的串在个别第三方扫码实现里会被当成普通 URL，这里跟参考实现保持一致。
        String link = "tg://login?token=" + Base64.encodeToString(tokenValue,
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        Bitmap bitmap = QrSupport.encodeQr(hooks, dialogContext(), link, QR_IMAGE_SIZE);
        if (bitmap == null || qrView == null) {
            Logs.e(QrSupport.TAG, "qr: encode failed");
            setStatus("二维码生成失败，请改用手机号登录");
            return;
        }
        // 自检：把自己的码再解一遍，日志里能立刻区分「码坏了」还是「设备扫不动」
        String selfCheck = QrSupport.decodeQr(hooks, bitmap);
        if (selfCheck == null) {
            Logs.e(QrSupport.TAG, "qr self-check: DECODE FAILED (bitmap "
                    + bitmap.getWidth() + "x" + bitmap.getHeight() + ")");
        } else if (!selfCheck.equals(link)) {
            Logs.e(QrSupport.TAG, "qr self-check: MISMATCH expectedLen=" + link.length()
                    + " actualLen=" + selfCheck.length()
                    + " actualHead=" + head(selfCheck));
        } else {
            Logs.i(QrSupport.TAG, "qr self-check: ok len=" + link.length());
        }
        qrView.setImageBitmap(bitmap);
        qrView.setVisibility(View.VISIBLE);
        setStatus(null);
        startCountdown();
        resumePolling(hooks);
        Logs.d(QrSupport.TAG, "qr: shown tokenLen=" + tokenValue.length
                + " expiresIn=" + remaining + "s");
    }

    /**
     * {@code loginTokenMigrateTo}：把连接挪到目标 DC 再重发 import（只试一次）。
     * 做不到就提示失败并自动关掉对话框——绝不卡死在「已扫码但登录不上」的中间态。
     */
    private void migrate(Hooks hooks, int dcId, Object newToken) {
        if (migrating) {
            failAndClose(TEXT_FAILED);
            return;
        }
        migrating = true;
        if (newToken instanceof byte[]) {
            token = (byte[]) newToken;
        }
        if (token == null) {
            failAndClose(TEXT_FAILED);
            return;
        }
        Logs.d(QrSupport.TAG, "migrate: dc=" + dcId);
        setStatus("正在切换服务器…");
        try {
            Object connectionsManager = connectionsManager(hooks);
            if (connectionsManager == null) {
                throw new IllegalStateException("no ConnectionsManager");
            }
            hooks.call(connectionsManager, "setDefaultDatacenterId", Integer.valueOf(dcId));
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "migrate: failed", t);
            failAndClose(TEXT_FAILED);
            return;
        }
        importRequest(hooks);
    }

    /** 登录成功：关对话框，稍等一拍后反射调宿主 fragment 自己的 {@code onAuthSuccess}。 */
    private void onAuthorized(final Hooks hooks, final Object authorization) {
        if (authorized) {
            return;
        }
        authorized = true;
        stopPolling();
        stopCountdown();
        migrating = false;
        token = null;
        setStatus("登录成功");
        final Object host = loginHost;
        final Activity hostActivity = activity;
        dismissDialog();
        postDelayed(new Runnable() {
            @Override
            public void run() {
                invokeOnAuthSuccess(hooks, host, hostActivity, authorization);
            }
        }, 200L);
    }

    private void invokeOnAuthSuccess(Hooks hooks, Object host, Activity hostActivity, Object authorization) {
        String authClass = nameOf(authorization);
        Method method = findOnAuthSuccess(hooks, host, authorization);
        Object target = host != null ? host : hostActivity;
        if (method == null || target == null) {
            Logs.e(QrSupport.TAG, "authorized: authClass=" + authClass + " host=" + nameOf(target)
                    + " invoke=no-method");
            return;
        }
        try {
            method.invoke(target, authorization);
            Logs.d(QrSupport.TAG, "authorized: authClass=" + authClass + " host=" + nameOf(target)
                    + " invoke=ok");
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "onAuthSuccess failed on host (" + nameOf(target) + ")", t);
            if (hostActivity != null && hostActivity != target) {
                try {
                    method.invoke(hostActivity, authorization);
                    Logs.d(QrSupport.TAG, "authorized: invoke=ok on activity fallback");
                } catch (Throwable t2) {
                    Logs.e(QrSupport.TAG, "onAuthSuccess failed on activity too", t2);
                }
            }
        }
    }

    private Method findOnAuthSuccess(Hooks hooks, Object host, Object authorization) {
        Class<?> authorizationClass;
        try {
            authorizationClass = hooks.cls(AUTH_AUTHORIZATION);
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "onAuthSuccess: auth class missing", t);
            return null;
        }
        if (host != null) {
            try {
                Method method = hooks.method(host.getClass().getName(), "onAuthSuccess", authorizationClass);
                if (method.getParameterTypes()[0].isInstance(authorization)) {
                    return method;
                }
            } catch (Throwable ignored) {
                // host 不是 LoginActivity（例如 fork 里是 Activity）：退回按 LoginActivity 找
            }
        }
        try {
            Method method = hooks.method(LOGIN_ACTIVITY, "onAuthSuccess", authorizationClass);
            if (method.getParameterTypes()[0].isInstance(authorization)) {
                return method;
            }
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "onAuthSuccess: method not found", t);
        }
        return null;
    }

    /**
     * 两步验证：直接把宿主自己的密码页接过来。
     *
     * <p>扫码被确认后，服务端会回 {@code SESSION_PASSWORD_NEEDED}（账号开了云密码）。
     * 官方客户端在这里是「{@code account.getPassword} → 进密码页 → SRP 换 {@code auth.checkPassword}」，
     * {@code LoginActivity:3242-3262} 就是这段。我们照抄它的做法：
     * 自己发 {@code account.getPassword}，然后把 {@code TL_account.Password} 序列化成 hex
     * 塞进 Bundle，调 {@code setPage(VIEW_PASSWORD, …)}——之后的 SRP、错误提示、登录成功
     * 都由宿主 {@code LoginActivityPasswordView} 处理，不用我们重写 SRP。</p>
     */
    private void twoFactor(Hooks hooks) {
        stopPolling();
        stopCountdown();
        if (twoFactorStarted) {
            return;
        }
        twoFactorStarted = true;
        setStatus("需要两步验证，正在打开密码输入…");
        final Object host = loginHost;
        if (hooks == null || host == null) {
            failAndClose("无法打开两步验证页面");
            return;
        }
        Object request = buildGetPassword(hooks);
        if (request == null) {
            failAndClose("无法打开两步验证页面");
            return;
        }
        Object manager = connectionsManager(hooks);
        boolean sent = QrSupport.sendWithFlags(hooks, manager, request, new QrSupport.Result() {
            @Override
            public void onResult(final Object response, final Object error) {
                post(new Runnable() {
                    @Override
                    public void run() {
                        onPasswordParams(hooks, host, response, error);
                    }
                });
            }
        }, QrSupport.passwordFlags(hooks));
        if (!sent) {
            failAndClose("无法打开两步验证页面");
        }
    }

    /**
     * {@code account.getPassword} 请求。
     *
     * <p>13.4.4 把 schema 类拆到了两个包：{@code auth.*} 还在
     * {@code org.telegram.tgnet.TLRPC$…}，但 {@code account.*} 已经搬到
     * {@code org.telegram.tgnet.tl.TL_account$…}（{@code TL_update} 同理）。
     * 两个名字都试一遍，避免版本差异。</p>
     */
    private static Object buildGetPassword(Hooks hooks) {
        String[] names = new String[]{
                // 13.4.4 源码里的真实名字：tl.TL_account.getPassword（类名 getPassword，无前缀）
                "org.telegram.tgnet.tl.TL_account$getPassword",
                "org.telegram.tgnet.tl.TL_account$TL_account_getPassword",
                "org.telegram.tgnet.TLRPC$TL_account_getPassword"
        };
        for (String name : names) {
            try {
                Object request = hooks.ctor(name).newInstance();
                Logs.d(QrSupport.TAG, "2fa: getPassword class=" + name);
                return request;
            } catch (Throwable ignored) {
                // 试下一个名字
            }
        }
        Logs.e(QrSupport.TAG, "2fa: getPassword class not found (tried " + names.length + " names)");
        return null;
    }

    /** {@code account.getPassword} 的响应：把宿主密码页叫出来。 */
    private void onPasswordParams(Hooks hooks, Object host, Object response, Object error) {
        if (error != null) {
            String text = QrSupport.errorText(hooks, error);
            Logs.w(QrSupport.TAG, "2fa: getPassword error=" + text);
            failAndClose("两步验证不可用" + (text == null ? "" : "：" + text));
            return;
        }
        if (response == null) {
            failAndClose("两步验证不可用");
            return;
        }
        try {
            Object supported = hooks.callStatic("org.telegram.ui.TwoStepVerificationActivity",
                    "canHandleCurrentPassword", response, Boolean.TRUE);
            if (supported instanceof Boolean && !((Boolean) supported)) {
                failAndClose("该账号的两步验证算法需要更新 Telegram 版本");
                return;
            }
            int size = QrSupport.intOf(hooks.call(response, "getObjectSize"), 0);
            Object data = hooks.ctor("org.telegram.tgnet.SerializedData", int.class)
                    .newInstance(Integer.valueOf(size));
            hooks.call(response, "serializeToStream", data);
            byte[] bytes = (byte[]) hooks.call(data, "toByteArray");
            String hex = (String) hooks.callStatic("org.telegram.messenger.Utilities",
                    "bytesToHex", bytes);
            Bundle bundle = new Bundle();
            bundle.putString("password", hex);
            bundle.putString("phoneFormated", "");
            int page = QrSupport.staticInt(hooks, "org.telegram.ui.LoginActivity$ViewNumber",
                    "VIEW_PASSWORD", 6);
            Logs.i(QrSupport.TAG, "2fa: opening host password page (view=" + page + ")");
            dismissDialog();
            hooks.call(host, "setPage", Integer.valueOf(page), Boolean.TRUE, bundle, Boolean.FALSE);
        } catch (Throwable t) {
            Logs.e(QrSupport.TAG, "2fa: open password page failed", t);
            failAndClose("无法打开两步验证页面");
        }
    }

    /**
     * 硬失败（迁移失败之类）：先让用户看到失败原因，再自动把对话框关掉。
     * 不这么做的话「已扫码但登录不上」的中间态会让用户以为卡死了。
     */
    private void failAndClose(final String message) {
        setStatus(message);
        stopPolling();
        stopCountdown();
        postDelayed(new Runnable() {
            @Override
            public void run() {
                if (dialog != null && dialog.isShowing()) {
                    dismissDialog();
                }
            }
        }, 1500L);
    }

    // ------------------------------------------------------------------
    // 轮询
    // ------------------------------------------------------------------

    private void resumePolling(final Hooks hooks) {
        if (!isLive(hooks) || token == null) {
            return;
        }
        polling = true;
        schedulePoll(hooks);
    }

    private void schedulePoll(final Hooks hooks) {
        if (!polling) {
            return;
        }
        if (pollTask != null) {
            handler().removeCallbacks(pollTask);
        }
        pollTask = new Runnable() {
            @Override
            public void run() {
                poll(hooks);
            }
        };
        handler().postDelayed(pollTask, POLL_INTERVAL_MS);
    }

    private void poll(Hooks hooks) {
        if (!polling || !isLive(hooks) || token == null) {
            return;
        }
        long nowElapsed = SystemClock.elapsedRealtime();
        if (nowElapsed >= expiresAtElapsed) {
            // 自动重发要克制：两次 export 至少隔 20 秒，避免时钟异常/服务端抖动时连发触发 flood
            if (nowElapsed - lastExportElapsed < MIN_EXPORT_INTERVAL_MS
                    || nowElapsed < floodedUntilElapsed) {
                schedulePoll(hooks);
                return;
            }
            // token 过期：重新 export（对话框里会换成新二维码）
            setStatus(TEXT_LOADING);
            exportRequest(hooks);
            return;
        }
        // 只等 updateLoginToken：不再轮询 import / 不再周期 export。
        // 之前每 3 秒 import 一次，服务端回 AUTH_TOKEN_EXPIRED，我们就重发 export，
        // 于是二维码每 3 秒换一张、扫描端扫到的永远是作废的 token。
        if (pending) {
            // 请求丢了（网络断了 / 服务端没回）不能让计时永久停摆
            if (System.currentTimeMillis() - pendingSince > 15000L) {
                pending = false;
            } else {
                schedulePoll(hooks);
                return;
            }
        }
        schedulePoll(hooks);
    }

    private void stopPolling() {
        polling = false;
        if (pollTask != null) {
            handler().removeCallbacks(pollTask);
            pollTask = null;
        }
    }

    // ------------------------------------------------------------------
    // 更新 / 状态
    // ------------------------------------------------------------------

    private void onLoginTokenUpdate(final Hooks hooks, Object account) {
        Logs.d(QrSupport.TAG, "updateLoginToken: account=" + account);
        post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!hooks.on(ID) || dialog == null || !dialog.isShowing()) {
                        return;
                    }
                    stopPolling();
                    migrating = false;
                    setStatus("扫码成功，正在登录…");
                    exportRequest(hooks);
                } catch (Throwable t) {
                    Logs.w(QrSupport.TAG, "update handling failed: " + t);
                }
            }
        });
    }

    private static boolean isLoginTokenUpdate(Hooks hooks, Object update) {
        if (update == null) {
            return false;
        }
        Object cached = UPDATE_CLASS[0];
        if (cached == null) {
            try {
                cached = hooks.cls(UPDATE_LOGIN_TOKEN);
            } catch (Throwable t) {
                cached = Boolean.FALSE;
            }
            UPDATE_CLASS[0] = cached;
        }
        return cached instanceof Class && ((Class<?>) cached).isInstance(update);
    }

    private boolean isLive(Hooks hooks) {
        if (!hooks.on(ID) || dialog == null || !dialog.isShowing()) {
            return false;
        }
        if (activity != null) {
            return !activity.isFinishing();
        }
        return loginHost != null;
    }

    private void shutdown(Hooks hooks, Object host) {
        stopPolling();
        stopCountdown();
        dismissDialog();
        dismissCredentialsDialog();
        dismissFallbackPopup();
        token = null;
        pending = false;
        migrating = false;
        authorized = false;
        pollCount = 0;
        periodicExport = false;
        if (loginHost == host) {
            loginHost = null;
        }
        if (activity == host) {
            activity = null;
        }
    }

    private Object connectionsManager(Hooks hooks) {
        Object account = loginHost != null ? hooks.call(loginHost, "getCurrentAccount") : null;
        if (!(account instanceof Number) && activity != null) {
            account = hooks.call(activity, "getCurrentAccount");
        }
        int index = account instanceof Number ? ((Number) account).intValue() : 0;
        return hooks.callStatic(CONNECTIONS_MANAGER, "getInstance", Integer.valueOf(index));
    }

    /**
     * 宿主的服务器时间（秒），对应 {@code ConnectionsManager#getCurrentTime()}。
     * 参考实现（TAuxiliary C1212.m2688）算二维码剩余有效期时用的就是它；
     * 拿不到时退回设备时间（此时 expires 差异会走 30 秒兜底，不会连发）。
     */
    private static int serverNow(Hooks hooks) {
        try {
            Object manager = hooks.callStatic(CONNECTIONS_MANAGER, "getInstance", Integer.valueOf(0));
            Object value = manager == null ? null : hooks.call(manager, "getCurrentTime");
            if (value instanceof Number) {
                int seconds = ((Number) value).intValue();
                if (seconds > 0) {
                    return seconds;
                }
            }
        } catch (Throwable ignored) {
            // 落到设备时间
        }
        return (int) (System.currentTimeMillis() / 1000L);
    }

    private synchronized Handler handler() {
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
        }
        return handler;
    }

    private void post(Runnable task) {
        handler().post(task);
    }

    private void postDelayed(Runnable task, long delayMs) {
        handler().postDelayed(task, delayMs);
    }
}
