package dev.kxki.keyapp.rerank;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCandidateWindow.CandidateWord;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class PhraseTest {
    private static List<CandidateWord> words(String... values) {
        List<CandidateWord> result = new ArrayList<>();
        for (String value : values) result.add(CandidateWord.newBuilder().setValue(value).build());
        return result;
    }

    private static List<String> options(Phrase phrase) {
        List<String> result = new ArrayList<>();
        for (int i = 0; i < phrase.size(); i++) result.add(phrase.option(i));
        return result;
    }

    @Test public void mozcsChoiceLeadsAndIsNotRepeated() {
        Phrase phrase = Phrase.of("はしを", "箸を", words("橋を", "箸を", "端を"));
        assertEquals(Arrays.asList("箸を", "橋を", "端を"), options(phrase));
    }

    @Test public void picturesSignsAndHalfWidthKanaAreNotUpToTheModel() {
        assertEquals(Arrays.asList("学校"),
                options(Phrase.of("がっこう", "学校", words("🏫", "ｶﾞｯｺｳ", "学校!"))));
        assertEquals(Arrays.asList("「酒類"),
                options(Phrase.of("「しゅるい", "「酒類", words("(酒類", "『酒類"))));
        assertEquals(Arrays.asList("5万円", "5萬円"),
                options(Phrase.of("5まんえん", "5万円", words("５万円", "五万円", "5萬円"))));
        assertEquals(Arrays.asList("iPhoneを", "アイフォーンを", "ｉＰｈｏｎｅを"),
                options(Phrase.of("あいふぉーんを", "iPhoneを", words("アイフォーンを", "ｉＰｈｏｎｅを"))));
    }

    @Test public void wordsForAnotherReadingAreLeftOut() {
        CandidateWord other = CandidateWord.newBuilder().setValue("月下").setKey("げっか").build();
        CandidateWord stem = CandidateWord.newBuilder().setValue("降って").setKey("ふっ").build();
        assertEquals(Arrays.asList("結果"), options(Phrase.of("けっか", "結果", Arrays.asList(other))));
        assertEquals(Arrays.asList("振って", "降って"),
                options(Phrase.of("ふって", "振って", Arrays.asList(stem))));
    }

    /** The key Mozc gives covers the stem only, or is missing. */
    @Test public void kanaStayAsTyped() {
        assertEquals(Arrays.asList("ではないですか"),
                options(Phrase.of("ではないですか", "ではないですか", words("ではないですが"))));
        assertEquals(Arrays.asList("あれは", "荒れは"),
                options(Phrase.of("あれは", "あれは", words("あれば", "荒れば", "荒れは"))));
        assertEquals(Arrays.asList("降って", "振って"),
                options(Phrase.of("ふって", "降って", words("降っで", "ブって", "振って", "ぶって"))));
        assertEquals(Arrays.asList("お店を", "オミセヲ", "御店を"),
                options(Phrase.of("おみせを", "お店を", words("オミセヲ", "御店を", "を店お"))));
        assertEquals(Arrays.asList("関が原", "関ヶ原", "関ケ原"),
                options(Phrase.of("せきがはら", "関が原", words("関ヶ原", "関ケ原"))));
        assertEquals(Arrays.asList("三か月", "三ヶ月"),
                options(Phrase.of("さんかげつ", "三か月", words("三ヶ月"))));
        assertEquals("Mozc may complete what is typed without dakuten", Arrays.asList("学校", "格好"),
                options(Phrase.of("かつこう", "学校", words("格好"))));
    }

    @Test public void plainKanaNeedsABetterReason() {
        Phrase phrase = Phrase.of("わたる", "渡る", words("わたる", "ワタル", "渉る"));
        assertEquals(Arrays.asList("渡る", "わたる", "ワタル", "渉る"), options(phrase));
        assertEquals(0, phrase.cost(0));
        assertEquals(2000, phrase.cost(1));
        assertEquals(3000, phrase.cost(2));
        assertEquals(0, phrase.cost(3));
    }

    @Test public void aWordOfTheUserGivesWayOnlyToAnotherOfTheirs() {
        Phrase phrase = Phrase.of("はしを", "箸を", words("橋を", "はしを", "端を"));
        assertEquals(Arrays.asList("箸を"), options(phrase.checked(users("箸を"))));
        Phrase both = phrase.checked(users("端を", "はしを", "箸を"));
        assertEquals(Arrays.asList("箸を", "はしを", "端を"), options(both));
        assertEquals("costs move along", 2000, both.cost(1));
        assertEquals("Mozc's choice is not the user's", 4, phrase.checked(users("橋を")).size());
        assertTrue(phrase.checked(users()).isChecked);
    }

    private static Set<String> users(String... words) { return new HashSet<>(Arrays.asList(words)); }

    @Test public void whatTheNativeSideCannotHoldIsNotAsked() {
        String longest = String.join("", Collections.nCopies(Phrase.MAX_LENGTH, "あ"));
        assertEquals(1, Phrase.of("あ", longest, words(longest + "い")).size());
        assertNull(Phrase.of("あ", longest + "い", words("い")));
        assertNull(Phrase.of("あ", "", words("い")));
        String[] many = new String[30];
        for (int i = 0; i < many.length; i++) many[i] = String.valueOf((char) ('一' + i));
        assertEquals(Phrase.MAX_OPTIONS, Phrase.of("い", "胃", words(many)).size());
    }

    @Test public void requestHasTheLayoutOfTheNativeSide() {
        List<Phrase> phrases = Arrays.asList(
                Phrase.of("はしを", "箸を", words("橋を")),
                Phrase.of("わたる", "渡る", words("わたる")));
        assertArrayEquals(new int[] {
                1, '川',
                2,
                2, 0, 2, '箸', 'を', 0, 2, '橋', 'を',
                2, 0, 2, '渡', 'る', 2000, 3, 'わ', 'た', 'る'},
                MitsumeRanker.request("川", phrases));
        String before = String.join("", Collections.nCopies(60, "𠮷"));
        int[] request = MitsumeRanker.request(before, phrases);
        assertEquals("the last 40 characters, whole ones", 40, request[0]);
        assertEquals("𠮷".codePointAt(0), request[1]);
        assertEquals(2, request[41]);
    }
}
