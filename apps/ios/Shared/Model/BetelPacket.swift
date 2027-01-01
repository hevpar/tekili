import Foundation

/// Bêtêl v1 application data inside a SimpleX call-extra event. The call
/// identity comes from the authenticated event envelope, never from this text.
enum BetelPacket: Equatable {
    case warmup
    case acknowledgement(Int32)
    case speech(sequence: Int32, start: Bool, end: Bool, audio: Data)

    static let marker = "tekili-funk:1"
    private static let warmupBody = Data(repeating: 0, count: 1300).base64EncodedString()

    init?(_ wire: String) {
        guard wire.utf8.count <= 12_000 else { return nil }
        let fields = wire.split(separator: "|", maxSplits: 3, omittingEmptySubsequences: false)
        guard fields.count == 4, fields[0] == "tf1",
              let number = Int32(fields[2]), number >= 0, String(number) == fields[2] else { return nil }
        if fields[1] == "a" {
            if number == 0, fields[3] == Self.warmupBody {
                self = .warmup
            } else if number > 0, fields[3].isEmpty {
                self = .acknowledgement(number)
            } else {
                return nil
            }
            return
        }
        let flags = fields[1]
        guard number > 0, ["", "s", "e", "se"].contains(String(flags)),
              fields[3].utf8.count <= 8000, let audio = Data(base64Encoded: String(fields[3])),
              audio.base64EncodedString() == fields[3], audio.count <= 6000 else { return nil }
        if audio.isEmpty {
            guard !flags.isEmpty else { return nil }
        } else {
            guard (try? BetelAudioCodec.split(audio)) != nil else { return nil }
        }
        self = .speech(sequence: number, start: flags.contains("s"), end: flags.contains("e"), audio: audio)
    }

    var wire: String {
        switch self {
        case .warmup: return "tf1|a|0|" + Self.warmupBody
        case let .acknowledgement(n): return "tf1|a|\(n)|"
        case let .speech(n, start, end, audio):
            let flags = (start ? "s" : "") + (end ? "e" : "")
            return "tf1|\(flags)|\(n)|" + audio.base64EncodedString()
        }
    }
}

/// This object only accounts for packets *after* protocol identification.
/// It has no authority to open a call, send a command, or enable a microphone.
struct BetelFlow {
    struct Peer: Equatable {
        let profile: Int64
        let contact: Int64
        let callID: Data
    }

    private let peer: Peer
    private var active = true
    private var received: Int32 = 0
    private var sent: Int32 = 0
    private var acknowledged: Int32 = 0
    private var sendingBurst = false
    private var receivingBurst = false

    init?(peer: Peer, sessionDescription: String, ice: String) {
        guard !peer.callID.isEmpty, sessionDescription == BetelPacket.marker, ice.isEmpty else { return nil }
        self.peer = peer
    }

    mutating func stop() { active = false }

    private mutating func permits(_ envelope: Peer, circuitReady: Bool) -> Bool {
        if !circuitReady { stop() }
        return active && peer == envelope
    }

    mutating func receive(_ wire: String, from envelope: Peer, circuitReady: Bool) -> BetelPacket? {
        guard permits(envelope, circuitReady: circuitReady), let packet = BetelPacket(wire) else { return nil }
        switch packet {
        case .warmup: break
        case let .acknowledgement(n):
            guard n > acknowledged && n <= sent else { return nil }
            acknowledged = n
        case let .speech(n, start, end, _):
            guard received < .max, n == received + 1, start != receivingBurst else { return nil }
            receivingBurst = !end
            received = n
        }
        return packet
    }

    mutating func next(audio: Data, start: Bool, end: Bool, to envelope: Peer, circuitReady: Bool) -> BetelPacket? {
        guard permits(envelope, circuitReady: circuitReady), sent < .max, sent - acknowledged < 2,
              start != sendingBurst, audio.count <= 6000 else { return nil }
        let packet = BetelPacket.speech(sequence: sent + 1, start: start, end: end, audio: audio)
        guard BetelPacket(packet.wire) == packet else { return nil }
        sent += 1
        sendingBurst = !end
        return packet
    }
}
