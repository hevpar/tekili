import AVFAudio
import XCTest

final class BetelAudioTests: XCTestCase {
    func testAndroidFramesDecode() throws {
        let bundle = Bundle(for: BetelAudioTests.self)
        let url = try XCTUnwrap(bundle.url(forResource: "pixel9a-440hz", withExtension: "amrwb"))
        let wire = try Data(contentsOf: url)
        XCTAssertEqual(try BetelAudioCodec.split(wire).count, 50)
        let decoder = try BetelAudioCodec(encoding: false)
        try assertTone(decoder.decode(wire))
    }

    func testEncoderProducesAndroidFrameFormat() throws {
        let codec = try BetelAudioCodec(encoding: true)
        var wire = Data()
        for frame in 0..<50 {
            let block = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: codec.pcm, frameCapacity: 320))
            block.frameLength = 320
            let samples = try XCTUnwrap(block.int16ChannelData?[0])
            for i in 0..<320 {
                let phase = Double(frame * 320 + i) * (2 * Double.pi * 440 / 16_000)
                samples[i] = Int16(12_000 * sin(phase))
            }
            wire.append(try codec.encode(block))
        }
        for _ in 0..<16 {
            let end = try codec.encode(nil)
            if end.isEmpty { break }
            wire.append(end)
        }
        let count = try BetelAudioCodec.split(wire).count
        XCTAssertTrue((50...52).contains(count))
        try assertTone(BetelAudioCodec(encoding: false).decode(wire))
        let attachment = XCTAttachment(data: wire, uniformTypeIdentifier: "public.data")
        attachment.name = "iphone-440hz.amrwb"
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    func testMalformedFramesAreRejected() {
        for input in [Data(), Data([0x81]), Data([0x50]), Data([0x24]),
                      Data(repeating: 0x7c, count: 6001)] {
            XCTAssertThrowsError(try BetelAudioCodec.split(input))
        }
    }

    private func assertTone(_ buffer: AVAudioPCMBuffer) throws {
        XCTAssertEqual(buffer.format.sampleRate, 16_000)
        XCTAssertEqual(buffer.format.channelCount, 1)
        let end = Int(buffer.frameLength)
        // Ignore the filter startup and encoder look-ahead.
        let start = 1_600
        XCTAssertGreaterThanOrEqual(end, 15_680)
        guard end > start else { return }
        let samples = try XCTUnwrap(buffer.int16ChannelData?[0])
        let crossings = (start..<end).filter { samples[$0 - 1] <= 0 && samples[$0] > 0 }.count
        XCTAssertEqual(Double(crossings) * 16_000 / Double(end - start), 440, accuracy: 10)
    }
}
