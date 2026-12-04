import AVFoundation
import Combine
import Foundation

struct RecordingItem: Identifiable {
    let audioURL: URL
    let transcript: String

    var id: URL { audioURL }
    var title: String { audioURL.deletingPathExtension().lastPathComponent }
}

final class RecordingStore: ObservableObject {
    @Published private(set) var isRecording = false
    @Published private(set) var isStarting = false
    @Published private(set) var isFinishing = false
    @Published private(set) var elapsedSeconds = 0
    @Published private(set) var segments: [String] = []
    @Published private(set) var partialText = ""
    @Published private(set) var recordings: [RecordingItem] = []
    @Published var errorMessage: String?

    var captionText: String { (segments + [partialText]).filter { !$0.isEmpty }.joined(separator: "\n") }
    var elapsedText: String { String(format: "%02d:%02d", elapsedSeconds / 60, elapsedSeconds % 60) }

    private let captureQueue = DispatchQueue(label: "io.github.danil202011.stenographer.capture", qos: .userInitiated)
    private var engine: AVAudioEngine?
    private var recognizer: StreamingRecognizer?
    private var writer: WaveFileWriter?
    private var capturedSegments: [String] = []
    private var currentTranscriptURL: URL?
    private var timer: Timer?

    func start() {
        guard !isStarting, !isRecording, !isFinishing else { return }
        isStarting = true
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            do {
                let recognizer = try StreamingRecognizer()
                DispatchQueue.main.async { self?.startCapture(recognizer: recognizer) }
            } catch {
                DispatchQueue.main.async {
                    self?.isStarting = false
                    self?.errorMessage = error.localizedDescription
                }
            }
        }
    }

    func stop() {
        guard isRecording, let engine,
              let transcriptURL = currentTranscriptURL,
              let recognizer, let writer else { return }
        isRecording = false
        isFinishing = true
        timer?.invalidate()
        timer = nil
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        self.engine = nil

        captureQueue.async { [self] in
            let tail = recognizer.finish()
            try? writer.finish()
            self.writeTranscript(segments: self.capturedSegments, tail: tail, to: transcriptURL)
            self.capturedSegments = []
            self.recognizer = nil
            self.writer = nil
            self.currentTranscriptURL = nil
            DispatchQueue.main.async {
                if !tail.isEmpty { self.segments.append(tail) }
                self.partialText = ""
                self.isFinishing = false
                self.reloadRecordings()
            }
        }
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    func reloadRecordings() {
        let directory = recordingsDirectory
        let urls = (try? FileManager.default.contentsOfDirectory(
            at: directory,
            includingPropertiesForKeys: [.creationDateKey],
            options: [.skipsHiddenFiles]
        )) ?? []
        recordings = urls.filter { $0.pathExtension == "wav" }.sorted { $0.lastPathComponent > $1.lastPathComponent }.map { url in
            let textURL = url.deletingPathExtension().appendingPathExtension("txt")
            let text = (try? String(contentsOf: textURL, encoding: .utf8)) ?? ""
            return RecordingItem(audioURL: url, transcript: text)
        }
    }

    private func startCapture(recognizer: StreamingRecognizer) {
        do {
            let audioSession = AVAudioSession.sharedInstance()
            try audioSession.setCategory(.playAndRecord, mode: .default, options: [.defaultToSpeaker, .allowBluetooth])
            try audioSession.setActive(true)

            let audioEngine = AVAudioEngine()
            let input = audioEngine.inputNode
            let format = input.outputFormat(forBus: 0)
            guard format.sampleRate > 0, format.channelCount > 0, format.commonFormat == .pcmFormatFloat32 else {
                throw RecordingError.unsupportedMicrophoneFormat
            }

            let name = Self.timestamp()
            let audioURL = recordingsDirectory.appendingPathComponent(name).appendingPathExtension("wav")
            let transcriptURL = recordingsDirectory.appendingPathComponent(name).appendingPathExtension("txt")
            let writer = try WaveFileWriter(url: audioURL, sampleRate: 16_000)
            segments = []
            capturedSegments = []
            partialText = ""
            elapsedSeconds = 0

            self.recognizer = recognizer
            self.writer = writer
            self.currentTranscriptURL = transcriptURL
            self.engine = audioEngine
            input.installTap(onBus: 0, bufferSize: 1_600, format: format) { [weak self] buffer, _ in
                guard let samples = Self.copyMonoSamples(from: buffer) else { return }
                let sampleRate = Int(buffer.format.sampleRate)
                self?.captureQueue.async { [weak self] in
                    self?.consume(samples, sampleRate: sampleRate)
                }
            }
            audioEngine.prepare()
            try audioEngine.start()

            isStarting = false
            isRecording = true
            timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
                Task { @MainActor in self?.elapsedSeconds += 1 }
            }
        } catch {
            engine?.inputNode.removeTap(onBus: 0)
            engine?.stop()
            self.engine = nil
            self.recognizer = nil
            self.writer = nil
            self.currentTranscriptURL = nil
            isStarting = false
            errorMessage = error.localizedDescription
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
    }

    private func consume(_ samples: [Float], sampleRate: Int) {
        guard let recognizer, let writer else { return }
        do {
            let normalized = Self.resampleTo16kHz(samples, from: sampleRate)
            guard !normalized.isEmpty else { return }
            try writer.write(normalized)
            let update = recognizer.accept(normalized, sampleRate: 16_000)
            if update.isEndpoint, !update.text.isEmpty {
                capturedSegments.append(update.text)
            }
            DispatchQueue.main.async { [weak self] in
                guard let self else { return }
                if update.isEndpoint {
                    if !update.text.isEmpty { self.segments.append(update.text) }
                    self.partialText = ""
                } else {
                    self.partialText = update.text
                }
            }
        } catch {
            DispatchQueue.main.async { [weak self] in self?.errorMessage = "Не удалось сохранить аудио: \(error.localizedDescription)" }
        }
    }

    private func writeTranscript(segments: [String], tail: String, to url: URL) {
        var completed = segments
        if !tail.isEmpty, completed.last != tail { completed.append(tail) }
        let text = completed.joined(separator: "\n")
        try? text.write(to: url, atomically: true, encoding: .utf8)
    }

    private var recordingsDirectory: URL {
        let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let directory = documents.appendingPathComponent("Recordings", isDirectory: true)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        return directory
    }

    private static func timestamp() -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd_HH-mm-ss"
        return formatter.string(from: Date())
    }

    private static func copyMonoSamples(from buffer: AVAudioPCMBuffer) -> [Float]? {
        guard let channels = buffer.floatChannelData else { return nil }
        let frameCount = Int(buffer.frameLength)
        let channelCount = Int(buffer.format.channelCount)
        guard frameCount > 0, channelCount > 0 else { return nil }
        var mono = [Float](repeating: 0, count: frameCount)
        for frame in 0..<frameCount {
            var value: Float = 0
            for channel in 0..<channelCount {
                let sample = buffer.format.isInterleaved
                    ? channels[0][frame * channelCount + channel]
                    : channels[channel][frame]
                value += sample
            }
            mono[frame] = value / Float(channelCount)
        }
        return mono
    }

    private static func resampleTo16kHz(_ samples: [Float], from sampleRate: Int) -> [Float] {
        guard sampleRate > 0 else { return [] }
        guard sampleRate != 16_000 else { return samples }
        let ratio = Double(sampleRate) / 16_000
        let outputCount = Int(Double(samples.count) / ratio)
        guard outputCount > 0 else { return [] }
        var output = [Float](repeating: 0, count: outputCount)
        for outputIndex in 0..<outputCount {
            let start = Double(outputIndex) * ratio
            let end = Double(outputIndex + 1) * ratio
            let firstInput = Int(start)
            let lastInput = min(samples.count - 1, Int(ceil(end)) - 1)
            var weightedValue = 0.0
            var totalWeight = 0.0
            for inputIndex in firstInput...lastInput {
                let overlap = max(0, min(end, Double(inputIndex + 1)) - max(start, Double(inputIndex)))
                weightedValue += Double(samples[inputIndex]) * overlap
                totalWeight += overlap
            }
            output[outputIndex] = Float(weightedValue / max(totalWeight, 1))
        }
        return output
    }

    private enum RecordingError: LocalizedError {
        case unsupportedMicrophoneFormat

        var errorDescription: String? {
            "Микрофон вернул неподдерживаемый аудиоформат."
        }
    }
}
