import Combine
import Darwin
import Foundation

/// Tor is embedded in the signed app bundle. A missing runtime or a lost
/// authenticated control connection never enables an alternative route.
public final class TekiliTor: ObservableObject {
    public static let shared = TekiliTor()
    @Published public private(set) var port = 0
    private typealias Start = @convention(c) (UnsafePointer<CChar>) -> Int32
    private typealias Port = @convention(c) () -> Int32
    private typealias Epoch = @convention(c) () -> UInt64
    private var getEpoch: Epoch?
    private var getPort: Port?
    private var approvedPort: Int32 = 0
    private var handle: UnsafeMutableRawPointer?
    private var timer: Timer?
    private var started = false
    private let lock = NSLock()

    private init() {}

    public var circuitEpoch: UInt64 {
        lock.lock()
        defer { lock.unlock() }
        guard approvedPort > 0, getPort?() == approvedPort else { return 0 }
        return getEpoch?() ?? 0
    }

    public var proxyAddress: String? {
        lock.lock()
        defer { lock.unlock() }
        guard let getPort else { return nil }
        let current = getPort()
        return current == approvedPort && (1...65535).contains(current)
            ? "127.0.0.1:\(current)" : nil
    }

    /// Call from the main thread once per process; Tor's C API does not
    /// guarantee safety when restarted within the same process.
    public func start() {
        guard !started else { return }
        started = true
        unsetenv("TEKILI_TOR_PROXY")
        guard let framework = Bundle.main.privateFrameworksURL?
            .appendingPathComponent("TorRuntime.framework/TorRuntime"),
              let loaded = dlopen(framework.path, RTLD_NOW | RTLD_LOCAL),
              let startSymbol = dlsym(loaded, "tekili_tor_start"),
              let portSymbol = dlsym(loaded, "tekili_tor_port"),
              let epochSymbol = dlsym(loaded, "tekili_tor_epoch") else {
            port = -1
            return
        }
        let start = unsafeBitCast(startSymbol, to: Start.self)
        let readPort = unsafeBitCast(portSymbol, to: Port.self)
        do {
            let directory = try FileManager.default.url(
                for: .applicationSupportDirectory, in: .userDomainMask,
                appropriateFor: nil, create: true
            ).appendingPathComponent("Tor", isDirectory: true)
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            try FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: directory.path)
            guard directory.path.withCString({ start($0) }) == 0 else {
                port = -1
                return
            }
            lock.lock()
            handle = loaded // Keep Tor loaded while its threads run.
            getPort = readPort
            getEpoch = unsafeBitCast(epochSymbol, to: Epoch.self)
            lock.unlock()
            timer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
                self?.refreshPort()
            }
        } catch {
            port = -1
        }
    }

    private func refreshPort() {
        lock.lock()
        let current = getPort?() ?? -1
        lock.unlock()
        let value = Int(current)
        guard port != value else { return }
        if value > 0 {
            // The core reads the authenticated loopback endpoint before it
            // creates any agent client, and keeps that endpoint thereafter.
            setenv("TEKILI_TOR_PROXY", "127.0.0.1:\(value)", 1)
            guard chat_tekili_tor_policy_ready() == 1 else {
                unsetenv("TEKILI_TOR_PROXY")
                port = -1
                timer?.invalidate()
                timer = nil
                return
            }
        } else {
            unsetenv("TEKILI_TOR_PROXY")
        }
        lock.lock()
        approvedPort = current > 0 ? current : 0
        lock.unlock()
        port = value
        if value < 0 {
            timer?.invalidate()
            timer = nil
        }
    }
}
