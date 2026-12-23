#!/usr/bin/env bash
set -euo pipefail

# Builds libranker.so (native/ranker.c) for arm64. The app is built without the
# NDK, so the library is checked in. Needs clang that targets Android: the one of
# the NDK (set CC to .../bin/aarch64-linux-android26-clang) or of Termux.
root=$(git -C "$(dirname "${BASH_SOURCE[0]}")/.." rev-parse --show-toplevel)
cc=${CC:-clang}
output="$root/app/src/main/jniLibs/arm64-v8a/libranker.so"
stage=$(mktemp -d)
trap 'rm -r "$stage"' EXIT

target=--target=aarch64-linux-android26
"$cc" $target -std=gnu11 -O3 -Wall -Wextra -Werror -fPIC -fvisibility=hidden \
  -ffp-contract=fast -fno-math-errno -c -o "$stage/ranker.o" "$root/native/ranker.c"
# Linked without the compiler driver: that of Termux writes its own path into the library.
libraries=$(dirname "$("$cc" $target -print-file-name=libm.so)")
"$("$cc" $target -print-prog-name=ld.lld)" -shared --no-undefined --strip-all --build-id=none \
  --hash-style=gnu -z max-page-size=16384 -z relro -z now -z noexecstack -soname libranker.so \
  -o "$stage/libranker.so" "$("$cc" $target -print-file-name=crtbegin_so.o)" "$stage/ranker.o" \
  -L "$libraries" -lm -lc "$("$cc" $target -print-file-name=crtend_so.o)"

# No dependency beyond the system's own libraries, and 16 KiB pages.
needed=$(readelf -dW "$stage/libranker.so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p' | sort | tr '\n' ' ')
[[ "$needed" == "libc.so libm.so " ]] || { echo "Unexpected dependencies: $needed" >&2; exit 1; }
if readelf -dW "$stage/libranker.so" | grep -q 'RUNPATH\|RPATH'; then
  echo "The library names a folder of this machine." >&2
  exit 1
fi
[[ $(readelf -lW "$stage/libranker.so" | awk '$1 == "LOAD" { print $NF }' | sort -u) == 0x4000 ]]

install -Dm755 "$stage/libranker.so" "$output"
echo "Wrote $output"
