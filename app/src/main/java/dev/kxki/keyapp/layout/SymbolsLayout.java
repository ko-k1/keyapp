package dev.kxki.keyapp.layout;

import dev.kxki.keyapp.keyboard.KeyLayout;

import java.util.ArrayList;
import java.util.List;

/** Symbols panel (both shift layers); split mirrors QWERTY's natural stagger. */
public final class SymbolsLayout implements KeyboardLayoutProvider {
    private final boolean shifted;

    public SymbolsLayout(boolean shifted) {
        this.shifted = shifted;
    }

    @Override public KeyboardLayoutId id() {
        return shifted ? KeyboardLayoutId.SYMBOLS_SHIFTED : KeyboardLayoutId.SYMBOLS;
    }

    @Override public List<RowSpec> rows(KeyLayout.Input in) {
        KeySpec[] first = KeySpec.chars(shifted ? "~`|^_=\\/[]" : "1234567890");
        KeySpec[] second = KeySpec.chars(shifted ? "{}<>€£¥©®™" : "@#$%&*-+()");
        KeySpec[] third = KeySpec.chars(shifted ? "•√π÷×°¶" : ",?!'\":;");
        KeySpec shift = KeySpec.key(shifted ? "⇪" : "⇧", "#shift");
        KeySpec delete = KeySpec.key("⌫", "#del");
        List<RowSpec> rows = new ArrayList<>(4);
        if (in.split) {
            // Both upper rows have ten keys, so they line up like QWERTY's top row.
            rows.add(Rows.splitTopRow(first));
            rows.add(Rows.splitTopRow(second));
            rows.add(Rows.splitShiftRow(shift, third, delete));
        } else {
            rows.add(RowSpec.of(first));
            rows.add(RowSpec.of(second));
            rows.add(RowSpec.of(Rows.concat(new KeySpec[]{shift}, third, new KeySpec[]{delete})));
        }
        rows.add(Rows.spaceRow(in.split,
                KeySpec.key("ABC", "#abc"), KeySpec.key("clip", "#clip"),
                KeySpec.key(".", "."),
                KeySpec.key(Rows.enterLabel(in.enterLabel, Rows.DEFAULT_ENTER_QWERTY), "#enter")));
        return rows;
    }
}
