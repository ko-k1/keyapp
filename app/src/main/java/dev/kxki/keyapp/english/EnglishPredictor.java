package dev.kxki.keyapp.english;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Ranks completions, typo corrections and next words for the English panel.
 *
 * <p>A word's score is the log probability of the word after the previous one
 * or two words, minus the cost of the typos needed to explain what was typed
 * ({@link KeyProximity}), minus a small penalty for letters not typed yet. The
 * lexicon is searched letter by letter, keeping only the most promising
 * readings; likely next words and the user's own words are compared directly.
 *
 * <p>Not thread-safe: it reuses its buffers. Owned by the suggestion thread.
 */
public final class EnglishPredictor {
    /** One proposal, spelled the way it should appear in the editor. */
    public static final class Prediction {
        public final String word;
        final float score;
        /** Everything the word needs was typed; only typos differ. */
        final boolean finished;

        Prediction(String word, float score, boolean finished) {
            this.word = word;
            this.score = score;
            this.finished = finished;
        }
    }

    public static final class Result {
        public static final Result EMPTY = new Result(Collections.emptyList(), true, null);

        /** Best first, without the typed text itself. */
        public final List<Prediction> predictions;
        /** The typed text is a word already. */
        public final boolean known;
        /** What the typed text was almost certainly meant to be, or null. */
        public final String correction;

        Result(List<Prediction> predictions, boolean known, String correction) {
            this.predictions = predictions;
            this.known = known;
            this.correction = correction;
        }
    }

    static final int MAX_TYPED = 24;
    private static final int BEAM = 96;
    private static final int LEVEL_CAPACITY = 1024;
    private static final int MAX_EXPANSIONS = 1500;
    private static final int KEPT_WORDS = 12;

    private static final float COMPLETION = 1.2f;
    private static final float COMPLETION_PER_LETTER = 0.12f;
    /** How much the user's own habits add to a word's probability. */
    private static final float PERSONAL_WEIGHT = 0.25f;
    private static final int PERSONAL_WARMUP = 50;
    /** Log probability that an unknown spelling was meant: names, slang, other languages. */
    private static final float LITERAL = -4.5f;
    private static final float LITERAL_PER_LETTER = -1.8f;
    private static final float CAPITALIZED_LITERAL_BONUS = 2f;
    private static final float CORRECTION_MARGIN = 0.8f;

    /** Partial readings that explain the same number of typed letters. */
    private static final class Level {
        final int[] nodes = new int[LEVEL_CAPACITY];
        final float[] costs = new float[LEVEL_CAPACITY];
        int size;

        void add(int node, float cost) {
            if (size == LEVEL_CAPACITY) return;
            nodes[size] = node;
            costs[size++] = cost;
        }
    }

    /** A trie node waiting to be completed, or a finished word. */
    private static final class Open implements Comparable<Open> {
        final int node;
        final float cost;
        final int depth;
        final boolean word;
        final float bound;

        Open(int node, float cost, int depth, boolean word, float bound) {
            this.node = node;
            this.cost = cost;
            this.depth = depth;
            this.word = word;
            this.bound = bound;
        }

        @Override public int compareTo(Open other) { return Float.compare(other.bound, bound); }
    }

    private final EnglishModel model;
    private final Level[] levels = new Level[MAX_TYPED + 2];
    private final float[] scratch = new float[LEVEL_CAPACITY];
    private final Map<String, Prediction> found = new HashMap<>();
    /** Likely next words for the current context: node to probability. */
    private final Map<Integer, Float> likely = new HashMap<>();
    /** Share of probability left for words the context says nothing about. */
    private float rest;

    public EnglishPredictor(EnglishModel model) {
        this.model = model;
        for (int i = 0; i < levels.length; i++) levels[i] = new Level();
    }

    /**
     * @param typed letters of the current word, or empty to predict the next one
     * @param older word before {@code newer}; see {@code newer}
     * @param newer word before the typed one, "" at a sentence start, or null
     *         when unknown
     * @param capitalize the next letter would be typed in upper case
     */
    public Result predict(String typed, String older, String newer, boolean capitalize,
            PersonalLexicon personal, int limit) {
        if (typed.length() > MAX_TYPED) return Result.EMPTY;
        found.clear();
        loadContext(older, newer);
        String letters = EnglishModel.fold(typed);
        float budget = budget(letters.length());
        searchLexicon(letters, budget);
        for (Map.Entry<Integer, Float> next : likely.entrySet()) {
            int node = next.getKey();
            offer(letters, model.word(node), (float) Math.log(next.getValue()), budget);
        }
        if (personal != null && !personal.isEmpty()) {
            offerPersonal(letters, newer == null ? null : canonical(newer), personal, budget);
        }

        boolean known = typed.isEmpty() || isKnown(typed, personal);
        List<Prediction> ranked = new ArrayList<>(found.values());
        ranked.sort((a, b) -> {
            int byScore = Float.compare(b.score, a.score);
            return byScore != 0 ? byScore : a.word.compareTo(b.word);
        });
        Prediction correction = known ? null : correction(typed, ranked);
        if (correction != null) {
            ranked.remove(correction);
            ranked.add(0, correction);
        }
        return new Result(present(ranked, typed, capitalize, limit), known,
                correction == null ? null : matchCase(correction.word, typed, capitalize));
    }

    public boolean isKnown(String typed, PersonalLexicon personal) {
        // "i" is only a word as "I"; everything else may differ in its first letter.
        if (typed.equals("i")) return false;
        return model.findAnyCase(typed) != EnglishModel.UNKNOWN
                || personal != null && personal.count(typed) >= PersonalLexicon.TRUSTED_USES;
    }

    /** Dictionary spelling of a word from running text ("The" is "the"), or the text itself. */
    String canonical(String word) {
        int node = model.findAnyCase(word);
        return node == EnglishModel.UNKNOWN ? word : model.word(node);
    }

    // ----------------------------------------------------------------- context

    private void loadContext(String older, String newer) {
        likely.clear();
        rest = 1f;
        int last = contextNode(newer);
        if (last == EnglishModel.UNKNOWN) return;
        int first = contextNode(older);
        if (first != EnglishModel.UNKNOWN) addFollowers(model.triples, model.triples.row(first, last));
        addFollowers(model.pairs, model.pairs.row(0, last));
        for (Map.Entry<Integer, Float> next : likely.entrySet()) {
            next.setValue(next.getValue()
                    + rest * (float) Math.exp(model.logProbability(next.getKey())));
        }
    }

    private int contextNode(String word) {
        if (word == null) return EnglishModel.UNKNOWN;
        return word.isEmpty() ? EnglishModel.ROOT : model.findAnyCase(word);
    }

    /** Shares what is left of the probability among the followers in {@code row}. */
    private void addFollowers(EnglishModel.Followers table, int row) {
        if (row < 0) return;
        float used = 0f;
        for (int i = table.start(row); i < table.end(row); i++) {
            likely.merge(table.nodes[i], rest * table.chances[i], Float::sum);
            used += table.chances[i];
        }
        rest *= Math.max(0.05f, 1f - used);
    }

    // ------------------------------------------------------------------ search

    /** Typos worth explaining: none in two letters, one in three or four, then two. */
    private static float budget(int typedLetters) {
        if (typedLetters <= 2) return 2 * KeyProximity.SKIPPED_MARK;
        return typedLetters <= 4 ? 5.6f : 9.6f;
    }

    private static float unfinished(int letters) {
        return letters == 0 ? 0f : COMPLETION + COMPLETION_PER_LETTER * letters;
    }

    private void searchLexicon(String letters, float budget) {
        int count = letters.length();
        for (int i = 0; i <= count; i++) levels[i].size = 0;
        levels[0].add(EnglishModel.ROOT, 0f);
        for (int i = 0; i < count; i++) {
            prune(levels[i]);
            advance(letters, i, budget);
        }
        prune(levels[count]);
        complete(levels[count]);
    }

    /** Explains typed letter {@code i} in every way the budget allows. */
    private void advance(String letters, int i, float budget) {
        Level level = levels[i];
        Level next = levels[i + 1];
        char typed = letters.charAt(i);
        char following = i + 1 < letters.length() ? letters.charAt(i + 1) : 0;
        for (int s = 0; s < level.size; s++) { // skipped letters extend this level
            int node = level.nodes[s];
            float cost = level.costs[s];
            float emphasis = node == EnglishModel.ROOT ? KeyProximity.FIRST_LETTER : 1f;
            char previous = node == EnglishModel.ROOT ? 0 : model.folded(node);
            for (int child = model.firstChild(node); child < model.firstChild(node + 1); child++) {
                if (model.leadsNowhere(child)) continue;
                char meant = model.folded(child);
                if (meant == typed) {
                    next.add(child, cost);
                } else {
                    float slip = cost + emphasis * KeyProximity.substitution(typed, meant);
                    if (slip <= budget) next.add(child, slip);
                    if (meant == following) addSwapped(child, typed, cost, i, budget);
                }
                float skip = cost + emphasis * skipped(meant, previous);
                if (skip <= budget) level.add(child, skip);
            }
            float extra = cost + extra(typed, previous, following == 0);
            if (previous != 0 && extra <= budget) next.add(node, extra);
        }
    }

    private void addSwapped(int node, char typed, float cost, int i, float budget) {
        if (cost + KeyProximity.SWAPPED > budget) return;
        for (int child = model.firstChild(node); child < model.firstChild(node + 1); child++) {
            if (model.folded(child) == typed && !model.leadsNowhere(child)) {
                levels[i + 2].add(child, cost + KeyProximity.SWAPPED);
            }
        }
    }

    private static float skipped(char meant, char previous) {
        if (KeyProximity.isMark(meant)) return KeyProximity.SKIPPED_MARK;
        return meant == previous ? KeyProximity.SKIPPED_DOUBLE : KeyProximity.SKIPPED_LETTER;
    }

    private static float extra(char typed, char previous, boolean last) {
        return (typed == previous || KeyProximity.areNeighbors(typed, previous)
                ? KeyProximity.EXTRA_DOUBLE : KeyProximity.EXTRA_LETTER)
                + (last ? KeyProximity.EXTRA_AT_END : 0f);
    }

    /** Keeps the readings that can still lead to the likeliest words, and all exact ones. */
    private void prune(Level level) {
        if (level.size <= BEAM) return;
        for (int i = 0; i < level.size; i++) {
            scratch[i] = model.bestBelow(level.nodes[i]) - level.costs[i];
        }
        float[] sorted = Arrays.copyOf(scratch, level.size);
        Arrays.sort(sorted);
        float threshold = sorted[level.size - BEAM];
        int kept = 0;
        for (int i = 0; i < level.size; i++) {
            if (scratch[i] < threshold && level.costs[i] > 0f) continue;
            level.nodes[kept] = level.nodes[i];
            level.costs[kept++] = level.costs[i];
        }
        level.size = kept;
    }

    /** Best-first completion: the first words to come out are the best ones. */
    private void complete(Level level) {
        float base = (float) Math.log(rest);
        PriorityQueue<Open> queue = new PriorityQueue<>();
        for (int i = 0; i < level.size; i++) {
            int node = level.nodes[i];
            float cost = level.costs[i];
            queue.add(new Open(node, cost, 0, false, base + model.bestBelow(node) - cost));
        }
        int words = 0;
        for (int step = 0; step < MAX_EXPANSIONS && words < KEPT_WORDS; step++) {
            Open open = queue.poll();
            if (open == null) return;
            if (open.word) {
                if (keep(model.word(open.node), open.bound, open.depth == 0)) words++;
                continue;
            }
            int node = open.node;
            if (node != EnglishModel.ROOT && model.isWord(node) && !model.isBlocked(node)) {
                queue.add(new Open(node, open.cost, open.depth, true,
                        base + model.logProbability(node) - open.cost - unfinished(open.depth)));
            }
            for (int child = model.firstChild(node); child < model.firstChild(node + 1); child++) {
                if (model.leadsNowhere(child)) continue;
                queue.add(new Open(child, open.cost, open.depth + 1, false,
                        base + model.bestBelow(child) - open.cost - unfinished(open.depth + 1)));
            }
        }
    }

    /** Remembers the best score of a word; returns whether it is new. */
    private boolean keep(String word, float score, boolean finished) {
        Prediction before = found.get(word);
        if (before != null && before.score >= score) return false;
        found.put(word, new Prediction(word, score, finished));
        return before == null;
    }

    // ------------------------------------------------------- single-word checks

    private void offerPersonal(String letters, String newer, PersonalLexicon personal, float budget) {
        Map<String, Integer> followers = personal.followersOf(newer);
        float all = personal.total() + PERSONAL_WARMUP;
        float contextUses = newer == null ? 1f : personal.count(newer) + 2f;
        for (Map.Entry<String, Integer> own : personal.words().entrySet()) {
            String word = own.getKey();
            if (letters.isEmpty() && !followers.containsKey(word)) continue;
            int node = model.findAnyCase(word);
            boolean trusted = node != EnglishModel.UNKNOWN ? !model.isBlocked(node)
                    : own.getValue() >= PersonalLexicon.TRUSTED_USES;
            if (!trusted) continue;
            float chance = PERSONAL_WEIGHT * (0.4f * own.getValue() / all
                    + 0.6f * followers.getOrDefault(word, 0) / contextUses);
            if (node != EnglishModel.UNKNOWN) {
                word = model.word(node);
                chance += likely.getOrDefault(node,
                        rest * (float) Math.exp(model.logProbability(node)));
            }
            offer(letters, word, (float) Math.log(chance), budget);
        }
    }

    /** Scores one known word against the typed letters. */
    private void offer(String letters, String word, float logChance, float budget) {
        if (letters.isEmpty()) {
            keep(word, logChance, false);
            return;
        }
        String meant = EnglishModel.fold(word);
        float[] costs = alignment(letters, meant);
        float best = Float.MAX_VALUE;
        int typedUpTo = 0;
        for (int used = 0; used < costs.length; used++) {
            if (costs[used] > budget) continue;
            float total = costs[used] + unfinished(meant.length() - used);
            if (total < best) {
                best = total;
                typedUpTo = used;
            }
        }
        if (best < Float.MAX_VALUE) {
            keep(word, logChance - best, typedUpTo == meant.length());
        }
    }

    /** Cost of reading all of {@code typed} as the first n letters of {@code meant}, per n. */
    static float[] alignment(String typed, String meant) {
        int width = Math.min(meant.length(), typed.length() + 3) + 1;
        float[] older = new float[width];
        float[] previous = new float[width];
        float[] current = new float[width];
        for (int n = 1; n < width; n++) {
            previous[n] = previous[n - 1] + (n == 1 ? KeyProximity.FIRST_LETTER : 1f)
                    * skipped(meant.charAt(n - 1), n == 1 ? 0 : meant.charAt(n - 2));
        }
        for (int i = 1; i <= typed.length(); i++) {
            char letter = typed.charAt(i - 1);
            current[0] = Float.MAX_VALUE / 4;
            for (int n = 1; n < width; n++) {
                char wanted = meant.charAt(n - 1);
                float emphasis = n == 1 ? KeyProximity.FIRST_LETTER : 1f;
                float cost = previous[n - 1] + (letter == wanted ? 0f
                        : emphasis * KeyProximity.substitution(letter, wanted));
                cost = Math.min(cost, previous[n]
                        + extra(letter, wanted, i == typed.length()));
                cost = Math.min(cost, current[n - 1] + emphasis
                        * skipped(wanted, n == 1 ? 0 : meant.charAt(n - 2)));
                if (i > 1 && n > 1 && letter != wanted && typed.charAt(i - 2) == wanted
                        && letter == meant.charAt(n - 2)) {
                    cost = Math.min(cost, older[n - 2] + KeyProximity.SWAPPED);
                }
                current[n] = cost;
            }
            float[] recycled = older;
            older = previous;
            previous = current;
            current = recycled;
        }
        return previous;
    }

    // ------------------------------------------------------------ presentation

    /** The one finished word that explains the typed text clearly better than a typo-free reading. */
    private static Prediction correction(String typed, List<Prediction> ranked) {
        if (typed.length() < 2 && !typed.equals("i")) return null;
        for (int i = 0; i < typed.length(); i++) {
            char c = typed.charAt(i);
            if (!Character.isLetter(c) && !KeyProximity.isMark(c)) return null;
            if (i > 0 && Character.isUpperCase(c)) return null; // deliberate: "iOS", "NASA"
        }
        float literal = LITERAL + LITERAL_PER_LETTER * typed.length()
                + (Character.isUpperCase(typed.charAt(0)) ? CAPITALIZED_LITERAL_BONUS : 0f);
        Prediction best = null;
        for (Prediction candidate : ranked) {
            if (!candidate.finished) continue;
            if (best == null) {
                if (candidate.score < literal) return null;
                best = candidate;
            } else {
                return best.score - candidate.score >= CORRECTION_MARGIN ? best : null;
            }
        }
        return best;
    }

    private static List<Prediction> present(List<Prediction> ranked, String typed,
            boolean capitalize, int limit) {
        List<Prediction> shown = new ArrayList<>(limit);
        for (Prediction candidate : ranked) {
            String word = matchCase(candidate.word, typed, capitalize);
            if (word.equals(typed) || contains(shown, word)) continue;
            shown.add(new Prediction(word, candidate.score, candidate.finished));
            if (shown.size() == limit) break;
        }
        return shown;
    }

    private static boolean contains(List<Prediction> shown, String word) {
        for (Prediction other : shown) if (other.word.equals(word)) return true;
        return false;
    }

    /** Follows the user's capitals: "Hel" gives "Hello", "HEL" gives "HELLO". */
    static String matchCase(String word, String typed, boolean capitalize) {
        if (isAllCaps(typed)) return word.toUpperCase(Locale.ROOT);
        boolean capital = typed.isEmpty() ? capitalize : Character.isUpperCase(typed.charAt(0));
        if (!capital || !word.equals(word.toLowerCase(Locale.ROOT))) return word;
        return Character.toUpperCase(word.charAt(0)) + word.substring(1);
    }

    /** One capital says nothing yet: "I'" is on its way to "I'm". */
    private static boolean isAllCaps(String typed) {
        int capitals = 0;
        for (int i = 0; i < typed.length(); i++) {
            char c = typed.charAt(i);
            if (Character.isLowerCase(c)) return false;
            if (Character.isUpperCase(c)) capitals++;
        }
        return capitals > 1;
    }
}
