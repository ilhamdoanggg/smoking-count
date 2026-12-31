package com.smokingcount.core

import android.content.Context

/**
 * State jawaban kuesioner onboarding (untuk dipakai UI native Android/Compose/View).
 * Tujuan (goal): "quit" = ingin berhenti, "reduce" = ingin mengurangi, "monitor" = hanya memantau/analisis.
 * Pemicu (smokingTrigger): "" | "pagi" | "setelah_makan" | "saat_stres" | "sosial" | "malam" | "lainnya".
 * Bahasa (language): kode BCP-47 sederhana (mis. "id", "en", "ja", "es").
 */
data class SmokingOnboardingAnswers(
    val goal: String = "monitor",
    val dailyCigarettesEstimate: Long = 0,
    val smokingTrigger: String = "",
    val wantsReminderSupport: Boolean = false,
    val motivation: String = "",
    val language: String = "id"
) {
    fun toProfile(nowUnixSec: Long = System.currentTimeMillis() / 1000): SmokingUserProfile =
        SmokingUserProfile(
            onboardingCompleted = true,
            completedUnixSec = nowUnixSec,
            goal = goal,
            dailyCigarettesEstimate = dailyCigarettesEstimate,
            smokingTrigger = smokingTrigger,
            wantsReminderSupport = wantsReminderSupport,
            motivation = motivation,
            language = SmokingI18n.normalizeLanguageTag(language)
        )

    companion object {
        @JvmStatic
        fun withDeviceOrSavedLanguage(context: Context): SmokingOnboardingAnswers =
            SmokingOnboardingAnswers(language = SmokingI18n.currentLanguage(context))
    }
}

/** Teks bawaan untuk layar pengenalan aplikasi (mendukung multi-bahasa lewat [forLanguage] / [forContext]). */
object SmokingOnboardingTexts {
    @JvmStatic
    fun forLanguage(language: String): SmokingStrings = SmokingI18n.strings(language)

    @JvmStatic
    fun forContext(context: Context): SmokingStrings = SmokingI18n.strings(context)

    const val TITLE = "Smoking Count"
    const val INTRO = "Aplikasi ini membantu kamu mencatat jumlah rokok harian secara offline (tanpa akun/server), melihat riwayat, dan mendapat pengingat batas harian."
    val BULLETS = listOf(
        "Tap cepat +1 batang / +1 bungkus, bisa undo.",
        "Lihat riwayat harian, mingguan, dan bulanan.",
        "Dapat pengingat batas harian agar lebih terkontrol.",
        "Data disimpan lokal di perangkatmu."
    )
    const val QUESTION_GOAL = "Apa tujuanmu saat ini?"
    val GOAL_OPTIONS = listOf(
        "quit" to "Saya ingin berhenti merokok",
        "reduce" to "Saya ingin mengurangi perlahan",
        "monitor" to "Saya hanya ingin memantau/analisis dulu"
    )
    const val QUESTION_ESTIMATE = "Perkiraan rokok per hari (opsional, 0-200)"
    const val QUESTION_TRIGGER = "Pemicu utama merokok (opsional)"
    val TRIGGER_OPTIONS = listOf(
        "" to "Pilih salah satu",
        "pagi" to "Pagi hari",
        "setelah_makan" to "Setelah makan",
        "saat_stres" to "Saat stres",
        "sosial" to "Saat sosial/ngumpul",
        "malam" to "Malam hari",
        "lainnya" to "Lainnya"
    )
    const val QUESTION_SUPPORT = "Saya ingin bantuan pengingat & dukungan target"
    const val QUESTION_MOTIVATION = "Motivasi/alasanmu (opsional)"
}

/** Helper kecil untuk alur onboarding. */
class SmokingOnboarding(private val core: SmokingCore) {
    fun shouldShow(): Boolean = !core.getProfile().onboardingCompleted

    fun complete(answers: SmokingOnboardingAnswers): SmokingUserProfile =
        core.updateProfile(answers.toProfile())
}
