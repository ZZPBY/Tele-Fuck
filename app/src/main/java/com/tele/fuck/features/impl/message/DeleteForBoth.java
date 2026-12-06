package com.tele.fuck.features.impl.message;

import android.view.View;
import android.view.ViewGroup;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 同时删除对方消息：删除确认框里的「同时删除对方消息」复选框默认勾选。
 *
 * <p>锚点（Telegram 13.4.4，{@code org/telegram/ui/Components/AlertsCreator.java}）：</p>
 * <ul>
 *   <li>{@code AlertsCreator#createDeleteMessagesAlert(...)}（7670 行）——进入/退出时维护
 *       一个「正在构建删除消息对话框」的作用域标记，避免误伤其它对话框的同款复选框；</li>
 *   <li>{@code org.telegram.ui.ActionBar.AlertDialog$Builder#setView(View)}（AlertDialog 1973 行）——
 *       作用域内传进来的 View 就是装复选框的 {@code FrameLayout}（7990/8049 行），
 *       此时 8044 行已经设置过 {@code setOnClickListener}。</li>
 * </ul>
 *
 * <p>参考实现（TAuxiliary C1301）依赖三件易碎物：全局 {@code View#setOnClickListener}、
 * 本地化文本 {@code indexOf('%')}、lambda 捕获字段名 {@code f$0}。这里全部绕开：</p>
 * <ol>
 *   <li>只在 {@code createDeleteMessagesAlert} 的同步调用栈里动手，
 *       不会碰到「清空聊天」对话框里的同款复选框；</li>
 *   <li>不依赖本地化文本：作用域内 {@code setView} 的视图树里出现的 {@code CheckBoxCell}
 *       就是目标复选框（该方法里只有两处 {@code setView}，都是它）；</li>
 *   <li>不依赖捕获字段名：扫描点击监听器上任意 {@code boolean[]} 字段并置位；
 *       万一读不到监听器（隐藏 API 限制），退回 {@code performClick()}
 *       让原生 lambda 自己完成「置 true + 勾选」，再不行就保持未勾选、绝不误导用户。</li>
 * </ol>
 *
 * <p>改的是「默认值」：用户仍可点复选框取消，模块不会自己发出删除请求。</p>
 */
public final class DeleteForBoth extends Feature {

    public static final String ID = "deleteMessagesOptionAlso";

    private static final String ALERTS_CREATOR = "org.telegram.ui.Components.AlertsCreator";
    private static final String DIALOG_BUILDER = "org.telegram.ui.ActionBar.AlertDialog$Builder";
    private static final String CHECK_BOX_CELL = "org.telegram.ui.Cells.CheckBoxCell";

    /** 当前线程是否正在执行 createDeleteMessagesAlert（嵌套深度）。 */
    private static final ThreadLocal<int[]> SCOPE = new ThreadLocal<int[]>();

    public DeleteForBoth() {
        super(ID, "同时删除对方消息",
                "删除消息时默认勾选「同时删除对方消息」，用户仍可手动取消",
                false, GROUP_MESSAGE);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        try {
            installScope(hooks);
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }
        try {
            count += installBuilderAnchor(hooks, cellClass(hooks));
        } catch (Throwable ignored) {
            // 锚点缺失
        }
        return count;
    }

    // ------------------------------------------------------------------
    // 作用域：createDeleteMessagesAlert
    // ------------------------------------------------------------------

    private void installScope(final Hooks hooks) throws Throwable {
        Method method = hooks.anyMethod(ALERTS_CREATOR, "createDeleteMessagesAlert", -1);
        hooks.hook(method, "tf." + ID + ".scope", chain -> {
            if (!hooks.on(ID)) {
                return chain.proceed();
            }
            enterScope();
            try {
                return chain.proceed();
            } finally {
                exitScope();
            }
        });
    }

    private static void enterScope() {
        int[] depth = SCOPE.get();
        if (depth == null) {
            depth = new int[1];
            SCOPE.set(depth);
        }
        depth[0]++;
    }

    private static void exitScope() {
        int[] depth = SCOPE.get();
        if (depth == null) {
            return;
        }
        if (--depth[0] <= 0) {
            SCOPE.remove();
        }
    }

    private static boolean inScope() {
        int[] depth = SCOPE.get();
        return depth != null && depth[0] > 0;
    }

    // ------------------------------------------------------------------
    // 锚点：AlertDialog.Builder#setView
    // ------------------------------------------------------------------

    private int installBuilderAnchor(final Hooks hooks, final Class<?> cellClass) throws Throwable {
        Method method = hooks.method(DIALOG_BUILDER, "setView", View.class);
        hooks.hook(method, "tf." + ID + ".setView", chain -> {
            if (hooks.on(ID) && inScope()) {
                patchView(hooks, chain.getArg(0), cellClass);
            }
            return chain.proceed();
        });
        return 1;
    }

    private static Class<?> cellClass(Hooks hooks) {
        try {
            return hooks.cls(CHECK_BOX_CELL);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void patchView(Hooks hooks, Object view, Class<?> cellClass) {
        if (view == null) {
            return;
        }
        if (cellClass != null && cellClass.isInstance(view)) {
            patchCell(hooks, view);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                patchView(hooks, group.getChildAt(i), cellClass);
            }
        }
    }

    private void patchCell(Hooks hooks, Object cell) {
        if (Boolean.TRUE.equals(hooks.call(cell, "isChecked"))) {
            return; // 已经勾上了，不覆盖原生默认值
        }
        Object info = hooks.get(cell, "mListenerInfo");
        Object listener = info == null ? null : hooks.get(info, "mOnClickListener");
        if (forceCapturedTrue(listener)) {
            hooks.call(cell, "setChecked", Boolean.TRUE, Boolean.FALSE);
        } else {
            // 读不到监听器（隐藏 API 限制等）：让原生点击 lambda 自己完成 toggle；
            // 还是不行就保持未勾选 —— 宁可不生效，也不给用户一个「看起来会同时删除」的假象。
            hooks.call(cell, "performClick");
        }
    }

    /**
     * 点击监听器是「toggle {@code deleteForAll[0]}」的 lambda；捕获变量的字段名随构建工具变化
     * （参考实现里是 {@code f$0}，也可能是 {@code arg$1}），所以按类型找 {@code boolean[]}。
     */
    private static boolean forceCapturedTrue(Object listener) {
        if (listener == null) {
            return false;
        }
        boolean patched = false;
        for (Class<?> type = listener.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            Field[] fields;
            try {
                fields = type.getDeclaredFields();
            } catch (Throwable ignored) {
                continue;
            }
            for (Field field : fields) {
                if (field.getType() != boolean[].class) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    boolean[] captured = (boolean[]) field.get(listener);
                    if (captured != null && captured.length > 0) {
                        captured[0] = true;
                        patched = true;
                    }
                } catch (Throwable ignored) {
                    // 单个字段读不到不影响其它字段
                }
            }
        }
        return patched;
    }
}
