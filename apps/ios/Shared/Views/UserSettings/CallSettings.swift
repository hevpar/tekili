//
//  CallSettings.swift
//  SimpleX (iOS)
//
//  Created by Evgeny on 27/05/2022.
//  Copyright © 2022 SimpleX Chat. All rights reserved.
//

import SwiftUI
import SimpleXChat
import AVFAudio

struct CallSettings: View {
    @Environment(\.scenePhase) private var scenePhase
    @ObservedObject private var tor = TekiliTor.shared
    @EnvironmentObject private var chatModel: ChatModel
    @StateObject private var check = BetelAudioCheck {
        UIApplication.shared.applicationState == .active &&
            UIApplication.shared.isProtectedDataAvailable && TekiliTor.shared.proxyAddress != nil &&
            (ChatModel.shared.contentViewAccessAuthenticated ||
                (!appLocalAuthEnabledGroupDefault.get() && !UserDefaults.standard.bool(forKey: DEFAULT_PERFORM_LA)))
    }

    var body: some View {
        List {
            Section("Calls") {
                Text("WebRTC voice and video calls are unavailable because their connections cannot be routed through Têkilî's embedded Tor transport.")
                Text("Bêtêl push-to-talk is not yet available on iOS.")
                    .foregroundColor(.secondary)
            }
            Section {
                Text("betel.check.hint")
                Text("betel.check.hold")
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .contentShape(Rectangle())
                    .foregroundColor(tor.port > 0 ? .accentColor : .secondary)
                    .gesture(DragGesture(minimumDistance: 0)
                        .onChanged { _ in
                            if !held { held = true; check.press() }
                        }
                        .onEnded { _ in held = false; check.release() })
                    .accessibilityAddTraits(.isButton)
                    .accessibilityAction { check.press() }
                    .disabled(tor.port <= 0)
                if let status = statusKey {
                    Text(status).accessibilityIdentifier("betel-local-audio-status")
                }
            } header: { Text("betel.check.title") }
        }
        .onChange(of: scenePhase) { if $0 != .active { stop() } }
        .onChange(of: tor.port) { if $0 <= 0 { stop() } }
        .onChange(of: chatModel.contentViewAccessAuthenticated) { if !$0 { stop() } }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.protectedDataWillBecomeUnavailableNotification)) { _ in stop() }
        .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.interruptionNotification)) { _ in stop() }
        .onDisappear { stop() }
    }

    @State private var held = false
    private func stop() { held = false; check.cancel() }

    private var statusKey: LocalizedStringKey? {
        guard tor.port > 0 else { return "betel.check.tor" }
        switch check.phase {
        case .idle, .permission: return nil
        case .recording: return "betel.check.recording"
        case .playing: return "betel.check.playing"
        case .complete: return "betel.check.complete"
        case .denied: return "betel.check.denied"
        case .unavailable: return "betel.check.unavailable"
        }
    }
}

func textListItem(_ n: String, _ text: LocalizedStringKey) -> some View {
    ZStack(alignment: .topLeading) {
        Text(n)
        Text(text).frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 20)
    }
}

struct CallSettings_Previews: PreviewProvider {
    static var previews: some View {
        CallSettings().environmentObject(ChatModel.shared)
    }
}
