package dev.kxki.keyapp.layout;

import dev.kxki.keyapp.keyboard.KeyLayout;

import java.util.Arrays;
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
        return Arrays.asList(
                // Both upper rows have ten keys, so they line up like QWERTY's top row.
                Rows.topRow(in.split, first),
                Rows.topRow(in.split, second),
                Rows.shiftRow(in.split, shifted, third),
                Rows.spaceRow(in, KeySpec.key("ABC", "#abc"), KeySpec.key("clip", "#clip"),
                        KeySpec.key(".", ".")));
    }
}
