#!/usr/bin/env bash
# Prints which Go packages take the space in libnpengines.so, for deciding what to trim.
# Builds one ABI (default x86_64) WITHOUT stripping, so symbols are present. Informational only;
# the shipped library is built by build-android.sh with -s -w.
# Needs: Go, the Android NDK (ANDROID_NDK_HOME or ANDROID_NDK_LATEST_HOME), python3.
set -euo pipefail
cd "$(dirname "$0")"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}"
[ -n "$NDK" ] && [ -d "$NDK" ] || { echo "Android NDK not found" >&2; exit 2; }
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
OUT="$(mktemp -d)"
env GOOS=android GOARCH=amd64 CGO_ENABLED=1 CC="$BIN/x86_64-linux-android29-clang" \
  go build -trimpath -buildmode=c-shared -ldflags "-buildid= -extldflags=-Wl,-z,max-page-size=16384,--pack-dyn-relocs=android" -o "$OUT/libnpengines.so" ./lib
echo "unstripped size: $(du -h "$OUT/libnpengines.so" | cut -f1)"
echo "--- ELF sections (size in bytes; the truth about what is in the file)"
"$BIN/llvm-readelf" -SW "$OUT/libnpengines.so" | awk '$2 ~ /^\./ || $3 ~ /^\./ {print}' | head -40
echo "--- 15 largest single symbols"
go tool nm -size -sort size "$OUT/libnpengines.so" | head -15 || true
go tool nm -size -sort size "$OUT/libnpengines.so" | python3 -c '
import sys, collections
by_pkg = collections.Counter()
by_mod = collections.Counter()
total = 0
for line in sys.stdin:
    parts = line.split(None, 3)
    if len(parts) < 4 or not parts[1].isdigit():
        continue
    size, name = int(parts[1]), parts[3].strip()
    slash = name.rfind("/")
    dot = name.find(".", slash + 1)
    pkg = name[:dot] if dot > 0 else name
    segs = pkg.split("/")
    mod = "/".join(segs[:3]) if segs[0].count(".") else segs[0]
    by_pkg[pkg] += size
    by_mod[mod] += size
    total += size
print("symbols total: %.1f MB" % (total / 1e6))
print("--- top 25 modules")
for k, v in by_mod.most_common(25):
    print("%8.2f MB  %s" % (v / 1e6, k))
print("--- top 40 packages")
for k, v in by_pkg.most_common(40):
    print("%8.2f MB  %s" % (v / 1e6, k))
'
rm -rf "$OUT"
