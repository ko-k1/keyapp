package dev.kxki.keyapp.layout;

import static org.junit.Assert.assertEquals;

import dev.kxki.keyapp.keyboard.KeyLayout;
import dev.kxki.keyapp.keyboard.KeyboardMode;

import org.junit.Test;

public final class LayoutRegistryTest {
    private static KeyLayout.Input input() {
        KeyLayout.Input in = new KeyLayout.Input();
        in.leftPx = 0;
        in.topPx = 100;
        in.widthPx = 1000;
        in.keyHeightPx = 90;
        in.pitchPx = 100;
        in.gapPx = 6;
        in.marginPx = 24;
        return in;
    }

    @Test public void resolvesPanels() {
        KeyboardMode mode = KeyboardMode.initial();
        assertEquals(KeyboardLayoutId.QWERTY, LayoutRegistry.resolve(mode));
        mode = mode.withJapanese(true);
        assertEquals(KeyboardLayoutId.JAPANESE_FLICK, LayoutRegistry.resolve(mode));
        mode = mode.withNumberMode(true);
        assertEquals(KeyboardLayoutId.JAPANESE_NUMBERS, LayoutRegistry.resolve(mode));
        mode = mode.withNumberMode(false).withSymbols(true);
        assertEquals(KeyboardLayoutId.SYMBOLS, LayoutRegistry.resolve(mode));
        mode = mode.withShift(true, false);
        assertEquals(KeyboardLayoutId.SYMBOLS_SHIFTED, LayoutRegistry.resolve(mode));
        mode = mode.withClipboard(true);
        assertEquals(KeyboardLayoutId.CLIPBOARD, LayoutRegistry.resolve(mode));
    }

    @Test public void qwertyRowCountUnchanged() {
        assertEquals(10 + 9 + 9 + 5, KeyLayout.build(input()).size());
    }

    @Test public void everyPanelFillsFourRows() {
        KeyboardMode[] modes = {
                KeyboardMode.english(), KeyboardMode.japaneseKana(),
                KeyboardMode.japaneseNumbers(), KeyboardMode.symbolPanel(),
                KeyboardMode.symbolPanel().withShift(true, false),
        };
        for (KeyboardMode mode : modes) {
            for (boolean split : new boolean[] {false, true}) {
                KeyLayout.Input in = input();
                in.mode = mode;
                in.split = split;
                in.splitGapPx = 200;
                assertEquals(mode + " split=" + split, 4,
                        LayoutRegistry.rows(in).size());
            }
        }
    }

    @Test public void enterLabelFollowsEditorAction() {
        KeyLayout.Input in = input();
        in.enterLabel = "search";
        boolean found = false;
        for (KeyLayout.Key key : KeyLayout.build(in)) {
            if ("#enter".equals(key.value)) {
                assertEquals("search", key.label);
                found = true;
            }
        }
        assertEquals(true, found);
    }
}
