package dev.kxki.keyapp.ime;

import org.mozc.android.inputmethod.japanese.protobuf.ProtoCandidateWindow;
import org.mozc.android.inputmethod.japanese.protobuf.ProtoCommands;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pure readers that turn Mozc candidate payloads into UI models. */
public final class CandidateReader {
    private CandidateReader() {}

    /**
     * The list that Mozc's ids and focus refer to, in private mode too: the
     * whole request is incognito then, so nothing learned is in it.
     * {@code incognito_candidate_words} is no substitute. It has ids of its own
     * and keeps the suggestions for the last kana while space converts, so the
     * highlight and the committed word would be others than the ones shown.
     */
    public static List<ImeCandidate> read(ProtoCommands.Output output) {
        if (!output.hasAllCandidateWords()) return Collections.emptyList();
        ProtoCandidateWindow.CandidateList list = output.getAllCandidateWords();
        List<ImeCandidate> result = new ArrayList<>(list.getCandidatesCount());
        for (int i = 0; i < list.getCandidatesCount(); i++) {
            ProtoCandidateWindow.CandidateWord word = list.getCandidates(i);
            String label = word.hasAnnotation() ? word.getAnnotation().getDescription() : "";
            result.add(new ImeCandidate(word.getId(), word.getValue(), label,
                    list.hasFocusedIndex() && list.getFocusedIndex() == i));
        }
        return result;
    }

    public static List<ImeCandidate> updateFocus(
            List<ImeCandidate> source, ProtoCandidateWindow.CandidateWindow window) {
        Integer focusedId = null;
        if (window.hasFocusedIndex()) {
            for (ProtoCandidateWindow.CandidateWindow.Candidate candidate : window.getCandidateList()) {
                if (candidate.getIndex() == window.getFocusedIndex() && candidate.hasId()) {
                    focusedId = candidate.getId();
                    break;
                }
            }
            if (focusedId == null && window.getFocusedIndex() < window.getCandidateCount()) {
                ProtoCandidateWindow.CandidateWindow.Candidate focused =
                        window.getCandidate(window.getFocusedIndex());
                if (focused.hasId()) focusedId = focused.getId();
            }
        }
        List<ImeCandidate> result = new ArrayList<>(source.size());
        for (ImeCandidate candidate : source) {
            result.add(new ImeCandidate(candidate.id, candidate.value, candidate.label,
                    focusedId != null && candidate.id == focusedId));
        }
        return result;
    }
}
