package dev.kxki.keyapp.ime;

import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.kxki.keyapp.kana.KanaTable;

/**
 * Relates the text shown in the editor to the kana reading behind it.
 *
 * <p>Mozc reports its cursor in <em>visible</em> code points, but edits such as
 * adding a dakuten work on the <em>reading</em>, which usually differs in length
 * once kanji are shown. Segment boundaries map exactly; positions inside a
 * converted segment have no true counterpart and map proportionally.
 */
public final class PreeditMap {
    /** Kana-only text: visible and reading are the same. */
    public static final PreeditMap IDENTITY = new PreeditMap(Collections.emptyList());

    /** One piece of the composition: what is shown and how it is read. */
    public static final class Segment {
        final String value;
        final String key;

        public Segment(String value, String key) {
            this.value = value == null ? "" : value;
            this.key = key == null ? "" : key;
        }
    }

    private final List<Segment> segments;

    public PreeditMap(List<Segment> segments) {
        this.segments = segments;
    }

    public static PreeditMap of(ProtoCommands.Preedit preedit) {
        List<Segment> segments = new ArrayList<>(preedit.getSegmentCount());
        for (ProtoCommands.Preedit.Segment segment : preedit.getSegmentList()) {
            segments.add(new Segment(segment.getValue(),
                    segment.hasKey() ? segment.getKey() : segment.getValue()));
        }
        return new PreeditMap(segments);
    }

    public String visible() {
        StringBuilder text = new StringBuilder();
        for (Segment segment : segments) text.append(segment.value);
        return text.toString();
    }

    public String reading() {
        StringBuilder text = new StringBuilder();
        for (Segment segment : segments) text.append(segment.key);
        return text.toString();
    }

    public int toReading(int visibleCursor) { return convert(visibleCursor, true); }

    public int toVisible(int readingCursor) { return convert(readingCursor, false); }

    private int convert(int cursor, boolean fromVisible) {
        int wanted = Math.max(0, cursor);
        if (segments.isEmpty()) return wanted;
        int from = 0;
        int to = 0;
        for (Segment segment : segments) {
            int fromLength = KanaTable.codePointLength(fromVisible ? segment.value : segment.key);
            int toLength = KanaTable.codePointLength(fromVisible ? segment.key : segment.value);
            int offset = wanted - from;
            if (offset <= 0) return to;
            if (offset < fromLength) {
                return to + (int) (((long) offset * toLength + fromLength / 2) / fromLength);
            }
            from += fromLength;
            to += toLength;
        }
        return to;
    }
}
