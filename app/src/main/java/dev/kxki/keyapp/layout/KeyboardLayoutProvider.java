package dev.kxki.keyapp.layout;

import dev.kxki.keyapp.keyboard.KeyLayout;

import java.util.List;

/**
 * Single keyboard panel (one language/mode) described as rows of keys.
 *
 * <p>Providers only declare keys and how rows divide in split mode; pixel
 * geometry belongs to {@link dev.kxki.keyapp.keyboard.KeyPlacer}.
 */
public interface KeyboardLayoutProvider {
    KeyboardLayoutId id();

    List<RowSpec> rows(KeyLayout.Input in);
}
