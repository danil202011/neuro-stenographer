import SwiftUI

struct ContentView: View {
    @StateObject private var recorder = RecordingStore()

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 24) {
                    Image(systemName: recorder.isRecording ? "waveform" : "waveform.badge.mic")
                        .font(.system(size: 48, weight: .medium))
                        .foregroundStyle(recorder.isRecording ? Color.red : Color.accentColor)
                        .padding(.top, 24)

                    Text(recorder.isRecording ? recorder.elapsedText : "Готово к записи")
                        .font(.system(.title, design: .rounded, weight: .semibold).monospacedDigit())

                    Button(action: recorder.isRecording ? recorder.stop : recorder.start) {
                        Label(
                            recorder.isRecording ? "Завершить запись" : (recorder.isFinishing ? "Сохраняем запись…" : (recorder.isStarting ? "Загружаем модель…" : "Начать запись")),
                            systemImage: recorder.isRecording ? "stop.fill" : "record.circle"
                        )
                        .font(.headline)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 16)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(recorder.isRecording ? .red : .accentColor)
                    .disabled(recorder.isStarting || recorder.isFinishing)

                    VStack(alignment: .leading, spacing: 10) {
                        Text("Черновые субтитры")
                            .font(.headline)
                        Text(recorder.captionText.isEmpty ? "Текст появится во время записи" : recorder.captionText)
                            .font(.body)
                            .frame(maxWidth: .infinity, minHeight: 100, alignment: .topLeading)
                            .textSelection(.enabled)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding()
                    .background(.secondary.opacity(0.08), in: RoundedRectangle(cornerRadius: 16))

                    if !recorder.recordings.isEmpty {
                        VStack(alignment: .leading, spacing: 12) {
                            Text("Записи")
                                .font(.headline)
                            ForEach(recorder.recordings) { item in
                                HStack(alignment: .top) {
                                    VStack(alignment: .leading, spacing: 4) {
                                        Text(item.title).font(.subheadline.weight(.medium))
                                        Text(item.transcript.isEmpty ? "Аудиозапись" : item.transcript)
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                            .lineLimit(3)
                                    }
                                    Spacer(minLength: 8)
                                    ShareLink(item: item.audioURL) {
                                        Image(systemName: "square.and.arrow.up")
                                    }
                                    .accessibilityLabel("Поделиться аудиозаписью")
                                }
                                .padding(.vertical, 6)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .padding(.horizontal)
            }
            .navigationTitle("Нейро-стенографист")
            .navigationBarTitleDisplayMode(.inline)
            .alert("Не удалось начать запись", isPresented: Binding(
                get: { recorder.errorMessage != nil },
                set: { if !$0 { recorder.errorMessage = nil } }
            )) {
                Button("OK", role: .cancel) { recorder.errorMessage = nil }
            } message: {
                Text(recorder.errorMessage ?? "")
            }
            .onAppear(perform: recorder.reloadRecordings)
        }
    }
}
