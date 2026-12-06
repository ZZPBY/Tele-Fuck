package com.tele.fuck.core;

import android.app.Activity;
import android.view.View;

import com.tele.fuck.features.Features;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 在 Telegram 的「设置」列表里插入一行 Tele-Fuck，点击打开 {@link SettingsScreen}。
 *
 * <p>锚点选得很小：</p>
 * <ul>
 *   <li>{@code org.telegram.ui.SettingsActivity#fillItems(ArrayList, UniversalAdapter)}
 *       —— 列表数据源，在 after 里往 {@code items} 追加一行；</li>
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
    private static final String U_ITEM = "org.telegram.ui.Components.UItem";

    private SettingsEntry() {
    }

    public static int install(final Hooks hooks) throws Throwable {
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

        return 2;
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
        Class<?> uItemClass = hooks.cls(U_ITEM);
        Method factory = uItemClass.getDeclaredMethod("asSettingsCell",
                int.class, CharSequence.class, CharSequence.class);
        factory.setAccessible(true);
        String title = "Tele-Fuck";
        String value = "共 " + Features.visible().size() + " 项";
        Object row = factory.invoke(null, ROW_ID, title, value);
        if (row == null) {
            return;
        }
        int index = items.size() > 0 ? Math.min(1, items.size()) : 0;
        items.add(index, row);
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
