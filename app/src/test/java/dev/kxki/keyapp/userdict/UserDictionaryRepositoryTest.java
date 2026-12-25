package dev.kxki.keyapp.userdict;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.content.SharedPreferences;

import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import dev.kxki.keyapp.FakePreferences;
import dev.kxki.keyapp.userdict.UserDictionaryRepository.Registration;

public final class UserDictionaryRepositoryTest {
    @Test public void validationRejectsBadInput() {
        assertNull(UserDictionaryRepository.validate("きょうと", "京都"));
        assertNotNull(UserDictionaryRepository.validate("", "京都"));
        assertNotNull(UserDictionaryRepository.validate("きょうと", ""));
        assertNotNull(UserDictionaryRepository.validate("kyouto", "京都"));
        assertNotNull(UserDictionaryRepository.validate("きょう と", "京都"));
        assertNotNull(UserDictionaryRepository.validate("きょうと", "京\t都"));
    }

    @Test public void decodeRoundTrip() {
        UserDictionaryEntry entry = new UserDictionaryEntry("きょうと", "京都");
        assertEquals(entry, UserDictionaryRepository.decode(UserDictionaryRepository.encode(entry)));
        assertNull(UserDictionaryRepository.decode("no-tab-here"));
        assertNull(UserDictionaryRepository.decode("kyouto\t京都"));
    }

    @Test public void katakanaReadingsMatchHiraganaComposition() {
        assertEquals("きょうと", UserDictionaryRepository.normalizeReading("キョウト"));
        assertEquals("らーめん", UserDictionaryRepository.normalizeReading("ラーメン"));
        assertEquals("ゔぁ", UserDictionaryRepository.normalizeReading("ヴァ"));
        assertEquals("ヷ", UserDictionaryRepository.normalizeReading("ヷ"));
        assertEquals(new UserDictionaryEntry("きょうと", "京都"),
                UserDictionaryRepository.decode("キョウト\t京都"));
    }

    /** Older versions stored both spellings of a reading, which are one entry now. */
    @Test public void theLimitCountsWhatTheUserSees() {
        SharedPreferences preferences = new FakePreferences().proxy;
        Set<String> stored = new HashSet<>(Collections.singletonList("キョウト\t京都"));
        for (int i = 1; i < UserDictionaryRepository.MAX_ENTRIES; i++) stored.add("きょうと\t" + i);
        stored.add("きょうと\t京都");
        stored.remove("きょうと\t1");
        preferences.edit().putStringSet(UserDictionaryRepository.KEY_ENTRIES, stored).apply();
        assertEquals(UserDictionaryRepository.MAX_ENTRIES, stored.size());
        assertEquals(UserDictionaryRepository.MAX_ENTRIES - 1,
                UserDictionaryRepository.loadAll(preferences).size());
        assertEquals(Registration.ADDED,
                UserDictionaryRepository.add(preferences, "なら", "奈良"));
        assertEquals(Registration.FULL,
                UserDictionaryRepository.add(preferences, "おおさか", "大阪"));
    }

    @Test public void aRefusedWordHasAReason() {
        SharedPreferences preferences = new FakePreferences().proxy;
        assertEquals(Registration.INVALID, UserDictionaryRepository.add(preferences, "nara", "奈良"));
        assertEquals(Registration.ADDED, UserDictionaryRepository.add(preferences, "なら", "奈良"));
        assertEquals("the same reading in katakana",
                Registration.EXISTS, UserDictionaryRepository.add(preferences, "ナラ", "奈良"));
        assertEquals(1, UserDictionaryRepository.loadAll(preferences).size());
    }
}
