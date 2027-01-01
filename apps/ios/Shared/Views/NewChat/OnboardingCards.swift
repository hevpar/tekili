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

// MARK: - Onboarding pager

private let backButtonHeight: CGFloat = 44

struct ConnectOnboardingView: View {
    @EnvironmentObject var m: ChatModel
    @EnvironmentObject var theme: AppTheme
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    @State private var currentPage = 0
    @State private var showConnectViaLink = false
    @State private var showInviteSomeone = false
    @State private var showCreateAddress = false

    var body: some View {
        TabView(selection: $currentPage) {
            talkToSomeonePage.tag(0)
            connectWithSomeonePage.tag(1)
        }
        .tabViewStyle(.page(indexDisplayMode: .never))
        .sheet(isPresented: $showConnectViaLink) {
            NavigationView {
                NewChatView(selection: .connect, showQRCodeScanner: true, onboarding: true)
                    .modifier(ThemedBackground(grouped: true))
            }
            .environment(\EnvironmentValues.refresh as! WritableKeyPath<EnvironmentValues, RefreshAction?>, nil)
        }
        .sheet(isPresented: $showInviteSomeone) {
            NavigationView {
                NewChatView(selection: .invite, onboarding: true)
                    .modifier(ThemedBackground(grouped: true))
            }
            .environment(\EnvironmentValues.refresh as! WritableKeyPath<EnvironmentValues, RefreshAction?>, nil)
        }
        .sheet(isPresented: $showCreateAddress) {
            NavigationView {
                UserAddressView(autoCreate: true, onboarding: true)
                    .modifier(ThemedBackground(grouped: true))
            }
            .environment(\EnvironmentValues.refresh as! WritableKeyPath<EnvironmentValues, RefreshAction?>, nil)
        }
    }

    @ViewBuilder
    private func cardPair<C1: View, C2: View>(
        _ geo: GeometryProxy,
        @ViewBuilder card1: () -> C1,
        @ViewBuilder card2: () -> C2
    ) -> some View {
        let padding: CGFloat = 20
        let spacing: CGFloat = 20
        let isLandscape = verticalSizeClass == .compact
        let cardWidth = isLandscape
            ? (geo.size.width - padding * 2 - spacing) / 2
            : geo.size.width - padding * 2
        let maxCardHeight = max(0, cardWidth * 0.75)

        if isLandscape {
            HStack(spacing: spacing) {
                card1().frame(minHeight: min(maxCardHeight, 180))
                card2().frame(minHeight: min(maxCardHeight, 180))
            }
            .padding(.horizontal, padding)
        } else {
            VStack(spacing: spacing) {
                card1().frame(minHeight: min(maxCardHeight, 180))
                card2().frame(minHeight: min(maxCardHeight, 180))
            }
            .padding(.horizontal, padding)
        }
    }

    // MARK: Screen 1

    @ViewBuilder
    private func pageHeader(_ title: LocalizedStringKey, showBack: Bool) -> some View {
        let isLandscape = verticalSizeClass == .compact
        let titleView = Text(title)
            .font(.largeTitle)
            .bold()
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity, alignment: .center)
        if isLandscape {
            ZStack(alignment: .leading) {
                if showBack { backButton }
                titleView
            }
            .padding(.horizontal, 16)
        } else {
            VStack(spacing: 0) {
                if showBack {
                    backButton.frame(maxWidth: .infinity, alignment: .leading)
                } else {
                    Color.clear.frame(height: backButtonHeight)
                }
                titleView
            }
            .padding(.horizontal, 16)
        }
    }

    private var backButton: some View {
        Button {
            withAnimation { currentPage = 0 }
        } label: {
            HStack(spacing: 4) {
                Image(systemName: "chevron.left")
                Text("Back")
            }
        }
        .frame(height: backButtonHeight)
    }

    // MARK: Screen 1

    private var talkToSomeonePage: some View {
        GeometryReader { geo in
            ScrollView {
                VStack(spacing: 0) {
                    pageHeader("kilim.welcome", showBack: false)

                    Spacer(minLength: 16)

                    cardPair(geo) {
                        OnboardingCardView(
                            icon: "link.badge.plus",
                            title: "kilim.invite",
                            action: { withAnimation { currentPage = 1 } }
                        )
                    } card2: {
                        OnboardingCardView(
                            icon: "qrcode.viewfinder",
                            title: "kilim.accept",
                            action: { showConnectViaLink = true }
                        )
                    }

                    Spacer(minLength: 16)
                }
                .frame(maxWidth: .infinity, minHeight: geo.size.height)
            }
        }
    }

    // MARK: Screen 2

    private var connectWithSomeonePage: some View {
        GeometryReader { geo in
            ScrollView {
                VStack(spacing: 0) {
                    pageHeader("Create your link", showBack: true)

                    Spacer(minLength: 16)

                    cardPair(geo) {
                        OnboardingCardView(
                            icon: "link.badge.plus",
                            title: "Invite someone privately",
                            subtitle: "A link for one person to connect",
                            action: { showInviteSomeone = true }
                        )
                    } card2: {
                        OnboardingCardView(
                            icon: "qrcode",
                            title: m.userAddress != nil ? "Your public address" : "Create your public address",
                            subtitle: "For anyone to reach you",
                            action: { showCreateAddress = true }
                        )
                    }

                    Spacer(minLength: 16)
                }
                .frame(maxWidth: .infinity, minHeight: geo.size.height)
            }
        }
    }
}
