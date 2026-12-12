import SwiftUI

enum AmarTheme {
    static let brandOrange = Color(red: 0.918, green: 0.345, blue: 0.047)       // #EA580C
    static let brandOrangeLight = Color(red: 0.984, green: 0.573, blue: 0.235)  // #FB923C
    static let brandOrangeSoft = Color(red: 1.0, green: 0.929, blue: 0.835)     // #FFEDD5
    static let emeraldAccent = Color(red: 0.063, green: 0.725, blue: 0.506)     // #10B981
    static let emeraldDeep = Color(red: 0.020, green: 0.588, blue: 0.412)       // #059669
    static let academicTeal = Color(red: 0.059, green: 0.463, blue: 0.431)      // #0F766E
    static let academicTealLight = Color(red: 0.176, green: 0.831, blue: 0.749) // #2DD4BF
    static let warmIvory = Color(red: 0.980, green: 0.976, blue: 0.969)         // #FAF9F7
    static let warmObsidian = Color(red: 0.059, green: 0.067, blue: 0.086)      // #0F1116
    static let obsidianCard = Color(red: 0.094, green: 0.106, blue: 0.133)      // #181B22
    static let roseError = Color(red: 0.882, green: 0.114, blue: 0.282)         // #E11D48

    static func primary(for scheme: ColorScheme) -> Color {
        scheme == .dark ? emeraldAccent : emeraldDeep
    }

    static func secondary(for scheme: ColorScheme) -> Color {
        scheme == .dark ? brandOrangeLight : brandOrange
    }

    static func background(for scheme: ColorScheme) -> Color {
        scheme == .dark ? warmObsidian : warmIvory
    }

    static func surface(for scheme: ColorScheme) -> Color {
        scheme == .dark ? obsidianCard : Color.white
    }

    static func surfaceVariant(for scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(red: 0.125, green: 0.141, blue: 0.180) : Color(red: 0.953, green: 0.957, blue: 0.965)
    }

    static func border(for scheme: ColorScheme) -> Color {
        scheme == .dark ? Color.white.opacity(0.09) : Color.black.opacity(0.08)
    }
}

struct AmarStudyLogoBadge: View {
    var size: CGFloat = 44
    var cornerRadius: CGFloat = 12
    var padding: CGFloat = 5

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .fill(Color.white)
                .shadow(color: AmarTheme.brandOrange.opacity(0.18), radius: 6, x: 0, y: 2)
            Image("AmarStudyLogo")
                .resizable()
                .scaledToFit()
                .padding(padding)
        }
        .frame(width: size, height: size)
        .aspectRatio(1, contentMode: .fit)
        .accessibilityLabel("AmarStudy logo")
    }
}

struct AmarStudyBannerCard: View {
    var cornerRadius: CGFloat = 20

    var body: some View {
        Image("AmarStudyBanner")
            .resizable()
            .scaledToFit()
            .aspectRatio(16.0 / 9.0, contentMode: .fit)
            .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .stroke(Color.white.opacity(0.16), lineWidth: 1)
            )
            .shadow(color: Color.black.opacity(0.12), radius: 10, x: 0, y: 4)
            .accessibilityLabel("AmarStudy banner")
    }
}

struct ProviderLogoView: View {
    let provider: ProviderCategory
    var size: CGFloat = 48

    private var bundledAssetName: String? {
        let slug = provider.slug.lowercased()
        if slug.contains("acs") { return "ProviderACS" }
        if slug.contains("udvash") { return "ProviderUdvash" }
        if slug.contains("fahad") { return "ProviderFahad" }
        return nil
    }

    var body: some View {
        Group {
            if let urlStr = provider.logoUrl, let url = URL(string: urlStr), urlStr.hasPrefix("https://") {
                AsyncImage(url: url) { phase in
                    switch phase {
                    case .success(let image):
                        image.resizable().scaledToFill()
                    default:
                        fallbackLogo
                    }
                }
            } else {
                fallbackLogo
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    @ViewBuilder
    private var fallbackLogo: some View {
        if let asset = bundledAssetName {
            Image(asset)
                .resizable()
                .scaledToFill()
        } else {
            ZStack {
                LinearGradient(
                    colors: [AmarTheme.brandOrange, AmarTheme.academicTeal],
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )
                Text(String(provider.name.prefix(2)).uppercased())
                    .font(.system(size: size * 0.36, weight: .bold, design: .rounded))
                    .foregroundColor(.white)
            }
        }
    }
}

struct UserAvatarView: View {
    let name: String?
    var size: CGFloat = 42

    private var initials: String {
        let trimmed = (name ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "AS" }
        let parts = trimmed.split(separator: " ")
        if parts.count >= 2 {
            return "\(parts[0].prefix(1))\(parts[1].prefix(1))".uppercased()
        }
        return String(trimmed.prefix(2)).uppercased()
    }

    var body: some View {
        ZStack {
            Circle()
                .fill(
                    LinearGradient(
                        colors: [AmarTheme.brandOrange, AmarTheme.brandOrangeLight],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                )
            Text(initials)
                .font(.system(size: size * 0.38, weight: .bold, design: .rounded))
                .foregroundColor(.white)
        }
        .frame(width: size, height: size)
    }
}

struct ShimmerPlaceholder: View {
    var height: CGFloat = 68
    var cornerRadius: CGFloat = 14
    @State private var pulse = false

    var body: some View {
        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
            .fill(Color.gray.opacity(pulse ? 0.24 : 0.12))
            .frame(height: height)
            .onAppear {
                withAnimation(.easeInOut(duration: 0.95).repeatForever(autoreverses: true)) {
                    pulse = true
                }
            }
    }
}
