# CMake untuk membangun libsmoking_jni.so di Android Studio dan mengemasnya bersama libsmoking_count.so.
#
# Prasyarat:
# 1. Jalankan scripts/build-android.sh untuk menghasilkan build/android/arm64-v8a/libsmoking_count.so
#    lewat: blood build smoking_count.main --emit cdylib --target android-arm64 -o ...
# 2. Di module `app` build.gradle.kts, tambahkan:
#      externalNativeBuild {
#          cmake {
#              path = file("../native/android/CMakeLists.txt") // sesuaikan lokasi proyek Anda
#              version = "3.22.1"
#          }
#      }
#      defaultConfig {
#          ndk { abiFilters += listOf("arm64-v8a") } // Blood android-arm64 saat ini untuk ABI arm64-v8a
#      }
#
# Alternatif manual (tanpa Gradle externalNativeBuild): lihat README.md bagian Android untuk menaruh
# kedua `.so` langsung ke `app/src/main/jniLibs/arm64-v8a/`.

cmake_minimum_required(VERSION 3.22.1)
project(smoking_jni C)

set(BLOOD_ANDROID_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../build/android" CACHE PATH
    "Folder hasil build Blood Android yang berisi <abi>/libsmoking_count.so")

add_library(smoking_count SHARED IMPORTED)
set_target_properties(smoking_count PROPERTIES
    IMPORTED_LOCATION "${BLOOD_ANDROID_DIR}/${ANDROID_ABI}/libsmoking_count.so"
)

add_library(smoking_jni SHARED
    ${CMAKE_CURRENT_SOURCE_DIR}/src/main/cpp/smoking_jni.c
)

# Header C `smoking_count.h` hasil `blood build --emit-header`.
target_include_directories(smoking_jni PRIVATE
    ${BLOOD_ANDROID_DIR}
)

find_library(log-lib log)

target_link_libraries(smoking_jni
    PRIVATE smoking_count ${log-lib}
)

target_compile_options(smoking_jni PRIVATE -Wall -Wextra)
