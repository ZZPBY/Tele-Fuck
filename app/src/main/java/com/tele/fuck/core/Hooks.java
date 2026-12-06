package com.tele.fuck.core;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.github.libxposed.api.XposedInterface;

/**
 * 每个功能拿到的反射 / Hook 工具集。
 *
 * <p>把 libxposed API 102 里比较啰嗦的部分包一层，让功能实现只关心「钩谁、怎么改」：
 * 类查找、方法/字段解析（含私有与继承链）、Hook 安装、原方法重放、开关读取。</p>
 *
 * <p>约定：功能在安装时**总是**装 Hook，是否生效在 Hook 内部用 {@link #on(String)}
 * 实时判断。这样用户改开关立刻生效，不需要重启 Telegram。</p>
 */
public final class Hooks {

    /** 拦截动作：返回 {@code chain.proceed()} 表示继续原方法，返回其它值表示替换返回值。 */
    public interface Action {
        Object run(XposedInterface.Chain chain) throws Throwable;
    }

    private final XposedInterface api;
    private final ClassLoader classLoader;
    private final Map<String, Boolean> defaults;
    private final Map<String, Class<?>> classCache = new ConcurrentHashMap<>();
    private final Map<String, Field> fieldCache = new ConcurrentHashMap<>();

    /**
     * 安装阶段标记：为 true 时禁止一切宿主静态访问。
     *
     * <p>原因（真实事故）：{@code onPackageLoaded} 阶段 Application 还没创建，
     * 此时读 {@code Theme.chat_adminPaint} 会触发 {@code Theme.<clinit>}，
     * 而它的静态初始化要用 {@code ApplicationLoader.applicationContext} → NPE →
     * 该异常被 JVM 记成「类初始化失败」，之后宿主任何地方用到 Theme 都会抛
     * {@code NoClassDefFoundError} 直接闪退。所以安装期一律不碰宿主静态成员，
     * 需要静态常量时在 Hook 内部惰性读取。</p>
     */
    private volatile boolean installPhase;
    /** 待上报的记录（入口在安装结束时取走并打日志）。 */
    private static final List<String> INSTALL_WARNINGS = new ArrayList<>();
    /** 全量记录（永不清空，供测试断言安装期没有静态访问）。 */
    private static final List<String> ALL_WARNINGS = new ArrayList<>();
    private static volatile int staticBlockedTotal;

    public Hooks(XposedInterface api, ClassLoader classLoader, Map<String, Boolean> defaults) {
        this.api = api;
        this.classLoader = classLoader;
        this.defaults = defaults;
    }

    public void enterInstallPhase() {
        installPhase = true;
    }

    public void leaveInstallPhase() {
        installPhase = false;
    }

    /** 取出并清空安装期被拦下的静态访问记录（交给入口统一打日志）。 */
    public static List<String> drainInstallWarnings() {
        synchronized (INSTALL_WARNINGS) {
            List<String> copy = new ArrayList<>(INSTALL_WARNINGS);
            INSTALL_WARNINGS.clear();
            return copy;
        }
    }

    /** 安装期被拦下的静态访问累计次数（只增不减，供自检/测试断言为 0）。 */
    public static int staticBlockedCount() {
        return staticBlockedTotal;
    }

    /** 全部安装期静态访问记录（不清空，供自检/测试打印）。 */
    public static List<String> installWarningsSnapshot() {
        synchronized (INSTALL_WARNINGS) {
            return new ArrayList<>(ALL_WARNINGS);
        }
    }

    private boolean blockStaticAccess(String className, String member) {
        if (!installPhase) {
            return false;
        }
        staticBlockedTotal++;
        String message = "blocked static access during install: " + className + "#" + member;
        synchronized (INSTALL_WARNINGS) {
            if (!INSTALL_WARNINGS.contains(message)) {
                INSTALL_WARNINGS.add(message);
            }
            ALL_WARNINGS.add(message);
        }
        return true;
    }

    public ClassLoader classLoader() {
        return classLoader;
    }

    // ------------------------------------------------------------------
    // 开关
    // ------------------------------------------------------------------

    /** 读该功能的当前开关值（用注册表里的默认值）。 */
    public boolean on(String featureId) {
        Boolean def = defaults.get(featureId);
        return Prefs.on(featureId, def != null && def);
    }

    // ------------------------------------------------------------------
    // 类 / 成员查找
    // ------------------------------------------------------------------

    public Class<?> cls(String name) throws Throwable {
        Class<?> cached = classCache.get(name);
        if (cached != null) {
            return cached;
        }
        Class<?> found = Class.forName(name, false, classLoader);
        classCache.put(name, found);
        return found;
    }

    /** 精确签名的方法；找不到抛 {@link NoSuchMethodException}。 */
    public Method method(String className, String methodName, Class<?>... params) throws Throwable {
        Method method = cls(className).getDeclaredMethod(methodName, params);
        method.setAccessible(true);
        return method;
    }

    /** 同名方法里第一个参数个数匹配的（跨继承链）；用于签名易变的锚点。 */
    public Method anyMethod(String className, String methodName, int paramCount) throws Throwable {
        for (Method method : methods(className, methodName)) {
            if (paramCount < 0 || method.getParameterTypes().length == paramCount) {
                return method;
            }
        }
        throw new NoSuchMethodException(className + "#" + methodName + "/" + paramCount);
    }

    /** 同名方法的全部重载（含继承链上声明的）。 */
    public List<Method> methods(String className, String methodName) throws Throwable {
        List<Method> result = new ArrayList<>();
        for (Class<?> type = cls(className); type != null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.getName().equals(methodName) && !method.isSynthetic()) {
                    method.setAccessible(true);
                    result.add(method);
                }
            }
        }
        return result;
    }

    public Constructor<?> ctor(String className, Class<?>... params) throws Throwable {
        Constructor<?> ctor = cls(className).getDeclaredConstructor(params);
        ctor.setAccessible(true);
        return ctor;
    }

    public List<Constructor<?>> ctors(String className) throws Throwable {
        List<Constructor<?>> result = new ArrayList<>();
        for (Constructor<?> ctor : cls(className).getDeclaredConstructors()) {
            if (!ctor.isSynthetic()) {
                ctor.setAccessible(true);
                result.add(ctor);
            }
        }
        return result;
    }

    /** 按名字找字段，沿继承链；找不到返回 null。 */
    public Field field(String className, String fieldName) {
        String key = className + "#" + fieldName;
        Field cached = fieldCache.get(key);
        if (cached != null) {
            return cached;
        }
        try {
            for (Class<?> type = cls(className); type != null; type = type.getSuperclass()) {
                try {
                    Field field = type.getDeclaredField(fieldName);
                    field.setAccessible(true);
                    fieldCache.put(key, field);
                    return field;
                } catch (NoSuchFieldException ignored) {
                    // 继续往父类找
                }
            }
        } catch (Throwable ignored) {
            // 类不存在
        }
        return null;
    }

    public Object get(Object target, String fieldName) {
        if (target == null) {
            return null;
        }
        Field field = field(target.getClass().getName(), fieldName);
        if (field == null) {
            field = field(target.getClass().getName(), fieldName);
        }
        if (field == null) {
            return null;
        }
        try {
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public boolean getBool(Object target, String fieldName) {
        Field field = target == null ? null : field(target.getClass().getName(), fieldName);
        if (field == null) {
            return false;
        }
        try {
            return field.getBoolean(target);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public int getInt(Object target, String fieldName, int def) {
        Field field = target == null ? null : field(target.getClass().getName(), fieldName);
        if (field == null) {
            return def;
        }
        try {
            return field.getInt(target);
        } catch (Throwable ignored) {
            return def;
        }
    }

    public void set(Object target, String fieldName, Object value) {
        Field field = target == null ? null : field(target.getClass().getName(), fieldName);
        if (field == null) {
            return;
        }
        try {
            field.set(target, value);
        } catch (Throwable ignored) {
            // 写失败不影响主流程
        }
    }

    public void setBool(Object target, String fieldName, boolean value) {
        Field field = target == null ? null : field(target.getClass().getName(), fieldName);
        if (field == null) {
            return;
        }
        try {
            field.setBoolean(target, value);
        } catch (Throwable ignored) {
            // 写失败不影响主流程
        }
    }

    public void setInt(Object target, String fieldName, int value) {
        Field field = target == null ? null : field(target.getClass().getName(), fieldName);
        if (field == null) {
            return;
        }
        try {
            field.setInt(target, value);
        } catch (Throwable ignored) {
            // 写失败不影响主流程
        }
    }

    public Object getStatic(String className, String fieldName) {
        if (blockStaticAccess(className, fieldName)) {
            return null;
        }
        Field field = field(className, fieldName);
        if (field == null) {
            return null;
        }
        try {
            return field.get(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public void setStatic(String className, String fieldName, Object value) {
        if (blockStaticAccess(className, fieldName)) {
            return;
        }
        Field field = field(className, fieldName);
        if (field == null) {
            return;
        }
        try {
            field.set(null, value);
        } catch (Throwable ignored) {
            // 写失败忽略
        }
    }

    // ------------------------------------------------------------------
    // 调用
    // ------------------------------------------------------------------

    /** 用反射调一个无参/少参方法（按名字 + 参数个数找）。失败返回 null。 */
    public Object call(Object target, String methodName, Object... args) {
        if (target == null) {
            return null;
        }
        int count = args == null ? 0 : args.length;
        try {
            for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
                for (Method method : type.getDeclaredMethods()) {
                    if (!method.getName().equals(methodName) || method.getParameterTypes().length != count) {
                        continue;
                    }
                    method.setAccessible(true);
                    return method.invoke(target, args);
                }
            }
        } catch (Throwable ignored) {
            // 调用失败按 null 处理
        }
        return null;
    }

    /** 调用静态方法。安装阶段禁止（会触发宿主类初始化）。 */
    public Object callStatic(String className, String methodName, Object... args) {
        if (blockStaticAccess(className, methodName)) {
            return null;
        }
        int count = args == null ? 0 : args.length;
        try {
            for (Method method : cls(className).getDeclaredMethods()) {
                if (!method.getName().equals(methodName) || method.getParameterTypes().length != count) {
                    continue;
                }
                method.setAccessible(true);
                return method.invoke(null, args);
            }
        } catch (Throwable ignored) {
            // 调用失败按 null 处理
        }
        return null;
    }

    /**
     * 重放原方法（跳过本模块的 Hook）。
     * 用于「先拦下来弹确认框、用户点确定后再执行」这类场景：{@code Chain} 不能跨 intercept 保存。
     */
    public Object invoke(Executable executable, Object target, Object... args) throws Throwable {
        if (executable instanceof Method) {
            return api.getInvoker((Method) executable)
                    .setType(XposedInterface.Invoker.Type.ORIGIN)
                    .invoke(target, args);
        }
        if (executable instanceof Constructor) {
            return api.getInvoker((Constructor<?>) executable)
                    .setType(XposedInterface.Invoker.Type.ORIGIN)
                    .newInstance(args);
        }
        throw new IllegalArgumentException("not a method or constructor: " + executable);
    }

    // ------------------------------------------------------------------
    // 装 Hook
    // ------------------------------------------------------------------

    public void hook(Executable executable, String id, Action action) {
        api.hook(executable)
                .setId(id)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(action::run);
    }

    /** 强制方法返回常量。 */
    public void hookReturn(Executable executable, String id, final Object value) {
        hook(executable, id, chain -> value);
    }

    /** 钩一个类的某个方法名的全部重载，返回装上的条数。 */
    public int hookAllMethods(String className, String methodName, String idPrefix, Action action) throws Throwable {
        int count = 0;
        for (Method method : methods(className, methodName)) {
            hook(method, idPrefix + "/" + method.getParameterTypes().length, action);
            count++;
        }
        if (count == 0) {
            throw new NoSuchMethodException(className + "#" + methodName);
        }
        return count;
    }

    /** 钩一个类的全部构造器，返回装上的条数。 */
    public int hookAllConstructors(String className, String idPrefix, Action action) throws Throwable {
        int count = 0;
        for (Constructor<?> ctor : ctors(className)) {
            hook(ctor, idPrefix + "/" + ctor.getParameterTypes().length, action);
            count++;
        }
        if (count == 0) {
            throw new NoSuchMethodException(className);
        }
        return count;
    }
}
