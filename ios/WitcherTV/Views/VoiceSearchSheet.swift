import SwiftUI

struct VoiceSearchSheet: View {
    let lang: String
    let onResult: (String) -> Void

    @Environment(\.dismiss) private var dismiss
    @StateObject private var speech = SpeechRecognizerService()
    @State private var voiceLocale = "en-IN"
    @State private var pulse = false

    var body: some View {
        VStack(spacing: 18) {
            HStack {
                Text(L10n.string("voice_title", lang: lang))
                    .font(.title3.weight(.bold))
                    .foregroundColor(Theme.textPrimary)
                Spacer()
                Button {
                    voiceLocale = (voiceLocale == "en-IN") ? "hi-IN" : "en-IN"
                    startListening()
                } label: {
                    let label = (voiceLocale == "hi-IN")
                        ? L10n.string("voice_lang_hi", lang: lang)
                        : L10n.string("voice_lang_en", lang: lang)
                    Text(L10n.format("voice_lang_toggle", lang: lang, label))
                        .font(.caption.weight(.bold))
                        .foregroundColor(Theme.accentFocus)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(Theme.accentFocusSoft)
                        .clipShape(Capsule())
                }
            }

            Spacer(minLength: 4)

            Button {
                if speech.isListening {
                    speech.stop()
                } else {
                    startListening()
                }
            } label: {
                ZStack {
                    if speech.isListening {
                        Circle()
                            .fill(Theme.accentFocus.opacity(0.22))
                            .frame(width: 112, height: 112)
                            .scaleEffect(pulse ? 1.18 : 0.92)
                            .animation(.easeInOut(duration: 0.75).repeatForever(autoreverses: true), value: pulse)
                    }
                    Circle()
                        .fill(speech.isListening ? Theme.accentFocus : Theme.bgCardFocused)
                        .frame(width: 82, height: 82)
                    Image(systemName: speech.isListening ? "waveform" : "mic.fill")
                        .font(.system(size: 32, weight: .bold))
                        .foregroundColor(speech.isListening ? Theme.bgPrimary : Theme.accentFocus)
                }
            }
            .buttonStyle(.plain)

            if let err = speech.errorMessage {
                Text(err)
                    .font(.subheadline)
                    .foregroundColor(Theme.accentLive)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 12)
            } else if !speech.transcript.isEmpty {
                Text("\"\(speech.transcript)\"")
                    .font(.headline)
                    .foregroundColor(Theme.accentFocus)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 12)
            } else if speech.isListening {
                Text(L10n.string("voice_listening", lang: lang))
                    .font(.subheadline.weight(.medium))
                    .foregroundColor(Theme.textPrimary)
            } else {
                Text(L10n.string("voice_tap_to_speak", lang: lang))
                    .font(.subheadline)
                    .foregroundColor(Theme.textSecondary)
            }

            Text(L10n.string("voice_hint", lang: lang))
                .font(.caption)
                .foregroundColor(Theme.textMuted)
                .multilineTextAlignment(.center)

            Spacer(minLength: 4)

            HStack(spacing: 12) {
                Button(L10n.string("voice_btn_cancel", lang: lang)) {
                    speech.stop()
                    dismiss()
                }
                .font(.subheadline.weight(.semibold))
                .foregroundColor(Theme.textSecondary)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 12)
                .background(Theme.bgPillInactive)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                Button(L10n.string("voice_btn_retry", lang: lang)) {
                    startListening()
                }
                .font(.subheadline.weight(.bold))
                .foregroundColor(Theme.textDark)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 12)
                .background(Theme.accentFocus)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
        }
        .padding(20)
        .background(Theme.bgSecondary.ignoresSafeArea())
        .onAppear {
            voiceLocale = (lang == L10n.langHindi) ? "hi-IN" : "en-IN"
            pulse = true
            startListening()
        }
        .onDisappear {
            speech.stop()
        }
    }

    private func startListening() {
        speech.start(localeIdentifier: voiceLocale, lang: lang) { result in
            dismiss()
            onResult(result)
        }
    }
}
