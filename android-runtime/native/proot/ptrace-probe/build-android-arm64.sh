#!/usr/bin/env bash
set -eo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
NDK="$ANDROID_NDK_HOME"
BUILD_DIR="$SCRIPT_DIR/build/android-arm64"

if [[ -z "$NDK" || ! -d "$NDK" ]]; then
  echo "error: set ANDROID_NDK_HOME to an installed Android NDK." >&2
  exit 2
fi
command -v cmake >/dev/null 2>&1 || { echo "error: CMake 3.22.1+ is required." >&2; exit 2; }
command -v ninja >/dev/null 2>&1 || { echo "error: Ninja is required." >&2; exit 2; }
TOOLCHAIN="$NDK/build/cmake/android.toolchain.cmake"
READELF="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
[[ -f "$TOOLCHAIN" ]] || { echo "error: NDK CMake toolchain not found: $TOOLCHAIN" >&2; exit 2; }
[[ -x "$READELF" ]] || { echo "error: NDK llvm-readelf not found: $READELF" >&2; exit 2; }

cmake -S "$SCRIPT_DIR" -B "$BUILD_DIR" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-29 \
  -DCMAKE_BUILD_TYPE=Release
cmake --build "$BUILD_DIR" --parallel

for name in ptrace_probe process_tree_probe clone_thread_probe seccomp_probe; do
  binary="$BUILD_DIR/$name"
  [[ -x "$binary" ]] || { echo "error: missing executable: $binary" >&2; exit 3; }
  header="$("$READELF" -h "$binary")"
  grep -q 'Class:.*ELF64' <<<"$header" || { echo "error: $name is not ELF64." >&2; exit 3; }
  grep -q 'Machine:.*AArch64' <<<"$header" || { echo "error: $name is not AArch64." >&2; exit 3; }
  printf 'verified: %s (ELF64/AArch64)\n' "$binary"
done

echo "Build complete: $BUILD_DIR"
echo "Diagnostic binaries have not been run on an Android device."
