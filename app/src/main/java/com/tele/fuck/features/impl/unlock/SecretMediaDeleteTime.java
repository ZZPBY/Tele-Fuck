package com.tele.fuck.features.impl.unlock;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.NumberPicker;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.List;

/**
 * 自定义私密媒体删除时间（对应参考实现的 addSecretMediaCustomTimeOption / C0874）。
 *
 * <p>锚点：{@code org.telegram.ui.Components.CaptionPhotoViewer} 的构造器（after）。
 * 13.4.4 的构造器（:70-179）里给 {@code timerButton} 绑了原生点击监听，弹
 * {@code ItemOptions} 菜单（查看一次 / 3 / 10 / 30 / 不删除）。after 钩子拿到
 * {@code timerButton} 后包一层监听：</p>
 * <ul>
 *   <li>开关打开：弹自建菜单 —— 查看一次 / 3 秒 / 10 秒 / 30 秒 / 不删除 / 自定义…；
 *       自定义用 {@code NumberPicker} 取 1–60 秒，最后反射调用私有的 {@code changeTimer(int)}
 *       （它同时更新 UI 并触发 onTTLChange）；</li>
 *   <li>开关关闭：把点击原样转给原生监听（通过 {@code View.mListenerInfo} 反射取到），
 *       所以关掉时与原生行为完全一致；取不到原生监听时退回「只含原生 5 项」的平台对话框，
 *       保证按钮不会失效。</li>
 * </ul>
 *
 * <p>参考实现用 Telegram 自己的 {@code ItemOptions + AlertDialog}；这里按可行性报告建议
 * 降级为平台 {@code AlertDialog + NumberPicker}（外观略不同、行为一致、风险低，且 Telegram
 * 主题本身定义了 android:alertDialogTheme，明暗色都能用）。</p>
 *
 * <p>开关默认关：避免和「始终显示私密媒体按钮」互相干扰。是否生效在点击时实时判断，
 * 不需要重建查看器。</p>
 */
public final class SecretMediaDeleteTime extends Feature {

    private static final String ID = "addSecretMediaCustomTimeOption";
    /** CaptionPhotoViewer 内置的 SHOW_ONCE 值。 */
    private static final int SHOW_ONCE = 0x7FFFFFFF;

    public SecretMediaDeleteTime() {
        super(ID, "自定义私密媒体删除时间",
                "私密媒体计时菜单增加「自定义」：1–60 秒（原生只有 查看一次/3/10/30/不删除）",
                false, GROUP_UNLOCK);
    }

    @Override
    public int install(final Hooks hooks) throws Throwable {
        int count = 0;
        try {
            List<Constructor<?>> constructors = hooks.ctors(
                    "org.telegram.ui.Components.CaptionPhotoViewer");
            if (constructors.isEmpty()) {
                throw new NoSuchMethodException("CaptionPhotoViewer");
            }
            int index = 0;
            int installed = 0;
            for (Constructor<?> constructor : constructors) {
                final int hookIndex = index++;
                try {
                    hooks.hook(constructor, "tf." + ID + ".ctor." + hookIndex, chain -> {
                        Object result = chain.proceed();
                        wrapClickListener(hooks, chain.getThisObject());
                        return result;
                    });
                    installed++;
                } catch (Throwable ignored) {
                    // 单个构造器装不上不影响其它构造器
                }
            }
            if (installed > 0) {
                count++;
            }
        } catch (Throwable ignored) {
            // 锚点缺失：功能在宿主上不生效，模块照常工作
        }
        return count;
    }

    private void wrapClickListener(Hooks hooks, Object viewer) {
        if (viewer == null) {
            return;
        }
        Object field = hooks.get(viewer, "timerButton");
        if (!(field instanceof ImageView)) {
            return;
        }
        ImageView timerButton = (ImageView) field;
        View.OnClickListener current = listenerOf(timerButton);
        if (current instanceof TimerClickListener && ((TimerClickListener) current).viewer == viewer) {
            return;
        }
        timerButton.setOnClickListener(new TimerClickListener(hooks, viewer, current));
    }

    /** 取 View 当前设置的原生 OnClickListener（hidden API；取不到返回 null，走降级路径）。 */
    private View.OnClickListener listenerOf(View view) {
        try {
            Field listenerInfoField = View.class.getDeclaredField("mListenerInfo");
            listenerInfoField.setAccessible(true);
            Object info = listenerInfoField.get(view);
            if (info == null) {
                return null;
            }
            Field clickField = info.getClass().getDeclaredField("mOnClickListener");
            clickField.setAccessible(true);
            Object listener = clickField.get(info);
            return listener instanceof View.OnClickListener ? (View.OnClickListener) listener : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 包在原生监听外面：开关打开走自建菜单，关闭时原样转给原生监听。 */
    private final class TimerClickListener implements View.OnClickListener {

        private final Hooks hooks;
        private final Object viewer;
        private final View.OnClickListener original;

        TimerClickListener(Hooks hooks, Object viewer, View.OnClickListener original) {
            this.hooks = hooks;
            this.viewer = viewer;
            this.original = original;
        }

        @Override
        public void onClick(View anchor) {
            if (!hooks.on(ID)) {
                if (original != null) {
                    original.onClick(anchor);
                } else {
                    // 拿不到原生监听时的降级：只给原生那 5 个选项，行为等价、外观不同
                    hideHint(hooks, viewer);
                    showMenu(hooks, viewer, anchor, false);
                }
                return;
            }
            hideHint(hooks, viewer);
            showMenu(hooks, viewer, anchor, true);
        }
    }

    private void hideHint(Hooks hooks, Object viewer) {
        hooks.call(hooks.get(viewer, "hint"), "hide");
    }

    private void showMenu(final Hooks hooks, final Object viewer, View anchor, boolean withCustom) {
        final Context context = anchor.getContext();
        if (context == null) {
            return;
        }
        final int[] values = new int[]{SHOW_ONCE, 3, 10, 30, 0};
        String[] items;
        if (withCustom) {
            items = new String[]{"查看一次", "3 秒", "10 秒", "30 秒", "不删除", "自定义…"};
        } else {
            items = new String[]{"查看一次", "3 秒", "10 秒", "30 秒", "不删除"};
        }
        new AlertDialog.Builder(context)
                .setTitle("私密媒体删除时间")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which >= 0 && which < values.length) {
                            changeTimer(hooks, viewer, values[which]);
                        } else {
                            showCustomDialog(hooks, viewer, context);
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showCustomDialog(final Hooks hooks, final Object viewer, Context context) {
        if (context == null) {
            return;
        }
        final NumberPicker picker = new NumberPicker(context);
        picker.setMinValue(1);
        picker.setMaxValue(60);
        picker.setWrapSelectorWheel(false);
        int current = hooks.getInt(viewer, "timer", 10);
        picker.setValue(current >= 1 && current <= 60 ? current : 10);

        FrameLayout container = new FrameLayout(context);
        int padding = (int) (16 * context.getResources().getDisplayMetrics().density);
        container.setPadding(padding, padding, padding, padding);
        container.addView(picker, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL));

        new AlertDialog.Builder(context)
                .setTitle("自定义私密媒体删除时间（秒）")
                .setView(container)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        changeTimer(hooks, viewer, picker.getValue());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 反射调用 CaptionPhotoViewer 私有的 changeTimer(int)：更新 UI 并触发 onTTLChange。 */
    private void changeTimer(Hooks hooks, Object viewer, int value) {
        hooks.call(viewer, "changeTimer", Integer.valueOf(value));
    }
}
