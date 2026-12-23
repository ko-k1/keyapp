#!/usr/bin/env python3
"""Builds the offline English suggestion model bundled with the app.

The app never downloads anything; this script runs on a developer machine and
its output is committed. Inputs (fetch them by hand):

  en_US_wordlist.combined.gz  AOSP LatinIME, Apache License 2.0
    https://android.googlesource.com/platform/packages/inputmethods/LatinIME/
  eng_sentences.tsv.bz2       Tatoeba English sentences, CC BY 2.0 FR
    https://downloads.tatoeba.org/exports/per_language/eng/

Usage:
  python3 -I scripts/build-english-model.py WORDLIST SENTENCES \\
      app/src/main/assets/english/en_US.model

Only counts leave the corpus: no sentence is stored. Personal names are
treated as sentence breaks, because the corpus reuses a handful of them
("Tom", "Mary") so often that they would otherwise lead every prediction.

File layout (big endian), read by EnglishModel.java:
  magic "KAEN", u16 version, f32 step, u16 alphabet size, u32 node count,
  u32 bigram contexts, u32 bigram entries, u32 trigram contexts,
  u32 trigram entries
  alphabet   u16 per symbol (index 0 is the root placeholder)
  nodes      three u8 planes: symbol, probability (0 = not a word),
             child count (bit 7 = never suggest). Breadth-first, so the first
             child of a node follows from the running sum of child counts.
  bigrams    u32 plane of context nodes, u8 plane of entry counts, u32 plane
             of entry nodes, u8 plane of entry probabilities
  trigrams   the same with two context planes (older word, newer word)
A stored probability p means exp((p - 255) * step). Node 0 as a context is the
sentence start. Contexts are sorted, so lookups are binary searches.
"""

import bz2
import collections
import gzip
import math
import multiprocessing
import os
import re
import struct
import sys

STEP = 0.07
VERSION = 1
TOKEN = re.compile(r"[A-Za-z]+(?:'[A-Za-z]+)*|[.!?;:,()\"]")
ALWAYS_CAPITAL = {"I", "I'm", "I'll", "I'd", "I've"}
CAPITAL_TARGETS = ALWAYS_CAPITAL | set(
    "Monday Tuesday Wednesday Thursday Friday Saturday Sunday January February "
    "March April June July August September October November December "
    "English Japanese Japan Christmas Internet TV OK".split())
# Both sources under-represent chat. These words are at least this likely.
CHAT_WORDS = {
    0.0008: "hello hi hey yes yeah ok okay thanks please sorry",
    0.0002: "haha lol cool awesome great nice sure maybe wow yep nope bye tonight "
            "tomorrow today weekend soon later busy photo video call dinner lunch",
}
AOSP_WEIGHT = 0.4        # the rest comes from the corpus, which is closer to chat
MIN_WORD_F = 30          # rarer AOSP words need corpus support to be bundled
MIN_CORPUS_COUNT = 3
BIGRAM_CONTEXT_MIN, BIGRAM_MIN, BIGRAM_TOP = 12, 3, 24
TRIGRAM_CONTEXT_MIN, TRIGRAM_MIN, TRIGRAM_TOP = 20, 4, 6
DISCOUNT = 0.75
SHIFT = 18               # word ids fit in 18 bits
MASK = (1 << SHIFT) - 1
START = 0                # context id of the sentence start

_ids = {}
_lower_wins = set()
_pairs = None


def read_wordlist(path):
    """word -> (f, offensive), without entries that only exist as typo shortcuts."""
    words = {}
    with gzip.open(path, "rt", encoding="utf-8") as source:
        for line in source:
            if not line.startswith(" word="):
                continue
            fields = dict(part.split("=", 1) for part in line.strip().split(",") if "=" in part)
            word = fields["word"]
            if fields.get("not_a_word") == "true" or any(ch.isdigit() for ch in word):
                continue
            words[word] = (int(fields["f"]), fields.get("possibly_offensive") == "true"
                           or "offensive" in fields.get("flags", ""))
    return words


def init_worker(ids, lower_wins, pairs):
    global _ids, _lower_wins, _pairs
    _ids, _lower_wins, _pairs = ids, lower_wins, pairs


def tokenize(text):
    """Word ids, START at sentence starts, None at breaks and unknown words."""
    out = [START]
    fresh = True
    for token in TOKEN.findall(text):
        if not token[0].isalpha():
            fresh = token in ".!?"
            out.append(START if fresh else None)
            continue
        lower = token.lower()
        if token in ALWAYS_CAPITAL:
            word = token
        elif fresh and lower in _lower_wins:
            word = lower
        elif token[0].isupper() and token not in CAPITAL_TARGETS:
            word = None  # a name
        else:
            word = token if token in _ids else lower
        fresh = False
        out.append(_ids.get(word) if word else None)
    return out


def count_short(lines):
    unigrams, bigrams = collections.Counter(), collections.Counter()
    for line in lines:
        ids = tokenize(line)
        unigrams.update(i for i in ids if i)
        bigrams.update((a << SHIFT) | b for a, b in zip(ids, ids[1:]) if a is not None and b)
    return unigrams, bigrams


def count_long(lines):
    trigrams = collections.Counter()
    for line in lines:
        ids = tokenize(line)
        for a, b, c in zip(ids, ids[1:], ids[2:]):
            if a is not None and b and c:
                pair = (a << SHIFT) | b
                if pair in _pairs:
                    trigrams[(pair << SHIFT) | c] += 1
    return trigrams


def read_corpus(path, lower_wins, size=50000):
    """Chunks of sentences; ones that differ only in a name count once."""
    seen, chunks, chunk = set(), [], []
    name = re.compile(r"\b[A-Z][a-z]+(?:'s)?\b")
    with bz2.open(path, "rt", encoding="utf-8") as source:
        for line in source:
            text = line.rstrip("\n").split("\t")[-1].replace("\u2019", "'")
            head, _, tail = text.partition(" ")
            if head.lower() not in lower_wins and head not in CAPITAL_TARGETS:
                head = "_"
            key = hash(head + " " + name.sub("_", tail))
            if key in seen:
                continue
            seen.add(key)
            chunk.append(text)
            if len(chunk) == size:
                chunks.append(chunk)
                chunk = []
    return chunks + [chunk]


def quantize(probability):
    return max(1, min(255, round(255 + math.log(probability) / STEP)))


def grouped(counts, context_minimum, minimum, top):
    """context -> [(word id, discounted probability)], most likely first."""
    totals, entries = collections.Counter(), collections.defaultdict(list)
    for key, count in counts.items():
        totals[key >> SHIFT] += count
        if count >= minimum:
            entries[key >> SHIFT].append((-count, key & MASK))
    return {context: [(word, (-count - DISCOUNT) / totals[context])
                      for count, word in sorted(found)[:top]]
            for context, found in entries.items() if totals[context] >= context_minimum}


def build_trie(words):
    """Breadth-first nodes: symbols, child counts and word -> node index."""
    children, terminal = [{}], [None]
    for word in words:
        node = 0
        for ch in word:
            following = children[node].get(ch)
            if following is None:
                following = children[node][ch] = len(children)
                children.append({})
                terminal.append(None)
            node = following
        terminal[node] = word
    order, symbols, node_of = [0], [""], {}
    for index, node in enumerate(order):  # grows while it is walked
        if terminal[node] is not None:
            node_of[terminal[node]] = index
        for ch in sorted(children[node]):
            order.append(children[node][ch])
            symbols.append(ch)
    return symbols, [len(children[node]) for node in order], node_of


def main(wordlist_path, corpus_path, output_path):
    listed = read_wordlist(wordlist_path)
    all_words = [None] + sorted(listed)
    ids = {word: index for index, word in enumerate(all_words) if word}
    if len(all_words) > MASK:
        raise SystemExit("word list does not fit the id space")
    lower_wins = {w for w in listed if w.islower()
                  and listed[w][0] >= listed.get(w.capitalize(), (-1,))[0]}

    chunks = read_corpus(corpus_path, lower_wins)
    workers = max(1, min(4, (os.cpu_count() or 2) - 2))
    unigrams, bigrams, trigrams = (collections.Counter() for _ in range(3))
    with multiprocessing.Pool(workers, init_worker, (ids, lower_wins, None)) as pool:
        for one, two in pool.imap_unordered(count_short, chunks):
            unigrams.update(one)
            bigrams.update(two)

    corpus_total = sum(unigrams.values())
    for word in " ".join(CHAT_WORDS.values()).split():
        listed.setdefault(word, (MIN_WORD_F, False))
        ids.setdefault(word, START)
    kept = [w for w, (f, _) in listed.items()
            if f >= MIN_WORD_F or unigrams[ids[w]] >= MIN_CORPUS_COUNT]
    aosp_total = sum(1.15 ** (listed[w][0] - 255) for w in kept)
    probability = {w: AOSP_WEIGHT * 1.15 ** (listed[w][0] - 255) / aosp_total
                   + (1 - AOSP_WEIGHT) * unigrams[ids[w]] / corpus_total for w in kept}
    for least, words in CHAT_WORDS.items():
        for word in words.split():
            probability[word] = max(least, probability.get(word, 0))
    # Offensive words stay in the lexicon (they are not typos) but are never predicted.
    targets = {ids[w] for w in kept if not listed[w][1]}
    bigrams = {k: n for k, n in bigrams.items() if (k & MASK) in targets}
    two = grouped(bigrams, BIGRAM_CONTEXT_MIN, BIGRAM_MIN, BIGRAM_TOP)

    pairs = {k for k, n in bigrams.items() if n >= TRIGRAM_CONTEXT_MIN}
    with multiprocessing.Pool(workers, init_worker, (ids, lower_wins, pairs)) as pool:
        for found in pool.imap_unordered(count_long, chunks):
            trigrams.update(found)
    trigrams = {k: n for k, n in trigrams.items() if (k & MASK) in targets}
    three = grouped(trigrams, TRIGRAM_CONTEXT_MIN, TRIGRAM_MIN, TRIGRAM_TOP)

    symbols, child_counts, node_of = build_trie(sorted(kept))
    alphabet = [""] + sorted(set(symbols) - {""})
    symbol_index = {ch: i for i, ch in enumerate(alphabet)}
    prob_plane, count_plane = bytearray(len(symbols)), bytearray(child_counts)
    for word, node in node_of.items():
        prob_plane[node] = quantize(probability[word])
        if listed[word][1]:
            count_plane[node] |= 0x80

    def node_id(word_id):
        return 0 if word_id == START else node_of.get(all_words[word_id], -1)

    def rows(source, arity):
        table = []
        for context, entries in source.items():
            key = (node_id(context >> SHIFT), node_id(context & MASK)) if arity == 2 \
                else (node_id(context),)
            if min(key) >= 0:
                table.append((key, [(node_id(w), quantize(p)) for w, p in entries]))
        return sorted(table)

    tables = ((rows(two, 1), 1), (rows(three, 2), 2))
    out = bytearray(b"KAEN")
    out += struct.pack(">HfHI", VERSION, STEP, len(alphabet), len(symbols))
    for table, _ in tables:
        out += struct.pack(">II", len(table), sum(len(entries) for _, entries in table))
    out += b"".join(struct.pack(">H", ord(ch) if ch else 0) for ch in alphabet)
    out += bytes(symbol_index[ch] for ch in symbols) + prob_plane + count_plane
    for table, arity in tables:
        for position in range(arity):
            out += b"".join(struct.pack(">I", key[position]) for key, _ in table)
        out += bytes(len(entries) for _, entries in table)
        out += b"".join(struct.pack(">I", node) for _, entries in table for node, _ in entries)
        out += bytes(p for _, entries in table for _, p in entries)
    os.makedirs(os.path.dirname(output_path) or ".", exist_ok=True)
    with open(output_path, "wb") as target:
        target.write(out)

    print(f"{sum(map(len, chunks))} sentences, {len(kept)} words, {len(symbols)} nodes, "
          f"{len(tables[0][0])} bigram and {len(tables[1][0])} trigram contexts, "
          f"{len(out)} bytes ({len(gzip.compress(bytes(out), 6))} compressed)")
    print("top words:", " ".join(sorted(probability, key=probability.get, reverse=True)[:12]))
    for context in ("", "how", "thank", "see", "don't", "I'm"):
        entries = two.get(ids[context] if context else START, [])
        print(f"  after {context or 'sentence start'!r}:",
              " ".join(all_words[w] for w, _ in entries[:8]))


if __name__ == "__main__":
    if len(sys.argv) != 4:
        raise SystemExit(__doc__)
    main(*sys.argv[1:])
