import AuthenticationServices
import SwiftUI
import UIKit

struct SplashView: View {
    @EnvironmentObject private var appState: AppState
    @State private var logoScale: CGFloat = 0.84
    @State private var logoOpacity: Double = 0.0

    var body: some View {
        ZStack {
            LinearGradient(
                colors: [
                    Color(red: 0.11, green: 0.08, blue: 0.06),
                    Color(red: 0.25, green: 0.12, blue: 0.05),
                    AmarTheme.brandOrange
                ],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            .ignoresSafeArea()

            VStack(spacing: 18) {
                AmarStudyLogoBadge(size: 98, cornerRadius: 26, padding: 12)
                    .scaleEffect(logoScale)
                    .opacity(logoOpacity)

                VStack(spacing: 6) {
                    Text(appState.strings.appName)
                        .font(.system(size: 32, weight: .bold, design: .rounded))
                        .foregroundColor(.white)
                    Text(appState.strings.appTagline)
                        .font(.subheadline)
                        .foregroundColor(.white.opacity(0.84))
                }
                .opacity(logoOpacity)

                ProgressView()
                    .tint(.white)
                    .padding(.top, 16)
            }
            .padding(24)
        }
        .onAppear {
            withAnimation(.spring(response: 0.6, dampingFraction: 0.78)) {
                logoScale = 1.0
                logoOpacity = 1.0
            }
        }
        .task {
            await appState.bootstrap()
        }
    }
}

struct LoginView: View {
    let sessionExpired: Bool

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @State private var isLoading = false
    @State private var errorMessage: String?
    @State private var showTokenSheet = false
    @State private var tokenInput = ""
    @StateObject private var authContext = WebAuthPresentationAnchor()

    private var googleClientId: String {
        (Bundle.main.object(forInfoDictionaryKey: "AMAR_GOOGLE_IOS_CLIENT_ID") as? String ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 22) {
                HStack(spacing: 12) {
                    AmarStudyLogoBadge(size: 50, cornerRadius: 14, padding: 6)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(appState.strings.appName)
                            .font(.title2.bold())
                        Text(appState.strings.appTagline)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                }
                .padding(.top, 12)

                AmarStudyBannerCard(cornerRadius: 20)

                if sessionExpired {
                    HStack(spacing: 10) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .foregroundColor(AmarTheme.brandOrange)
                        Text(appState.strings.sessionExpiredMessage)
                            .font(.footnote.weight(.medium))
                        Spacer()
                    }
                    .padding(12)
                    .background(AmarTheme.brandOrange.opacity(0.12))
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                VStack(alignment: .leading, spacing: 8) {
                    Text(appState.strings.signInTitle)
                        .font(.title3.bold())
                    Text(appState.strings.signInSubtitle)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                if let errorMessage {
                    Text(errorMessage)
                        .font(.footnote)
                        .foregroundColor(AmarTheme.roseError)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(AmarTheme.roseError.opacity(0.1))
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                VStack(spacing: 12) {
                    Button {
                        startGoogleOAuth()
                    } label: {
                        HStack(spacing: 10) {
                            if isLoading {
                                ProgressView().tint(.white)
                            } else {
                                Image(systemName: "person.badge.key.fill")
                            }
                            Text(appState.strings.continueWithGoogle)
                                .font(.headline)
                        }
                        .frame(maxWidth: .infinity)
                        .frame(minHeight: 52)
                        .foregroundColor(.white)
                        .background(AmarTheme.primary(for: scheme))
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .disabled(isLoading)

                    Button {
                        showTokenSheet = true
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: "key.horizontal.fill")
                            Text(appState.strings.signInWithToken)
                                .font(.subheadline.weight(.semibold))
                        }
                        .frame(maxWidth: .infinity)
                        .frame(minHeight: 48)
                        .foregroundColor(AmarTheme.primary(for: scheme))
                        .background(AmarTheme.surface(for: scheme))
                        .overlay(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .disabled(isLoading)

                    Button {
                        appState.continueAsGuest()
                    } label: {
                        Text(appState.strings.browsePublicCourses)
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(.secondary)
                            .frame(maxWidth: .infinity)
                            .frame(minHeight: 44)
                    }
                }

                if APIConfig.useStagingWorker {
                    Label("Staging Environment", systemImage: "hammer.circle")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .padding(.top, 4)
                }
            }
            .padding(20)
            .frame(maxWidth: 520)
            .frame(maxWidth: .infinity)
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .sheet(isPresented: $showTokenSheet) {
            NavigationStack {
                Form {
                    Section(header: Text("AmarStudy Session Bearer"), footer: Text("Paste your AmarStudy Worker session token to sign in directly on iOS.")) {
                        TextField("Bearer token...", text: $tokenInput, axis: .vertical)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled(true)
                            .lineLimit(3...6)
                    }
                    if let errorMessage {
                        Section {
                            Text(errorMessage).foregroundColor(AmarTheme.roseError).font(.footnote)
                        }
                    }
                }
                .navigationTitle(appState.strings.signInWithToken)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Cancel") { showTokenSheet = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(appState.strings.signIn) {
                            Task { await submitTokenSignIn() }
                        }
                        .disabled(tokenInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isLoading)
                    }
                }
            }
        }
    }

    private func submitTokenSignIn() async {
        isLoading = true
        errorMessage = nil
        do {
            try await appState.signInWithBearerToken(tokenInput)
            showTokenSheet = false
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }

    private func startGoogleOAuth() {
        guard !googleClientId.isEmpty else {
            errorMessage = "Google iOS OAuth client ID is not configured in this build. Use 'Sign in with Session Token' or configure AMAR_GOOGLE_IOS_CLIENT_ID in CI secrets."
            return
        }

        let reversedClientId = googleClientId.split(separator: ".").reversed().joined(separator: ".")
        let redirectUri = "\(reversedClientId):/oauth2redirect/google"
        let nonce = UUID().uuidString

        var comps = URLComponents(string: "https://accounts.google.com/o/oauth2/v2/auth")!
        comps.queryItems = [
            URLQueryItem(name: "client_id", value: googleClientId),
            URLQueryItem(name: "redirect_uri", value: redirectUri),
            URLQueryItem(name: "response_type", value: "id_token"),
            URLQueryItem(name: "scope", value: "openid email profile"),
            URLQueryItem(name: "nonce", value: nonce)
        ]

        guard let authURL = comps.url else { return }
        isLoading = true
        errorMessage = nil

        let webAuth = ASWebAuthenticationSession(url: authURL, callbackURLScheme: reversedClientId) { callbackURL, err in
            Task { @MainActor in
                defer { isLoading = false }
                if let err {
                    errorMessage = err.localizedDescription
                    return
                }
                guard let fragment = callbackURL?.fragment,
                      let idToken = Self.extractParam("id_token", from: fragment) else {
                    errorMessage = "Google sign-in did not return an ID token."
                    return
                }
                do {
                    try await appState.signInWithGoogleIdToken(idToken)
                } catch {
                    errorMessage = error.localizedDescription
                }
            }
        }
        webAuth.presentationContextProvider = authContext
        webAuth.prefersEphemeralWebBrowserSession = false
        webAuth.start()
    }

    private static func extractParam(_ key: String, from fragment: String) -> String? {
        fragment.split(separator: "&").compactMap { part -> String? in
            let kv = part.split(separator: "=", maxSplits: 1)
            guard kv.count == 2, String(kv[0]) == key else { return nil }
            return String(kv[1]).removingPercentEncoding
        }.first
    }
}

final class WebAuthPresentationAnchor: NSObject, ObservableObject, ASWebAuthenticationPresentationContextProviding {
    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap { $0.windows }
            .first(where: { $0.isKeyWindow }) ?? ASPresentationAnchor()
    }
}
