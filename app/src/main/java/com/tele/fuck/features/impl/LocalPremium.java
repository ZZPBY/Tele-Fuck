package com.tele.fuck.features.impl;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 本地会员（本地解锁 Telegram Premium）。
 *
 * <p>原模块的核心功能，迁到新框架后仍保持「方法 Hook + 字段强制」双保险：
 * 只让用户自己的 {@code TLRPC.User.premium} 为 true；关掉开关时把之前强制过的
 * 用户字段恢复，避免开关形同虚设。</p>
 *
 * <p>锚点（Telegram 13.4.4，均已核对）：</p>
 * <ul>
 *   <li>{@code UserConfig#isPremium()Z} 575</li>
 *   <li>{@code UserConfig#getCurrentUser()} 256 / {@code setCurrentUser(User)} 262 /
 *       {@code checkPremiumSelf(User,User)} 271</li>
 *   <li>{@code UserConfig#hasPremiumOnAccounts()Z} 116（static）</li>
 *   <li>{@code MessagesController#premiumFeaturesBlocked()Z} 584 /
 *       {@code premiumPurchaseBlocked()Z} 587 / {@code isSponsoredDisabled()Z} 22658 /
 *       {@code isPremiumUser(User)Z} 763</li>
 *   <li>{@code MessagesController#putUser(User,boolean)Z} / {@code (User,boolean,boolean)Z}</li>
 *   <li>{@code org.telegram.ui.Stories.StoriesController#isPremium(long)Z} 4309（私有的按用户判断）</li>
 * </ul>
 */
public final class LocalPremium extends Feature {

    public static final String ID = "localTelegramPremium";

    private final Set<Long> forced = Collections.synchronizedSet(new HashSet<Long>());

    private Class<?> userClass;
    private Field premiumField;
    private Field userIdField;
    private Field userSelfField;
    private Field accountField;

    public LocalPremium() {
        super(ID, "本地会员",
                "让客户端把当前账号当作 Premium（仅本地，服务器侧限制仍在）",
                true, GROUP_UNLOCK);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        prepare(hooks);
        int count = 0;
        count += anchor(() -> installIsPremium(hooks));
        count += anchor(() -> installCurrentUser(hooks));
        count += anchor(() -> installSetCurrentUser(hooks));
        count += anchor(() -> installCheckPremiumSelf(hooks));
        count += anchor(() -> {
            // hasPremiumOnAccounts 是 static
            Method method = hooks.method("org.telegram.messenger.UserConfig", "hasPremiumOnAccounts");
            hooks.hook(method, "tf.premium.hasPremiumOnAccounts",
                    chain -> hooks.on(ID) ? Boolean.TRUE : chain.proceed());
            return 1;
        });
        count += anchor(() -> {
            Method method = hooks.method("org.telegram.messenger.MessagesController", "premiumFeaturesBlocked");
            hooks.hook(method, "tf.premiumFeaturesBlocked",
                    chain -> hooks.on(ID) ? Boolean.FALSE : chain.proceed());
            return 1;
        });
        count += anchor(() -> {
            Method method = hooks.method("org.telegram.messenger.MessagesController", "premiumPurchaseBlocked");
            hooks.hook(method, "tf.premium.premiumPurchaseBlocked",
                    chain -> hooks.on(ID) ? Boolean.FALSE : chain.proceed());
            return 1;
        });
        count += anchor(() -> {
            Method method = hooks.method("org.telegram.messenger.MessagesController", "isSponsoredDisabled");
            hooks.hook(method, "tf.isSponsoredDisabled",
                    chain -> hooks.on(ID) ? Boolean.TRUE : chain.proceed());
            return 1;
        });
        count += anchor(() -> {
            Method method = hooks.method("org.telegram.messenger.MessagesController", "isPremiumUser", userClass);
            hooks.hook(method, "tf.premium.isPremiumUser", chain -> {
                if (hooks.on(ID) && isSelf(hooks, chain.getThisObject(), chain.getArg(0))) {
                    forcePremium(chain.getArg(0));
                }
                return chain.proceed();
            });
            return 1;
        });
        count += anchor(() -> installPutUser(hooks, userClass, boolean.class));
        count += anchor(() -> installPutUser(hooks, userClass, boolean.class, boolean.class));
        count += anchor(() -> {
            Method method = hooks.method("org.telegram.ui.Stories.StoriesController", "isPremium", long.class);
            hooks.hook(method, "tf.premium.storiesIsPremium", chain -> {
                if (hooks.on(ID)) {
                    long userId = (Long) chain.getArg(0);
                    Object config = config(hooks, accountOf(chain.getThisObject()));
                    if (config != null && ownId(hooks, config) == userId) {
                        return Boolean.TRUE;
                    }
                }
                return chain.proceed();
            });
            return 1;
        });
        return count;
    }

    private interface Anchor {
        int run() throws Throwable;
    }

    private int anchor(Anchor anchor) {
        try {
            return anchor.run();
        } catch (Throwable ignored) {
            // 单条锚点缺失不影响其它锚点
            return 0;
        }
    }

    private void prepare(Hooks hooks) {
        try {
            userClass = hooks.cls("org.telegram.tgnet.TLRPC$User");
            premiumField = hooks.field("org.telegram.tgnet.TLRPC$User", "premium");
            userIdField = hooks.field("org.telegram.tgnet.TLRPC$User", "id");
            userSelfField = hooks.field("org.telegram.tgnet.TLRPC$User", "self");
        } catch (Throwable ignored) {
            // 混淆构建：后面每条锚点会各自失败
        }
    }

    private int installIsPremium(final Hooks hooks) throws Throwable {
        Method method = hooks.method("org.telegram.messenger.UserConfig", "isPremium");
        hooks.hook(method, "tf.isPremium", chain -> {
            if (!hooks.on(ID)) {
                releasePremium(hooks, chain.getThisObject());
                return chain.proceed();
            }
            forcePremium(chain.getThisObject());
            return Boolean.TRUE;
        });
        return 1;
    }

    private int installCurrentUser(final Hooks hooks) throws Throwable {
        Method method = hooks.method("org.telegram.messenger.UserConfig", "getCurrentUser");
        hooks.hook(method, "tf.getCurrentUser", chain -> {
            Object user = chain.proceed();
            if (hooks.on(ID)) {
                forcePremium(user);
            }
            return user;
        });
        return 1;
    }

    private int installSetCurrentUser(final Hooks hooks) throws Throwable {
        Method method = hooks.method("org.telegram.messenger.UserConfig", "setCurrentUser", userClass);
        hooks.hook(method, "tf.setCurrentUser", chain -> {
            if (hooks.on(ID)) {
                forcePremium(chain.getArg(0));
            }
            return chain.proceed();
        });
        return 1;
    }

    private int installCheckPremiumSelf(final Hooks hooks) throws Throwable {
        Method method = hooks.method("org.telegram.messenger.UserConfig", "checkPremiumSelf", userClass, userClass);
        hooks.hook(method, "tf.checkPremiumSelf", chain -> {
            if (hooks.on(ID)) {
                forcePremium(chain.getArg(1));
            }
            return chain.proceed();
        });
        return 1;
    }

    private int installPutUser(final Hooks hooks, Class<?>... params) throws Throwable {
        Method method = hooks.method("org.telegram.messenger.MessagesController", "putUser", params);
        hooks.hook(method, "tf.putUser/" + params.length, chain -> {
            if (hooks.on(ID) && isSelf(hooks, chain.getThisObject(), chain.getArg(0))) {
                forcePremium(chain.getArg(0));
            }
            return chain.proceed();
        });
        return 1;
    }

    // ------------------------------------------------------------------
    // 判定「是不是自己」
    // ------------------------------------------------------------------

    private boolean isSelf(Hooks hooks, Object controller, Object user) {
        if (user == null) {
            return false;
        }
        try {
            if (userSelfField != null && userSelfField.getBoolean(user)) {
                return true;
            }
        } catch (Throwable ignored) {
            // 继续用 id 比对
        }
        try {
            if (controller == null || userIdField == null) {
                return false;
            }
            long id = userIdField.getLong(user);
            if (id == 0) {
                return false;
            }
            Object config = config(hooks, accountOf(controller));
            return config != null && ownId(hooks, config) == id;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private int accountOf(Object controller) {
        try {
            if (accountField == null && controller != null) {
                for (Class<?> type = controller.getClass(); type != null; type = type.getSuperclass()) {
                    try {
                        Field field = type.getDeclaredField("currentAccount");
                        field.setAccessible(true);
                        accountField = field;
                        break;
                    } catch (NoSuchFieldException ignored) {
                        // 继续往父类找
                    }
                }
            }
            return accountField == null ? 0 : accountField.getInt(controller);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private Object config(Hooks hooks, int account) {
        try {
            Class<?> configClass = hooks.cls("org.telegram.messenger.UserConfig");
            return configClass.getMethod("getInstance", int.class).invoke(null, account);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private long ownId(Hooks hooks, Object config) {
        Field field = hooks.field(config.getClass().getName(), "clientUserId");
        if (field == null) {
            return 0;
        }
        try {
            return field.getLong(config);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // 字段强制 / 恢复
    // ------------------------------------------------------------------

    private void forcePremium(Object user) {
        if (user == null || premiumField == null) {
            return;
        }
        try {
            if (premiumField.getType() == boolean.class) {
                if (!premiumField.getBoolean(user)) {
                    premiumField.setBoolean(user, true);
                }
            } else if (!Boolean.TRUE.equals(premiumField.get(user))) {
                premiumField.set(user, Boolean.TRUE);
            }
            if (userIdField != null) {
                long id = userIdField.getLong(user);
                if (id != 0) {
                    forced.add(id);
                }
            }
        } catch (Throwable ignored) {
            // 反射失败时 isPremium() 的 Hook 仍然生效
        }
    }

    /** 关掉开关时，把之前强制成会员的当前用户恢复（真实会员不在 forced 里，不会被误伤）。 */
    private void releasePremium(Hooks hooks, Object config) {
        try {
            Object user = hooks.call(config, "getCurrentUser");
            if (user == null || premiumField == null || userIdField == null) {
                return;
            }
            long id = userIdField.getLong(user);
            if (id != 0 && forced.remove(id) && premiumField.getType() == boolean.class) {
                premiumField.setBoolean(user, false);
            }
        } catch (Throwable ignored) {
            // 恢复失败不影响其它功能
        }
    }
}
