package com.smokingcount.core

import android.content.Context
import java.util.Locale

data class SmokingLanguageOption(
    val code: String,
    val nativeName: String
)

/**
 * Kumpulan teks UI & notifikasi terlokalisasi untuk layer native Android.
 * Selaras dengan `src/i18n.blood` di Blood core.
 */
data class SmokingStrings(
    val languageCode: String,
    val appTitle: String,
    val backButton: String,
    val nextButton: String,
    val saveAndStartButton: String,
    val introHeadline: String,
    val introBody: String,
    val introBulletTap: String,
    val introBulletHistory: String,
    val introBulletReminder: String,
    val introLocalNote: String,
    val questionnaireTitle: String,
    val questionnaireSubtitle: String,
    val languageLabel: String,
    val questionGoal: String,
    val goalQuit: String,
    val goalReduce: String,
    val goalMonitor: String,
    val questionEstimate: String,
    val estimatePlaceholder: String,
    val questionTrigger: String,
    val triggerPickerLabel: String,
    val triggerNone: String,
    val triggerMorning: String,
    val triggerAfterMeal: String,
    val triggerStress: String,
    val triggerSocial: String,
    val triggerNight: String,
    val triggerOther: String,
    val questionSupport: String,
    val questionMotivation: String,
    val motivationPlaceholder: String,
    val invalidEstimateError: String,
    val reminderChannelName: String,
    val reminderChannelDescription: String,
    val dailyReminderTitle: String,
    val dailyReminderBody: String,
    val limitWarningTitle: String,
    val limitExceededTitle: String
) {
    val introBullets: List<String>
        get() = listOf(introBulletTap, introBulletHistory, introBulletReminder, introLocalNote)

    val goalOptions: List<Pair<String, String>>
        get() = listOf(
            "quit" to goalQuit,
            "reduce" to goalReduce,
            "monitor" to goalMonitor
        )

    val triggerOptions: List<Pair<String, String>>
        get() = listOf(
            "" to triggerNone,
            "pagi" to triggerMorning,
            "setelah_makan" to triggerAfterMeal,
            "saat_stres" to triggerStress,
            "sosial" to triggerSocial,
            "malam" to triggerNight,
            "lainnya" to triggerOther
        )
}

object SmokingI18n {
    private const val PREFS_NAME = "smoking_count_i18n"
    private const val KEY_LANGUAGE = "language"

    @JvmField
    val supportedLanguages: List<SmokingLanguageOption> = listOf(
        SmokingLanguageOption("id", "Bahasa Indonesia"),
        SmokingLanguageOption("en", "English"),
        SmokingLanguageOption("es", "Español"),
        SmokingLanguageOption("fr", "Français"),
        SmokingLanguageOption("de", "Deutsch"),
        SmokingLanguageOption("pt", "Português"),
        SmokingLanguageOption("ru", "Русский"),
        SmokingLanguageOption("ar", "العربية"),
        SmokingLanguageOption("hi", "हिन्दी"),
        SmokingLanguageOption("zh", "中文"),
        SmokingLanguageOption("ja", "日本語"),
        SmokingLanguageOption("ko", "한국어"),
        SmokingLanguageOption("tr", "Türkçe"),
        SmokingLanguageOption("vi", "Tiếng Việt"),
        SmokingLanguageOption("th", "ไทย")
    )

    @JvmStatic
    fun normalizeLanguageTag(tag: String): String {
        val trimmed = tag.trim().replace('_', '-').lowercase(Locale.ROOT)
        return if (isValidLanguageTag(trimmed)) trimmed else "en"
    }

    @JvmStatic
    fun baseLanguage(tag: String): String {
        val norm = normalizeLanguageTag(tag)
        val dash = norm.indexOf('-')
        return if (dash > 0) norm.substring(0, dash) else norm
    }

    private fun isValidLanguageTag(tag: String): Boolean {
        if (tag.length < 2 || tag.length > 16) return false
        var segLen = 0
        var hasLetter = false
        for (i in tag.indices) {
            val c = tag[i]
            when {
                c == '-' -> {
                    if (segLen == 0 || i + 1 == tag.length) return false
                    segLen = 0
                }
                c in 'a'..'z' -> {
                    hasLetter = true
                    segLen++
                    if (segLen > 8) return false
                }
                c in '0'..'9' -> {
                    segLen++
                    if (segLen > 8) return false
                }
                else -> return false
            }
        }
        return hasLetter
    }

    @JvmStatic
    fun deviceLanguage(): String =
        normalizeLanguageTag(Locale.getDefault().toLanguageTag())

    @JvmStatic
    fun currentLanguage(context: Context): String {
        val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, null)
        return if (!saved.isNullOrBlank()) normalizeLanguageTag(saved) else deviceLanguage()
    }

    @JvmStatic
    fun saveLanguage(context: Context, language: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, normalizeLanguageTag(language))
            .apply()
    }

    @JvmStatic
    fun strings(language: String): SmokingStrings =
        catalog[baseLanguage(language)] ?: englishStrings

    @JvmStatic
    fun strings(context: Context): SmokingStrings =
        strings(currentLanguage(context))

    private val indonesianStrings = SmokingStrings(
        languageCode = "id",
        appTitle = "Smoking Count",
        backButton = "Kembali",
        nextButton = "Lanjut",
        saveAndStartButton = "Simpan & Mulai",
        introHeadline = "Kenali pola merokokmu, pelan-pelan.",
        introBody = "Aplikasi ini membantu kamu mencatat jumlah rokok harian secara offline (tanpa akun/server).",
        introBulletTap = "Tap cepat +1 batang / +1 bungkus, bisa undo.",
        introBulletHistory = "Lihat riwayat harian, mingguan, dan bulanan.",
        introBulletReminder = "Dapat pengingat batas harian agar lebih terkontrol.",
        introLocalNote = "Data disimpan lokal di perangkatmu.",
        questionnaireTitle = "Kuesioner singkat",
        questionnaireSubtitle = "Jawabanmu dipakai untuk menyesuaikan target dan bahan analisis ke depan (tetap offline).",
        languageLabel = "Bahasa",
        questionGoal = "Apa tujuanmu saat ini?",
        goalQuit = "Saya ingin berhenti merokok",
        goalReduce = "Saya ingin mengurangi perlahan",
        goalMonitor = "Saya hanya ingin memantau/analisis dulu",
        questionEstimate = "Perkiraan rokok per hari (opsional, 0-200)",
        estimatePlaceholder = "Contoh: 10",
        questionTrigger = "Pemicu utama merokok (opsional)",
        triggerPickerLabel = "Pemicu",
        triggerNone = "Pilih salah satu",
        triggerMorning = "Pagi hari",
        triggerAfterMeal = "Setelah makan",
        triggerStress = "Saat stres",
        triggerSocial = "Saat sosial/ngumpul",
        triggerNight = "Malam hari",
        triggerOther = "Lainnya",
        questionSupport = "Saya ingin bantuan pengingat & dukungan target",
        questionMotivation = "Motivasi/alasanmu (opsional)",
        motivationPlaceholder = "Contoh: ingin lebih sehat dan hemat",
        invalidEstimateError = "Perkiraan batang per hari harus angka 0 sampai 200.",
        reminderChannelName = "Pengingat Berhenti Merokok",
        reminderChannelDescription = "Pengingat jadwal harian dan peringatan batas batang rokok",
        dailyReminderTitle = "Ingat target berhenti",
        dailyReminderBody = "Sudah berapa batang hari ini? Catat sekarang dan ingat komitmen berhenti merokok.",
        limitWarningTitle = "Peringatan batas rokok",
        limitExceededTitle = "Batas rokok hari ini tercapai"
    )

    private val englishStrings = SmokingStrings(
        languageCode = "en",
        appTitle = "Smoking Count",
        backButton = "Back",
        nextButton = "Next",
        saveAndStartButton = "Save & Start",
        introHeadline = "Understand your smoking habits, step by step.",
        introBody = "This app helps you log daily cigarettes offline (no account or server required).",
        introBulletTap = "Quick tap +1 cigarette / +1 pack, with undo.",
        introBulletHistory = "View daily, weekly, and monthly history.",
        introBulletReminder = "Get daily limit reminders to stay in control.",
        introLocalNote = "Your data is stored locally on your device.",
        questionnaireTitle = "Quick questionnaire",
        questionnaireSubtitle = "Your answers help tailor your target and future insights (kept offline).",
        languageLabel = "Language",
        questionGoal = "What is your current goal?",
        goalQuit = "I want to quit smoking",
        goalReduce = "I want to cut down gradually",
        goalMonitor = "I just want to track and analyze for now",
        questionEstimate = "Estimated cigarettes per day (optional, 0-200)",
        estimatePlaceholder = "Example: 10",
        questionTrigger = "Main smoking trigger (optional)",
        triggerPickerLabel = "Trigger",
        triggerNone = "Select one",
        triggerMorning = "Morning",
        triggerAfterMeal = "After meals",
        triggerStress = "When stressed",
        triggerSocial = "Socializing",
        triggerNight = "Nighttime",
        triggerOther = "Other",
        questionSupport = "I want reminder & goal support",
        questionMotivation = "Your motivation/reason (optional)",
        motivationPlaceholder = "Example: stay healthier and save money",
        invalidEstimateError = "Estimated cigarettes per day must be a number from 0 to 200.",
        reminderChannelName = "Quit Smoking Reminders",
        reminderChannelDescription = "Daily schedule reminders and cigarette limit alerts",
        dailyReminderTitle = "Remember your quit goal",
        dailyReminderBody = "How many cigarettes today? Open the app to log and keep your quit commitment in mind.",
        limitWarningTitle = "Cigarette limit warning",
        limitExceededTitle = "Daily cigarette limit reached"
    )

    private val spanishStrings = SmokingStrings(
        languageCode = "es",
        appTitle = "Smoking Count",
        backButton = "Atrás",
        nextButton = "Siguiente",
        saveAndStartButton = "Guardar y empezar",
        introHeadline = "Conoce tus hábitos al fumar, paso a paso.",
        introBody = "Esta app te ayuda a registrar tus cigarrillos diarios sin conexión (sin cuenta ni servidor).",
        introBulletTap = "Toque rápido +1 cigarrillo / +1 paquete, con deshacer.",
        introBulletHistory = "Consulta el historial diario, semanal y mensual.",
        introBulletReminder = "Recibe recordatorios del límite diario para mantener el control.",
        introLocalNote = "Tus datos se guardan localmente en tu dispositivo.",
        questionnaireTitle = "Cuestionario breve",
        questionnaireSubtitle = "Tus respuestas ayudan a ajustar tu meta y análisis futuros (sin conexión).",
        languageLabel = "Idioma",
        questionGoal = "¿Cuál es tu objetivo actual?",
        goalQuit = "Quiero dejar de fumar",
        goalReduce = "Quiero reducir poco a poco",
        goalMonitor = "Solo quiero registrar y analizar por ahora",
        questionEstimate = "Cigarrillos estimados por día (opcional, 0-200)",
        estimatePlaceholder = "Ejemplo: 10",
        questionTrigger = "Desencadenante principal (opcional)",
        triggerPickerLabel = "Desencadenante",
        triggerNone = "Selecciona uno",
        triggerMorning = "Por la mañana",
        triggerAfterMeal = "Después de comer",
        triggerStress = "Con estrés",
        triggerSocial = "En reuniones sociales",
        triggerNight = "Por la noche",
        triggerOther = "Otro",
        questionSupport = "Quiero recordatorios y apoyo para mi meta",
        questionMotivation = "Tu motivación o razón (opcional)",
        motivationPlaceholder = "Ejemplo: estar más sano y ahorrar dinero",
        invalidEstimateError = "La estimación diaria debe ser un número entre 0 y 200.",
        reminderChannelName = "Recordatorios para dejar de fumar",
        reminderChannelDescription = "Recordatorios diarios y alertas de límite de cigarrillos",
        dailyReminderTitle = "Recuerda tu meta de dejarlo",
        dailyReminderBody = "¿Cuántos cigarrillos hoy? Abre la app para registrarlos y recordar tu compromiso.",
        limitWarningTitle = "Aviso de límite de cigarrillos",
        limitExceededTitle = "Límite diario de cigarrillos alcanzado"
    )

    private val frenchStrings = SmokingStrings(
        languageCode = "fr",
        appTitle = "Smoking Count",
        backButton = "Retour",
        nextButton = "Suivant",
        saveAndStartButton = "Enregistrer et commencer",
        introHeadline = "Comprenez votre consommation, étape par étape.",
        introBody = "Cette application vous aide à noter vos cigarettes chaque jour hors ligne (sans compte ni serveur).",
        introBulletTap = "Ajout rapide +1 cigarette / +1 paquet, avec annulation.",
        introBulletHistory = "Consultez l'historique quotidien, hebdomadaire et mensuel.",
        introBulletReminder = "Recevez des rappels de limite quotidienne pour garder le contrôle.",
        introLocalNote = "Vos données restent stockées localement sur votre appareil.",
        questionnaireTitle = "Questionnaire rapide",
        questionnaireSubtitle = "Vos réponses servent à adapter votre objectif et vos analyses (hors ligne).",
        languageLabel = "Langue",
        questionGoal = "Quel est votre objectif actuel ?",
        goalQuit = "Je veux arrêter de fumer",
        goalReduce = "Je veux réduire progressivement",
        goalMonitor = "Je veux seulement suivre et analyser pour l'instant",
        questionEstimate = "Nombre estimé de cigarettes par jour (optionnel, 0-200)",
        estimatePlaceholder = "Exemple : 10",
        questionTrigger = "Déclencheur principal (optionnel)",
        triggerPickerLabel = "Déclencheur",
        triggerNone = "Choisir une option",
        triggerMorning = "Le matin",
        triggerAfterMeal = "Après les repas",
        triggerStress = "En cas de stress",
        triggerSocial = "En société",
        triggerNight = "Le soir",
        triggerOther = "Autre",
        questionSupport = "Je souhaite des rappels et un suivi d'objectif",
        questionMotivation = "Votre motivation / raison (optionnel)",
        motivationPlaceholder = "Exemple : être en meilleure santé et économiser",
        invalidEstimateError = "L'estimation quotidienne doit être un nombre entre 0 et 200.",
        reminderChannelName = "Rappels d'arrêt du tabac",
        reminderChannelDescription = "Rappels quotidiens et alertes de limite de cigarettes",
        dailyReminderTitle = "Gardez votre objectif d'arrêt",
        dailyReminderBody = "Combien de cigarettes aujourd'hui ? Ouvrez l'app pour noter et garder le cap.",
        limitWarningTitle = "Avertissement limite de cigarettes",
        limitExceededTitle = "Limite quotidienne atteinte"
    )

    private val germanStrings = SmokingStrings(
        languageCode = "de",
        appTitle = "Smoking Count",
        backButton = "Zurück",
        nextButton = "Weiter",
        saveAndStartButton = "Speichern & Starten",
        introHeadline = "Verstehe deine Rauchgewohnheiten, Schritt für Schritt.",
        introBody = "Diese App hilft dir, tägliche Zigaretten offline zu erfassen (ohne Konto oder Server).",
        introBulletTap = "Schnell-Tippen +1 Zigarette / +1 Packung, mit Rückgängig.",
        introBulletHistory = "Tages-, Wochen- und Monatsverlauf ansehen.",
        introBulletReminder = "Tägliche Limit-Erinnerungen für mehr Kontrolle.",
        introLocalNote = "Deine Daten werden lokal auf deinem Gerät gespeichert.",
        questionnaireTitle = "Kurzer Fragebogen",
        questionnaireSubtitle = "Deine Antworten helfen, dein Ziel und Auswertungen anzupassen (offline).",
        languageLabel = "Sprache",
        questionGoal = "Was ist dein aktuelles Ziel?",
        goalQuit = "Ich möchte mit dem Rauchen aufhören",
        goalReduce = "Ich möchte schrittweise reduzieren",
        goalMonitor = "Ich möchte vorerst nur beobachten/auswerten",
        questionEstimate = "Geschätzte Zigaretten pro Tag (optional, 0-200)",
        estimatePlaceholder = "Beispiel: 10",
        questionTrigger = "Hauptauslöser (optional)",
        triggerPickerLabel = "Auslöser",
        triggerNone = "Bitte wählen",
        triggerMorning = "Morgens",
        triggerAfterMeal = "Nach dem Essen",
        triggerStress = "Bei Stress",
        triggerSocial = "In Gesellschaft",
        triggerNight = "Abends / nachts",
        triggerOther = "Sonstiges",
        questionSupport = "Ich möchte Erinnerungen & Ziel-Unterstützung",
        questionMotivation = "Deine Motivation / dein Grund (optional)",
        motivationPlaceholder = "Beispiel: gesünder leben und Geld sparen",
        invalidEstimateError = "Die geschätzte Anzahl pro Tag muss zwischen 0 und 200 liegen.",
        reminderChannelName = "Rauchstopp-Erinnerungen",
        reminderChannelDescription = "Tägliche Erinnerungen und Warnungen zum Zigarettenlimit",
        dailyReminderTitle = "Denk an dein Rauchstopp-Ziel",
        dailyReminderBody = "Wie viele Zigaretten heute? Öffne die App zum Erfassen und bleib dran.",
        limitWarningTitle = "Warnung: Zigarettenlimit",
        limitExceededTitle = "Tageslimit erreicht"
    )

    private val portugueseStrings = SmokingStrings(
        languageCode = "pt",
        appTitle = "Smoking Count",
        backButton = "Voltar",
        nextButton = "Avançar",
        saveAndStartButton = "Salvar e começar",
        introHeadline = "Conheça seus hábitos de fumar, passo a passo.",
        introBody = "Este app ajuda você a registrar cigarros diários offline (sem conta ou servidor).",
        introBulletTap = "Toque rápido +1 cigarro / +1 maço, com desfazer.",
        introBulletHistory = "Veja o histórico diário, semanal e mensal.",
        introBulletReminder = "Receba lembretes do limite diário para manter o controle.",
        introLocalNote = "Seus dados são salvos localmente no dispositivo.",
        questionnaireTitle = "Questionário rápido",
        questionnaireSubtitle = "Suas respostas ajudam a ajustar sua meta e análises futuras (offline).",
        languageLabel = "Idioma",
        questionGoal = "Qual é o seu objetivo atual?",
        goalQuit = "Quero parar de fumar",
        goalReduce = "Quero reduzir aos poucos",
        goalMonitor = "Quero apenas acompanhar e analisar por enquanto",
        questionEstimate = "Estimativa de cigarros por dia (opcional, 0-200)",
        estimatePlaceholder = "Exemplo: 10",
        questionTrigger = "Principal gatilho (opcional)",
        triggerPickerLabel = "Gatilho",
        triggerNone = "Selecione um",
        triggerMorning = "De manhã",
        triggerAfterMeal = "Após as refeições",
        triggerStress = "Em momentos de estresse",
        triggerSocial = "Em encontros sociais",
        triggerNight = "À noite",
        triggerOther = "Outro",
        questionSupport = "Quero lembretes e apoio para minha meta",
        questionMotivation = "Sua motivação/motivo (opcional)",
        motivationPlaceholder = "Exemplo: ter mais saúde e economizar",
        invalidEstimateError = "A estimativa diária deve ser um número entre 0 e 200.",
        reminderChannelName = "Lembretes para parar de fumar",
        reminderChannelDescription = "Lembretes diários e alertas de limite de cigarros",
        dailyReminderTitle = "Lembre-se da meta de parar",
        dailyReminderBody = "Quantos cigarros hoje? Abra o app para registrar e manter seu compromisso.",
        limitWarningTitle = "Aviso de limite de cigarros",
        limitExceededTitle = "Limite diário de cigarros atingido"
    )

    private val russianStrings = SmokingStrings(
        languageCode = "ru",
        appTitle = "Smoking Count",
        backButton = "Назад",
        nextButton = "Далее",
        saveAndStartButton = "Сохранить и начать",
        introHeadline = "Изучайте свои привычки курения шаг за шагом.",
        introBody = "Приложение помогает вести дневной учет сигарет офлайн (без аккаунта и сервера).",
        introBulletTap = "Быстрое нажатие +1 сигарета / +1 пачка с отменой.",
        introBulletHistory = "История за день, неделю и месяц.",
        introBulletReminder = "Напоминания о дневном лимите для контроля.",
        introLocalNote = "Данные хранятся локально на вашем устройстве.",
        questionnaireTitle = "Короткий опрос",
        questionnaireSubtitle = "Ответы помогут настроить цель и аналитику (всё хранится офлайн).",
        languageLabel = "Язык",
        questionGoal = "Какая у вас сейчас цель?",
        goalQuit = "Я хочу бросить курить",
        goalReduce = "Я хочу постепенно сокращать",
        goalMonitor = "Пока хочу просто отслеживать и анализировать",
        questionEstimate = "Примерно сигарет в день (необязательно, 0-200)",
        estimatePlaceholder = "Например: 10",
        questionTrigger = "Основной триггер (необязательно)",
        triggerPickerLabel = "Триггер",
        triggerNone = "Выберите вариант",
        triggerMorning = "Утром",
        triggerAfterMeal = "После еды",
        triggerStress = "При стрессе",
        triggerSocial = "В компании",
        triggerNight = "Вечером / ночью",
        triggerOther = "Другое",
        questionSupport = "Хочу получать напоминания и поддержку цели",
        questionMotivation = "Ваша мотивация / причина (необязательно)",
        motivationPlaceholder = "Например: укрепить здоровье и сэкономить",
        invalidEstimateError = "Количество сигарет в день должно быть от 0 до 200.",
        reminderChannelName = "Напоминания об отказе от курения",
        reminderChannelDescription = "Ежедневные напоминания и уведомления о лимите сигарет",
        dailyReminderTitle = "Помните о цели бросить курить",
        dailyReminderBody = "Сколько сигарет сегодня? Откройте приложение для записи и держитесь цели.",
        limitWarningTitle = "Предупреждение о лимите сигарет",
        limitExceededTitle = "Дневной лимит сигарет достигнут"
    )

    private val arabicStrings = SmokingStrings(
        languageCode = "ar",
        appTitle = "Smoking Count",
        backButton = "رجوع",
        nextButton = "التالي",
        saveAndStartButton = "حفظ والبدء",
        introHeadline = "تعرّف على عادات التدخين لديك خطوة بخطوة.",
        introBody = "يساعدك هذا التطبيق على تسجيل السجائر يومياً دون اتصال بالإنترنت (بدون حساب أو خادم).",
        introBulletTap = "نقرة سريعة +1 سيجارة / +1 علبة مع إمكانية التراجع.",
        introBulletHistory = "عرض السجل اليومي والأسبوعي والشهري.",
        introBulletReminder = "تنبيهات للحد اليومي لمساعدتك على التحكم.",
        introLocalNote = "تُحفظ بياناتك محلياً على جهازك.",
        questionnaireTitle = "استبيان سريع",
        questionnaireSubtitle = "تساعد إجاباتك في تخصيص هدفك والتحليلات المستقبلية (دون اتصال).",
        languageLabel = "اللغة",
        questionGoal = "ما هو هدفك الحالي؟",
        goalQuit = "أريد الإقلاع عن التدخين",
        goalReduce = "أريد التقليل تدريجياً",
        goalMonitor = "أريد فقط المتابعة والتحليل حالياً",
        questionEstimate = "التقدير اليومي للسجائر (اختياري، 0-200)",
        estimatePlaceholder = "مثال: 10",
        questionTrigger = "المحفّز الرئيسي للتدخين (اختياري)",
        triggerPickerLabel = "المحفّز",
        triggerNone = "اختر واحداً",
        triggerMorning = "في الصباح",
        triggerAfterMeal = "بعد الأكل",
        triggerStress = "عند التوتر",
        triggerSocial = "في التجمعات",
        triggerNight = "في الليل",
        triggerOther = "أخرى",
        questionSupport = "أريد تذكيرات ودعماً لتحقيق الهدف",
        questionMotivation = "دافعك / سببك (اختياري)",
        motivationPlaceholder = "مثال: صحة أفضل وتوفير المال",
        invalidEstimateError = "يجب أن يكون التقدير اليومي رقماً من 0 إلى 200.",
        reminderChannelName = "تذكيرات الإقلاع عن التدخين",
        reminderChannelDescription = "تذكيرات يومية وتنبيهات الحد اليومي للسجائر",
        dailyReminderTitle = "تذكّر هدف الإقلاع",
        dailyReminderBody = "كم سيجارة اليوم؟ افتح التطبيق للتسجيل وتذكّر التزامك بالإقلاع.",
        limitWarningTitle = "تحذير الحد اليومي للسجائر",
        limitExceededTitle = "تم بلوغ الحد اليومي للسجائر"
    )

    private val hindiStrings = SmokingStrings(
        languageCode = "hi",
        appTitle = "Smoking Count",
        backButton = "पीछे",
        nextButton = "आगे",
        saveAndStartButton = "सहेजें और शुरू करें",
        introHeadline = "अपनी धूम्रपान की आदत को धीरे-धीरे समझें।",
        introBody = "यह ऐप आपको बिना इंटरनेट (बिना अकाउंट/सर्वर) रोज़ाना सिगरेट गिनने में मदद करता है।",
        introBulletTap = "त्वरित टैप +1 सिगरेट / +1 पैक, अंडू के साथ।",
        introBulletHistory = "दैनिक, साप्ताहिक और मासिक इतिहास देखें।",
        introBulletReminder = "नियंत्रण के लिए दैनिक सीमा रिमाइंडर पाएं।",
        introLocalNote = "आपका डेटा आपके डिवाइस पर ही सुरक्षित रहता है।",
        questionnaireTitle = "संक्षिप्त प्रश्नावली",
        questionnaireSubtitle = "आपके उत्तर लक्ष्य और आगे के विश्लेषण को बेहतर बनाते हैं (ऑफ़लाइन)।",
        languageLabel = "भाषा",
        questionGoal = "आपका वर्तमान लक्ष्य क्या है?",
        goalQuit = "मैं धूम्रपान छोड़ना चाहता हूँ",
        goalReduce = "मैं धीरे-धीरे कम करना चाहता हूँ",
        goalMonitor = "मैं अभी केवल ट्रैक और विश्लेषण करना चाहता हूँ",
        questionEstimate = "प्रतिदिन अनुमानित सिगरेट (वैकल्पिक, 0-200)",
        estimatePlaceholder = "उदाहरण: 10",
        questionTrigger = "मुख्य कारण/ट्रिगर (वैकल्पिक)",
        triggerPickerLabel = "ट्रिगर",
        triggerNone = "एक चुनें",
        triggerMorning = "सुबह",
        triggerAfterMeal = "खाने के बाद",
        triggerStress = "तनाव के समय",
        triggerSocial = "दोस्तों/सामाजिक समय",
        triggerNight = "रात में",
        triggerOther = "अन्य",
        questionSupport = "मुझे रिमाइंडर और लक्ष्य सहायता चाहिए",
        questionMotivation = "आपकी प्रेरणा/कारण (वैकल्पिक)",
        motivationPlaceholder = "उदाहरण: बेहतर स्वास्थ्य और बचत",
        invalidEstimateError = "प्रतिदिन अनुमान 0 से 200 के बीच संख्या होनी चाहिए।",
        reminderChannelName = "धूम्रपान छोड़ने के रिमाइंडर",
        reminderChannelDescription = "दैनिक रिमाइंडर और सिगरेट सीमा चेतावनी",
        dailyReminderTitle = "छोड़ने का लक्ष्य याद रखें",
        dailyReminderBody = "आज कितनी सिगरेट हुईं? दर्ज करने और लक्ष्य याद रखने के लिए ऐप खोलें।",
        limitWarningTitle = "सिगरेट सीमा चेतावनी",
        limitExceededTitle = "आज की सिगरेट सीमा पूरी हुई"
    )

    private val chineseStrings = SmokingStrings(
        languageCode = "zh",
        appTitle = "Smoking Count",
        backButton = "返回",
        nextButton = "下一步",
        saveAndStartButton = "保存并开始",
        introHeadline = "一步步了解你的吸烟习惯。",
        introBody = "此应用帮助你离线记录每日吸烟数量（无需账号或服务器）。",
        introBulletTap = "快速点击 +1 支 / +1 包，支持撤销。",
        introBulletHistory = "查看每日、每周和每月记录。",
        introBulletReminder = "接收每日上限提醒，更好地控制节奏。",
        introLocalNote = "数据仅保存在你的本地设备中。",
        questionnaireTitle = "简短问卷",
        questionnaireSubtitle = "你的回答将用于调整目标与后续分析（完全离线）。",
        languageLabel = "语言",
        questionGoal = "你目前的目标是什么？",
        goalQuit = "我想戒烟",
        goalReduce = "我想逐步减少",
        goalMonitor = "我目前只想记录和分析",
        questionEstimate = "每日大约吸烟支数（可选，0-200）",
        estimatePlaceholder = "例如：10",
        questionTrigger = "主要诱因（可选）",
        triggerPickerLabel = "诱因",
        triggerNone = "请选择",
        triggerMorning = "早晨",
        triggerAfterMeal = "饭后",
        triggerStress = "压力大时",
        triggerSocial = "社交聚会时",
        triggerNight = "晚上",
        triggerOther = "其他",
        questionSupport = "我希望获得提醒与目标支持",
        questionMotivation = "你的动力/原因（可选）",
        motivationPlaceholder = "例如：更健康、省钱",
        invalidEstimateError = "每日估计支数必须是 0 到 200 之间的数字。",
        reminderChannelName = "戒烟提醒",
        reminderChannelDescription = "每日定时提醒与吸烟上限警告",
        dailyReminderTitle = "记住你的戒烟目标",
        dailyReminderBody = "今天抽了几支？打开应用记录并提醒自己坚持目标。",
        limitWarningTitle = "吸烟上限警告",
        limitExceededTitle = "已达到今日吸烟上限"
    )

    private val japaneseStrings = SmokingStrings(
        languageCode = "ja",
        appTitle = "Smoking Count",
        backButton = "戻る",
        nextButton = "次へ",
        saveAndStartButton = "保存して開始",
        introHeadline = "喫煙の習慣を少しずつ把握しましょう。",
        introBody = "アカウントやサーバー不要で、毎日の喫煙本数をオフラインで記録できます。",
        introBulletTap = "+1本 / +1箱をワンタップ記録、取り消しも可能。",
        introBulletHistory = "日別・週別・月別の履歴を確認。",
        introBulletReminder = "1日の上限リマインダーで無理なく管理。",
        introLocalNote = "データは端末内にローカル保存されます。",
        questionnaireTitle = "簡単なアンケート",
        questionnaireSubtitle = "回答は目標や今後の分析の調整に使われます（オフライン保存）。",
        languageLabel = "言語",
        questionGoal = "現在の目標は何ですか？",
        goalQuit = "禁煙したい",
        goalReduce = "少しずつ減らしたい",
        goalMonitor = "まずは記録・分析だけしたい",
        questionEstimate = "1日の目安本数（任意、0-200）",
        estimatePlaceholder = "例: 10",
        questionTrigger = "吸いたくなる主なきっかけ（任意）",
        triggerPickerLabel = "きっかけ",
        triggerNone = "選択してください",
        triggerMorning = "朝",
        triggerAfterMeal = "食後",
        triggerStress = "ストレス時",
        triggerSocial = "人付き合い・集まり",
        triggerNight = "夜",
        triggerOther = "その他",
        questionSupport = "リマインダーと目標サポートを受け取る",
        questionMotivation = "動機・理由（任意）",
        motivationPlaceholder = "例: 健康と節約のため",
        invalidEstimateError = "1日の目安本数は0〜200の数字で入力してください。",
        reminderChannelName = "禁煙リマインダー",
        reminderChannelDescription = "毎日のリマインダーと喫煙上限アラート",
        dailyReminderTitle = "禁煙目標を思い出しましょう",
        dailyReminderBody = "今日は何本吸いましたか？アプリを開いて記録し、目標を意識しましょう。",
        limitWarningTitle = "喫煙上限の警告",
        limitExceededTitle = "本日の喫煙上限に達しました"
    )

    private val koreanStrings = SmokingStrings(
        languageCode = "ko",
        appTitle = "Smoking Count",
        backButton = "뒤로",
        nextButton = "다음",
        saveAndStartButton = "저장하고 시작",
        introHeadline = "흡연 습관을 천천히 파악해 보세요.",
        introBody = "계정이나 서버 없이 오프라인으로 하루 흡연량을 기록할 수 있습니다.",
        introBulletTap = "+1개비 / +1갑 빠른 탭 및 실행 취소 지원.",
        introBulletHistory = "일간, 주간, 월간 기록 확인.",
        introBulletReminder = "하루 한도 알림으로 스스로 조절하세요.",
        introLocalNote = "모든 데이터는 기기에 로컬로 저장됩니다.",
        questionnaireTitle = "간단한 설문",
        questionnaireSubtitle = "응답 내용은 목표와 분석 설정에 활용됩니다(오프라인 유지).",
        languageLabel = "언어",
        questionGoal = "현재 목표가 무엇인가요?",
        goalQuit = "금연하고 싶어요",
        goalReduce = "서서히 줄이고 싶어요",
        goalMonitor = "일단은 기록과 분석만 하고 싶어요",
        questionEstimate = "하루 예상 흡연량 (선택, 0-200)",
        estimatePlaceholder = "예: 10",
        questionTrigger = "주된 흡연 계기 (선택)",
        triggerPickerLabel = "계기",
        triggerNone = "선택하세요",
        triggerMorning = "아침",
        triggerAfterMeal = "식사 후",
        triggerStress = "스트레스 받을 때",
        triggerSocial = "모임/사교 자리",
        triggerNight = "밤",
        triggerOther = "기타",
        questionSupport = "알림 및 목표 지원을 받고 싶어요",
        questionMotivation = "동기 / 이유 (선택)",
        motivationPlaceholder = "예: 건강과 절약을 위해",
        invalidEstimateError = "하루 예상 개비 수는 0에서 200 사이의 숫자여야 합니다.",
        reminderChannelName = "금연 알림",
        reminderChannelDescription = "매일 알림 및 흡연 한도 경고",
        dailyReminderTitle = "금연 목표를 기억하세요",
        dailyReminderBody = "오늘 몇 개비 피우셨나요? 앱을 열어 기록하고 목표를 지켜보세요.",
        limitWarningTitle = "흡연 한도 경고",
        limitExceededTitle = "오늘 흡연 한도에 도달했습니다"
    )

    private val turkishStrings = SmokingStrings(
        languageCode = "tr",
        appTitle = "Smoking Count",
        backButton = "Geri",
        nextButton = "İleri",
        saveAndStartButton = "Kaydet ve Başla",
        introHeadline = "Sigara alışkanlığını adım adım tanı.",
        introBody = "Bu uygulama günlük sigara sayını çevrimdışı olarak (hesap/sunucu olmadan) takip etmene yardımcı olur.",
        introBulletTap = "Hızlı +1 dal / +1 paket dokunuşu, geri alma desteğiyle.",
        introBulletHistory = "Günlük, haftalık ve aylık geçmişi görüntüle.",
        introBulletReminder = "Kontrolde kalmak için günlük sınır hatırlatmaları al.",
        introLocalNote = "Verilerin cihazında yerel olarak saklanır.",
        questionnaireTitle = "Kısa anket",
        questionnaireSubtitle = "Yanıtların hedefini ve gelecekteki analizleri uyarlamak için kullanılır (çevrimdışı).",
        languageLabel = "Dil",
        questionGoal = "Şu anki hedefin nedir?",
        goalQuit = "Sigarayı bırakmak istiyorum",
        goalReduce = "Yavaş yavaş azaltmak istiyorum",
        goalMonitor = "Şimdilik sadece takip ve analiz etmek istiyorum",
        questionEstimate = "Günlük tahmini sigara (isteğe bağlı, 0-200)",
        estimatePlaceholder = "Örnek: 10",
        questionTrigger = "Ana tetikleyici (isteğe bağlı)",
        triggerPickerLabel = "Tetikleyici",
        triggerNone = "Birini seç",
        triggerMorning = "Sabah",
        triggerAfterMeal = "Yemekten sonra",
        triggerStress = "Stresliyken",
        triggerSocial = "Sosyal ortamlarda",
        triggerNight = "Gece",
        triggerOther = "Diğer",
        questionSupport = "Hatırlatma ve hedef desteği istiyorum",
        questionMotivation = "Motivasyonun / nedenin (isteğe bağlı)",
        motivationPlaceholder = "Örnek: daha sağlıklı olmak ve tasarruf etmek",
        invalidEstimateError = "Günlük tahmin 0 ile 200 arasında bir sayı olmalıdır.",
        reminderChannelName = "Sigarayı Bırakma Hatırlatıcıları",
        reminderChannelDescription = "Günlük hatırlatmalar ve sigara sınırı uyarıları",
        dailyReminderTitle = "Bırakma hedefini hatırla",
        dailyReminderBody = "Bugün kaç sigara içtin? Kaydetmek ve hedefini hatırlamak için uygulamayı aç.",
        limitWarningTitle = "Sigara sınırı uyarısı",
        limitExceededTitle = "Bugünkü sigara sınırına ulaşıldı"
    )

    private val vietnameseStrings = SmokingStrings(
        languageCode = "vi",
        appTitle = "Smoking Count",
        backButton = "Quay lại",
        nextButton = "Tiếp tục",
        saveAndStartButton = "Lưu & Bắt đầu",
        introHeadline = "Hiểu rõ thói quen hút thuốc của bạn, từng bước một.",
        introBody = "Ứng dụng giúp bạn ghi lại số điếu thuốc hằng ngày ngoại tuyến (không cần tài khoản hay máy chủ).",
        introBulletTap = "Chạm nhanh +1 điếu / +1 bao, có thể hoàn tác.",
        introBulletHistory = "Xem lịch sử theo ngày, tuần và tháng.",
        introBulletReminder = "Nhận nhắc nhở giới hạn hằng ngày để kiểm soát tốt hơn.",
        introLocalNote = "Dữ liệu được lưu cục bộ trên thiết bị của bạn.",
        questionnaireTitle = "Khảo sát ngắn",
        questionnaireSubtitle = "Câu trả lời giúp điều chỉnh mục tiêu và phân tích sau này (ngoại tuyến).",
        languageLabel = "Ngôn ngữ",
        questionGoal = "Mục tiêu hiện tại của bạn là gì?",
        goalQuit = "Tôi muốn bỏ thuốc lá",
        goalReduce = "Tôi muốn giảm dần",
        goalMonitor = "Tôi chỉ muốn theo dõi và phân tích trước",
        questionEstimate = "Ước lượng số điếu mỗi ngày (tùy chọn, 0-200)",
        estimatePlaceholder = "Ví dụ: 10",
        questionTrigger = "Tác nhân chính khiến bạn hút (tùy chọn)",
        triggerPickerLabel = "Tác nhân",
        triggerNone = "Chọn một mục",
        triggerMorning = "Buổi sáng",
        triggerAfterMeal = "Sau bữa ăn",
        triggerStress = "Khi căng thẳng",
        triggerSocial = "Khi tụ tập/giao tiếp",
        triggerNight = "Buổi tối",
        triggerOther = "Khác",
        questionSupport = "Tôi muốn nhận nhắc nhở & hỗ trợ mục tiêu",
        questionMotivation = "Động lực / lý do của bạn (tùy chọn)",
        motivationPlaceholder = "Ví dụ: khỏe mạnh hơn và tiết kiệm tiền",
        invalidEstimateError = "Số điếu ước lượng mỗi ngày phải là số từ 0 đến 200.",
        reminderChannelName = "Nhắc nhở bỏ thuốc lá",
        reminderChannelDescription = "Nhắc nhở hằng ngày và cảnh báo giới hạn thuốc lá",
        dailyReminderTitle = "Nhớ mục tiêu bỏ thuốc",
        dailyReminderBody = "Hôm nay bạn đã hút bao nhiêu điếu? Mở ứng dụng để ghi lại và giữ vững mục tiêu.",
        limitWarningTitle = "Cảnh báo giới hạn thuốc lá",
        limitExceededTitle = "Đã đạt giới hạn thuốc lá hôm nay"
    )

    private val thaiStrings = SmokingStrings(
        languageCode = "th",
        appTitle = "Smoking Count",
        backButton = "ย้อนกลับ",
        nextButton = "ถัดไป",
        saveAndStartButton = "บันทึกและเริ่มใช้งาน",
        introHeadline = "เข้าใจพฤติกรรมการสูบบุหรี่ของคุณทีละก้าว",
        introBody = "แอปนี้ช่วยบันทึกจำนวนบุหรี่รายวันแบบออฟไลน์ (ไม่ต้องใช้บัญชีหรือเซิร์ฟเวอร์)",
        introBulletTap = "แตะบันทึกเร็ว +1 มวน / +1 ซอง และยกเลิกได้",
        introBulletHistory = "ดูประวัติรายวัน รายสัปดาห์ และรายเดือน",
        introBulletReminder = "รับการแจ้งเตือนขีดจำกัดรายวันเพื่อควบคุมตัวเอง",
        introLocalNote = "ข้อมูลถูกเก็บไว้ในเครื่องของคุณเท่านั้น",
        questionnaireTitle = "แบบสอบถามสั้นๆ",
        questionnaireSubtitle = "คำตอบของคุณช่วยปรับเป้าหมายและการวิเคราะห์ในอนาคต (แบบออฟไลน์)",
        languageLabel = "ภาษา",
        questionGoal = "เป้าหมายของคุณตอนนี้คืออะไร?",
        goalQuit = "ฉันต้องการเลิกสูบบุหรี่",
        goalReduce = "ฉันต้องการค่อยๆ ลดลง",
        goalMonitor = "ฉันแค่อยากติดตามและวิเคราะห์ก่อน",
        questionEstimate = "จำนวนบุหรี่โดยประมาณต่อวัน (ไม่บังคับ, 0-200)",
        estimatePlaceholder = "ตัวอย่าง: 10",
        questionTrigger = "สิ่งกระตุ้นหลักในการสูบ (ไม่บังคับ)",
        triggerPickerLabel = "สิ่งกระตุ้น",
        triggerNone = "เลือกหนึ่งข้อ",
        triggerMorning = "ตอนเช้า",
        triggerAfterMeal = "หลังอาหาร",
        triggerStress = "เมื่อเครียด",
        triggerSocial = "เข้าสังคม/สังสรรค์",
        triggerNight = "ตอนกลางคืน",
        triggerOther = "อื่นๆ",
        questionSupport = "ฉันต้องการการแจ้งเตือนและตัวช่วยเป้าหมาย",
        questionMotivation = "แรงจูงใจ / เหตุผลของคุณ (ไม่บังคับ)",
        motivationPlaceholder = "ตัวอย่าง: สุขภาพดีขึ้นและประหยัดเงิน",
        invalidEstimateError = "จำนวนบุหรี่ต่อวันโดยประมาณต้องเป็นตัวเลข 0 ถึง 200",
        reminderChannelName = "การแจ้งเตือนเลิกบุหรี่",
        reminderChannelDescription = "การแจ้งเตือนรายวันและแจ้งเตือนขีดจำกัดบุหรี่",
        dailyReminderTitle = "อย่าลืมเป้าหมายเลิกบุหรี่",
        dailyReminderBody = "วันนี้สูบไปกี่มวนแล้ว? เปิดแอปเพื่อบันทึกและทบทวนเป้าหมายของคุณ",
        limitWarningTitle = "คำเตือนขีดจำกัดบุหรี่",
        limitExceededTitle = "ถึงขีดจำกัดบุหรี่ของวันนี้แล้ว"
    )

    private val catalog: Map<String, SmokingStrings> = mapOf(
        "id" to indonesianStrings,
        "en" to englishStrings,
        "es" to spanishStrings,
        "fr" to frenchStrings,
        "de" to germanStrings,
        "pt" to portugueseStrings,
        "ru" to russianStrings,
        "ar" to arabicStrings,
        "hi" to hindiStrings,
        "zh" to chineseStrings,
        "ja" to japaneseStrings,
        "ko" to koreanStrings,
        "tr" to turkishStrings,
        "vi" to vietnameseStrings,
        "th" to thaiStrings
    )
}
