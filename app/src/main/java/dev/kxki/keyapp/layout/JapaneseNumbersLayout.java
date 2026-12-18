package dev.kxki.keyapp.layout;

import static dev.kxki.keyapp.layout.KeySpec.key;

import dev.kxki.keyapp.keyboard.KeyLayout;

import java.util.List;

/** Numeric 12-key panel (Japanese 123 key, and number/phone/date fields). */
public final class JapaneseNumbersLayout implements KeyboardLayoutProvider {
    @Override public KeyboardLayoutId id() { return KeyboardLayoutId.JAPANESE_NUMBERS; }

    @Override public List<RowSpec> rows(KeyLayout.Input in) {
        String enter = Rows.enterLabel(in.enterLabel, Rows.DEFAULT_ENTER_TWELVE_KEY);
        KeySpec[][] grid = {
                {key("clip", "#clip"), key("1", "1"), key("2", "2"), key("3", "3"),
                        key("⌫", "#del")},
                {key("ABC", "#en"), key("4", "4"), key("5", "5"), key("6", "6"),
                        key("space", " ")},
                {key("かな", "#jp"), key("7", "7"), key("8", "8"), key("9", "9"),
                        key(",", ",")},
                {key("-", "-"), key(".", "."), key("0", "0"), key("/", "/"),
                        key(enter, "#enter")},
        };
        return Rows.twelveKey(grid, in.split);
    }
}
