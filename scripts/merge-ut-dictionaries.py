#!/usr/bin/env python3
"""Selects words of the Mozc UT dictionaries to add to Mozc's own.

Usage: merge-ut-dictionaries.py MOZC_DICTIONARY_DIR WIKIPEDIA_TITLES.gz UT.txt.bz2... > words.txt

The costs follow merge_dictionaries.py of
https://github.com/utuhiro78/merge-ut-dictionaries (UTUMI Hirosi, Apache
License 2.0): the more titles of the Japanese Wikipedia start with a word, the
cheaper it is. Unlike there, a word is only taken if

- its reading has at least four characters. Short readings have many
  homophones already, and rare words push the common ones out of the way;
- it is a title itself, which leaves out most of what nobody types.

With all words the data is 46 MB instead of 27 MB, names convert no better and
everyday words slightly worse; see KAI-15 in KEYAPP_ROADMAP.md.
"""
import bisect
import bz2
import gzip
import pathlib
import sys
from unicodedata import normalize

MIN_READING = 4
MIN_SURFACE, MAX_SURFACE = 2, 25
MAX_TITLES = 30


def surface(text):
    return normalize("NFKC", text).replace("~", "〜")


def fits(text):
    return MIN_SURFACE <= len(text) <= MAX_SURFACE


def common_noun_id(directory):
    for line in (directory / "id.def").read_text("utf-8").splitlines():
        if " 名詞,一般," in line:
            return line.split(" ")[0]
    raise SystemExit("No common noun in id.def")


def known_words(directory):
    files = sorted(directory.glob("dictionary0*.txt"))
    if not files:
        raise SystemExit(f"No dictionaries in {directory}")
    known = set()
    for file in files:
        with open(file, encoding="utf-8") as lines:
            for line in lines:
                fields = line.rstrip("\n").split("\t")
                known.add((fields[0], surface(fields[4])))
    return known


def read_titles(path):
    titles = set()
    with gzip.open(path, "rt", encoding="utf-8") as lines:
        for line in lines:
            # "BEST (三浦大知のアルバム)" counts for 三浦大知.
            title = line.rstrip("\n").replace("_", " ").split(" (")[-1]
            if fits(title):
                titles.add(surface(title))
    return sorted(titles)


def count_titles(titles, word):
    """How many titles start with the word; 0 unless it is a title itself."""
    first = bisect.bisect_left(titles, word)
    if first == len(titles) or titles[first] != word:
        return 0
    return min(bisect.bisect_left(titles, word + "\U0010ffff") - first, MAX_TITLES)


def main():
    if len(sys.argv) < 4:
        raise SystemExit(__doc__)
    directory = pathlib.Path(sys.argv[1])
    known = known_words(directory)
    titles = read_titles(sys.argv[2])
    words = {}
    for path in sys.argv[3:]:
        with bz2.open(path, "rt", encoding="utf-8") as lines:
            for line in lines:
                reading, _, _, cost, word = line.rstrip("\n").split("\t")
                if len(reading) < MIN_READING or not fits(word):
                    continue
                key = (reading, surface(word))
                if key not in known:
                    words[key] = min(int(cost), words.get(key, sys.maxsize))

    noun = common_noun_id(directory)
    for (reading, word), cost in sorted(words.items()):
        count = count_titles(titles, word)
        if count == 0:
            continue
        if word.isascii():
            cost = 9000 + cost // 20
        elif count == 1:
            cost = 8000 + cost // 20
        else:
            cost = 8000 - count * 10
        sys.stdout.buffer.write(
            f"{reading}\t{noun}\t{noun}\t{cost}\t{word}\n".encode("utf-8"))


if __name__ == "__main__":
    main()
