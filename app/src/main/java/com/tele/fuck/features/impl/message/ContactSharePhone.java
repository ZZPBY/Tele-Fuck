package com.tele.fuck.features.impl.message;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 禁止分享我的手机号码：添加联系人时默认不勾选「分享我的手机号码」。
 *
 * <p>锚点（Telegram 13.4.4，{@code org/telegram/ui/ContactAddActivity.java}）：</p>
 * <ul>
 *   <li>{@code ContactAddActivity#fillItems(ArrayList, UniversalAdapter)}（531 行）——
 *       在原方法执行前把私有字段 {@code checkShare}（528 行）置 false；</li>
 *   <li>这样 549 行的复选框 {@code AddContactShareNumber} 以未勾选状态渲染，
 *       213 行 {@code addContact(user, note, needAddException && checkShare)} 也不会带上手机号。</li>
 * </ul>
 *
 * <p>签名在 13.4.1.4 是无参、13.4.4 变成 {@code (ArrayList, UniversalAdapter)}，
 * 所以按方法名 hook 全部重载，不写死参数表。只改「默认值」：用户仍可手动勾选。</p>
 */
public final class ContactSharePhone extends Feature {

    public static final String ID = "disableAddContactShareMyPhoneNumber";

    public ContactSharePhone() {
        super(ID, "禁止分享我的手机号码",
                "添加联系人时默认不勾选「分享我的手机号码」",
                true, GROUP_MESSAGE);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        try {
            List<Method> overloads = hooks.methods("org.telegram.ui.ContactAddActivity", "fillItems");
            if (overloads.isEmpty()) {
                throw new NoSuchMethodException("org.telegram.ui.ContactAddActivity#fillItems");
            }
            for (Method overload : overloads) {
                hooks.hook(overload, "tf." + ID + "/" + overload.getParameterTypes().length, chain -> {
                    if (hooks.on(ID)) {
                        hooks.setBool(chain.getThisObject(), "checkShare", false);
                    }
                    return chain.proceed();
                });
                count++;
            }
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块其它功能照常工作
        }
        return count;
    }
}
