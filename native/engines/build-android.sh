#!/usr/bin/env bash
# Builds libnpengines.so (wireguard-go + JNI adapter) for each Android ABI.
# Needs: Go, and the Android NDK (ANDROID_NDK_HOME or ANDROID_NDK_LATEST_HOME).
# Usage: build-android.sh [OUT_DIR] [abi ...]
# Default: arm64-v8a and x86_64 (DECISIONS.md D-027). The 32-bit ABIs still build if named, but are not shipped.
set -euo pipefail
cd "$(dirname "$0")"

API=29
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}"
[ -n "$NDK" ] && [ -d "$NDK" ] || { echo "Android NDK not found (set ANDROID_NDK_HOME)" >&2; exit 2; }
OUT="${1:-$PWD/build/jniLibs}"
shift || true
ABIS=("$@")
[ ${#ABIS[@]} -gt 0 ] || ABIS=(arm64-v8a x86_64)
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"

build() { # abi goarch triple [goarm]
  local abi=$1 goarch=$2 triple=$3 goarm=${4:-}
  mkdir -p "$OUT/$abi"
  env GOOS=android GOARCH="$goarch" ${goarm:+GOARM=$goarm} CGO_ENABLED=1 \
    CC="$BIN/${triple}${API}-clang" \
    go build -trimpath -buildmode=c-shared \
      -ldflags "-s -w -buildid= -extldflags=-Wl,-z,max-page-size=16384,--pack-dyn-relocs=android" \
      -o "$OUT/$abi/libnpengines.so" ./lib
  rm -f "$OUT/$abi/libnpengines.h"   # the generated C header is not shipped
}

for abi in "${ABIS[@]}"; do
  case "$abi" in
    arm64-v8a)   build "$abi" arm64 aarch64-linux-android ;;
    armeabi-v7a) build "$abi" arm armv7a-linux-androideabi 7 ;;
    x86_64)      build "$abi" amd64 x86_64-linux-android ;;
    x86)         build "$abi" 386 i686-linux-android ;;
    *) echo "unknown ABI $abi" >&2; exit 2 ;;
  esac
done
