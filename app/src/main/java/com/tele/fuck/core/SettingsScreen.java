package com.tele.fuck.core;

import android.app.Activity;
import android.widget.Toast;

import com.tele.fuck.features.Features;
import com.tele.fuck.ui.TfSettingsDialog;

/**
 * Tele-Fuck 设置面板（跑在 Telegram 进程内）。
 *
 * <p>真正的 UI 在 {@link TfSettingsDialog}（方案 A「原生 · Telegram」）。这里保留原有入口，
 * 并集中提供「已开启多少项」的统计，供设置列表里的入口行复用。</p>
 */
public final class SettingsScreen {

    private SettingsScreen() {
    }

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        Prefs.attach(activity);
        try {
            TfSettingsDialog.show(activity);
        } catch (Throwable t) {
            Logs.e("Tele-Fuck", "settings panel failed", t);
            try {
                Toast.makeText(activity, "设置面板打开失败，详情见日志", Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
                // Toast 失败不影响宿主
            }
        }
    }

    /** 设置页可见项里已开启的数量。 */
    public static int enabledCount() {
        int enabled = 0;
        for (Feature feature : Features.visible()) {
            if (Prefs.on(feature.id, Features.defaultOn(feature))) {
                enabled++;
            }
        }
        return enabled;
    }

    /** 设置页可见项总数（42）。 */
    public static int visibleCount() {
        return Features.visible().size();
    }
}
