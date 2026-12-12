package com.tele.fuck.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;

/**
 * 让 App 页（MainActivity / ChangelogActivity）在 Android 15 强制 edge-to-edge 下仍然能正确避让系统栏。
 *
 * <p>只使用 API 26 已存在的类/方法；API 30+ 的 edge-to-edge 入口单独判断。
 * 状态栏图标用兼容的 systemUiVisibility 标志，避免在老系统上加载 API 30 类。</p>
 */
public final class EdgeToEdge {

    private EdgeToEdge() {
    }

    public static void apply(Activity activity, View content, UiTokens t) {
        Window window = activity.getWindow();
        if (window == null || content == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(t.bg));

        boolean edge = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
        if (edge) {
            window.setDecorFitsSystemWindows(false);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                window.setNavigationBarContrastEnforced(false);
            }
            content.setOnApplyWindowInsetsListener((view, insets) -> {
                view.setPadding(view.getPaddingLeft(), insets.getSystemWindowInsetTop(),
                        view.getPaddingRight(), insets.getSystemWindowInsetBottom());
                return insets;
            });
            content.requestApplyInsets();
        } else {
            window.setStatusBarColor(t.bg);
            window.setNavigationBarColor(t.bg);
        }

        View decor = window.getDecorView();
        if (edge) {
            Api30.appearance(window, t.dark);
            return;
        }
        int flags = decor.getSystemUiVisibility();
        flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        if (t.dark) {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
    }

    /** API 30+ 才加载的类，避免老系统解析 WindowInsetsController。 */
    private static final class Api30 {
        static void appearance(Window window, boolean dark) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(dark ? 0 : mask, mask);
            }
        }
    }
}
