package com.tele.fuck.features.impl.time;

import android.content.Context;
import android.content.ContextWrapper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 点击消息时间显示详细信息。
 *
 * <p>参考 Nagram 的「点击消息时间显示详细信息」（Android 的 ShowTimeHint / 桌面版的
 * A108）：消息气泡右下角的时间本来只对「导入的转发」响应点击，这里在开关打开时把点击
 * 范围放开到所有消息，并用宿主自己的 {@code HintView2} 弹出发送 / 编辑 / 转发来源时间。</p>
 *
 * <p>锚点（Telegram 13.2.1 – 13.4.6 已核对）：</p>
 * <ul>
 *   <li>{@code ChatMessageCell#checkDateMotionEvent(MotionEvent)} —— 私有；原生第一行是
 *       {@code if (!currentMessageObject.isImportedForward()) return false;}。这里先让原方法
 *       处理导入转发（保持原生的「导入」提示），再为非导入消息复刻同一段按下 / 抬起判定，
 *       抬起时直接弹自己的提示，不调用宿主的 {@code didPressTime}（否则会弹「导入」提示）。</li>
 * </ul>
 *
 * <p>时间文本完全复用宿主的 {@code LocaleController#formatPmSentDate} /
 * {@code #formatPmEditedDate} / {@code #formatPmFwdDate}（13.2.1 起都有，按宿主语言本地化），
 * 不自己造日期格式。导入的转发时间行为保持原生。</p>
 */
public final class ShowTimeHint extends Feature {

    private static final String ID = "showTimeHint";
    private static final String CELL = "org.telegram.ui.Cells.ChatMessageCell";
    private static final String LOCALE_CONTROLLER = "org.telegram.messenger.LocaleController";
    private static final String CHAT_ACTIVITY = "org.telegram.ui.ChatActivity";
    private static final String HINT = "org.telegram.ui.Stories.recorder.HintView2";

    /** {@code HintView2.DIRECTION_BOTTOM}（13.2.1 – 13.4.6 固定为 3）。 */
    private static final int DIRECTION_BOTTOM = 3;
    /** 原生 {@code checkDateMotionEvent} 判定时间区域的纵向容差（dp）。 */
    private static final int TIME_TOUCH_HEIGHT_DP = 20;
    /** 提示框的固定高度与左右边距（dp），与 Nagram 的实现一致。 */
    private static final int HINT_HEIGHT_DP = 120;
    private static final int HINT_SIDE_MARGIN_DP = 16;
    /** ChatActivity 的 MODE_DEFAULT / MODE_PINNED / MODE_SAVED。 */
    private static final int MODE_PINNED = 2;
    private static final int MODE_SAVED = 3;

    /** 当前显示的提示；再次点击时先隐藏旧的，避免连续点击叠出多层。 */
    private static volatile View currentHint;

    public ShowTimeHint() {
        super(ID, "点击消息时间显示详细信息",
                "点击消息右下角的时间，弹出精确到秒的原始发送时间；已编辑的消息同时显示编辑时间，转发消息显示原消息时间",
                false, GROUP_TIME);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            Method method = hooks.method(CELL, "checkDateMotionEvent", MotionEvent.class);
            hooks.hook(method, "tf." + ID, chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                final Object original = chain.proceed();
                if (Boolean.TRUE.equals(original)) {
                    return original;
                }
                final Object cell = chain.getThisObject();
                final Object event = chain.getArg(0);
                if (cell == null || !(event instanceof MotionEvent)) {
                    return original;
                }
                return handleTap(hooks, cell, (MotionEvent) event) ? Boolean.TRUE : original;
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能不生效，模块照常工作
        }
        return count;
    }

    private static boolean handleTap(Hooks hooks, Object cell, MotionEvent event) {
        try {
            if (!(cell instanceof View)) {
                return false;
            }
            final View view = (View) cell;
            final Object message = hooks.call(cell, "getMessageObject");
            if (message == null || Boolean.TRUE.equals(hooks.call(message, "isImportedForward"))) {
                return false;
            }
            if (hooks.getBool(message, "notime") || hooks.get(cell, "timeLayout") == null) {
                return false;
            }
            final int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (!inTime(hooks, cell, event)) {
                    return false;
                }
                hooks.setBool(cell, "timePressed", true);
                view.invalidate();
                return true;
            }
            if (action == MotionEvent.ACTION_CANCEL) {
                hooks.setBool(cell, "timePressed", false);
                return false;
            }
            if (action != MotionEvent.ACTION_UP || !hooks.getBool(cell, "timePressed")) {
                return false;
            }
            hooks.setBool(cell, "timePressed", false);
            view.invalidate();
            if (!inTime(hooks, cell, event)) {
                return false;
            }
            view.playSoundEffect(SoundEffectConstants.CLICK);
            showHint(hooks, view, cell, message);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean inTime(Hooks hooks, Object cell, MotionEvent event) {
        final Object xValue = hooks.call(cell, "getEventX", event);
        final Object yValue = hooks.call(cell, "getEventY", event);
        if (!(xValue instanceof Number) || !(yValue instanceof Number)) {
            return false;
        }
        final float x = ((Number) xValue).floatValue();
        final float y = ((Number) yValue).floatValue();
        final float timeX = floatValue(hooks.get(cell, "drawTimeX"));
        final float timeY = floatValue(hooks.get(cell, "drawTimeY"));
        final int timeWidth = hooks.getInt(cell, "timeWidth", 0);
        if (timeWidth <= 0) {
            return false;
        }
        final float tolerance = TIME_TOUCH_HEIGHT_DP * density(cell);
        final boolean inside = x >= timeX && x <= timeX + timeWidth
                && y >= timeY && y <= timeY + tolerance;
        return inside;
    }

    private static void showHint(Hooks hooks, View cell, Object cellObject, Object message) {
        final Context context = cell.getContext();
        final Object activity = findChatActivity(hooks, cellObject, context);
        if (activity == null) {
            return;
        }
        final int chatMode = hooks.getInt(activity, "chatMode", 0);
        if (chatMode != 0 && chatMode != MODE_PINNED && chatMode != MODE_SAVED) {
            return;
        }
        final String text = buildText(hooks, message);
        if (text == null) {
            return;
        }
        final Object content = hooks.get(activity, "contentView");
        if (!(content instanceof ViewGroup)) {
            toast(context, text);
            return;
        }
        final ViewGroup contentView = (ViewGroup) content;
        try {
            final Constructor<?> ctor = hooks.ctor(HINT, Context.class, int.class);
            final Object hint = ctor.newInstance(context, DIRECTION_BOTTOM);
            final View hintView = (View) hint;
            hooks.call(hint, "setMultilineText", Boolean.TRUE);
            hooks.call(hint, "setText", text);
            hooks.call(hint, "setDuration", Long.valueOf(2000L));
            hooks.call(hint, "setHideByTouch", Boolean.TRUE);
            final Object factory = hooks.call(activity, "getGlassHintFactory");
            if (factory != null) {
                try {
                    hooks.call(hint, "setGlass", factory);
                } catch (Throwable ignored) {
                    // 毛玻璃不可用就退回默认深色提示
                }
            }
            final int width = contentView.getMeasuredWidth() > 0
                    ? contentView.getMeasuredWidth()
                    : contentView.getWidth();
            if (width > 0) {
                hooks.call(hint, "setMaxWidthPx", Integer.valueOf(width));
            }
            dismissCurrentHint(hooks);
            currentHint = hintView;
            hooks.call(hint, "setOnHiddenListener", (Runnable) () -> removeHint(hintView));
            final int side = dp(context, HINT_SIDE_MARGIN_DP);
            final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(context, HINT_HEIGHT_DP),
                    Gravity.TOP | Gravity.FILL_HORIZONTAL);
            params.leftMargin = side;
            params.rightMargin = side;
            contentView.addView(hintView, params);
            contentView.post(() -> positionAndShow(
                    hooks, cellObject, cell, contentView, hintView, hint, context));
        } catch (Throwable ignored) {
            if (currentHint != null) {
                removeHint(currentHint);
            }
            toast(context, text);
        }
    }

    private static void positionAndShow(Hooks hooks, Object cellObject, View cell,
                                        View contentView, View hintView, Object hint,
                                        Context context) {
        try {
            if (hintView.getParent() == null) {
                return;
            }
            final int[] cellLocation = new int[2];
            cell.getLocationInWindow(cellLocation);
            final int[] contentLocation = new int[2];
            contentView.getLocationInWindow(contentLocation);
            final float cellX = cellLocation[0] - contentLocation[0];
            final float cellY = cellLocation[1] - contentLocation[1];
            final float timeY = floatValue(hooks.call(cellObject, "getTimeY"));
            final float timeX = hooks.getInt(cellObject, "timeX", 0);
            final float timeWidth = hooks.getInt(cellObject, "timeWidth", 0);
            final float timeTextWidth = hooks.getInt(cellObject, "timeTextWidth", 0);
            final float signWidth = hooks.getInt(cellObject, "signWidth", 0);
            hintView.setTranslationY(
                    cellY - hintView.getTop() - dp(context, HINT_HEIGHT_DP) + timeY);
            final float joint = -dp(context, HINT_SIDE_MARGIN_DP)
                    + cellX + timeX + timeWidth - timeTextWidth / 2f + signWidth / 2f;
            hooks.call(hint, "setJointPx", Float.valueOf(0f), Float.valueOf(joint));
            hooks.call(hint, "show");
        } catch (Throwable ignored) {
            // 布局失败不抛给宿主
        }
    }

    private static void dismissCurrentHint(Hooks hooks) {
        final View previous = currentHint;
        currentHint = null;
        if (previous != null) {
            try {
                hooks.call(previous, "hide");
            } catch (Throwable ignored) {
                // 旧提示隐藏失败不影响新提示
            }
        }
    }

    private static void removeHint(View hintView) {
        try {
            final ViewGroup parent = (ViewGroup) hintView.getParent();
            if (parent != null) {
                parent.removeView(hintView);
            }
        } catch (Throwable ignored) {
            // 视图已随页面销毁
        }
        if (currentHint == hintView) {
            currentHint = null;
        }
    }

    private static String buildText(Hooks hooks, Object message) {
        final Object owner = hooks.get(message, "messageOwner");
        if (owner == null) {
            return null;
        }
        final int date = hooks.getInt(owner, "date", 0);
        if (date == 0) {
            return null;
        }
        final StringBuilder text = new StringBuilder();
        appendLine(text, hooks, "formatPmSentDate", date);
        final int editDate = hooks.getInt(owner, "edit_date", 0);
        if (editDate != 0) {
            appendLine(text, hooks, "formatPmEditedDate", editDate);
        }
        final Object forward = hooks.get(owner, "fwd_from");
        if (forward != null) {
            final int forwardDate = hooks.getInt(forward, "date", 0);
            if (forwardDate != 0) {
                appendLine(text, hooks, "formatPmFwdDate", forwardDate);
            }
        }
        return text.length() == 0 ? null : text.toString();
    }

    private static void appendLine(StringBuilder text, Hooks hooks, String method, int date) {
        final Object formatted = hooks.callStatic(
                LOCALE_CONTROLLER, method, Long.valueOf(date));
        if (!(formatted instanceof String)) {
            return;
        }
        String line = (String) formatted;
        if (line.length() == 0 || line.startsWith("LOC_ERR")) {
            return;
        }
        line = TimeTexts.injectSeconds(hooks, line, date * 1000L);
        if (text.length() > 0) {
            text.append('\n');
        }
        text.append(line);
    }

    private static Object findChatActivity(Hooks hooks, Object cell, Context context) {
        try {
            final Object delegate = hooks.get(cell, "delegate");
            if (delegate != null) {
                for (Class<?> type = delegate.getClass(); type != null; type = type.getSuperclass()) {
                    for (Field field : type.getDeclaredFields()) {
                        if (CHAT_ACTIVITY.equals(field.getType().getName())) {
                            field.setAccessible(true);
                            final Object owner = field.get(delegate);
                            if (owner != null) {
                                return owner;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // 退回 Context 链查找
        }
        Context current = context;
        for (int i = 0; i < 8 && current != null; i++) {
            for (Class<?> type = current.getClass(); type != null; type = type.getSuperclass()) {
                if (CHAT_ACTIVITY.equals(type.getName())) {
                    return current;
                }
            }
            if (!(current instanceof ContextWrapper)) {
                break;
            }
            final Context base = ((ContextWrapper) current).getBaseContext();
            if (base == null || base == current) {
                break;
            }
            current = base;
        }
        return null;
    }

    private static void toast(Context context, String text) {
        try {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
            // 没有可用的 Context 时不再提示
        }
    }

    private static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static float density(Object cell) {
        try {
            return ((View) cell).getResources().getDisplayMetrics().density;
        } catch (Throwable ignored) {
            return 1f;
        }
    }

    private static float floatValue(Object value) {
        return value instanceof Number ? ((Number) value).floatValue() : 0f;
    }
}
