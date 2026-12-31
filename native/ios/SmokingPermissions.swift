import Foundation
import UserNotifications

/// Status izin notifikasi yang dibutuhkan fitur pengingat.
/// (Dibuat agar mudah ditampilkan di UI tanpa bergantung langsung ke enum sistem di semua layer.)
public enum SmokingNotificationPermissionStatus: String, Codable, Equatable {
    case notDetermined
    case granted
    case denied
}

/// Helper izin untuk pembukaan pertama aplikasi (iOS).
///
/// Fitur yang aktif saat ini hanya membutuhkan izin **notifikasi lokal**:
/// - pengingat harian (`SmokingReminders.syncSchedule`)
/// - peringatan batas rokok harian (`SmokingReminders.notifyLimitIfNeeded`)
///
/// Tidak meminta izin lokasi, kamera, mikrofon, kontak, HealthKit, atau sensor gerak
/// karena fitur saat ini tidak membutuhkannya. (Izin HealthKit/sensor gerak baru relevan
/// bila fitur deteksi smartwatch/watch sesuai desain di docs/design-smartwatch-detection.md diaktifkan.)
public enum SmokingPermissions {
    private static let firstLaunchHandledKey = "smoking_count.permissions.first_launch_handled"

    /// True bila ini pembukaan pertama aplikasi (belum pernah diproses oleh helper ini).
    public static func isFirstLaunch(defaults: UserDefaults = .standard) -> Bool {
        !defaults.bool(forKey: firstLaunchHandledKey)
    }

    /// Tandai pembukaan pertama sudah diproses agar dialog izin tidak diminta ulang oleh alur ini.
    public static func markFirstLaunchHandled(defaults: UserDefaults = .standard) {
        defaults.set(true, forKey: firstLaunchHandledKey)
    }

    /// Status izin notifikasi saat ini.
    public static func notificationAuthorizationStatus() async -> SmokingNotificationPermissionStatus {
        let settings = await UNUserNotificationCenter.current().notificationSettings()
        switch settings.authorizationStatus {
        case .authorized, .provisional, .ephemeral:
            return .granted
        case .denied:
            return .denied
        case .notDetermined:
            return .notDetermined
        @unknown default:
            return .denied
        }
    }

    /// Minta izin yang dibutuhkan saat pembukaan pertama aplikasi.
    ///
    /// - Parameter force: bila `true`, tetap meminta meski bukan pembukaan pertama (berguna untuk tombol "Aktifkan pengingat").
    /// - Returns: `true` bila izin notifikasi diberikan.
    ///
    /// Aman dipanggil berkali-kali: sistem iOS hanya menampilkan dialog sistem satu kali.
    @discardableResult
    public static func requestNeededOnFirstLaunch(
        defaults: UserDefaults = .standard,
        force: Bool = false
    ) async -> Bool {
        guard force || isFirstLaunch(defaults: defaults) else {
            return await notificationAuthorizationStatus() == .granted
        }

        let granted = (try? await SmokingReminders.requestAuthorization()) ?? false
        markFirstLaunchHandled(defaults: defaults)
        return granted
    }
}
