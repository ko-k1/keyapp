#!/usr/bin/env bash
set -euo pipefail

root=$(git -C "$(dirname "${BASH_SOURCE[0]}")/.." rev-parse --show-toplevel)
archive="$root/keyapp-source.zip"

if [[ ! -f "$archive" ]]; then
  echo "Missing keyapp-source.zip; run scripts/sync-source-archive.sh" >&2
  exit 1
fi

tmp=$(mktemp "$root/.keyapp-source-verify.XXXXXX")
trap 'rm -f "$tmp"' EXIT
"$root/scripts/sync-source-archive.sh" "$tmp" >/dev/null

# Compare what is inside (names, modes, file contents), not zip bytes: the
# deflate output differs between machines (zlib vs zlib-ng, git versions),
# so the same tree never zips to identical bytes on the phone and on CI.
if ! python3 - "$archive" "$tmp" <<'PY'
import hashlib
import sys
import zipfile


def entries(path):
    result = {}
    with zipfile.ZipFile(path) as archive:
        for info in archive.infolist():
            digest = hashlib.sha256(archive.read(info)).hexdigest()
            result[info.filename] = (info.external_attr >> 16, digest)
    return result


actual, expected = entries(sys.argv[1]), entries(sys.argv[2])
if actual == expected:
    sys.exit(0)
changed = sorted(name for name in actual.keys() | expected.keys()
                 if actual.get(name) != expected.get(name))
for name in changed[:20]:
    print("  differs: " + name, file=sys.stderr)
if len(changed) > 20:
    print("  ... and %d more" % (len(changed) - 20), file=sys.stderr)
sys.exit(1)
PY
then
  echo "keyapp-source.zip is out of date; run scripts/sync-source-archive.sh" >&2
  exit 1
fi

echo "keyapp-source.zip matches the tracked source."
