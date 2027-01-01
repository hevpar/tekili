import SwiftUI
import SimpleXChat

// Kilîm motifs follow TekiliDesign.kt on the Android main branch.
enum Kilim {
    static let green = Color(0xFF0FA369)
    static let deep = Color(0xFF0B7A50)
    static let night = Color(0xFF0A1F18)
    static let softNight = Color(0xFF123328)
    static let gold = Color(0xFFF5B301)
    static let deepGold = Color(0xFFC98F00)
    static let paper = Color(0xFFFAF7F0)
    static let ink = Color(0xFF14201B)
    static let red = Color(0xFFD9423B)

    static var gradient: LinearGradient {
        LinearGradient(colors: [Color(0xFF12A86F), Color(0xFF0A5C46), Color(0xFF07382C)],
                       startPoint: .top, endPoint: .bottom)
    }
}

struct KilimEmblem: View {
    var outer = Kilim.green
    var inner = Kilim.gold

    var body: some View {
        Canvas { context, size in
            let cell = min(size.width, size.height) / 17
            for y in 0..<17 {
                for x in 0..<17 {
                    let distance = abs(x - 8) + abs(y - 8)
                    let color: Color
                    switch distance {
                    case 7, 8: color = outer
                    case 5, 0, 1: color = inner
                    case 3: color = outer.opacity(0.55)
                    default: continue
                    }
                    let rect = CGRect(x: CGFloat(x) * cell, y: CGFloat(y) * cell,
                                      width: cell + 0.5, height: cell + 0.5)
                    context.fill(Path(rect), with: .color(color))
                }
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .accessibilityHidden(true)
    }
}

struct KilimBand: View {
    var color = Kilim.gold
    var height: CGFloat = 6

    var body: some View {
        Canvas { context, size in
            let step = size.height * 1.6
            guard step > 0 else { return }
            for i in 0...(Int(size.width / step) + 1) {
                let x = CGFloat(i) * step
                var diamond = Path()
                diamond.move(to: CGPoint(x: x, y: 0))
                diamond.addLine(to: CGPoint(x: x + step / 2, y: size.height / 2))
                diamond.addLine(to: CGPoint(x: x, y: size.height))
                diamond.addLine(to: CGPoint(x: x - step / 2, y: size.height / 2))
                diamond.closeSubpath()
                context.fill(diamond, with: .color(color.opacity(i.isMultiple(of: 2) ? 0.55 : 0.18)))
            }
        }
        .frame(height: height)
        .accessibilityHidden(true)
        .allowsHitTesting(false)
    }
}

struct KilimField: View {
    var background: Color
    var ink: Color

    var body: some View {
        ZStack {
            background
            Canvas { context, size in
                let w: CGFloat = 52
                let h = w * 1.25
                for row in 0...(Int(size.height / (h / 2)) + 2) {
                    let y = CGFloat(row) * h / 2 - h / 2
                    for column in 0...(Int(size.width / w) + 1) {
                        let x = CGFloat(column) * w + (row.isMultiple(of: 2) ? 0 : w / 2)
                        var path = Path()
                        path.move(to: CGPoint(x: x, y: y - h / 2))
                        path.addLine(to: CGPoint(x: x + w / 2, y: y))
                        path.addLine(to: CGPoint(x: x, y: y + h / 2))
                        path.addLine(to: CGPoint(x: x - w / 2, y: y))
                        path.closeSubpath()
                        context.stroke(path, with: .color(ink), lineWidth: 0.8)
                        if (row + column).isMultiple(of: 3) {
                            context.fill(Path(CGRect(x: x - 1, y: y - 1, width: 2, height: 2)), with: .color(ink))
                        }
                    }
                }
            }
        }
        .accessibilityHidden(true)
        .allowsHitTesting(false)
    }
}

struct KilimDiamond: View {
    let icon: String
    let color: Color
    let foreground: Color
    @ScaledMetric(relativeTo: .body) private var size: CGFloat = 32

    init(icon: String, color: Color = Kilim.gold, foreground: Color = Kilim.ink) {
        self.icon = icon
        self.color = color
        self.foreground = foreground
    }

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: size * 0.22)
                .fill(color)
                .frame(width: size * 0.74, height: size * 0.74)
                .rotationEffect(.degrees(45))
            Image(systemName: icon)
                .font(.body.weight(.semibold))
                .foregroundColor(foreground)
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

struct KilimCard: ViewModifier {
    @EnvironmentObject private var theme: AppTheme

    func body(content: Content) -> some View {
        content
            .padding(12)
            .background(theme.colors.surface, in: RoundedRectangle(cornerRadius: 18))
            .overlay(RoundedRectangle(cornerRadius: 18).strokeBorder(theme.colors.primary.opacity(0.16)))
    }
}

struct KilimSun: View {
    var body: some View {
        Canvas { context, size in
            let radius = min(size.width, size.height) / 2
            let center = CGPoint(x: size.width / 2, y: size.height / 2)
            let inner = radius * 0.55
            let ring = CGRect(x: center.x - inner, y: center.y - inner, width: inner * 2, height: inner * 2)
            context.stroke(Path(ellipseIn: ring), with: .color(Kilim.gold), lineWidth: 2)
            for ray in 0..<21 {
                let angle = CGFloat(ray) * 2 * .pi / 21 - .pi / 2
                var line = Path()
                line.move(to: CGPoint(x: center.x + cos(angle) * radius * 0.68, y: center.y + sin(angle) * radius * 0.68))
                line.addLine(to: CGPoint(x: center.x + cos(angle) * radius * 0.94, y: center.y + sin(angle) * radius * 0.94))
                context.stroke(line, with: .color(Kilim.gold), style: StrokeStyle(lineWidth: 2, lineCap: .round))
            }
        }
        .accessibilityHidden(true)
    }
}

struct KilimTorStatus: View {
    @ObservedObject private var tor = TekiliTor.shared

    var body: some View {
        let status: LocalizedStringKey = tor.port > 0 ? "kilim.tor.connected" :
            tor.port == 0 ? "Connecting to Tor…" : "Tor is unavailable"
        HStack(spacing: 8) {
            Image(systemName: tor.port > 0 ? "lock.fill" : tor.port == 0 ? "hourglass" : "exclamationmark.triangle.fill")
                .foregroundColor(tor.port > 0 ? Color(0xFF7CF2B8) : Kilim.gold)
                .accessibilityHidden(true)
            Text(status).font(.subheadline.weight(.medium))
        }
        .foregroundColor(.white)
        .accessibilityElement(children: .combine)
    }
}

struct KilimIntro: View {
    let waiting: Bool
    var body: some View {
        GeometryReader { geo in
            ScrollView {
                VStack(spacing: 0) {
                    KilimWelcome(fullBleed: true)
                        .frame(maxWidth: 520, minHeight: max(0, geo.size.height - 110))
                    VStack(spacing: 8) {
                        if waiting {
                            ProgressView().progressViewStyle(.linear).tint(Kilim.gold)
                                .frame(width: 160)
                        }
                        KilimTorStatus()
                        if !waiting {
                            Text("Network access is blocked. Close and reopen Têkilî to try again.")
                                .font(.footnote).foregroundColor(.white)
                        }
                    }.padding(.horizontal, 24).padding(.bottom, 32)
                }
                .frame(maxWidth: .infinity, minHeight: geo.size.height)
                .multilineTextAlignment(.center)
            }
        }
        .background(Kilim.gradient.ignoresSafeArea())
    }
}

struct KilimWelcome: View {
    var fullBleed = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var raised = false

    var body: some View {
        VStack(spacing: 20) {
            Image("tekili_logo_karte").resizable().scaledToFit()
                .frame(maxWidth: 245).accessibilityLabel("Têkilî")
                .offset(y: raised || reduceMotion ? 0 : 20)
            (Text(verbatim: "Nermalava ") + Text(verbatim: "azad").foregroundColor(Kilim.gold)
                + Text(verbatim: ", bi zimanê me."))
                .font(.title2.weight(.semibold))
            HStack(spacing: 30) {
                place("github", name: "GitHub")
                place("onion", name: "Onion")
                place("fdroid", name: "F-Droid")
            }
            LinearGradient(colors: [.clear, Kilim.gold, .clear], startPoint: .leading, endPoint: .trailing)
                .frame(width: 120, height: 2)
            Text(verbatim: "Ji aliyên ciwanên komûnalîst hatiye pêşxistin")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(Color(0xFFFFE08A))
            Image("hevpar_wortmarke_dunkel").resizable().scaledToFit()
                .frame(height: 52).accessibilityLabel("Hevpar")
        }
        .foregroundColor(.white)
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .padding(24)
        .background {
            if !fullBleed { RoundedRectangle(cornerRadius: 28).fill(Kilim.gradient) }
        }
        .onAppear {
            if reduceMotion { raised = true }
            else { withAnimation(.easeOut(duration: 0.6)) { raised = true } }
        }
    }
    private func place(_ asset: String, name: String) -> some View {
        VStack(spacing: 7) {
            Image("zeichen_" + asset).resizable().scaledToFit().frame(width: 30, height: 30)
                .accessibilityHidden(true)
            Text(verbatim: name).font(.caption.weight(.semibold))
        }
    }

}

struct KilimIllustration: View {
    let icon: String

    var body: some View {
        ZStack {
            KilimField(background: Kilim.softNight, ink: Kilim.gold.opacity(0.14))
            KilimEmblem(outer: Kilim.green, inner: Kilim.gold).frame(width: 132, height: 132)
            KilimDiamond(icon: icon, color: Kilim.paper)
        }
        .frame(height: 166)
        .clipShape(RoundedRectangle(cornerRadius: 24))
        .accessibilityHidden(true)
    }
}

struct KilimSupportView: View {
    private let addresses = [
        ("Bitcoin", "bitcoin", "bc1qrmm7uhycee0gh5q67va3my0p33yajq5hdfxdvd"),
        ("Solana", "solana", "5QsEitbVnGkufj824CbBgL7t6K9iBLLELbr1NfkRNCFx")
    ]

    var body: some View {
        List {
            Text("tekili_support_intro")
            ForEach(addresses, id: \.1) { entry in
                Section(header: Text(verbatim: entry.0)) {
                    QRCode(uri: entry.1 + ":" + entry.2, withLogo: false, tintColor: .black)
                        .aspectRatio(1, contentMode: .fit).frame(maxWidth: 240)
                        .accessibilityHidden(true)
                    Text(verbatim: entry.2).font(.footnote.monospaced()).textSelection(.enabled)
                    Button("tekili_support_copy") { UIPasteboard.general.string = entry.2 }
                }
            }
        }
        .navigationTitle("tekili_support")
    }
}

enum KilimTourPoint: String, CaseIterable {
    case chats, plus, tor, heart
    var explanation: LocalizedStringKey { LocalizedStringKey("tekili_tour_" + rawValue) }
}

struct KilimTourMarker: ViewModifier {
    let point: KilimTourPoint
    @Binding var frames: [KilimTourPoint: CGRect]

    func body(content: Content) -> some View {
        content.background(GeometryReader { proxy in
            let rect = proxy.frame(in: .global)
            Color.clear
                .onAppear { frames[point] = rect }
                .onChange(of: rect) { frames[point] = $0 }
                .onDisappear { if frames[point] == rect { frames[point] = nil } }
        })
    }
}

struct KilimTourOverlay: View {
    let frames: [KilimTourPoint: CGRect]
    let finish: () -> Void
    @State private var page = 0

    var body: some View {
        GeometryReader { geo in
            let bounds = geo.frame(in: .global)
            let points = KilimTourPoint.allCases.filter { frames[$0]?.intersects(bounds) == true }
            if !points.isEmpty {
                let index = min(page, points.count - 1)
                let point = points[index]
                if let rect = frames[point] {
                    let local = rect.offsetBy(dx: -bounds.minX, dy: -bounds.minY)
                    ZStack {
                        Canvas { context, size in
                            let box = CGRect(origin: .zero, size: size)
                            let focus = local.insetBy(dx: -4, dy: -4).intersection(box.insetBy(dx: 2, dy: 2))
                            let ring = Path(roundedRect: focus, cornerRadius: point == .chats ? 24 : 14)
                            var shade = Path(box)
                            shade.addPath(ring)
                            context.fill(shade, with: .color(.black.opacity(0.62)), style: FillStyle(eoFill: true))
                            context.stroke(ring, with: .color(Kilim.gold), lineWidth: 2)
                        }
                        .contentShape(Rectangle()).onTapGesture {}
                        VStack(spacing: 12) {
                            Text(point.explanation).font(.headline)
                                .accessibilityAddTraits(.isHeader)
                            HStack {
                                Button("tekili_tour_skip", action: finish)
                                Spacer()
                                Text(verbatim: "\(index + 1) / \(points.count)").monospacedDigit()
                                Spacer()
                                Button(index == points.count - 1 ? "tekili_tour_done" : "tekili_tour_next") {
                                    if index == points.count - 1 { finish() } else { page = index + 1 }
                                }
                            }
                            .frame(minHeight: 44)
                        }
                        .padding(16).foregroundColor(Kilim.paper)
                        .background(Kilim.softNight, in: RoundedRectangle(cornerRadius: 18))
                        .padding(.horizontal, 12).padding(.vertical, 12)
                        .frame(maxHeight: .infinity, alignment: local.midY < bounds.height / 2 ? .bottom : .top)
                    }
                    .accessibilityAddTraits(.isModal)
                }
            }
        }
    }
}

struct KilimTorToolbarButton: View {
    @ObservedObject private var tor = TekiliTor.shared
    let open: () -> Void

    var body: some View {
        Button(action: open) {
            Image(systemName: "shield.fill")
                .foregroundColor(tor.port > 0 ? Kilim.green : tor.port == 0 ? Kilim.gold : Kilim.red)
                .frame(minWidth: 36, minHeight: 44)
        }
        .accessibilityLabel("Tor")
        .accessibilityValue(Text(tor.port > 0 ? "kilim.tor.connected" : tor.port == 0 ? "Connecting to Tor…" : "Tor is unavailable"))
    }
}
