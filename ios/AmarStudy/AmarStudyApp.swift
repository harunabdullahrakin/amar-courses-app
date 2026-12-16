import SwiftUI

enum MainTab: Hashable {
    case home
    case myCourses
    case tutor
    case saved
    case profile
}

@main
struct AmarStudyApp: App {
    @StateObject private var appState = AppState()

    var body: some Scene {
        WindowGroup {
            RootRouterView()
                .environmentObject(appState)
                .preferredColorScheme(appState.themeMode.colorScheme)
        }
    }
}

struct RootRouterView: View {
    @EnvironmentObject private var appState: AppState

    var body: some View {
        Group {
            switch appState.phase {
            case .splash:
                SplashView()
            case .login(let sessionExpired):
                LoginView(sessionExpired: sessionExpired)
            case .main:
                MainTabView()
            }
        }
        .animation(.easeInOut(duration: 0.22), value: appState.phase)
    }
}

struct MainTabView: View {
    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @State private var selectedTab: MainTab = .home
    @State private var activePlayback: PlayerLaunchPayload?

    var body: some View {
        TabView(selection: $selectedTab) {
            NavigationStack {
                HomeView(
                    onOpenTab: { selectedTab = $0 },
                    onPlayLesson: { activePlayback = $0 }
                )
            }
            .tabItem {
                Label(appState.strings.navHome, systemImage: "house.fill")
            }
            .tag(MainTab.home)

            NavigationStack {
                MyCoursesView(onPlayLesson: { activePlayback = $0 })
            }
            .tabItem {
                Label(appState.strings.navMyCourses, systemImage: "graduationcap.fill")
            }
            .tag(MainTab.myCourses)

            NavigationStack {
                AmarTutorView()
            }
            .tabItem {
                Label(appState.strings.navAskAi, systemImage: "sparkles")
            }
            .tag(MainTab.tutor)

            NavigationStack {
                SavedView(onPlayLesson: { activePlayback = $0 })
            }
            .tabItem {
                Label(appState.strings.navSaved, systemImage: "bookmark.fill")
            }
            .tag(MainTab.saved)

            NavigationStack {
                ProfileView()
            }
            .tabItem {
                Label(appState.strings.navProfile, systemImage: "person.crop.circle.fill")
            }
            .tag(MainTab.profile)
        }
        .tint(AmarTheme.primary(for: scheme))
        .fullScreenCover(item: $activePlayback) { payload in
            VideoPlayerScreenView(payload: payload) { syncedPayload, positionSec, durationSec in
                appState.recordWatchProgress(
                    lessonId: syncedPayload.lessonId,
                    courseId: syncedPayload.courseId,
                    lessonTitle: syncedPayload.lessonTitle,
                    courseTitle: syncedPayload.courseTitle,
                    positionSeconds: positionSec,
                    durationSeconds: durationSec
                )
            }
            .environmentObject(appState)
        }
    }
}
