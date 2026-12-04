import Foundation

final class WaveFileWriter {
    private let handle: FileHandle
    private let sampleRate: UInt32
    private var dataLength: UInt32 = 0

    init(url: URL, sampleRate: Int) throws {
        self.sampleRate = UInt32(sampleRate)
        FileManager.default.createFile(atPath: url.path, contents: nil)
        self.handle = try FileHandle(forWritingTo: url)
        try handle.write(contentsOf: Self.header(sampleRate: self.sampleRate, dataLength: 0))
    }

    func write(_ samples: [Float]) throws {
        var pcm = samples.map { sample -> Int16 in
            let clipped = min(1, max(-1, sample))
            return Int16(clipped * (clipped < 0 ? 32768 : 32767)).littleEndian
        }
        let bytes = pcm.withUnsafeBufferPointer { Data(buffer: $0) }
        try handle.write(contentsOf: bytes)
        dataLength &+= UInt32(bytes.count)
    }

    func finish() throws {
        try handle.seek(toOffset: 0)
        try handle.write(contentsOf: Self.header(sampleRate: sampleRate, dataLength: dataLength))
        try handle.truncate(atOffset: UInt64(44 + dataLength))
        try handle.close()
    }

    private static func header(sampleRate: UInt32, dataLength: UInt32) -> Data {
        var data = Data("RIFF".utf8)
        appendLE(36 &+ dataLength, to: &data)
        data.append(Data("WAVEfmt ".utf8))
        appendLE(UInt32(16), to: &data)
        appendLE(UInt16(1), to: &data)
        appendLE(UInt16(1), to: &data)
        appendLE(sampleRate, to: &data)
        appendLE(sampleRate * 2, to: &data)
        appendLE(UInt16(2), to: &data)
        appendLE(UInt16(16), to: &data)
        data.append(Data("data".utf8))
        appendLE(dataLength, to: &data)
        return data
    }

    private static func appendLE<T: FixedWidthInteger>(_ value: T, to data: inout Data) {
        var littleEndian = value.littleEndian
        withUnsafeBytes(of: &littleEndian) { data.append(contentsOf: $0) }
    }
}
