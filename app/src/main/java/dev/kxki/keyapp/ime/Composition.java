package dev.kxki.keyapp.ime;

import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;

import dev.kxki.keyapp.kana.KanaTable;

/**
 * The text being composed: its kana reading and what the editor shows, each
 * with its own cursor, because the two differ once kanji appear. Positions are
 * code points; {@link PreeditMap} relates them.
 */
public final class Composition {
    private PreeditMap map = PreeditMap.IDENTITY;
    private String reading = "";
    private String visible = "";
    private int readingCursor;
    private int visibleCursor;

    public boolean isEmpty() { return reading.isEmpty(); }

    public String reading() { return reading; }

    /** Text the editor shows, underlined. */
    public String visible() { return visible; }

    public int readingCursor() { return readingCursor; }

    public int visibleCursor() { return visibleCursor; }

    public int visibleLength() { return KanaTable.codePointLength(visible); }

    /** Where {@code readingPosition} is in the visible text. */
    public int toVisible(int readingPosition) {
        return KanaTable.clamp(map.toVisible(readingPosition), 0, visibleLength());
    }

    public void clear() { setKana("", 0); }

    /** Plain kana, not known to the engine (yet): both texts are the same. */
    public void setKana(String kana, int cursor) {
        map = PreeditMap.IDENTITY;
        reading = kana;
        visible = kana;
        readingCursor = KanaTable.clamp(cursor, 0, KanaTable.codePointLength(kana));
        visibleCursor = readingCursor;
    }

    public void insert(String kana) {
        setKana(KanaTable.insertCodePoints(reading, readingCursor, kana),
                readingCursor + KanaTable.codePointLength(kana));
    }

    public void deleteBeforeCursor() {
        if (readingCursor == 0) return;
        setKana(KanaTable.removeCodePointBefore(reading, readingCursor), readingCursor - 1);
    }

    /** Falls back to kana after the engine lost the conversion. */
    public void dropConversion() { setKana(reading, readingCursor); }

    /** Takes over what the engine composed. */
    public void set(ProtoCommands.Preedit preedit) {
        map = PreeditMap.of(preedit);
        reading = map.reading();
        visible = map.visible();
        visibleCursor = KanaTable.clamp(preedit.getCursor(), 0, visibleLength());
        readingCursor = map.toReading(visibleCursor);
    }
}
