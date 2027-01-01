import SwiftUI
import AVFAudio
import UIKit

@main
struct BetelAudioProbe: App {
    var body: some Scene { WindowGroup { ProbeView() } }
}

private struct ProbeView: View {
    @Environment(\.scenePhase) private var lifecycle
    @StateObject private var probe = BetelAudioCheck {
        UIApplication.shared.applicationState == .active && UIApplication.shared.isProtectedDataAvailable
    }

    var body: some View {
        VStack(spacing: 24) {
            Text("Bêtêl · AMR-WB").font(.title)
            Text(String(describing: probe.phase)).accessibilityIdentifier("audio-state")
            Button("Run local microphone test") { probe.press() }
                .disabled(probe.phase == .recording || probe.phase == .playing)
                .accessibilityIdentifier("run-local-microphone")
        }
        .padding()
        .onChange(of: lifecycle) { if $0 != .active { probe.cancel() } }
        .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.interruptionNotification)) { _ in probe.cancel() }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.protectedDataWillBecomeUnavailableNotification)) { _ in probe.cancel() }
    }
}
