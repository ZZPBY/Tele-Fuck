package com.tele.fuck.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;

/**
 * 方案 A 的 46×27dp 手绘开关。
 *
 * <p>不用 {@code android.widget.Switch} 是为了在 Telegram 里和宿主开关的比例接近，
 * 也避免宿主主题把系统 Switch 染成另一套颜色。开关自带基础无障碍语义。</p>
 */
public final class TfSwitch extends View {

    public interface OnCheckedChangeListener {
        void onCheckedChanged(TfSwitch view, boolean checked);
    }

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();

    private int offColor = 0xFFE2E6EB;
    private int onColor = 0xFF3390EC;
    private boolean checked;
    private boolean pressed;
    private float fraction;
    private ValueAnimator animator;
    private OnCheckedChangeListener listener;
    private final float density;

    public TfSwitch(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(true);
        setWillNotDraw(false);
        trackPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setColor(0xFFFFFFFF);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(dp(0.6f));
        ringPaint.setColor(0x1A000000);
    }

    public TfSwitch colors(int off, int on) {
        this.offColor = off;
        this.onColor = on;
        invalidate();
        return this;
    }

    public TfSwitch listener(OnCheckedChangeListener listener) {
        this.listener = listener;
        return this;
    }

    public boolean isChecked() {
        return checked;
    }

    /** 程序刷新：不回调、不播放动画。 */
    public void setCheckedSilently(boolean value) {
        apply(value, false, false);
    }

    /** 用户点击：播放动画并回调。 */
    public void setCheckedAnimated(boolean value) {
        apply(value, true, true);
    }

    private void apply(boolean value, boolean animate, boolean notify) {
        if (checked == value) {
            if (!animate) {
                fraction = value ? 1f : 0f;
                invalidate();
            }
            return;
        }
        checked = value;
        if (animate && ValueAnimator.areAnimatorsEnabled()) {
            if (animator != null) {
                animator.cancel();
            }
            animator = ValueAnimator.ofFloat(fraction, value ? 1f : 0f);
            animator.setDuration(150L);
            animator.setInterpolator(new DecelerateInterpolator(1.6f));
            animator.addUpdateListener(a -> {
                fraction = (Float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } else {
            fraction = value ? 1f : 0f;
            invalidate();
        }
        if (notify && listener != null) {
            listener.onCheckedChanged(this, value);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(resolveSize(dp(46), widthMeasureSpec), resolveSize(dp(27), heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float radius = h / 2f;
        trackRect.set(0f, 0f, w, h);
        trackPaint.setColor(checked ? onColor : offColor);
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint);

        if (pressed) {
            trackPaint.setColor(0x1A000000);
            canvas.drawRoundRect(trackRect, radius, radius, trackPaint);
        }

        float thumbRadius = (h - dp(4f)) / 2f;
        float inset = dp(2f);
        float travel = w - 2f * inset - 2f * thumbRadius;
        float cx = inset + thumbRadius + travel * Math.max(0f, Math.min(1f, fraction));
        float cy = h / 2f;
        canvas.drawCircle(cx, cy, thumbRadius + dp(0.2f), ringPaint);
        canvas.drawCircle(cx, cy, thumbRadius, thumbPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                pressed = false;
                invalidate();
                if (event.getX() >= 0 && event.getX() <= getWidth()
                        && event.getY() >= 0 && event.getY() <= getHeight()) {
                    performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressed = false;
                invalidate();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        if (isEnabled()) {
            setCheckedAnimated(!checked);
        }
        return true;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(checked);
        info.setClickable(isEnabled());
    }

    private int dp(float value) {
        return (int) (value * density + 0.5f);
    }
}
