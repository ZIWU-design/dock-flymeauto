package com.dockbar.dock;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/**
 * 底栏预览：一块模拟壁纸 + 一条按指定不透明度绘制的底栏。
 */
public class DockPreview extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF dock = new RectF();
    private int alpha = 0x1A;

    public DockPreview(Context c) {
        super(c);
    }

    public DockPreview(Context c, AttributeSet a) {
        super(c, a);
    }

    public void setAlphaValue(int a) {
        this.alpha = a;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        float radius = h / 5f;

        // 壁纸
        rect.set(0, 0, w, h);
        paint.setShader(new LinearGradient(0, 0, w * 0.6f, h,
                new int[]{Color.parseColor("#2B4C80"), Color.parseColor("#1D5C63"),
                        Color.parseColor("#17434F")},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setShader(null);

        // 壁纸上的柔光
        paint.setColor(0x1AFFFFFF);
        canvas.drawCircle(w * 0.16f, h * 0.24f, h * 0.36f, paint);
        paint.setColor(0x1239FFD0);
        canvas.drawCircle(w * 0.86f, h * 0.80f, h * 0.42f, paint);

        // 底栏
        float insetX = h * 0.07f;
        dock.set(insetX, h * 0.46f, w - insetX, h * 0.92f);
        float dockR = h / 7f;
        paint.setColor(Color.argb(alpha, 0x29, 0x24, 0x20));
        canvas.drawRoundRect(dock, dockR, dockR, paint);

        // 底栏上沿高光线，避免浓度很低时看不出边界
        paint.setColor(0x2EFFFFFF);
        canvas.drawLine(dock.left + dockR, dock.top, dock.right - dockR, dock.top, paint);

        // 底栏图标
        float iconH = (dock.bottom - dock.top) * 0.44f;
        float iconW = iconH * 1.05f;
        float gap = (dock.width() - 5 * iconW) / 6f;
        float top = dock.top + (dock.height() - iconH) / 2f;
        paint.setColor(0xCFFFFFFF);
        for (int i = 0; i < 5; i++) {
            float left = dock.left + gap + i * (iconW + gap);
            rect.set(left, top, left + iconW, top + iconH);
            canvas.drawRoundRect(rect, iconH / 3.5f, iconH / 3.5f, paint);
        }

        // 外轮廓
        paint.setColor(0x33FFFFFF);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        rect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
