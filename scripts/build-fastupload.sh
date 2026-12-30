#!/usr/bin/env bash
# vc283: build libfastupload.so (grammers raw-MTProto proof engine)
# for arm64-v8a, minSdk 26, with the local NDK. No cargo-ndk needed:
# the NDK clang is the linker for the aarch64-linux-android target.
set -euo pipefail
cd "$(dirname "$0")/.."

export PATH="$HOME/.cargo/bin:$PATH"
NDK="${ANDROID_NDK_HOME:-$HOME/android-sdk/ndk/26.3.11579264}"
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
TARGET=aarch64-linux-android
API=26

export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$BIN/${TARGET}${API}-clang"
export CC_aarch64_linux_android="$BIN/${TARGET}${API}-clang"
export AR_aarch64_linux_android="$BIN/llvm-ar"
export RANLIB_aarch64_linux_android="$BIN/llvm-ranlib"

cargo build --release \
  --manifest-path native/fastupload/Cargo.toml \
  --target "$TARGET"

mkdir -p android/src/main/jniLibs/arm64-v8a
cp "native/fastupload/target/$TARGET/release/libfastupload.so" \
  android/src/main/jniLibs/arm64-v8a/libfastupload.so
"$BIN/llvm-strip" android/src/main/jniLibs/arm64-v8a/libfastupload.so
ls -lh android/src/main/jniLibs/arm64-v8a/libfastupload.so
sha256sum android/src/main/jniLibs/arm64-v8a/libfastupload.so
