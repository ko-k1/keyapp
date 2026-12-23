package dev.kxki.keyapp.layout;

import static dev.kxki.keyapp.layout.KeySpec.key;

import dev.kxki.keyapp.keyboard.KeyLayout;

import java.util.List;

/**
 * Japanese 12-key flick panel. Return and 123 span the two bottom rows, so
 * neither outer column has a dead key. Space and return are labelled with what
 * they do right now: convert and confirm while kana is composed.
 */
public final class JapaneseFlickLayout implements KeyboardLayoutProvider {
    @Override public KeyboardLayoutId id() { return KeyboardLayoutId.JAPANESE_FLICK; }

    @Override public List<RowSpec> rows(KeyLayout.Input in) {
        String space = in.composing ? "変換" : "空白";
        String enter = in.composing ? "確定" : enterLabel(in.enterLabel);
        KeySpec[][] grid = {
                {key("clip", "#clip"), key("あ", "あ"), key("か", "か"), key("さ", "さ"),
                        key("⌫", "#del")},
                {key("ABC", "#en"), key("た", "た"), key("な", "な"), key("は", "は"),
                        key(space, " ")},
                {key("123", "#num").spanRows(2), key("ま", "ま"), key("や", "や"), key("ら", "ら"),
                        key(enter, "#enter").spanRows(2)},
                {KeySpec.spacer(), key("小ﾞﾟ", "#small"), key("わ", "わ"), key("、。", "、"),
                        KeySpec.spacer()},
        };
        return Rows.twelveKey(grid, in.split);
    }

    private static String enterLabel(String requested) {
        switch (requested == null ? "" : requested) {
            case "": return "改行";
            case "go": return "開く";
            case "search": return "検索";
            case "send": return "送信";
            case "next": return "次へ";
            case "done": return "完了";
            case "prev": return "前へ";
            default: return requested;
        }
    }
}
