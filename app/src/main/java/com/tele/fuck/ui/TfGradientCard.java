package com.tele.fuck.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.widget.FrameLayout;

/**
 * 方案 A 的渐变主卡：圆角渐变底 + 两个低透明装饰圆，内容用普通 View 叠加。
 * 设置页的摘要卡和 App 的状态主卡共用。
 */
public final class TfGradientCard extends FrameLayout {

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    public TfGradientCard(Context context, int[] colors, float radiusDp, float elevationDp) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        bg.setCornerRadius(dp(radiusDp));
        setBackground(bg);
        setClipToOutline(true);
        setElevation(dp(elevationDp));
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(0x17FFFFFF);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(dp(1f));
        ringPaint.setColor(0x2EFFFFFF);
        setWillNotDraw(false);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        canvas.drawCircle(w * 0.94f, h * 1.14f, w * 0.42f, fillPaint);
        canvas.drawCircle(w * 0.93f, h * -0.06f, w * 0.27f, ringPaint);
        super.dispatchDraw(canvas);
    }

    private int dp(float value) {
        return (int) (value * density + 0.5f);
    }
}
