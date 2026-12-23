package dev.kxki.keyapp.keyboard;

import android.annotation.TargetApi;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;

/**
 * The keys while the candidate list opens over them: they sink into the glass,
 * getting smaller, fainter and, where the system can do it, out of focus. Where
 * the list has arrived they are gone, so no text ever sits on other text.
 */
public final class RecedingKeys {
    public interface Content { void draw(Canvas canvas); }

    private static final float SMALLEST = 0.93f;
    private static final float SINK_DP = 10f;
    private static final float BLUR_DP = 9f;
    private static final float MIN_BLUR_PX = 0.5f;
    /** From this blur on half the resolution looks the same, and costs no more than no blur. */
    private static final float COARSE_BLUR_PX = 4f;

    private final float density;
    /** Takes away what the list covers; opaque above 0, clear from 1 on. */
    private final Paint eraser = new Paint();
    private final Shader eraserFade =
            new LinearGradient(0f, 0f, 0f, 1f, 0xff000000, 0, Shader.TileMode.CLAMP);
    private final Matrix eraserPlace = new Matrix();
    /** What is left to see; the layer is no larger than this. */
    private final RectF rest = new RectF();
    private Blurred blurred;

    public RecedingKeys(float density) {
        this.density = density;
        eraser.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
    }

    /**
     * @param depth   0 (in place) to 1 (gone)
     * @param edge    how far down the list has come
     * @param feather height over which the keys dissolve above that edge
     */
    public void draw(Canvas canvas, RectF area, float depth, float edge, float feather,
            Content content) {
        float way = KeyboardGeometry.clamp(depth, 0f, 1f);
        float alpha = 1f - way * way * (3f - 2f * way);
        eraserPlace.setScale(1f, feather);
        eraserPlace.postTranslate(0f, edge - feather);
        eraserFade.setLocalMatrix(eraserPlace);
        eraser.setShader(eraserFade);
        rest.set(area.left, Math.max(area.top, edge - feather), area.right, area.bottom);
        if (alpha <= 0f || rest.isEmpty()) return;
        float scale = 1f - (1f - SMALLEST) * way;
        float sink = SINK_DP * density * way;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canvas.isHardwareAccelerated()) {
            if (blurred == null) blurred = new Blurred();
            blurred.draw(canvas, area, rest, alpha, scale, sink, BLUR_DP * density * way, c -> {
                content.draw(c);
                c.drawRect(rest, eraser);
            });
            return;
        }
        canvas.save();
        canvas.translate(0f, sink);
        canvas.scale(scale, scale, area.centerX(), area.centerY());
        canvas.clipRect(rest);
        canvas.saveLayerAlpha(rest, Math.round(255 * alpha));
        content.draw(canvas);
        canvas.drawRect(rest, eraser);
        canvas.restore();
        canvas.restore();
    }

    /** Frees the layer once the keys are back or gone. */
    public void release() {
        if (blurred == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) blurred.discard();
        blurred = null;
    }

    /** Apart, so that older systems never load the classes it uses. */
    @TargetApi(Build.VERSION_CODES.S)
    private static final class Blurred {
        private final RenderNode node = new RenderNode("receding keys");

        Blurred() { node.setUseCompositingLayer(true, null); }

        void draw(Canvas canvas, RectF area, RectF rest, float alpha, float scale, float sink,
                float blur, Content content) {
            int left = (int) rest.left;
            int top = (int) rest.top;
            float detail = blur < COARSE_BLUR_PX ? 1f : 0.5f;
            node.setPosition(left, top, left + (int) Math.ceil((rest.right - left) * detail),
                    top + (int) Math.ceil((rest.bottom - top) * detail));
            // Grows back to full size and shrinks around the center of all keys.
            float centerX = area.centerX() - left;
            float centerY = area.centerY() - top;
            node.setPivotX(centerX * detail);
            node.setPivotY(centerY * detail);
            node.setTranslationX(centerX * (1f - detail));
            node.setTranslationY(centerY * (1f - detail) + sink);
            node.setScaleX(scale / detail);
            node.setScaleY(scale / detail);
            Canvas recording = node.beginRecording();
            recording.scale(detail, detail);
            recording.translate(-left, -top);
            content.draw(recording);
            node.endRecording();
            node.setAlpha(alpha);
            float radius = blur * detail;
            node.setRenderEffect(radius < MIN_BLUR_PX ? null
                    : RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.DECAL));
            canvas.drawRenderNode(node);
        }

        void discard() { node.discardDisplayList(); }
    }
}
