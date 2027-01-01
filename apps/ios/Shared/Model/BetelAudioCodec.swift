import AVFAudio
import AudioToolbox
import Foundation
#if os(iOS) && !targetEnvironment(simulator)
import TekiliAMRWB
#endif

/// One direction of a Bêtêl talk burst. The wire format is the AMR-WB
/// storage frames emitted by Android MediaCodec, without a file header.
final class BetelAudioCodec {
    enum Failure: Error { case codecUnavailable, badFormat, malformedFrame, codecError }

    static let framesPerPacket = 320
    private static let frameBytes = [18, 24, 33, 37, 41, 47, 51, 59, 61, 6]
    let pcm: AVAudioFormat
#if os(iOS) && !targetEnvironment(simulator)
    private let state: UnsafeMutableRawPointer
#else
    private let amr: AVAudioFormat
    private let converter: AVAudioConverter
#endif
    private let encoding: Bool

    init(encoding: Bool) throws {
#if os(iOS) && !targetEnvironment(simulator)
        guard let pcm = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 16_000,
                                      channels: 1, interleaved: true),
              let state = encoding ? E_IF_init() : D_IF_init() else { throw Failure.codecUnavailable }
        self.pcm = pcm
        self.state = state
        self.encoding = encoding
#else
        guard let pcm = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 16_000,
                                      channels: 1, interleaved: true),
              let amr = AVAudioFormat(settings: [AVFormatIDKey: kAudioFormatAMR_WB,
                                                  AVSampleRateKey: 16_000,
                                                  AVNumberOfChannelsKey: 1,
                                                  AVEncoderBitRateKey: 15_850]),
              let converter = AVAudioConverter(from: encoding ? pcm : amr, to: encoding ? amr : pcm)
        else { throw Failure.codecUnavailable }
        self.pcm = pcm
        self.amr = amr
        self.converter = converter
        self.encoding = encoding
        if encoding { converter.bitRate = 15_850 }
#endif
    }

#if os(iOS) && !targetEnvironment(simulator)
    deinit {
        if encoding { E_IF_exit(state) } else { D_IF_exit(state) }
    }
#endif

    static func split(_ wire: Data) throws -> [Data] {
        guard !wire.isEmpty, wire.count <= 6000 else { throw Failure.malformedFrame }
        var result: [Data] = []
        var start = wire.startIndex
        while start < wire.endIndex {
            let header = wire[start]
            let type = Int(header >> 3 & 15)
            guard header & 0x83 == 0, type < frameBytes.count || type == 14 || type == 15
            else { throw Failure.malformedFrame }
            let size = type < frameBytes.count ? frameBytes[type] : 1
            // The Android receiver caps a message at eight seconds, including
            // AMR no-data frames that occupy only one byte each.
            guard wire.endIndex - start >= size, result.count < 400 else { throw Failure.malformedFrame }
            result.append(wire.subdata(in: start ..< start + size))
            start += size
        }
        return result
    }

    /// Supply exactly one 20 ms PCM block, then return any complete packets.
    /// At the end of a burst pass nil until the encoder finishes draining.
    func encode(_ block: AVAudioPCMBuffer?) throws -> Data {
        guard encoding, block.map({ $0.format == pcm && $0.frameLength == 320 }) ?? true else {
            throw Failure.badFormat
        }
#if os(iOS) && !targetEnvironment(simulator)
        guard let block else { return Data() } // The fixed-frame encoder has no delayed output.
        guard let input = block.int16ChannelData?[0] else { throw Failure.badFormat }
        var packet = [UInt8](repeating: 0, count: 64)
        let size = packet.withUnsafeMutableBufferPointer {
            E_IF_encode(state, 4, input, $0.baseAddress, 0)
        }
        guard size == 41, packet[0] == 0x24 else { throw Failure.codecError }
        return Data(packet.prefix(Int(size)))
#else
        let capacity = converter.maximumOutputPacketSize
        guard (1...4096).contains(capacity) else { throw Failure.codecUnavailable }
        let output = AVAudioCompressedBuffer(format: amr, packetCapacity: 8, maximumPacketSize: capacity)
        var supplied = false
        var error: NSError?
        let status = converter.convert(to: output, error: &error) { _, flag in
            guard let block else { flag.pointee = .endOfStream; return nil }
            guard !supplied else { flag.pointee = .noDataNow; return nil }
            supplied = true
            flag.pointee = .haveData
            return block
        }
        if let error { throw error }
        guard status != .error else { throw Failure.codecError }
        let wire = Data(bytes: output.data, count: Int(output.byteLength))
        if !wire.isEmpty {
            let packets = try Self.split(wire)
            guard packets.count == Int(output.packetCount),
                  packets.allSatisfy({ [4, 9, 14, 15].contains(Int($0[$0.startIndex] >> 3 & 15)) })
            else { throw Failure.badFormat }
        }
        return wire
#endif
    }

    func decode(_ wire: Data) throws -> AVAudioPCMBuffer {
        guard !encoding else { throw Failure.badFormat }
        let packets = try Self.split(wire)
        let capacity = AVAudioFrameCount(packets.count * Self.framesPerPacket)
        guard let pcmOut = AVAudioPCMBuffer(pcmFormat: pcm, frameCapacity: capacity) else {
            throw Failure.badFormat
        }
#if os(iOS) && !targetEnvironment(simulator)
        guard let samples = pcmOut.int16ChannelData?[0] else { throw Failure.badFormat }
        for (index, packet) in packets.enumerated() {
            var input = [UInt8](repeating: 0, count: 64)
            input.replaceSubrange(0..<packet.count, with: packet)
            input.withUnsafeBufferPointer {
                D_IF_decode(state, $0.baseAddress, samples + index * Self.framesPerPacket,
                            (input[0] & 4) == 0 ? 1 : 0)
            }
        }
        pcmOut.frameLength = capacity
#else
        var cursor = 0
        var error: NSError?
        var inputs: [AVAudioCompressedBuffer] = []
        let status = converter.convert(to: pcmOut, error: &error) { _, flag in
            guard cursor < packets.count else { flag.pointee = .noDataNow; return nil }
            let packet = packets[cursor]
            cursor += 1
            let input = AVAudioCompressedBuffer(format: self.amr, packetCapacity: 1, maximumPacketSize: packet.count)
            packet.copyBytes(to: input.data.assumingMemoryBound(to: UInt8.self), count: packet.count)
            input.packetCount = 1
            input.byteLength = UInt32(packet.count)
            input.packetDescriptions?.pointee = AudioStreamPacketDescription(
                mStartOffset: 0, mVariableFramesInPacket: 320, mDataByteSize: UInt32(packet.count))
            inputs.append(input)
            flag.pointee = .haveData
            return input
        }
        if let error { throw error }
        guard status != .error, cursor == packets.count else { throw Failure.codecError }
#endif
        return pcmOut
    }
}
