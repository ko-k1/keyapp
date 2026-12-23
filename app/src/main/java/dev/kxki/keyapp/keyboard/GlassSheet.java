package dev.kxki.keyapp.keyboard;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * The sheet of glass under the keys: a tint with rounded top corners, light on
 * its upper edge and a short sheen below it.
 *
 * <p>Used as the window background, so it also covers the navigation bar, and
 * the system cuts its blur to the corners reported by {@link #getOutline}.
 */
public final class GlassSheet extends Drawable {
    private static final float SHEEN_DP = 30f;

    private final GlassPalette palette;
    private final float radius;
    private final float sheen;
    private final float hairline;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private Shader sheenShader;
    private Shader rimShader;

    public GlassSheet(GlassPalette palette, float density) {
        this.palette = palette;
        this.radius = KeyboardTheme.SHEET_RADIUS_DP * density;
        this.sheen = SHEEN_DP * density;
        this.hairline = Math.max(1f, density * 0.75f);
    }

    @Override protected void onBoundsChange(Rect bounds) {
        float left = bounds.left;
        float top = bounds.top;
        float right = bounds.right;
        shape.rewind();
        shape.addRoundRect(left, top, right, bounds.bottom,
                new float[] {radius, radius, radius, radius, 0, 0, 0, 0}, Path.Direction.CW);
        sheenShader = new LinearGradient(0, top, 0, top + sheen, palette.sheetSheen,
                KeyboardTheme.withAlpha(palette.sheetSheen, 0), Shader.TileMode.CLAMP);
        rimShader = new LinearGradient(0, top, 0, top + radius, palette.sheetRim,
                KeyboardTheme.withAlpha(palette.sheetRim, 0), Shader.TileMode.CLAMP);
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(palette.sheet);
        canvas.drawPath(shape, paint);

        canvas.save();
        canvas.clipRect(bounds.left, bounds.top, bounds.right, bounds.top + sheen);
        paint.setColor(0xffffffff);
        paint.setShader(sheenShader);
        canvas.drawPath(shape, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(hairline);
        paint.setShader(rimShader);
        float inset = hairline / 2f;
        canvas.drawRoundRect(bounds.left + inset, bounds.top + inset, bounds.right - inset,
                bounds.top + sheen + radius * 2, radius, radius, paint);
        canvas.restore();
    }

    @Override public void getOutline(Outline outline) {
        outline.setRoundRect(getBounds(), radius);
        outline.setAlpha(0f); // no shadow from a window background
    }

    @Override public void setAlpha(int alpha) {}

    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }

    @SuppressWarnings("deprecation")
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
