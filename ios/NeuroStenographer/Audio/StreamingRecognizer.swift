import Foundation
import SherpaOnnx

struct RecognitionUpdate {
    let text: String
    let isEndpoint: Bool
}

enum StreamingRecognizerError: LocalizedError {
    case modelMissing

    var errorDescription: String? {
        switch self {
        case .modelMissing:
            return "Модель T-one не найдена. На Mac выполните ios/scripts/fetch-models.sh и снова соберите приложение в Xcode."
        }
    }
}

final class StreamingRecognizer {
    private let recognizer: SherpaOnnxRecognizer

    init() throws {
        guard let resources = Bundle.main.resourceURL else { throw StreamingRecognizerError.modelMissing }
        let directory = resources.appendingPathComponent("Models/T-one", isDirectory: true)
        let modelURL = directory.appendingPathComponent("model.onnx")
        let tokensURL = directory.appendingPathComponent("tokens.txt")
        guard FileManager.default.fileExists(atPath: modelURL.path),
              FileManager.default.fileExists(atPath: tokensURL.path) else {
            throw StreamingRecognizerError.modelMissing
        }

        let model = sherpaOnnxOnlineToneCtcModelConfig(model: modelURL.path)
        let modelConfig = sherpaOnnxOnlineModelConfig(
            tokens: tokensURL.path,
            numThreads: 2,
            provider: "cpu",
            toneCtc: model
        )
        var config = sherpaOnnxOnlineRecognizerConfig(
            featConfig: sherpaOnnxFeatureConfig(sampleRate: 16_000, featureDim: 80),
            modelConfig: modelConfig,
            enableEndpoint: true
        )
        self.recognizer = withUnsafePointer(to: &config) { pointer in
            SherpaOnnxRecognizer(config: pointer)
        }
    }

    func accept(_ samples: [Float], sampleRate: Int) -> RecognitionUpdate {
        recognizer.acceptWaveform(samples: samples, sampleRate: sampleRate)
        while recognizer.isReady() {
            recognizer.decode()
        }
        let text = recognizer.getResult().text.trimmingCharacters(in: .whitespacesAndNewlines)
        let isEndpoint = recognizer.isEndpoint()
        if isEndpoint {
            recognizer.reset()
        }
        return RecognitionUpdate(text: text, isEndpoint: isEndpoint)
    }

    func finish() -> String {
        recognizer.inputFinished()
        while recognizer.isReady() {
            recognizer.decode()
        }
        return recognizer.getResult().text.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
