package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import org.junit.Test;

import dev.kxki.keyapp.privacy.PrivacyPolicy;

/** KAI-05: privacy-mode boundaries for editors, dictionary, clipboard and manifest. */
public final class PrivacyBoundaryTest {

    @Test public void sensitiveInputTypesForcePrivateMode() {
        assertTrue(PrivacyPolicy.isSensitive(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.IME_NULL));
        assertTrue(PrivacyPolicy.isSensitive(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, EditorInfo.IME_NULL));
        assertTrue(PrivacyPolicy.isSensitive(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, EditorInfo.IME_NULL));
        assertTrue(PrivacyPolicy.isSensitive(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD, EditorInfo.IME_NULL));
        assertTrue(PrivacyPolicy.isSensitive(
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_NORMAL,
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
        assertFalse(PrivacyPolicy.isSensitive(
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_NORMAL,
                EditorInfo.IME_NULL));
        assertFalse(PrivacyPolicy.isSensitive(
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                EditorInfo.IME_NULL));
        assertFalse(PrivacyPolicy.isSensitive(InputType.TYPE_CLASS_NUMBER, EditorInfo.IME_NULL));
        assertFalse(PrivacyPolicy.isSensitive((EditorInfo) null));
    }

    @Test public void clipboardCaptureBlockedInPrivateModes() {
        assertTrue(PrivacyPolicy.shouldBlockCapture(true, false));
        assertTrue(PrivacyPolicy.shouldBlockCapture(false, true));
        assertTrue(PrivacyPolicy.shouldBlockCapture(true, true));
        assertFalse(PrivacyPolicy.shouldBlockCapture(false, false));
        assertTrue(ClipboardLogic.shouldBlockCapture(true, false));
        assertFalse(ClipboardLogic.shouldBlockCapture(false, false));
    }

    @Test public void privateModeBlocksUserWordRegistration() {
        FakeUserDict dict = new FakeUserDict();
        RecordingStateListener listener = new RecordingStateListener();
        FakePrivacyTransport transport = new FakePrivacyTransport();
        JapaneseImeController controller = new JapaneseImeController(
                transport, listener, Runnable::run, Runnable::run, dict);
        controller.begin(true);
        assertFalse(controller.addUserWord("か", "カスタム"));
        controller.begin(false);
        // Non-private mode delegates to the provider.
        controller.addUserWord("か", "カスタム");
        assertEquals(1, dict.adds);
    }

    @Test public void manifestDeclaresNoNetworkPermission() throws Exception {
        java.io.File manifest = new java.io.File("src/main/AndroidManifest.xml");
        if (!manifest.exists()) {
            manifest = new java.io.File("app/src/main/AndroidManifest.xml");
        }
        assertTrue(manifest.exists());
        String text = new String(java.nio.file.Files.readAllBytes(manifest.toPath()), "UTF-8");
        assertFalse(text.contains("android.permission.INTERNET"));
        assertFalse(text.contains("android.permission.ACCESS_NETWORK_STATE"));
    }

    /** allowBackup alone does not stop every transfer to a new phone since Android 12. */
    @Test public void nothingIsBackedUpOrTransferred() throws Exception {
        org.w3c.dom.Element application = (org.w3c.dom.Element) xml("AndroidManifest.xml")
                .getElementsByTagName("application").item(0);
        assertEquals("false", application.getAttribute("android:allowBackup"));
        assertEquals("@xml/data_extraction_rules",
                application.getAttribute("android:dataExtractionRules"));
        org.w3c.dom.Element rules = xml("res/xml/data_extraction_rules.xml");
        assertEquals(0, rules.getElementsByTagName("include").getLength());
        for (String mode : new String[] {"cloud-backup", "device-transfer"}) {
            org.w3c.dom.NodeList excluded = ((org.w3c.dom.Element)
                    rules.getElementsByTagName(mode).item(0)).getElementsByTagName("exclude");
            java.util.Set<String> domains = new java.util.TreeSet<>();
            for (int i = 0; i < excluded.getLength(); i++) {
                org.w3c.dom.Element rule = (org.w3c.dom.Element) excluded.item(i);
                assertEquals(".", rule.getAttribute("path"));
                domains.add(rule.getAttribute("domain"));
            }
            assertEquals(mode, "[database, external, file, root, sharedpref]", domains.toString());
        }
    }

    private static org.w3c.dom.Element xml(String path) throws Exception {
        java.io.File file = new java.io.File("src/main/" + path);
        if (!file.exists()) file = new java.io.File("app/src/main/" + path);
        return javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(file).getDocumentElement();
    }

    private static final class FakeUserDict implements dev.kxki.keyapp.userdict.UserDictionaryProvider {
        int adds;
        @Override public java.util.List<dev.kxki.keyapp.userdict.UserDictionaryEntry> entries() {
            return java.util.Collections.emptyList();
        }
        @Override public boolean add(String reading, String word) {
            adds++;
            return true;
        }
    }

    private static final class RecordingStateListener implements dev.kxki.keyapp.ime.ImeListener {
        @Override public void onComposing(long t, String text, int c) {}
        @Override public void onCommit(long t, String text) {}
        @Override public void onDeleteBefore(long t, int l) {}
        @Override public void onDeleteRange(long t, dev.kxki.keyapp.keyboard.DeleteRange r) {}
        @Override public void onFinishComposing(long t) {}
        @Override public void onEditorAction(long t) {}
        @Override public void onEditorCursorMove(long t, int h, int v) {}
        @Override public void onState(long t, dev.kxki.keyapp.ime.ImeState s) {}
    }

    private static final class FakePrivacyTransport implements dev.kxki.keyapp.ime.ImeTransport {
        @Override public boolean open() { return false; }
        @Override public boolean isAvailable() { return false; }
        @Override public boolean clearLearning() { return false; }
        @Override public boolean writeUserDictionary(
                org.mozc.android.inputmethod.japanese.protobuf.ProtoUserDictionaryStorage.UserDictionaryStorage dictionary) {
            return true;
        }
        @Override public String error() { return "unavailable"; }
        @Override public org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands.Command evaluate(
                org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands.Command c) {
            return null;
        }
    }
}
