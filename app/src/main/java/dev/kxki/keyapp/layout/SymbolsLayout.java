package dev.kxki.keyapp.layout;

import dev.kxki.keyapp.keyboard.KeyLayout;

import java.util.ArrayList;
import java.util.List;

/** Symbols panel (both shift layers); split mirrors QWERTY. */
public final class SymbolsLayout implements KeyboardLayoutProvider {
    private final boolean shifted;

    public SymbolsLayout(boolean shifted) {
        this.shifted = shifted;
    }

    @Override public KeyboardLayoutId id() {
        return shifted ? KeyboardLayoutId.SYMBOLS_SHIFTED : KeyboardLayoutId.SYMBOLS;
    }

    @Override public List<RowSpec> rows(KeyLayout.Input in) {
        List<RowSpec> rows = new ArrayList<>(4);
        if (shifted) {
            rows.add(RowSpec.of(KeySpec.chars("~`|^_=\\/[]")).splitAt(5));
            rows.add(RowSpec.of(KeySpec.chars("{}<>€£¥©®™")).splitAt(5));
            rows.add(RowSpec.of(Rows.concat(new KeySpec[]{KeySpec.key("⇪", "#shift")},
                    KeySpec.chars("•√π÷×°¶"), new KeySpec[]{KeySpec.key("⌫", "#del")}))
                    .splitAt(5).rightOffset(1f));
        } else {
            rows.add(RowSpec.of(KeySpec.chars("1234567890")).splitAt(5));
            rows.add(RowSpec.of(KeySpec.chars("@#$%&*-+()")).splitAt(5));
            rows.add(RowSpec.of(Rows.concat(new KeySpec[]{KeySpec.key("⇧", "#shift")},
                    KeySpec.chars(",?!'\":;"), new KeySpec[]{KeySpec.key("⌫", "#del")}))
                    .splitAt(5).rightOffset(1f));
        }
        rows.add(Rows.spaceRow(in.split,
                KeySpec.key("ABC", "#abc"), KeySpec.key("clip", "#clip"),
                KeySpec.key(".", "."),
                KeySpec.key(Rows.enterLabel(in.enterLabel, Rows.DEFAULT_ENTER_QWERTY), "#enter")));
        return rows;
    }
}
