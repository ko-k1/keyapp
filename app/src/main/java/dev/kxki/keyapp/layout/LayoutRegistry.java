package dev.kxki.keyapp.layout;

import dev.kxki.keyapp.keyboard.KeyLayout;
import dev.kxki.keyapp.keyboard.KeyboardMode;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Registry mapping {@link KeyboardLayoutId} to providers. New languages
 * register a provider here; nothing in the view changes.
 */
public final class LayoutRegistry {
    private static final Map<KeyboardLayoutId, KeyboardLayoutProvider> PROVIDERS;

    static {
        Map<KeyboardLayoutId, KeyboardLayoutProvider> map =
                new EnumMap<>(KeyboardLayoutId.class);
        register(map, new QwertyLayout());
        register(map, new JapaneseFlickLayout());
        register(map, new JapaneseNumbersLayout());
        register(map, new SymbolsLayout(false));
        register(map, new SymbolsLayout(true));
        register(map, new ClipboardLayout());
        PROVIDERS = Collections.unmodifiableMap(map);
    }

    private LayoutRegistry() {}

    private static void register(Map<KeyboardLayoutId, KeyboardLayoutProvider> map,
            KeyboardLayoutProvider provider) {
        map.put(provider.id(), provider);
    }

    /** Resolves the panel for a mode. Clipboard wins over everything. */
    public static KeyboardLayoutId resolve(KeyboardMode mode) {
        if (mode.clipboard) return KeyboardLayoutId.CLIPBOARD;
        if (mode.symbols) {
            return mode.shifted ? KeyboardLayoutId.SYMBOLS_SHIFTED : KeyboardLayoutId.SYMBOLS;
        }
        if (mode.japanese && mode.numberMode) return KeyboardLayoutId.JAPANESE_NUMBERS;
        if (mode.japanese) return KeyboardLayoutId.JAPANESE_FLICK;
        return KeyboardLayoutId.QWERTY;
    }

    public static List<RowSpec> rows(KeyboardLayoutId id, KeyLayout.Input in) {
        KeyboardLayoutProvider provider = PROVIDERS.get(id);
        if (provider == null) provider = PROVIDERS.get(KeyboardLayoutId.QWERTY);
        return provider.rows(in);
    }

    public static List<RowSpec> rows(KeyLayout.Input in) {
        return rows(resolve(in.mode), in);
    }
}
