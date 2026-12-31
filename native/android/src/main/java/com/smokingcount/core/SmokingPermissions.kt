package com.smokingcount.core

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Helper izin runtime untuk pembukaan pertama aplikasi (Android).
 *
 * Fitur yang aktif saat ini hanya membutuhkan izin runtime:
 * - `POST_NOTIFICATIONS` (Android 13+ / API 33+) untuk pengingat harian & peringatan batas.
 *
 * Izin install-time yang tetap perlu dideklarasikan di AndroidManifest.xml (bukan prompt runtime):
 * - `RECEIVE_BOOT_COMPLETED` untuk menjadwalkan ulang pengingat setelah perangkat restart.
 *
 * Tidak meminta izin lokasi, kamera, mikrofon, kontak, sensor tubuh, atau pengenalan aktivitas
 * karena fitur saat ini tidak membutuhkannya. Izin tersebut baru relevan bila fitur deteksi
 * smartwatch/sensor (lihat docs/design-smartwatch-detection.md) diaktifkan oleh pengguna.
 */
object SmokingPermissions {
    private const val PREFS = "smoking_count_permissions"
    private const val KEY_FIRST_LAUNCH_HANDLED = "first_launch_handled"

    /** Request code bawaan bila memakai `Activity.requestPermissions`. */
    const val REQUEST_CODE_NOTIFICATIONS = 4101

    /** True bila ini pembukaan pertama aplikasi (belum pernah diproses oleh helper ini). */
    fun isFirstLaunch(context: Context): Boolean =
        !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_FIRST_LAUNCH_HANDLED, false)

    /** Tandai pembukaan pertama sudah diproses. */
    fun markFirstLaunchHandled(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FIRST_LAUNCH_HANDLED, true)
            .apply()
    }

    /** Daftar izin runtime yang dibutuhkan fitur saat ini. */
    fun requiredRuntimePermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            emptyArray()
        }
    }

    /** Izin runtime yang belum diberikan. */
    fun missingRuntimePermissions(context: Context): Array<String> {
        return requiredRuntimePermissions().filter { perm ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                context.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED
            } else {
                false
            }
        }.toTypedArray()
    }

    /** @return true bila semua izin runtime yang dibutuhkan sudah diberikan (atau tidak diperlukan di versi Android ini). */
    fun hasAllRequiredRuntimePermissions(context: Context): Boolean =
        missingRuntimePermissions(context).isEmpty()

    /**
     * Panggil dari `Activity.onCreate()` saat aplikasi dibuka.
     *
     * Pada pembukaan pertama, helper ini akan memanggil `Activity.requestPermissions`
     * untuk izin yang masih belum diberikan (saat ini: POST_NOTIFICATIONS di Android 13+).
     * Pada Android 12 ke bawah tidak ada dialog runtime untuk izin ini.
     *
     * @param force bila `true`, tetap meminta meski bukan pembukaan pertama.
     * @return `true` bila dialog izin sistem diminta; `false` bila tidak ada yang perlu diminta.
     */
    fun requestNeededOnFirstLaunch(activity: Activity, force: Boolean = false): Boolean {
        val missing = missingRuntimePermissions(activity)
        val first = isFirstLaunch(activity)
        if ((!first && !force) || missing.isEmpty()) {
            if (first) markFirstLaunchHandled(activity)
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            activity.requestPermissions(missing, REQUEST_CODE_NOTIFICATIONS)
        }
        markFirstLaunchHandled(activity)
        return true
    }
}
