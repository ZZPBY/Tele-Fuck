package com.tele.fuck.features.impl.input;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 默认禁用链接预览。
 *
 * <p>两条锚点（Telegram 13.4.4）：</p>
 * <ol>
 *   <li><b>发送参数层（真正生效）</b>：before 钩
 *       {@code SendMessagesHelper#sendMessage(SendMessageParams)}（{@code SendMessagesHelper.java:4441}），
 *       把 {@code searchLinks=false}、{@code webPage=null}、{@code mediaWebPage=null}。这正是 Telegram
 *       自己在 {@code ChatActivityEnterView.java:12372-12374} 对「不能发嵌入」的会话做的事：
 *       {@code searchLinks=false} 会在 {@code :5487} 落成 {@code reqSend.no_webpage = true}；
 *       {@code webPage} 非空时 {@code :4732-4734} 仍会构造 media webpage，所以三个字段要一起清。</li>
 *   <li><b>输入面板层</b>：before 钩 {@code ChatActivityEnterView#setWebPage(WebPage, boolean)}
 *       （{@code :11419}），改参为 {@code (null, false)}，从根上不让输入框挂网页预览。</li>
 * </ol>
 *
 * <p>{@code no_webpage} 是标准协议字段（用户手动关预览走的就是这条路），服务器不会拒绝；
 * 关掉开关时两条 Hook 都直接 {@code chain.proceed()} = 原生行为。</p>
 */
public final class LinkPreviewOff extends Feature {

    private static final String ID = "disableLinkPreviewByDefault";
    private static final String ENTER_VIEW = "org.telegram.ui.Components.ChatActivityEnterView";

    public LinkPreviewOff() {
        super(ID, "默认禁用链接预览",
                "发送消息时不再自动附带链接预览（等同于每条消息都手动关掉预览）",
                false, GROUP_INPUT);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;

        // 1) 发送参数：searchLinks=false + mediaWebPage=null
        try {
            final Method method = Confirm.sendMessageMethod(hooks);
            hooks.hook(method, "tf." + ID + ".send", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                Object params = chain.getArg(0);
                if (params != null) {
                    // 三处一起关：不再搜索链接、不带已挂的 web page、不构造 mediaWebPage
                    hooks.setBool(params, "searchLinks", false);
                    hooks.set(params, "webPage", null);
                    hooks.set(params, "mediaWebPage", null);
                }
                return chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }

        // 2) 输入框：不允许挂网页预览
        try {
            final Method method = hooks.anyMethod(ENTER_VIEW, "setWebPage", 2);
            hooks.hook(method, "tf." + ID + ".panel", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                return chain.proceed(new Object[]{null, Boolean.FALSE});
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        return count;
    }
}
