package com.tele.fuck;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.tele.fuck.core.Version;
import com.tele.fuck.features.Features;
import com.tele.fuck.ui.AppSettingsDialog;
import com.tele.fuck.ui.ChangelogData;
import com.tele.fuck.ui.EdgeToEdge;
import com.tele.fuck.ui.TfGradientCard;
import com.tele.fuck.ui.TfIconView;
import com.tele.fuck.ui.TfIcons;
import com.tele.fuck.ui.UiTokens;

import java.util.List;

/**
 * 模块自己的界面（方案 A「原生 · Telegram」）。
 *
 * <p>功能开关都在 Telegram 设置里，这里只负责：装好了没有、怎么用、日志怎么查看、更新了什么。
 * 不依赖 res 里的 drawable，图标全部由 {@link TfIcons} 手绘，保证测试编译也不需要生成的 R。</p>
 */
public class MainActivity extends Activity {

    private UiTokens t;
    private ScrollView scroll;
    private View stepsCard;
    private View docsButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        t = UiTokens.forApp(this);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(t.bg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(18), dp(16), dp(26));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        buildHeader(root);
        buildHero(root);
        buildQuick(root);
        buildSteps(root);
        buildSupport(root);
        buildChangelog(root);
        buildCompat(root);
        buildFooter(root);

        applyDocsVisibility();
        setContentView(scroll);
        EdgeToEdge.apply(this, scroll, t);
    }

    // ------------------------------------------------------------------
    // 页面
    // ------------------------------------------------------------------

    private void buildHeader(LinearLayout root) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.TOP);

        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);

        TextView eyebrow = text("LSPOSED MODULE · " + Version.MODULE_VERSION,
                9f, UiTokens.medium(), t.accent);
        eyebrow.setLetterSpacing(0.16f);
        block.addView(eyebrow, matchWrap());

        TextView title = text("Tele-Fuck", 30f, UiTokens.bold(), t.text);
        title.setLetterSpacing(-0.03f);
        title.setLineSpacing(0f, 1.04f);
        title.setPadding(0, dp(4), 0, dp(3));
        block.addView(title, matchWrap());

        TextView sub = text("Telegram 增强模块 · " + Features.all().size() + " 项功能",
                10.5f, UiTokens.regular(), t.text2);
        block.addView(sub, matchWrap());
        head.addView(block, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        docsButton = headerButton(TfIcons.CODE, "GitHub 仓库", v -> openGithub());
        LinearLayout.LayoutParams ghParams = new LinearLayout.LayoutParams(dp(38), dp(38));
        ghParams.topMargin = dp(4);
        head.addView(docsButton, ghParams);

        FrameLayout settings = headerButton(TfIcons.GEAR, "设置", v -> openSettings());
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(dp(38), dp(38));
        settingsParams.topMargin = dp(4);
        settingsParams.leftMargin = dp(7);
        head.addView(settings, settingsParams);

        root.addView(head, matchWrap());
    }

    private FrameLayout headerButton(int iconId, String description, View.OnClickListener click) {
        FrameLayout button = new FrameLayout(this);
        button.setBackground(t.rippleWrap(t.roundStroke(t.surface, t.divider, 19f, 1f),
                t.press(), 19f));
        button.setElevation(dp(1));
        button.setContentDescription(description);
        TfIconView iconView = icon(iconId, t.text2, 17);
        button.addView(iconView, new FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER));
        button.setOnClickListener(click);
        return button;
    }

    private void buildHero(LinearLayout root) {
        TfGradientCard hero = new TfGradientCard(this, t.hero, 22f, 6f);
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(16), dp(15), dp(16), dp(15));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout live = new LinearLayout(this);
        live.setOrientation(LinearLayout.HORIZONTAL);
        live.setGravity(Gravity.CENTER_VERTICAL);
        live.setPadding(dp(8), dp(4), dp(9), dp(4));
        live.setBackground(t.round(0x2EFFFFFF, 999f));
        View dot = new View(this);
        dot.setBackground(t.round(0xFFA8F0BC, 999f));
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(5), dp(5));
        dotParams.rightMargin = dp(6);
        live.addView(dot, dotParams);
        live.addView(text(hasLogs() ? "模块已生效" : "已安装 · 等待日志",
                9.5f, UiTokens.medium(), t.heroInk));
        top.addView(live, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView meta = text("3 个客户端 · 2 个包名", 9f, UiTokens.regular(), t.heroMeta);
        meta.setSingleLine(true);
        top.addView(meta);
        inner.addView(top, matchWrap());

        TextView title = text(Features.all().size() + " 项增强\n已准备就绪",
                23.5f, UiTokens.bold(), t.heroInk);
        title.setLineSpacing(0f, 1.2f);
        title.setPadding(0, dp(12), 0, 0);
        inner.addView(title, matchWrap());

        TextView sub = text("Telegram " + Version.TELEGRAM_VERSION + " · 无混淆构建 · 仅本地修改",
                10f, UiTokens.regular(), t.heroSub);
        sub.setPadding(0, dp(5), 0, 0);
        inner.addView(sub, matchWrap());

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, dp(12), 0, 0);
        TextView open = heroButton("打开 Telegram", true, v -> openTelegram());
        buttons.addView(open, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));
        TextView steps = heroButton("使用步骤", false, v -> scrollToSteps());
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        sp.leftMargin = dp(8);
        buttons.addView(steps, sp);
        inner.addView(buttons, matchWrap());

        hero.addView(inner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.topMargin = dp(4);
        hp.bottomMargin = dp(11);
        root.addView(hero, hp);
    }

    private void buildQuick(LinearLayout root) {
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        quick.addView(tile(TfIcons.LIST, "查看日志", v -> openLogView()),
                new LinearLayout.LayoutParams(0, dp(74), 1f));
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, dp(74), 1f);
        p2.leftMargin = dp(8);
        quick.addView(tile(TfIcons.DOC, "更新日志", v -> openChangelog()), p2);
        LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(0, dp(74), 1f);
        p3.leftMargin = dp(8);
        quick.addView(tile(TfIcons.LIST, "使用步骤", v -> scrollToSteps()), p3);
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qp.bottomMargin = dp(10);
        root.addView(quick, qp);
    }

    private void buildSteps(LinearLayout root) {
        LinearLayout card = newCard();
        cardHead(card, "三步启用", "约 30 秒");

        String[][] steps = new String[][]{
                {"在 LSPosed 启用模块", "勾选 Telegram 的三个客户端与两个包名"},
                {"强制停止后重新打开", "让模块在 Telegram 启动时注入"},
                {"Telegram 设置 → Tele-Fuck",
                        "按需打开 " + Features.visible().size() + " 个开关，改完立即生效"}
        };
        for (int i = 0; i < steps.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);
            if (i > 0) {
                row.setPadding(0, dp(7), 0, 0);
            }

            TextView num = text(String.valueOf(i + 1), 9.5f, UiTokens.bold(), t.accent);
            num.setGravity(Gravity.CENTER);
            num.setBackground(t.round(t.chip, 999f));
            LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(dp(19), dp(19));
            np.topMargin = dp(1);
            np.rightMargin = dp(9);
            row.addView(num, np);

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(text(steps[i][0], 10.5f, UiTokens.medium(), t.text), matchWrap());
            TextView desc = text(steps[i][1], 8.5f, UiTokens.regular(), t.text2);
            desc.setPadding(0, dp(1), 0, 0);
            texts.addView(desc, matchWrap());
            row.addView(texts, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            card.addView(row, matchWrap());
        }
        root.addView(card, cardParams());
        stepsCard = card;
    }

    private void buildSupport(LinearLayout root) {
        LinearLayout card = newCard();
        cardHead(card, "支持客户端", "3 / 3 已支持");

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.addView(supportChip("主版"), supportChipParams(false));
        chips.addView(supportChip("华为版"), supportChipParams(true));
        chips.addView(supportChip("Web 版"), supportChipParams(true));
        card.addView(chips, matchWrap());

        TextView note = text("两个包名：org.telegram.messenger · org.telegram.messenger.web",
                8.5f, UiTokens.regular(), t.text2);
        note.setPadding(0, dp(7), 0, 0);
        card.addView(note, matchWrap());
        root.addView(card, cardParams());
    }

    private void buildChangelog(LinearLayout root) {
        LinearLayout card = newCard();
        TextView more = cardHead(card, "更新日志", "全部 ›");
        more.setOnClickListener(v -> openChangelog());

        List<ChangelogData.Section> sections = ChangelogData.load(this);
        ChangelogData.Section latest = sections.get(0);
        LinearLayout change = new LinearLayout(this);
        change.setOrientation(LinearLayout.HORIZONTAL);
        change.setGravity(Gravity.TOP);

        TextView version = text(latest.version, 8f, UiTokens.bold(), t.accent);
        version.setBackground(t.round(t.chip, 5f));
        version.setPadding(dp(5), dp(2), dp(5), dp(2));
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.rightMargin = dp(8);
        change.addView(version, vp);

        String line = latest.lines.isEmpty() ? "本次更新内容见更新日志页。" : latest.lines.get(0);
        TextView body = text(line, 9f, UiTokens.regular(), t.text2);
        body.setLineSpacing(dp(2), 1f);
        body.setMaxLines(2);
        body.setEllipsize(TextUtils.TruncateAt.END);
        change.addView(body, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        card.addView(change, matchWrap());
        card.setOnClickListener(v -> openChangelog());
        root.addView(card, cardParams());
    }

    private void buildCompat(LinearLayout root) {
        LinearLayout card = newCard();
        cardHead(card, "兼容性", Version.format(Version.MIN_SUPPORTED) + " – "
                + Version.format(Version.MAX_TESTED));
        TextView note = text("仅支持无混淆构建（R8 关闭）；测试版、Plus 与 Group 版不支持。",
                9f, UiTokens.regular(), t.text2);
        note.setLineSpacing(dp(2), 1f);
        card.addView(note, matchWrap());
        root.addView(card, cardParams());
    }

    private void buildFooter(LinearLayout root) {
        TextView foot = text("TELE-FUCK " + Version.MODULE_VERSION + " · 仅本地 · 开源",
                8f, UiTokens.regular(), t.text2);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(2), 0, 0);
        root.addView(foot, matchWrap());
    }

    // ------------------------------------------------------------------
    // 小部件
    // ------------------------------------------------------------------

    private LinearLayout tile(int iconId, String label, View.OnClickListener click) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.TOP);
        tile.setPadding(dp(10), dp(10), dp(10), dp(10));
        tile.setMinimumHeight(dp(74));
        tile.setBackground(t.rippleWrap(t.cardBg(), t.press(), 18f));
        tile.setClipToOutline(true);
        tile.setElevation(dp(1));
        tile.setContentDescription(label);
        tile.setOnClickListener(click);

        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackground(t.round(t.chip, 9f));
        TfIconView iconView = icon(iconId, t.accent, 15);
        iconBox.addView(iconView, new FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER));
        tile.addView(iconBox, new LinearLayout.LayoutParams(dp(27), dp(27)));

        tile.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        TextView labelView = text(label, 10.5f, UiTokens.medium(), t.text);
        labelView.setSingleLine(true);
        tile.addView(labelView, matchWrap());
        return tile;
    }

    private TextView heroButton(String label, boolean primary, View.OnClickListener click) {
        TextView button = text(label, 10.5f, UiTokens.medium(),
                primary ? t.heroBtnInk : t.heroInk);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setMinHeight(dp(34));
        button.setPadding(dp(14), 0, dp(14), 0);
        Drawable content = primary
                ? t.round(t.heroBtn, 12f)
                : t.roundStroke(t.heroGhost, t.heroGhostLine, 12f, 1f);
        button.setBackground(t.rippleWrap(content, primary ? 0x22000000 : 0x33FFFFFF, 12f));
        button.setOnClickListener(click);
        return button;
    }

    private LinearLayout supportChip(String label) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(8), 0, dp(9), 0);
        chip.setBackground(t.roundStroke(UiTokens.withAlpha(t.ok, 0.09f),
                UiTokens.withAlpha(t.ok, 0.26f), 12f, 1f));
        TfIconView check = icon(TfIcons.CHECK, t.ok, 10);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(10), dp(10));
        cp.rightMargin = dp(4);
        chip.addView(check, cp);
        chip.addView(text(label, 9f, UiTokens.regular(), t.ok));
        return chip;
    }

    private LinearLayout.LayoutParams supportChipParams(boolean withLeft) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(24));
        if (withLeft) {
            p.leftMargin = dp(5);
        }
        return p;
    }

    private LinearLayout newCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(13), dp(12), dp(13), dp(12));
        card.setBackground(t.cardBg());
        card.setClipToOutline(true);
        card.setElevation(dp(1));
        return card;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = dp(9);
        return p;
    }

    private TextView cardHead(LinearLayout card, String title, String moreText) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, 0, 0, dp(8));

        TextView titleView = text(title, 11.5f, UiTokens.bold(), t.text);
        head.addView(titleView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView more = text(moreText, 9.5f, UiTokens.medium(), t.accent);
        more.setSingleLine(true);
        head.addView(more);
        card.addView(head, matchWrap());
        return more;
    }

    private TextView text(String value, float sizeSp, Typeface typeface, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTypeface(typeface);
        view.setTextColor(color);
        return view;
    }

    private TfIconView icon(int icon, int color, int sizeDp) {
        return new TfIconView(this).icon(icon).color(color).size(sizeDp);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    // ------------------------------------------------------------------
    // 动作
    // ------------------------------------------------------------------

    private void openTelegram() {
        try {
            PackageManager pm = getPackageManager();
            Intent intent = pm.getLaunchIntentForPackage("org.telegram.messenger");
            if (intent == null) {
                intent = pm.getLaunchIntentForPackage("org.telegram.messenger.web");
            }
            if (intent == null) {
                toast("没有找到已安装的 Telegram");
                return;
            }
            startActivity(intent);
        } catch (Throwable t) {
            toast("打开 Telegram 失败：" + t);
        }
    }

    private void openGithub() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://github.com/ZZPBY/Tele-Fuck")));
        } catch (Throwable t) {
            toast("打不开浏览器：" + t);
        }
    }

    private void openChangelog() {
        try {
            startActivity(new Intent(this, ChangelogActivity.class));
        } catch (Throwable t) {
            toast("更新日志打不开：" + t);
        }
    }

    private void openSettings() {
        AppSettingsDialog.show(this, t, this::applyDocsVisibility);
    }

    private void applyDocsVisibility() {
        if (docsButton != null) {
            docsButton.setVisibility(AppSettingsDialog.hideDocsIcon(this) ? View.GONE : View.VISIBLE);
        }
    }

    private void scrollToSteps() {
        if (stepsCard == null) {
            return;
        }
        scroll.post(() -> scroll.smoothScrollTo(0, Math.max(0, stepsCard.getTop() - dp(8))));
    }

    // ------------------------------------------------------------------
    // 日志（实时查看 / 导出 / 清空都在 LogViewActivity）
    // ------------------------------------------------------------------

    private void openLogView() {
        try {
            startActivity(new Intent(this, LogViewActivity.class));
        } catch (Throwable t) {
            toast("日志页打不开：" + t);
        }
    }

    private boolean hasLogs() {
        java.io.File dir = new java.io.File(getFilesDir(), "logs");
        java.io.File[] files = dir.listFiles((d, name) -> name.endsWith(".log"));
        return files != null && files.length > 0;
    }

    private void toast(String text) {
        try {
            Toast.makeText(this, text, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
            // Toast 失败不影响主流程
        }
    }
}
