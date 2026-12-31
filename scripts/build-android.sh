#!/usr/bin/env bash
# Build library Blood smoking_count untuk Android (arm64-v8a / aarch64-linux-android).
#
# Prasyarat:
# - Android NDK r25+ (API 28+ clang & ld.lld) terinstal, dan salah satu env var ter-set:
#     export ANDROID_NDK_HOME=/path/to/ndk/<versi>
#     # atau export ANDROID_HOME=/path/to/sdk   (NDK di $ANDROID_HOME/ndk/<versi>)
#   (Blood juga menerima BLOOD_CC=/path/to/ndk/clang)
#
# Output di build/android:
#   smoking_count.h
#   arm64-v8a/libsmoking_count.so   (library Blood hasil `blood build --emit cdylib --target android-arm64`)
#   arm64-v8a/libsmoking_jni.so     (jembatan JNI smoking_jni.c, dikompilasi dengan clang NDK)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

BLOOD_BIN="${BLOOD_BIN:-blood}"
OUT_DIR="$ROOT/build/android"
ABI_DIR="$OUT_DIR/arm64-v8a"
mkdir -p "$ABI_DIR"

echo "==> Build Blood cdylib untuk android-arm64 (libsmoking_count.so)"
"$BLOOD_BIN" build smoking_count.main --emit cdylib --target android-arm64 \
    -o "$ABI_DIR/libsmoking_count.so" \
    --emit-header "$OUT_DIR/smoking_count.h"

# Cari NDK root untuk mengompilasi libsmoking_jni.so secara opsional (bisa juga lewat Gradle CMake).
NDK_ROOT="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "$NDK_ROOT" && -n "${ANDROID_HOME:-}" ]]; then
    # Pilih NDK terbaru di $ANDROID_HOME/ndk bila ada
    if [[ -d "$ANDROID_HOME/ndk" ]]; then
        NDK_ROOT="$(ls -d "$ANDROID_HOME"/ndk/* 2>/dev/null | sort -V | tail -1 || true)"
    fi
fi

if [[ -z "$NDK_ROOT" || ! -d "$NDK_ROOT/toolchains/llvm/prebuilt" ]]; then
    echo "NDK tidak ditemukan untuk kompilasi langsung libsmoking_jni.so."
    echo "libsmoking_count.so sudah jadi. Untuk libsmoking_jni.so gunakan native/android/CMakeLists.txt di Android Studio,"
    echo "atau set ANDROID_NDK_HOME lalu jalankan ulang skrip ini."
    exit 0
fi

PREBUILT="$NDK_ROOT/toolchains/llvm/prebuilt"
HOST_TAG="darwin-x86_64"
if [[ -d "$PREBUILT/darwin-arm64" ]]; then
    HOST_TAG="darwin-arm64"
fi
CLANG_BIN="$PREBUILT/$HOST_TAG/bin/aarch64-linux-android28-clang"

if [[ ! -x "$CLANG_BIN" ]]; then
    echo "Tidak menemukan $CLANG_BIN — kompilasi smoking_jni.c lewat CMake di Android Studio (native/android/CMakeLists.txt)."
    exit 0
fi

echo "==> Kompilasi jembatan JNI (libsmoking_jni.so) memakai NDK clang ($HOST_TAG)"
"$CLANG_BIN" -std=c11 -shared -fPIC -O2 -Wall -Wextra \
    -I"$OUT_DIR" \
    native/android/src/main/cpp/smoking_jni.c \
    -L"$ABI_DIR" -lsmoking_count \
    -Wl,-soname,libsmoking_jni.so \
    -o "$ABI_DIR/libsmoking_jni.so"

JNI_LIBS_OUT="${JNI_LIBS_OUT:-}"
if [[ -n "$JNI_LIBS_OUT" ]]; then
    mkdir -p "$JNI_LIBS_OUT/arm64-v8a"
    cp "$ABI_DIR/libsmoking_count.so" "$ABI_DIR/libsmoking_jni.so" "$JNI_LIBS_OUT/arm64-v8a/"
    echo "Disalin ke $JNI_LIBS_OUT/arm64-v8a/"
fi

echo "Selesai:"
echo "  $ABI_DIR/libsmoking_count.so"
echo "  $ABI_DIR/libsmoking_jni.so"
echo "Load di Kotlin dengan System.loadLibrary(\"smoking_count\") lalu System.loadLibrary(\"smoking_jni\") (sudah otomatis di SmokingCore.kt)."
