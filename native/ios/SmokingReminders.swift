import Foundation
import UserNotifications

/// Penjadwal notifikasi lokal iOS untuk pengingat berhenti merokok.
///
/// Tidak membutuhkan internet atau backend: seluruhnya memakai `UNUserNotificationCenter` lokal.
public enum SmokingReminders {
    private static let idPrefix = "smoking_count.daily."
    private static let instantId = "smoking_count.limit_warning"
    private static let lastWarnKey = "smoking_count.last_limit_warning_ts"

    /// Minta izin notifikasi ke pengguna.
    public static func requestAuthorization() async throws -> Bool {
        try await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])
    }

    /// Menyelaraskan jadwal pengingat harian sesuai `settings` (batalkan lama, pasang jadwal baru).
    public static func syncSchedule(settings: SmokingSettings, language: String? = nil) async throws {
        let center = UNUserNotificationCenter.current()
        let pending = await center.pendingNotificationRequests()
        let ours = pending.map(\.identifier).filter { $0.hasPrefix(idPrefix) }
        center.removePendingNotificationRequests(withIdentifiers: ours)

        guard settings.reminder_enabled else { return }

        let strings = SmokingI18n.strings(for: language)

        for time in settings.reminder_times {
            let parts = time.split(separator: ":")
            guard parts.count == 2, let hour = Int(parts[0]), let minute = Int(parts[1]) else { continue }

            let content = UNMutableNotificationContent()
            content.title = strings.dailyReminderTitle
            content.body = strings.dailyReminderBody
            content.sound = .default

            var comps = DateComponents()
            comps.hour = hour
            comps.minute = minute
            let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: true)
            let req = UNNotificationRequest(
                identifier: "\(idPrefix)\(time)",
                content: content,
                trigger: trigger
            )
            try await center.add(req)
        }
    }

    /// Menampilkan notifikasi lokal segera ketika status hari mendekati/melebihi batas (`warning`/`exceeded`).
    /// Diberi jeda minimum 2 jam antar notifikasi peringatan supaya tidak mengganggu namun tetap mengingatkan berhenti.
    public static func notifyLimitIfNeeded(
        _ day: DaySummary,
        minimumIntervalSeconds: TimeInterval = 2 * 3600,
        language: String? = nil
    ) async {
        guard day.status == "warning" || day.status == "exceeded" else { return }
        let now = Date().timeIntervalSince1970
        let last = UserDefaults.standard.double(forKey: lastWarnKey)
        if last > 0 && now - last < minimumIntervalSeconds { return }
        UserDefaults.standard.set(now, forKey: lastWarnKey)

        let strings = SmokingI18n.strings(for: language)
        let content = UNMutableNotificationContent()
        content.title = day.status == "exceeded" ? strings.limitExceededTitle : strings.limitWarningTitle
        content.body = day.message
        content.sound = .default

        let req = UNNotificationRequest(
            identifier: instantId,
            content: content,
            trigger: nil
        )
        try? await UNUserNotificationCenter.current().add(req)
    }
}
