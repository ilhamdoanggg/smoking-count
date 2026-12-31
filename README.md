# Smoking Count — Core Offline untuk iOS & Android (Blood)

Core aplikasi pelacak rokok yang **100% offline tanpa backend**. Logika bisnis dan penyimpanan ditulis dalam **Blood** (`.blood`) dan diekspos sebagai fungsi C ABI (`@export`) yang dipanggil langsung dari **Swift (iOS)** dan **Kotlin + JNI (Android)**. UI dibuat native (SwiftUI / Jetpack Compose atau View).

## Fitur yang Didukung

| Kebutuhan | Implementasi di Blood core |
|---|---|
| **Tap per hari (batang & bungkus)** | `smoking_add_sticks` dengan `delta` (`+1` batang, `-1` undo, `+pack_size` untuk +1 bungkus) dan `smoking_set_sticks` untuk koreksi angka absolut. Tidak pernah negatif. |
| **Batang & bungkus sekaligus** | Setiap ringkasan berisi `sticks`, `pack_size` (isi bungkus, default 20), `full_packs`, `remaining_in_pack`, dan `packs_x100` (mis. `75` = 0,75 bungkus, anti-galat pembulatan float). |
| **Riwayat hari sebelumnya** | `smoking_get_day` untuk satu tanggal `YYYY-MM-DD` dan `smoking_get_history` untuk rentang tanggal (maks. 3660 hari). |
| **Riwayat minggu / bulan sebelumnya** | `smoking_get_week` (Senin–Minggu, kirim tanggal apa pun di minggu lalu untuk melihat minggu lalu) dan `smoking_get_month` (kirim `year`/`month` bulan lalu). Agregat statistik hanya menghitung hari yang sudah berjalan (`date <= today`), sedangkan `days` selalu lengkap untuk grid kalender. |
| **Ingatkan untuk berhenti** | 1) Status & pesan motivasi harian berbahasa Indonesia (`clean`, `ok`, `warning`, `exceeded`) berdasarkan `daily_limit_sticks` (`0` = target berhenti total) dan `warn_percent`. 2) `clean_streak` (runtunan hari bebas rokok). 3) Jadwal pengingat harian `reminder_times` + `reminder_enabled` yang dieksekusi oleh penjadwal notifikasi lokal di iOS (`UNUserNotificationCenter`) dan Android (`AlarmManager`). Tidak butuh internet/Firebase. |
| **Onboarding & kuesioner tujuan** | Profil lokal `UserProfile` (`onboarding_completed`, `goal`, `daily_cigarettes_estimate`, `smoking_trigger`, `wants_reminder_support`, `motivation`) disimpan atomik di file yang sama. `goal` mendukung `"quit"` (ingin berhenti), `"reduce"` (ingin mengurangi), atau `"monitor"` (hanya memantau/analisis) untuk personalisasi & analisis ke depan. |
| **Estimasi biaya** | `price_per_pack` opsional -> field `spent` per hari dan `total_spent` per periode. |

> **Rencana fitur lanjutan (status: desain, belum diimplementasikan):** deteksi/tebakan merokok berbantuan smartwatch (Apple Watch, Wear OS), biomarker pendukung, habit profile offline, dan konfirmasi just-in-time ("Apakah tadi Anda merokok?") serta mode HP-saja dirancang lengkap di [`docs/design-smartwatch-detection.md`](docs/design-smartwatch-detection.md).

## Penyimpanan Lokal & Keamanan Data

- Blood menulis **satu file JSON**: `<dir>/smoking_count.json` (`version`, `settings`, dan `records` terurut berdasarkan tanggal).
- Penulisan selalu **atomik** (`std.sys.Fs.write_atomic`: tulis ke file sementara lalu rename) di dalam folder yang dibuat otomatis (`make_dir_all`).
- **File korup tidak pernah ditimpa diam-diam**: bila `smoking_count.json` rusak atau tidak dapat dibaca, Blood mengembalikan `{"error": "..."}` dan membiarkan file asli tetap utuh agar bisa dipulihkan.
- Pengaturan diurutkan/dinormalisasi (`reminder_times` unik & terurut naik) dan divalidasi ketat (`HH:MM` 24 jam, `pack_size` 1..1000, `warn_percent` 1..100).

## Struktur Proyek

Semua kode Blood berada di `src/` (didaftarkan lewat `src: "src"` di `package.blood`, namespace tetap `smoking_count`), bridge platform di `native/`, dan tes terpisah dari kode produksi.

```text
AGENTS.md              Instruksi lingkungan proyek Blood
README.md              Dokumentasi integrasi & referensi FFI
package.blood          Manifest Blood (`src: "src"`, entry, daftar simbol ffi)
docs/                  Catatan proyek & dokumen desain (lihat docs/design-smartwatch-detection.md)
src/                   Seluruh sumber Blood (namespace smoking_count)
  main.blood           Demo CLI offline (`blood run`)
  model.blood          Settings, DayRecord, Store, DaySummary, PeriodSummary, ErrorBody
  dates.blood          Validasi YYYY-MM-DD & HH:MM, offset zona waktu, awal minggu Senin, panjang bulan
  engine.blood         Logika status batas, pesan berhenti, streak, statistik minggu/bulan/rentang
  store.blood          Baca/tulis atomik <dir>/smoking_count.json
  ffi.blood            9 fungsi @export C ABI (`smoking_*`)
  tests/               Tes Blood (dijalankan `blood test`)
    engine_tests.blood Tes unit logika murni
    ffi_tests.blood    Tes FFI & file nyata (TempDir)
native/                Kode bridge untuk aplikasi native (siap salin ke project iOS/Android)
  ios/                 SmokingCore.swift, SmokingReminders.swift, SmokingPermissions.swift, SmokingOnboardingView.swift, Bridging-Header.h
  android/
    src/main/cpp/      smoking_jni.c (jembatan JNI + lapisan C murni yang bisa dites di host)
    src/main/java/...  SmokingCore.kt, SmokingReminders.kt, SmokingPermissions.kt, SmokingOnboarding.kt
    CMakeLists.txt     Alternatif build Gradle externalNativeBuild
    AndroidManifest-snippet.xml
tests/                 Pengujian end-to-end host (Swift & C bridge melawan libsmoking_count.dylib)
  swift_main.swift
  bridge_host_test.c
scripts/
  build-ios.sh         Build staticlib ios-arm64 + ios-sim-arm64 & .xcframework
  build-android.sh     Build libsmoking_count.so (android-arm64 cdylib) & libsmoking_jni.so
  test-host-bridge.sh  Jalankan semua tes Blood + tes nyata wrapper Swift & C bridge di macOS
build/                 Artefak hasil build & pengujian host (otomatis dibuat, di-ignore git)
```

## Menjalankan & Menguji di Proyek Blood

```sh
blood check
blood test
blood lint
blood run                 # demo pencatatan + ringkasan minggu di folder sementara

# Uji end-to-end wrapper native terhadap library Blood asli (macOS):
./scripts/test-host-bridge.sh
```

---

## Kontrak FFI (`@export` C ABI)

Header C dibuat otomatis lewat flag `--emit-header smoking_count.h`.

Semua parameter string dan array byte memakai slice Blood `(const uint8_t *ptr, size_t len)` (UTF-8, tidak harus NUL-terminated). Contoh signature:

```c
extern uint64_t smoking_add_sticks(
    const uint8_t *dir_ptr, size_t dir_len,
    const uint8_t *date_ptr, size_t date_len,
    int64_t delta, int64_t now_unix_sec,
    uint8_t *out_ptr, size_t out_len);
```

| Fungsi | Parameter | Jenis & pola buffer |
|---|---|---|
| `smoking_get_today` | `dir, now_unix_sec, utc_offset_minutes, out` | Baca (two-pass). `today` dihitung dari epoch UTC + offset menit perangkat (mis. WIB = `420`). |
| `smoking_get_day` | `dir, date, now_unix_sec, utc_offset_minutes, out` | Baca (two-pass). |
| `smoking_add_sticks` | `dir, date, delta (i64), now_unix_sec, out` | **Mutasi (single-pass).** |
| `smoking_set_sticks` | `dir, date, sticks (u64), now_unix_sec, out` | **Mutasi (single-pass).** |
| `smoking_get_week` | `dir, anchor_date, today, out` | Baca (two-pass). Minggu Senin–Minggu yang memuat `anchor_date`. |
| `smoking_get_month` | `dir, year (u64), month (u64), today, out` | Baca (two-pass). |
| `smoking_get_history` | `dir, from_date, to_date, today, out` | Baca (two-pass). Array JSON `[DaySummary, ...]`. |
| `smoking_get_settings` | `dir, out` | Baca (two-pass). |
| `smoking_update_settings` | `dir, settings_json, out` | **Mutasi (single-pass).** Kirim objek `Settings` lengkap sebagai JSON. |
| `smoking_get_profile` | `dir, out` | Baca (two-pass). Profil onboarding/kuesioner tujuan (default aman bila belum diisi). |
| `smoking_update_profile` | `dir, profile_json, out` | **Mutasi (single-pass).** Simpan objek `UserProfile` lengkap sebagai JSON. |

**Aturan penting pemanggilan C ABI:**
1. **Baca vs Mutasi**:
   - Fungsi **baca** murni: boleh memakai pola dua-pass — panggil dengan `(NULL, 0)` untuk mendapat `need` (byte), alokasikan `need` byte, lalu panggil lagi dengan `(ptr, need)`.
   - Fungsi **mutasi** menulis file: **panggil HANYA SEKALI** dengan buffer berukuran cukup (**64 KiB / `65536` byte** sangat disarankan; respons `DaySummary`/`Settings` selalu < 2048 byte). Memanggilnya dua kali akan menambah batang dua kali!
2. Return value adalah panjang byte JSON (`uint64_t`). Buffer keluaran **tidak** diberi tambahan NUL oleh Blood — gunakan panjang `n` byte tersebut (wrapper Swift/Kotlin di sini sudah menanganinya).
3. Bila input tidak valid atau file gagal dibaca, Blood mengembalikan JSON `{"error": "pesan..."}`. Wrapper native memeriksa key `"error"` dan melempar exception/error berisi pesan tersebut.
4. Bila terjadi trap internal, fungsi mengembalikan `0`; periksa `blood_last_trap_code()` pada thread yang sama (`0` = tidak ada trap, pesan di `blood_last_trap_msg()`).
5. Setiap thread native yang memanggil Blood harus memanggil `blood_thread_enter()` sebelum memanggil dan `blood_thread_leave()` sesudahnya (sudah dilakukan otomatis di wrapper Swift dan C JNI).

Wrapper Swift dan C bridge di repo ini sudah mengimplementasikan seluruh kontrak di atas dengan benar, jadi Anda cukup memakainya.

---

## Integrasi iOS (Swift / SwiftUI)

### 1. Build library iOS

Membutuhkan **Xcode lengkap** (bukan hanya Command Line Tools) untuk SDK `iphoneos` dan `iphonesimulator`:

```sh
# Bila Xcode sudah di-select lewat xcode-select, skrip akan mencari SDK via xcrun otomatis.
# Atau set manual:
export BLOOD_IOS_SDK="$(xcrun --sdk iphoneos --show-sdk-path)"
export BLOOD_IOS_SIMULATOR_SDK="$(xcrun --sdk iphonesimulator --show-sdk-path)"

./scripts/build-ios.sh
```

Hasil di `build/ios/`:
- `SmokingCount.xcframework` (bila `xcodebuild` tersedia) — cara termudah.
- `device/libsmoking_count.a`, `simulator/libsmoking_count.a`, dan header `include/smoking_count.h`.

### 2. Masukkan ke project Xcode

**Opsi A (disarankan, pakai `.xcframework`):**
- Tarik `build/ios/SmokingCount.xcframework` ke target Xcode -> **Frameworks, Libraries, and Embedded Content**.
- Tambahkan `native/ios/SmokingCore.swift`, `native/ios/SmokingReminders.swift`, dan `native/ios/SmokingPermissions.swift` ke target, lalu tambahkan `import SmokingCount` tepat di bawah `import Foundation` di **kedua** file yang memanggil FFI (`SmokingCore.swift` & `SmokingReminders.swift` tidak wajib, `SmokingPermissions.swift` tidak memanggil FFI).
- Pastikan **Objective-C Bridging Header** dikosongkan (jangan dipakai bersamaan dengan `import SmokingCount`).

**Opsi B (manual static library + bridging header):**
- Salin `libsmoking_count.a` (device/simulator — untuk simulator Apple Silicon gunakan `simulator/libsmoking_count.a`, atau buat satu `.a` universal per platform) dan `smoking_count.h` ke folder proyek.
- Atur **Build Settings -> Library Search Paths** ke folder `.a` dan **Other Linker Flags** `-lsmoking_count` (atau tambahkan `.a` langsung ke *Link Binary With Libraries*).
- Atur **Objective-C Bridging Header** ke `native/ios/SmokingCount-Bridging-Header.h` (pastikan `smoking_count.h` bisa ditemukan lewat *Header Search Paths*).

### 3. Contoh pemakaian Swift

```swift
import SwiftUI
import UserNotifications

// Gunakan Application Support/SmokingCount sebagai folder file lokal:
let core = try! SmokingCore.defaultCore()

// Panggil sekali saat pembukaan pertama aplikasi (mis. di .task pada root view / App init):
// - Meminta izin notifikasi lokal (pengingat harian & peringatan batas).
// - Tidak meminta lokasi/kamera/mikrofon/kontak/sensor karena fitur saat ini tidak butuh.
let notifGranted = await SmokingPermissions.requestNeededOnFirstLaunch()

// Tap +1 batang hari ini:
let today = try core.addStickToday()
// Atau +1 bungkus:
let afterPack = try core.addPackToday()
// Undo 1 batang:
let undone = try core.undoStickToday()

// Riwayat kemarin, minggu lalu, bulan lalu:
let yesterdayStr = SmokingCore.dayString(offsetDays: -1)
let yesterday = try core.getDay(yesterdayStr)
let lastWeek = try core.getLastWeek()      // PeriodSummary Senin-Minggu minggu lalu
let lastMonth = try core.getLastMonth()    // PeriodSummary bulan kalender lalu

// Onboarding/kuesioner tujuan (tampilkan di pembukaan pertama bila belum selesai):
var profile = try core.getProfile()
if !profile.onboarding_completed {
    profile.onboarding_completed = true
    profile.goal = "quit" // "quit" | "reduce" | "monitor"
    profile.daily_cigarettes_estimate = 10
    profile.smoking_trigger = "setelah_makan" // pagi|setelah_makan|saat_stres|sosial|malam|lainnya|""
    profile.wants_reminder_support = true
    profile.motivation = "Ingin lebih sehat dan hemat"
    profile = try core.updateProfile(profile)
}

// Atur batas harian & jadwal pengingat berhenti:
var cfg = try core.getSettings()
cfg.daily_limit_sticks = 8
cfg.warn_percent = 75
cfg.reminder_enabled = true
cfg.reminder_times = ["09:00", "20:00"]
let saved = try core.updateSettings(cfg)

if notifGranted {
    try await SmokingReminders.syncSchedule(settings: saved)
}
await SmokingReminders.notifyLimitIfNeeded(today) // notifikasi segera bila warning/exceeded
```

> `SmokingPermissions.requestNeededOnFirstLaunch()` aman dipanggil berulang; dialog sistem iOS hanya muncul sekali. Untuk menampilkan ulang dari tombol "Aktifkan pengingat", panggil dengan `force: true`.
>
> Untuk SwiftUI, panggil `SmokingCore` dari `Task` / actor atau dispatch ke background queue bila ingin UI tetap mulus (operasinya cepat, tapi tetap melakukan I/O file kecil).

---

## Integrasi Android (Kotlin)

Blood membangun target Android sebagai **shared library `.so` (`--emit cdylib --target android-arm64`)** (bukan `.a`). ABI-nya adalah `arm64-v8a` (HP Android modern) dengan minimum API level 28.

### 1. Build `.so` (di komputer yang punya Android NDK)

Instal **Android NDK (r25+, API 28+)** lewat Android Studio SDK Manager (atau command line), lalu:

```sh
export ANDROID_NDK_HOME=/path/ke/Android/Sdk/ndk/<versi>   # contoh: ~/Library/Android/sdk/ndk/27.0.12077973
# atau cukup: export ANDROID_HOME=~/Library/Android/sdk

./scripts/build-android.sh
```

Hasil di `build/android/`:
- `smoking_count.h`
- `arm64-v8a/libsmoking_count.so` (core Blood + runtime)
- `arm64-v8a/libsmoking_jni.so` (jembatan JNI `smoking_jni.c`)

### 2. Masukkan ke project Android

**Opsi A — cara paling sederhana tanpa CMake (manual `jniLibs`):**
1. Buat folder `app/src/main/jniLibs/arm64-v8a/` lalu salin `libsmoking_count.so` dan `libsmoking_jni.so` ke dalamnya.
2. Salin kedua file Kotlin dari `native/android/src/main/java/com/smokingcount/core/` ke folder package `com.smokingcount.core` di `app/src/main/java/com/smokingcount/core/` (atau sesuaikan `package` dan nama simbol JNI `Java_...`).
3. Tidak butuh library JSON eksternal — wrapper memakai `org.json` bawaan Android.

**Opsi B — lewat CMake / `externalNativeBuild` Gradle:**
Biarkan `smoking_jni.c` dikompilasi oleh Android Studio. Di `app/build.gradle.kts`:

```kotlin
android {
    defaultConfig {
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DBLOOD_ANDROID_DIR=${rootDir}/../build/android") // sesuaikan path
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("../native/android/CMakeLists.txt") // sesuaikan lokasi relatif ke repo ini
            version = "3.22.1"
        }
    }
}
```
Pastikan `libsmoking_count.so` sudah dibangun (`scripts/build-android.sh`) dan `.so` Blood tidak ikut disalin manual ke `jniLibs` agar tidak terduplikasi saat Gradle mengemas library.

### 3. Permission & receiver di `AndroidManifest.xml`

Salin isi `native/android/AndroidManifest-snippet.xml` ke manifest aplikasi:
- `POST_NOTIFICATIONS` (izin notifikasi lokal; di Android 13+ / API 33+ ini adalah izin **runtime** yang harus diminta saat aplikasi dipakai).
- `RECEIVE_BOOT_COMPLETED` (izin install-time, tidak ada dialog runtime) + deklarasi `SmokingReminderReceiver` serta `SmokingBootReceiver` agar pengingat harian dijadwalkan ulang setelah perangkat restart.

### 4. Contoh pemakaian Kotlin

```kotlin
import com.smokingcount.core.SmokingCore
import com.smokingcount.core.SmokingPermissions
import com.smokingcount.core.SmokingReminders

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Panggil saat pembukaan pertama aplikasi:
        // - Android 13+ (API 33+): memunculkan dialog runtime untuk POST_NOTIFICATIONS.
        // - Android 12 ke bawah: tidak ada dialog (izin tidak diperlukan), langsung return false.
        // - Tidak meminta lokasi/kamera/mikrofon/kontak/sensor karena fitur saat ini tidak butuh.
        SmokingPermissions.requestNeededOnFirstLaunch(this)

        val core = SmokingCore(applicationContext)

        // Onboarding/kuesioner tujuan (tampilkan di pembukaan pertama bila belum selesai):
        val profile = core.getProfile()
        if (!profile.onboardingCompleted) {
            core.updateProfile(
                profile.copy(
                    onboardingCompleted = true,
                    goal = "quit", // "quit" | "reduce" | "monitor"
                    dailyCigarettesEstimate = 10,
                    smokingTrigger = "setelah_makan", // pagi|setelah_makan|saat_stres|sosial|malam|lainnya|""
                    wantsReminderSupport = true,
                    motivation = "Ingin lebih sehat dan hemat"
                )
            )
        }

        // Tap batang / bungkus:
        val s1 = core.addStickToday()   // +1 batang
        val s2 = core.addPackToday()    // +1 bungkus sesuai pack_size
        val s3 = core.undoStickToday()  // kurangi 1 batang (tidak pernah negatif)

        // Riwayat hari kemarin, minggu lalu, bulan lalu:
        val yesterdayStr = SmokingCore.dayString(offsetDays = -1)
        val yesterday = core.getDay(yesterdayStr)
        val lastWeek = core.getLastWeek()
        val lastMonth = core.getLastMonth()
        val range = core.getHistory(fromDate = yesterdayStr, toDate = SmokingCore.dayString())

        // Simpan pengaturan sekaligus sinkronkan jadwal notifikasi lokal:
        val saved = core.updateSettings(
            core.getSettings().copy(
                dailyLimitSticks = 8,
                warnPercent = 75,
                reminderEnabled = true,
                reminderTimes = listOf("09:00", "20:00")
            ),
            syncRemindersContext = applicationContext
        )

        // Notifikasi segera bila melewati/dekat batas:
        SmokingReminders(applicationContext).notifyLimitIfNeeded(s2)
    }
}
```

`SmokingPermissions.requestNeededOnFirstLaunch()` aman dipanggil berulang: hanya meminta pada pembukaan pertama (atau saat `force = true`), dan hanya untuk izin yang belum diberikan. Untuk alur Activity Result API modern, Anda juga bisa memeriksa `SmokingPermissions.missingRuntimePermissions(context)` lalu meluncurkan `ActivityResultContracts.RequestPermission()` sendiri.

---

## Status Verifikasi di Mesin Pengembangan Ini

Yang **sudah diuji nyata dan lulus** di mesin ini (macOS arm64, Blood `0.0.27`):

- `blood check` lulus, `blood lint` 0 temuan, `blood test` **15/15 lulus** (logika tanggal/kabisat/zona waktu, status batas, pack math, streak, minggu/bulan/riwayat, persistensi file nyata `TempDir`, normalisasi & validasi settings, proteksi file korup, kontrak buffer FFI, profil onboarding/kuesioner).
- Build host `cdylib` (`libsmoking_count.dylib`) + header C berhasil dan simbol `smoking_*` + `blood_thread_*` terverifikasi.
- `native/ios/SmokingCore.swift` dan `SmokingReminders.swift` lulus typecheck Swift strict, dan **uji end-to-end nyata Swift <-> Blood `.dylib` lulus semua assertion** (`scripts/test-host-bridge.sh`).
- Lapisan inti jembatan Android `sc_core_invoke` di `smoking_jni.c` diuji **end-to-end nyata** terhadap Blood `.dylib` untuk semua 9 operasi dengan `-std=c11 -Wall -Wextra -Werror` (termasuk membuktikan `+5` menambah tepat 5 batang, bukan 10). Bagian JNI (`jni.h`) juga lulus strict compile check.

Yang **belum bisa di-cross-compile di mesin ini** karena keterbatasan environment (bukan kode):

- **Binary iOS (`ios-arm64` / `ios-sim-arm64`)**: mesin hanya memiliki Command Line Tools (`error: no iphoneos SDK found; install Xcode or set BLOOD_IOS_SDK`). Jalankan `./scripts/build-ios.sh` setelah Xcode lengkap terinstal.
- **Binary Android `.so` (`android-arm64`)**: NDK belum terpasang (`error: no complete Android NDK found ... set ANDROID_NDK_HOME`). Jalankan `./scripts/build-android.sh` setelah Android NDK API 28+ terinstal. Bagian JNI menggunakan ABI JNI standar C (`JNIEnv` table) dan `smoking_count.h` hasil generate Blood.
