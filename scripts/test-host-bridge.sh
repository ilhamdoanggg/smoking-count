#!/usr/bin/env bash
# Membangun Blood cdylib untuk host (macOS) dan menjalankan dua pengujian end-to-end nyata:
# 1. Wrapper Swift produksi (native/ios/SmokingCore.swift) melawan libsmoking_count.dylib
# 2. Lapisan C bridge Android (native/android/src/main/cpp/smoking_jni.c :: sc_core_invoke)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

BLOOD_BIN="${BLOOD_BIN:-blood}"
BUILD_DIR="$ROOT/build/host_test"
mkdir -p "$BUILD_DIR/swift"

echo "==> blood check & blood test"
"$BLOOD_BIN" check
"$BLOOD_BIN" test

echo "==> Build host cdylib + header"
"$BLOOD_BIN" build smoking_count.main --emit cdylib \
    -o "$BUILD_DIR/libsmoking_count.dylib" \
    --emit-header "$BUILD_DIR/smoking_count.h"

echo "==> Kompilasi & jalankan pengujian Swift end-to-end"
cp tests/swift_main.swift "$BUILD_DIR/swift/main.swift"
swiftc -o "$BUILD_DIR/swift/runner" \
    -import-objc-header "$BUILD_DIR/smoking_count.h" \
    native/ios/SmokingCore.swift "$BUILD_DIR/swift/main.swift" \
    -L "$BUILD_DIR" -lsmoking_count -Xlinker -rpath -Xlinker "$BUILD_DIR"
"$BUILD_DIR/swift/runner"

echo "==> Kompilasi & jalankan pengujian C bridge Android (sc_core_invoke)"
clang -std=c11 -Wall -Wextra -Werror -DSC_NO_JNI \
    -I"$BUILD_DIR" \
    native/android/src/main/cpp/smoking_jni.c tests/bridge_host_test.c \
    -L"$BUILD_DIR" -lsmoking_count -Wl,-rpath,"$BUILD_DIR" \
    -o "$BUILD_DIR/bridge_host_test"
"$BUILD_DIR/bridge_host_test"
