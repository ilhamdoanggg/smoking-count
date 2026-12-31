package com.smokingcount.core

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

/**
 * Penjadwal pengingat berhenti merokok harian + notifikasi peringatan batas.
 * 100% lokal memakai `AlarmManager` dan `NotificationManager` — tidak butuh internet atau backend.
 *
 * Memakai `setAndAllowWhileIdle` (alarm inexact) supaya tidak memerlukan izin khusus
 * `SCHEDULE_EXACT_ALARM` di Android 12+. Karena alarm inexact bersifat one-shot, receiver menjadwalkan
 * ulang otomatis untuk keesokan hari pada jam yang sama.
 */
class SmokingReminders(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "smoking_count.reminders"
        const val ACTION_REMINDER = "com.smokingcount.core.action.DAILY_REMINDER"
        const val ACTION_BOOT = "com.smokingcount.core.action.BOOT_RESCHEDULE"
        const val EXTRA_HOUR = "hour"
        const val EXTRA_MINUTE = "minute"
        const val EXTRA_SLOT = "slot"

        private const val MAX_SLOTS = 24 // sama dengan batas maksimum reminder_times di Blood core
        private const val LIMIT_NOTIF_ID = 9001
        private const val PREFS_NAME = "smoking_count_reminders"
        private const val KEY_LAST_LIMIT_NOTIF = "last_limit_notif_ms"

        fun ensureChannel(context: Context, language: String? = null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val strings = SmokingI18n.strings(language ?: SmokingI18n.currentLanguage(context))
                    val ch = NotificationChannel(
                        CHANNEL_ID,
                        strings.reminderChannelName,
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = strings.reminderChannelDescription
                    }
                    nm.createNotificationChannel(ch)
                }
            }
        }

        /** Menghitung waktu trigger berikutnya (hari ini bila jamnya belum lewat, selain itu besok). */
        fun nextTriggerMillis(hour: Int, minute: Int, nowMillis: Long = System.currentTimeMillis()): Long {
            val cal = Calendar.getInstance()
            cal.timeInMillis = nowMillis
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cal.set(Calendar.HOUR_OF_DAY, hour)
            cal.set(Calendar.MINUTE, minute)
            if (cal.timeInMillis <= nowMillis) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            return cal.timeInMillis
        }
    }

    private val alarmManager: AlarmManager?
        get() = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    private fun slotIntent(slot: Int, hour: Int = 0, minute: Int = 0): Intent =
        Intent(context, SmokingReminderReceiver::class.java).apply {
            action = ACTION_REMINDER
            putExtra(EXTRA_SLOT, slot)
            putExtra(EXTRA_HOUR, hour)
            putExtra(EXTRA_MINUTE, minute)
        }

    private fun pendingForSlot(slot: Int, hour: Int = 0, minute: Int = 0): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            slot,
            slotIntent(slot, hour, minute),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** Menjadwalkan ulang alarm harian sesuai `settings` (membatalkan semua jadwal lama terlebih dahulu). */
    fun sync(settings: SmokingSettings) {
        ensureChannel(context)
        val am = alarmManager ?: return
        for (slot in 0 until MAX_SLOTS) {
            val pi = pendingForSlot(slot)
            am.cancel(pi)
            pi.cancel()
        }
        if (!settings.reminderEnabled) return

        settings.reminderTimes.take(MAX_SLOTS).forEachIndexed { slot, hhmm ->
            val parts = hhmm.split(":")
            if (parts.size != 2) return@forEachIndexed
            val hour = parts[0].toIntOrNull() ?: return@forEachIndexed
            val minute = parts[1].toIntOrNull() ?: return@forEachIndexed
            scheduleSlot(slot, hour, minute)
        }
    }

    internal fun scheduleSlot(slot: Int, hour: Int, minute: Int) {
        val am = alarmManager ?: return
        val pi = pendingForSlot(slot, hour, minute)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTriggerMillis(hour, minute), pi)
    }

    /** Mengirim notifikasi lokal segera saat status hari `warning` atau `exceeded` (maksimal sekali tiap 2 jam). */
    fun notifyLimitIfNeeded(
        day: DaySummary,
        minIntervalMs: Long = 2 * 60 * 60 * 1000L,
        language: String? = null
    ) {
        if (day.status != "warning" && day.status != "exceeded") return
        val resolvedLang = language ?: SmokingI18n.currentLanguage(context)
        val strings = SmokingI18n.strings(resolvedLang)
        ensureChannel(context, resolvedLang)

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(KEY_LAST_LIMIT_NOTIF, 0L)
        if (last > 0 && now - last < minIntervalMs) return
        prefs.edit().putLong(KEY_LAST_LIMIT_NOTIF, now).apply()

        val openAppIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { pi ->
            PendingIntent.getActivity(context, 0, pi, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(context)
        }

        builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(if (day.status == "exceeded") strings.limitExceededTitle else strings.limitWarningTitle)
            .setContentText(day.message)
            .setStyle(android.app.Notification.BigTextStyle().bigText(day.message))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)

        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(LIMIT_NOTIF_ID, builder.build())
        } catch (_: SecurityException) {
            // Izin POST_NOTIFICATIONS belum diberikan pengguna (Android 13+) — abaikan dengan aman.
        }
    }
}

/** Receiver alarm harian: menampilkan notifikasi lalu menjadwalkan ulang untuk besok pada jam yang sama. */
class SmokingReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SmokingReminders.ACTION_REMINDER) return
        val hour = intent.getIntExtra(SmokingReminders.EXTRA_HOUR, -1)
        val minute = intent.getIntExtra(SmokingReminders.EXTRA_MINUTE, -1)
        val slot = intent.getIntExtra(SmokingReminders.EXTRA_SLOT, 0)
        if (hour !in 0..23 || minute !in 0..59) return

        val helper = SmokingReminders(context)
        val strings = SmokingI18n.strings(context)
        SmokingReminders.ensureChannel(context, strings.languageCode)

        // Jadwalkan ulang untuk hari berikutnya sebelum memasang notifikasi.
        helper.scheduleSlot(slot, hour, minute)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(context, SmokingReminders.CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(context)
        }
        val openApp = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { pi ->
            PendingIntent.getActivity(context, 0, pi, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(strings.dailyReminderTitle)
            .setContentText(strings.dailyReminderBody)
            .setStyle(android.app.Notification.BigTextStyle().bigText(strings.dailyReminderBody))
            .setAutoCancel(true)
            .setContentIntent(openApp)

        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(1000 + slot, builder.build())
        } catch (_: SecurityException) {
            // Izin notifikasi belum diberikan.
        }
    }
}

/** Menjadwalkan ulang pengingat setelah perangkat di-reboot. */
class SmokingBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != SmokingReminders.ACTION_BOOT) return
        try {
            val settings = SmokingCore(context).getSettings()
            SmokingReminders(context).sync(settings)
        } catch (_: Exception) {
            // Jangan pernah menggagalkan proses boot.
        }
    }
}
