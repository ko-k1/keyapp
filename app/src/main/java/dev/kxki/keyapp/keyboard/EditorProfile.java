package dev.kxki.keyapp.keyboard;

/**
 * What kind of field is being edited, derived from {@code EditorInfo.inputType}
 * and {@code imeOptions}. Drives the initial panel, the enter key label and
 * which English typing helpers are safe. Pure (constants mirrored from
 * {@code android.text.InputType}/{@code EditorInfo}) so it is unit-testable.
 */
public final class EditorProfile {
    public enum Kind { TEXT, RAW, PASSWORD, EMAIL, URI, NUMBER, PHONE, DATETIME }

    // android.text.InputType
    static final int TYPE_MASK_CLASS = 0x0000000f;
    static final int TYPE_MASK_VARIATION = 0x00000ff0;
    static final int TYPE_CLASS_TEXT = 0x00000001;
    static final int TYPE_CLASS_NUMBER = 0x00000002;
    static final int TYPE_CLASS_PHONE = 0x00000003;
    static final int TYPE_CLASS_DATETIME = 0x00000004;
    static final int TYPE_TEXT_VARIATION_URI = 0x00000010;
    static final int TYPE_TEXT_VARIATION_EMAIL_ADDRESS = 0x00000020;
    static final int TYPE_TEXT_VARIATION_PASSWORD = 0x00000080;
    static final int TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090;
    static final int TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS = 0x000000d0;
    static final int TYPE_TEXT_VARIATION_WEB_PASSWORD = 0x000000e0;
    static final int TYPE_NUMBER_VARIATION_PASSWORD = 0x00000010;

    // android.view.inputmethod.EditorInfo
    static final int IME_MASK_ACTION = 0x000000ff;
    static final int IME_ACTION_GO = 0x00000002;
    static final int IME_ACTION_SEARCH = 0x00000003;
    static final int IME_ACTION_SEND = 0x00000004;
    static final int IME_ACTION_NEXT = 0x00000005;
    static final int IME_ACTION_DONE = 0x00000006;
    static final int IME_ACTION_PREVIOUS = 0x00000007;
    static final int IME_FLAG_NO_ENTER_ACTION = 0x40000000;

    public final Kind kind;
    public final String enterLabel;

    private EditorProfile(Kind kind, String enterLabel) {
        this.kind = kind;
        this.enterLabel = enterLabel;
    }

    public static EditorProfile from(int inputType, int imeOptions) {
        return new EditorProfile(classify(inputType), enterLabel(imeOptions));
    }

    public static EditorProfile plainText() {
        return new EditorProfile(Kind.TEXT, "");
    }

    static Kind classify(int inputType) {
        int inputClass = inputType & TYPE_MASK_CLASS;
        int variation = inputType & TYPE_MASK_VARIATION;
        switch (inputClass) {
            case 0: return Kind.RAW;
            case TYPE_CLASS_NUMBER:
                return variation == TYPE_NUMBER_VARIATION_PASSWORD ? Kind.PASSWORD : Kind.NUMBER;
            case TYPE_CLASS_PHONE: return Kind.PHONE;
            case TYPE_CLASS_DATETIME: return Kind.DATETIME;
            case TYPE_CLASS_TEXT:
                switch (variation) {
                    case TYPE_TEXT_VARIATION_PASSWORD:
                    case TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
                    case TYPE_TEXT_VARIATION_WEB_PASSWORD:
                        return Kind.PASSWORD;
                    case TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
                    case TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS:
                        return Kind.EMAIL;
                    case TYPE_TEXT_VARIATION_URI:
                        return Kind.URI;
                    default:
                        return Kind.TEXT;
                }
            default:
                return Kind.TEXT;
        }
    }

    /** Empty means "use the panel's default return glyph". */
    static String enterLabel(int imeOptions) {
        if ((imeOptions & IME_FLAG_NO_ENTER_ACTION) != 0) return "";
        switch (imeOptions & IME_MASK_ACTION) {
            case IME_ACTION_GO: return "go";
            case IME_ACTION_SEARCH: return "search";
            case IME_ACTION_SEND: return "send";
            case IME_ACTION_NEXT: return "next";
            case IME_ACTION_DONE: return "done";
            case IME_ACTION_PREVIOUS: return "prev";
            default: return "";
        }
    }

    /**
     * Panel to show when this field gains focus. Numeric fields get the number
     * pad; addresses and passwords stay on ASCII; prose restores the language
     * the user last chose.
     */
    public KeyboardMode initialMode(boolean lastJapanese) {
        switch (kind) {
            case NUMBER:
            case PHONE:
            case DATETIME:
                return KeyboardMode.japaneseNumbers();
            case PASSWORD:
            case EMAIL:
            case URI:
                return KeyboardMode.english();
            default:
                return lastJapanese ? KeyboardMode.japaneseKana() : KeyboardMode.english();
        }
    }

    /** Only prose fields record the user's language choice. */
    public boolean remembersLanguage() {
        return kind == Kind.TEXT || kind == Kind.RAW;
    }

    /** Sentence auto-caps would corrupt addresses, passwords and raw terminals. */
    public boolean allowsAutoCaps() {
        return kind == Kind.TEXT;
    }

    public boolean allowsDoubleSpacePeriod() {
        return kind == Kind.TEXT;
    }
}
