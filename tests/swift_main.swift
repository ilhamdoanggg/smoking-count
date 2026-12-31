import Foundation

// Pengujian end-to-end Swift <-> Blood cdylib di host macOS.
// Menjalankan wrapper produksi `native/ios/SmokingCore.swift` persis seperti yang dipakai di iOS.

func check(_ cond: Bool, _ msg: String) {
    if !cond {
        print("ASSERT FAILED: \(msg)")
        exit(1)
    }
}

do {
    let tmp = FileManager.default.temporaryDirectory.appendingPathComponent("sc_swift_test_\(UUID().uuidString)", isDirectory: true)
    defer { try? FileManager.default.removeItem(at: tmp) }
    let core = SmokingCore(directory: tmp)

    var today = try core.getToday()
    check(today.sticks == 0 && today.status == "clean", "hari awal harus 0 batang dan clean")

    // Tap +1 sebanyak 8 kali: pada limit default 10, warn 80% -> status warning di batang ke-8.
    for expected in 1...8 {
        today = try core.addStickToday()
        check(today.sticks == UInt64(expected), "harus tepat \(expected) batang, dapat \(today.sticks)")
    }
    check(today.status == "warning", "8 dari limit 10 harus warning, dapat \(today.status)")

    // Undo -1 -> kembali ke 7 dan status ok.
    today = try core.undoStickToday()
    check(today.sticks == 7 && today.status == "ok", "undo harus 7 batang ok, dapat \(today.sticks) \(today.status)")

    // +1 bungkus (20 batang) -> 27 batang = 1,35 bungkus, exceeded.
    today = try core.addPackToday()
    check(today.sticks == 27, "27 batang setelah +1 bungkus, dapat \(today.sticks)")
    check(today.full_packs == 1 && today.remaining_in_pack == 7, "full_packs/remaining salah")
    check(today.status == "exceeded", "status harus exceeded")
    check(abs(today.packsDecimal - 1.35) < 0.0001, "packsDecimal harus 1.35")

    // Koreksi manual tanggal kemarin & set absolut.
    let yesterday = SmokingCore.dayString(offsetDays: -1)
    let y = try core.setSticks(5, on: yesterday)
    check(y.date == yesterday && y.sticks == 5, "setSticks kemarin salah")

    // Riwayat minggu ini, minggu lalu, bulan ini, bulan lalu, dan rentang hari.
    let wk = try core.getThisWeek()
    check(wk.days.count == 7 && wk.kind == "week", "week summary tidak valid")
    let lastWk = try core.getLastWeek()
    check(lastWk.kind == "week" && lastWk.days.count == 7, "last week summary tidak valid")
    let m = try core.getThisMonth()
    let lm = try core.getLastMonth()
    check(m.kind == "month" && lm.kind == "month", "month summary tidak valid")

    let hist = try core.getHistory(from: yesterday, to: SmokingCore.dayString())
    check(hist.count == 2, "history 2 hari harus mengembalikan 2 elemen")

    // Pengaturan: normalisasi jadwal (unik + terurut) dan persistensi.
    var cfg = try core.getSettings()
    cfg.daily_limit_sticks = 5
    cfg.warn_percent = 50
    cfg.reminder_enabled = true
    cfg.reminder_times = ["21:00", "07:00", "07:00"]
    cfg.pack_size = 16
    let saved = try core.updateSettings(cfg)
    check(saved.pack_size == 16, "pack_size harus tersimpan 16")
    check(saved.reminder_times == ["07:00", "21:00"], "jadwal pengingat harus unik & terurut")

    // Instance baru membaca file yang sama -> data persisten di disk.
    let core2 = SmokingCore(directory: tmp)
    let reloaded = try core2.getToday()
    check(reloaded.sticks == 27, "reload dari disk harus 27 batang, dapat \(reloaded.sticks)")
    check(reloaded.pack_size == 16, "reload pack_size harus 16")
    check(FileManager.default.fileExists(atPath: tmp.appendingPathComponent("smoking_count.json").path), "file JSON harus ada")

    // Validasi settings salah -> error berbahasa Indonesia, data lama tidak rusak.
    var badCfg = cfg
    badCfg.pack_size = 0
    var caught = false
    do {
        _ = try core2.updateSettings(badCfg)
    } catch let e as SmokingCoreError {
        caught = true
        check(e.localizedDescription.contains("pack_size"), "pesan error harus menyebut pack_size")
    }
    check(caught, "updateSettings pack_size=0 harus melempar error")
    check(try core2.getSettings().pack_size == 16, "settings lama harus tetap utuh setelah update gagal")

    // File korup tidak ditimpa diam-diam.
    let fileURL = tmp.appendingPathComponent("smoking_count.json")
    try "BUKAN JSON".write(to: fileURL, atomically: true, encoding: .utf8)
    var corruptCaught = false
    do {
        _ = try core2.getToday()
    } catch SmokingCoreError.core {
        corruptCaught = true
    }
    check(corruptCaught, "file korup harus melempar error core, bukan diam-diam reset")
    let raw = try String(contentsOf: fileURL, encoding: .utf8)
    check(raw == "BUKAN JSON", "isi file korup tidak boleh ditimpa")

    print("OK: Semua pengujian Swift end-to-end terhadap Blood core LULUS")
} catch {
    print("FAILED: \(error)")
    exit(1)
}
