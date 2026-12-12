import SwiftUI

struct ProfileView: View {
    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @State private var healthStatus: HealthStatus?
    @State private var isCheckingHealth = false
    @State private var showAboutSheet = false

    private var versionLabel: String {
        let ver = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.0.0"
        let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "1"
        return "v\(ver) (\(build))"
    }

    var body: some View {
        List {
            Section {
                HStack(spacing: 14) {
                    UserAvatarView(name: appState.currentUser?.name, size: 56)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(appState.currentUser?.name ?? "Guest Learner")
                            .font(.headline)
                        Text(appState.currentUser?.email ?? "Sign in to sync your courses & bookmarks")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        if let role = appState.currentUser?.role {
                            Text(role.prefix(1).uppercased() + role.dropFirst())
                                .font(.caption2.bold())
                                .padding(.horizontal, 8)
                                .padding(.vertical, 3)
                                .background(AmarTheme.primary(for: scheme).opacity(0.16))
                                .foregroundColor(AmarTheme.primary(for: scheme))
                                .clipShape(Capsule())
                        }
                    }
                }
                .padding(.vertical, 6)
            }

            Section(header: Text("Preferences")) {
                Picker(appState.strings.appearance, selection: Binding(
                    get: { appState.themeMode },
                    set: { appState.setThemeMode($0) }
                )) {
                    Text("System").tag(AppThemeMode.system)
                    Text("Light").tag(AppThemeMode.light)
                    Text("Dark").tag(AppThemeMode.dark)
                }

                Picker(appState.strings.language, selection: Binding(
                    get: { appState.language },
                    set: { appState.setLanguage($0) }
                )) {
                    ForEach(AppLanguage.allCases) { lang in
                        Text(lang.displayName).tag(lang)
                    }
                }
            }

            Section(header: Text("System")) {
                HStack {
                    Label(appState.strings.serverStatus, systemImage: "waveform.path.ecg")
                    Spacer()
                    if isCheckingHealth {
                        ProgressView()
                    } else if let status = healthStatus {
                        Text("\(status.statusText) · \(status.latencyMs)ms")
                            .font(.caption.monospacedDigit())
                            .foregroundColor(status.isHealthy ? AmarTheme.secondary(for: scheme) : AmarTheme.roseError)
                    } else {
                        Button("Check") {
                            Task { await checkHealth() }
                        }
                        .font(.caption.bold())
                    }
                }

                Button {
                    showAboutSheet = true
                } label: {
                    HStack {
                        Label(appState.strings.aboutTitle, systemImage: "info.circle")
                            .foregroundStyle(.primary)
                        Spacer()
                        Text(versionLabel)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
            }

            Section {
                if appState.isAuthenticated {
                    Button(role: .destructive) {
                        Task { await appState.logout() }
                    } label: {
                        Label(appState.strings.signOut, systemImage: "rectangle.portrait.and.arrow.right")
                    }
                } else {
                    Button {
                        appState.openLoginScreen()
                    } label: {
                        Label(appState.strings.signIn, systemImage: "person.badge.key.fill")
                            .foregroundColor(AmarTheme.primary(for: scheme))
                    }
                }
            }
        }
        .navigationTitle(appState.strings.navProfile)
        .task {
            await checkHealth()
        }
        .sheet(isPresented: $showAboutSheet) {
            NavigationStack {
                VStack(spacing: 18) {
                    AmarStudyLogoBadge(size: 84, cornerRadius: 22, padding: 10)
                    Text(appState.strings.appName)
                        .font(.title2.bold())
                    Text(versionLabel)
                        .font(.caption.monospaced())
                        .foregroundStyle(.secondary)
                    Text(appState.strings.aboutDescription)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                    if APIConfig.useStagingWorker {
                        Text("Staging Worker Build")
                            .font(.caption2.bold())
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(AmarTheme.primary(for: scheme).opacity(0.15))
                            .foregroundColor(AmarTheme.primary(for: scheme))
                            .clipShape(Capsule())
                    }
                    Spacer()
                }
                .padding(.top, 28)
                .navigationTitle(appState.strings.aboutTitle)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Done") { showAboutSheet = false }
                    }
                }
            }
        }
    }

    private func checkHealth() async {
        isCheckingHealth = true
        healthStatus = await appState.api.checkHealth()
        isCheckingHealth = false
    }
}
