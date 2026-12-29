#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
export PATH="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
mkdir -p out/pack/lib/arm64-v8a
aarch64-linux-android28-clang -shared -fPIC -O2 -fvisibility=hidden -Iout/arm/src -Iout/libredwg-0.15/src -Iout/libredwg-0.15/include native/reader.c out/arm/src/.libs/libredwg.a -lm -llog -Wl,--no-undefined,--gc-sections,-z,max-page-size=16384,-s -o out/pack/lib/arm64-v8a/libreadcad.so
