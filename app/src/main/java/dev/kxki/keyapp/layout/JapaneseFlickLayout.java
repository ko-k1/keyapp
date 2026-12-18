package dev.kxki.keyapp.layout;

import static dev.kxki.keyapp.layout.KeySpec.key;

import dev.kxki.keyapp.keyboard.KeyLayout;

import java.util.List;

/**
 * Japanese 12-key flick panel. Return spans the two bottom rows so the
 * right column has no dead key next to it.
 */
public final class JapaneseFlickLayout implements KeyboardLayoutProvider {
    @Override public KeyboardLayoutId id() { return KeyboardLayoutId.JAPANESE_FLICK; }

    @Override public List<RowSpec> rows(KeyLayout.Input in) {
        String enter = Rows.enterLabel(in.enterLabel, Rows.DEFAULT_ENTER_TWELVE_KEY);
        KeySpec[][] grid = {
                {key("clip", "#clip"), key("あ", "あ"), key("か", "か"), key("さ", "さ"),
                        key("⌫", "#del")},
                {key("ABC", "#en"), key("た", "た"), key("な", "な"), key("は", "は"),
                        key("space", " ")},
                {key("123", "#num"), key("ま", "ま"), key("や", "や"), key("ら", "ら"),
                        key(enter, "#enter").spanRows(2)},
                {KeySpec.blank(), key("小", "#small"), key("わ", "わ"), key("、。", "、"),
                        KeySpec.spacer()},
        };
        return Rows.twelveKey(grid, in.split);
    }
}
