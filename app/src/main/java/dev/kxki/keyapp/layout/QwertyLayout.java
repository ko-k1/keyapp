package dev.kxki.keyapp.layout;

import dev.kxki.keyapp.keyboard.KeyLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Raw US QWERTY panel. Split mode divides it t|y, g|h, v|b with natural stagger. */
public final class QwertyLayout implements KeyboardLayoutProvider {
    @Override public KeyboardLayoutId id() { return KeyboardLayoutId.QWERTY; }

    @Override public List<RowSpec> rows(KeyLayout.Input in) {
        boolean shifted = in.mode.shifted;
        KeySpec[] top = letters("qwertyuiop", shifted);
        KeySpec[] home = letters("asdfghjkl", shifted);
        KeySpec[] bottom = letters("zxcvbnm", shifted);
        KeySpec shift = KeySpec.key(shifted ? "⇪" : "⇧", "#shift");
        KeySpec delete = KeySpec.key("⌫", "#del");
        List<RowSpec> rows = new ArrayList<>(4);
        if (in.split) {
            rows.add(Rows.splitTopRow(top));
            rows.add(Rows.splitHomeRow(home));
            rows.add(Rows.splitShiftRow(shift, bottom, delete));
        } else {
            rows.add(RowSpec.of(top));
            rows.add(RowSpec.of(home));
            List<KeySpec> third = new ArrayList<>();
            third.add(shift);
            third.addAll(Arrays.asList(bottom));
            third.add(delete);
            rows.add(RowSpec.of(third));
        }
        rows.add(Rows.spaceRow(in.split,
                KeySpec.key("123", "#sym"), KeySpec.key("かな", "#jp"),
                KeySpec.key("clip", "#clip"),
                KeySpec.key(Rows.enterLabel(in.enterLabel, Rows.DEFAULT_ENTER_QWERTY), "#enter")));
        return rows;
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
