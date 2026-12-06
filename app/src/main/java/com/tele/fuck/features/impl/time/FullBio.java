package com.tele.fuck.features.impl.time;

import android.view.View;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 显示完整的个人简介以及信息（资料页「关于」那一块不再折叠成 3 行）。
 *
 * <p>锚点（Telegram 13.4.4，已核对）：</p>
 * <ul>
 *   <li>{@code AboutLinkCell#checkTextLayout(int, boolean)} —— AboutLinkCell.java:716（private）</li>
 *   <li>私有字段 {@code shouldExpand:789}、{@code expandT:597}、
 *       {@code showMoreTextView:79}、{@code showMoreTextBackgroundView:80}</li>
 * </ul>
 *
 * <p>为什么不照抄参考实现 b9（{@code ListAdapter#onBindViewHolder} 里
 * {@code setMoreButtonDisabled(true)} + {@code updateCollapse(true, false)}）：
 * 13.4.4 的 {@code setMoreButtonDisabled} 基本是死开关 —— {@code checkTextLayout:717-719}
 * 置的 {@code shouldExpand = false} 紧接着在 :722 被 {@code textLayout.getLineCount() >= 4}
 * 重新覆盖，而且 stock 自己就在 {@code ProfileActivity:13908} 对 bio 行调过一次。
 * 真正的折叠开关是 {@code shouldExpand}，所以挂 {@code checkTextLayout} 之后强制它。</p>
 *
 * <p>注意 13.4.4 的折叠<b>不是</b> TextView 的 maxLines/ellipsize，而是自绘 StaticLayout：
 * {@code drawText:313} 在 {@code shouldExpand == false} 时直接画全文，
 * {@code updateHeight:669} 在 {@code shouldExpand == false} 时高度直接取全文高度。
 * 而 {@code onMeasure:696-697} 是先 {@code checkTextLayout} 再 {@code updateHeight}，
 * 所以 after-hook 在这里改完，本轮测量就已经是全文高度，不需要额外 requestLayout。</p>
 *
 * <p>作用范围：{@code AboutLinkCell} 同时渲染 bio 行 / 用户信息行 / 频道描述行
 * （{@code ProfileActivity:13886-13909}），这里一并展开 —— 与开关标题「个人简介<b>以及信息</b>」一致，
 * 也正好是参考实现 {@code getItemViewType == VIEW_TYPE_ABOUT_LINK} 的效果。</p>
 */
public final class FullBio extends Feature {

    private static final String ID = "showFullBio";
    private static final String CELL = "org.telegram.ui.Cells.AboutLinkCell";

    public FullBio() {
        super(ID, "显示完整的个人简介以及信息",
                "资料页「关于」/ 频道描述不再折叠成 3 行，直接显示全文",
                true, GROUP_TIME);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            final Field shouldExpand = hooks.field(CELL, "shouldExpand");
            if (shouldExpand == null) {
                throw new NoSuchFieldException(CELL + "#shouldExpand");
            }
            final Field expandT = hooks.field(CELL, "expandT");
            final Field moreText = hooks.field(CELL, "showMoreTextView");
            final Field moreBackground = hooks.field(CELL, "showMoreTextBackgroundView");

            Method method = hooks.method(CELL, "checkTextLayout", int.class, boolean.class);
            hooks.hook(method, "tf." + ID, chain -> {
                Object result = chain.proceed();
                Object cell = chain.getThisObject();
                if (cell == null) {
                    return result;
                }
                try {
                    if (hooks.on(ID)) {
                        shouldExpand.setBoolean(cell, false);
                        setVisible(moreText, cell, false);
                        setAlpha(moreBackground, cell, 0f);
                    } else if (!shouldExpand.getBoolean(cell)) {
                        // 关掉开关时把「更多」的渐隐底色还原成宿主自己的公式（此时 expandT 通常为 0）
                        setAlpha(moreBackground, cell, 1f - expandProgress(expandT, cell));
                    }
                } catch (Throwable ignored) {
                    // 单个 cell 的反射失败不影响宿主绘制
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本项不生效，模块照常工作
        }
        return count;
    }

    private static float expandProgress(Field expandT, Object cell) {
        if (expandT == null) {
            return 0f;
        }
        try {
            return expandT.getFloat(cell);
        } catch (Throwable ignored) {
            return 0f;
        }
    }

    private static void setVisible(Field field, Object cell, boolean visible) {
        if (field == null) {
            return;
        }
        try {
            Object value = field.get(cell);
            if (value instanceof View) {
                ((View) value).setVisibility(visible ? View.VISIBLE : View.GONE);
            }
        } catch (Throwable ignored) {
            // 显示失败不影响折叠逻辑
        }
    }

    private static void setAlpha(Field field, Object cell, float alpha) {
        if (field == null) {
            return;
        }
        try {
            Object value = field.get(cell);
            if (value instanceof View) {
                ((View) value).setAlpha(alpha);
            }
        } catch (Throwable ignored) {
            // 同上
        }
    }
}
