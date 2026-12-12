package com.tele.fuck.features.impl.unlock;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;
import com.tele.fuck.core.Version;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 隐藏「新闻」底栏（默认关）。
 *
 * <p>背景：Telegram 13.4.x 的 {@code news_feed} app config 默认值是 {@code "premium"}，
 * 所以开启「本地会员」（{@code UserConfig#isPremium() → true}）后，主页底栏会把「联系人」
 * 换成「新闻」。本功能让 {@code MessagesController#newsFeedAllowed()} 恒返回 false，
 * 底栏恢复成聊天 / 联系人 / 设置（或通话）/ 我的 四栏，与未开本地会员时一致。</p>
 *
 * <p>锚点（Telegram 13.4.4 / 13.4.6 已核对；13.4.0 起才有 news_feed，故 minVersion=13.4.0）：</p>
 * <ul>
 *   <li>{@code MessagesController#newsFeedAllowed()Z}：底栏、News 频道入口、通话页都从这里读配置；</li>
 *   <li>{@code NotificationCenter#currentUserPremiumStatusChanged}：只在切换开关时用来让已存在的
 *       {@code MainTabsActivity} 立即重算底栏（它注册了这个通知并调 {@code checkOptionalTabs()}）。</li>
 * </ul>
 */
public final class HideNewsTab extends Feature {

    public static final String ID = "hideNewsTab";

    public HideNewsTab() {
        super(ID, "隐藏「新闻」底栏",
                "本地会员会把底栏的「联系人」换成「新闻」；开启后恢复聊天 / 联系人 / 设置 / 我的四栏",
                false, GROUP_UNLOCK, 130400);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method method = hooks.method("org.telegram.messenger.MessagesController", "newsFeedAllowed");
            hooks.hook(method, "tf." + ID + "/newsFeedAllowed",
                    chain -> hooks.on(ID) ? Boolean.FALSE : chain.proceed());
            count++;
        } catch (Throwable ignored) {
            // 13.4.x 以前没有 news_feed：静默跳过，其它功能不受影响
        }
        return count;
    }

    /**
     * 切换开关后让主页立即重算底栏。
     *
     * <p>{@code MainTabsActivity} 在 {@code onFragmentCreate} 注册了
     * {@code currentUserPremiumStatusChanged}，收到后调 {@code checkOptionalTabs()}，
     * 再读一次 {@code newsFeedAllowed()} / {@code callsTabShown()} 并移动页面。
     * 所以这里重发同一个通知即可，不需要重启 Telegram。</p>
     */
    @Override
    public void onToggle() {
        try {
            Class<?> notificationCenter = Version.load("org.telegram.messenger.NotificationCenter");
            Class<?> userConfig = Version.load("org.telegram.messenger.UserConfig");

            Field eventField = notificationCenter.getDeclaredField("currentUserPremiumStatusChanged");
            eventField.setAccessible(true);
            int event = eventField.getInt(null);

            Method post = null;
            for (Method method : notificationCenter.getDeclaredMethods()) {
                Class<?>[] params = method.getParameterTypes();
                if (method.getName().equals("postNotificationName")
                        && params.length == 2
                        && params[0] == int.class
                        && params[1] == Object[].class) {
                    post = method;
                    break;
                }
            }
            if (post == null) {
                return;
            }
            post.setAccessible(true);

            Method getInstance = notificationCenter.getDeclaredMethod("getInstance", int.class);
            int count = 4;
            try {
                Field max = userConfig.getDeclaredField("MAX_ACCOUNT_COUNT");
                max.setAccessible(true);
                count = max.getInt(null);
            } catch (Throwable ignored) {
                // 读不到就按 4 个账号发（Telegram 的固定上限）
            }
            for (int account = 0; account < count; account++) {
                Object center = getInstance.invoke(null, account);
                if (center != null) {
                    post.invoke(center, event, new Object[0]);
                }
            }
        } catch (Throwable ignored) {
            // 通知失败只影响「立即刷新」，下次进主页仍会按新开关计算
        }
    }
}
