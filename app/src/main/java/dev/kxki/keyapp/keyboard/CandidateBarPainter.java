package dev.kxki.keyapp.keyboard;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;

import dev.kxki.keyapp.ime.ImeCandidate;

import java.util.List;

/** Draws {@link CandidateBar}: plain text on the glass, a pill only where it matters. */
public final class CandidateBarPainter {
    private static final float FADE_DP = 22f;
    private static final float ICON_DP = 20f;
    /** Candidates drop in from this many rows above their place. */
    private static final float DROP_ROWS = 0.55f;
    /** How much of the stretch beyond fully open the rows show. */
    private static final float STRETCH = 0.6f;
    private static final float SHEEN_DP = 90f;

    private final CandidateBar bar;
    private final String unavailableNotice;
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path chevron = new Path();

    private GlassPalette palette;
    // Label color that fades out at the scrolled edges of the strip.
    private Shader fade;
    private float fadeLeft;
    private float fadeRight;
    private int fadeSides;
    /** Light along the lower edge of the list while it moves. */
    private Shader sheen;

    public CandidateBarPainter(CandidateBar bar, String unavailableNotice) {
        this.bar = bar;
        this.unavailableNotice = unavailableNotice;
    }

    public void setPalette(GlassPalette next) {
        palette = next;
        fade = null;
        int clear = KeyboardTheme.withAlpha(next.glow, 0);
        sheen = new LinearGradient(0, -dp(SHEEN_DP), 0, dp(SHEEN_DP) / 3f,
                new int[] {clear, next.glow, clear}, new float[] {0f, 0.75f, 1f},
                Shader.TileMode.CLAMP);
    }

    public void draw(Canvas canvas) {
        drawPrivacy(canvas);
        if (bar.showsUnavailableNotice()) {
            prepare(13, Paint.Align.LEFT, palette.warning);
            canvas.drawText(unavailableNotice, bar.stripLeft + dp(2), middle(bar.barHeight()), text);
            return;
        }
        if (!bar.candidates().isEmpty()) {
            float give = bar.give();
            canvas.translate(0f, give);
            if (bar.isJapanese()) drawStrip(canvas); else drawSlots(canvas);
            canvas.translate(0f, -give);
            if (bar.isJapanese()) drawButtons(canvas);
        }
        float expansion = bar.expansion();
        if (expansion > 0f) drawList(canvas, bar.shownList(), expansion);
    }

    private void drawPrivacy(Canvas canvas) {
        text.setColor(bar.isPrivate() ? palette.privateAccent : palette.secondary);
        (bar.isPrivate() ? KeyIcons.PRIVATE_ON : KeyIcons.PRIVATE_OFF).draw(canvas, text,
                bar.left + dp(KeyboardTheme.BAR_BUTTON_DP) / 2f, bar.barHeight() / 2f,
                dp(ICON_DP - 3));
    }

    /** Up to three equal slots for Latin text. */
    private void drawSlots(Canvas canvas) {
        List<ImeCandidate> items = bar.candidates();
        for (int i = 0; i < items.size(); i++) {
            ImeCandidate item = items.get(i);
            bar.chipRect(i, rect);
            if (item.focused) drawPill(canvas, rect, 1f);
            if (i > 0 && !item.focused && !items.get(i - 1).focused) drawHairline(canvas, rect.left);
            prepare(KeyboardTheme.CANDIDATE_TEXT_DP, Paint.Align.CENTER, palette.label);
            canvas.drawText(fit(item.value, bar.textWidths[i], rect.width() - dp(12)),
                    rect.centerX(), middle(bar.barHeight()), text);
        }
    }

    private void drawStrip(Canvas canvas) {
        List<ImeCandidate> items = bar.candidates();
        canvas.save();
        canvas.clipRect(bar.stripLeft, 0, bar.stripRight, bar.barHeight());
        prepare(KeyboardTheme.CANDIDATE_TEXT_DP, Paint.Align.CENTER, palette.label);
        float baseline = middle(bar.barHeight());
        Shader edge = edgeFade();
        float tail = bar.tailPresence();
        for (int i = bar.firstVisible(); i < items.size(); i++) {
            float presence = i < bar.inStrip() ? 1f : tail;
            bar.chipRect(i, rect);
            if (rect.left >= bar.stripRight || presence <= 0f) break;
            if (items.get(i).focused) drawPill(canvas, rect, presence);
            text.setShader(edge);
            text.setAlpha(Math.round(255 * presence));
            canvas.drawText(items.get(i).value, rect.centerX(), baseline, text);
            text.setShader(null);
        }
        canvas.restore();
    }

    private void drawButtons(Canvas canvas) {
        text.setColor(palette.secondary);
        if (bar.showsAddWord()) {
            bar.addWordRect(rect);
            KeyIcons.PLUS.draw(canvas, text, rect.centerX(), rect.centerY(), dp(ICON_DP));
        }
        if (!bar.showsExpand()) return;
        bar.expandRect(rect);
        KeyIcons.drawChevron(canvas, text, chevron, rect.centerX(), rect.centerY(), dp(ICON_DP),
                KeyboardGeometry.clamp(bar.expansion(), 0f, 1f));
    }

    /**
     * The other candidates on a grid over the keys, with their meaning where
     * Mozc gives one. While the list opens they drop into place as its lower
     * edge passes them.
     */
    private void drawList(Canvas canvas, CandidateList list, float expansion) {
        canvas.save();
        canvas.clipRect(bar.left, list.top, bar.right, list.bottom);
        drawSheen(canvas, list, list.edge(expansion));
        float stretch = Math.max(0f, expansion - 1f) * STRETCH;
        for (int i = list.firstVisible(); i < list.end(); i++) {
            list.cellRect(i, rect);
            if (rect.top >= list.bottom) break;
            float presence = list.presence(rect, expansion);
            if (presence <= 0f) continue; // further to the right than the edge has come
            float missing = (1f - presence) * (1f - presence);
            rect.offset(0f, (rect.top - list.top) * stretch
                    - missing * DROP_ROWS * list.rowHeight);
            drawCell(canvas, list.item(i), list.textWidth(i), presence);
        }
        canvas.restore();
    }

    /** Draws a candidate of the list in {@link #rect}. */
    private void drawCell(Canvas canvas, ImeCandidate item, float width, float presence) {
        if (item.focused) drawPill(canvas, rect, presence);
        fill.setColor(KeyboardTheme.faded(palette.hairline, presence));
        canvas.drawRect(rect.left + dp(4), rect.top, rect.right - dp(4), rect.top + 1f, fill);

        boolean annotated = !item.label.isEmpty();
        float room = rect.width() - dp(8);
        prepare(KeyboardTheme.CANDIDATE_TEXT_DP, Paint.Align.CENTER,
                KeyboardTheme.faded(palette.label, presence));
        canvas.drawText(fit(item.value, width, room), rect.centerX(),
                rect.centerY() - (annotated ? dp(6) : 0) + KeyPainter.baseline(text), text);
        if (!annotated) return;
        prepare(KeyboardTheme.ANNOTATION_TEXT_DP, Paint.Align.CENTER,
                KeyboardTheme.faded(palette.secondary, presence));
        canvas.drawText(fit(item.label, text.measureText(item.label), room), rect.centerX(),
                rect.centerY() + dp(13) + KeyPainter.baseline(text), text);
    }

    private void drawSheen(Canvas canvas, CandidateList list, float edge) {
        float way = (edge - list.top) / (list.bottom - list.top);
        if (way >= 1f) return;
        fill.setShader(sheen);
        fill.setAlpha(Math.round(255 * 4f * way * (1f - way)));
        canvas.save();
        canvas.translate(0f, edge);
        canvas.drawRect(bar.left, -dp(SHEEN_DP), bar.right, dp(SHEEN_DP) / 3f, fill);
        canvas.restore();
        fill.setShader(null);
        fill.setAlpha(255);
    }

    // ----------------------------------------------------------------- helpers

    private void drawPill(Canvas canvas, RectF around, float presence) {
        fill.setColor(KeyboardTheme.faded(palette.pill, presence));
        float radius = bar.pillRadius();
        canvas.drawRoundRect(around.left + dp(2), around.top + dp(CandidateBar.PILL_INSET_DP),
                around.right - dp(2), around.bottom - dp(CandidateBar.PILL_INSET_DP),
                radius, radius, fill);
    }

    private void drawHairline(Canvas canvas, float x) {
        fill.setColor(palette.hairline);
        canvas.drawRect(x - dp(0.5f), dp(13), x + dp(0.5f), bar.barHeight() - dp(13), fill);
    }

    private void prepare(float sizeDp, Paint.Align align, int color) {
        text.setTextSize(dp(sizeDp));
        text.setTextAlign(align);
        text.setColor(color);
    }

    private float middle(float height) { return height / 2f + KeyPainter.baseline(text); }

    /** Shrinks {@code text} a little, then ellipsizes, to stay within {@code room}. */
    private String fit(String value, float width, float room) {
        if (width <= room || width <= 0) return value;
        text.setTextSize(text.getTextSize() * Math.max(0.76f, room / width));
        if (text.measureText(value) <= room) return value;
        return TextUtils.ellipsize(value, text, room, TextUtils.TruncateAt.END).toString();
    }

    private Shader edgeFade() {
        int sides = (bar.canScrollLeft() ? 1 : 0) | (bar.canScrollRight() ? 2 : 0);
        if (sides == 0) return null;
        if (fade == null || sides != fadeSides || fadeLeft != bar.stripLeft
                || fadeRight != bar.stripRight) {
            fadeSides = sides;
            fadeLeft = bar.stripLeft;
            fadeRight = bar.stripRight;
            float part = Math.min(0.5f, dp(FADE_DP) / Math.max(1f, fadeRight - fadeLeft));
            int solid = palette.label;
            int clear = KeyboardTheme.withAlpha(solid, 0);
            fade = new LinearGradient(fadeLeft, 0, fadeRight, 0,
                    new int[] {(sides & 1) != 0 ? clear : solid, solid, solid,
                            (sides & 2) != 0 ? clear : solid},
                    new float[] {0f, part, 1f - part, 1f}, Shader.TileMode.CLAMP);
        }
        return fade;
    }

    private float dp(float value) { return bar.dp(value); }
}
