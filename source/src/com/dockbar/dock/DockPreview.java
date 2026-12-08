package com.dockbar.dock;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * 底栏预览：浅色桌面背景 + 一条按指定不透明度绘制的底栏，
 * 图标直接取自车机真实底栏的线性图标（dock_ic_*）。
 */
public class DockPreview extends View {

    private static final String[] ICONS = {"dock_ic_car", "dock_ic_temp", "dock_ic_seat",
            "dock_ic_360", "dock_ic_bolt", "dock_ic_phone", "dock_ic_grid"};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF dock = new RectF();
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final Bitmap[] bitmaps = new Bitmap[ICONS.length];
    private int alpha = 0x1A;

    public DockPreview(Context c) {
        super(c);
        load();
    }

    public DockPreview(Context c, AttributeSet a) {
        super(c, a);
        load();
    }

    private void load() {
        for (int i = 0; i < ICONS.length; i++) {
            int id = getResources().getIdentifier(ICONS[i], "drawable", getContext().getPackageName());
            if (id != 0) {
                bitmaps[i] = BitmapFactory.decodeResource(getResources(), id);
            }
        }
        iconPaint.setFilterBitmap(true);
        iconPaint.setDither(true);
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

        // ---------- 背景：浅色桌面 ----------
        rect.set(0, 0, w, h);
        paint.setShader(null);
        paint.setColor(0xFFF1F3F8);
        canvas.drawRoundRect(rect, radius, radius, paint);

        paint.setColor(0x14FFFFFF);
        canvas.drawRect(rect.left, rect.top, rect.right, rect.top + h * 0.5f, paint);

        paint.setColor(0x3D5C8FD6);
        canvas.drawCircle(w * 0.16f, h * 0.10f, h * 0.62f, paint);
        paint.setColor(0x2EE3B98A);
        canvas.drawCircle(w * 0.92f, h * 0.95f, h * 0.55f, paint);
        paint.setColor(0x1AFFFFFF);
        canvas.drawCircle(w * 0.55f, h * 0.05f, h * 0.4f, paint);

        // ---------- 底栏 ----------
        float insetX = h * 0.055f;
        dock.set(insetX, h * 0.45f, w - insetX, h * 0.93f);
        float dockR = h / 6.5f;
        paint.setColor(Color.argb(alpha, 0x29, 0x24, 0x20));
        canvas.drawRoundRect(dock, dockR, dockR, paint);

        paint.setColor(alpha < 90 ? 0x14000000 : 0x1EFFFFFF);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        canvas.drawRoundRect(dock, dockR, dockR, paint);
        paint.setStyle(Paint.Style.FILL);

        // ---------- 图标 ----------
        float iconH = dock.height() * 0.56f;
        iconPaint.setColorFilter(new PorterDuffColorFilter(iconColor(), PorterDuff.Mode.SRC_IN));

        float pad = dock.width() * 0.06f;
        float slot = (dock.width() - pad * 2) / bitmaps.length;
        float cy = dock.centerY();
        for (int i = 0; i < bitmaps.length; i++) {
            Bitmap b = bitmaps[i];
            if (b == null) {
                continue;
            }
            float bw = iconH * b.getWidth() / (float) b.getHeight();
            float cxx = dock.left + pad + slot * (i + 0.5f);
            src.set(0, 0, b.getWidth(), b.getHeight());
            dst.set(cxx - bw / 2f, cy - iconH / 2f, cxx + bw / 2f, cy + iconH / 2f);
            canvas.drawBitmap(b, src, dst, iconPaint);
        }

        // ---------- 外轮廓 ----------
        paint.setColor(0x1A0B1626);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        rect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** 底栏压到浅色桌面后的亮度决定图标用深色还是浅色，保证任何档位都看得清。 */
    private int iconColor() {
        float a = alpha / 255f;
        float v = 0x29 * a + 0xEF * (1f - a);
        return (v / 255f) > 0.68f ? 0xFF1B2028 : 0xFFF4F6FA;
    }
}
