package com.tele.fuck.features.impl.ui;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 去除聊天页长按「所有」标签时菜单里的「显示未读」选项（默认关）。
 *
 * <p>宿主的「显示未读」是每个文件夹标签长按菜单里的本地只看未读开关。对「所有」标签，
 * {@code DialogsActivity} 的标签菜单构建代码用 {@code findDefaultDialogFilter()} 找到默认过滤器
 * 作为 {@code unreadOnlyFilter}，只有它非 null 才会把「显示未读」那一行加进 {@code ItemOptions}。
 * 本功能让该方法在开启时返回 null，菜单因此不再生成这一项；其它标签和其它菜单不受影响。</p>
 *
 * <p>锚点（Telegram 13.4.0 – 13.4.6 已核对；该菜单 13.4.0 起才有，故 minVersion=130400）：</p>
 * <ul>
 *   <li>{@code DialogsActivity#findDefaultDialogFilter()}：宿主里只在长按标签的菜单构建处调用一次；
 *       返回 null 即等价于「所有」标签没有可切换的未读模式，菜单不加入「显示未读」。</li>
 * </ul>
 *
 * <p>边界：若开启本功能前已经把「所有」切到只看未读，菜单里的「显示全部聊天」也会一并消失，
 * 但标签下方的「显示全部聊天」横幅仍可退出该模式。</p>
 */
public final class RemoveShowUnreadOption extends Feature {

    public static final String ID = "removeShowUnreadOption";

    private static final String DIALOGS = "org.telegram.ui.DialogsActivity";

    public RemoveShowUnreadOption() {
        super(ID, "去除「所有」长按菜单的「显示未读」",
                "长按聊天列表顶部的「所有」标签时，弹出菜单里不再出现「显示未读」选项",
                false, GROUP_UI, 130400);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method method = hooks.method(DIALOGS, "findDefaultDialogFilter");
            hooks.hook(method, "tf." + ID + "/findDefaultDialogFilter",
                    chain -> hooks.on(ID) ? null : chain.proceed());
            count++;
        } catch (Throwable ignored) {
            // 13.4.0 以前没有这个菜单项（minVersion 已挡住）；方法缺失时只跳过自己
        }
        return count;
    }
}
