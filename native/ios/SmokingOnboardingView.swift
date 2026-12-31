#if os(iOS) && canImport(SwiftUI)
import SwiftUI

/// Model jawaban kuesioner onboarding (disimpan ke `SmokingUserProfile` via `SmokingCore`).
public struct SmokingOnboardingAnswers: Equatable {
    public var goal: String = "monitor" // "quit" | "reduce" | "monitor"
    public var dailyCigarettesEstimate: UInt64 = 0
    public var smokingTrigger: String = "" // "" | pagi | setelah_makan | saat_stres | sosial | malam | lainnya
    public var wantsReminderSupport: Bool = false
    public var motivation: String = ""
    public var language: String = SmokingI18n.currentLanguage()

    public init() {}

    public func asProfile(completed now: Date = Date()) -> SmokingUserProfile {
        SmokingUserProfile(
            onboarding_completed: true,
            completed_unix_sec: Int64(now.timeIntervalSince1970),
            goal: goal,
            daily_cigarettes_estimate: dailyCigarettesEstimate,
            smoking_trigger: smokingTrigger,
            wants_reminder_support: wantsReminderSupport,
            motivation: motivation,
            language: language
        )
    }
}

/// Layar onboarding + kuesioner awal (SwiftUI).
/// - Menjelaskan fungsi aplikasi secara singkat.
/// - Menanyakan tujuan: ingin berhenti, ingin mengurangi, atau hanya memantau untuk analisis.
/// - Menyimpan jawaban ke `SmokingCore.updateProfile(...)` (lokal/offline).
public struct SmokingOnboardingView: View {
    private let core: SmokingCore
    private let onFinished: (SmokingUserProfile) -> Void

    @State private var step: Int = 0
    @State private var answers = SmokingOnboardingAnswers()
    @State private var estimateText: String = ""
    @State private var isSaving = false
    @State private var errorMessage: String?

    public init(core: SmokingCore, onFinished: @escaping (SmokingUserProfile) -> Void) {
        self.core = core
        self.onFinished = onFinished
    }

    private var strings: SmokingStrings {
        SmokingI18n.strings(for: answers.language)
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(strings.appTitle)
                .font(.largeTitle).bold()

            if step == 0 {
                introStep
            } else {
                questionnaireStep
            }

            if let errorMessage {
                Text(errorMessage)
                    .font(.footnote)
                    .foregroundStyle(.red)
            }

            Spacer()

            HStack {
                if step > 0 {
                    Button(strings.backButton) { step = 0 }
                        .buttonStyle(.bordered)
                }
                Spacer()
                Button(step == 0 ? strings.nextButton : strings.saveAndStartButton) {
                    next()
                }
                .buttonStyle(.borderedProminent)
                .disabled(isSaving)
            }
        }
        .padding(24)
    }

    private var introStep: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(strings.introHeadline)
                .font(.title3).bold()
            Text(strings.introBody)
            Label(strings.introBulletTap, systemImage: "hand.tap")
            Label(strings.introBulletHistory, systemImage: "calendar")
            Label(strings.introBulletReminder, systemImage: "bell")
            Text(strings.introLocalNote)
                .font(.footnote)
                .foregroundStyle(.secondary)

            HStack {
                Text(strings.languageLabel)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                Spacer()
                Picker(strings.languageLabel, selection: $answers.language) {
                    ForEach(SmokingI18n.supportedLanguages) { lang in
                        Text(lang.nativeName).tag(lang.code)
                    }
                }
                .pickerStyle(.menu)
            }
            .padding(.top, 8)
        }
    }

    private var questionnaireStep: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(strings.questionnaireTitle)
                .font(.title3).bold()
            Text(strings.questionnaireSubtitle)
                .font(.footnote)
                .foregroundStyle(.secondary)

            Text(strings.questionGoal)
                .font(.headline)
            ForEach(strings.goalOptions, id: \.value) { option in
                goalButton(title: option.label, value: option.value)
            }

            Text(strings.questionEstimate)
                .font(.headline)
            TextField(strings.estimatePlaceholder, text: $estimateText)
                .textFieldStyle(.roundedBorder)
#if os(iOS)
                .keyboardType(.numberPad)
#endif

            Text(strings.questionTrigger)
                .font(.headline)
            Picker(strings.triggerPickerLabel, selection: $answers.smokingTrigger) {
                ForEach(strings.triggerOptions, id: \.value) { option in
                    Text(option.label).tag(option.value)
                }
            }
            .pickerStyle(.menu)

            Toggle(strings.questionSupport, isOn: $answers.wantsReminderSupport)

            Text(strings.questionMotivation)
                .font(.headline)
            TextField(strings.motivationPlaceholder, text: $answers.motivation)
                .textFieldStyle(.roundedBorder)
        }
    }

    private func goalButton(title: String, value: String) -> some View {
        Button {
            answers.goal = value
        } label: {
            HStack {
                Image(systemName: answers.goal == value ? "largecircle.fill.circle" : "circle")
                Text(title)
                    .foregroundStyle(.primary)
                Spacer()
            }
        }
        .buttonStyle(.plain)
    }

    private func next() {
        errorMessage = nil
        if step == 0 {
            step = 1
            return
        }
        let trimmed = estimateText.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty {
            guard let n = UInt64(trimmed), n <= 200 else {
                errorMessage = strings.invalidEstimateError
                return
            }
            answers.dailyCigarettesEstimate = n
        } else {
            answers.dailyCigarettesEstimate = 0
        }

        isSaving = true
        Task {
            do {
                let saved = try await Task.detached(priority: .userInitiated) {
                    try core.updateProfile(answers.asProfile())
                }.value
                await MainActor.run {
                    isSaving = false
                    onFinished(saved)
                }
            } catch {
                await MainActor.run {
                    isSaving = false
                    errorMessage = error.localizedDescription
                }
            }
        }
    }
}

#endif
