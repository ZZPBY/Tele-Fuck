package com.tele.fuck;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.tele.fuck.core.Version;
import com.tele.fuck.ui.ChangelogData;
import com.tele.fuck.ui.EdgeToEdge;
import com.tele.fuck.ui.TfIconView;
import com.tele.fuck.ui.TfIcons;
import com.tele.fuck.ui.UiTokens;

import java.util.List;

/** 「更新日志」页：按版本分组的时间线（方案 A）。 */
public class ChangelogActivity extends Activity {

    private UiTokens t;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        t = UiTokens.forApp(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(t.bg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(26));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        buildHeader(root);

        List<ChangelogData.Section> sections = ChangelogData.load(this);
        for (ChangelogData.Section section : sections) {
            root.addView(buildSection(section), cardParams());
        }

        TextView foot = text("TELE-FUCK " + Version.MODULE_VERSION + " · 仅本地 · 开源",
                8f, UiTokens.regular(), t.text2);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(4), 0, 0);
        root.addView(foot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(scroll);
        EdgeToEdge.apply(this, scroll, t);
    }

    private void buildHeader(LinearLayout root) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, 0, 0, dp(14));

        FrameLayout back = new FrameLayout(this);
        back.setBackground(t.rippleCircle(t.press()));
        back.setContentDescription("返回");
        TfIconView backIcon = new TfIconView(this).icon(TfIcons.BACK).color(t.text).size(19);
        backIcon.setPadding(dp(9.5f), dp(9.5f), dp(9.5f), dp(9.5f));
        back.addView(backIcon, new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER));
        back.setOnClickListener(v -> finish());
        head.addView(back, new LinearLayout.LayoutParams(dp(38), dp(38)));

        TextView title = text("更新日志", 20f, UiTokens.bold(), t.text);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(10);
        head.addView(title, tp);

        TextView current = text(Version.MODULE_VERSION, 9f, UiTokens.bold(), t.accent);
        current.setBackground(t.round(t.chip, 6f));
        current.setPadding(dp(7), dp(3), dp(7), dp(3));
        head.addView(current);
        root.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private View buildSection(ChangelogData.Section section) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(13), dp(14), dp(13));
        card.setBackground(t.cardBg());
        card.setClipToOutline(true);
        card.setElevation(dp(1));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView version = text(section.version, 9.5f, UiTokens.bold(), t.accent);
        version.setBackground(t.round(t.chip, 6f));
        version.setPadding(dp(7), dp(3), dp(7), dp(3));
        head.addView(version);
        TextView count = text(section.lines.size() + " 条改动", 8.5f, UiTokens.regular(), t.text2);
        count.setGravity(Gravity.RIGHT);
        head.addView(count, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head, matchWrap());

        View divider = new View(this);
        divider.setBackgroundColor(t.divider);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        dividerParams.topMargin = dp(9);
        dividerParams.bottomMargin = dp(8);
        card.addView(divider, dividerParams);

        if (section.lines.isEmpty()) {
            TextView empty = text("这个版本没有记录。", 10f, UiTokens.regular(), t.text2);
            card.addView(empty, matchWrap());
            return card;
        }

        for (String line : section.lines) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);
            row.setPadding(0, 0, 0, dp(7));

            View dot = new View(this);
            dot.setBackground(t.round(t.accent, 999f));
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(3), dp(3));
            dotParams.topMargin = dp(6);
            dotParams.rightMargin = dp(8);
            row.addView(dot, dotParams);

            TextView text = text(line, 10f, UiTokens.regular(), t.text2);
            text.setLineSpacing(dp(2), 1.2f);
            row.addView(text, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(row, matchWrap());
        }
        return card;
    }

    private TextView text(String value, float sizeSp, Typeface typeface, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTypeface(typeface);
        view.setTextColor(color);
        return view;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = dp(9);
        return p;
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
