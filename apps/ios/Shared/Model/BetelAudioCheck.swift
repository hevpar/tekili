import AVFAudio
import AudioToolbox
import Combine
import Foundation
import os
import UIKit

/// A local hardware check. Audio remains in memory. This class has no chat
/// controller, destination address, or network transport.
final class BetelAudioCheck: ObservableObject {
    enum Phase { case idle, permission, recording, playing, complete, unavailable, denied }
    @Published private(set) var phase: Phase = .idle
    private let permitted: () -> Bool
    private var generation = UUID()
    private var input: AudioQueueRef?
    private var encoder: BetelAudioCodec?
    private var output: AVAudioEngine?
    private var deadline: Timer?
    private var packets = Data()
    private var ownsSession = false
    private static let log = Logger(subsystem: "chat.tekili.app", category: "BetelAudioCheck")
    private var stage = "idle"
    private var gotSamples = false
    private var gotFrame = false

    private func passed(_ step: String) {
        Self.log.info("stage=\(step, privacy: .public) result=ok")
    }

    private func checkAudioStatus(_ status: OSStatus) throws {
        guard status == noErr else { throw NSError(domain: NSOSStatusErrorDomain, code: Int(status)) }
    }

    init(permitted: @escaping () -> Bool) { self.permitted = permitted }

    // AudioQueue delivers input and every state transition on the main run loop.
    func press() {
        guard phase != .permission && phase != .recording && phase != .playing else { return }
        cancel()
        guard permitted() else { return }
        let token = generation
        phase = .permission
        let session = AVAudioSession.sharedInstance()
        switch session.recordPermission {
        case .granted:
            passed("mic-permission")
            start(token)
        case .denied:
            Self.log.error("stage=mic-permission result=denied")
            phase = .denied
        default:
            session.requestRecordPermission { [weak self] granted in
                DispatchQueue.main.async {
                    guard let self, self.generation == token, self.phase == .permission else { return }
                    // A permission sheet may interrupt a held gesture. Require
                    // a fresh press after it closes.
                    self.phase = granted ? .idle : .denied
                    if granted { self.passed("mic-permission") }
                    else { Self.log.error("stage=mic-permission result=denied") }
                }
            }
        }
    }

    private func start(_ token: UUID) {
        guard token == generation, phase == .permission, permitted() else { cancel(); return }
        do {
            gotSamples = false
            gotFrame = false
            let session = AVAudioSession.sharedInstance()
            stage = "record-session"
            try session.setCategory(.playAndRecord, mode: .default)
            try session.setActive(true)
            ownsSession = true
            passed(stage)
            var format = AudioStreamBasicDescription(mSampleRate: 16_000,
                mFormatID: kAudioFormatLinearPCM,
                mFormatFlags: kAudioFormatFlagIsSignedInteger | kAudioFormatFlagIsPacked,
                mBytesPerPacket: 2, mFramesPerPacket: 1, mBytesPerFrame: 2,
                mChannelsPerFrame: 1, mBitsPerChannel: 16, mReserved: 0)
            stage = "input-queue"
            let status = AudioQueueNewInput(&format, { context, queue, buffer, _, _, _ in
                guard let context else { return }
                Unmanaged<BetelAudioCheck>.fromOpaque(context).takeUnretainedValue().captured(queue, buffer)
            }, Unmanaged.passUnretained(self).toOpaque(), CFRunLoopGetMain(), CFRunLoopMode.commonModes.rawValue, 0, &input)
            try checkAudioStatus(status)
            guard let input else { throw BetelAudioCodec.Failure.codecUnavailable }
            passed(stage)
            stage = "input-buffers"
            for _ in 0..<3 {
                var buffer: AudioQueueBufferRef?
                try checkAudioStatus(AudioQueueAllocateBuffer(input, 640, &buffer))
                guard let buffer else { throw BetelAudioCodec.Failure.codecError }
                try checkAudioStatus(AudioQueueEnqueueBuffer(input, buffer, 0, nil))
            }
            phase = .recording
            stage = "input-start"
            try checkAudioStatus(AudioQueueStart(input, nil))
            passed(stage)
            stage = "encoder-init"
            encoder = try BetelAudioCodec(encoding: true)
            passed(stage)
            stage = "capture-encode"
            let timer = Timer(timeInterval: 2, repeats: false) { [weak self] _ in
                self?.release()
            }
            deadline = timer
            RunLoop.main.add(timer, forMode: .common)
        } catch { fail(error) }
    }

    private var pendingPCM = Data()
    private func captured(_ queue: AudioQueueRef, _ buffer: AudioQueueBufferRef) {
        guard input == queue, phase == .recording else { return }
        let token = generation
        // Dispose the queue after its callback returns.
        func stopLater(_ failure: Bool, _ error: Error? = nil) {
            DispatchQueue.main.async { [weak self] in
                guard let self, self.generation == token else { return }
                if failure { self.fail(error) } else { self.cancel() }
            }
        }
        guard permitted(), let encoder else { stopLater(false); return }
        let bytes = Int(buffer.pointee.mAudioDataByteSize)
        guard bytes <= 640, bytes % 2 == 0 else { stopLater(true); return }
        if bytes > 0 && !gotSamples { gotSamples = true; passed("pcm-input") }
        pendingPCM.append(buffer.pointee.mAudioData.assumingMemoryBound(to: UInt8.self), count: bytes)
        if pendingPCM.count >= 640 {
            guard let block = AVAudioPCMBuffer(pcmFormat: encoder.pcm, frameCapacity: 320),
                  let samples = block.int16ChannelData?[0] else { stopLater(true); return }
            block.frameLength = 320
            pendingPCM.prefix(640).withUnsafeBytes { src in
                if let p = src.baseAddress { UnsafeMutableRawPointer(samples).copyMemory(from: p, byteCount: 640) }
            }
            pendingPCM.removeFirst(640)
            do {
                let packet = try encoder.encode(block)
                if !packet.isEmpty {
                    stage = "encoded-frames"
                    _ = try BetelAudioCodec.split(packet)
                    if !gotFrame { gotFrame = true; passed(stage) }
                    packets.append(packet)
                }
                stage = "capture-encode"
            } catch { stopLater(true, error); return }
            guard packets.count <= 6000 else { stopLater(true); return }
        }
        do { try checkAudioStatus(AudioQueueEnqueueBuffer(queue, buffer, 0, nil)) }
        catch { stage = "input-requeue"; stopLater(true, error) }
    }

    func release() {
        if phase == .permission { cancel(); return }
        guard phase == .recording else { return }
        closeInput()
        guard permitted(), let encoder else { cancel(); return }
        do {
            stage = "encoder-drain"
            for _ in 0..<8 {
                let last = try encoder.encode(nil)
                if last.isEmpty { break }
                packets.append(last)
            }
            self.encoder = nil
            guard !packets.isEmpty else {
                stage = gotSamples ? "encoded-frames" : "pcm-input"
                fail()
                return
            }
            stage = "decoder-init"
            let decoder = try BetelAudioCodec(encoding: false)
            passed(stage)
            stage = "decode"
            let decoded = try decoder.decode(packets)
            packets.removeAll()
            guard permitted() else { cancel(); return }
            guard decoded.frameLength > 0 else { fail(); return }
            passed(stage)
            stage = "playback-session"
            try AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
            let engine = AVAudioEngine()
            let player = AVAudioPlayerNode()
            output = engine
            engine.attach(player)
            // The mixer's input expects the engine's float processing format.
            stage = "playback-format"
            guard let format = AVAudioFormat(standardFormatWithSampleRate: 16_000, channels: 1),
                  let pcm = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: decoded.frameLength),
                  let floats = pcm.floatChannelData?[0], let samples = decoded.int16ChannelData?[0]
            else { throw BetelAudioCodec.Failure.badFormat }
            pcm.frameLength = decoded.frameLength
            for n in 0..<Int(pcm.frameLength) { floats[n] = Float(samples[n]) / 32768 }
            engine.connect(player, to: engine.mainMixerNode, format: format)
            stage = "playback-start"
            try engine.start()
            passed(stage)
            phase = .playing
            let token = generation
            player.scheduleBuffer(pcm, completionCallbackType: .dataPlayedBack) { [weak self] _ in
                DispatchQueue.main.async {
                    guard let self, self.generation == token else { return }
                    self.passed("output-buffer-played")
                    self.cancel()
                    self.phase = .complete
                }
            }
            player.play()
            let timeout = Timer(timeInterval: 5, repeats: false) { [weak self] _ in
                guard let self, self.generation == token, self.phase == .playing else { return }
                self.stage = "output-buffer-played"
                self.fail()
            }
            deadline = timeout
            RunLoop.main.add(timeout, forMode: .common)
        } catch { fail(error) }
    }

    private func closeInput() {
        deadline?.invalidate()
        deadline = nil
        if let queue = input {
            input = nil
            AudioQueueStop(queue, true)
            AudioQueueDispose(queue, true)
        }
        pendingPCM.removeAll()
    }

    func cancel() {
        generation = UUID()
        closeInput()
        encoder = nil
        packets.removeAll()
        output?.stop()
        output = nil
        if ownsSession {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            ownsSession = false
        }
        phase = .idle
    }

    private func fail(_ error: Error? = nil) {
        if let error {
            let code = error as NSError
            Self.log.error("stage=\(self.stage, privacy: .public) domain=\(code.domain, privacy: .public) code=\(code.code)")
        } else {
            Self.log.error("stage=\(self.stage, privacy: .public)")
        }
        cancel()
        phase = .unavailable
    }
    deinit {
        closeInput()
        output?.stop()
        if ownsSession { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
    }
}
