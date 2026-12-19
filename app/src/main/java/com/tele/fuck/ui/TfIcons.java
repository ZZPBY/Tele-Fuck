package com.tele.fuck.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * 方案 A 的线性图标集。
 *
 * <p>设置面板跑在 Telegram 进程里，拿不到插件自己的 drawable 资源；App 和面板都需要同一套图标，
 * 所以直接用 Canvas 画（24×24 视口，1.8 单位描边），不依赖 res、也不依赖宿主资源。</p>
 */
public final class TfIcons {

    public static final int BACK = 1;
    public static final int MORE = 2;
    public static final int SEARCH = 3;
    public static final int CHEVRON = 4;
    public static final int UNLOCK = 5;
    public static final int SHIELD = 6;
    public static final int CLOCK = 7;
    public static final int LAYOUT = 8;
    public static final int SEND = 9;
    public static final int DOWNLOAD = 10;
    public static final int DOC = 11;
    public static final int LIST = 12;
    public static final int CHECK = 13;
    public static final int CLOSE = 14;
    public static final int CODE = 15;
    public static final int GEAR = 16;

    private TfIcons() {
    }

    public static void draw(Canvas canvas, int icon, int color) {
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setColor(color);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.8f);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(color);
        fill.setStyle(Paint.Style.FILL);

        Path path = new Path();
        switch (icon) {
            case BACK:
                path.moveTo(14.5f, 5f);
                path.lineTo(7.5f, 12f);
                path.lineTo(14.5f, 19f);
                canvas.drawPath(path, stroke);
                break;
            case MORE:
                canvas.drawCircle(5f, 12f, 1.7f, fill);
                canvas.drawCircle(12f, 12f, 1.7f, fill);
                canvas.drawCircle(19f, 12f, 1.7f, fill);
                break;
            case SEARCH:
                canvas.drawCircle(10.8f, 10.8f, 6.6f, stroke);
                path.moveTo(15.7f, 15.7f);
                path.lineTo(20f, 20f);
                canvas.drawPath(path, stroke);
                break;
            case CHEVRON:
                path.moveTo(6f, 9.5f);
                path.lineTo(12f, 15.5f);
                path.lineTo(18f, 9.5f);
                canvas.drawPath(path, stroke);
                break;
            case UNLOCK:
                canvas.drawRoundRect(new RectF(4f, 10.5f, 20f, 20.7f), 2.6f, 2.6f, stroke);
                path.moveTo(8f, 10.5f);
                path.lineTo(8f, 7.6f);
                path.cubicTo(8f, 5.0f, 9.8f, 3.3f, 12.1f, 3.3f);
                path.cubicTo(14.3f, 3.3f, 16.1f, 5.0f, 16.1f, 7.6f);
                canvas.drawPath(path, stroke);
                canvas.drawCircle(12f, 15.6f, 1.3f, fill);
                break;
            case SHIELD:
                path.moveTo(12f, 3.2f);
                path.lineTo(19f, 6f);
                path.lineTo(19f, 11.4f);
                path.cubicTo(19f, 15.7f, 16.1f, 19f, 12f, 20.8f);
                path.cubicTo(7.9f, 19f, 5f, 15.7f, 5f, 11.4f);
                path.lineTo(5f, 6f);
                path.close();
                canvas.drawPath(path, stroke);
                path.reset();
                path.moveTo(9.2f, 12f);
                path.lineTo(11.1f, 13.9f);
                path.lineTo(14.9f, 10.1f);
                canvas.drawPath(path, stroke);
                break;
            case CLOCK:
                canvas.drawCircle(12f, 12f, 8.2f, stroke);
                path.moveTo(12f, 7.6f);
                path.lineTo(12f, 12f);
                path.lineTo(15.1f, 13.9f);
                canvas.drawPath(path, stroke);
                break;
            case LAYOUT:
                canvas.drawRoundRect(new RectF(3.5f, 4f, 20.5f, 20f), 2.6f, 2.6f, stroke);
                path.moveTo(3.5f, 9.4f);
                path.lineTo(20.5f, 9.4f);
                path.moveTo(9.8f, 9.4f);
                path.lineTo(9.8f, 20f);
                canvas.drawPath(path, stroke);
                break;
            case SEND:
                path.moveTo(21f, 3f);
                path.lineTo(12.8f, 21f);
                path.lineTo(10.7f, 13.3f);
                path.lineTo(3f, 11.2f);
                path.close();
                canvas.drawPath(path, stroke);
                path.reset();
                path.moveTo(10.7f, 13.3f);
                path.lineTo(14.9f, 9.1f);
                canvas.drawPath(path, stroke);
                break;
            case DOWNLOAD:
                path.moveTo(12f, 3.5f);
                path.lineTo(12f, 14.7f);
                path.moveTo(7.8f, 10.6f);
                path.lineTo(12f, 14.8f);
                path.lineTo(16.2f, 10.6f);
                path.moveTo(4.5f, 19.5f);
                path.lineTo(19.5f, 19.5f);
                canvas.drawPath(path, stroke);
                break;
            case DOC:
                path.moveTo(6f, 3.5f);
                path.lineTo(13.5f, 3.5f);
                path.lineTo(19f, 9f);
                path.lineTo(19f, 20.5f);
                path.lineTo(6f, 20.5f);
                path.close();
                canvas.drawPath(path, stroke);
                path.reset();
                path.moveTo(13.2f, 3.7f);
                path.lineTo(13.2f, 9f);
                path.lineTo(19f, 9f);
                path.moveTo(9f, 13f);
                path.lineTo(15f, 13f);
                path.moveTo(9f, 16.5f);
                path.lineTo(15f, 16.5f);
                canvas.drawPath(path, stroke);
                break;
            case LIST:
                path.moveTo(9f, 6.5f);
                path.lineTo(20f, 6.5f);
                path.moveTo(9f, 12f);
                path.lineTo(20f, 12f);
                path.moveTo(9f, 17.5f);
                path.lineTo(20f, 17.5f);
                canvas.drawPath(path, stroke);
                canvas.drawCircle(4.6f, 6.5f, 1.1f, fill);
                canvas.drawCircle(4.6f, 12f, 1.1f, fill);
                canvas.drawCircle(4.6f, 17.5f, 1.1f, fill);
                break;
            case CHECK:
                path.moveTo(5f, 12.5f);
                path.lineTo(9.6f, 17.1f);
                path.lineTo(19f, 6.8f);
                canvas.drawPath(path, stroke);
                break;
            case CLOSE:
                path.moveTo(6f, 6f);
                path.lineTo(18f, 18f);
                path.moveTo(18f, 6f);
                path.lineTo(6f, 18f);
                canvas.drawPath(path, stroke);
                break;
            case CODE:
                path.moveTo(9f, 6f);
                path.lineTo(3f, 12f);
                path.lineTo(9f, 18f);
                path.moveTo(15f, 6f);
                path.lineTo(21f, 12f);
                path.lineTo(15f, 18f);
                path.moveTo(13.5f, 4f);
                path.lineTo(10.5f, 20f);
                canvas.drawPath(path, stroke);
                break;
            case GEAR:
                RectF tooth = new RectF(10.6f, 2.4f, 13.4f, 6f);
                for (int i = 0; i < 8; i++) {
                    canvas.save();
                    canvas.rotate(i * 45f, 12f, 12f);
                    canvas.drawRoundRect(tooth, 1.1f, 1.1f, stroke);
                    canvas.restore();
                }
                canvas.drawCircle(12f, 12f, 6.2f, stroke);
                canvas.drawCircle(12f, 12f, 2.5f, stroke);
                break;
            default:
                break;
        }
    }
}
