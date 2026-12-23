package dev.kxki.keyapp.keyboard;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Line icons in the keyboard's own weight; font glyphs differ between devices. */
public enum KeyIcons {
    DELETE, SHIFT, SHIFT_ON, SHIFT_LOCKED, RETURN, CLIPBOARD, PLUS,
    PRIVATE_ON, PRIVATE_OFF;

    private static final float BOX = 24f;
    private static final float STROKE = 1.7f;

    private final Path outline = new Path();
    private final Path solid = new Path();

    static {
        Path path = DELETE.outline;
        path.moveTo(9f, 5.5f);
        path.lineTo(19f, 5.5f);
        path.quadTo(21.5f, 5.5f, 21.5f, 8f);
        path.lineTo(21.5f, 16f);
        path.quadTo(21.5f, 18.5f, 19f, 18.5f);
        path.lineTo(9f, 18.5f);
        path.lineTo(2.8f, 12f);
        path.close();
        path.moveTo(12f, 9.4f);
        path.lineTo(17.2f, 14.6f);
        path.moveTo(17.2f, 9.4f);
        path.lineTo(12f, 14.6f);

        arrow(SHIFT.outline, 0f);
        arrow(SHIFT_ON.outline, 0f);
        arrow(SHIFT_ON.solid, 0f);
        arrow(SHIFT_LOCKED.outline, -1.8f);
        arrow(SHIFT_LOCKED.solid, -1.8f);
        SHIFT_LOCKED.outline.moveTo(8.6f, 20.6f);
        SHIFT_LOCKED.outline.lineTo(15.4f, 20.6f);

        path = RETURN.outline;
        path.moveTo(20f, 6.5f);
        path.lineTo(20f, 10.5f);
        path.quadTo(20f, 13.5f, 17f, 13.5f);
        path.lineTo(4.5f, 13.5f);
        path.moveTo(9f, 9f);
        path.lineTo(4.5f, 13.5f);
        path.lineTo(9f, 18f);

        path = CLIPBOARD.outline;
        path.addRoundRect(5f, 4.6f, 19f, 21f, 2.6f, 2.6f, Path.Direction.CW);
        path.moveTo(8.8f, 11f);
        path.lineTo(15.2f, 11f);
        path.moveTo(8.8f, 15.4f);
        path.lineTo(13f, 15.4f);
        CLIPBOARD.solid.addRoundRect(8.6f, 2.6f, 15.4f, 6.8f, 1.8f, 1.8f, Path.Direction.CW);

        path = PLUS.outline;
        path.moveTo(12f, 5.5f);
        path.lineTo(12f, 18.5f);
        path.moveTo(5.5f, 12f);
        path.lineTo(18.5f, 12f);

        lock(PRIVATE_ON, true);
        lock(PRIVATE_OFF, false);
    }

    private static void arrow(Path path, float dy) {
        path.moveTo(12f, 4.2f + dy);
        path.lineTo(3.8f, 12.6f + dy);
        path.lineTo(8.4f, 12.6f + dy);
        path.lineTo(8.4f, 19.4f + dy);
        path.lineTo(15.6f, 19.4f + dy);
        path.lineTo(15.6f, 12.6f + dy);
        path.lineTo(20.2f, 12.6f + dy);
        path.close();
    }

    private static void lock(KeyIcons icon, boolean closed) {
        Path body = closed ? icon.solid : icon.outline;
        body.addRoundRect(5.5f, 11f, 18.5f, 20.5f, 2.4f, 2.4f, Path.Direction.CW);
        Path shackle = icon.outline;
        shackle.moveTo(8.4f, 11f);
        shackle.lineTo(8.4f, 7.6f);
        shackle.arcTo(8.4f, 4f, 15.6f, 11.2f, 180f, closed ? 180f : 150f, false);
        if (closed) shackle.lineTo(15.6f, 11f);
    }

    /** Draws the icon in the color of {@code paint}, centered at (x, y). */
    void draw(Canvas canvas, Paint paint, float x, float y, float size) {
        Paint.Style style = paint.getStyle();
        canvas.save();
        canvas.translate(x - size / 2f, y - size / 2f);
        canvas.scale(size / BOX, size / BOX);
        if (!solid.isEmpty()) {
            paint.setStyle(Paint.Style.FILL);
            canvas.drawPath(solid, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(outline, paint);
        canvas.restore();
        paint.setStyle(style);
    }

    /**
     * An arrow that bends from pointing down ({@code turn} 0) over flat to
     * pointing up (1).
     */
    static void drawChevron(Canvas canvas, Paint paint, Path path, float x, float y, float size,
            float turn) {
        float unit = size / BOX;
        float bend = 2.75f * unit * (1f - 2f * turn);
        path.rewind();
        path.moveTo(x - 6f * unit, y - bend);
        path.lineTo(x, y + bend);
        path.lineTo(x + 6f * unit, y - bend);
        Paint.Style style = paint.getStyle();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(STROKE * unit);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(path, paint);
        paint.setStyle(style);
    }
}
