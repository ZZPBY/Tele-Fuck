package com.tele.fuck.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** 方案 A 摘要卡里的 62dp 进度环。 */
public final class TfRingView extends View {

    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint centerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final float density;

    private int trackColor = 0x40FFFFFF;
    private int progressColor = 0xFFFFFFFF;
    private int centerColor = 0x4D164C86;
    private int textColor = 0xFFFFFFFF;
    private float progress;
    private ValueAnimator animator;
    private String label = "0%";

    public TfRingView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeWidth(dp(5f));
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        centerPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(UiTokens.medium());
        textPaint.setTextSize(sp(11f));
        setWillNotDraw(false);
    }

    public TfRingView colors(int progress, int track, int center, int text) {
        this.progressColor = progress;
        this.trackColor = track;
        this.centerColor = center;
        this.textColor = text;
        invalidate();
        return this;
    }

    public void setProgress(int enabled, int total) {
        float target = total <= 0 ? 0f : enabled / (float) total;
        label = Math.round(target * 100f) + "%";
        setContentDescription("已开启 " + enabled + " / " + total + " 项");
        if (animator != null) {
            animator.cancel();
        }
        if (ValueAnimator.areAnimatorsEnabled()) {
            animator = ValueAnimator.ofFloat(progress, target);
            animator.setDuration(320L);
            animator.setInterpolator(new DecelerateInterpolator(1.4f));
            animator.addUpdateListener(a -> {
                progress = (Float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } else {
            progress = target;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize(dp(62f), widthMeasureSpec), resolveSize(dp(62f), heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float stroke = arcPaint.getStrokeWidth();
        float inset = stroke / 2f + dp(1f);
        oval.set(inset, inset, w - inset, h - inset);

        arcPaint.setColor(trackColor);
        canvas.drawArc(oval, -90f, 360f, false, arcPaint);

        centerPaint.setColor(centerColor);
        canvas.drawCircle(w / 2f, h / 2f, Math.max(0f, Math.min(w, h) / 2f - stroke - dp(1.5f)), centerPaint);

        arcPaint.setColor(progressColor);
        canvas.drawArc(oval, -90f, 360f * Math.max(0f, Math.min(1f, progress)), false, arcPaint);

        textPaint.setColor(textColor);
        float baseline = h / 2f - (textPaint.ascent() + textPaint.descent()) / 2f;
        canvas.drawText(label, w / 2f, baseline, textPaint);
    }

    private int dp(float value) {
        return (int) (value * density + 0.5f);
    }

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }
}
