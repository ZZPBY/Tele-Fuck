package com.tele.fuck.core;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 在 Telegram 的「设置」列表里插入一行 Tele-Fuck，点击打开 {@link SettingsScreen}。
 *
 * <p>入口行直接复用宿主的 {@code SettingsActivity.SettingCell.Factory}，因此和「账号」「聊天设置」
 * 等原生选项一样：圆角渐变底图标 + 名称 + 一句说明，并插在列表最前面（顶部资料卡之后）。</p>
 *
 * <p>锚点选得很小：</p>
 * <ul>
 *   <li>{@code org.telegram.ui.SettingsActivity#fillItems(ArrayList, UniversalAdapter)}
 *       —— 列表数据源，在 after 里往 {@code items} 最前面插入一行；</li>
 *   <li>{@code org.telegram.ui.SettingsActivity#onClick(UItem, View, int, float, float)}
 *       —— 行点击回调，命中我们那行的 id 时打开面板并吞掉原点击。</li>
 * </ul>
 *
 * <p>两个方法都是类上的普通方法（不是匿名内部类），所以能被稳定 Hook；
 * 方法签名里的 Telegram 类型全部通过反射拿，编译期只需要 Android SDK。</p>
 */
public final class SettingsEntry {

    /** 我们那行的 UItem id，避开 Telegram 自己的 R.id 区间（0x7f......）。 */
    private static final int ROW_ID = 0x5F0C0001;

    private static final String SETTINGS_ACTIVITY = "org.telegram.ui.SettingsActivity";
    private static final String SETTINGS_CELL_FACTORY =
            "org.telegram.ui.SettingsActivity$SettingCell$Factory";
    private static final String U_ITEM = "org.telegram.ui.Components.UItem";
    private static final String MODULE_PACKAGE = "com.tele.fuck";
    private static final String MODULE_ICON = "tf_app_icon";

    private static final String TITLE = "Tele-Fuck";
    private static final String SUBTITLE = "本地会员、防撤回、二维码登录等增强";

    /**
     * 入口行图标：优先用 Telegram 自带的纸飞机（和模块的「闪电纸飞机」图标同源），
     * 找不到时退回其它已有图标。全部按名称解析，不依赖具体版本里的 R 常量。
     */
    private static final String[] ICON_NAMES = {
            "send_plane_24", "settings_features", "settings_premium"
    };

    /** 模块图标里的紫色 → 蓝色渐变，套在宿主的圆角图标底上。 */
    private static final int ICON_COLOR_TOP = 0xFF7B5CFF;
    private static final int ICON_COLOR_BOTTOM = 0xFF3E6BFF;

    /** 模块自己的 ApplicationInfo，用于在宿主进程里读取模块 APK 的图标资源。 */
    private static volatile ApplicationInfo moduleApplicationInfo;

    private SettingsEntry() {
    }

    public static int install(final Hooks hooks, final ApplicationInfo moduleInfo) throws Throwable {
        moduleApplicationInfo = moduleInfo;
        // 1) 往设置列表里插一行
        hooks.hook(hooks.anyMethod(SETTINGS_ACTIVITY, "fillItems", 2), "tf.settings.items", chain -> {
            Object result = chain.proceed();
            try {
                injectRow(hooks, chain.getThisObject(), chain.getArg(0));
            } catch (Throwable ignored) {
                // 插不进去不影响设置页本身
            }
            return result;
        });

        // 2) 点我们那行时打开面板
        hooks.hook(hooks.anyMethod(SETTINGS_ACTIVITY, "onClick", 5), "tf.settings.click", chain -> {
            Object item = chain.getArg(0);
            if (item != null && hooks.getInt(item, "id", 0) == ROW_ID) {
                Activity activity = parentActivity(hooks, chain.getThisObject());
                if (activity != null) {
                    SettingsScreen.show(activity);
                }
                return null; // 吞掉原点击
            }
            return chain.proceed();
        });

        // 3) 行绑定完成后，把图标的图片换成模块 App 的 Launch 图标
        int anchors = 2;
        try {
            anchors += installIconHook(hooks);
        } catch (Throwable t) {
            Logs.w("Tele-Fuck", "settings icon hook unavailable: " + t);
        }
        return anchors;
    }

    /**
     * 宿主原生行只接受自己的资源 id；要显示模块 App 图标，需要在
     * {@code SettingCell.Factory#bindView} 之后把 ImageView 的 drawable 换掉。
     */
    private static int installIconHook(final Hooks hooks) throws Throwable {
        Method bindView = null;
        for (Method method : hooks.methods(SETTINGS_CELL_FACTORY, "bindView")) {
            if (method.getParameterTypes().length == 5
                    && SETTINGS_CELL_FACTORY.equals(method.getDeclaringClass().getName())) {
                bindView = method;
                break;
            }
        }
        if (bindView == null) {
            throw new NoSuchMethodException(SETTINGS_CELL_FACTORY + "#bindView/5");
        }
        hooks.hook(bindView, "tf.settings.icon", chain -> {
            Object result = chain.proceed();
            try {
                Object item = chain.getArg(1);
                boolean ours = item != null && hooks.getInt(item, "id", 0) == ROW_ID;
                applyBoundIcon(chain.getArg(0), ours);
            } catch (Throwable ignored) {
                // 图标换不上时保留宿主原生图标，不影响入口
            }
            return result;
        });
        return 1;
    }

    private static void injectRow(Hooks hooks, Object activity, Object itemsArg) throws Throwable {
        if (!(itemsArg instanceof List)) {
            return;
        }
        @SuppressWarnings("unchecked")
        List<Object> items = (List<Object>) itemsArg;
        // 搜索态下列表是搜索结果，不插入
        Object searchItem = hooks.get(activity, "searchItem");
        if (searchItem != null) {
            Object visible = hooks.call(searchItem, "isSearchFieldVisible2");
            if (Boolean.TRUE.equals(visible)) {
                return;
            }
        }
        Object row = nativeRow(hooks, activity);
        if (row == null) {
            // 旧版本没有 SettingCell.Factory 时的兜底：至少保留可用入口。
            row = legacyRow(hooks);
        }
        if (row == null) {
            return;
        }
        int index = items.size() > 0 ? Math.min(1, items.size()) : 0;
        items.add(index, row);
    }

    /** 和宿主设置项完全同款：SettingCell.Factory.of(id, top, bottom, icon, title, subtitle)。 */
    private static Object nativeRow(Hooks hooks, Object fragment) throws Throwable {
        int icon = resolveIcon(hooks, fragment);
        if (icon == 0) {
            return null;
        }
        Class<?> factoryClass = hooks.cls(SETTINGS_CELL_FACTORY);
        Method factory = factoryClass.getDeclaredMethod("of",
                int.class, int.class, int.class, int.class, CharSequence.class, CharSequence.class);
        factory.setAccessible(true);
        return factory.invoke(null, ROW_ID, ICON_COLOR_TOP, ICON_COLOR_BOTTOM, icon,
                TITLE, SUBTITLE);
    }

    private static Object legacyRow(Hooks hooks) throws Throwable {
        Class<?> uItemClass = hooks.cls(U_ITEM);
        Method factory = uItemClass.getDeclaredMethod("asSettingsCell",
                int.class, CharSequence.class, CharSequence.class);
        factory.setAccessible(true);
        String value = "已开启 " + SettingsScreen.enabledCount() + " / " + SettingsScreen.visibleCount();
        return factory.invoke(null, ROW_ID, TITLE, value);
    }

    /**
     * 把 SettingCell 里的 24dp 纸飞机图片换成 28dp 的模块 App 图标。
     *
     * <p>SettingCell 会在不同设置行之间复用。入口行用 28dp 图标并隐藏宿主的渐变底，
     * 复用给普通行时要把图标尺寸还原成原生 24dp（底色由宿主的 {@code set()} 自动恢复）。</p>
     */
    private static void applyBoundIcon(Object viewArg, boolean ours) {
        if (!(viewArg instanceof View)) {
            return;
        }
        ImageView iconView = findIconView((View) viewArg);
        if (iconView == null) {
            return;
        }
        Context context = iconView.getContext();
        if (!ours) {
            setIconSize(context, iconView, 24);
            return;
        }
        Drawable icon = loadModuleIcon(context);
        if (icon == null) {
            setIconSize(context, iconView, 24);
            return;
        }
        iconView.setImageDrawable(icon);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        setIconSize(context, iconView, 28);
        hideNativeIconBackground(iconView);
    }

    private static void setIconSize(Context context, ImageView iconView, int sizeDp) {
        ViewGroup.LayoutParams params = iconView.getLayoutParams();
        if (params != null) {
            int size = dp(context, sizeDp);
            params.width = size;
            params.height = size;
            iconView.setLayoutParams(params);
        }
    }

    /** 入口行整块由 App 图标铺满，把宿主的圆角渐变底和描边隐藏掉。 */
    private static void hideNativeIconBackground(ImageView iconView) {
        if (!(iconView.getParent() instanceof View)) {
            return;
        }
        Drawable background = ((View) iconView.getParent()).getBackground();
        if (background == null) {
            return;
        }
        try {
            Method setColor = background.getClass().getMethod("setColor", int.class, int.class);
            setColor.invoke(background, 0, 0);
            Method setDrawBorder = background.getClass().getMethod("setDrawBorder", boolean.class);
            setDrawBorder.invoke(background, false);
        } catch (Throwable ignored) {
            // 隐藏不了宿主底色时仍保留包裹在 28dp 图标外的细边，不影响使用
        }
    }

    private static Drawable loadModuleIcon(Context context) {
        if (context == null) {
            return null;
        }
        ApplicationInfo info = moduleApplicationInfo;
        if (info != null) {
            try {
                PackageManager pm = context.getPackageManager();
                Resources resources = pm.getResourcesForApplication(info);
                String packageName = info.packageName != null ? info.packageName : MODULE_PACKAGE;
                int id = resources.getIdentifier(MODULE_ICON, "drawable", packageName);
                if (id == 0) {
                    id = resources.getIdentifier(MODULE_ICON, "mipmap", packageName);
                }
                if (id != 0) {
                    Drawable icon = resources.getDrawable(id, context.getTheme());
                    if (icon != null) {
                        return icon;
                    }
                }
            } catch (Throwable ignored) {
                // 包可见性或资源加载失败时尝试下面的 Context 方案
            }
        }
        try {
            Context moduleContext = context.createPackageContext(
                    MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY);
            Resources resources = moduleContext.getResources();
            int id = resources.getIdentifier(MODULE_ICON, "drawable", MODULE_PACKAGE);
            if (id != 0) {
                return resources.getDrawable(id, context.getTheme());
            }
        } catch (Throwable ignored) {
            // 拿不到模块资源就保留宿主原生纸飞机
        }
        return null;
    }

    private static ImageView findIconView(View view) {
        if (view instanceof ImageView) {
            return (ImageView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                ImageView found = findIconView(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    /**
     * 宿主按资源名查图标 id。不同客户端（主版 / 华为版 / web 版）的 R 包名不同，
     * 所以先用当前 Activity 的包名（和 ref 包名）查，再退回常见 R 类。
     */
    private static int resolveIcon(Hooks hooks, Object fragment) {
        Context context = activityContext(hooks, fragment);
        if (context != null) {
            try {
                Resources resources = context.getResources();
                String packageName = context.getPackageName();
                for (String name : ICON_NAMES) {
                    int id = resources.getIdentifier(name, "drawable", packageName);
                    if (id == 0) {
                        id = resources.getIdentifier(name, "drawable", "org.telegram.messenger");
                    }
                    if (id == 0) {
                        id = resources.getIdentifier(name, "drawable", "org.telegram.messenger.web");
                    }
                    if (id != 0) {
                        return id;
                    }
                }
            } catch (Throwable ignored) {
                // 查不到资源名时退到 R 类
            }
        }
        for (String className : new String[]{
                "org.telegram.messenger.R$drawable",
                "org.telegram.messenger.web.R$drawable"}) {
            for (String name : ICON_NAMES) {
                Object value = hooks.getStatic(className, name);
                if (value instanceof Integer && (Integer) value != 0) {
                    return (Integer) value;
                }
            }
        }
        return 0;
    }

    private static Context activityContext(Hooks hooks, Object fragment) {
        Object activity = hooks.call(fragment, "getParentActivity");
        if (activity instanceof Context) {
            return (Context) activity;
        }
        Object context = hooks.call(fragment, "getContext");
        if (context instanceof Context) {
            return (Context) context;
        }
        return Prefs.appContext();
    }

    private static Activity parentActivity(Hooks hooks, Object fragment) {
        Object activity = hooks.call(fragment, "getParentActivity");
        if (activity instanceof Activity) {
            return (Activity) activity;
        }
        android.content.Context context = Prefs.appContext();
        return context instanceof Activity ? (Activity) context : null;
    }
}
