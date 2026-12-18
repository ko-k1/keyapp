package dev.kxki.keyapp.layout;

import dev.kxki.keyapp.keyboard.KeyLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Raw US QWERTY panel. Split mode divides it 5|5 with the usual stagger. */
public final class QwertyLayout implements KeyboardLayoutProvider {
    @Override public KeyboardLayoutId id() { return KeyboardLayoutId.QWERTY; }

    @Override public List<RowSpec> rows(KeyLayout.Input in) {
        boolean shifted = in.mode.shifted;
        List<RowSpec> rows = new ArrayList<>(4);
        rows.add(RowSpec.of(letters("qwertyuiop", shifted)).splitAt(5));
        rows.add(RowSpec.of(letters("asdfghjkl", shifted)).splitAt(5).rightOffset(0.5f));
        List<KeySpec> third = new ArrayList<>();
        third.add(KeySpec.key(shifted ? "⇪" : "⇧", "#shift"));
        third.addAll(Arrays.asList(letters("zxcvbnm", shifted)));
        third.add(KeySpec.key("⌫", "#del"));
        rows.add(RowSpec.of(third).splitAt(5).rightOffset(1f));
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
