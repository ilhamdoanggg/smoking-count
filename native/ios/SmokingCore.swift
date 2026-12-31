import Foundation

// MARK: - Models (cocok persis dengan JSON dari Blood core)

public struct SmokingUserProfile: Codable, Equatable {
    public var onboarding_completed: Bool
    public var completed_unix_sec: Int64
    /// "quit" (ingin berhenti), "reduce" (ingin mengurangi), "monitor" (hanya memantau/analisis)
    public var goal: String
    public var daily_cigarettes_estimate: UInt64
    /// "pagi"|"setelah_makan"|"saat_stres"|"sosial"|"malam"|"lainnya" atau ""
    public var smoking_trigger: String
    public var wants_reminder_support: Bool
    public var motivation: String
    public var language: String

    enum CodingKeys: String, CodingKey {
        case onboarding_completed
        case completed_unix_sec
        case goal
        case daily_cigarettes_estimate
        case smoking_trigger
        case wants_reminder_support
        case motivation
        case language
    }

    public init(
        onboarding_completed: Bool = false,
        completed_unix_sec: Int64 = 0,
        goal: String = "monitor",
        daily_cigarettes_estimate: UInt64 = 0,
        smoking_trigger: String = "",
        wants_reminder_support: Bool = false,
        motivation: String = "",
        language: String = "id"
    ) {
        self.onboarding_completed = onboarding_completed
        self.completed_unix_sec = completed_unix_sec
        self.goal = goal
        self.daily_cigarettes_estimate = daily_cigarettes_estimate
        self.smoking_trigger = smoking_trigger
        self.wants_reminder_support = wants_reminder_support
        self.motivation = motivation
        self.language = SmokingI18n.normalizeLanguageTag(language)
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.onboarding_completed = try c.decodeIfPresent(Bool.self, forKey: .onboarding_completed) ?? false
        self.completed_unix_sec = try c.decodeIfPresent(Int64.self, forKey: .completed_unix_sec) ?? 0
        self.goal = try c.decodeIfPresent(String.self, forKey: .goal) ?? "monitor"
        self.daily_cigarettes_estimate = try c.decodeIfPresent(UInt64.self, forKey: .daily_cigarettes_estimate) ?? 0
        self.smoking_trigger = try c.decodeIfPresent(String.self, forKey: .smoking_trigger) ?? ""
        self.wants_reminder_support = try c.decodeIfPresent(Bool.self, forKey: .wants_reminder_support) ?? false
        self.motivation = try c.decodeIfPresent(String.self, forKey: .motivation) ?? ""
        let rawLang = try c.decodeIfPresent(String.self, forKey: .language) ?? "id"
        self.language = SmokingI18n.normalizeLanguageTag(rawLang)
    }
}

public struct SmokingSettings: Codable, Equatable {
    public var pack_size: UInt64
    public var daily_limit_sticks: UInt64
    public var warn_percent: UInt64
    public var reminder_enabled: Bool
    public var reminder_times: [String]
    public var price_per_pack: UInt64

    public init(
        pack_size: UInt64 = 20,
        daily_limit_sticks: UInt64 = 10,
        warn_percent: UInt64 = 80,
        reminder_enabled: Bool = false,
        reminder_times: [String] = ["09:00", "20:00"],
        price_per_pack: UInt64 = 0
    ) {
        self.pack_size = pack_size
        self.daily_limit_sticks = daily_limit_sticks
        self.warn_percent = warn_percent
        self.reminder_enabled = reminder_enabled
        self.reminder_times = reminder_times
        self.price_per_pack = price_per_pack
    }
}

public struct DaySummary: Codable, Equatable {
    public let date: String
    public let sticks: UInt64
    public let pack_size: UInt64
    public let full_packs: UInt64
    /// Jumlah bungkus dikali 100 (contoh: 75 berarti 0,75 bungkus).
    public let packs_x100: UInt64
    public let remaining_in_pack: UInt64
    /// "clean" | "ok" | "warning" | "exceeded"
    public let status: String
    public let limit_sticks: UInt64
    public let percent_of_limit: UInt64
    public let remaining_to_limit: Int64
    public let clean_streak: UInt64
    public let spent: UInt64
    public let message: String
    public let recorded: Bool
    public let updated_unix_sec: Int64

    /// Nilai bungkus pecahan (mis. 0.75) siap ditampilkan dengan NumberFormatter.
    public var packsDecimal: Double {
        Double(packs_x100) / 100.0
    }
}

public struct PeriodSummary: Codable, Equatable {
    public let kind: String
    public let start_date: String
    public let end_date: String
    public let days_in_period: UInt64
    public let elapsed_days: UInt64
    public let total_sticks: UInt64
    public let full_packs: UInt64
    public let packs_x100: UInt64
    public let avg_sticks_x100: UInt64
    public let days_smoked: UInt64
    public let clean_days: UInt64
    public let exceeded_days: UInt64
    public let recorded_days: UInt64
    public let total_spent: UInt64
    public let days: [DaySummary]
}

public enum SmokingCoreError: Error, LocalizedError {
    case core(String)
    case trap(code: Int32, message: String)
    case invalidResponse(String)

    public var errorDescription: String? {
        switch self {
        case .core(let msg): return msg
        case .trap(let code, let msg): return "Blood trap \(code): \(msg)"
        case .invalidResponse(let msg): return msg
        }
    }
}

/// Wrapper Swift untuk library Blood `smoking_count` (100% offline, file lokal atomik).
///
/// Seluruh state dibaca/ditulis Blood langsung ke `<directory>/smoking_count.json`.
/// Kelas ini thread-safe (dilindungi `NSLock` dan mendaftarkan thread ke runtime Blood).
public final class SmokingCore: @unchecked Sendable {
    /// Buffer kerja dipakai ulang di bawah `lock`.
    /// Mutasi Blood (DaySummary / Settings) selalu < 2048 byte; kita sediakan 64 KiB agar aman single-pass.
    private static let initialScratchSize = 64 * 1024

    private let directory: String
    private let lock = NSLock()
    private var scratch: [UInt8]
    private let decoder = JSONDecoder()
    private let encoder = JSONEncoder()

    public init(directory: URL) {
        self.directory = directory.path
        self.scratch = [UInt8](repeating: 0, count: Self.initialScratchSize)
    }

    /// Lokasi default yang disarankan di iOS: Application Support/SmokingCount.
    public static func defaultCore(fileManager: FileManager = .default) throws -> SmokingCore {
        let base = try fileManager.url(
            for: .applicationSupportDirectory,
            in: .userDomainMask,
            appropriateFor: nil,
            create: true
        )
        return SmokingCore(directory: base.appendingPathComponent("SmokingCount", isDirectory: true))
    }

    // MARK: - Hari ini & tap pencatatan

    public func getToday(now: Date = Date()) throws -> DaySummary {
        let data = try callOut { out, cap in
            withBytes(directory) { dp, dn in
                smoking_get_today(dp, dn, Int64(now.timeIntervalSince1970), Int32(currentOffsetMinutes(now)), out, cap)
            }
        }
        return try decode(DaySummary.self, from: data)
    }

    public func getDay(_ date: String, now: Date = Date()) throws -> DaySummary {
        let data = try callOut { out, cap in
            withBytes2(directory, date) { dp, dn, tp, tn in
                smoking_get_day(dp, dn, tp, tn, Int64(now.timeIntervalSince1970), Int32(currentOffsetMinutes(now)), out, cap)
            }
        }
        return try decode(DaySummary.self, from: data)
    }

    /// Menambah `delta` batang hari ini (`+1` batang, `-1` undo, `+pack_size` untuk +1 bungkus).
    public func addSticksToday(_ delta: Int64, now: Date = Date()) throws -> DaySummary {
        let today = Self.dayString(now)
        return try addSticks(on: today, delta: delta, now: now)
    }

    public func addStickToday(now: Date = Date()) throws -> DaySummary {
        try addSticksToday(1, now: now)
    }

    public func addPackToday(now: Date = Date()) throws -> DaySummary {
        let size = try Int64(getSettings().pack_size)
        return try addSticksToday(size, now: now)
    }

    public func undoStickToday(now: Date = Date()) throws -> DaySummary {
        try addSticksToday(-1, now: now)
    }

    /// Menambah `delta` batang pada tanggal `YYYY-MM-DD` tertentu (mis. koreksi hari kemarin).
    public func addSticks(on date: String, delta: Int64, now: Date = Date()) throws -> DaySummary {
        let data = try callMutating { out, cap in
            withBytes2(directory, date) { dp, dn, tp, tn in
                smoking_add_sticks(dp, dn, tp, tn, delta, Int64(now.timeIntervalSince1970), out, cap)
            }
        }
        return try decode(DaySummary.self, from: data)
    }

    /// Menetapkan jumlah batang secara absolut untuk tanggal `YYYY-MM-DD`.
    public func setSticks(_ sticks: UInt64, on date: String, now: Date = Date()) throws -> DaySummary {
        let data = try callMutating { out, cap in
            withBytes2(directory, date) { dp, dn, tp, tn in
                smoking_set_sticks(dp, dn, tp, tn, sticks, Int64(now.timeIntervalSince1970), out, cap)
            }
        }
        return try decode(DaySummary.self, from: data)
    }

    // MARK: - Riwayat hari / minggu / bulan

    /// Ringkasan minggu (Senin-Minggu) yang memuat `anchorDate` (`YYYY-MM-DD`).
    public func getWeek(anchorDate: String, now: Date = Date()) throws -> PeriodSummary {
        let today = Self.dayString(now)
        let data = try callOut { out, cap in
            withBytes3(directory, anchorDate, today) { dp, dn, ap, an, tp, tn in
                smoking_get_week(dp, dn, ap, an, tp, tn, out, cap)
            }
        }
        return try decode(PeriodSummary.self, from: data)
    }

    /// Minggu ini.
    public func getThisWeek(now: Date = Date()) throws -> PeriodSummary {
        try getWeek(anchorDate: Self.dayString(now), now: now)
    }

    /// Minggu lalu (mundur 7 hari dari hari ini).
    public func getLastWeek(now: Date = Date()) throws -> PeriodSummary {
        try getWeek(anchorDate: Self.dayString(offsetDays: -7, from: now), now: now)
    }

    /// Ringkasan bulan kalender (`month` 1...12).
    public func getMonth(year: UInt64, month: UInt64, now: Date = Date()) throws -> PeriodSummary {
        let today = Self.dayString(now)
        let data = try callOut { out, cap in
            withBytes2(directory, today) { dp, dn, tp, tn in
                smoking_get_month(dp, dn, year, month, tp, tn, out, cap)
            }
        }
        return try decode(PeriodSummary.self, from: data)
    }

    public func getThisMonth(now: Date = Date()) throws -> PeriodSummary {
        let comp = Calendar.current.dateComponents([.year, .month], from: now)
        return try getMonth(year: UInt64(comp.year ?? 1970), month: UInt64(comp.month ?? 1), now: now)
    }

    public func getLastMonth(now: Date = Date()) throws -> PeriodSummary {
        let prev = Calendar.current.date(byAdding: .month, value: -1, to: now) ?? now
        let comp = Calendar.current.dateComponents([.year, .month], from: prev)
        return try getMonth(year: UInt64(comp.year ?? 1970), month: UInt64(comp.month ?? 1), now: now)
    }

    /// Daftar ringkasan harian dari `fromDate` sampai `toDate` (`YYYY-MM-DD`, inklusif).
    public func getHistory(from fromDate: String, to toDate: String, now: Date = Date()) throws -> [DaySummary] {
        let today = Self.dayString(now)
        let data = try callOut { out, cap in
            withBytes4(directory, fromDate, toDate, today) { dp, dn, fp, fn, tp, tn, p2, n2 in
                smoking_get_history(dp, dn, fp, fn, tp, tn, p2, n2, out, cap)
            }
        }
        return try decode([DaySummary].self, from: data)
    }

    // MARK: - Pengaturan & pengingat berhenti

    public func getSettings() throws -> SmokingSettings {
        let data = try callOut { out, cap in
            withBytes(directory) { dp, dn in
                smoking_get_settings(dp, dn, out, cap)
            }
        }
        return try decode(SmokingSettings.self, from: data)
    }

    public func updateSettings(_ settings: SmokingSettings) throws -> SmokingSettings {
        let jsonData = try encoder.encode(settings)
        let jsonString = String(decoding: jsonData, as: UTF8.self)
        let data = try callMutating { out, cap in
            withBytes2(directory, jsonString) { dp, dn, jp, jn in
                smoking_update_settings(dp, dn, jp, jn, out, cap)
            }
        }
        return try decode(SmokingSettings.self, from: data)
    }

    // MARK: - Profil onboarding / kuesioner tujuan

    public func getProfile() throws -> SmokingUserProfile {
        let data = try callOut { out, cap in
            withBytes(directory) { dp, dn in
                smoking_get_profile(dp, dn, out, cap)
            }
        }
        let profile = try decode(SmokingUserProfile.self, from: data)
        SmokingI18n.saveLanguage(profile.language)
        return profile
    }

    /// Menyimpan profil onboarding/kuesioner (lokal, atomik).
    /// Bila `onboarding_completed` true dan `completed_unix_sec` 0, otomatis diisi waktu sekarang.
    public func updateProfile(_ profile: SmokingUserProfile, now: Date = Date()) throws -> SmokingUserProfile {
        var p = profile
        if p.onboarding_completed && p.completed_unix_sec == 0 {
            p.completed_unix_sec = Int64(now.timeIntervalSince1970)
        }
        let body = try encoder.encode(p)
        let bodyStr = String(decoding: body, as: UTF8.self)
        let data = try callMutating { out, cap in
            withBytes2(directory, bodyStr) { dp, dn, jp, jn in
                smoking_update_profile(dp, dn, jp, jn, out, cap)
            }
        }
        let saved = try decode(SmokingUserProfile.self, from: data)
        SmokingI18n.saveLanguage(saved.language)
        return saved
    }

    // MARK: - Bahasa (i18n)

    public func getLanguage() throws -> String {
        try getProfile().language
    }

    @discardableResult
    public func setLanguage(_ language: String) throws -> SmokingUserProfile {
        var profile = try getProfile()
        profile.language = SmokingI18n.normalizeLanguageTag(language)
        return try updateProfile(profile)
    }

    // MARK: - Helper tanggal lokal

    public static func dayString(_ date: Date = Date()) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone.current
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: date)
    }

    public static func dayString(offsetDays days: Int, from date: Date = Date()) -> String {
        let shifted = Calendar.current.date(byAdding: .day, value: days, to: date) ?? date
        return dayString(shifted)
    }

    private func currentOffsetMinutes(_ date: Date) -> Int {
        TimeZone.current.secondsFromGMT(for: date) / 60
    }

    // MARK: - Mekanisme FFI (two-pass untuk baca, single-pass untuk mutasi)

    /// Untuk fungsi baca murni (`get_*`, `get_history`): panggil dengan `NULL,0` untuk ukur ukuran JSON,
    /// lalu panggil sekali lagi untuk mengisi buffer. Aman karena fungsi baca tidak mengubah data.
    private func callOut(_ invoke: (UnsafeMutablePointer<UInt8>?, Int) -> UInt64) throws -> Data {
        lock.lock()
        defer { lock.unlock() }

        blood_thread_enter()
        defer { blood_thread_leave() }

        let needed = invoke(nil, 0)
        if needed == 0 {
            throw currentTrapOrInvalid("Respons Blood kosong (0 byte)")
        }
        guard needed < 64 * 1024 * 1024 else {
            throw SmokingCoreError.invalidResponse("Respons Blood terlalu besar: \(needed) byte")
        }
        if scratch.count < Int(needed) {
            scratch = [UInt8](repeating: 0, count: Int(needed))
        }

        let wrote = scratch.withUnsafeMutableBufferPointer { ptr in
            invoke(ptr.baseAddress, Int(needed))
        }
        guard wrote > 0, Int(wrote) <= Int(needed) else {
            throw currentTrapOrInvalid("Gagal menulis respons Blood ke buffer (wrote=\(wrote), need=\(needed))")
        }
        return Data(scratch[0..<Int(wrote)])
    }

    /// Untuk fungsi mutasi (`add_sticks`, `set_sticks`, `update_settings`): WAJIB dipanggil HANYA SEKALI
    /// agar perubahan tidak dieksekusi dua kali. Menggunakan `scratch` sebesar minimal 64 KiB.
    private func callMutating(_ invoke: (UnsafeMutablePointer<UInt8>?, Int) -> UInt64) throws -> Data {
        lock.lock()
        defer { lock.unlock() }

        if scratch.count < Self.initialScratchSize {
            scratch = [UInt8](repeating: 0, count: Self.initialScratchSize)
        }

        blood_thread_enter()
        defer { blood_thread_leave() }

        let wrote = scratch.withUnsafeMutableBufferPointer { ptr in
            invoke(ptr.baseAddress, ptr.count)
        }
        guard wrote > 0, Int(wrote) <= scratch.count else {
            throw currentTrapOrInvalid("Respons mutasi Blood melebihi buffer (wrote=\(wrote))")
        }
        return Data(scratch[0..<Int(wrote)])
    }

    private func currentTrapOrInvalid(_ fallback: String) -> SmokingCoreError {
        let code = blood_last_trap_code()
        if code != 0 {
            let msg = blood_last_trap_msg().map { String(cString: $0) } ?? "trap"
            return .trap(code: code, message: msg)
        }
        return .invalidResponse(fallback)
    }

    private func decode<T: Decodable>(_ type: T.Type, from data: Data) throws -> T {
        // Jika Blood mengembalikan {"error": "..."}, lempar pesan error yang jelas.
        if let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
           let errMsg = obj["error"] as? String {
            throw SmokingCoreError.core(errMsg)
        }
        do {
            return try decoder.decode(type, from: data)
        } catch {
            throw SmokingCoreError.invalidResponse("Gagal decode JSON \(type): \(error.localizedDescription)")
        }
    }

    // Pembantu pointer byte UTF-8 agar bebas alokasi C string dan aman untuk karakter non-ASCII.

    private func withBytes<R>(_ a: String, _ body: (UnsafePointer<UInt8>?, Int) -> R) -> R {
        let bytes = Array(a.utf8)
        if bytes.isEmpty { return body(nil, 0) }
        return bytes.withUnsafeBufferPointer { body($0.baseAddress, $0.count) }
    }

    private func withBytes2<R>(_ a: String, _ b: String, _ body: (UnsafePointer<UInt8>?, Int, UnsafePointer<UInt8>?, Int) -> R) -> R {
        withBytes(a) { ap, an in
            withBytes(b) { bp, bn in body(ap, an, bp, bn) }
        }
    }

    private func withBytes3<R>(_ a: String, _ b: String, _ c: String, _ body: (UnsafePointer<UInt8>?, Int, UnsafePointer<UInt8>?, Int, UnsafePointer<UInt8>?, Int) -> R) -> R {
        withBytes2(a, b) { ap, an, bp, bn in
            withBytes(c) { cp, cn in body(ap, an, bp, bn, cp, cn) }
        }
    }

    private func withBytes4<R>(_ a: String, _ b: String, _ c: String, _ d: String, _ body: (UnsafePointer<UInt8>?, Int, UnsafePointer<UInt8>?, Int, UnsafePointer<UInt8>?, Int, UnsafePointer<UInt8>?, Int) -> R) -> R {
        withBytes2(a, b) { ap, an, bp, bn in
            withBytes2(c, d) { cp, cn, ep, en in body(ap, an, bp, bn, cp, cn, ep, en) }
        }
    }
}
