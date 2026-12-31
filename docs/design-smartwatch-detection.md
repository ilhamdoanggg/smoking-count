# Desain Detail: Deteksi / Tebakan Merokok, Konfirmasi User & Pengingat Just-in-Time

> **Status dokumen:** DESAIN SAJA — belum diimplementasikan ke kode produksi (`.blood` maupun wrapper native tidak diubah).
> Dasar kebutuhan: tiga pilar pada catatan pengguna (`docs/check-roko.md`: sensor gerak, biomarker pendukung, konteks aplikasi + self-report), serta jawaban keputusan pengguna:
> 1. Mendukung tiga skenario perangkat: **Apple Watch + iPhone**, **Wear OS + Android**, dan **HP saja (tanpa jam tangan)**.
> 2. Aturan pencatatan **bisa diatur user**, bisa **mendeteksi/menebak**, dengan syarat **tetap bertanya ke user: "Apakah tadi Anda merokok?"**.
> 3. Tetap **100% offline tanpa backend**; Blood menangani logika, skor, keputusan, dan file lokal atomik.

---

## Daftar Isi

1. [Keputusan Desain Utama](#1-keputusan-desain-utama)
2. [Batasan Nyata Platform & Hardware](#2-batasan-nyata-platform--hardware)
3. [Arsitektur & Pembagian Kerja Native vs Blood](#3-arsitektur--pembagian-kerja-native-vs-blood)
4. [Model Data & Format File Lokal](#4-model-data--format-file-lokal)
5. [Mesin Skor & Fusi Sinyal (Integer Eksak)](#5-mesin-skor--fusi-sinyal-integer-eksak)
6. [Mode Pencatatan & State Machine Kandidat](#6-mode-pencatatan--state-machine-kandidat)
7. [Anti-Duplikasi, Idempotensi & Konsistensi Dua File](#7-anti-duplikasi-idempotensi--konsistensi-dua-file)
8. [Habit Profile Offline & Pencegahan Feedback Loop](#8-habit-profile-offline--pencegahan-feedback-loop)
9. [Kontrak FFI C ABI Baru (10 Fungsi)](#9-kontrak-ffi-c-abi-baru-10-fungsi)
10. [Desain Lapisan Native (Sensor, ML, Biomarker, Transport)](#10-desain-lapisan-native-sensor-ml-biomarker-transport)
11. [Desain Notifikasi Just-in-Time & Tombol Jawaban](#11-desain-notifikasi-just-in-time--tombol-jawaban)
12. [Rencana Struktur File Saat Implementasi](#12-rencana-struktur-file-saat-implementasi)
13. [Rencana Pengujian, Metrik & Tahapan Rilis](#13-rencana-pengujian-metrik--tahapan-rilis)

---

## 1. Keputusan Desain Utama

1. **Sensor & ML di native, keputusan & ledger di Blood.**
   - Native (Swift/Kotlin) membaca accelerometer/gyroscope/HR, menjalankan feature extraction atau model ML on-device (Core ML / TFLite), dan mengubah hasilnya menjadi **angka skor gerak integer 0–100** plus beberapa fitur ringkas.
   - Blood menerima fitur ringkas tersebut, menggabungkannya dengan biomarker, konteks aktivitas, profil jam kebiasaan offline, dan riwayat jawaban user; lalu memutuskan apakah akan **bertanya sekarang**, **mencatat sementara lalu bertanya**, **menyimpan ke inbox tanpa notifikasi**, atau **mengabaikan**.
   - Blood yang memiliki state machine kandidat dan satu-satunya yang menulis `smoking_count.json` (jumlah batang) maupun `smoking_detection.json` (kandidat & pembelajaran).

2. **Selalu ada jalan bertanya ke user — tidak ada pencatatan otomatis diam-diam.**
   - Mode bawaan (`confirm_only`) tidak pernah menambah batang sebelum user menjawab.
   - Pada mode `auto_then_ask` (pencatatan sementara untuk skor sangat tinggi), penambahan batang sementara **selalu disertai notifikasi pertanyaan "Apakah tadi Anda merokok?"** berisi tombol batalkan satu ketuk, dan **hanya boleh terjadi bila notifikasi benar-benar dapat ditampilkan saat itu** (tidak sedang jam tenang, tidak kena cooldown, kuota notifikasi belum habis).
   - Kandidat yang tidak dijawab hingga batas waktu (`TTL`) berakhir tidak pernah dianggap "iya" untuk tujuan pembelajaran.

3. **Pisahkan file konfigurasi & kandidat dari file batang utama, tetapi gabungkan bukti idempotensi di file batang.**
   - `smoking_count.json` tetap menjadi sumber kebenaran jumlah batang harian dan `Settings`. Skema `Settings` dan `DaySummary` yang sudah dipakai Swift/Kotlin **tidak berubah sama sekali**.
   - `smoking_detection.json` menyimpan `DetectionConfig`, kandidat yang menunggu jawaban, riwayat kandidat terbatas, dan sampel pembelajaran.
   - Bukti transaksi batang (`stick_events`) disimpan di `Store` di dalam `smoking_count.json` dalam **satu penulisan atomik** bersama perubahan `DayRecord.sticks`. Ini menjamin retry dari jam/jaringan antrean tidak pernah menggandakan batang.

4. **Tiga mode operasi sesuai perangkat** (`operation_mode` / `device_source`):
   - `apple_watch_iphone`: sensor & notifikasi cepat di Watch, Blood & ledger di iPhone, terhubung via `WatchConnectivity`.
   - `wear_android`: sensor di Wear OS (atau HP Android bila sesi aktif di pegangan), Blood & ledger di HP Android sebagai sumber kebenaran, pesan kandidat/keputusan dikirim via `MessageClient` (Wearable Data Layer) dengan antrean offline.
   - `phone_only`: **tanpa** klaim deteksi gerak tangan-ke-mulut (karena HP di saku tidak bergerak mengikuti tangan ke mulut!). Mengandalkan pilar ke-3: profil jam kebiasaan offline, interval sejak batang terakhir, konteks aktivitas hemat baterai dari motion coprocessor HP (`CMMotionActivity` / `ActivityRecognition`), dan pertanyaan *self-report* just-in-time yang juga berfungsi sebagai intervensi menahan diri ("bantu saya tahan").

5. **Anti-runaway learning:** hanya jawaban "Ya" eksplisit dari user yang menjadi sampel positif (`pos`) pembelajaran. Tebakan auto-apply yang tidak dibantah tidak memperbesar kepercayaan model, sehingga false positive tidak memperkuat dirinya sendiri.

---

## 2. Batasan Nyata Platform & Hardware

Bagian ini penting agar desain tidak menjanjikan kemampuan yang memang dibatasi oleh OS atau bentuk fisik perangkat.

| Aspek | Apple Watch + iPhone | Wear OS + Android | HP saja (tanpa jam) |
|---|---|---|---|
| **Deteksi gerak tangan-ke-mulut** | **Sangat mungkin secara teknik**, tetapi akses CoreMotion kontinu di latar belakang dibatasi watchOS demi baterai. Paling andal dalam **sesi pantau aktif** yang dimulai user (mis. 30–120 menit pada jam rawan) atau jendela sampling singkat terjadwal (`WKApplicationRefreshBackgroundTask`, diatur OS, tidak presisi detik). | **Paling terbuka** di antara smartwatch: `SensorManager` (`TYPE_ACCELEROMETER` + `TYPE_GYROSCOPE`) berjalan di foreground service `health` (Android 10+/14+ mengatur tipe & izin FGS). Tetap dibatasi Doze mode dan penghemat baterai OEM (Samsung/Xiaomi/Oppo) serta menguras baterai bila 50 Hz 24 jam nonstop. | **Tidak realistis secara pasif.** HP di saku/tas tidak mengalami gerak ke mulut saat user menghisap. Akselerometer HP hanya berguna bila HP sedang digenggam atau untuk konteks kasar (`CMMotionActivity` / `ActivityRecognition`). Mode ini memakai **konteks + jam kebiasaan + self-report**, bukan skor gerak. |
| **Biomarker HR / HRV / napas** | HR real-time (~1–5 detik) tersedia andal bila ada `HKWorkoutSession` aktif; di luar itu HealthKit mengambil sampel HR berkala. HRV umumnya dari sampel HealthKit yang jarang. Laju napas (respiratory rate) di Apple Watch umumnya berupa agregat tidur, **bukan stream real-time per sesi**. | `TYPE_HEART_RATE` (izin `BODY_SENSORS`) atau **Health Services** (`PassiveMonitoringClient` untuk batch hemat baterai, `ExerciseClient` untuk HR hampir real-time saat sesi aktif). | HR di HP umumnya tidak ada tanpa aksesori; bila ada sensor kamera/PPG pihak ketiga pun butuh jari menempel — tidak praktis untuk latar belakang. Biomarker nonaktif di HP-only. |
| **Konteks aktivitas & tempat** | `CMMotionActivity` dari HP (dibaca di iPhone) memberi label `stationary`, `walking`, `running`, `automotive`, `cycling` tanpa GPS kontinu. Label tempat memakai tag teks buatan user (mis. `"kantor"`, `"rumah"`), bukan koordinat GPS mentah. | `ActivityRecognitionClient` (GMS — butuh izin `ACTIVITY_RECOGNITION` di Android 10+; bila perangkat tanpa GMS, fallback `"unknown"`) atau sensor aktivitas bawaan Wear. Label tempat berupa tag lokal user. | Paling lengkap untuk konteks non-gerak-tangan: waktu lokal, hari kerja/akhir pekan, aktivitas HP (`still`/`walking`/`automotive`), status batas harian, dan tag tempat opsional (opt-in). |

**Prinsip biomarker:** lonjakan HR (mis. +5–12 bpm) dan penurunan HRV juga terjadi saat naik tangga, kopi, stres meeting, atau berdebat. Karena itu biomarker hanya diberi **bonus kecil (maks. +10 poin)** dan **tidak pernah bisa memicu pertanyaan sendirian** tanpa sinyal gerak minimum (lihat *noise gate* di bagian 5).

**Implikasi kebijakan App Store / Play Store (wajib diperhatikan):**
- Di watchOS, menjalankan `HKWorkoutSession` terus-menerus untuk memantau kebiasaan merokok dapat menimbulkan pertanyaan review App Store (penggunaan latar belakang & kategori sesi workout) dan menyalakan indikator sesi latihan di jam. Karena itu desain menyediakan dua cara kerja resmi:
  1. **Sesi pantau opt-in** ("Pantau saya 2 jam ke depan") dengan durasi jelas dan tombol berhenti di Watch — transparan ke user dan patuh mekanisme sesi.
  2. **Sampling cerdas terjadwal pada jam rawan** dari `habit_profile` — hemat baterai, tidak mengklaim 24/7 real-time, menerima bahwa OS menentukan kapan tugas latar belakang dijalankan.
- Di Android 12+, aplikasi tidak boleh memulai Activity dari background (termasuk dari `BroadcastReceiver` balasan notifikasi), kecuali memakai `PendingIntent.getActivity` yang ditempel langsung sebagai tombol notifikasi yang ditekan user. Aturan ini dipatuhi di desain tombol notifikasi (bagian 11).

---

## 3. Arsitektur & Pembagian Kerja Native vs Blood

### 3.1 Diagram tiga topologi

**A. Apple Watch + iPhone** (Blood & file JSON hanya di iPhone — Watch tidak menyimpan ledger batang sendiri, sehingga tidak ada dua sumber kebenaran yang berbeda):

```text
[Apple Watch]                                          [iPhone]
CoreMotion 50 Hz (sesi aktif / jendela jam rawan)
  -> Bout detector (heuristik / Core ML)
  -> Gabungkan bout dalam jendela 4 menit (opsional awal)
  -> Kandidat + motion_score + gesture_bouts (+HR bila sesi aktif)
  -> Outbox lokal Watch (maks 200 item, FIFO, punya event_id UUID)
        |  WCSession.transferUserInfo (terjamin antre walau iPhone tidak reachable)
        v
                                                 SmokingCandidateBridge (Swift)
                                                   -> FFI smoking_ingest_candidate
                                                        [BLOOD CORE]
                                                        - sweep TTL + rekonsiliasi
                                                        - merge sesi & dedup event_id
                                                        - skor fusi + konteks + habit
                                                        - keputusan & state machine
                                                        - tulis atomik JSON
                                                   <- IngestResult (action, notify_user, title, body, summary)
                                                        |
                                          UNUserNotificationCenter (tombol Ya / Bukan / Ubah)
                                                        | user menekan tombol (bisa saat app tertutup)
                                                        v
                                          confirm_candidate / reject_candidate -> DaySummary baru
        ^  WCSession.updateApplicationContext (summary terbaru + pending_count)
        |
[Baca ringkasan, komplikasi Watch, tombol balas di Watch]

Catatan khusus: bila user menjawab "Ya" langsung dari notifikasi di Watch, Watch tidak mengubah file
mana pun — Watch mengirim pesan keputusan {candidate/event_id, verdict, target_sticks} ke iPhone,
dan iPhone menjalankan ingest (bila belum ada) + confirm/reject di Blood dalam satu lock.
```

**B. Wear OS + Android** (pola sama: HP Android memegang `smoking_count.json`):

```text
[Wear OS]                                              [HP Android]
SensorManager 50 Hz + FGS health (atau sesi aktif)
  -> Detector -> kandidat (event_id UUID dibuat di Wear)
  -> Opsi 1: kirim kandidat ke HP -> HP yang bertanya & menampilkan notifikasi.
  -> Opsi 2 (lebih tangguh saat HP jauh): Wear menampilkan notifikasi lokal sendiri
     ("Apakah tadi Anda merokok?") -> user menjawab di pergelangan tangan ->
     Wear menyimpan KEPUTUSAN ke outbox lokal lalu mengirim ke HP via
     Wearable MessageClient (path "/smoking_count/event").
        |                                                   |
        +--- retry otomatis sampai ACK dari HP -------------->+
                                                              v
                                              SmokingCandidateBridge (Kotlin, lock yang sama)
                                                -> ingest_candidate (+ confirm/reject bila pesan
                                                   sudah membawa keputusan user, semua idempoten)
                                                -> Blood core menulis JSON atomik di HP.
```

- Mengapa mengirim **keputusan user + data kandidat** (bukan hanya keputusan) lebih tangguh: bila paket kandidat sebelumnya hilang atau belum tiba di HP, HP tetap memiliki seluruh data kandidat (`motion_score`, `bouts`, `start_unix_sec`, `event_id`) untuk disimpan dan diberi label `confirmed`/`rejected`. Karena `event_id` idempoten, pengiriman ulang pesan yang sama tidak menambah batang dua kali.
- Blood bisa saja dikompilasi untuk dijalankan di Wear OS (`--target android-arm64` adalah ELF Linux/AArch64 Android API 28+, sedangkan Wear OS 3+ adalah API 30+), tetapi **tidak disarankan untuk MVP** karena akan memecah ledger menjadi dua file di dua perangkat dan membutuhkan sinkronisasi dua arah yang rumit.

**C. HP saja (tanpa jam):** seluruh loop berjalan di satu perangkat. Native menjadwalkan notifikasi slot jam rawan dari `smoking_sync_nudge_plan` (lihat bagian 9 & 10.3), sehingga pertanyaan tetap muncul tepat waktu walau aplikasi sudah ditutup. Saat user menekan tombol, handler native memanggil Blood (`confirm` / `reject` / `respond_urge`) dan memperbarui UI.

### 3.2 Tabel pembagian tanggung jawab

| Tugas | Native (Swift / Kotlin / C) | Blood core (`.blood`) |
|---|---|---|
| Sampling accelerometer, gyroscope, HR | Ya (di OS, frekuensi sesuai kemampuan hardware) | Tidak (tidak mengakses sensor) |
| Ekstraksi fitur jendela & inferensi ML (Core ML / TFLite) | Ya — mengeluarkan `motion_score` 0..100 & `gesture_bouts` | Tidak (menerima integer siap pakai) |
| Menghitung `hr_delta_bpm` terhadap baseline 30 menit | Ya (akses HealthKit / Health Services) | Menerima angka mentah `Option<i64>` & memberi poin bonus kecil |
| Penentuan `activity_context` (`eating`, `automotive`, `still`, dll.) | Ya (dari API OS / model lokal / tag user) | Memvalidasi daftar nilai & memberi penyesuaian skor |
| Jam lokal kejadian, tanggal kejadian, hari kerja/akhir pekan | Mengirim `start_unix_sec` + `utc_offset_minutes` kejadian | Menghitung sendiri (tidak percaya string jam dari native) |
| Pengelompokan sesi (banyak gerakan hisap -> 1 rokok), cooldown, jam tenang, kuota notifikasi harian | Meneruskan kandidat apa adanya | Ya — aturan eksak, deterministik, teruji |
| Mode pencatatan, fusi skor, habit learning, penalti penolakan | Tidak | Ya — murni integer & tersimpan lokal |
| Menulis/menambah/mengurangi batang & koreksi atomik | Tidak (hanya memanggil FFI) | Ya — `smoking_count.json` via `write_atomic` |
| Menampilkan notifikasi & menerima tap tombol | Ya (`UNUserNotificationCenter` / `NotificationManager` + `BroadcastReceiver`) | Menyediakan `title`, `body`, `candidate_id`, dan fungsi jawab yang idempoten |
| Antrean offline perangkat jam (outbox pesan belum terkirim) | Ya (maks 200 pesan, FIFO, simpan JSON + `event_id`) | Idempoten terhadap pesan yang dikirim ulang |

---

## 4. Model Data & Format File Lokal

### 4.1 Prinsip kompatibilitas skema

1. **`Settings` dan `DaySummary` tidak ditambah field apa pun.** Alasannya konkret:
   - Swift `SmokingSettings: Codable` yang disintesis compiler **tidak memakai nilai default properti** bila key JSON tidak ada (`keyNotFound` error). Menambah field ke `Settings` akan merusak decode data lama kecuali menulis custom `init(from:)`.
   - Fungsi FFI `smoking_update_settings` lama mengirim objek `Settings` lengkap; memisahkan konfigurasi deteksi ke `smoking_detection.json` membuat semua fitur lama tetap bekerja tanpa disentuh.
2. **`Store` di `smoking_count.json` (internal Blood — tidak pernah di-parse langsung oleh Swift/Kotlin) hanya bertambah field ber-default:**
   - `stick_events: Vec<StickLedgerEvent> = []` (maksimal 1000 entri terakhir)
   - `last_positive_stick_unix_sec: i64 = 0` (timestamp positif terakhir kali batang bertambah — dipakai menghitung interval untuk konteks & nudge; diperbarui di dalam transaksi yang sama dengan `DayRecord` sehingga **tanpa I/O tambahan**).
3. Format `Option<T>` pada `@derive(std.Json)` Blood sudah diverifikasi pada Blood `0.0.27`:
   - `Option<i64>` ter-encode sebagai angka biasa (`72`) atau `null`.
   - Saat decode, field yang **tidak ada** maupun bernilai **`null`** sama-sama menjadi `.None` bila properti memiliki default `= .None`.
   - Ini cocok langsung dengan `Int64?` di Swift (`decodeIfPresent`) dan `Long?` (`isNull("...")`) di Kotlin.
4. `smoking_detection.json` tidak pernah menahan perubahan jumlah batang. Aturan commit dua file (write-ahead ledger dulu, lalu rekonsiliasi) dijelaskan di bagian 7.

### 4.2 Isi `smoking_count.json` (tambahan kecil)

```blood
// Ditambahkan ke model.blood (dipakai internal oleh Store):
@derive(std.Json)
pub struct StickLedgerEvent {
    pub event_id: str                    // idempotency key (UUID kandidat / event eksternal)
    pub candidate_id: str = ""           // kandidat asal di detection.json ("" bila bukan kandidat)
    pub date: str                        // YYYY-MM-DD tanggal DayRecord yang diubah
    pub delta: i64 = 0                   // jumlah batang positif yang ditambahkan (mis. 1)
    pub source: str = "confirm"          // "auto" (auto-apply) atau "confirm" (jawaban user)
    pub reversed: bool = false           // true bila sudah dibatalkan (dikurangi kembali)
    pub applied_unix_sec: i64 = 0
}

pub struct Store {                       // field lama version/settings/records tidak berubah
    pub version: u64 = 1
    pub settings: Settings = Settings {}
    pub records: Vec<DayRecord> = []
    pub stick_events: Vec<StickLedgerEvent> = []            // BARU (default [])
    pub last_positive_stick_unix_sec: i64 = 0               // BARU (default 0)
}
```

Contoh JSON potongan setelah satu auto-apply yang kemudian dibatalkan:
```json
{
  "version": 1,
  "settings": { "pack_size": 20, "daily_limit_sticks": 10, "warn_percent": 80, "reminder_enabled": false, "reminder_times": ["09:00", "20:00"], "price_per_pack": 0 },
  "records": [ { "date": "2026-12-31", "sticks": 3, "updated_unix_sec": 1798704000 } ],
  "stick_events": [
    { "event_id": "evt_9f2c...", "candidate_id": "cand_01...", "date": "2026-12-31", "delta": 1, "source": "auto", "reversed": true, "applied_unix_sec": 1798700100 }
  ],
  "last_positive_stick_unix_sec": 1798699000
}
```

### 4.3 Isi `smoking_detection.json` (file baru, milik Blood)

```blood
@derive(std.Json)
pub struct DetectionConfig {
    pub detection_enabled: bool = false             // opt-in: default mati sampai user menyalakan
    pub record_mode: str = "confirm_only"           // "confirm_only" | "auto_then_ask" | "inbox_only"
    pub log_threshold: u64 = 35                     // di bawah ini: drop_low_score (tetap dicatat ringkas untuk diagnostik)
    pub ask_threshold: u64 = 55                     // >= ini & boleh notifikasi: bertanya sekarang
    pub auto_threshold: u64 = 80                    // >= ini & mode auto_then_ask & boleh notifikasi: auto-apply + tanya
    pub auto_sticks: u64 = 1                        // jumlah batang sementara saat auto-apply (1..5)
    pub min_motion_gate: u64 = 15                   // noise gate: motion_score di bawah ini langsung skor 0 (anti HR-only)
    pub use_biomarkers: bool = true
    pub habit_learning_enabled: bool = true
    pub learn_from_manual_taps: bool = false        // dicadangkan (v1 selalu belajar dari konfirmasi kandidat; lihat 8.1)
    pub session_merge_window_sec: u64 = 240         // 4 menit: kandidat berdekatan digabung jadi 1 sesi
    pub cooldown_sec: u64 = 180                     // jeda minimum antar notifikasi kandidat (3 menit)
    pub auto_expire_sec: u64 = 1800                 // TTL kandidat tanpa jawaban (30 menit)
    pub auto_expire_reverts: bool = false           // saat TTL habis pada auto_applied: false=pertahankan, true=tarik kembali batang sementara
    pub max_notifications_per_day: u64 = 12         // plafon notifikasi kandidat per hari lokal
    pub quiet_start: str = "22:00"                  // jam tenang (mendukung melewati tengah malam)
    pub quiet_end: str = "06:00"
    pub notify_in_quiet_hours: bool = false         // false: kandidat saat jam tenang masuk inbox, tidak berbunyi
    pub require_notification_for_auto: bool = true  // auto-apply hanya bila notifikasi bisa tampil (pertahankan true!)
    pub nudge_plan_enabled: bool = true              // dipakai HP-only / pengingat jam rawan (smoking_sync_nudge_plan)
    pub nudge_interval_min_minutes: u64 = 45        // jarak minimum antar nudge jam kebiasaan (menit)
}

@derive(std.Json)
pub struct ScoreBreakdown {
    pub motion_points: u64 = 0
    pub bio_points: u64 = 0
    pub habit_points: u64 = 0
    pub context_adjust: i64 = 0
    pub rejection_penalty: u64 = 0
    pub total: u64 = 0
}

@derive(std.Json)
pub struct Candidate {
    pub candidate_id: str                           // ID internal stabil (mis. "cand_" + hash/UUID) — dipakai tombol notifikasi
    pub event_id: str                               // idempotency key utama dari sumber pertama
    pub merged_event_ids: Vec<str> = []             // event_id lain yang tergabung ke sesi ini (untuk dedup kirim ulang)
    pub kind: str = "motion"                        // "motion" (gerak) | "habit_checkin" (jadwal jam rawan HP-only/pendamping)
    pub device_source: str = "iphone"               // "apple_watch" | "wear_os" | "iphone" | "android"
    pub date: str                                   // tanggal lokal kejadian dihitung Blood dari start_unix_sec + utc_offset_minutes kejadian
    pub hour_local: u64 = 0                         // 0..23 dihitung Blood
    pub day_type: u64 = 0                           // 0 = Senin..Jumat, 1 = Sabtu..Minggu (dihitung Blood)
    pub start_unix_sec: i64
    pub end_unix_sec: i64
    pub fire_unix_sec: i64 = 0                      // kapan pertanyaan boleh tampil (untuk habit_checkin terjadwal = waktu slot; untuk motion = end/received)
    pub received_unix_sec: i64 = 0
    pub motion_score: u64 = 0                       // 0..100 dari native (0 untuk habit_checkin)
    pub gesture_bouts: u64 = 0                      // jumlah pola angkat-tangan-hisap-turun dalam sesi
    pub hr_delta_bpm: Option<i64> = .None
    pub hrv_drop_percent: Option<u64> = .None
    pub activity_context: str = "unknown"           // "unknown"|"still"|"idle"|"walking"|"running"|"cycling"|"automotive"|"eating"|"drinking"
    pub place_tag: str = ""                          // label lokal user, maks 32 char; hanya untuk personalisasi teks (tidak menambah skor v1)
    pub minutes_since_last_stick: Option<u64> = .None
    pub breakdown: ScoreBreakdown = ScoreBreakdown {}
    pub score: u64 = 0
    pub status: str = "pending"                     // "pending" | "auto_applied" | "confirmed" | "rejected" | "reversed" | "expired" | "resisted" | "dropped_low"
    pub applied_delta: u64 = 0                      // batang yang SAAT INI masih tercatat dari kandidat ini (0 bila tidak ada)
    pub notified: bool = false
    pub answered_unix_sec: i64 = 0
    pub expires_at_unix_sec: i64 = 0
}
```

Struktur pembungkus `smoking_detection.json` dan objek input/output FFI:

```blood
@derive(std.Json)
pub struct LearnSample {
    pub date: str
    pub day_type: u64 = 0
    pub hour_local: u64 = 0
    pub activity_context: str = "unknown"
    pub kind: str = "motion"                        // "motion" atau "habit_checkin" (penalti hanya dari kind="motion")
    pub verdict: str = "pos"                        // "pos" (konfirmasi eksplisit user saja!) atau "neg" (penolakan eksplisit)
    pub ts: i64 = 0
}

@derive(std.Json)
pub struct DetectionStore {
    pub version: u64 = 1
    pub config: DetectionConfig = DetectionConfig {}
    pub candidates: Vec<Candidate> = []             // gabungan aktif & resolved; dipangkas: maks 32 pending/auto_applied & 200 resolved terbaru
    pub learned: Vec<LearnSample> = []              // maks 500 sampel terakhir
    pub notified_date: str = ""                     // YYYY-MM-DD untuk penghitung kuota harian
    pub notified_count_today: u64 = 0
    pub last_candidate_notif_unix_sec: i64 = 0      // untuk cooldown antar notifikasi
}

// Payload JSON string yang dikirim ke smoking_ingest_candidate (field tidak dikenal diabaikan decoder Blood):
@derive(std.Json)
pub struct IngestCandidate {
    pub event_id: str                               // wajib non-kosong, maks 64 byte (mis. UUID dari perangkat sumber)
    pub kind: str = "motion"                        // "motion" atau "habit_checkin"
    pub device_source: str = "apple_watch"
    pub start_unix_sec: i64
    pub end_unix_sec: i64
    pub event_utc_offset_minutes: i32 = 0           // offset zona waktu SAAT KEJADIAN (untuk date/hour_local yang benar walau telat sinkron)
    pub motion_score: u64 = 0                       // 0..100 (divalidasi <= 100)
    pub gesture_bouts: u64 = 0
    pub hr_delta_bpm: Option<i64> = .None
    pub hrv_drop_percent: Option<u64> = .None
    pub activity_context: str = "unknown"
    pub place_tag: str = ""
}
```

> **Catatan Blood:** semua struct `@derive(std.Json)` dengan `i64`/`Option<i64>` aman untuk angka negatif `hr_delta_bpm` (mis. HR justru turun `-4` bpm -> bonus HR 0, bukan error konversi ke `u64`). Karena itu `hr_delta_bpm` sengaja `i64`, bukan `u64`.

---

## 5. Mesin Skor & Fusi Sinyal (Integer Eksak)

Semua perhitungan skor di Blood memakai **bilangan bulat** (`i64` untuk operasi perantara agar bisa negatif, lalu di-*clamp* dan dikonversi ke `u64` 0..100). Tidak ada floating point lintas FFI sehingga hasil selalu deterministik dan mudah dites persis.

### 5.1 Perhitungan atribut lokal kejadian oleh Blood

Dari `start_unix_sec` dan `event_utc_offset_minutes` (milik kejadian, bukan offset HP saat ini bila user sedang bepergian):
- `local_sec = start_unix_sec + event_utc_offset_minutes * 60`
- Sisa detik dalam hari (aman untuk nilai negatif): `secs_in_day = ((local_sec % 86400) + 86400) % 86400`, maka `hour_local = secs_in_day / 3600` (0..23).
- `days_since_epoch = floor_div_day(local_sec)` (pembulatan ke bawah): bila `local_sec >= 0` maka `local_sec / 86400`, bila `local_sec < 0` maka `(local_sec - 86399) / 86400`.
- `weekday_mon0 = ((days_since_epoch + 3) % 7 + 7) % 7` (0=Senin, ..., 3=Kamis untuk 1970-01-01, ..., 6=Minggu — sudah diverifikasi: epoch 0 adalah Kamis = indeks 3).
- `day_type = 1` bila `weekday_mon0 >= 5` (Sabtu/Minggu), selain itu `0` (Senin–Jumat).
- `date` memakai helper `date_from_unix(start_unix_sec, event_utc_offset_minutes)` yang sudah ada di `src/dates.blood`.

### 5.2 Komponen skor kandidat `kind = "motion"`

1. **Noise gate gerak:** bila `motion_score < config.min_motion_gate` (default 15), maka `total = 0` seketika dan status `dropped_low` (aksi `drop_low_score`), berapa pun tinggi detak jantung. Ini mencegah aktivitas non-gerak seperti kopi/stres/naik tangga memicu pertanyaan merokok.
2. **Poin gerak dasar `M`:** `M = motion_score` (0..100). Untuk `kind = "habit_checkin"` nilai `M = 0` dan skor kandidat tidak memakai rumus gerak (lihat 5.4).
3. **Bonus biomarker `B` (0..10, hanya bila `use_biomarkers` dan `motion_score >= min_motion_gate`):**
   - Dari `hr_delta_bpm` (perubahan detak jantung terhadap baseline median 30 menit sebelum sesi, dihitung native):
     - `.None` atau `< 3`: `0`
     - `3..5`: `3`
     - `6..9`: `6`
     - `>= 10`: `8`
   - Dari `hrv_drop_percent`: `.Some(p)` dengan `p >= 15` menambah `2` (selain itu `0`).
   - `B = min(10, hr_pts + hrv_pts)`.
4. **Poin profil kebiasaan `H` (0..12, hanya bila `habit_learning_enabled`):**
   - `pos_total` = jumlah sampel `learned` dengan `verdict == "pos"`. Bila `pos_total < 5` (masa *cold start*), `H = 0` — Blood tidak berpura-pura mengenal kebiasaan user sebelum punya data.
   - `pos_h` = jumlah sampel `pos` dengan `day_type` dan `hour_local` yang sama persis dengan kandidat.
   - `ratio_x100 = pos_h * 24 * 100 / pos_total` (100 = distribusi merata per jam; 200 = jam ini 2× lebih sering dari rata-rata).
   - `H = if ratio_x100 <= 100 { 0 } else { min(12, (ratio_x100 - 100) / 25) }` (2× rata-rata -> `+4`, 3× rata-rata -> `+8`, >=5× rata-rata -> `+12` maksimal).
5. **Penyesuaian konteks `C` (`i64`, di-clamp ke `-40..+15`):**
   - Jumlah `gesture_bouts` (pola angkat tangan -> jeda di mulut -> turun): `0` -> `-15`; `1` -> `-8` (satu kali angkat tangan sangat mirip minum/garuk); `2` -> `0`; `3..4` -> `+4`; `>= 5` -> `+8` (sesi rokok umumnya 8–15 isapan selama 3–7 menit, sedangkan minum air biasanya 1–3 teguk lalu berhenti).
   - `activity_context`:
     - `"eating"`: `-25`, `"drinking"`: `-25` (dua sumber false positive terbesar).
     - `"walking"`, `"running"`, `"cycling"`: `-10` (ayunan lengan saat bergerak menambah derau).
     - `"automotive"`: `+4` (banyak orang merokok sambil berkendara, tetapi tidak terlalu besar karena gerakan memegang setir juga aktif).
     - `"still"`, `"idle"`: `+3` (duduk diam lalu tangan berulang ke mulut lebih khas).
     - `"unknown"` atau nilai lain: `0`.
   - `minutes_since_last_stick` (dihitung Blood dari `Store.last_positive_stick_unix_sec` saat ingest): bila `.Some(m)` dan `m < 15` maka tambahkan `-10` (kemungkinan gerakan sisa sesi rokok yang baru tadi).
6. **Penalti penolakan kontekstual `R` (0..25, hanya untuk `kind == "motion"` dan `habit_learning_enabled`):**
   - `neg_ctx` = jumlah sampel `learned` dengan `verdict == "neg"`, `kind == "motion"`, `ts >= now_unix_sec - 30 * 86400` (30 hari terakhir), dan `activity_context == candidate.activity_context` (hanya dihitung bila `candidate.activity_context != "unknown"`).
   - `R = min(25, neg_ctx * 8)` -> tiga kali ditolak di konteks yang sama menurunkan skor 24 poin.
   - **Plafon untuk gerak sangat kuat:** bila `motion_score >= 95`, batasi `R = min(R, 15)` agar deteksi gerak yang nyaris pasti tetap bisa diteruskan walaupun user pernah menolak di konteks itu (mis. pertama kali merokok di dalam mobil setelah sering menolak saat makan/aktivitas mobil lain).
7. **Total:**
   `raw = M + B + H + C - R` (dihitung dalam `i64`), lalu `score = clamp(raw, 0, 100)` disimpan ke `score` dan `ScoreBreakdown`.

Contoh angka konkret (konfigurasi default `log=35`, `ask=55`, `auto=80`):

| Situasi | M | B | H | C (rincian) | R | Total | Hasil default (`confirm_only`) |
|---|---:|---:|---:|---|---:|---:|---|
| Sesi di luar ruang, 6 isapan, HR +7, jam biasa (2× rata-rata) | 78 | 6 | 4 | +11 (`bouts>=5` +8, `still` +3) | 0 | **99** | `ask_now` (skor >= 55) |
| Gerak sedang, 3 isapan, konteks diam, belum ada penolakan | 60 | 0 | 0 | +7 (`bouts 3..4` +4, `still` +3) | 0 | **67** | `ask_now` |
| Saat makan siang, gerak tangan mirip hisap, HR naik sedikit karena makan | 72 | 3 | 0 | -21 (`bouts` +4, `eating` -25) | 0 | **54** | `inbox_only` (< 55, **tidak berbunyi**) |
| Gerak agak mirip di mobil, tapi user sudah 3× bilang "Bukan" untuk konteks mobil | 70 | 0 | 0 | +8 (`bouts=3` +4, `automotive` +4) | 24 | **54** | `inbox_only` |
| Denyut jantung naik 20 bpm tanpa gerak tangan mencurigakan (`motion_score=10`) | 10 | 0 (diblokir gate) | 0 | 0 | 0 | **0** | `drop_low_score` |

### 5.3 Aturan validasi & normalisasi `DetectionConfig`

Saat `smoking_update_detection_config` dipanggil, Blood menolak (mengembalikan `{"error": "..."}` tanpa mengubah file) bila:
- `record_mode` bukan salah satu dari `"confirm_only"`, `"auto_then_ask"`, `"inbox_only"`.
- `log_threshold > ask_threshold` atau `ask_threshold >= auto_threshold`, atau ada threshold `> 100` (`log_threshold` boleh `0` bila user ingin semua kandidat minimal masuk inbox).
- `auto_sticks` di luar `1..5`.
- `session_merge_window_sec` di luar `60..900` (1–15 menit), `cooldown_sec` di luar `0..3600`, `auto_expire_sec` di luar `300..86400` (5 menit–24 jam), `max_notifications_per_day` di luar `1..100`, `nudge_interval_min_minutes` di luar `15..360`, `min_motion_gate` `> 100`.
- `quiet_start` atau `quiet_end` bukan `HH:MM` valid (memakai validator `HH:MM` yang sudah ada di `dates.blood`). `quiet_start == quiet_end` berarti jam tenang nonaktif.
- `require_notification_for_auto` selalu dipertahankan `true` oleh normalisasi (field tetap ada agar eksplisit, tetapi Blood menolak mengubahnya menjadi `false` demi menjamin syarat "selalu bertanya ke user").

### 5.4 Skor untuk nudge jam kebiasaan (`kind = "habit_checkin"`, HP-only / pendamping)

- Dihasilkan oleh `smoking_sync_nudge_plan` (bukan oleh gerak tangan), sehingga `motion_score = 0` dan `gesture_bouts = 0`.
- Hanya dibuat bila `config.detection_enabled`, `config.nudge_plan_enabled`, `config.habit_learning_enabled`, dan sampel `learned` ber-`verdict == "pos"` sudah `>= 5` (matang untuk mengenal jam kebiasaan; sebelum itu fitur pengingat harian `reminder_times` yang sudah ada tetap berjalan seperti biasa).
- Kandidat jam untuk hari berjalan/di depan: menit dipilih dari median menit sampel `pos` pada `(day_type, hour_local)` yang dibulatkan ke kelipatan 5 menit terdekat (fallback `:15`).
- `score` informasi slot: `min(100, 30 + H * 5)` (digunakan untuk memprioritaskan slot terbaik bila melebihi sisa kuota `max_notifications_per_day`).
- Slot tidak dibuat bila: berada di jam tenang (kecuali `notify_in_quiet_hours`), berjarak `< 15` menit dari salah satu `reminder_times` harian (supaya tidak berbarengan dengan pengingat yang sudah ada), berjarak `< nudge_interval_min_minutes` dari slot nudge lain, atau waktu slotnya sudah lewat (`fire_unix_sec < now_unix_sec`).
- `event_id` kandidat nudge dibuat deterministik: `"nudge_" + date + "_" + HHMM` sehingga memanggil `smoking_sync_nudge_plan` berulang kali (mis. setiap buka aplikasi) tidak pernah menggandakan kandidat maupun jadwal notifikasi.

---

## 6. Mode Pencatatan & State Machine Kandidat

### 6.1 Kondisi "boleh mengirim notifikasi sekarang" (`can_notify_now`)

Blood menghitung boolean `can_notify_now` secara eksak:
- `config.detection_enabled == true` (bila mati, `smoking_ingest_candidate` mengembalikan `action = "drop_detection_disabled"` tanpa menyimpan kandidat dan tanpa mengubah batang).
- Tidak sedang jam tenang, atau `config.notify_in_quiet_hours == true`. (Definisi jam tenang dengan `quiet_start`..`quiet_end`: bila `quiet_start < quiet_end` (mis. `12:00`–`14:00`), jam lokal `t` berada di dalamnya bila `quiet_start <= t && t < quiet_end`; bila `quiet_start > quiet_end` (melewati tengah malam, mis. `22:00`–`06:00`), maka `t >= quiet_start || t < quiet_end`. Perbandingan memakai menit-dari-tengah-malam `HH*60 + MM`.) `now_unix_sec` dikonversi ke menit lokal memakai `utc_offset_minutes` parameter FFI saat itu.
- `now_unix_sec - last_candidate_notif_unix_sec >= cooldown_sec` (atau `last_candidate_notif_unix_sec == 0`).
- Kuota harian belum habis: bila `notified_date != today_local(now)` maka penghitung direset ke `0` terlebih dahulu, lalu syaratnya `notified_count_today < max_notifications_per_day`.

### 6.2 Tabel keputusan ingest (`IngestResult.action`)

Untuk `kind = "motion"` yang **tidak** terkena merge ke sesi lama dan **tidak** terkena dedup `event_id`:

| Mode `record_mode` | Syarat skor | Bila `can_notify_now` (dan untuk auto juga `!require_notification_for_auto` — selalu true) | Bila tidak boleh notifikasi |
|---|---|---|---|
| `confirm_only` | `score >= ask_threshold` | `action = "ask_now"`, status `pending`, `applied_delta = 0`, `notify_user = true`, kirim pertanyaan. | Bila `score >= log_threshold`: `action = "inbox_only"`, status `pending`, `notified = false`, `notify_user = false`. Bila `score < log_threshold`: `dropped_low`. |
| `confirm_only` | `log_threshold <= score < ask_threshold` | `action = "inbox_only"`, status `pending`, `notified = false`, `notify_user = false`. | Sama (`inbox_only`). |
| `auto_then_ask` | `score >= auto_threshold` | **Auto-apply sementara**: tambah `auto_sticks` ke `DayRecord` + tulis `stick_events(source="auto")`, status `auto_applied`, `applied_delta = auto_sticks`, `notified = true`, `action = "auto_then_ask"`, `notify_user = true` — **tetap bertanya "Apakah tadi Anda merokok?"** dengan tombol batalkan. | **Tidak auto-apply diam-diam**: turun menjadi `inbox_only` (status `pending`, `applied_delta = 0`, `notify_user = false`). |
| `auto_then_ask` | `ask_threshold <= score < auto_threshold` | Sama seperti `confirm_only`: `ask_now` (bertanya dulu, belum menambah batang). | `inbox_only`. |
| `inbox_only` | `log_threshold <= score < ask_threshold` maupun `score >= ask_threshold` | Selalu `inbox_only` (`notify_user = false`), tidak pernah auto-apply. | Sama. |
| Semua mode | `score < log_threshold` (atau kena noise gate) | `action = "drop_low_score"`, kandidat disimpan ringkas berstatus `dropped_low` (`applied_delta = 0`, `notify_user = false`) untuk halaman diagnostik, lalu bisa dipangkas. | Sama. |

Setiap kali `notify_user == true` dikeluarkan, Blood sekaligus memperbarui `last_candidate_notif_unix_sec = now_unix_sec`, menaikkan `notified_count_today`, mengeset `candidate.notified = true`, dan mengisi `title` serta `body` berbahasa Indonesia pada `IngestResult`.

### 6.3 Pengelompokan sesi (`session_merge`) — mencegah 1 batang jadi 10 pertanyaan

Satu batang rokok menghasilkan banyak gerakan tangan-ke-mulut selama beberapa menit. Agar pengguna tidak ditanya berulang kali untuk satu batang yang sama, Blood melakukan pengelompokan lapis kedua (di samping pengelompokan jendela di native):

1. Pencarian kandidat pasangan: cari kandidat `c` di `candidates` dengan syarat:
   - `c.kind == "motion"` dan `incoming.kind == "motion"`;
   - `c.event_id != incoming.event_id` dan `incoming.event_id` belum ada di `c.merged_event_ids`;
   - `c.status` salah satu dari `"pending"`, `"auto_applied"`, `"rejected"`, `"reversed"`;
   - rentang waktu beririsan (`max(c.start, in.start) <= min(c.end, in.end)`) ATAU jarak antar ujung waktu `abs(c.end_unix_sec - incoming.end_unix_sec) <= config.session_merge_window_sec`.
   - Pilih kandidat non-terminal (`pending`/`auto_applied`) paling baru bila ada; bila tidak ada, pilih kandidat `rejected`/`reversed` yang terbaru.
2. Bila pasangan adalah `pending` atau `auto_applied` (sesi yang sama masih berlangsung / belum dijawab):
   - Perbarui kumulatif: `c.end_unix_sec = max(c.end_unix_sec, in.end_unix_sec)`, `c.gesture_bouts = max(c.gesture_bouts, in.gesture_bouts)`, `c.motion_score = max(c.motion_score, in.motion_score)` (kontrak: native mengirim skor/bouts kumulatif terbaik sesi itu; pengambilan `max` juga membuat kirim-ulang idempoten). Perpanjang batas waktu jawab menjadi `expires_at_unix_sec = max(c.expires_at_unix_sec, in.end_unix_sec + config.auto_expire_sec)` selama kandidat belum dijawab agar TTL dihitung sejak aktivitas terakhir.
   - Hitung ulang skor `c` dengan fitur yang diperbarui (bio/habit/context/penalti diperbarui sesuai nilai maksimum/incoming terbaru — aturan eksak: `motion_score`, `gesture_bouts` pakai `max`; `hr_delta_bpm` pakai nilai `max` bila dua-duanya ada; `activity_context` pakai `incoming` bila bukan `"unknown"`, selain itu tetap milik `c`).
   - Tambahkan `incoming.event_id` ke `c.merged_event_ids` (batasi maks 32 ID per kandidat agar `candidates` tidak membengkak).
   - `action = "merged_into_session"`.
   - **Aturan notifikasi ulang saat merge:**
     - Bila `c.notified == false` (sebelumnya skor rendah sehingga hanya masuk inbox) DAN skor baru kini `>= ask_threshold` DAN `can_notify_now` dan mode bukan `inbox_only`: kandidat boleh **naik kelas menjadi `ask_now`** (`notify_user = true`, `c.notified = true`) — karena user memang **belum pernah** diberi notifikasi untuk sesi ini! Contoh: 1× angkat tangan skor 42 masuk inbox; 2 menit kemudian total 6 isapan skor naik jadi 88 -> baru muncul satu notifikasi pertanyaan.
     - Bila `c.notified == true` ATAU `c.status == "auto_applied"`: `notify_user = false` (tidak berbunyi kedua kali untuk sesi yang sama; `applied_delta` pada `auto_applied` **tidak** ditambah lagi).
3. Bila pasangan berstatus `rejected` atau `reversed` (user barusan secara eksplisit bilang "Bukan" / membatalkan sesi tersebut):
   - `action = "drop_duplicate_session"`, `notify_user = false`, batang tidak berubah, tidak ada kandidat baru (cukup catat `incoming.event_id` ke `merged_event_ids` pasangan untuk dedup cepat).
4. Bila tidak ada pasangan, tetapi `incoming.event_id` (atau ada di `merged_event_ids` mana pun) sudah pernah tersimpan di `candidates`:
   - Ini adalah **pengiriman ulang pesan yang sama** (mis. retry `transferUserInfo` / `MessageClient`):
     - Bila kandidat tersebut masih non-terminal (`pending`/`auto_applied`): perbarui kumulatif seperti aturan merge (untuk pesan identik hasilnya identik), kembalikan `action = "duplicate_event"` dengan state kandidat terkini dan `notify_user = false` (kecuali pengecualian naik kelas di atas bila memang sebelumnya belum pernah dinotifikasi dan kini memenuhi syarat).
     - Bila kandidat sudah terminal: kembalikan `action = "duplicate_event"`, `notify_user = false`, tanpa mengubah batang maupun status. Ini yang membuat pengiriman ulang antrean Watch/Android 100% aman.

### 6.4 Tabel transisi state machine (`confirm`, `reject`, `respond_urge`, TTL sweep)

Semua fungsi mutasi di bawah ini pertama-tama menjalankan *sweep TTL internal* (memproses kandidat non-terminal yang `now_unix_sec > expires_at_unix_sec` dan `fire_unix_sec <= now_unix_sec`) lalu melakukan *rekonsiliasi* (bagian 7.3) sebelum memproses permintaan user. Dengan begitu status kandidat selalu segar walau user baru membuka aplikasi 2 jam kemudian.

| Status saat ini | `confirm_candidate` (`target_sticks` 1..100) | `reject_candidate` | `respond_urge` (`choice` 0 atau 1) | Saat TTL habis (`sweep`) |
|---|---|---|---|---|
| `pending` (`kind="motion"` atau `"habit_checkin"`) | Tambahkan `target_sticks` ke `DayRecord[c.date]` (atau `sticks_today`? Tetap ke `c.date` agar koreksi malam hari tidak salah tanggal!), tulis `stick_events(source="confirm", delta=target_sticks)`, `applied_delta = target_sticks`, status -> `confirmed`, catat `answered_unix_sec`. Tambah sampel `pos` ke `learned` (termasuk untuk `habit_checkin` yang dijawab "Tadi merokok"). | Batang tidak berubah, `applied_delta = 0`, status -> `rejected`. Tambah sampel `neg` ke `learned` **hanya bila `kind == "motion"`** (penolakan nudge jadwal tidak merusak skor gerak). | Hanya valid untuk `kind="habit_checkin"`:<br>• `choice == 1` ("Sedang ingin, saya tahan"): batang tetap, status -> `resisted`, tidak menambah `pos`/`neg` di `learned` (ini godaan yang berhasil ditahan, bukan deteksi salah!), mengembalikan pesan pujian + `follow_up_after_sec` (300).<br>• `choice == 0` ("Tidak"): batang tetap, status -> `rejected` tanpa sampel `neg` (karena bukan deteksi gerak). | Status -> `expired`, `applied_delta = 0`, batang tidak berubah, **tanpa** sampel `learned` (tidak dijawab ≠ salah). |
| `auto_applied` (selalu `kind="motion"`) | Hitung selisih `diff = target_sticks - applied_delta`. Terapkan `diff` ke `DayRecord[c.date]` (floor 0 pada total harian), perbarui entri `stick_events` (`delta = target_sticks`) atau tulis penyesuaian atomik, `applied_delta = target_sticks`, status -> `confirmed`. Tambah sampel `pos` ke `learned`. | Kurangi `DayRecord[c.date]` sebesar `applied_delta` (batas bawah 0), tandai `stick_events` terkait `reversed = true`, `applied_delta = 0`, status -> `reversed`, tambah sampel `neg` ke `learned`. | Error: `"kandidat gerak tidak memiliki aksi tahan diri; gunakan jawaban konfirmasi atau tolak"`. | Bila `auto_expire_reverts == false`: status -> `expired`, `applied_delta` **dipertahankan** (batang tetap tercatat), tanpa `learned`.<br>Bila `auto_expire_reverts == true`: kurangi `applied_delta` seperti reject, `applied_delta = 0`, `stick_events.reversed = true`, status -> `expired`, **tanpa** sampel `neg` (karena bukan penolakan user). |
| Terminal (`confirmed`, `rejected`, `reversed`, `expired`, `resisted`, `dropped_low`) | Idempoten bila status `confirmed` dan `target_sticks == applied_delta` (mengembalikan state sukses tanpa mengubah apa pun). Selain itu kembalikan `{"error": "kandidat sudah selesai diproses; gunakan koreksi manual (tambah/kurangi batang) bila perlu mengubah catatan"}`. | Idempoten bila status sudah `rejected` atau `reversed` (sukses tanpa perubahan). Bila `expired` dan `applied_delta == 0`: juga idempoten sukses. Bila `confirmed`: error Indonesia yang menyarankan koreksi manual. | Idempoten bila sudah `resisted`. Selain itu error `"kandidat sudah selesai diproses"`. | Tidak melakukan apa-apa. |

**Catatan tombol "Ya" pada notifikasi `auto_applied`:** tombol positif harus mengirim `target_sticks` sama dengan `applied_delta` yang sedang berlaku pada kandidat saat tombol dibuat (biasanya `1`, atau `auto_sticks` dari config). Karena native tidak menyimpan `applied_delta` di dalam tombol secara buta, handler native boleh mengambil `target_sticks` dari nilai default `1` — namun agar 100% bebas galat bila user mengubah `auto_sticks` menjadi `2`, disarankan handler memanggil `confirm_candidate` dengan `target_sticks` dari `UserDefaults`/cache lokal kandidat terakhir, **atau** mengirim `target_sticks = 0` yang didefinisikan Blood sebagai **arti khusus: "pakai jumlah yang sedang tercatat pada kandidat (`applied_delta` bila > 0, selain itu 1)"**.
- Keputusan desain final: **`target_sticks == 0` adalah nilai khusus sah** dengan arti `"pertahankan jumlah kandidat saat ini (applied_delta bila auto_applied, atau 1 bila pending)"`; nilai valid lain adalah `1..100`. Aturan ini sangat memudahkan tombol `"Ya"` satu ketuk tanpa perlu query dulu.

---

## 7. Anti-Duplikasi, Idempotensi & Konsistensi Dua File

### 7.1 Empat lapis perlindungan dari batang dobel / pertanyaan dobel

1. **Dedup `event_id` global di kandidat:** `smoking_ingest_candidate` memeriksa `incoming.event_id` terhadap `c.event_id` dan seluruh `c.merged_event_ids` di `smoking_detection.json` sebelum membuat kandidat baru. Pengiriman ulang pesan dari antrean Watch/Android selalu mendapat `action = "duplicate_event"` (atau `"merged_into_session"`) tanpa menambah batang dan tanpa notifikasi baru.
2. **Dedup `event_id` di ledger batang (`stick_events` di `smoking_count.json`):** saat `confirm_candidate` akan menambah batang, Blood memeriksa apakah `stick_events` sudah memiliki entri dengan `candidate_id == c.candidate_id` (atau `event_id == c.event_id`):
   - Ada dan `reversed == false`: batang sudah tercatat -> tidak menambah lagi; hanya memastikan status kandidat selaras lalu mengembalikan `DaySummary` saat ini.
   - Ada dan `reversed == true`: batang pernah tercatat lalu **sudah dibatalkan user** -> tidak menambah kembali (mencegah paket retry lama menghidupkan ulang batang yang sudah dibatalkan).
3. **Satu penulisan atomik untuk perubahan batang + bukti idempotensinya:** perubahan `DayRecord.sticks`, penambahan/pembaruan `stick_events`, dan pembaruan `last_positive_stick_unix_sec` selalu disimpan bersama dalam satu panggilan `save_store` (`write_atomic` ke `smoking_count.json`). Tidak mungkin batang bertambah tetapi tanda `stick_events` hilang akibat crash di tengah jalan.
4. **`candidate_id` deterministik:** Blood membuat `candidate_id = "cand_" + incoming.event_id` (`event_id` wajib unik per sesi dari sumber, maks 64 byte). Untuk kandidat terjadwal HP-only, `event_id = "nudge_" + date + "_" + HHMM` sehingga `candidate_id` juga deterministik. Karena ID deterministik dan fungsi aksi idempoten, tombol notifikasi yang ditekan dua kali (atau handler dijalankan ulang OS) tidak pernah menggandakan efek.

### 7.2 Aturan commit dua file (urutan ketat: baca keduanya -> tulis ledger -> tulis detection)

Dua file JSON tidak bisa di-rename secara atomik bersamaan oleh OS, maka dipakai pola **write-ahead ledger + rekonsiliasi saat baca**:

1. **Baca dan validasi kedua file terlebih dahulu** (`load_store` untuk `smoking_count.json`, `load_detection` untuk `smoking_detection.json`) **sebelum menulis satu byte pun ke file mana pun**.
   - Keduanya mengikuti kontrak `store.blood` yang sudah ada: penulisan atomik via `std.sys.Fs.write_atomic`, folder dibuat dengan `make_dir_all`, dan **file korup atau gagal dibaca tidak pernah ditimpa** — fungsi mengembalikan `{"error": "..."}` berbahasa Indonesia.
   - Dengan validasi di awal, tidak mungkin kondisi `smoking_count.json` sudah terlanjur bertambah padahal ternyata `smoking_detection.json` korup.
2. Jalankan sweep TTL + rekonsiliasi di memori.
3. Bila perubahan menyentuh batang (`confirm`, `reject` pada `auto_applied`, `auto_applied` ingest, TTL revert): **tulis `smoking_count.json` lebih dulu** via `save_store`.
   - Bila `save_store` gagal (`IoError`): langsung kembalikan `{"error": "gagal menyimpan data ke file lokal"}` dan **jangan tulis `smoking_detection.json`**. Dengan demikian status kandidat di disk tetap lama (belum dikonfirmasi) dan sinkron dengan batang yang memang belum berubah. User bisa menekan tombol lagi dengan aman.
4. Setelah `save_store` sukses (atau bila langkah ini memang tidak mengubah batang), **tulis `smoking_detection.json`** via `save_detection`.
   - Bila `save_detection` gagal setelah batang terlanjur berubah: **batang yang sudah tersimpan tidak dibatalkan dan tidak ditambah ulang.** Fungsi tetap mengembalikan `DaySummary` yang benar (objek sukses, bukan error), ditambah pesan pada field informasi (mis. `message` menyertakan catatan bahwa status kandidat akan diselaraskan otomatis saat aplikasi dibuka berikutnya). Pada pembacaan/mutasi berikutnya langkah rekonsiliasi (7.3) memperbaiki status kandidat sesuai isi `stick_events`.

> Keuntungan urutan ini: sumber kebenaran jumlah batang (`smoking_count.json`) selalu benar; file kedua (`smoking_detection.json`) hanyalah state UI/alur yang dapat dipulihkan dari bukti di `stick_events`.

### 7.3 Rekonsiliasi status kandidat terhadap `stick_events`

Setiap kali kedua file berhasil dimuat di dalam fungsi mutasi maupun `smoking_sweep_candidates` (dan disarankan juga dipakai sebagai pandangan read di native), Blood menyelaraskan kandidat `c` dengan entri ledger `e` yang memiliki `e.candidate_id == c.candidate_id` (atau `e.event_id == c.event_id`):

| Kondisi yang ditemukan | Makna (biasanya akibat crash tepat di antara dua `write_atomic`) | Perbaikan di memori |
|---|---|---|
| `c.status == "pending"` tetapi ada `e` aktif (`!e.reversed`) | Penulisan batang berhasil, penulisan status kandidat belum sempat | Pulihkan `c.status = "auto_applied"` bila `e.source == "auto"` atau `"confirmed"` bila `e.source == "confirm"`, dan `c.applied_delta = e.delta`. |
| `c.status` terminal (`confirmed`/`reversed`) tetapi `e` tidak cocok (mis. `c.status == "confirmed"` padahal `e.reversed == true`) | Ledger lebih baru daripada catatan status | Ikuti ledger: bila `e.reversed` maka `c.status = "reversed"`, `c.applied_delta = 0`; bila tidak, `c.applied_delta = e.delta`. |
| `c.status == "auto_applied"` tetapi tidak ada `e` aktif | Ledger belum/tidak berisi batang tersebut | Kembalikan `c` ke `pending` dengan `applied_delta = 0` (bila sudah lewat TTL -> `expired`). |

### 7.4 Interaksi dengan ketukan manual (`add_sticks` / `set_sticks`)

- `mutate_day` di `src/ffi.blood` (yang dipakai `smoking_add_sticks` dan `smoking_set_sticks`) diperbarui sedikit: setiap kali `next_sticks > cur` (batang bertambah), set `s.last_positive_stick_unix_sec = now_unix_sec` pada `Store` yang memang sudah akan disimpan. Tidak ada file tambahan yang disentuh sehingga tap manual tetap cepat.
- Bila user menekan tombol undo manual (`-1`) **setelah** kandidat auto-apply `+1`, lalu kemudian menekan "Bukan" pada notifikasi lama:
  - Aturan eksak tetap berlaku satu kali: `reject` pada `auto_applied` mengurangi `DayRecord.sticks` sebesar `c.applied_delta` dengan **batas bawah 0** (`next = max(0, cur - c.applied_delta)`) dan hanya bila kandidat masih berstatus `auto_applied` (belum pernah `reversed`).
  - Contoh: awal 5 batang -> auto-apply jadi 6 -> user tap undo manual jadi 5 -> user tekan "Bukan, hapus" -> `max(0, 5 - 1) = 4`? **Perhatian:** di sinilah potensi pengurangan berlebih karena user sudah meng-undo manual! Untuk menghindarinya:
    - **Solusi desain:** saat `mutate_day` melakukan pengurangan manual (`next_sticks < cur`, mis. undo `-1` atau `set_sticks` menurunkan angka), Blood juga menandai kandidat `auto_applied` milik hari itu yang belum dijawab untuk ikut berkurang proporsional (atau yang paling sederhana & transparan: kurangi `applied_delta` kandidat `auto_applied` aktif di hari itu terlebih dahulu, mengubah statusnya menjadi `reversed` bila sisa `applied_delta` menjadi `0`, dan **jangan menambah sampel `neg`** karena undo manual bisa berarti koreksi jumlah, bukan penolakan tebakan).
    - Dengan aturan itu, contoh di atas menjadi: awal 5 -> auto-apply jadi 6 (`applied_delta` kandidat = 1) -> user tap undo manual `-1` -> total jadi **5**, kandidat otomatis ditutup `reversed` dengan `applied_delta = 0` -> ketika notifikasi lama kemudian diketuk "Bukan", kandidat sudah terminal `reversed` sehingga **idempoten (0 pengurangan lagi)** dan total tetap **5**!
    - Karena penutupan kandidat `auto_applied` ini terjadi di `smoking_count.json` vs `smoking_detection.json` dua file, `mutate_day` tidak perlu menulis `smoking_detection.json` secara sinkron — cukup **rekonsiliasi berbasis total batang**! Bagaimana rekonsiliasi mengetahuinya tanpa file kedua? Simpan di `StickLedgerEvent` field `reversed` dan cek kecocokan pada `Store`: tambahkan logika kecil di `mutate_day` yang **juga** menulis pembaruan status kandidat? Itu menambah I/O pada tap biasa.
    - Alternatif paling sederhana tanpa I/O tambahan di tap biasa: di `mutate_day` saat pengurangan manual, untuk setiap `StickLedgerEvent` aktif (`!reversed`) pada tanggal tersebut, kurangi `e.delta` terlebih dahulu untuk menyerap pengurangan manual dan set `reversed = true` bila `e.delta` tersisa `0` (semua di dalam `Store` / `smoking_count.json`!). Lalu di fungsi rekonsiliasi kandidat: jika `c.status == "auto_applied"` tetapi seluruh `stick_events` milik `c.candidate_id` sudah `reversed == true` (atau `sum(e.delta) == 0`), maka status kandidat diselaraskan menjadi `reversed` dengan `applied_delta = 0`!
    - Hasilnya: tap undo manual tetap **satu penulisan atomik ke `smoking_count.json` saja**, menyerap pengurangan dari kandidat auto-apply aktif lebih dulu, dan penekanan tombol lama pada notifikasi menjadi no-op idempoten. Tidak ada batang yang terkurangi dua kali. Ini aturan final yang dipakai desain.

---

## 8. Habit Profile Offline & Pencegahan Feedback Loop

### 8.1 Sumber data belajar (`learned` di `smoking_detection.json`)

Maksimal **500 sampel terakhir** (FIFO berdasarkan `ts` saat melebihi 500), dipakai ulang untuk menghitung skor secara *on-demand* — tidak ada penghitung terpisah yang bisa basi saat koreksi terjadi.

| Peristiwa | Sampel di `learned` | Alasan |
|---|---|---|
| `confirm_candidate` pada kandidat `pending` (user menekan "Ya, 1 batang" / memilih jumlah) | `pos` (`kind` mengikuti kandidat) | Konfirmasi eksplisit user — ground truth terbaik. |
| `confirm_candidate` pada kandidat `auto_applied` (user menekan "Ya, memang merokok") | `pos` (`kind = "motion"`) | Tebakan yang **dikuatkan eksplisit** oleh user. |
| `auto_applied` dibiarkan lewat TTL (`expired` dengan `applied_delta` tetap tercatat) | **Tidak ada sampel `pos`** | User mungkin hanya tidak melihat HP; jangan dianggap pengakuan. |
| `reject_candidate` pada `pending` (`kind="motion"`) atau `auto_applied` (`reversed`) | `neg` (`kind="motion"`) | Umpan balik salah tebak gerak -> menaikkan `R` untuk konteks serupa. |
| `reject_candidate` / `respond_urge(choice=0)` pada `kind="habit_checkin"` | **Tidak ada sampel `neg`** | Nudge jadwal memang berbasis jam, bukan prediksi gerak; "tidak merokok saat itu" bukan berarti jam kebiasaan salah selamanya. |
| `respond_urge(choice=1)` ("sedang ingin, saya tahan") -> status `resisted` | **Tidak ada `pos`/`neg`** (dicatat hanya sebagai status kandidat untuk statistik keberhasilan menahan diri di UI) | Memisahkan keberhasilan menahan diri dari data pelatihan tebakan gerak. |
| TTL habis tanpa jawaban (`pending` -> `expired`) | **Tidak ada sampel** | Tidak ada informasi. |
| Tap manual harian (`smoking_add_sticks` / `set_sticks`) | **Tidak menambah `learned` di v1** (`learn_from_manual_taps` default `false` dan dicadangkan untuk fase lanjut) | (1) Tap manual sering merupakan koreksi jumlah ke belakang sehingga jam tap ≠ jam merokok. (2) FFI `smoking_add_sticks` lama tidak menerima `utc_offset_minutes`, sehingga jam lokal tap tidak bisa dihitung akurat tanpa mengubah kontrak FFI lama. |

**Prinsip anti-runaway:** karena `pos` hanya lahir dari tombol konfirmasi eksplisit user, sistem tidak akan pernah mengalami lingkaran setan "menebak -> mencatat otomatis -> belajar dari catatan otomatisnya sendiri -> makin sering menebak". Skor jam kebiasaan (`H`) hanya tumbuh dari kebiasaan yang diakui user.

### 8.2 Statistik yang diturunkan dari `learned` + `Store`

- `habit_points` (`H`) dan `rejection_penalty` (`R`): sesuai rumus bagian 5.2, seluruhnya dihitung dengan memindai maksimal 500 elemen `learned` — kompleksitas O(500), selesai dalam mikrodetik, tanpa cache yang bisa tidak sinkron.
- `minutes_since_last_stick` (diisi ke field `Candidate` saat ingest untuk audit & transparansi di UI): dihitung dari `Store.last_positive_stick_unix_sec` bila `> 0` dan `<= now_unix_sec`: `(now_unix_sec - last_positive_stick_unix_sec) / 60`, bila lebih besar dari `10080` (7 hari) tetap disimpan apa adanya (atau dibatasi `10080` — dipilih batas `10080` menit agar rapi). Bila `last_positive_stick_unix_sec == 0`, nilainya `.None`.
- `follow_up_after_sec` untuk `respond_urge(choice=1)`: tetap `300` detik (5 menit — teknik *urge surfing* menunggu gelombang keinginan merokok lewat). Native menjadwalkan satu notifikasi pengingat tenang 5 menit kemudian (maksimal 1 follow-up per kandidat, tidak berulang).
- `smoking_reset_habit_profile(dir, out)`:
  - Mengosongkan `learned` (kembali ke keadaan *cold start* — skor `H` dan `R` otomatis netral).
  - Tidak mengubah `DayRecord`, `stick_events`, `Settings`, maupun kandidat non-terminal (`pending`/`auto_applied`) yang masih mengikat batang atau notifikasi aktif — jadi tombol pada notifikasi yang sudah terlanjur tampil tetap berfungsi dengan benar.
  - Boleh ikut memangkas kandidat yang sudah terminal lama? Tidak perlu — biarkan pruning berkala yang mengurus `candidates` (maks 200 status terminal terbaru) agar perilaku reset mudah diprediksi.

### 8.3 Pruning `candidates` agar file tetap kecil

Setiap akhir mutasi yang menyentuh `DetectionStore`:
- Pisahkan `candidates` menjadi dua kelompok dengan mempertahankan urutan waktu:
  1. **Non-terminal** (`pending`, `auto_applied`):
     - Kandidat `auto_applied` dengan `applied_delta > 0` **tidak pernah dibuang** (walaupun jumlahnya banyak) sebelum diselesaikan atau melewati sweep TTL, karena masih mengikat batang.
     - Sisa non-terminal (`pending` atau `auto_applied` ber-`applied_delta == 0`) dibatasi maksimal **32 terbaru**; bila melebihi 32, yang tertua diubah statusnya menjadi `expired` (dengan `applied_delta = 0`) lalu masuk kelompok terminal.
  2. **Terminal** (`confirmed`, `rejected`, `reversed`, `expired`, `resisted`, `dropped_low`): simpan **maksimal 200 terbaru** (berdasarkan `start_unix_sec` / `answered_unix_sec`), sisanya dihapus dari array.
- Dengan batas ini, ukuran `smoking_detection.json` terkendali (ratusan KB kecil) dan waktu baca/tulis tetap milidetik.

---

## 9. Kontrak FFI C ABI Baru (10 Fungsi)

### 9.1 Aturan umum (sama dengan 9 FFI yang sudah ada)

- Namespace `smoking_count`, ditempatkan di file baru `src/ffi_detection.blood`, dibungkus `provide { std.sys.SystemFs } { ... }`, dan semua kesalahan `IoError`/`json.Bad`/`Malformed` ditangkap menjadi JSON `{"error": "pesan Indonesia"}`.
- String masukan berbentuk slice `[u8]` UTF-8; keluaran ditulis ke `mut out: [u8]` dan mengembalikan panjang byte `u64` (`emit_str` yang sudah ada dapat dipakai ulang karena satu namespace/package).
- **Fungsi baca murni** (two-pass `(NULL, 0)` lalu buffer boleh): `smoking_get_detection_config` dan `smoking_list_candidates`.
- **Semua fungsi lain bersifat MUTASI -> WAJIB dipanggil SATU KALI** dengan buffer besar **64 KiB (`65536` byte)**, tidak boleh pola two-pass (akan mengeksekusi aksi dua kali). Komentar peringatan eksplisit ditulis di doc comment setiap fungsi persis seperti `ffi.blood` saat ini.
- Semua fungsi yang menerima `request_json` / `options_json` menerima string JSON objek. Khusus `options_json` boleh berupa string kosong `""` yang diperlakukan sebagai `{}` (memakai default).

### 9.2 Struktur respons JSON tambahan

```blood
@derive(std.Json)
pub struct IngestResult {
    pub action: str                                  // "ask_now" | "auto_then_ask" | "inbox_only" | "merged_into_session" | "drop_low_score" | "drop_duplicate_session" | "duplicate_event" | "drop_detection_disabled"
    pub candidate_id: str = ""
    pub event_id: str = ""
    pub score: u64 = 0
    pub notify_user: bool = false
    pub title: str = ""
    pub body: str = ""
    pub applied_delta: u64 = 0
    pub candidate_status: str = ""
    pub summary: DaySummary                          // ringkasan hari LOKAL saat ini (tanggal dari now_unix_sec + utc_offset_minutes FFI)
}

@derive(std.Json)
pub struct CandidateRequest {
    pub candidate_id: str
    pub target_sticks: u64 = 0                       // 0 = pertahankan applied_delta (bila auto_applied >0) atau 1 (bila pending); selain itu 1..100
}

@derive(std.Json)
pub struct RejectRequest {
    pub candidate_id: str
}

@derive(std.Json)
pub struct UrgeRequest {
    pub candidate_id: str
    pub choice: u64 = 0                              // 1 = "sedang ingin, saya tahan"; 0 = "tidak merokok / tidak ingin"
}

@derive(std.Json)
pub struct CandidateActionResponse {
    pub candidate_id: str
    pub status: str
    pub changed: bool = false                        // true bila panggilan ini benar-benar mengubah state/batang (false bila idempoten repeat)
    pub message: str = ""                            // penjelasan singkat Indonesia untuk toast/UI
    pub summary: DaySummary
}

@derive(std.Json)
pub struct CandidateListOptions {
    pub include_resolved: bool = false               // false: hanya kandidat yang masih bisa dijawab (pending/auto_applied)
    pub limit: u64 = 50                              // 1..200
}

@derive(std.Json)
pub struct SweepResult {
    pub changed: bool = false
    pub expired_count: u64 = 0
    pub reverted_sticks: u64 = 0
    pub summary: DaySummary
    pub pending: Vec<Candidate> = []                 // hanya kandidat aktif yang sudah waktunya tampil (fire_unix_sec <= now), urut terbaru dulu
}

@derive(std.Json)
pub struct NudgePlanOptions {
    pub hours_ahead: u64 = 12                        // 1..24 jam ke depan
}

@derive(std.Json)
pub struct NudgePlanItem {
    pub candidate_id: str
    pub fire_unix_sec: i64
    pub title: str
    pub body: str
}

@derive(std.Json)
pub struct NudgePlanResult {
    pub created: u64 = 0
    pub summary: DaySummary
    pub items: Vec<NudgePlanItem> = []               // SELURUH kandidat habit_checkin terjadwal yang masih akan datang (fire_unix_sec > now) & pending
}

@derive(std.Json)
pub struct UrgeResult {
    pub candidate_id: str
    pub status: str
    pub message: str = ""
    pub tip: str = ""                                // mis. tips napas 4-4-4 / minum air / tunda 5 menit
    pub follow_up_after_sec: u64 = 0                 // 300 untuk choice=1 (native boleh jadwalkan 1 notifikasi tindak lanjut), 0 untuk choice=0
    pub summary: DaySummary
}

@derive(std.Json)
pub struct ResetResult {
    pub reset: bool = true
}
```

**Mengapa `NudgePlanResult.items` berisi seluruh slot ke depan (bukan hanya yang baru dibuat)?**
Agar native memakai pola "sync penuh" yang sudah terbukti sederhana di `SmokingReminders`:
- iOS: hapus semua pending notification ber-prefix `smoking_count.nudge.`, lalu tambahkan satu `UNNotificationRequest` per item dengan `identifier = "smoking_count.nudge.\(candidate_id)"` dan trigger tanggal dari `fire_unix_sec`.
- Android: batalkan alarm nudge lama dan jadwalkan ulang `items` lewat `AlarmManager` (atau `WorkManager`).
Pola ini otomatis membatalkan jadwal lama ketika user mengubah jam tenang, mode, atau mematikan `nudge_plan_enabled`, tanpa risiko notifikasi yatim. Karena `candidate_id` deterministik per slot, menjadwalkan ulang slot yang sama tidak menggandakan apa pun.

### 9.3 Daftar 10 fungsi `@export` baru

| # | Nama simbol C | Signature parameter (selain `mut out: [u8]` di akhir) | Jenis (pola buffer) | Return JSON |
|---|---|---|---|---|
| 1 | `smoking_get_detection_config` | `dir: [u8]` | **Baca (two-pass OK)** | `DetectionConfig` lengkap (default bila file belum ada) |
| 2 | `smoking_update_detection_config` | `dir: [u8], config_json: [u8]` | **Mutasi (single-pass 64 KiB)** | `DetectionConfig` tersimpan yang sudah dinormalisasi |
| 3 | `smoking_ingest_candidate` | `dir: [u8], candidate_json: [u8], now_unix_sec: i64, utc_offset_minutes: i32` | **Mutasi (single-pass 64 KiB)** | `IngestResult` (`summary` dihitung untuk hari lokal `now_unix_sec + utc_offset_minutes`) |
| 4 | `smoking_confirm_candidate` | `dir: [u8], request_json: [u8], now_unix_sec: i64, utc_offset_minutes: i32` | **Mutasi (single-pass 64 KiB)** | `CandidateActionResponse` (`request_json`: `CandidateRequest`) |
| 5 | `smoking_reject_candidate` | `dir: [u8], request_json: [u8], now_unix_sec: i64, utc_offset_minutes: i32` | **Mutasi (single-pass 64 KiB)** | `CandidateActionResponse` (`request_json`: `RejectRequest`) |
| 6 | `smoking_respond_urge` | `dir: [u8], request_json: [u8], now_unix_sec: i64, utc_offset_minutes: i32` | **Mutasi (single-pass 64 KiB)** | `UrgeResult` (`request_json`: `UrgeRequest`) |
| 7 | `smoking_list_candidates` | `dir: [u8], options_json: [u8]` | **Baca murni (two-pass OK)** | JSON array `Candidate` (diurutkan: non-terminal dulu berdasar `fire_unix_sec` menurun, lalu resolved terbaru bila diminta, dipotong `limit`) |
| 8 | `smoking_sweep_candidates` | `dir: [u8], now_unix_sec: i64, utc_offset_minutes: i32` | **Mutasi (single-pass 64 KiB)** | `SweepResult` — dipanggil saat app masuk foreground / berkala |
| 9 | `smoking_sync_nudge_plan` | `dir: [u8], options_json: [u8], now_unix_sec: i64, utc_offset_minutes: i32` | **Mutasi (single-pass 64 KiB)** | `NudgePlanResult` (`options_json`: `NudgePlanOptions`) |
| 10 | `smoking_reset_habit_profile` | `dir: [u8]` | **Mutasi (single-pass 64 KiB)** | `ResetResult` (`{"reset": true}`) |

Catatan perhitungan tanggal pada fungsi mutasi deteksi:
- Berbeda dengan `mutate_day` lama yang memakai offset `0` untuk `today` pada streak, fungsi deteksi baru selalu menghitung `today_local = date_from_unix(now_unix_sec, utc_offset_minutes.to_i64())` sehingga `summary.clean_streak`, `summary.percent_of_limit`, dan pesan status selalu sesuai zona waktu lokal perangkat.
- Untuk mengubah `DayRecord[c.date]` pada kandidat (yang bisa saja kandidat kemarin yang baru dijawab hari ini), gunakan helper `put_day(mut s, c.date, next_sticks, now_unix_sec)` yang sudah ada lalu bangun `DaySummary` untuk `today_local` (`make_day_summary(s, today_local, today_local)`). Dengan begitu menambah batang untuk kejadian kemarin tidak mengubah jumlah batang "hari ini" di `summary.sticks`, hanya mengubah streak/ringkasan sebagaimana mestinya.

### 9.4 Integrasi ke `package.blood` dan jembatan JNI Android (`sc_core_invoke`)

- Di `package.blood`, tambahkan 10 nama string di `ffi.symbols` sehingga total menjadi **19 simbol** (urutan alfabetis rapi seperti sekarang). Tidak ada perubahan `entry` maupun `src`.
- Agar pengujian host dan jembatan JNI Android bisa memakai **satu jalur terkunci (`mutex`) yang sudah teruji**, tambahkan 10 op code baru `10..19` di `smoking_jni.c` (fungsi `sc_core_invoke` **tidak perlu mengubah signature C sama sekali**, karena ke-10 FFI baru di atas didesain khusus agar muat dalam slot parameter `(dir, s1, s2, s3, n1, n2)` yang sudah ada):

| Op code | Fungsi Blood yang dipanggil di dalam `sc_core_invoke` | Slot yang dipakai | Mode buffer di `sc_core_invoke` |
|---|---|---|---|
| 10 | `smoking_get_detection_config(dir, out)` | `dir` | Two-pass (`SC_OP_GET_SETTINGS` style) |
| 11 | `smoking_update_detection_config(dir, s1, out)` | `dir`, `s1 = config_json` | Single-pass 64 KiB |
| 12 | `smoking_ingest_candidate(dir, s1, n1, (int32_t)n2, out)` | `dir`, `s1 = candidate_json`, `n1 = now_unix_sec`, `n2 = utc_offset_minutes` | Single-pass 64 KiB |
| 13 | `smoking_confirm_candidate(dir, s1, n1, (int32_t)n2, out)` | `dir`, `s1 = request_json`, `n1 = now_unix_sec`, `n2 = utc_offset_minutes` | Single-pass 64 KiB |
| 14 | `smoking_reject_candidate(dir, s1, n1, (int32_t)n2, out)` | `dir`, `s1 = request_json`, `n1 = now_unix_sec`, `n2 = utc_offset_minutes` | Single-pass 64 KiB |
| 15 | `smoking_respond_urge(dir, s1, n1, (int32_t)n2, out)` | `dir`, `s1 = request_json`, `n1 = now_unix_sec`, `n2 = utc_offset_minutes` | Single-pass 64 KiB |
| 16 | `smoking_list_candidates(dir, s1_or_empty, out)` | `dir`, `s1 = options_json` | Two-pass (fungsi baca murni) |
| 17 | `smoking_sweep_candidates(dir, n1, (int32_t)n2, out)` | `dir`, `n1 = now_unix_sec`, `n2 = utc_offset_minutes` | Single-pass 64 KiB |
| 18 | `smoking_sync_nudge_plan(dir, s1_or_empty, n1, (int32_t)n2, out)` | `dir`, `s1 = options_json`, `n1 = now_unix_sec`, `n2 = utc_offset_minutes` | Single-pass 64 KiB |
| 19 | `smoking_reset_habit_profile(dir, out)` | `dir` | Single-pass 64 KiB |

- Di sisi Kotlin, buat objek JNI terpisah `internal object SmokingCandidateNative` di file baru `SmokingCandidates.kt` (package `com.smokingcount.core`) dengan deklarasi `external fun nativeIngest(...)`, dst. Fungsi JNI C yang sesuai (`Java_com_smokingcount_core_SmokingCandidateNative_*`) tinggal menjadi *shim tipis* pemanggil `sc_core_invoke(op, ...)` — jadi mutex dan pemanggilan `blood_thread_enter()`/`blood_thread_leave()` tetap persis satu pintu dengan 9 operasi lama, tanpa risiko dua thread menulis JSON bersamaan.

---

## 10. Desain Lapisan Native (Sensor, ML, Biomarker, Transport)

### 10.1 Apple Watch (sensor gerak, biomarker, pengelompokan jendela)

**A. Pengambilan sinyal (`WatchMotionDetector.swift`):**
- API: `CMMotionManager`, `isDeviceMotionAvailable` dicek lebih dulu. Gunakan `startDeviceMotionUpdates(using: .xArbitraryZVertical, to: OperationQueue, withHandler:)` dengan `deviceMotionUpdateInterval = 1.0 / 50.0` (50 Hz, sesuai rentang 25–50 Hz).
  - Mengapa `CMDeviceMotion` dengan frame `.xArbitraryZVertical`, bukan accelerometer mentah saja: frame acuan Z vertikal memisahkan vektor gravitasi secara stabil, sehingga kita memiliki **`gravity` + `attitude` (pitch/roll pergelangan tangan)** untuk mendeteksi posisi tangan terangkat ke arah mulut, dan **`userAcceleration`** (percepatan tanpa gravitasi) + **`rotationRate`** (gyro) untuk mendeteksi gerakan tangan.
- Buffer cincin (*ring buffer*) 8 detik di memori (tidak menulis ribuan sampel mentah ke disk — hemat baterai dan flash).
- **Detektor bout heuristik (baseline tanpa ML — langsung bisa dijalankan):** mesin keadaan 3 fase pada jendela geser:
  1. **Raise (`angkat`):** sudut `pitch` pergelangan tangan bergerak menuju rentang posisi dekat wajah/mulut (mis. pitch naik > 35° dalam 0,3–1,2 detik) dengan energi `userAcceleration` moderat.
  2. **Hold (`tahan/isap`):** pergelangan tangan relatif diam di posisi tinggi — variansi `rotationRate` rendah dan deviasi `userAcceleration` kecil selama **1,5–5,0 detik**. Inilah pembeda utama dari sekadar mengibaskan tangan.
  3. **Lower (`turun`):** penurunan sudut pitch/gerak kembali ke bawah dalam 0,3–1,5 detik -> tutup 1 `bout`, hitung skor kecocokan bout `0..100` dari kedekatan durasi hold & stabilitas posisi terhadap parameter ideal (hold ideal sekitar 2–3,5 detik).
- **Slot model ML Core ML (opsional, plug-in):** bila file `.mlmodelc` disertakan di bundle target Watch:
  - Input: `MLMultiArray` `Float32` shape **`[1, 6, 100]`** — 6 kanal berurutan `[userAcc.x, userAcc.y, userAcc.z, rotationRate.x, rotationRate.y, rotationRate.z]` pada **100 sampel yang di-resample linear ke grid waktu tetap 50 Hz selama 2,0 detik** (bukan 100 elemen mentah mentah bila ada timestamp terlewat — resampling mencegah pergeseran frekuensi). Normalisasi per kanal dengan mean/std tetap dari pelatihan.
  - Output: probabilitas `Float` -> `motion_score = min(100, max(0, Int((prob * 100).rounded())))`.
  - Model dilatih offline (Create ML / PyTorch di Mac) dari data latihan berlabel milik user (lihat fitur *Rekam Latihan* di bawah), lalu dikonversi ke Core ML. Tanpa model, heuristik di atas tetap berfungsi.

**B. Pengiriman bertahap agar pertanyaan cepat muncul tanpa menunggu sesi selesai (early hint + merge):**
- Masalah: bila menunggu user benar-benar selesai merokok (4–6 menit) baru mengirim kandidat, pertanyaan "Apakah tadi Anda merokok?" datang terlambat dan notifikasi just-in-time kehilangan momennya.
- Solusi desain (memanfaatkan fitur merge Blood):
  1. Setelah terkumpul **>= 3 bout yang cocok dalam rentang <= 3 menit** (biasanya tercapai dalam 45–90 detik awal sesi), Watch langsung membentuk kandidat sesi dengan `event_id = UUID()` (`E1`), mengirim `motion_score` (maks dari skor bout/jendela), `gesture_bouts = jumlah bout`, dan `end_unix_sec` terakhir ke iPhone.
  2. Selama sesi masih berlangsung, setiap bertambah >= 2 bout baru, Watch mengirim update kumulatif dengan `event_id` baru (`E2`, `E3`, ...).
  3. Blood di iPhone otomatis menggabungkan `E2`, `E3` ke kandidat milik `E1` (karena beririsan/jarak <= `session_merge_window_sec`) dengan `action = "merged_into_session"`. Bila notifikasi pertama sudah tampil (`notified == true`), pengguna **tidak** dibunyikan lagi; `motion_score` dan `gesture_bouts` di kandidat tetap diperbarui di belakang layar. Bila kandidat awal belum dinotifikasi karena skornya rendah, dan gabungan bouts baru menaikkan skor melewati `ask_threshold`, barulah notifikasi pertama muncul (sesuai aturan 6.3).

**C. Biomarker pada Apple Watch (`WatchBiomarkerProvider`):**
- Meminta izin HealthKit secara transparan (`HKHealthStore.requestAuthorization(toShare: [.workoutType()], read: [.quantityTypeIdentifier(.heartRate), .quantityTypeIdentifier(.heartRateVariabilitySDNN)])`).
- Baseline HR: `HKSampleQuery` 30–50 sampel HR terakhir sebelum awal sesi -> `baselineMedian` (median, bukan mean, agar tahan outlier).
- Selama sesi pemantauan aktif: `HKAnchoredObjectQuery` untuk HR baru; catat `peakHR` selama rentang kandidat -> `hr_delta_bpm = Int(peakHR - baselineMedian)`. Bila jumlah sampel HR saat sesi `< 2` (mis. sensor tidak membaca karena jam longgar), kirim `.None` (`null`) agar Blood memberi bonus biomarker `0`, bukan mengarang angka.
- HRV: hanya kirim `hrv_drop_percent` bila tersedia sampel SDNN segar sebelum & sesudah sesi untuk dibandingkan secara wajar; selain itu `null`.

**D. Dua mode pemantauan di Watch yang realistis terhadap baterai & aturan OS (`WatchMonitorSession.swift`):**
1. **Sesi Pantau Opt-in ("Pantau saya ..."):** user menekan tombol di aplikasi Watch (pilihan durasi 30 / 60 / 120 menit). Selama sesi ini Watch menjaga CoreMotion tetap hidup (menggunakan sesi runtime yang sah sesuai tipe aplikasi watchOS — mis. extended runtime session yang diizinkan Apple untuk kategori aktivitas Anda, atau `HKWorkoutSession` bila fitur dikemas sebagai sesi mindful/kesehatan yang disetujui App Review; dokumentasikan pemilihan API yang akhirnya dipakai saat pengajuan App Store). Tombol berhenti selalu terlihat jelas. HR ikut dibaca pada mode ini.
2. **Jendela Jam Rawan (otomatis hemat baterai):** iPhone mengirim daftar rentang jam rawan dari profil kebiasaan (mis. `"07:30–08:30"`, `"12:00–13:00"`, `"18:00–20:00"`, maks 4 jendela/hari) melalui `updateApplicationContext`. Watch menjadwalkan tugas latar belakang (`WKApplicationRefreshBackgroundTask`) menjelang jendela tersebut dan melakukan sampling singkat saat OS memberi waktu jalan. **Batasan yang harus dikomunikasikan ke user di UI:** mode ini adalah *pengambilan sampel berkala pada jam rawan, bukan kamera pengawas 24 jam nonstop* — beberapa sesi bisa terlewat, tetapi tidak menguras baterai jam dan tidak melanggar kebijakan latar belakang.

### 10.2 Transport Apple Watch <-> iPhone & Outbox yang tidak kehilangan jawaban

Gunakan `WatchConnectivity` (`WCSession.default`). Prinsip: **outbox di Watch baru dihapus setelah menerima ACK eksplisit dari iPhone**, bukan hanya setelah diserahkan ke OS.

Format pesan (`[String: Any]` via `transferUserInfo` agar diantre OS walau aplikasi pasangan sedang tidak berjalan):

| Arah | Kunci & isi pesan | Penanganan penerima |
|---|---|---|
| Watch -> iPhone (kandidat baru / update sesi) | `["sc_cmd": "ingest", "event_id": "...", "json": "<IngestCandidate JSON>"]` | iPhone memanggil `smoking_ingest_candidate` (dalam lock `SmokingCore`) lalu membalas `transferUserInfo(["sc_ack": eventId, "summary_json": ...])` bila berhasil (termasuk bila hasilnya duplikat idempoten). |
| Watch -> iPhone (user sudah menjawab langsung di Watch) | `["sc_cmd": "verdict", "event_id": "...", "json": "<IngestCandidate JSON>", "verdict": "confirm" \| "reject", "sticks": 1]` | iPhone menjalankan **di bawah satu lock yang sama**: (1) `smoking_ingest_candidate(json)` (aman walau paket `ingest` sebelumnya sudah masuk — akan di-dedup/merge), lalu (2) bila `verdict == "confirm"` panggil `smoking_confirm_candidate` dengan `candidate_id` hasil ingest (untuk kandidat non-merge `candidate_id = "cand_" + event_id`; agar pasti, baca `candidate_id` dari objek `IngestResult` hasil langkah 1 — **jangan pernah merakit `candidate_id` secara manual di native bila kandidat bisa merge!**), bila `verdict == "reject"` panggil `smoking_reject_candidate`. Kemudian kirim `sc_ack`. |
| iPhone -> Watch (ACK untuk membersihkan outbox) | `["sc_ack": "<event_id>", "summary_json": "<DaySummary JSON>"]` (bisa berisi array `sc_acks: [event_id]` untuk batch) | Watch menghapus semua `event_id` yang di-ACK dari `watch_outbox.json` (ditulis atomik) dan memperbarui tampilan ringkasan di Watch. |
| iPhone -> Watch (pesan permanen ditolak) | `["sc_drop": "<event_id>", "reason": "<pesan Indonesia>"]` | Watch membuang entri dari outbox agar tidak diulang selamanya (*poison message*), mencatat alasan di log lokal. Dikirim untuk error validasi permanen (mis. format salah / event > 24 jam), **bukan** untuk `IoError` sementara (untuk `IoError` tidak usah ACK/DROP supaya dicoba lagi nanti — dijamin aman karena idempoten). |
| iPhone -> Watch (sinkronisasi ringkasan & pembersihan notifikasi) | `updateApplicationContext(["summary_json": ..., "pending_count": n])` dan `transferUserInfo(["sc_resolved_events": [event_id...], "summary_json": ...])` | Watch memperbarui komplikasi (`CLKComplicationServer` — patuhi budget reload OS). Untuk `event_id` yang sudah terjawab di iPhone, Watch menghapus notifikasi yang masih tampil di pergelangan tangan via `UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers:)`. |

**Pengiriman ulang terjadwal di Watch:** setiap kali `session(_:activationDidCompleteWith:)` sukses, `sessionReachabilityDidChange` berubah menjadi `isReachable == true`, atau saat aplikasi Watch masuk foreground, Watch mengirim ulang seluruh isi `watch_outbox.json` (urut FIFO, maks 200 entri). Semua pengiriman ulang aman karena idempotensi `event_id` di Blood.

**Penting tentang `candidate_id` saat merge:** bila `E2` ter-merge ke kandidat awal `E1`, maka `candidate_id` kandidat di Blood adalah `"cand_" + E1` (milik sesi utama), **bukan** `"cand_" + E2`. Oleh karena itu:
- `IngestResult.candidate_id` adalah satu-satunya sumber `candidate_id` yang benar untuk dipasang pada tombol notifikasi yang dibuat dari hasil `ingest` tersebut.
- Untuk pesan `verdict` dari Watch yang merujuk pada sesi, native selalu menjalankan `ingest` dulu dan memakai `candidate_id` dari `IngestResult`-nya (karena `ingest` pada `E2` yang sudah ter-merge akan menemukan kandidat yang sudah ada lewat `merged_event_ids` dan mengembalikan `candidate_id` sesi utama!). Inilah alasan field `merged_event_ids` wajib diperiksa saat lookup `ingest`. Konsisten dan bebas salah target.

### 10.3 Wear OS + Android native

**Sensor & service (`SmokingSensorService.kt`, ditempatkan di target Wear / Android):**
- Foreground service dengan `foregroundServiceType="health"` (Android 10+ mewajibkan `foregroundServiceType`, Android 14+ mewajibkan deklarasi izin khusus tipe tersebut). Izin manifest yang dibutuhkan:
  - `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_HEALTH` (Android 14+), `POST_NOTIFICATIONS` (Android 13+), `BODY_SENSORS` (hanya bila membaca HR), `ACTIVITY_RECOGNITION` (untuk konteks aktivitas Android 10+).
  - Jangan mengandalkan auto-start penuh FGS dari `RECEIVE_BOOT_COMPLETED` (pembatasan peluncuran foreground service dari boot terus diperketat Android; `SmokingBootReceiver` yang sudah ada tetap hanya menjadwalkan ulang **pengingat harian AlarmManager** seperti sekarang). Untuk pemantauan sensor, sediakan kontrol nyata "Mulai pantau sesi" dan gunakan `WorkManager` untuk penjadwalan tugas ringan berkala yang diizinkan OS.
- Sensor: `TYPE_LINEAR_ACCELERATION` (fallback `TYPE_ACCELEROMETER` + filter high-pass bila sensor linear tidak tersedia) dan `TYPE_GYROSCOPE`, didaftarkan dengan `SensorManager.SENSOR_DELAY_GAME` (~50 Hz) dan `maxReportLatencyUs = 200_000` (batching hardware 200 ms agar aplikasi tidak dibangunkan tiap 20 ms — penghemat baterai besar).
- Fitur jendela disamakan persis dengan iOS: resample linear ke **100 titik grid 50 Hz selama 2 detik** dengan urutan 6 kanal yang sama, sehingga satu model `.tflite` (slot opsional TensorFlow Lite) bisa dipakai lintas platform dengan kontrak input tensor `[1, 6, 100]` yang sama dengan Core ML.
- Heart rate: `SensorManager.TYPE_HEART_RATE` saat service berjalan (abaikan event dengan `accuracy < SENSOR_STATUS_ACCURACY_MEDIUM` atau nilai `<= 0`), atau Health Services (`ExerciseClient` / `PassiveMonitoringClient` via `androidx.health:health-services-client`) bila ingin integrasi sensor hub Wear OS 3+ yang lebih hemat baterai. Hitung `hr_delta_bpm` terhadap baseline HR yang dikumpulkan di awal pemantauan.

**Konteks aktivitas (`activity_context`) — sumber yang jujur:**
- `ActivityRecognitionClient` (Google Play services) dengan `PendingIntent` ke receiver konteks internal, izin `ACTIVITY_RECOGNITION` diminta saat fitur konteks dinyalakan (atau bila user menolak, tetap jalan dengan `"unknown"`). Mapping:
  - `IN_VEHICLE` -> `"automotive"`
  - `WALKING` / `ON_FOOT` -> `"walking"`, `RUNNING` -> `"running"`, `ON_BICYCLE` -> `"cycling"`
  - `STILL` -> `"still"`, `UNKNOWN` -> `"unknown"`
- **Fakta penting:** baik `CMMotionActivity` (Apple) maupun `ActivityRecognitionClient` (Google) **tidak menyediakan label `eating` atau `drinking` secara bawaan**. Label itu hanya boleh diisi native bila berasal dari model klasifikasi gerak kustom yang memang dilatih untuk itu, atau dari jadwal/tag yang ditandai user ("Saya sedang makan siang" -> native mengirim `activity_context = "eating"` selama 30 menit ke depan). Bila tidak ada sumber tersebut, kirim `"unknown"`. Di mode `"unknown"`, penahan utama false positive makan/minum adalah kombinasi `gesture_bouts` (minum jarang > 4 bouts beruntun), *habit hour*, dan `rejection_penalty` yang belajar dari tombol "Bukan" user.

**Pesan Wear <-> HP Android (`Wearable MessageClient`):**
- Path pesan: `"/sc/ingest"` (payload byte UTF-8 `{"event_id":..., "json":...}`) dan `"/sc/verdict"` (`{"event_id":..., "json":..., "verdict":"confirm|reject","sticks":1}`).
- Outbox lokal di Wear (file JSON kecil maks 200 entri, pola sama dengan Watch). Bila node HP tidak terhubung (`NodeClient.connectedNodes` kosong), pesan tetap disimpan di outbox dan dikirim ulang saat koneksi pulih atau saat Wear service aktif.
- Di HP Android, `WearListenerService` (`onMessageReceived`) meneruskan pesan ke `SmokingCandidates` facade Kotlin (yang memegang lock `SmokingCore` yang sama) lalu mengirim pesan ACK balik `"/sc/ack"` ke node pengirim. Karena Blood idempoten, retry dari Wear tidak menggandakan catatan.

### 10.4 Alur lengkap HP saja (tanpa jam tangan)

1. User menyalakan `detection_enabled = true`, memilih `record_mode` (`confirm_only` atau `inbox_only` direkomendasikan untuk HP-only; `auto_then_ask` untuk `kind="habit_checkin"` tetap memperlakukan `ask_now` karena `habit_checkin` memang tidak pernah auto-apply — lihat 6.4 dan pastikan implementasi menegakkan aturan "auto-apply hanya untuk `kind = "motion"`").
2. Saat aplikasi dibuka / di-refresh background, native memanggil `smoking_sync_nudge_plan` (`hours_ahead = 12`) dan menjadwalkan ulang semua `items` sebagai notifikasi lokal ke sistem operasi. Setelah itu **OS yang menampilkan notifikasi pada jamnya** — aplikasi tidak perlu hidup di latar belakang, tidak perlu internet, dan tidak perlu timer berjalan terus.
3. `activity_context` pada kandidat `habit_checkin` terjadwal awalnya `"unknown"` (karena dibuat beberapa jam sebelumnya); bila user memberi tag sedang makan/minum saat itu di aplikasi, tag disimpan sebagai konteks lokal untuk kandidat berikutnya. Untuk nudge jadwal ini skor gerak memang tidak dipakai.
4. Saat notifikasi muncul di jam rawan, user melihat tiga pilihan:
   - **"Tadi merokok"** -> `smoking_confirm_candidate` (`target_sticks = 0`, artinya 1 batang untuk kandidat pending) -> batang bertambah, `DaySummary` kembali, UI diperbarui, dan Blood menambah sampel `pos` sehingga jam kebiasaan makin akurat.
   - **"Ingin, tapi saya tahan"** -> `smoking_respond_urge` (`choice = 1`) -> 0 batang ditambah, status kandidat `resisted`, Blood mengembalikan pesan penguatan & tips (`follow_up_after_sec = 300`) -> native menampilkan notifikasi dukungan dan menjadwalkan **satu** pengingat tenang 5 menit kemudian.
   - **"Tidak"** -> `smoking_respond_urge` (`choice = 0`) -> kandidat ditutup `rejected` tanpa mengganggu model.

> **Penegasan aturan auto-apply di Blood:** pada tabel 6.2, mode `auto_then_ask` dengan `score >= auto_threshold` hanya boleh menghasilkan `action = "auto_then_ask"` (penambahan sementara) bila `candidate.kind == "motion"`. Untuk `kind == "habit_checkin"`, hasil tertinggi yang mungkin adalah `ask_now` (`action = "ask_now"`, `applied_delta = 0`) karena nudge kebiasaan bukan bukti gerak seseorang sedang merokok.

---

## 11. Desain Notifikasi Just-in-Time & Tombol Jawaban

### 11.1 Isi pesan yang dihasilkan Blood (bahasa Indonesia, tidak menghakimi)

Blood mengisi `title` dan `body` pada `IngestResult` / `NudgePlanItem` agar konsisten di semua platform dan mudah diuji:

| Situasi | `title` | `body` (contoh dengan nilai dinamis) |
|---|---|---|
| `ask_now` (motion) | `"Apakah tadi Anda merokok?"` | `"Terdeteksi pola yang mirip merokok (perkiraan 72%) sekitar pukul 14:32. Jawaban Anda membantu catatan tetap akurat."` (bila `place_tag` terisi: sisipkan `"di sekitar \(place_tag)"`.) |
| `auto_then_ask` (motion) | `"Apakah tadi Anda merokok?"` | `"Saya menebak Anda baru merokok (perkiraan 86%), jadi sementara tercatat 1 batang hari ini. Kalau bukan, ketuk 'Bukan, hapus' untuk membatalkan."` |
| Nudge jam rawan (`habit_checkin`) saat status `clean` / `ok` | `"Jeda sejenak — jam rawan kebiasaan"` | `"Biasanya sekitar jam ini Anda merokok. Apakah barusan tadi sudah merokok, atau sedang ingin merokok?"` |
| Nudge jam rawan saat status `warning` / `exceeded` | `"Ingat target berhenti hari ini"` | `"Hari ini sudah 8 dari 10 batang. Apakah barusan merokok, atau mari lewati godaan jam ini bersama?"` (angka mengikuti `DaySummary` saat rencana dibuat; saat user menjawab, hasil terbaru selalu dihitung ulang dari file). |

### 11.2 Kategori, tombol, dan aksi yang dijalankan handler native

Prinsip keamanan state: **payload notifikasi hanya membawa `candidate_id` (string pendek) dan `action_code`**, tidak menyalin seluruh objek kandidat. Saat user menekan tombol (bisa 20 menit setelah notifikasi muncul), handler memanggil fungsi FFI Blood untuk membaca kondisi terkini di disk — sehingga tombol dari notifikasi basi tidak pernah menimpa perubahan yang sudah terjadi.

| Category ID | Tombol tampil | Action ID | `foreground`? | Fungsi Blood yang dipanggil handler | Respons setelahnya |
|---|---|---|---|---|---|
| `SC_CAT_MOTION_ASK` | `"Ya, 1 batang"` | `SC_ACT_YES_1` | Tidak (background) | `smoking_confirm_candidate` dengan `{"candidate_id": id, "target_sticks": 1}` (atau `target_sticks: 0` bila ingin jumlah kandidat saat ini) | Kirim notifikasi konfirmasi singkat bila perlu / perbarui badge & UI, batalkan notifikasi asli. |
| `SC_CAT_MOTION_ASK` | `"Jumlah lain"` | `SC_ACT_OTHER` | **Ya** (`UNNotificationAction` option `.foreground` di iOS / `PendingIntent.getActivity` di Android) | Tidak mengubah data di background; handler meneruskan `candidate_id` ke layar konfirmasi di UI (deep link internal / state navigasi) dengan stepper jumlah & tombol "1 bungkus". | Layar memanggil `smoking_confirm_candidate` dengan `target_sticks` pilihan user (1..100). |
| `SC_CAT_MOTION_ASK` | `"Bukan"` | `SC_ACT_NO` | Tidak (background) | `smoking_reject_candidate` dengan `{"candidate_id": id}` | Batang tidak berubah; bila status hasil `rejected`, notifikasi asli dihapus. Bila sudah `confirmed` sebelumnya (user sempat menjawab di perangkat lain), Blood mengembalikan `{"error": ...}` -> handler menangani dengan tenang (tampilkan info singkat bahwa sudah tercatat, jangan crash). |
| `SC_CAT_AUTO_APPLIED` | `"Ya, sudah tercatat"` | `SC_ACT_CONFIRM_KEEP` | Tidak | `smoking_confirm_candidate` dengan `{"candidate_id": id, "target_sticks": 0}` (artinya pertahankan `applied_delta` yang sedang tercatat!) | Status jadi `confirmed` (batang tidak berubah), kirim `pos` ke pembelajaran. |
| `SC_CAT_AUTO_APPLIED` | `"Bukan, hapus"` | `SC_ACT_REVERT` | Tidak | `smoking_reject_candidate` dengan `{"candidate_id": id}` | Batang sementara ditarik kembali satu kali (status `reversed`), kirim `neg` ke pembelajaran, kirim pesan singkat `"Catatan sementara sudah dibatalkan."` |
| `SC_CAT_AUTO_APPLIED` | `"Ubah"` | `SC_ACT_OTHER` | Ya | Buka layar konfirmasi kandidat | Sama seperti `SC_ACT_OTHER`. |
| `SC_CAT_HABIT_NUDGE` | `"Tadi merokok"` | `SC_ACT_YES_NUDGE` | Tidak | `smoking_confirm_candidate` dengan `target_sticks: 1` | Status `confirmed`, batang +1, tambah `pos` ke jam kebiasaan. |
| `SC_CAT_HABIT_NUDGE` | `"Ingin, tapi tahan"` | `SC_ACT_RESIST` | Tidak | `smoking_respond_urge` dengan `{"candidate_id": id, "choice": 1}` | 0 batang ditambah; kirim notifikasi balasan berisi `result.message` + `result.tip`; bila `follow_up_after_sec > 0`, jadwalkan **satu** notifikasi lokal setelah detik tersebut. |
| `SC_CAT_HABIT_NUDGE` | `"Tidak"` | `SC_ACT_NO_NUDGE` | Tidak | `smoking_respond_urge` dengan `{"candidate_id": id, "choice": 0}` | Tutup kandidat tenang, tanpa pesan tambahan (cukup hapus notifikasi). |

**Mengapa pesan balasan dikirim sebagai notifikasi baru (bukan memperbarui notifikasi lama)?**
Karena handler aksi notifikasi berjalan di background ketika aplikasi tidak terlihat. Baik iOS maupun Android mengizinkan aplikasi mem-posting local notification baru sebagai reaksi terhadap tap tombol notifikasi, sehingga user langsung melihat umpan balik ("Tercatat. Total hari ini 6 batang (60% dari batas 10)." atau "Hebat, Anda memilih menahan diri!") tanpa dipaksa membuka aplikasi.

### 11.3 Catatan implementasi iOS (Swift)

- Prefix identifier kandidat: `"smoking_count.cand."`. **Tidak bentrok** dengan `SmokingReminders.swift` yang sudah ada karena fungsi `syncSchedule` di file itu hanya menghapus pending request ber-prefix `"smoking_count.daily."` (sudah diverifikasi di kode).
- Registrasi kategori dilakukan sekali saat app launch (`UNUserNotificationCenter.current().setNotificationCategories(...)`) di file baru `SmokingCandidateNotifications.swift`. Jangan lupa memanggil `UNUserNotificationCenter.current().delegate = ...` dari objek yang umurnya sepanjang aplikasi (mis. `AppDelegate` / singleton retensi kuat, bukan objek lokal yang langsung di-dealloc).
- Pada `userNotificationCenter(_:didReceive:withCompletionHandler:)`: jalankan pemanggilan Blood pada background queue, lalu **selalu panggil `completionHandler()`** (baik sukses maupun gagal) sebelum handler kembali. Untuk action `.foreground`, handle URL/konteks di scene/window root.
- `interruptionLevel`: gunakan default (`.active`) agar tidak butuh entitlement *Time Sensitive Notifications*; user tetap bisa memilih suara getar lewat pengaturan notifikasi sistem.
- Untuk kandidat `habit_checkin` terjadwal dari `smoking_sync_nudge_plan`: gunakan `UNTimeIntervalNotificationTrigger(timeInterval: fireDate.timeIntervalSinceNow, repeats: false)` dengan `repeats = false` karena `candidate_id` per slot hanya berlaku untuk hari/tanggal itu (menghindari pengulangan slot minggu depan dengan `candidate_id` tanggal lama!). Untuk pengingat harian lama (`reminder_times`) tetap gunakan `UNCalendarNotificationTrigger` seperti `SmokingReminders.swift` yang sudah ada.

### 11.4 Catatan implementasi Android (Kotlin)

- Channel notifikasi baru: `"smoking_count.candidates"` dengan nama `"Pertanyaan & Tebakan Merokok"`, tingkat kepentingan `IMPORTANCE_DEFAULT` (atau `HIGH` bila user ingin heads-up — disediakan pengaturan di UI). Pisahkan dari channel pengingat harian yang sudah ada agar user bisa mengatur bunyi masing-masing.
- Receiver baru `SmokingCandidateReceiver : BroadcastReceiver()`:
  - Daftarkan di `AndroidManifest.xml` dengan `android:exported="false"` karena hanya menerima `Intent` eksplisit (`Intent(context, SmokingCandidateReceiver::class.java)`) dari `PendingIntent` milik aplikasi sendiri. Dengan `exported="false"`, aplikasi lain tidak bisa memalsukan broadcast "user bilang sudah merokok".
  - Gunakan `val pendingResult = goAsync()` di dalam `onReceive`, kerjakan pemanggilan Blood di thread/worker (bukan di main thread), lalu panggil `pendingResult.finish()` di blok `finally` (waktu kerja hanya beberapa milidetik, jauh di bawah batas waktu broadcast).
  - `PendingIntent` tombol:
    - Aksi background (`Yes`, `No`, `Resist`): `PendingIntent.getBroadcast(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)`. Isi `requestCode` dengan hash stabil dari string `"$candidate_id:$actionId"` agar tidak bentrok antar kandidat maupun antar tombol.
    - Aksi buka layar jumlah lain (`Other`): **wajib `PendingIntent.getActivity(...)`** langsung dipasang pada `NotificationCompat.Action`, **bukan** `getBroadcast` lalu memanggil `context.startActivity()`. Alasannya: Android 12+ melarang `startActivity` dari background receiver, sedangkan `PendingIntent.getActivity` milik notifikasi yang ditekan langsung oleh user dikecualikan dari larangan *background activity launch*. Tambahkan flag `Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP` dan extra `candidate_id`.
  - Setelah aksi berhasil dijalankan Blood, hapus notifikasi yang bersangkutan (`NotificationManagerCompat.from(context).cancel(notifId)` dengan `notifId = candidate_id.hashCode()`) dan kirim notifikasi konfirmasi singkat bila perlu.
  - Cek `NotificationManagerCompat.from(context).areNotificationsEnabled()` sebelum menampilkan fitur `auto_then_ask` di UI; bila izin notifikasi dimatikan user di Android 13+ atau pengaturan sistem, tampilkan banner saran mengaktifkan notifikasi (Blood juga tetap menjaga `can_notify_now` via parameter/keadaan native: bila native tahu izin notifikasi dimatikan, native dapat menahan pengiriman ke `ingest` dengan mode yang memaksa inbox, atau menampilkan `auto_then_ask` hanya ketika izin aktif — dokumentasikan bahwa `can_notify_now` di Blood mengatur jam/cooldown/kuota, sedangkan **izin sistem notifikasi dicek native**).

---

## 12. Rencana Struktur File Saat Implementasi

Mengikuti struktur proyek yang sudah dirapikan (`src/` untuk Blood dengan `src: "src"`, `native/` untuk bridge platform, `tests/` untuk tes end-to-end host).

### 12.1 Sisi Blood

**File baru (di `src/`, semuanya `namespace smoking_count`):**
```text
src/
  detection_model.blood        Struct DetectionConfig, ScoreBreakdown, Candidate, LearnSample, DetectionStore,
                               IngestCandidate, IngestResult, CandidateRequest, RejectRequest, UrgeRequest,
                               CandidateActionResponse, CandidateListOptions, SweepResult, NudgePlanOptions,
                               NudgePlanItem, NudgePlanResult, UrgeResult, ResetResult
  detection_store.blood        load_detection / save_detection atomik <dir>/smoking_detection.json (file korup tidak ditimpa),
                               validasi & normalisasi DetectionConfig, konstanta kapasitas (32 non-terminal, 200 terminal,
                               500 learned, 32 merged_event_ids per kandidat)
  detection_engine.blood       Fungsi MURNI tanpa I/O: dekomposisi waktu lokal (hour_local, day_type), cek jam tenang,
                               skor fusi integer (M, B, H, C, R, noise gate), kandidat pasangan merge sesi, transisi status
                               in-memory, generator slot nudge jam kebiasaan, pembuat string title/body Indonesia
  detection_ops.blood          Orkestrasi I/O (needs { std.sys.Fs }): memuat KEDUA file sebelum menulis, sweep TTL internal,
                               rekonsiliasi stick_events <-> kandidat, eksekusi aksi confirm/reject/urge/ingest,
                               urutan tulis ledger (smoking_count.json) dulu baru detection.json, pruning array
  ffi_detection.blood          10 fungsi @export baru dengan provide { std.sys.SystemFs } dan doc comment peringatan single-pass.
                               Helper emit_str / err_json / decode_str_bytes milik ffi.blood bisa langsung dipakai
                               karena satu namespace (sudah diverifikasi bahwa `fn` tanpa `pub` di Blood terlihat lintas
                               file dalam namespace yang sama, sedangkan `pub` untuk lintas package).
  tests/
    detection_tests.blood      Tes unit murni mesin skor, state machine, merge sesi, jam tenang, validasi config
    detection_ffi_tests.blood  Tes FFI dengan std.r#test.TempDir (file nyata): idempotensi, kompatibilitas mundur,
                               proteksi file korup, rekonsiliasi crash, assert ukuran output mutasi < 65536 byte
```

**File lama yang berubah (minimal & terkontrol):**

| File | Perubahan yang direncanakan |
|---|---|
| `src/model.blood` | Tambah struct `StickLedgerEvent`; pada `Store` tambah `pub stick_events: Vec<StickLedgerEvent> = []` dan `pub last_positive_stick_unix_sec: i64 = 0`. `Settings` dan `DaySummary` **tidak berubah**. |
| `src/ffi.blood` | (1) Pada `mutate_day`: bila `next_sticks > cur` set `s.last_positive_stick_unix_sec = now_unix_sec`; bila `next_sticks < cur` serap pengurangan manual ke entri `stick_events` aktif (`!reversed`) pada tanggal itu terlebih dahulu (aturan 7.4) lalu perbarui `e.delta`/`e.reversed` di dalam `Store` yang sama. (2) Pada `op_update_settings` (konstruktor `Store { ... }` di sekitar baris 176) **wajib** meneruskan `stick_events: s.stick_events.clone()` dan `last_positive_stick_unix_sec: s.last_positive_stick_unix_sec` — literal `Store { ... }` di Blood mengisi field yang tidak disebut dengan nilai default, jadi tanpa ini `stick_events` akan ter-reset ke `[]` setiap user menyimpan pengaturan lama! |
| `package.blood` | Tambah 10 simbol `smoking_*` baru ke `ffi.symbols` (total 19 simbol, urut alfabetis). |

Catatan kompatibilitas konstruktor `Store` lain: literal seperti `Store {}` atau `Store { records: [...] }` di `src/tests/engine_tests.blood` otomatis memakai nilai default untuk field baru sehingga tetap lolos compile tanpa perlu diubah.

### 12.2 Sisi iOS / watchOS (`native/`)

```text
native/
  ios/
    SmokingCore.swift                         Perubahan minimal: ubah visibilitas `private` -> internal (default)
                                              pada `directory`, `lock`, `callOut`, `callMutating`, `decode`,
                                              `currentTrapOrInvalid`, `currentOffsetMinutes`, `withBytes`, `withBytes2`
                                              supaya extension di file baru memakai lock & helper FFI yang sama
                                              (tetap two-pass untuk baca, 64 KiB single-pass untuk mutasi, NSLock).
    SmokingCandidates.swift                   Model Codable baru + `extension SmokingCore` berisi 10 method typed
                                              (mis. getDetectionConfig(), updateDetectionConfig(), ingestCandidate(...),
                                              confirmCandidate(...), rejectCandidate(...), respondUrge(...),
                                              listCandidates(...), sweepCandidates(), syncNudgePlan(hoursAhead:), resetHabitProfile()).
                                              Penamaan field mengikuti kunci snake_case Blood (CodingKeys eksplisit
                                              seperti DaySummary saat ini).
    SmokingCandidateNotifications.swift       Registrasi kategori/tombol, handler aksi UNUserNotificationCenterDelegate,
                                              sinkronisasi jadwal nudge dari NudgePlanResult.items, notifikasi follow-up 5 menit.
  watch/                                      File untuk TARGET Watch app baru di Xcode (bukan dijalankan di iPhone):
    WatchMotionDetector.swift                 CoreMotion 50 Hz + ring buffer + bout heuristik + slot Core ML [1,6,100]
                                              + agregator early-hint & update kumulatif per sesi.
    WatchBiomarkerProvider.swift              HealthKit HR baseline median & HKAnchoredObjectQuery saat sesi aktif.
    WatchOutboxAndBridge.swift                Outbox lokal atomik maks 200 + WCSession transferUserInfo / ACK / drop /
                                              updateApplicationContext / penghapusan notifikasi terjawab di iPhone.
    WatchMonitorSession.swift                 Mode sesi pantau opt-in (30/60/120 mnt) & penjadwalan jendela jam rawan.
  (scripts/build-ios.sh tetap dipakai apa adanya — target Watch tidak menjalankan Blood sehingga library iOS yang
   sudah ada sudah cukup. Build watchos-arm64/watchos-sim-arm64 opsional hanya bila ke depannya Blood ingin dijalankan di Watch.)
```

Catatan integrasi `UNUserNotificationCenterDelegate`: aplikasi harus memastikan hanya **satu** objek yang menjadi delegate `UNUserNotificationCenter.current()` (gabungkan penanganan notifikasi harian lama dan kandidat baru di satu coordinator/delegate yang meneruskan notifikasi ber-prefix `smoking_count.daily.` ke logika lama dan `smoking_count.cand.`/`smoking_count.nudge.` ke `SmokingCandidateNotifications`).

### 12.3 Sisi Android / Wear OS (`native/android/`)

```text
native/android/
  src/main/cpp/smoking_jni.c                        Tambah op 10..19 di sc_core_invoke (tabel 9.4; memakai mutex,
                                                    blood_thread_enter/leave, dan aturan two-pass/single-pass yang sudah ada),
                                                    plus shim Java_com_smokingcount_core_SmokingCandidateNative_native*.
  src/main/java/com/smokingcount/core/
    SmokingCore.kt                                  Minimal: jadikan `lock` internal atau tambahkan
                                                    `internal fun <T> withCoreLock(block: () -> T): T = synchronized(lock, block)`
                                                    agar SmokingCandidates memakai kunci instance yang sama.
    SmokingCandidates.kt                            Data class DetectionConfig/Candidate/dll. (org.json dengan opt... /
                                                    default agar toleran key null/hilang), internal object SmokingCandidateNative
                                                    (deklarasi external JNI), dan class SmokingCandidates(core: SmokingCore)
                                                    yang menjalankan semua operasi di dalam kunci yang sama.
    SmokingCandidateNotifications.kt                Channel "smoking_count.candidates", builder notifikasi tombol,
                                                    PendingIntent.getBroadcast (FLAG_IMMUTABLE|FLAG_UPDATE_CURRENT) dan
                                                    PendingIntent.getActivity untuk "Jumlah lain", penjadwalan nudge via AlarmManager.
    SmokingCandidateReceiver.kt                     BroadcastReceiver exported=false + goAsync() untuk tombol aksi.
    (opsional untuk Wear) SmokingSensorService.kt, ActivityContextTracker.kt, WearCandidateSyncService.kt
  AndroidManifest-candidates-snippet.xml            Permission FGS health / BODY_SENSORS / ACTIVITY_RECOGNITION (opsional sesuai mode)
                                                    + deklarasi SmokingCandidateReceiver (exported="false") + service bila dipakai.
```

Catatan Kotlin JSON: gunakan `optLong`, `optInt`, `optString`, dan cek `obj.isNull("hr_delta_bpm")` untuk field `Long?` (karena `JSONObject.optLong("k", 0)` akan mengembalikan `0` untuk `null` — `0` dan `null` memiliki arti berbeda untuk biomarker, jadi wajib cek `isNull` / `has` lebih dulu!).

### 12.4 Pengujian host & dokumentasi

- `tests/swift_main.swift` — tambah skenario end-to-end Swift terhadap `.dylib` host: ingest motion -> skor -> ask/auto-apply -> konfirmasi 1 kali -> tolak (auto revert 1 kali) -> verifikasi reload instance baru dari disk, uji JSON `null` untuk biomarker.
- `tests/bridge_host_test.c` — tambah uji `sc_core_invoke` op `10..19` membuktikan mutasi (mis. ingest auto-apply dan confirm) dipanggil **tepat satu kali** per pemanggilan dan hasilnya cocok dengan jumlah byte JSON.
- `README.md` — setelah implementasi selesai dan lulus tes, tambahkan bagian fitur deteksi/pengingat jam kebiasaan beserta batasannya.

---

## 13. Rencana Pengujian, Metrik & Tahapan Rilis

### 13.1 Tes unit Blood (murni — `src/tests/detection_tests.blood`)

1. **Waktu lokal & hari:** konversi `start_unix_sec` dengan offset positif (WIB `+420`) dan negatif (mis. `-300`) menghasilkan `date` dan `hour_local` yang benar termasuk saat melintas tengah malam; `day_type` benar untuk Senin (0) dan Sabtu/Minggu (1).
2. **Validasi `DetectionConfig`:** menolak threshold terbalik (`ask_threshold >= auto_threshold`), `record_mode` asing, `quiet_start` bukan `HH:MM` (`25:00`), `auto_expire_sec` terlalu kecil (`< 300`), `hours_ahead` `0` atau `> 24` untuk nudge plan; `quiet_start == quiet_end` menonaktifkan jam tenang.
3. **Jam tenang overnight (`22:00`–`06:00`):** pukul `23:30` dianggap jam tenang, pukul `05:59` jam tenang, pukul `06:00` bukan jam tenang, pukul `12:00` bukan jam tenang.
4. **Noise gate:** `motion_score = 14` dengan `hr_delta_bpm = .Some(25)` menghasilkan `total == 0` dan `action = "drop_low_score"`.
5. **Formula skor & konteks:**
   - Skenario meja (bagian 5.2) diuji persis angka ke-`total`-nya (`99`, `67`, `54`, `0`).
   - `gesture_bouts` 0 vs 1 vs 6 menghasilkan penyesuaian `-15`, `-8`, `+8`.
   - `activity_context` `"eating"` menurunkan skor lebih dari `ask_threshold` sehingga masuk `inbox_only` di kondisi default (skor murni 72 turun ke bawah 55).
6. **Aturan mode & jaminan bertanya:**
   - `confirm_only`: kandidat skor 95 tetap `applied_delta == 0` dan `status == "pending"`, `summary.sticks` tidak berubah.
   - `auto_then_ask` skor 85 `kind="motion"`: `applied_delta == 1` dan `notify_user == true`; saat sedang jam tenang (atau cooldown baru lewat 10 detik dari notifikasi sebelumnya, atau kuota harian habis) hasilnya **bukan** `auto_then_ask` melainkan `inbox_only` dengan `applied_delta == 0` (tidak ada auto-add diam-diam).
   - `auto_then_ask` untuk `kind = "habit_checkin"` tidak pernah menghasilkan `auto_then_ask` (maksimal `ask_now`).
   - `inbox_only`: skor 95 pun `notify_user == false` dan `applied_delta == 0`.
7. **Merge sesi & progres skor:**
   - Kandidat 1 (`bouts=1`, skor rendah -> `inbox_only`, `notified=false`), lalu 90 detik kemudian kandidat 2 beririsan waktunya (`bouts=6`, skor naik) -> ter-merge ke `candidate_id` yang sama, `event_id` kedua masuk `merged_event_ids`, dan karena sebelumnya belum pernah dinotifikasi serta kini skor >= `ask_threshold`, keputusan boleh menjadi `ask_now` dengan `notify_user == true` tepat sekali.
   - Pengiriman kandidat ke-3 untuk sesi yang sama setelah `notified == true` -> `merged_into_session`, `notify_user == false`, `applied_delta` tidak bertambah.
   - Setelah user `reject` kandidat sesi itu, kandidat baru 2 menit kemudian dengan `event_id` berbeda menghasilkan `drop_duplicate_session` (0 batang, 0 notifikasi); kandidat 20 menit kemudian (di luar jendela merge) diperlakukan sebagai sesi baru.
8. **Pembelajaran & anti-runaway:**
   - `< 5` sampel `pos` -> `habit_points == 0`.
   - Auto-apply yang dibiarkan sampai TTL (`auto_expire_reverts = false`) mempertahankan batang tetapi **tidak** menambah sampel `pos`.
   - Tiga penolakan `motion` pada `activity_context` yang sama menaikkan `R` menjadi `24`; penolakan pada `habit_checkin` tidak menambah `R` motion.
   - `respond_urge(choice=1)` mengubah status ke `resisted`, `applied_delta == 0`, `follow_up_after_sec == 300`, tanpa mengubah `learned`.

### 13.2 Tes FFI & file nyata (`src/tests/detection_ffi_tests.blood` memakai `std.r#test.TempDir`)

1. **Kompatibilitas mundur penuh:** buat hanya `smoking_count.json` format lama (tanpa `stick_events` dan `last_positive_stick_unix_sec`, tanpa file `smoking_detection.json`) -> panggil `smoking_get_today`, `smoking_add_sticks`, lalu `smoking_ingest_candidate` -> semuanya sukses, data lama utuh.
2. **Regresi `update_settings`:** setelah ada kandidat auto-apply (`stick_events` terisi), panggil `smoking_update_settings` lama lalu pastikan `stick_events` dan `last_positive_stick_unix_sec` **tidak hilang** (membuktikan perbaikan konstruktor `Store` di `src/ffi.blood`).
3. **Idempotensi tombol & retry jaringan:**
   - `ingest` dua kali dengan `event_id` sama -> `candidate_id` sama, tidak ada kandidat kedua.
   - `confirm` dua kali (`target_sticks = 1`) -> batang hanya bertambah **1** (kedua mengembalikan sukses, `changed` pertama `true`, kedua `false`).
   - `reject` dua kali pada kandidat auto-apply -> batang hanya berkurang sekali kembali ke angka awal (tidak minus, tidak mengurangi dua kali).
   - Konfirmasi lalu penolakan belakangan -> `reject` setelah `confirmed` mengembalikan `{"error": ...}` dan tidak mengubah batang.
4. **Serap undo manual (7.4):** auto-apply `+1` (5->6) -> `smoking_add_sticks` manual `-1` (6->5) -> `reject` dari notifikasi lama -> total tetap **5** (bukan 4), karena pengurangan manual sudah menyerap entri auto-apply.
5. **Proteksi file korup:** tulis teks `"RUSAK"` ke `smoking_detection.json` -> `smoking_ingest_candidate` mengembalikan `{"error":...}`, `smoking_detection.json` isinya tetap `"RUSAK"`, dan `smoking_count.json` tidak berubah sama sekali. Uji yang sama merusak `smoking_count.json` -> fungsi deteksi juga menolak menimpa.
6. **Simulasi crash di antara dua commit file:** siapkan kondisi `smoking_count.json` sudah berisi `stick_events` aktif untuk `candidate_id` X, sedangkan `smoking_detection.json` masih mencatat X berstatus `pending` (ditulis manual di tes) -> panggil `smoking_sweep_candidates` -> status X dipulihkan menjadi `confirmed`/`auto_applied` sesuai `source`, `applied_delta` sesuai `stick_events`, dan jumlah batang **tidak** bertambah lagi.
7. **Nudge plan deterministik & aman jadwal:** `smoking_sync_nudge_plan` dipanggil dua kali untuk rentang yang sama menghasilkan himpunan `candidate_id` identik (`created` panggilan kedua = `0`), seluruh `items` berada di luar jam tenang, berjarak >= 15 menit dari `reminder_times`, dan jumlahnya <= sisa kuota `max_notifications_per_day`.
8. **Batas ukuran buffer single-pass 64 KiB:** buat kondisi maksimum (32 kandidat `pending` semua berstatus non-terminal dengan seluruh string `place_tag` 32 karakter dan `merged_event_ids` penuh) lalu panggil `smoking_sweep_candidates` / `smoking_ingest_candidate` -> assert panjang JSON yang dikembalikan `< 65536` byte. (Pola persis assert `< 2048` yang sudah dipakai di `src/tests/ffi_tests.blood`.)
9. **Alur lengkap HP-only di Blood (uji simulasi waktu maju):** tanpa jam tangan, bangun 10 sampel `pos` pada jam `07:00`–`08:00` melalui konfirmasi kandidat di hari berbeda -> panggil `smoking_sync_nudge_plan` pada pukul `06:00` -> hasil `items` memuat slot jam 7 dengan teks nudge Indonesia -> konfirmasi "Tadi merokok" -> `DaySummary.sticks` hari itu bertambah 1; atau `respond_urge(choice=1)` -> batang tetap dan pesan dukungan keluar.

### 13.3 Tes end-to-end wrapper native (host + perangkat nyata)

- **Di Mac (bisa dijalankan dengan perintah yang sudah ada):**
  - Perluas `./scripts/test-host-bridge.sh` agar tetap menjalankan 9 FFI lama (memastikan nol regresi pada fitur yang sudah berjalan) ditambah tes baru `tests/swift_main.swift` dan `tests/bridge_host_test.c` untuk 10 op baru.
  - Jalankan `blood check`, `blood test`, `blood lint` (semuanya harus lulus dan 0 temuan).
  - Typecheck strict Swift (`swiftc -typecheck -target arm64-apple-macosx13.0`) untuk file iOS baru.
- **Yang wajib diuji pada perangkat fisik (tidak bisa digantikan simulator):**
  - **Simulator Apple Watch / Wear OS tidak menghasilkan sinyal accelerometer/gyroscope pola gerakan tangan ke mulut yang nyata.** Simulator hanya layak untuk menguji *plumbing*: `WatchConnectivity` / `MessageClient` antar emulator, antrean outbox saat koneksi diputus-sambung, tampilan notifikasi & tombol aksi, serta pembukaan layar konfirmasi dari tombol `.foreground`.
  - Akurasi detektor gerak, konsumsi baterai 1 jam sesi aktif, sampling HR HealthKit, dan false positive saat **makan, minum kopi/teh, menggaruk wajah, menyisir rambut, mengetik di laptop, menyetir mobil** wajib diuji pada **Apple Watch / Wear OS fisik yang dipakai di pergelangan tangan orang yang bergerak bebas**.
  - Uji skenario dunia nyata yang penting: HP tertinggal di meja saat user merokok memakai jam (pastikan antrean `WatchConnectivity` / `MessageClient` mengirim saat HP dijangkau kembali, kandidat yang datang terlambat tetap memakai `date` kejadian dan tidak dobel saat user sudah tap manual di HP); menekan tombol notifikasi saat HP terkunci; mematikan izin notifikasi lalu memastikan `auto_then_ask` tidak menambah batang diam-diam tanpa konfirmasi yang terlihat.

### 13.4 Metrik keberhasilan fitur (agar tidak gagal karena lelah notifikasi)

Dalam riset deteksi perilaku *just-in-time*, penyebab utama fitur dihapus user bukan "kurang canggih modelnya", melainkan **terlalu sering salah tebak** atau **bertanya terlalu sering untuk satu batang**. Karena itu target keberhasilan yang dipantau secara lokal di aplikasi (halaman statistik deteksi pribadi, tanpa mengirim data ke mana pun):

| Metrik lokal | Cara hitung dari data Blood | Target sehat sebelum menaikkan otomatisasi |
|---|---|---|
| **Precision jawaban (`confirm_only`)** | `jumlah confirmed dari kind=motion / (jumlah confirmed + rejected dari kind=motion)` (dari kandidat yang benar-benar `notified = true`) | Minimal **70–80%** setelah 2 minggu. Bila di bawah 60%, naikkan `ask_threshold` (mis. 55 -> 65) atau nonaktifkan notifikasi gerak dan pindah ke `inbox_only`/HP-only. |
| **Beban notifikasi salah per hari** | Rata-rata `rejected` (dari kandidat `notified`) per hari | Idealnya **<= 2 kali/hari**. Di atas 4 kali/hari, UX mulai mengganggu dan user cenderung mematikan fitur. |
| **Rasio pembatalan auto-apply** | `jumlah reversed / jumlah auto_applied` (dari riwayat kandidat) | Harus **< 15–20%** sebelum user disarankan memakai `auto_then_ask` sebagai default. UI sebaiknya hanya menampilkan opsi `auto_then_ask` dengan label peringatan bahwa ini fitur tebakan yang selalu bisa dibatalkan. |
| **Rasio sesi dobel** | Kandidat non-merge per batang yang terkonfirmasi | Jauh di bawah 1 notifikasi per batang berkat merge `session_merge_window_sec`; indikator kalau merge window perlu dinaikkan (mis. 4 -> 6 menit) bila user sering merokok dua batang berdekatan ("chain smoking" — diskusikan trade-off: chain smoker memang merokok lagi < 10 menit, jadi jendela merge terlalu lebar bisa menggabungkan **2 batang berbeda** jadi 1! Karena itu default `session_merge_window_sec = 240` detik (4 menit) merupakan kompromi yang disengaja, dan konfirmasi kandidat menyediakan `target_sticks` / "Jumlah lain" bila ternyata 2 batang. Cantumkan trade-off ini di UI pengaturan). |
| **Keberhasilan intervensi nudge HP-only** | `resisted / (resisted + confirm dari habit_checkin)` | Bukan angka yang harus "tinggi" dengan memaksa, tetapi dipakai untuk menunjukkan progres positif ke user ("Minggu ini Anda berhasil melewati 6 godaan pada jam rawan") — memperkuat motivasi berhenti tanpa rasa bersalah. |

**Prinsip UX pendampingan berhenti:** aplikasi tidak boleh memarahi user ketika ia mengonfirmasi merokok. Semua pesan mengikuti gaya `DaySummary.message` yang sudah ada: jujur soal angka batas, mendukung langkah kecil, dan merayakan `clean_streak` atau keberhasilan menahan satu godaan (`resisted`).

### 13.5 Tahapan implementasi yang disarankan (setelah desain ini disetujui)

1. **Tahap 1 — Core Blood & FFI lengkap + tes Blood (tanpa sensor dulu):**
   - Implementasi 5 file Blood baru, penyesuaian kecil `Store`/`mutate_day`/`op_update_settings`, tambah 10 simbol `package.blood`, 2 file tes baru.
   - Target lolos: `blood check`, `blood test` (14 lama + tes baru), `blood lint` 0 temuan.
   - Hasil tahap ini sudah bisa dipakai **HP-only penuh** lewat wrapper native tanpa perlu jam tangan sama sekali (karena pilar konteks & self-report murni berjalan dari Blood).
2. **Tahap 2 — Wrapper FFI Swift/Kotlin + notifikasi tombol aksi + alur HP-only end-to-end:**
   - `SmokingCandidates.swift`, `SmokingCandidateNotifications.swift`, op JNI `10..19` + `SmokingCandidates.kt`, `SmokingCandidateReceiver.kt`, penambahan tes host di `tests/swift_main.swift` dan `tests/bridge_host_test.c` yang dijalankan lewat `scripts/test-host-bridge.sh` di Mac.
   - Pada tahap ini fitur "HP saja (tanpa jam)" sudah utuh dan bisa diuji di project iOS/Android pengguna.
3. **Tahap 3 — Integrasi perangkat jam (opsional per platform, bisa dipilih salah satu dulu):**
   - Apple Watch: `WatchMotionDetector` heuristik (tanpa ML dulu), `WatchOutboxAndBridge`, sesi pantau opt-in 30/60/120 menit + jendela jam rawan, tombol aksi di Watch.
   - Wear OS: `SmokingSensorService` FGS `health` + heuristic bout detector, `WearCandidateSyncService` (`MessageClient`) atau notifikasi kandidat lokal di Wear dengan pesan `verdict` ke HP.
4. **Tahap 4 — Kalibrasi & ML personal (setelah ada data gerak nyata dari perangkat fisik):**
   - Tambah fitur *Rekam Latihan Berlabel* (user menandai 5 menit "Sedang merokok" vs 5 menit "Makan/minum/aktivitas lain"; rekaman fitur jendela disimpan di file latihan terpisah di perangkat, tidak pernah diunggah, dan user bisa mengekspor/menghapusnya).
   - Latih model klasifikasi jendela 2 detik (mis. model ringan 1D-CNN / Random Forest pada fitur statistik jendela — Random Forest/gradient boosting pada fitur statistik seperti mean, std, energi, kurtosis, dominan frekuensi FFT sering lebih hemat baterai dan lebih cepat dilatih daripada deep network untuk data kecil) -> konversi ke Core ML / TFLite sesuai kontrak tensor di bagian 10.
   - Bandingkan precision/latency model ML terhadap heuristic baseline pada data pengguna yang sama; aktifkan ML hanya bila terbukti lebih presisi di perangkat fisik.

---

*Akhir dokumen desain. Tidak ada perubahan kode produksi yang dilakukan pada tahap ini.*

