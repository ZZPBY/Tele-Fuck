package com.tele.fuck.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;

/**
 * 方案 A「原生 · Telegram」的设计令牌。
 *
 * <p>设置面板跑在 Telegram 进程里，颜色优先读宿主主题（反射 {@code Theme.getColor(int)}），
 * 这样换主题 / 深色 / 第三方主题都能跟上；读不到时用 A 方案的兜底色。
 * 模块自己的 App 直接用 A 方案的亮/暗两套色值，不依赖宿主。</p>
 */
public final class UiTokens {

    public final boolean host;
    public final boolean dark;

    public final int bg;
    public final int surface;
    public final int surface2;
    public final int text;
    public final int text2;
    public final int accent;
    public final int ok;
    public final int divider;
    public final int chip;
    public final int switchOff;
    public final int switchOn;

    /** 摘要/主卡渐变的三个色标（左上 → 右下）。 */
    public final int[] hero;
    public final int heroInk;
    public final int heroSub;
    public final int heroMeta;
    public final int heroGhost;
    public final int heroGhostLine;
    public final int heroBtn;
    public final int heroBtnInk;

    private final float density;

    private UiTokens(Context context, boolean host, boolean dark, int bg, int surface, int surface2,
                     int text, int text2, int accent, int ok, int divider, int chip,
                     int switchOff, int switchOn, int[] hero, int heroInk) {
        this.density = context.getResources().getDisplayMetrics().density;
        this.host = host;
        this.dark = dark;
        this.bg = bg;
        this.surface = surface;
        this.surface2 = surface2;
        this.text = text;
        this.text2 = text2;
        this.accent = accent;
        this.ok = ok;
        this.divider = divider;
        this.chip = chip;
        this.switchOff = switchOff;
        this.switchOn = switchOn;
        this.hero = hero;
        this.heroInk = heroInk;
        this.heroSub = withAlpha(heroInk, 0.82f);
        this.heroMeta = withAlpha(heroInk, 0.68f);
        this.heroGhost = heroInk == Color.WHITE ? 0x26FFFFFF : 0x3DFFFFFF;
        this.heroGhostLine = heroInk == Color.WHITE ? 0x4DFFFFFF : 0x66FFFFFF;
        this.heroBtn = heroInk == Color.WHITE ? Color.WHITE : 0xFFF7FAFF;
        this.heroBtnInk = heroInk == Color.WHITE ? mix(accent, 0xFF07182C, 0.25f) : 0xFF0F1621;
    }

    // ------------------------------------------------------------------
    // 两个入口
    // ------------------------------------------------------------------

    /** 设置面板：优先宿主主题。 */
    public static UiTokens forHost(Context context) {
        boolean systemDark = isNight(context);
        int fallbackBg = systemDark ? 0xFF0E1621 : 0xFFEFF1F4;
        int bg = colorOrZero(context, "key_windowBackgroundGray");
        if (Color.alpha(bg) == 0) {
            bg = colorOrZero(context, "key_windowBackgroundWhite");
            if (Color.alpha(bg) == 0) {
                bg = fallbackBg;
            }
        }
        boolean dark = luminance(bg) < 0.45f;
        int fallbackCard = dark ? 0xFF17212B : 0xFFFFFFFF;
        int surface = colorOrZero(context, "key_windowBackgroundWhite");
        if (Color.alpha(surface) == 0) {
            surface = fallbackCard;
        }
        int text = colorOrZero(context, "key_windowBackgroundWhiteBlackText");
        if (Color.alpha(text) == 0) {
            text = dark ? 0xFFF1F5F9 : 0xFF0F1621;
        }
        int text2 = colorOrZero(context, "key_windowBackgroundWhiteGrayText2");
        if (Color.alpha(text2) == 0) {
            text2 = dark ? 0xFF7D8E9E : 0xFF6F7986;
        }
        int accent = colorOrZero(context, "key_windowBackgroundWhiteBlueHeader");
        if (Color.alpha(accent) == 0) {
            accent = colorOrZero(context, "key_switchTrackChecked");
        }
        if (Color.alpha(accent) == 0) {
            accent = dark ? 0xFF58A9F5 : 0xFF3390EC;
        }
        int switchOn = colorOrZero(context, "key_switchTrackChecked");
        if (Color.alpha(switchOn) == 0) {
            switchOn = accent;
        }
        int switchOff = colorOrZero(context, "key_switchTrack");
        if (Color.alpha(switchOff) == 0) {
            switchOff = dark ? 0xFF2B3A49 : 0xFFE2E6EB;
        }
        int ok = dark ? 0xFF7BD88F : 0xFF2F9E4F;
        int divider = colorOrZero(context, "key_divider");
        if (Color.alpha(divider) == 0) {
            divider = mix(bg, text, 0.075f);
        }
        int surface2 = mix(surface, bg, 0.45f);
        int chip = withAlpha(accent, dark ? 0.17f : 0.11f);
        int ink = luminance(accent) > 0.66f ? 0xFF0F1621 : Color.WHITE;
        int[] hero = heroFor(accent, dark);
        return new UiTokens(context, true, dark, bg, surface, surface2, text, text2, accent, ok,
                divider, chip, switchOff, switchOn, hero, ink);
    }

    /** 模块 App：A 方案固定色，跟随系统深浅。 */
    public static UiTokens forApp(Context context) {
        boolean dark = isNight(context);
        if (dark) {
            return new UiTokens(context, false, true,
                    0xFF0E1621, 0xFF17212B, 0xFF1C2A37, 0xFFF1F5F9, 0xFF7D8E9E,
                    0xFF58A9F5, 0xFF7BD88F, 0xFF202C38, 0xFF1A2C3D,
                    0xFF2B3A49, 0xFF58A9F5,
                    new int[]{0xFF2F7FD6, 0xFF2768B9, 0xFF245FA9}, Color.WHITE);
        }
        return new UiTokens(context, false, false,
                0xFFEFF1F4, 0xFFFFFFFF, 0xFFF5F7F9, 0xFF0F1621, 0xFF6F7986,
                0xFF3390EC, 0xFF2F9E4F, 0x140F1621, 0xFFEAF3FE,
                0xFFE2E6EB, 0xFF3390EC,
                new int[]{0xFF48A2F6, 0xFF2F86E6, 0xFF2A75D4}, Color.WHITE);
    }

    private static int[] heroFor(int accent, boolean dark) {
        int top = mix(accent, Color.WHITE, dark ? 0.06f : 0.20f);
        int mid = accent;
        int bottom = mix(accent, Color.BLACK, dark ? 0.32f : 0.18f);
        return new int[]{top, mid, bottom};
    }

    // ------------------------------------------------------------------
    // 基础工具
    // ------------------------------------------------------------------

    public int dp(float value) {
        return (int) (value * density + 0.5f);
    }

    public int dp(int value) {
        return (int) (value * density + 0.5f);
    }

    public Drawable round(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    public Drawable roundStroke(int fill, int stroke, float radiusDp, float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(Math.max(1, dp(strokeDp)), stroke);
        return d;
    }

    /** App 卡片：亮色纯白 + 轻阴影；深色加 1dp 描边。 */
    public Drawable cardBg() {
        return dark ? roundStroke(surface, divider, 18f, 1f) : round(surface, 18f);
    }

    public Drawable chipBg(boolean active) {
        if (active) {
            return roundStroke(chip, withAlpha(accent, 0.24f), 999f, 1f);
        }
        return roundStroke(surface, divider, 999f, 1f);
    }

    public Drawable rippleCircle(int rippleColor) {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), null, mask);
    }

    public Drawable rippleRound(int rippleColor, float radiusDp) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(radiusDp));
        GradientDrawable content = new GradientDrawable();
        content.setColor(Color.TRANSPARENT);
        content.setCornerRadius(dp(radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    public Drawable rippleRound(int fill, int rippleColor, float radiusDp) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(radiusDp));
        GradientDrawable content = new GradientDrawable();
        content.setColor(fill);
        content.setCornerRadius(dp(radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    public Drawable rippleWrap(Drawable content, int rippleColor, float radiusDp) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    public int groupColor(int group) {
        if (dark) {
            switch (group) {
                case 1: return 0xFF63C97A;
                case 2: return 0xFFE9B458;
                case 3: return 0xFFA98BFF;
                case 4: return 0xFFF07AA2;
                case 5: return 0xFF94A3B8;
                default: return 0xFF5EA8F2;
            }
        }
        switch (group) {
            case 1: return 0xFF2FA84F;
            case 2: return 0xFFE09A2E;
            case 3: return 0xFF8B5CF6;
            case 4: return 0xFFDE5C8A;
            case 5: return 0xFF64748B;
            default: return 0xFF3390EC;
        }
    }

    public int groupIconBg(int group) {
        return withAlpha(groupColor(group), dark ? 0.19f : 0.12f);
    }

    public int press() {
        return dark ? 0x22FFFFFF : 0x14000000;
    }

    // ------------------------------------------------------------------
    // 颜色 / 反射
    // ------------------------------------------------------------------

    public static int withAlpha(int color, float alpha) {
        int a = (int) (Color.alpha(color) * Math.max(0f, Math.min(1f, alpha)) + 0.5f);
        return (a << 24) | (color & 0x00FFFFFF);
    }

    public static int mix(int a, int b, float ratio) {
        float r = Math.max(0f, Math.min(1f, ratio));
        int aa = (int) (Color.alpha(a) * (1 - r) + Color.alpha(b) * r);
        int rr = (int) (Color.red(a) * (1 - r) + Color.red(b) * r);
        int gg = (int) (Color.green(a) * (1 - r) + Color.green(b) * r);
        int bb = (int) (Color.blue(a) * (1 - r) + Color.blue(b) * r);
        return (aa << 24) | (rr << 16) | (gg << 8) | bb;
    }

    public static float luminance(int color) {
        float r = Color.red(color) / 255f;
        float g = Color.green(color) / 255f;
        float b = Color.blue(color) / 255f;
        return 0.2126f * r + 0.7152f * g + 0.0722f * b;
    }

    public static boolean isNight(Context context) {
        try {
            int mode = context.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            return mode == Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static Typeface regular() {
        return Typeface.create("sans-serif", Typeface.NORMAL);
    }

    public static Typeface medium() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    public static Typeface bold() {
        return Typeface.create("sans-serif", Typeface.BOLD);
    }

    /** 反射取宿主主题色；失败 / 透明返回 0。 */
    private static int colorOrZero(Context context, String key) {
        try {
            Class<?> theme = com.tele.fuck.core.Version.load("org.telegram.ui.ActionBar.Theme");
            int keyValue = theme.getField(key).getInt(null);
            Object color = theme.getMethod("getColor", int.class).invoke(null, keyValue);
            if (color instanceof Integer) {
                int value = (Integer) color;
                return Color.alpha(value) == 0 && !"key_divider".equals(key) ? 0 : value;
            }
        } catch (Throwable ignored) {
            // 没注入主题 / 字段改名 / 混淆构建
        }
        return 0;
    }
}
