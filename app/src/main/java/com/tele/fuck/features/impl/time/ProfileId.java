package com.tele.fuck.features.impl.time;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 在资料页显示 ID。
 *
 * <p>锚点（Telegram 13.4.4，已核对）：</p>
 * <ul>
 *   <li>{@code ProfileActivity#createView(Context)} —— ProfileActivity.java:2550</li>
 *   <li>{@code ProfileActivity#updateProfileData(boolean)} —— :11680</li>
 *   <li>{@code ProfileActivity#needLayout(boolean)} —— :8696</li>
 *   <li>私有字段 {@code avatarContainer2:403}、{@code onlineTextView:373}、
 *       {@code userId:477} / {@code chatId:478} / {@code dialogId:481}</li>
 * </ul>
 *
 * <p>刻意只做「最小版」（可行性报告 §2.6 建议）：往 {@code avatarContainer2} 里加一行 TextView，
 * 位置与透明度<b>直接读宿主状态行 {@code onlineTextView} 的实时 translationX/Y/alpha/height</b>，
 * 而不是照抄参考实现 c9 那 120 行基于 13.4.1.4 的位移公式（13.4.4 头部动画已重写，
 * {@code refreshNameAndOnlineYBasedOnExpand:9197}、{@code calculatePositionsOnFirstLoad:9130}）。
 * 因为 ID 行本身是 {@code avatarContainer2} 的子 View，宿主的整体位移会自动带上它。</p>
 *
 * <p>任何一步反射失败都静默跳过：宁可少一行文字，也不能让资料页崩掉或重排。</p>
 */
public final class ProfileId extends Feature {

    private static final String ID = "showIdInProfile";
    private static final String PROFILE_ACTIVITY = "org.telegram.ui.ProfileActivity";
    /** ID 行的 view id。{@code android.R.id.summary} 在 Telegram 13.4.4 源码里没有任何地方使用，借用安全。 */
    private static final int VIEW_ID = android.R.id.summary;
    /** 状态行（{@code SimpleTextView}）的取色方法；只在安装时解析一次，避免逐帧反射。 */
    private static final String SIMPLE_TEXT_VIEW = "org.telegram.ui.ActionBar.SimpleTextView";

    private Method textColorMethod;

    public ProfileId() {
        super(ID, "在资料页显示 ID",
                "资料页头像下方多一行「ID: ……」，点击可复制；跟随头部动画淡入淡出",
                true, GROUP_TIME);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        try {
            // 只用于跟随宿主状态行的文字颜色；取不到就用默认色，不影响功能
            textColorMethod = hooks.anyMethod(SIMPLE_TEXT_VIEW, "getTextColor", 0);
        } catch (Throwable ignored) {
            textColorMethod = null;
        }
        int count = 0;
        try {
            Method createView = hooks.method(PROFILE_ACTIVITY, "createView", Context.class);
            hooks.hook(createView, "tf." + ID + ".createView", chain -> {
                Object result = chain.proceed();
                try {
                    Object activity = chain.getThisObject();
                    ViewGroup container = container(hooks, activity);
                    if (container != null) {
                        View online = onlineView(hooks, activity);
                        ensureIdView(container, online);
                        refresh(hooks, activity, container, online);
                        place(hooks, activity);
                    }
                } catch (Throwable ignored) {
                    // 反射失败：不显示 ID 行，别影响资料页
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本项不生效
        }
        try {
            Method updateProfileData = hooks.method(PROFILE_ACTIVITY, "updateProfileData", boolean.class);
            hooks.hook(updateProfileData, "tf." + ID + ".updateProfileData", chain -> {
                Object result = chain.proceed();
                try {
                    refresh(hooks, chain.getThisObject(), null, null);
                } catch (Throwable ignored) {
                    // 同上
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本项不生效
        }
        try {
            Method needLayout = hooks.method(PROFILE_ACTIVITY, "needLayout", boolean.class);
            hooks.hook(needLayout, "tf." + ID + ".needLayout", chain -> {
                Object result = chain.proceed();
                try {
                    place(hooks, chain.getThisObject());
                } catch (Throwable ignored) {
                    // 同上
                }
                return result;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本项不生效
        }
        return count;
    }

    /** 位置 / 透明度 / 可见性：完全跟着宿主的状态行走。 */
    private void place(Hooks hooks, Object activity) {
        ViewGroup container = container(hooks, activity);
        if (container == null) {
            return;
        }
        View idView = container.findViewById(VIEW_ID);
        if (idView == null) {
            return;
        }
        View online = onlineView(hooks, activity);
        if (!hooks.on(ID) || online == null) {
            hide(idView);
            return;
        }
        // 折叠进操作栏（avatarScale 由 1.38 缩到 0.42）或搜索模式下，宿主自己也不再展示头部信息，
        // ID 行跟着藏起来 —— 与参考实现 c9 的「avatarScale <= 0.5 / searchMode 时隐藏」同一判据。
        if (floatField(hooks, activity, "avatarScale") <= 0.5f
                || hooks.getBool(activity, "searchMode")
                || online.getVisibility() != View.VISIBLE
                || online.getAlpha() <= 0.01f) {
            hide(idView);
            return;
        }
        refresh(hooks, activity, container, online);
        if (idView.getVisibility() != View.VISIBLE) {
            return;
        }
        int height = online.getHeight() > 0 ? online.getHeight() : online.getMeasuredHeight();
        if (height <= 0) {
            height = dp(idView, 22);
        }
        idView.setTranslationX(online.getTranslationX());
        idView.setTranslationY(online.getTranslationY() + height + dp(idView, 1));
        idView.setAlpha(online.getAlpha());
    }

    /** 逐帧调用，只有在状态真的变了才动 View，避免每帧触发 requestLayout。 */
    private static void hide(View view) {
        if (view.getVisibility() != View.GONE) {
            view.setVisibility(View.GONE);
        }
    }

    /** 内容：只负责「文本 / 颜色 / 可见性」，不做任何布局计算。 */
    private void refresh(Hooks hooks, Object activity, ViewGroup knownContainer, View knownOnline) {
        if (activity == null) {
            return;
        }
        ViewGroup container = knownContainer != null ? knownContainer : container(hooks, activity);
        if (container == null) {
            return;
        }
        View found = container.findViewById(VIEW_ID);
        if (!(found instanceof TextView)) {
            return;
        }
        TextView idView = (TextView) found;
        if (!hooks.on(ID)) {
            hide(idView);
            return;
        }
        long id = dialogId(hooks, activity);
        if (id == 0) {
            hide(idView);
            return;
        }
        Object tag = idView.getTag();
        if (!(tag instanceof Long) || ((Long) tag).longValue() != id) {
            idView.setText("ID: " + id);
            idView.setTag(Long.valueOf(id));
        }
        View online = knownOnline != null ? knownOnline : onlineView(hooks, activity);
        if (online != null && textColorMethod != null) {
            try {
                Object color = textColorMethod.invoke(online);
                if (color instanceof Integer && idView.getCurrentTextColor() != (Integer) color) {
                    idView.setTextColor((Integer) color);
                }
            } catch (Throwable ignored) {
                // 取色失败就用默认色
            }
        }
        if (idView.getVisibility() != View.VISIBLE) {
            idView.setVisibility(View.VISIBLE);
        }
    }

    private void ensureIdView(ViewGroup container, View online) {
        if (container.findViewById(VIEW_ID) != null) {
            return;
        }
        TextView idView = new TextView(container.getContext());
        idView.setId(VIEW_ID);
        idView.setSingleLine(true);
        idView.setMaxLines(1);
        idView.setGravity(Gravity.LEFT);
        idView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        idView.setVisibility(View.GONE);
        idView.setOnClickListener(ProfileId::copyId);
        container.addView(idView, layoutParams(online));
    }

    /** 布局参数照抄状态行：同一套 margin/gravity，配合 translation 就能对齐。 */
    private ViewGroup.LayoutParams layoutParams(View online) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.LEFT | Gravity.TOP;
        if (online != null && online.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams source = (FrameLayout.LayoutParams) online.getLayoutParams();
            params.gravity = source.gravity;
            params.leftMargin = source.leftMargin;
            params.topMargin = source.topMargin;
            params.rightMargin = source.rightMargin;
            params.bottomMargin = source.bottomMargin;
        }
        return params;
    }

    private static void copyId(View view) {
        try {
            Object tag = view.getTag();
            if (!(tag instanceof Long)) {
                return;
            }
            String value = String.valueOf(tag);
            Context context = view.getContext();
            if (context == null) {
                return;
            }
            ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("ID", value));
            }
            Toast.makeText(context, "ID: " + value, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
            // 复制失败不影响显示
        }
    }

    private ViewGroup container(Hooks hooks, Object activity) {
        Object value = hooks.get(activity, "avatarContainer2");
        return value instanceof ViewGroup ? (ViewGroup) value : null;
    }

    private View onlineView(Hooks hooks, Object activity) {
        Object value = hooks.get(activity, "onlineTextView");
        return value instanceof View ? (View) value : null;
    }

    /** 用户 → 用户 id；群 / 频道 → chat id；都没有时用 dialog id。 */
    private long dialogId(Hooks hooks, Object activity) {
        long userId = longField(hooks, activity, "userId");
        if (userId != 0) {
            return userId;
        }
        long chatId = longField(hooks, activity, "chatId");
        if (chatId != 0) {
            return chatId;
        }
        return longField(hooks, activity, "dialogId");
    }

    private long longField(Hooks hooks, Object target, String name) {
        Object value = hooks.get(target, name);
        if (value instanceof Long) {
            return (Long) value;
        }
        if (value instanceof Integer) {
            return ((Integer) value).longValue();
        }
        return 0;
    }

    private float floatField(Hooks hooks, Object target, String name) {
        Object value = hooks.get(target, name);
        return value instanceof Number ? ((Number) value).floatValue() : 0f;
    }

    private int dp(View view, float value) {
        try {
            return Math.round(view.getResources().getDisplayMetrics().density * value);
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
