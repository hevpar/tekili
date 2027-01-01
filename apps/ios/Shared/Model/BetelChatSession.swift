import Foundation
import Security
import UIKit
import AVFAudio
import SimpleXChat

/// One serialized owner of the ephemeral session. No transport is installed
/// until a foreground radio view supplies its microphone/playback callbacks.
@MainActor
final class BetelChatSession {
    static let shared = BetelChatSession()
    struct Event {
        let contact: Contact
        let kind: Int32
        let flags: UInt8
        let frames: Data
    }
    private var db: UnsafeMutableRawPointer?
    private var profile: Int64?
    private var tick: Timer?
    private var owner: Contact?
    private var sink: ((Event?) -> Void)?
    private var observers: [NSObjectProtocol] = []

    func attach(_ sink: @escaping (Event?) -> Void) {
        detach()
        self.sink = sink
        let names = [UIApplication.willResignActiveNotification,
                     UIApplication.protectedDataWillBecomeUnavailableNotification,
                     AVAudioSession.interruptionNotification, AVAudioSession.routeChangeNotification]
        for name in names {
            observers.append(NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.stop() }
            })
        }
        tick = Timer.scheduledTimer(withTimeInterval: 0.2, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.check() }
        }
    }

    func detach() {
        tick?.invalidate()
        tick = nil
        observers.forEach { NotificationCenter.default.removeObserver($0) }
        observers.removeAll()
        stop()
        sink = nil
        if let db { betel_live_close(db) }
        db = nil
        profile = nil
    }

    func stop() {
        if let db { betel_live_stop(db) }
        owner = nil
        sink?(nil)
    }

    private func epoch(_ id: Int64) -> UInt64 {
        guard UIApplication.shared.applicationState == .active, UIApplication.shared.isProtectedDataAvailable,
              ChatModel.shared.currentUser?.userId == id,
              ChatModel.shared.contentViewAccessAuthenticated ||
                (!appLocalAuthEnabledGroupDefault.get() && !UserDefaults.standard.bool(forKey: DEFAULT_PERFORM_LA))
        else { return 0 }
        return TekiliTor.shared.circuitEpoch
    }

    private func check() {
        if let db, let profile, owner != nil, betel_live_phase(db, profile, epoch(profile)) == 0 { stop() }
    }

    private func open(_ id: Int64) -> UnsafeMutableRawPointer? {
        if profile == id, let db { return db }
        if let db { stop(); betel_live_close(db) }
        db = nil
        profile = nil
        do {
            let fm = FileManager.default
            var dir = try fm.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                 appropriateFor: nil, create: true).appendingPathComponent("Betel", isDirectory: true)
            try fm.createDirectory(at: dir, withIntermediateDirectories: true,
                attributes: [.protectionKey: FileProtectionType.complete])
            var opts = URLResourceValues()
            opts.isExcludedFromBackup = true
            try dir.setResourceValues(opts)
            let path = dir.appendingPathComponent("sessions.sqlite").path
            guard var key = Self.journalKey(create: !fm.fileExists(atPath: path)) else { return nil }
            defer { key.resetBytes(in: 0..<key.count) }
            db = key.withUnsafeBytes { betel_live_open(path, $0.bindMemory(to: UInt8.self).baseAddress, $0.count) }
            if db != nil { profile = id }
            return db
        } catch { return nil }
    }

    private static func journalKey(create: Bool) -> Data? {
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "chat.tekili.app.betel", kSecAttrAccount as String: "replay-v2"]
        var result: CFTypeRef?
        let code = SecItemCopyMatching(query.merging([kSecReturnData as String: true]) { _, b in b } as CFDictionary, &result)
        if code == errSecSuccess { return (result as? Data).flatMap { $0.count == 32 ? $0 : nil } }
        guard code == errSecItemNotFound, create else { return nil }
        var bytes = Data(count: 32)
        guard bytes.withUnsafeMutableBytes({ SecRandomCopyBytes(kSecRandomDefault, 32, $0.baseAddress!) }) == errSecSuccess,
              SecItemAdd(query.merging([kSecValueData as String: bytes,
                                        kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]) { _, b in b } as CFDictionary, nil) == errSecSuccess
        else { return nil }
        return bytes
    }

    func receive(_ item: AChatItem, user: UserRef) {
        guard sink != nil, let bytes = item.betelRecord, case let .direct(contact) = item.chatInfo else { return }
        let id = user.userId, generation = epoch(id)
        let ts = item.chatItem.meta.itemTs.timeIntervalSince1970
        guard generation != 0, ts >= 1, ts <= Double(UInt32.max), let db = open(id) else { return }
        let kind = bytes.withUnsafeBytes {
            betel_live_receive(db, id, contact.contactId, generation, UInt64(ts), $0.bindMemory(to: UInt8.self).baseAddress, $0.count)
        }
        guard kind != 0 else { return }
        guard epoch(id) == generation else { stop(); return }
        owner = kind >= 6 ? nil : contact
        sink?(Event(contact: contact, kind: kind, flags: bytes[5], frames: kind == 4 ? Data(bytes.dropFirst(52)) : Data()))
    }
}
