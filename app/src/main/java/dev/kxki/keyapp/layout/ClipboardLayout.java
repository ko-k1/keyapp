package dev.kxki.keyapp.layout;

import dev.kxki.keyapp.ClipboardLogic;
import dev.kxki.keyapp.keyboard.KeyLayout;

import java.util.ArrayList;
import java.util.List;

/** Clipboard history panel. Rows are lists, so they never split. */
public final class ClipboardLayout implements KeyboardLayoutProvider {
    public static final String PASTE_PREFIX = "#clipboard:";

    @Override public KeyboardLayoutId id() { return KeyboardLayoutId.CLIPBOARD; }

    @Override public List<RowSpec> rows(KeyLayout.Input in) {
        List<RowSpec> rows = new ArrayList<>();
        rows.add(RowSpec.of(KeySpec.key("Clear", "#clear"), KeySpec.key("ABC", "#en"),
                KeySpec.key("かな", "#jp")));
        if (in.clipboardHistory.isEmpty()) {
            rows.add(RowSpec.of(KeySpec.key("Clipboard empty", "")));
            return rows;
        }
        for (int row = 0; row < in.visibleClipboardRows
                && in.clipboardScroll + row < in.clipboardHistory.size(); row++) {
            int index = in.clipboardScroll + row;
            rows.add(RowSpec.of(KeySpec.key(
                    ClipboardLogic.clipboardLabel(in.clipboardHistory.get(index)),
                    PASTE_PREFIX + index)));
        }
        return rows;
    }
}
