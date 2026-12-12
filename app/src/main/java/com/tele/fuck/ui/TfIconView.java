package com.tele.fuck.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

/** 用 {@link TfIcons} 绘制的小图标 View；不依赖 drawable 资源。 */
public final class TfIconView extends View {

    private int icon = TfIcons.CHECK;
    private int color = 0xFF000000;
    private int sizeDp = 18;

    public TfIconView(Context context) {
        super(context);
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
    }

    public TfIconView icon(int icon) {
        this.icon = icon;
        invalidate();
        return this;
    }

    public TfIconView color(int color) {
        this.color = color;
        invalidate();
        return this;
    }

    public TfIconView size(int sizeDp) {
        this.sizeDp = sizeDp;
        requestLayout();
        return this;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int px = (int) (sizeDp * getResources().getDisplayMetrics().density + 0.5f);
        setMeasuredDimension(resolveSize(px, widthMeasureSpec), resolveSize(px, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int left = getPaddingLeft();
        int top = getPaddingTop();
        int contentW = Math.max(0, getWidth() - left - getPaddingRight());
        int contentH = Math.max(0, getHeight() - top - getPaddingBottom());
        float unit = Math.min(contentW, contentH) / 24f;
        if (unit <= 0f) {
            return;
        }
        canvas.save();
        canvas.translate(left + (contentW - 24f * unit) / 2f, top + (contentH - 24f * unit) / 2f);
        canvas.scale(unit, unit);
        TfIcons.draw(canvas, icon, color);
        canvas.restore();
    }
}
