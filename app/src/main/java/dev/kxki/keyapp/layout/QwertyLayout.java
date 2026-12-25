package dev.kxki.keyapp.layout;

import dev.kxki.keyapp.keyboard.KeyLayout;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Raw US QWERTY panel. Split mode divides it t|y, g|h, v|b with natural stagger. */
public final class QwertyLayout implements KeyboardLayoutProvider {
    @Override public KeyboardLayoutId id() { return KeyboardLayoutId.QWERTY; }

    @Override public List<RowSpec> rows(KeyLayout.Input in) {
        boolean shifted = in.mode.shifted;
        return Arrays.asList(
                Rows.topRow(in.split, letters("qwertyuiop", shifted)),
                Rows.homeRow(in.split, letters("asdfghjkl", shifted)),
                Rows.shiftRow(in.split, shifted, letters("zxcvbnm", shifted)),
                Rows.spaceRow(in, KeySpec.key("123", "#sym"), KeySpec.key("かな", "#jp"),
                        KeySpec.key("clip", "#clip")));
    }

    /** Values stay lowercase; the view uppercases on commit while shifted. */
    private static KeySpec[] letters(String lower, boolean shifted) {
        KeySpec[] keys = new KeySpec[lower.length()];
        for (int i = 0; i < lower.length(); i++) {
            String value = String.valueOf(lower.charAt(i));
            keys[i] = KeySpec.key(shifted ? value.toUpperCase(Locale.ROOT) : value, value);
        }
        return keys;
    }
}
