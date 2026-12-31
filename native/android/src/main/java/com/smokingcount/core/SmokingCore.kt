package com.smokingcount.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// MARK: - Model data (sesuai persis field JSON dari Blood core)

data class SmokingUserProfile(
    val onboardingCompleted: Boolean = false,
    val completedUnixSec: Long = 0,
    val goal: String = "monitor",
    val dailyCigarettesEstimate: Long = 0,
    val smokingTrigger: String = "",
    val wantsReminderSupport: Boolean = false,
    val motivation: String = "",
    val language: String = "id"
) {
    fun toJson(): String = JSONObject()
        .put("onboarding_completed", onboardingCompleted)
        .put("completed_unix_sec", completedUnixSec)
        .put("goal", goal)
        .put("daily_cigarettes_estimate", dailyCigarettesEstimate)
        .put("smoking_trigger", smokingTrigger)
        .put("wants_reminder_support", wantsReminderSupport)
        .put("motivation", motivation)
        .put("language", SmokingI18n.normalizeLanguageTag(language))
        .toString()

    companion object {
        @JvmStatic
        fun fromJson(obj: JSONObject): SmokingUserProfile = SmokingUserProfile(
            onboardingCompleted = obj.optBoolean("onboarding_completed", false),
            completedUnixSec = obj.optLong("completed_unix_sec", 0),
            goal = obj.optString("goal", "monitor"),
            dailyCigarettesEstimate = obj.optLong("daily_cigarettes_estimate", 0),
            smokingTrigger = obj.optString("smoking_trigger", ""),
            wantsReminderSupport = obj.optBoolean("wants_reminder_support", false),
            motivation = obj.optString("motivation", ""),
            language = SmokingI18n.normalizeLanguageTag(obj.optString("language", "id"))
        )
    }
}

data class SmokingSettings(
    val packSize: Long = 20,
    val dailyLimitSticks: Long = 10,
    val warnPercent: Long = 80,
    val reminderEnabled: Boolean = false,
    val reminderTimes: List<String> = listOf("09:00", "20:00"),
    val pricePerPack: Long = 0
) {
    fun toJson(): String = JSONObject()
        .put("pack_size", packSize)
        .put("daily_limit_sticks", dailyLimitSticks)
        .put("warn_percent", warnPercent)
        .put("reminder_enabled", reminderEnabled)
        .put("reminder_times", JSONArray(reminderTimes))
        .put("price_per_pack", pricePerPack)
        .toString()

    companion object {
        @JvmStatic
        fun fromJson(obj: JSONObject): SmokingSettings {
            val timesArr = obj.optJSONArray("reminder_times") ?: JSONArray()
            val times = ArrayList<String>(timesArr.length())
            for (i in 0 until timesArr.length()) times.add(timesArr.getString(i))
            return SmokingSettings(
                packSize = obj.optLong("pack_size", 20),
                dailyLimitSticks = obj.optLong("daily_limit_sticks", 10),
                warnPercent = obj.optLong("warn_percent", 80),
                reminderEnabled = obj.optBoolean("reminder_enabled", false),
                reminderTimes = times,
                pricePerPack = obj.optLong("price_per_pack", 0)
            )
        }
    }
}

/**
 * Ringkasan satu hari.
 * [status] bernilai: `"clean"`, `"ok"`, `"warning"`, atau `"exceeded"`.
 * [packsX100] adalah jumlah bungkus dikali 100 (contoh: `75` = 0,75 bungkus); lihat [packsDecimal].
 */
data class DaySummary(
    val date: String,
    val sticks: Long,
    val packSize: Long,
    val fullPacks: Long,
    val packsX100: Long,
    val remainingInPack: Long,
    val status: String,
    val limitSticks: Long,
    val percentOfLimit: Long,
    val remainingToLimit: Long,
    val cleanStreak: Long,
    val spent: Long,
    val message: String,
    val recorded: Boolean,
    val updatedUnixSec: Long
) {
    val packsDecimal: Double get() = packsX100 / 100.0

    companion object {
        @JvmStatic
        fun fromJson(o: JSONObject): DaySummary = DaySummary(
            date = o.getString("date"),
            sticks = o.getLong("sticks"),
            packSize = o.getLong("pack_size"),
            fullPacks = o.getLong("full_packs"),
            packsX100 = o.getLong("packs_x100"),
            remainingInPack = o.getLong("remaining_in_pack"),
            status = o.getString("status"),
            limitSticks = o.getLong("limit_sticks"),
            percentOfLimit = o.getLong("percent_of_limit"),
            remainingToLimit = o.getLong("remaining_to_limit"),
            cleanStreak = o.getLong("clean_streak"),
            spent = o.getLong("spent"),
            message = o.getString("message"),
            recorded = o.getBoolean("recorded"),
            updatedUnixSec = o.getLong("updated_unix_sec")
        )
    }
}

data class PeriodSummary(
    val kind: String,
    val startDate: String,
    val endDate: String,
    val daysInPeriod: Long,
    val elapsedDays: Long,
    val totalSticks: Long,
    val fullPacks: Long,
    val packsX100: Long,
    val avgSticksX100: Long,
    val daysSmoked: Long,
    val cleanDays: Long,
    val exceededDays: Long,
    val recordedDays: Long,
    val totalSpent: Long,
    val days: List<DaySummary>
) {
    val avgSticksPerDay: Double get() = avgSticksX100 / 100.0

    companion object {
        @JvmStatic
        fun fromJson(o: JSONObject): PeriodSummary {
            val arr = o.getJSONArray("days")
            val list = ArrayList<DaySummary>(arr.length())
            for (i in 0 until arr.length()) list.add(DaySummary.fromJson(arr.getJSONObject(i)))
            return PeriodSummary(
                kind = o.getString("kind"),
                startDate = o.getString("start_date"),
                endDate = o.getString("end_date"),
                daysInPeriod = o.getLong("days_in_period"),
                elapsedDays = o.getLong("elapsed_days"),
                totalSticks = o.getLong("total_sticks"),
                fullPacks = o.getLong("full_packs"),
                packsX100 = o.getLong("packs_x100"),
                avgSticksX100 = o.getLong("avg_sticks_x100"),
                daysSmoked = o.getLong("days_smoked"),
                cleanDays = o.getLong("clean_days"),
                exceededDays = o.getLong("exceeded_days"),
                recordedDays = o.getLong("recorded_days"),
                totalSpent = o.getLong("total_spent"),
                days = list
            )
        }
    }
}

class SmokingCoreException(message: String) : RuntimeException(message)

/**
 * Deklarasi native JNI yang dihubungkan ke `smoking_jni.c`.
 * Nama class ini (`com.smokingcount.core.SmokingNative`) harus cocok dengan simbol C `Java_com_smokingcount_core_SmokingNative_*`.
 */
internal object SmokingNative {
    init {
        System.loadLibrary("smoking_count") // libsmoking_count.so hasil `blood build --emit cdylib`
        System.loadLibrary("smoking_jni")   // libsmoking_jni.so dari smoking_jni.c
    }

    @JvmStatic external fun nativeGetToday(dir: String, nowUnixSec: Long, offsetMinutes: Int): String
    @JvmStatic external fun nativeGetDay(dir: String, date: String, nowUnixSec: Long, offsetMinutes: Int): String
    @JvmStatic external fun nativeAddSticks(dir: String, date: String, delta: Long, nowUnixSec: Long): String
    @JvmStatic external fun nativeSetSticks(dir: String, date: String, sticks: Long, nowUnixSec: Long): String
    @JvmStatic external fun nativeGetWeek(dir: String, anchorDate: String, today: String): String
    @JvmStatic external fun nativeGetMonth(dir: String, year: Long, month: Long, today: String): String
    @JvmStatic external fun nativeGetHistory(dir: String, fromDate: String, toDate: String, today: String): String
    @JvmStatic external fun nativeGetSettings(dir: String): String
    @JvmStatic external fun nativeUpdateSettings(dir: String, settingsJson: String): String
    @JvmStatic external fun nativeGetProfile(dir: String): String
    @JvmStatic external fun nativeUpdateProfile(dir: String, profileJson: String): String
}

/**
 * API utama untuk UI Android (Kotlin/Java/Jetpack Compose). 100% offline tanpa backend.
 *
 * Semua operasi thread-safe dan data disimpan Blood sebagai file JSON atomik di
 * `<dataDir>/smoking_count.json` (default: `filesDir/SmokingCount/smoking_count.json`).
 */
class SmokingCore private constructor(
    private val dataDir: File,
    private val appContext: Context? = null
) {

    constructor(context: Context) : this(File(context.filesDir, "SmokingCount"), context.applicationContext)

    private val lock = Any()

    init {
        dataDir.mkdirs()
    }

    private val dirPath: String get() = dataDir.absolutePath

    // MARK: Hari ini & pencatatan tap

    fun getToday(now: Date = Date()): DaySummary = synchronized(lock) {
        parseObject(SmokingNative.nativeGetToday(dirPath, now.time / 1000, offsetMinutes(now))).let(DaySummary::fromJson)
    }

    fun getDay(date: String, now: Date = Date()): DaySummary = synchronized(lock) {
        parseObject(SmokingNative.nativeGetDay(dirPath, date, now.time / 1000, offsetMinutes(now))).let(DaySummary::fromJson)
    }

    fun addStickToday(now: Date = Date()): DaySummary = addSticksToday(1, now)

    fun addPackToday(now: Date = Date()): DaySummary = synchronized(lock) {
        val size = getSettingsLocked().packSize
        addSticksToday(size, now)
    }

    fun undoStickToday(now: Date = Date()): DaySummary = addSticksToday(-1, now)

    fun addSticksToday(delta: Long, now: Date = Date()): DaySummary =
        addSticks(on = dayString(now), delta = delta, now = now)

    fun addSticks(on: String, delta: Long, now: Date = Date()): DaySummary = synchronized(lock) {
        parseObject(SmokingNative.nativeAddSticks(dirPath, on, delta, now.time / 1000)).let(DaySummary::fromJson)
    }

    fun setSticks(sticks: Long, on: String, now: Date = Date()): DaySummary = synchronized(lock) {
        parseObject(SmokingNative.nativeSetSticks(dirPath, on, sticks, now.time / 1000)).let(DaySummary::fromJson)
    }

    // MARK: Riwayat hari, minggu, bulan

    fun getWeek(anchorDate: String, now: Date = Date()): PeriodSummary = synchronized(lock) {
        parseObject(SmokingNative.nativeGetWeek(dirPath, anchorDate, dayString(now))).let(PeriodSummary::fromJson)
    }

    fun getThisWeek(now: Date = Date()): PeriodSummary = getWeek(dayString(now), now)

    fun getLastWeek(now: Date = Date()): PeriodSummary = getWeek(dayString(now, -7), now)

    fun getMonth(year: Long, month: Long, now: Date = Date()): PeriodSummary = synchronized(lock) {
        parseObject(SmokingNative.nativeGetMonth(dirPath, year, month, dayString(now))).let(PeriodSummary::fromJson)
    }

    fun getThisMonth(now: Date = Date()): PeriodSummary {
        val c = Calendar.getInstance()
        c.time = now
        return getMonth(c.get(Calendar.YEAR).toLong(), (c.get(Calendar.MONTH) + 1).toLong(), now)
    }

    fun getLastMonth(now: Date = Date()): PeriodSummary {
        val c = Calendar.getInstance()
        c.time = now
        c.add(Calendar.MONTH, -1)
        return getMonth(c.get(Calendar.YEAR).toLong(), (c.get(Calendar.MONTH) + 1).toLong(), now)
    }

    fun getHistory(fromDate: String, toDate: String, now: Date = Date()): List<DaySummary> = synchronized(lock) {
        val arr = parseArray(SmokingNative.nativeGetHistory(dirPath, fromDate, toDate, dayString(now)))
        List(arr.length()) { i -> DaySummary.fromJson(arr.getJSONObject(i)) }
    }

    // MARK: Pengaturan & pengingat berhenti

    fun getSettings(): SmokingSettings = synchronized(lock) { getSettingsLocked() }

    private fun getSettingsLocked(): SmokingSettings =
        SmokingSettings.fromJson(parseObject(SmokingNative.nativeGetSettings(dirPath)))

    fun updateSettings(settings: SmokingSettings, syncRemindersContext: Context? = null): SmokingSettings =
        synchronized(lock) {
            val saved = SmokingSettings.fromJson(
                parseObject(SmokingNative.nativeUpdateSettings(dirPath, settings.toJson()))
            )
            if (syncRemindersContext != null) {
                SmokingReminders(syncRemindersContext).sync(saved)
            }
            saved
        }

    /** Membaca profil onboarding/kuesioner tujuan pengguna (lokal). */
    fun getProfile(): SmokingUserProfile = synchronized(lock) {
        val profile = SmokingUserProfile.fromJson(parseObject(SmokingNative.nativeGetProfile(dirPath)))
        appContext?.let { SmokingI18n.saveLanguage(it, profile.language) }
        profile
    }

    /**
     * Menyimpan profil onboarding/kuesioner tujuan pengguna (lokal).
     * Bila `completedUnixSec` 0 dan `onboardingCompleted` true, akan diisi waktu sekarang.
     */
    fun updateProfile(profile: SmokingUserProfile): SmokingUserProfile = synchronized(lock) {
        val normalized = if (profile.onboardingCompleted && profile.completedUnixSec == 0L)
            profile.copy(completedUnixSec = Date().time / 1000)
        else profile
        val saved = SmokingUserProfile.fromJson(
            parseObject(SmokingNative.nativeUpdateProfile(dirPath, normalized.toJson()))
        )
        appContext?.let { SmokingI18n.saveLanguage(it, saved.language) }
        saved
    }

    // MARK: Bahasa (i18n)

    fun getLanguage(): String = getProfile().language

    fun setLanguage(language: String): SmokingUserProfile {
        val current = getProfile()
        return updateProfile(current.copy(language = SmokingI18n.normalizeLanguageTag(language)))
    }

    // MARK: Helper tanggal & FFI

    private fun parseObject(json: String): JSONObject {
        val obj = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw SmokingCoreException("Respons Blood bukan JSON valid: $e")
        }
        if (obj.has("error")) throw SmokingCoreException(obj.getString("error"))
        return obj
    }

    private fun parseArray(json: String): JSONArray {
        try {
            return JSONArray(json)
        } catch (e: Exception) {
            // Bisa jadi berisi {"error": "..."}
            parseObject(json)
            throw SmokingCoreException("Respons Blood tidak dikenali")
        }
    }

    private fun offsetMinutes(now: Date): Int =
        TimeZone.getDefault().getOffset(now.time) / 60000

    companion object {
        @JvmStatic
        fun dayString(now: Date = Date(), offsetDays: Int = 0): String {
            val c = Calendar.getInstance()
            c.time = now
            if (offsetDays != 0) c.add(Calendar.DAY_OF_YEAR, offsetDays)
            val f = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            f.timeZone = TimeZone.getDefault()
            return f.format(c.time)
        }
    }
}
