package com.hamo.styrixplayer.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

/** A glass panel for menus: slightly see-through fill, light from above, and a bright rim. */
final class GlassPanelDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final int fill;
    private final float radius;

    GlassPanelDrawable(int baseColor, float radiusPx) {
        this.fill = ColorUtils.setAlphaComponent(baseColor, 0xE2);
        this.radius = radiusPx;
    }

    @Override
    public void draw(@NonNull Canvas c) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        rf.set(b);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(fill);
        c.drawRoundRect(rf, radius, radius, paint);
        paint.setShader(new LinearGradient(0, rf.top, 0, rf.bottom, 0x2CFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRoundRect(rf, radius, radius, paint);
        float rw = Math.max(1f, radius / 18f);
        rf.inset(rw / 2f, rw / 2f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(rw);
        paint.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                new int[]{0xD8FFFFFF, 0x12FFFFFF, 0x12FFFFFF, 0x9CFFFFFF}, new float[]{0f, 0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(rf, radius - rw / 2f, radius - rw / 2f, paint);
        paint.setShader(null);
    }

    @Override
    public void getOutline(@NonNull Outline o) {
        o.setRoundRect(getBounds(), radius);
        o.setAlpha(1f);
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(@Nullable ColorFilter cf) { paint.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
