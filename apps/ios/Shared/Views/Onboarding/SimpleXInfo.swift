//
//  SimpleXInfo.swift
//  SimpleX (iOS)
//
//  Created by Evgeny on 07/05/2022.
//  Copyright © 2022 SimpleX Chat. All rights reserved.
//
// Spec: spec/client/navigation.md

import SwiftUI
import SimpleXChat

struct SimpleXInfo: View {
    @EnvironmentObject var m: ChatModel
    @EnvironmentObject var theme: AppTheme
    @State private var createProfileNavLinkActive = false
    @Environment(\.colorScheme) private var colorScheme
    var onboarding: Bool

    var body: some View {
        let dark = colorScheme == .dark
        GeometryReader { geo in
            ScrollView {
                VStack(spacing: 14) {
                    KilimWelcome()
                        .frame(maxWidth: 520)
                    if onboarding {
                        createFirstProfileButton()
                        Button {
                            UIApplication.shared.open(appSettingsURL)
                        } label: {
                            Label {
                                Text(verbatim: Locale.current.localizedString(forIdentifier: Bundle.main.preferredLocalizations.first ?? "ku") ?? "Language")
                            } icon: { Image(systemName: "globe") }
                            .frame(minHeight: 44).padding(.horizontal, 16)
                            .background(theme.colors.secondary.opacity(0.10), in: Capsule())
                        }
                        .accessibilityLabel("Language")
                        KilimTorStatus().padding(10).background(Kilim.night, in: Capsule())
                    }
                }
                .padding(.horizontal, 18).padding(.vertical, 14)
                .frame(maxWidth: .infinity, minHeight: geo.size.height)
            }
            .background {
                KilimField(background: dark ? Color(0xFF0B1A15) : Color(0xFFF4EFE3),
                           ink: dark ? .white.opacity(0.09) : Kilim.ink.opacity(0.06))
                    .ignoresSafeArea()
            }
            .sheet(isPresented: Binding(
                get: { m.migrationState != nil && !createProfileNavLinkActive },
                set: { _ in
                    m.migrationState = nil
                    MigrationToDeviceState.save(nil) }
            )) {
                NavigationView {
                    VStack(alignment: .leading) {
                        MigrateToDevice(migrationState: $m.migrationState)
                    }
                    .navigationTitle("Migrate here")
                    .modifier(ThemedBackground(grouped: true))
                }
            }
        }
        .onAppear() {
            setLastVersionDefault()
        }
        .frame(maxHeight: .infinity)
        .navigationBarHidden(true) // necessary on iOS 15
    }

    private func createFirstProfileButton() -> some View {
        ZStack {
            Button {
                createProfileNavLinkActive = true
            } label: {
                Text("Get started").font(.headline)
                    .frame(maxWidth: 520, minHeight: 54)
                    .foregroundColor(colorScheme == .dark ? Kilim.ink : .white)
                    .background(colorScheme == .dark ? Kilim.green : Kilim.deep, in: Capsule())
            }
            .buttonStyle(.plain)

            NavigationLink(isActive: $createProfileNavLinkActive) {
                CreateFirstProfile()
                    .modifier(ThemedBackground())
            } label: {
                EmptyView()
            }
            .frame(width: 1, height: 1)
            .hidden()
        }
    }
}

let textSpace = Text(verbatim: " ")

let textNewLine = Text(verbatim: "\n")

struct SimpleXInfo_Previews: PreviewProvider {
    static var previews: some View {
        SimpleXInfo(onboarding: true)
    }
}
