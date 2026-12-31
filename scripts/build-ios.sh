#!/usr/bin/env bash
# Build library Blood smoking_count untuk iOS (device arm64 + simulator arm64).
#
# Prasyarat:
# - Xcode lengkap terinstal (bukan hanya Command Line Tools), DAN salah satu dari:
#     export BLOOD_IOS_SDK="$(xcrun --sdk iphoneos --show-sdk-path)"
#     export BLOOD_IOS_SIMULATOR_SDK="$(xcrun --sdk iphonesimulator --show-sdk-path)"
#   atau izinkan skrip ini mengisi otomatis lewat `xcrun` bila Xcode sudah dipilih (`sudo xcode-select -s ...`).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

BLOOD_BIN="${BLOOD_BIN:-blood}"
OUT_DIR="$ROOT/build/ios"
mkdir -p "$OUT_DIR/include" "$OUT_DIR/device" "$OUT_DIR/simulator"

# Isi path SDK otomatis via xcrun bila belum di-set oleh pengguna.
if [[ -z "${BLOOD_IOS_SDK:-}" ]] && command -v xcrun >/dev/null 2>&1; then
    if SDK_PATH="$(xcrun --sdk iphoneos --show-sdk-path 2>/dev/null)" && [[ -d "$SDK_PATH" ]]; then
        export BLOOD_IOS_SDK="$SDK_PATH"
    fi
fi
if [[ -z "${BLOOD_IOS_SIMULATOR_SDK:-}" ]] && command -v xcrun >/dev/null 2>&1; then
    if SDK_PATH="$(xcrun --sdk iphonesimulator --show-sdk-path 2>/dev/null)" && [[ -d "$SDK_PATH" ]]; then
        export BLOOD_IOS_SIMULATOR_SDK="$SDK_PATH"
    fi
fi

echo "==> Build header C (smoking_count.h)"
"$BLOOD_BIN" build smoking_count.main --emit staticlib --target ios-arm64 \
    -o "$OUT_DIR/device/libsmoking_count.a" \
    --emit-header "$OUT_DIR/include/smoking_count.h"

echo "==> Build simulator iOS arm64 (ios-sim-arm64)"
"$BLOOD_BIN" build smoking_count.main --emit staticlib --target ios-sim-arm64 \
    -o "$OUT_DIR/simulator/libsmoking_count.a" \
    --emit-header "$OUT_DIR/simulator/smoking_count.h"

# Module map supaya bisa di-import sebagai `import SmokingCount` (baik langsung maupun di xcframework).
for SLICE_DIR in "$OUT_DIR/device" "$OUT_DIR/simulator"; do
    mkdir -p "$SLICE_DIR/include"
    cp "$OUT_DIR/include/smoking_count.h" "$SLICE_DIR/include/smoking_count.h"
    cat > "$SLICE_DIR/include/module.modulemap" <<'EOF'
module SmokingCount {
    header "smoking_count.h"
    export *
}
EOF
done

if command -v xcodebuild >/dev/null 2>&1; then
    echo "==> Membuat SmokingCount.xcframework"
    rm -rf "$OUT_DIR/SmokingCount.xcframework"
    xcodebuild -create-xcframework \
        -library "$OUT_DIR/device/libsmoking_count.a" -headers "$OUT_DIR/device/include" \
        -library "$OUT_DIR/simulator/libsmoking_count.a" -headers "$OUT_DIR/simulator/include" \
        -output "$OUT_DIR/SmokingCount.xcframework"
    echo "Selesai: $OUT_DIR/SmokingCount.xcframework (tarik ke Xcode target -> Frameworks, lalu 'import SmokingCount')"
else
    echo "Selesai: libsmoking_count.a tersedia di $OUT_DIR/device dan $OUT_DIR/simulator"
    echo "xcodebuild tidak ditemukan — tambahkan libsmoking_count.a + header manual dan gunakan bridging header native/ios/SmokingCount-Bridging-Header.h"
fi
