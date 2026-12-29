#!/bin/bash
set -euo pipefail
kit=$(cd "$(dirname "$0")/.." && pwd)
: "${NDK:?Set NDK to Android NDK r28c root}"
export PATH="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
dir="$kit/out"
mkdir -p "$dir/arm"
test -f "$dir/libredwg-0.15/configure" || tar xf "$kit/third_party/libredwg-0.15.tar.xz" -C "$dir"
cd "$dir/arm"
export CC=aarch64-linux-android28-clang AR=llvm-ar RANLIB=llvm-ranlib STRIP=llvm-strip NM=llvm-nm
export CFLAGS="-O1 -fPIC -fvisibility=hidden -ffunction-sections -fdata-sections -Wno-unused-command-line-argument -Wno-error -Wno-unknown-warning-option"
if [[ ! -e Makefile ]]; then
../libredwg-0.15/configure --host=aarch64-linux-android --disable-shared --enable-static --disable-write --disable-json --disable-docs --disable-bindings --disable-python --disable-Werror --disable-werror --enable-compile-warnings=no
fi
make -C src -j${JOBS:-3}
