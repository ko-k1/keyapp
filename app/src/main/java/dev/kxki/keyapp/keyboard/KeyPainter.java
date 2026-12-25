package dev.kxki.keyapp.keyboard;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;

import java.util.List;

import dev.kxki.keyapp.ClipboardLogic;

/**
 * Draws keys on the glass sheet. Text is measured once per layout, not once per
 * frame: a frame only replays colors, rounded rects and prepared labels.
 */
public final class KeyPainter {
    /** How a key looks at rest. */
    private enum Role { LETTER, FUNCTION, ACTION, ACTIVE }

    /** Everything needed to draw one key again without measuring. */
    private static final class Face {
        KeyLayout.Key key;
        Role role;
        KeyIcons icon;
        String label;
        float textSize;
        /** From the key's center down to the text baseline. */
        float baseline;
        Shader rim;
    }

    private static final float GLOW_RADIUS_DP = 74f;
    private static final float LABEL_PADDING_DP = 5f;

    private final float density;
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float rimWidth;

    private GlassPalette palette;
    private float radius;
    private boolean twelveKey;
    private int textScalePercent = KeyboardSettings.DEFAULT_TEXT_SCALE_PERCENT;
    private Face[] faces = new Face[0];

    public KeyPainter(float density) {
        this.density = density;
        rimWidth = Math.max(1f, density * 0.6f);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(rimWidth);
        text.setTextAlign(Paint.Align.CENTER);
    }

    public void setPalette(GlassPalette next) {
        palette = next;
        glow.setShader(new RadialGradient(0f, 0f, dp(GLOW_RADIUS_DP), next.glow,
                KeyboardTheme.withAlpha(next.glow, 0), Shader.TileMode.CLAMP));
    }

    /** Takes effect with the next {@link #setKeys}. */
    public void setTextScale(int percent) {
        textScalePercent = KeyboardSettings.clampTextScale(percent);
    }

    /**
     * Prepares {@code keys} for drawing. Call after any change of keys, mode, palette or
     * text scale.
     */
    public void setKeys(List<KeyLayout.Key> keys, KeyboardMode mode, boolean accentReturn,
            float radiusPx) {
        radius = radiusPx;
        twelveKey = mode.isTwelveKey();
        faces = new Face[keys.size()];
        for (int i = 0; i < faces.length; i++) {
            Face face = new Face();
            KeyLayout.Key key = keys.get(i);
            face.key = key;
            face.role = role(key.value, mode, accentReturn);
            face.icon = icon(key, mode);
            // Keys of a row share their gradient: light on top, shade below.
            Face previous = i == 0 ? null : faces[i - 1];
            face.rim = previous != null && previous.key.top == key.top
                    && previous.key.bottom == key.bottom ? previous.rim : rimShader(key);
            if (face.icon == null) fitLabel(face);
            faces[i] = face;
        }
    }

    private Shader rimShader(KeyLayout.Key key) {
        return new LinearGradient(0, key.top, 0, key.bottom,
                new int[] {palette.rimTop, KeyboardTheme.withAlpha(palette.rimTop, 0),
                        KeyboardTheme.withAlpha(palette.rimBottom, 0), palette.rimBottom},
                new float[] {0f, 0.16f, 0.84f, 1f}, Shader.TileMode.CLAMP);
    }

    private static Role role(String value, KeyboardMode mode, boolean accentReturn) {
        switch (value) {
            case "#enter": return accentReturn ? Role.ACTION : Role.FUNCTION;
            case "#shift": return mode.shiftLocked ? Role.ACTIVE : Role.FUNCTION;
            case "": return Role.FUNCTION;
            default:
                boolean types = value.charAt(0) != '#' || value.length() == 1
                        || value.startsWith(ClipboardLogic.PASTE_PREFIX) || value.equals("#small");
                return types ? Role.LETTER : Role.FUNCTION;
        }
    }

    private static KeyIcons icon(KeyLayout.Key key, KeyboardMode mode) {
        switch (key.value) {
            case "#del": return KeyIcons.DELETE;
            case "#shift":
                return mode.shiftLocked ? KeyIcons.SHIFT_LOCKED
                        : mode.shifted ? KeyIcons.SHIFT_ON : KeyIcons.SHIFT;
            case "#clip": return KeyIcons.CLIPBOARD;
            case "#enter": return "\u21b5".equals(key.label) ? KeyIcons.RETURN : null;
            default: return null;
        }
    }

    /** Sizes the label to its key; shrinks, then ellipsizes, instead of overflowing. */
    private void fitLabel(Face face) {
        String label = face.key.label;
        face.label = label;
        float available = face.key.width() - dp(LABEL_PADDING_DP);
        if (label.isEmpty() || available <= 0) {
            face.label = "";
            return;
        }
        // Large text on a low keyboard must not grow out of the key's top and bottom.
        face.textSize = Math.min(face.key.height(),
                labelSize(label.codePointCount(0, label.length()) == 1));
        text.setTextSize(face.textSize);
        float width = text.measureText(label);
        if (width > available) {
            float smallest = dp(KeyboardTheme.KEY_LABEL_MIN_DP);
            face.textSize = Math.max(smallest, face.textSize * available / width);
            text.setTextSize(face.textSize);
            if (face.textSize == smallest) {
                face.label = TextUtils.ellipsize(
                        label, text, available, TextUtils.TruncateAt.END).toString();
            }
        }
        face.baseline = baseline(text);
    }

    // ----------------------------------------------------------------- drawing

    public void drawKeys(Canvas canvas) {
        for (Face face : faces) {
            KeyLayout.Key key = face.key;
            fill.setColor(background(face.role));
            canvas.drawRoundRect(key.left, key.top, key.right, key.bottom, radius, radius, fill);
            rim.setShader(face.rim);
            float inset = rimWidth / 2f;
            canvas.drawRoundRect(key.left + inset, key.top + inset,
                    key.right - inset, key.bottom - inset, radius - inset, radius - inset, rim);
        }
    }

    /** @param strength 1 while pressed, falling to 0 as a release fades */
    public void drawTouch(Canvas canvas, float left, float top, float right, float bottom,
            float radiusPx, float strength) {
        int alpha = Math.round(255 * strength);
        if (alpha <= 0) return;
        glow.setAlpha(alpha);
        canvas.save();
        canvas.translate((left + right) / 2f, (top + bottom) / 2f);
        canvas.drawCircle(0f, 0f, dp(GLOW_RADIUS_DP), glow);
        canvas.restore();
        fill.setColor(KeyboardTheme.withAlpha(palette.pressed,
                KeyboardTheme.fadeAlpha(palette.pressed, 1f - strength)));
        canvas.drawRoundRect(left, top, right, bottom, radiusPx, radiusPx, fill);
    }

    /** @param skipped keys whose label a flick slide draws instead */
    public void drawLabels(Canvas canvas, List<KeyLayout.Key> skipped) {
        for (Face face : faces) {
            KeyLayout.Key key = face.key;
            if (isIn(skipped, key)) continue;
            text.setColor(labelColor(face.role));
            if (face.icon != null) {
                face.icon.draw(canvas, text, key.centerX(), key.centerY(),
                        dp(KeyboardTheme.ICON_DP));
            } else if (!face.label.isEmpty()) {
                text.setTextSize(face.textSize);
                canvas.drawText(face.label, key.centerX(), key.centerY() + face.baseline, text);
            }
        }
    }

    /** By place, since a rebuilt layout has new key objects. */
    private static boolean isIn(List<KeyLayout.Key> list, KeyLayout.Key key) {
        for (int i = 0; i < list.size(); i++) if (key.sameBounds(list.get(i))) return true;
        return false;
    }

    /**
     * Flick feedback inside the pressed key: the character slides in the flick
     * direction as the selection changes.
     *
     * @param labels the center character and its four flicks
     */
    public void drawFlick(Canvas canvas, KeyLayout.Key key, String[] labels, int from, int to,
            float progress, boolean showHints) {
        canvas.save();
        canvas.clipRect(key.left, key.top, key.right, key.bottom);
        if (showHints && to == 0) drawFlickHints(canvas, key, labels);
        int[] motion = FlickSlide.motion(from, to);
        float travelX = key.width() * 0.6f;
        float travelY = key.height() * 0.6f;
        text.setTextSize(Math.min(key.height(), labelSize(true) + scaled(3)));
        float y = key.centerY() + baseline(text);
        if (progress < 1f && from != to) {
            text.setColor(KeyboardTheme.withAlpha(palette.label, Math.round(255 * (1f - progress))));
            canvas.drawText(labels[from], key.centerX() + motion[0] * travelX * progress,
                    y + motion[1] * travelY * progress, text);
        }
        float rest = 1f - progress;
        text.setColor(KeyboardTheme.withAlpha(palette.label, Math.round(255 * progress)));
        canvas.drawText(labels[to], key.centerX() - motion[0] * travelX * rest,
                y - motion[1] * travelY * rest, text);
        canvas.restore();
    }

    /** Hold hint: the four flick characters, faint, at the key's edges. */
    private void drawFlickHints(Canvas canvas, KeyLayout.Key key, String[] labels) {
        float inset = dp(10);
        text.setColor(palette.flickHint);
        text.setTextSize(scaled(KeyboardTheme.KEY_LABEL_MIN_DP + 3));
        float baseline = baseline(text);
        for (int i = 1; i < labels.length && i < 5; i++) {
            canvas.drawText(labels[i],
                    key.centerX() + FlickSlide.dirX(i) * (key.width() / 2f - inset),
                    key.centerY() + FlickSlide.dirY(i) * (key.height() / 2f - inset) + baseline,
                    text);
        }
    }

    private int background(Role role) {
        switch (role) {
            case FUNCTION: return palette.functionKey;
            case ACTION: return palette.actionKey;
            case ACTIVE: return palette.activeKey;
            default: return palette.key;
        }
    }

    private int labelColor(Role role) {
        switch (role) {
            case ACTION: return palette.actionLabel;
            case ACTIVE: return palette.activeLabel;
            default: return palette.label;
        }
    }

    static float baseline(Paint paint) { return -(paint.ascent() + paint.descent()) / 2f; }

    private float labelSize(boolean oneCharacter) {
        return dp(KeyboardTheme.keyLabelDp(twelveKey, oneCharacter, textScalePercent));
    }

    private float scaled(float value) { return dp(value) * textScalePercent / 100f; }

    private float dp(float value) { return value * density; }
}
