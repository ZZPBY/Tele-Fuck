import com.tele.fuck.TeleFuckModule;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModuleInterface;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ClassInitProbe;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.DialogsActivity;

import android.app.AppComponentFactory;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.ParcelFileDescriptor;

import java.io.FileNotFoundException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JVM test harness for TeleFuckModule.
 *
 * Simulates the libxposed API 102 framework (attachFramework + onPackageReady + hook
 * interception) against fake org.telegram classes with the same signatures as the
 * unminified Telegram 13.4.4 APK. This validates reflection targets, hook wiring and
 * the premium-field forcing logic without an Android device.
 */
public final class TeleFuckHarness {

    private static final Map<Executable, XposedInterface.Hooker> HOOKS = new LinkedHashMap<>();
    private static final List<String> LOGS = new ArrayList<>();
    private static int passed;
    private static int failed;

    /**
     * 功能现在默认全关（只有两个隐藏的二维码功能默认开）。用例验证的是「开启后行为是否正确」，
     * 所以这里把默认值表整体改成 true，再让模块安装。
     */
    private static void enableAllFeaturesForTests() throws Throwable {
        java.lang.reflect.Field field = com.tele.fuck.features.Features.class.getDeclaredField("defaults");
        field.setAccessible(true);
        java.util.Map<String, Boolean> map = new java.util.HashMap<>();
        for (com.tele.fuck.core.Feature feature : com.tele.fuck.features.Features.all()) {
            map.put(feature.id, Boolean.TRUE);
        }
        field.set(null, java.util.Collections.unmodifiableMap(map));
    }

    public static void main(String[] args) throws Throwable {
        enableAllFeaturesForTests();
        TeleFuckModule module = new TeleFuckModule();
        module.attachFramework(new FakeFramework(), () -> {
        });
        module.onPackageReady(new FakeParam("org.telegram.messenger"));

        // ---------------------------------------------------------------- hooks
        Method isPremium = UserConfig.class.getDeclaredMethod("isPremium");
        Method getCurrentUser = UserConfig.class.getDeclaredMethod("getCurrentUser");
        Method setCurrentUser = UserConfig.class.getDeclaredMethod("setCurrentUser", TLRPC.User.class);
        Method checkPremiumSelf = UserConfig.class.getDeclaredMethod(
                "checkPremiumSelf", TLRPC.User.class, TLRPC.User.class);
        Method premiumFeaturesBlocked = MessagesController.class.getDeclaredMethod("premiumFeaturesBlocked");
        Method isSponsoredDisabled = MessagesController.class.getDeclaredMethod("isSponsoredDisabled");
        Method newsFeedAllowed = MessagesController.class.getDeclaredMethod("newsFeedAllowed");
        Method findDefaultDialogFilter = DialogsActivity.class.getDeclaredMethod(
                "findDefaultDialogFilter");
        Method putUser2 = MessagesController.class.getDeclaredMethod(
                "putUser", TLRPC.User.class, boolean.class);
        Method putUser3 = MessagesController.class.getDeclaredMethod(
                "putUser", TLRPC.User.class, boolean.class, boolean.class);

        // 本地会员的 8 条核心 Hook 必须全部装上；其它功能在 JVM 里能装多少算多少
        check("premium hooks installed", HOOKS.size() >= 8, "hooks=" + HOOKS.size());
        // 安装阶段绝不能触发宿主类初始化（否则 Application 未就绪时会把类标成初始化失败，
        // 宿主之后一碰该静态就 NoClassDefFoundError 闪退——13.4.4-2 第一版就是这样崩的）
        check("install phase does not initialize host classes",
                ClassInitProbe.INITIALIZED.isEmpty(),
                "initialized=" + ClassInitProbe.INITIALIZED);
        check("no feature reads host statics during install",
                com.tele.fuck.core.Hooks.staticBlockedCount() == 0,
                "blocked=" + com.tele.fuck.core.Hooks.installWarningsSnapshot());
        checkHook(isPremium, "UserConfig#isPremium");
        checkHook(getCurrentUser, "UserConfig#getCurrentUser");
        checkHook(setCurrentUser, "UserConfig#setCurrentUser");
        checkHook(checkPremiumSelf, "UserConfig#checkPremiumSelf");
        checkHook(premiumFeaturesBlocked, "MessagesController#premiumFeaturesBlocked");
        checkHook(isSponsoredDisabled, "MessagesController#isSponsoredDisabled");
        checkHook(findDefaultDialogFilter, "DialogsActivity#findDefaultDialogFilter");
        checkHook(putUser2, "MessagesController#putUser(2)");
        checkHook(putUser3, "MessagesController#putUser(3)");

        // 公开 api_id 的服务端校验看 initConnection.params.data 里的证书指纹；
        // 模块必须把它替换成官方值，否则 auth.exportLoginToken 会报 API_ID_PUBLISHED_FLOOD。
        Method certificateFingerprint = AndroidUtilities.class.getDeclaredMethod(
                "getCertificateSHA256Fingerprint");
        checkHook(certificateFingerprint, "AndroidUtilities#getCertificateSHA256Fingerprint");
        Object officialFingerprint = call(certificateFingerprint, null);
        check("cert fingerprint replaced with official Telegram value",
                "49C1522548EBACD46CE322B6FD47F6092BB745D0F88082145CAF35E14DCC38E1"
                        .equals(officialFingerprint),
                "got=" + officialFingerprint);

        // ------------------------------------------- putUser: self flag path
        UserConfig config0 = UserConfig.getInstance(0);
        MessagesController controller0 = new MessagesController(0);

        TLRPC.TL_user me = new TLRPC.TL_user();
        me.id = 1001L;
        me.self = true;
        me.premium = false;

        Object result = call(putUser2, controller0, me, Boolean.FALSE);
        check("putUser returns true", Boolean.TRUE.equals(result), String.valueOf(result));
        check("self user forced to premium", me.premium, "premium=" + me.premium);

        // Telegram login also calls setCurrentUser(user) explicitly (LoginActivity).
        call(setCurrentUser, config0, me);
        check("current user stored", config0.getCurrentUser() == me, "currentUser mismatch");
        check("isPremium() sees premium", config0.isPremium(), "isPremium=false");

        // --------------------------------- putUser: other users stay untouched
        TLRPC.TL_user other = new TLRPC.TL_user();
        other.id = 2002L;
        other.self = false;
        other.premium = false;
        call(putUser2, controller0, other, Boolean.FALSE);
        check("other user not modified", !other.premium, "premium=" + other.premium);

        // ---------------------------------------------- flags on the controller
        check("premiumFeaturesBlocked -> false",
                Boolean.FALSE.equals(call(premiumFeaturesBlocked, controller0)),
                "expected FALSE");
        check("isSponsoredDisabled -> true",
                Boolean.TRUE.equals(call(isSponsoredDisabled, controller0)),
                "expected TRUE");

        // -------------------------------------------------- 隐藏「新闻」底栏
        check("newsFeedAllowed hook -> false",
                Boolean.FALSE.equals(call(newsFeedAllowed, controller0)),
                "expected FALSE");
        com.tele.fuck.core.Prefs.setBoolean("hideNewsTab", false);
        check("newsFeedAllowed native when switch off",
                Boolean.TRUE.equals(call(newsFeedAllowed, controller0)),
                "expected TRUE");
        com.tele.fuck.core.Prefs.setBoolean("hideNewsTab", true);

        // ------------------------- 去除「所有」长按菜单的「显示未读」
        DialogsActivity dialogs = new DialogsActivity();
        check("All tab menu: Show Unread hidden when switch on",
                call(findDefaultDialogFilter, dialogs) == null,
                "expected NULL");
        com.tele.fuck.core.Prefs.setBoolean("removeShowUnreadOption", false);
        check("All tab menu: Show Unread native when switch off",
                call(findDefaultDialogFilter, dialogs) != null,
                "expected a value");
        com.tele.fuck.core.Prefs.setBoolean("removeShowUnreadOption", true);

        // ---------------------------------------- 二维码：自定义 API 凭据校验
        check("creds: valid api id", com.tele.fuck.features.impl.qr.QrCredentials.isValidApiId(1234567),
                "1234567");
        check("creds: rejects non-positive api id",
                !com.tele.fuck.features.impl.qr.QrCredentials.isValidApiId(0)
                        && !com.tele.fuck.features.impl.qr.QrCredentials.isValidApiId(-5),
                "0/-5");
        check("creds: valid api hash",
                com.tele.fuck.features.impl.qr.QrCredentials.isValidApiHash("014b35b6184100b085b0d0572f9b5103"),
                "32 hex");
        check("creds: rejects bad api hash",
                !com.tele.fuck.features.impl.qr.QrCredentials.isValidApiHash(null)
                        && !com.tele.fuck.features.impl.qr.QrCredentials.isValidApiHash("")
                        && !com.tele.fuck.features.impl.qr.QrCredentials.isValidApiHash("014b35b6")
                        && !com.tele.fuck.features.impl.qr.QrCredentials.isValidApiHash(
                        "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz"),
                "null/empty/short/非 hex");
        check("creds: parse trims whitespace",
                com.tele.fuck.features.impl.qr.QrCredentials.parseInt("  12345 \n") == 12345,
                "parse");
        check("creds: normalize removes whitespace",
                "014b35b6184100b085b0d0572f9b5103".equals(
                        com.tele.fuck.features.impl.qr.QrCredentials.normalizeHash(
                                " 014b35b6 184100b085b0d0572f9b5103\n")),
                "normalize");
        check("creds: rejects invalid save",
                !com.tele.fuck.features.impl.qr.QrCredentials.save("0", "014b35b6184100b085b0d0572f9b5103")
                        && !com.tele.fuck.features.impl.qr.QrCredentials.save("12345", "not-a-hash"),
                "save");
        check("creds: recognises API_ID_PUBLISHED_FLOOD",
                com.tele.fuck.features.impl.qr.QrCredentials.isPublishedError("API_ID_PUBLISHED_FLOOD")
                        && !com.tele.fuck.features.impl.qr.QrCredentials.isPublishedError("API_ID_INVALID")
                        && !com.tele.fuck.features.impl.qr.QrCredentials.isPublishedError(null),
                "classify");

        // ------------------------------------------ isPremium hook is absolute
        check("isPremium hook -> true on empty account",
                Boolean.TRUE.equals(call(isPremium, UserConfig.getInstance(2))),
                "expected TRUE");
        check("version log reports supported range",
                containsLog("Telegram 13.4.4 (module supports 13.2.1+)"),
                "logs=" + LOGS);

        // ------------------------------------------- getCurrentUser forces field
        UserConfig config1 = UserConfig.getInstance(1);
        TLRPC.TL_user plain = new TLRPC.TL_user();
        plain.id = 77L;
        plain.premium = false;
        config1.setCurrentUser(plain); // direct call: no hook involved
        check("direct setCurrentUser keeps premium=false", !plain.premium, "premium=" + plain.premium);

        TLRPC.User fetched = (TLRPC.User) call(getCurrentUser, config1);
        check("getCurrentUser forces premium", fetched.premium, "premium=" + fetched.premium);

        // ------------------------------------------- setCurrentUser hook (login)
        TLRPC.TL_user loginUser = new TLRPC.TL_user();
        loginUser.id = 88L;
        loginUser.premium = false;
        call(setCurrentUser, config1, loginUser);
        check("setCurrentUser forces premium", loginUser.premium, "premium=" + loginUser.premium);

        // ------------------------------------------- checkPremiumSelf hook
        TLRPC.TL_user oldUser = new TLRPC.TL_user();
        oldUser.id = 88L;
        oldUser.premium = true;
        TLRPC.TL_user newUser = new TLRPC.TL_user();
        newUser.id = 88L;
        newUser.premium = false;
        call(checkPremiumSelf, config1, oldUser, newUser);
        check("checkPremiumSelf forces new user", newUser.premium, "premium=" + newUser.premium);

        // ------------------------- putUser: clientUserId match (self=false edge)
        UserConfig config3 = UserConfig.getInstance(3);
        config3.clientUserId = 444L;
        MessagesController controller3 = new MessagesController(3);
        TLRPC.TL_user byId = new TLRPC.TL_user();
        byId.id = 444L;
        byId.self = false;
        byId.premium = false;
        call(putUser2, controller3, byId, Boolean.FALSE);
        check("clientUserId match forces premium", byId.premium, "premium=" + byId.premium);
        check("clientUserId match stored as current user", config3.getCurrentUser() == byId,
                "currentUser mismatch");

        // ---------------------------------- putUser(3 args) path (putUser delegates)
        TLRPC.TL_user me3 = new TLRPC.TL_user();
        me3.id = 5005L;
        me3.self = true;
        me3.premium = false;
        call(putUser3, controller0, me3, Boolean.FALSE, Boolean.TRUE);
        check("putUser(3) forces premium", me3.premium, "premium=" + me3.premium);

        // ------------------------------------------- idempotent / package filter
        int hookCount = HOOKS.size();
        module.onPackageReady(new FakeParam("org.telegram.messenger"));
        check("second onPackageReady does not double-hook", HOOKS.size() == hookCount,
                "hooks=" + HOOKS.size());

        TeleFuckModule foreignModule = new TeleFuckModule();
        foreignModule.attachFramework(new FakeFramework(), () -> {
        });
        foreignModule.onPackageReady(new FakeParam("com.example.other"));
        check("non-Telegram package ignored", HOOKS.size() == hookCount, "hooks=" + HOOKS.size());

        System.out.println();
        System.out.println("RESULT: passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ---------------------------------------------------------------------
    // Assertions and hook invocation
    // ---------------------------------------------------------------------

    private static void check(String name, boolean condition, String detail) {
        if (condition) {
            passed++;
            System.out.println("PASS  " + name);
        } else {
            failed++;
            System.out.println("FAIL  " + name + " (" + detail + ")");
        }
    }

    private static void checkHook(Method method, String label) {
        check("hook exists: " + label, HOOKS.containsKey(method), "missing");
    }

    private static boolean containsLog(String needle) {
        for (String line : LOGS) {
            if (line.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static Object call(Method method, Object thisObject, Object... args) throws Throwable {
        XposedInterface.Hooker hooker = HOOKS.get(method);
        if (hooker == null) {
            throw new IllegalStateException("no hook registered for " + method);
        }
        return hooker.intercept(new FakeChain(method, thisObject, args));
    }

    // ---------------------------------------------------------------------
    // Fake framework
    // ---------------------------------------------------------------------

    private static final class FakeFramework implements XposedInterface {

        @Override
        public String getFrameworkName() {
            return "TeleFuckHarness";
        }

        @Override
        public String getFrameworkVersion() {
            return "1.0.0";
        }

        @Override
        public long getFrameworkVersionCode() {
            return 1L;
        }

        @Override
        public long getFrameworkProperties() {
            return 0L;
        }

        @Override
        public HookBuilder hook(Executable origin) {
            return new Builder(origin);
        }

        @Override
        public HookBuilder hookClassInitializer(Class<?> origin) {
            throw new UnsupportedOperationException("not used by this module");
        }

        @Override
        public boolean deoptimize(Executable executable) {
            return true;
        }

        @Override
        public Invoker<?, Method> getInvoker(Method method) {
            return null;
        }

        @Override
        public <T> CtorInvoker<T> getInvoker(Constructor<T> constructor) {
            return null;
        }

        @Override
        public void log(int priority, String tag, String msg) {
            LOGS.add(tag + ": " + msg);
            System.out.println("  [framework] " + tag + ": " + msg);
        }

        @Override
        public void log(int priority, String tag, String msg, Throwable tr) {
            log(priority, tag, msg);
            if (tr != null) {
                System.out.println("  [framework] throwable: " + tr);
            }
        }

        @Override
        public ApplicationInfo getModuleApplicationInfo() {
            return null;
        }

        @Override
        public SharedPreferences getRemotePreferences(String group) {
            return null;
        }

        @Override
        public String[] listRemoteFiles() {
            return new String[0];
        }

        @Override
        public ParcelFileDescriptor openRemoteFile(String name) throws FileNotFoundException {
            throw new FileNotFoundException(name);
        }
    }

    private static final class Builder implements XposedInterface.HookBuilder {

        private final Executable origin;
        private int priority = XposedInterface.PRIORITY_DEFAULT;
        private XposedInterface.ExceptionMode mode = XposedInterface.ExceptionMode.DEFAULT;
        private String id;

        Builder(Executable origin) {
            this.origin = origin;
        }

        @Override
        public XposedInterface.HookBuilder setPriority(int priority) {
            this.priority = priority;
            return this;
        }

        @Override
        public XposedInterface.HookBuilder setExceptionMode(XposedInterface.ExceptionMode mode) {
            this.mode = mode;
            return this;
        }

        @Override
        public XposedInterface.HookBuilder setId(String id) {
            this.id = id;
            return this;
        }

        @Override
        public XposedInterface.HookHandle intercept(XposedInterface.Hooker hooker) {
            HOOKS.put(origin, hooker);
            return new Handle(origin, id);
        }
    }

    private static final class Handle implements XposedInterface.HookHandle {

        private final Executable executable;
        private final String id;

        Handle(Executable executable, String id) {
            this.executable = executable;
            this.id = id;
        }

        @Override
        public Executable getExecutable() {
            return executable;
        }

        @Override
        public void unhook() {
            HOOKS.remove(executable);
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public XposedInterface.HookHandle replaceHook(XposedInterface.Hooker hooker) {
            HOOKS.put(executable, hooker);
            return this;
        }
    }

    private static final class FakeChain implements XposedInterface.Chain {

        private final Method method;
        private final Object thisObject;
        private final Object[] args;

        FakeChain(Method method, Object thisObject, Object[] args) {
            this.method = method;
            this.thisObject = thisObject;
            this.args = args == null ? new Object[0] : args;
        }

        @Override
        public Executable getExecutable() {
            return method;
        }

        @Override
        public Object getThisObject() {
            return thisObject;
        }

        @Override
        public List<Object> getArgs() {
            return new ArrayList<>(Arrays.asList(args));
        }

        @Override
        public Object getArg(int index) {
            return args[index];
        }

        @Override
        public Object proceed() throws Throwable {
            return invokeOriginal(thisObject, args);
        }

        @Override
        public Object proceed(Object[] arguments) throws Throwable {
            return invokeOriginal(thisObject, arguments);
        }

        @Override
        public Object proceedWith(Object receiver) throws Throwable {
            return invokeOriginal(receiver, args);
        }

        @Override
        public Object proceedWith(Object receiver, Object[] arguments) throws Throwable {
            return invokeOriginal(receiver, arguments);
        }

        private Object invokeOriginal(Object receiver, Object[] arguments) throws Throwable {
            method.setAccessible(true);
            try {
                return method.invoke(receiver, arguments);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
    }

    private static final class FakeParam implements XposedModuleInterface.PackageReadyParam {

        private final String packageName;

        FakeParam(String packageName) {
            this.packageName = packageName;
        }

        @Override
        public String getPackageName() {
            return packageName;
        }

        @Override
        public ApplicationInfo getApplicationInfo() {
            return null;
        }

        @Override
        public boolean isFirstPackage() {
            return true;
        }

        @Override
        public ClassLoader getDefaultClassLoader() {
            return TeleFuckHarness.class.getClassLoader();
        }

        @Override
        public ClassLoader getClassLoader() {
            return TeleFuckHarness.class.getClassLoader();
        }

        @Override
        public AppComponentFactory getAppComponentFactory() {
            return null;
        }
    }
}
