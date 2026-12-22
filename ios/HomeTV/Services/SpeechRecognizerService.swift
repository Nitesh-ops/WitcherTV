import AVFoundation
import Foundation
import Speech

@MainActor
final class SpeechRecognizerService: ObservableObject {
    @Published var isListening = false
    @Published var transcript = ""
    @Published var errorMessage: String?

    private var audioEngine = AVAudioEngine()
    private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest?
    private var recognitionTask: SFSpeechRecognitionTask?
    private var finishTimer: Timer?
    private var hasDeliveredResult = false

    func start(localeIdentifier: String, lang: String, onFinalResult: @escaping (String) -> Void) {
        stop()
        errorMessage = nil
        transcript = ""
        hasDeliveredResult = false

        SFSpeechRecognizer.requestAuthorization { [weak self] authStatus in
            Task { @MainActor in
                guard let self else { return }
                guard authStatus == .authorized else {
                    self.errorMessage = L10n.string("voice_permission_needed", lang: lang)
                    return
                }
                self.requestMicAndBegin(localeIdentifier: localeIdentifier, lang: lang, onFinalResult: onFinalResult)
            }
        }
    }

    private func requestMicAndBegin(localeIdentifier: String, lang: String, onFinalResult: @escaping (String) -> Void) {
        AVAudioSession.sharedInstance().requestRecordPermission { [weak self] granted in
            Task { @MainActor in
                guard let self else { return }
                guard granted else {
                    self.errorMessage = L10n.string("voice_permission_needed", lang: lang)
                    return
                }
                self.beginSession(localeIdentifier: localeIdentifier, lang: lang, onFinalResult: onFinalResult)
            }
        }
    }

    private func beginSession(localeIdentifier: String, lang: String, onFinalResult: @escaping (String) -> Void) {
        guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: localeIdentifier))
                ?? SFSpeechRecognizer(),
              recognizer.isAvailable else {
            errorMessage = L10n.string("voice_unavailable", lang: lang)
            return
        }

        do {
            let audioSession = AVAudioSession.sharedInstance()
            try audioSession.setCategory(.playAndRecord, mode: .measurement, options: [.defaultToSpeaker, .allowBluetooth, .duckOthers])
            try audioSession.setActive(true, options: .notifyOthersOnDeactivation)

            let request = SFSpeechAudioBufferRecognitionRequest()
            request.shouldReportPartialResults = true
            self.recognitionRequest = request

            audioEngine = AVAudioEngine()
            let inputNode = audioEngine.inputNode
            let recordingFormat = inputNode.outputFormat(forBus: 0)
            inputNode.removeTap(onBus: 0)
            inputNode.installTap(onBus: 0, bufferSize: 1024, format: recordingFormat) { buffer, _ in
                request.append(buffer)
            }

            audioEngine.prepare()
            try audioEngine.start()
            isListening = true

            recognitionTask = recognizer.recognitionTask(with: request) { [weak self] result, error in
                Task { @MainActor in
                    guard let self else { return }
                    if let result {
                        let text = result.bestTranscription.formattedString.trimmingCharacters(in: .whitespacesAndNewlines)
                        self.transcript = text
                        self.finishTimer?.invalidate()

                        if result.isFinal {
                            self.deliverResult(text, lang: lang, onFinalResult: onFinalResult)
                            return
                        } else if !text.isEmpty {
                            // Auto-finalize after 1.6s of silence
                            self.finishTimer = Timer.scheduledTimer(withTimeInterval: 1.6, repeats: false) { [weak self] _ in
                                Task { @MainActor in
                                    guard let self else { return }
                                    self.deliverResult(self.transcript, lang: lang, onFinalResult: onFinalResult)
                                }
                            }
                        }
                    }

                    if error != nil && !self.hasDeliveredResult {
                        let current = self.transcript.trimmingCharacters(in: .whitespacesAndNewlines)
                        if !current.isEmpty {
                            self.deliverResult(current, lang: lang, onFinalResult: onFinalResult)
                        } else if self.isListening {
                            self.stop()
                            self.errorMessage = L10n.string("voice_no_match", lang: lang)
                        }
                    }
                }
            }
        } catch {
            stop()
            errorMessage = L10n.string("voice_unavailable", lang: lang)
        }
    }

    private func deliverResult(_ text: String, lang: String, onFinalResult: @escaping (String) -> Void) {
        guard !hasDeliveredResult else { return }
        hasDeliveredResult = true
        stop()
        let cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.isEmpty {
            errorMessage = L10n.string("voice_no_match", lang: lang)
        } else {
            onFinalResult(cleaned)
        }
    }

    func stop() {
        finishTimer?.invalidate()
        finishTimer = nil

        if audioEngine.isRunning {
            audioEngine.stop()
            audioEngine.inputNode.removeTap(onBus: 0)
        }
        recognitionRequest?.endAudio()
        recognitionRequest = nil
        recognitionTask?.cancel()
        recognitionTask = nil
        isListening = false

        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback, options: [])
    }
}
