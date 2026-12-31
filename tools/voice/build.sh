#!/bin/sh
# Rebuilds app/src/main/jniLibs/arm64-v8a/libkeyora_voice.so, the on-device speech engine.
# Needs Rust with the aarch64-linux-android target, NDK r28 or newer, and TinyASR at the commit below.
#   TINYASR=<checkout> NDK_BIN=<ndk>/toolchains/llvm/prebuilt/<host>/bin sh tools/voice/build.sh
# TinyASR: https://github.com/dkaraush/tinyasr at c2e03f26442ab2e4b9e14c3919a85eede2f86d84 (Apache-2.0)
set -e
here=$(cd "$(dirname "$0")" && pwd)
out="$here/../../app/src/main/jniLibs/arm64-v8a/libkeyora_voice.so"
(cd "$TINYASR" && cargo build --release --features c-api --target aarch64-linux-android)
echo '{ global: Java_*; local: *; };' > "$TINYASR/target/exports.map"
"$NDK_BIN/clang" --target=aarch64-linux-android26 -shared -O2 -fvisibility=hidden -Wall -Wno-unused-parameter \
  -I"$TINYASR/include" "$here/keyora_voice.c" "$TINYASR/target/aarch64-linux-android/release/libtinyasr.a" \
  -Wl,--gc-sections,--icf=all,-s,-z,max-page-size=16384,--build-id=none,-soname,libkeyora_voice.so,--version-script="$TINYASR/target/exports.map" \
  -lm -ldl -o "$out"
ls -l "$out"

# Without a library of their own, 32-bit and x86 phones would refuse to install the app. These are empty:
# VoiceModels.supported keeps such phones on their own speech service.
for abi in armeabi-v7a:armv7a-linux-androideabi26 x86:i686-linux-android26 x86_64:x86_64-linux-android26; do
  dir="$here/../../app/src/main/jniLibs/${abi%%:*}"
  mkdir -p "$dir"
  echo | "$NDK_BIN/clang" --target="${abi#*:}" -shared -nostdlib -x c - \
    -Wl,-s,-z,max-page-size=16384,--build-id=none,-soname,libkeyora_voice.so -o "$dir/libkeyora_voice.so"
done
