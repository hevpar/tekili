//
//  OnboardingCards.swift
//  SimpleX (iOS)
//
//  Created by simplex-chat on 06.04.2026.
//  Copyright © 2026 SimpleX Chat. All rights reserved.
//

import SwiftUI
import SimpleXChat

// MARK: - Card component

struct OnboardingCardView: View {
    @EnvironmentObject var theme: AppTheme
    let icon: String
    let title: LocalizedStringKey
    var subtitle: LocalizedStringKey? = nil
    let action: () -> Void

    static let lightStops: [Gradient.Stop] = [
        .init(color: Kilim.deep, location: 0),
        .init(color: Kilim.green, location: 1)
    ]

    static let darkStops: [Gradient.Stop] = [
        .init(color: Kilim.night, location: 0),
        .init(color: Kilim.softNight, location: 1)
    ]

    static let gradientAngle: Double = 80.0 * .pi / 180.0

    static func gradientPoints(aspectRatio: CGFloat, scale: CGFloat) -> (start: UnitPoint, end: UnitPoint) {
        let r = Double(aspectRatio)
        let s = Double(scale)
        let dx = cos(gradientAngle)
        let dy = -sin(gradientAngle) / r
        let dLenSq = dx * dx + dy * dy
        let projections = [
            -0.5 * dx + (-0.5) * dy,
             0.5 * dx + (-0.5) * dy,
            -0.5 * dx + 0.5 * dy,
             0.5 * dx + 0.5 * dy
        ]
        let tMin = projections.min()!
        let tMax = projections.max()!
        let startX = 0.5 + tMin * dx / dLenSq
        let startY = 0.5 + tMin * dy / dLenSq
        let endX = 0.5 + tMax * dx / dLenSq
        let endY = 0.5 + tMax * dy / dLenSq
        return (
            start: .init(x: 0.5 + (startX - 0.5) * s, y: 0.5 + (startY - 0.5) * s),
            end: .init(x: 0.5 + (endX - 0.5) * s, y: 0.5 + (endY - 0.5) * s)
        )
    }

    var body: some View {
        Button(action: action) {
            VStack(spacing: 0) {
                ZStack {
                    KilimField(background: Kilim.softNight, ink: Kilim.gold.opacity(0.13))
                    KilimEmblem().frame(width: 92, height: 92)
                    KilimDiamond(icon: icon, color: Kilim.paper)
                }
                .frame(minHeight: 100)
                .accessibilityHidden(true)
                KilimBand()
                VStack(spacing: 4) {
                    Text(title).font(.headline)
                    if let subtitle {
                        Text(subtitle).font(.footnote).foregroundColor(theme.colors.secondary)
                    }
                }
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .foregroundColor(theme.colors.onBackground)
                .padding(14)
            }
            .background(theme.colors.surface)
            .clipShape(RoundedRectangle(cornerRadius: 24))
        }
        .buttonStyle(.plain)
    }
}

// The compact invitation card uses the same primary and secondary actions as Android.
struct ConnectOnboardingView: View {
    @Binding var tourFrames: [KilimTourPoint: CGRect]
    @EnvironmentObject private var theme: AppTheme
    @State private var destination: NewChatOption?

    var body: some View {
        GeometryReader { geo in
            ScrollView {
                VStack(spacing: 0) {
                    KilimEmblem().frame(width: 88, height: 88)
                    Text("tekili_empty_title")
                        .font(.title2.bold()).accessibilityAddTraits(.isHeader)
                        .padding(.top, 18)
                    Text("tekili_empty_text").font(.body.weight(.medium)).padding(.top, 6)
                    Text("tekili_no_number").font(.subheadline)
                        .foregroundColor(theme.colors.secondary).padding(.top, 10)
                    KilimInviteButtons(invite: { destination = .invite }, accept: { destination = .connect })
                        .padding(.top, 22)
                }
                .multilineTextAlignment(.center)
                .foregroundColor(theme.colors.onBackground)
                .padding(.horizontal, 22).padding(.vertical, 26)
                .frame(maxWidth: 460)
                .background(theme.colors.primary.opacity(0.07), in: RoundedRectangle(cornerRadius: 24))
                .modifier(KilimTourMarker(point: .chats, frames: $tourFrames))
                .padding(.horizontal, 20).padding(.vertical, 12)
                .frame(maxWidth: .infinity, minHeight: geo.size.height)
            }
        }
        .sheet(item: $destination) { option in
            NavigationView {
                NewChatView(selection: option, showQRCodeScanner: option == .connect, onboarding: true, shareWhenReady: option == .invite)
                    .modifier(ThemedBackground(grouped: true))
            }
        }
    }
}

struct KilimInviteButtons: View {
    @EnvironmentObject private var theme: AppTheme
    let invite: () -> Void
    let accept: () -> Void

    var body: some View {
        VStack(spacing: 10) {
            Button(action: invite) {
                Label("tekili_start_invite", systemImage: "person.badge.plus")
                    .padding(.horizontal, 12).frame(maxWidth: .infinity, minHeight: 54)
                    .background(Kilim.deep, in: Capsule())
                    .foregroundColor(.white)
            }
            Button(action: accept) {
                Label("tekili_start_have_invitation", systemImage: "qrcode.viewfinder")
                    .padding(.horizontal, 12).frame(maxWidth: .infinity, minHeight: 54)
                    .overlay(Capsule().strokeBorder(theme.colors.primary, lineWidth: 1.5))
                    .foregroundColor(theme.colors.primary)
            }
        }
        .font(.body.weight(.semibold))
        .buttonStyle(.plain)
    }
}
