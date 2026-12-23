#!/usr/bin/env bash
# Builds mozc.data from a Mozc checkout, the dictionary of a newer Mozc and the
# pinned UT dictionaries.
#
# Usage: build-mozc-data.sh MOZC_CHECKOUT OUTPUT [download-dir]
#
# Unlike libmozc.so this also builds on arm64, e.g. in Termux proot:
#   PATH=/usr/bin:/bin BAZEL=/path/to/bazel-linux-arm64 \
#     BAZEL_FLAGS=--spawn_strategy=local scripts/build-mozc-data.sh ...
# (the short PATH keeps Bazel from picking up Termux's linker). Without its
# sandbox Bazel trips over files of another Mozc revision: run "bazel clean"
# after switching.
set -euo pipefail

if (( $# < 2 || $# > 3 )); then
  echo "Usage: $0 MOZC_CHECKOUT OUTPUT [download-dir]" >&2
  exit 2
fi
scripts=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
mozc=$(cd "$1" && pwd)
output=$(realpath -m "$2")
work=$(mktemp -d)
downloads=$(realpath -m "${3:-$work/downloads}")
mkdir -p "$downloads"
read -r -a flags <<< "${BAZEL_FLAGS:-}"

# The words, their costs and the phrase boundaries come from here. The rest has
# to match libmozc.so: Mozc after e5f1494 (2026-10-28) has no suffix.txt, which
# holds the particles offered after a word.
dictionary_revision=12158a2d9f822f9ce259e8bd95925b6d886654f0
dictionary_paths=(
  "src/data/dictionary_oss/dictionary0*.txt"
  src/data/dictionary_oss/connection_single_column.txt
  src/data/rules/boundary.def
)

# name, commit, SHA-256 of the .txt.bz2
dictionaries=(
  "personal-names c2e80bb45d14fb546dc46c8b414662c1eeb73bf5 fde7081b6ba021d6b3dffcd3f81f82a9cc6811fe62fa18738e9de02f21ee69cc"
  "place-names e2383cdb232f5624db02be8f445f4f63f95ecc43 229e21c29c9ce5ccffd61183f97700f2625ffc65685d1fc6cdc3bb86b313728e"
  "sudachidict 13129ddebe1cb8eabb63feccbe157adec4e1de01 1b9555338cc36606a5f497a2f57a0f9b948fa02d8c13d18ee9cfb5c99fb9d86e"
)
# Only used to weigh the words. Wikimedia deletes dumps after some months; then
# take a newer one, and measure the result before shipping it.
titles_url=https://dumps.wikimedia.org/jawiki/20261201/jawiki-20261201-all-titles-in-ns0.gz
titles_sha256=643b29daf607edbdfb22444e339eaae2e8cda137e860cca770f8f287afb957c6

fetch() { # url sha256 file
  [[ -f "$3" ]] || { curl -fsSL --retry 3 -o "$3.part" "$1" && mv "$3.part" "$3"; }
  echo "$2  $3" | sha256sum -c --quiet - ||
    { echo "Unexpected content: $3 (from $1)" >&2; exit 1; }
}

files=()
for entry in "${dictionaries[@]}"; do
  read -r name commit sha256 <<< "$entry"
  file="$downloads/mozcdic-ut-$name-${commit:0:12}.txt.bz2"
  fetch "https://raw.githubusercontent.com/utuhiro78/mozcdic-ut-$name/$commit/mozcdic-ut-$name.txt.bz2" \
    "$sha256" "$file"
  files+=("$file")
done
fetch "$titles_url" "$titles_sha256" "$downloads/jawiki-titles.gz"

dictionary_dir="$mozc/src/data/dictionary_oss"
git -C "$mozc" diff --quiet HEAD -- src/data ||
  { echo "Mozc checkout has local changes in src/data: $mozc" >&2; exit 1; }
[[ -s "$dictionary_dir/suffix.txt" ]] ||
  { echo "This Mozc is too new, it has no suffix.txt: $mozc" >&2; exit 1; }
trap 'git -C "$mozc" checkout -q HEAD -- "${dictionary_paths[@]}"; rm -rf "$work"' EXIT
git -C "$mozc" cat-file -e "$dictionary_revision^{commit}" 2>/dev/null ||
  git -C "$mozc" fetch --depth=1 origin "$dictionary_revision"
git -C "$mozc" checkout -q "$dictionary_revision" -- "${dictionary_paths[@]}"

python3 "$scripts/merge-ut-dictionaries.py" "$dictionary_dir" "$downloads/jawiki-titles.gz" \
  "${files[@]}" > "$work/words.txt"
echo "Adding $(wc -l < "$work/words.txt") words to Mozc's dictionary."
cat "$work/words.txt" >> "$dictionary_dir/dictionary00.txt"

cd "$mozc/src"
"${BAZEL:-bazelisk}" build //data_manager/oss:mozc.data --config release_build \
  --host_compilation_mode=opt ${flags[@]+"${flags[@]}"}
install -Dm644 bazel-bin/data_manager/oss/mozc.data "$output"
sha256sum "$output"
