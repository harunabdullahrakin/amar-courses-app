import Foundation
import SwiftUI

enum AppRoutePhase: Equatable {
    case splash
    case login(sessionExpired: Bool)
    case main
}

@MainActor
final class AppState: ObservableObject {
    @Published var phase: AppRoutePhase = .splash
    @Published var session: AuthSession?
    @Published var themeMode: AppThemeMode
    @Published var language: AppLanguage
    @Published var lessonBookmarks: [LessonBookmark] = []
    @Published var savedCourses: [Course] = []
    @Published var continueWatching: [WatchProgress] = []
    @Published var catalogStructure: CatalogStructure?
    @Published var isOfflineMode: Bool = false
    @Published var bookmarkError: String?

    let api: APIClient
    private let keychain: KeychainStorage
    private let storage: LocalPersistenceStore

    var strings: AppStrings { AppStrings.forLanguage(language) }
    var currentUser: User? { session?.user }
    var isAuthenticated: Bool { session != nil }
    var isAdmin: Bool { session?.user.isAdmin == true }

    init(
        api: APIClient = .shared,
        keychain: KeychainStorage = .shared,
        storage: LocalPersistenceStore = .shared
    ) {
        self.api = api
        self.keychain = keychain
        self.storage = storage
        self.themeMode = storage.loadThemeMode()
        self.language = storage.loadLanguage()
        self.lessonBookmarks = storage.loadLessonBookmarks()
        self.savedCourses = storage.loadSavedCourses()
        self.continueWatching = storage.loadWatchProgress()
        self.catalogStructure = storage.loadCatalogStructure()

        self.api.sessionTokenProvider = { [weak self] in
            self?.keychain.loadSession()?.token
        }
        self.api.onUnauthorized = { [weak self] in
            Task { @MainActor in
                self?.handleSessionExpired()
            }
        }
    }

    func bootstrap() async {
        try? await Task.sleep(nanoseconds: 550_000_000)
        guard let stored = keychain.loadSession(), !stored.token.isEmpty else {
            // Even when signed out, pre-warm public catalog or keep cached catalog ready for offline browsing.
            _ = try? await refreshCatalogStructure()
            phase = .login(sessionExpired: false)
            return
        }
        session = stored
        do {
            let freshUser = try await api.fetchMe()
            let updated = AuthSession(token: stored.token, expiresAt: stored.expiresAt, user: freshUser)
            if stored.user.id != freshUser.id {
                clearAccountScopedState()
            }
            session = updated
            keychain.saveSession(updated)
            isOfflineMode = false
            phase = .main
            await refreshSyncedUserData()
        } catch let err as APIError {
            if case .unauthorized = err {
                clearLocalSession()
                phase = .login(sessionExpired: true)
            } else {
                // Offline fallback with stored valid session + cached catalog
                isOfflineMode = true
                if catalogStructure == nil {
                    catalogStructure = storage.loadCatalogStructure()
                }
                phase = .main
            }
        } catch {
            isOfflineMode = true
            if catalogStructure == nil {
                catalogStructure = storage.loadCatalogStructure()
            }
            phase = .main
        }
    }

    func signInWithGoogleIdToken(_ idToken: String) async throws {
        let previousUserId = session?.user.id
        let newSession = try await api.authenticateWithGoogle(idToken: idToken)
        if previousUserId != nil && previousUserId != newSession.user.id {
            clearAccountScopedState()
        }
        session = newSession
        keychain.saveSession(newSession)
        isOfflineMode = false
        phase = .main
        await refreshSyncedUserData()
    }

    func signInWithBearerToken(_ rawToken: String) async throws {
        let cleanToken = rawToken
            .replacingOccurrences(of: "Bearer ", with: "", options: .caseInsensitive)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanToken.isEmpty else {
            throw APIError.unauthorized("Please enter a valid session token.")
        }
        let previousUserId = session?.user.id
        let user = try await api.fetchMe(overrideToken: cleanToken)
        if previousUserId != nil && previousUserId != user.id {
            clearAccountScopedState()
        }
        let newSession = AuthSession(token: cleanToken, expiresAt: nil, user: user)
        session = newSession
        keychain.saveSession(newSession)
        isOfflineMode = false
        phase = .main
        await refreshSyncedUserData()
    }

    func continueAsGuest() {
        phase = .main
    }

    func openLoginScreen() {
        phase = .login(sessionExpired: false)
    }

    func logout() async {
        await api.logout()
        clearLocalSession()
        phase = .login(sessionExpired: false)
    }

    func refreshCatalogStructure() async throws -> CatalogStructure {
        do {
            let fresh = try await api.fetchUnifiedCatalogStructure()
            catalogStructure = fresh
            storage.saveCatalogStructure(fresh)
            isOfflineMode = false
            return fresh
        } catch {
            if let cached = catalogStructure ?? storage.loadCatalogStructure() {
                var offlineCopy = cached
                offlineCopy.isFromOfflineCache = true
                catalogStructure = offlineCopy
                isOfflineMode = true
                return offlineCopy
            }
            throw error
        }
    }

    private func handleSessionExpired() {
        clearLocalSession()
        if case .login = phase { return }
        phase = .login(sessionExpired: true)
    }

    private func clearAccountScopedState() {
        lessonBookmarks = []
        storage.clearLessonBookmarks()
        continueWatching = []
        storage.clearWatchProgress()
        bookmarkError = nil
    }

    private func clearLocalSession() {
        session = nil
        keychain.clearSession()
        clearAccountScopedState()
    }

    // MARK: - Preferences

    func setThemeMode(_ mode: AppThemeMode) {
        themeMode = mode
        storage.saveThemeMode(mode)
    }

    func setLanguage(_ lang: AppLanguage) {
        language = lang
        storage.saveLanguage(lang)
    }

    // MARK: - Synced Bookmarks & Watch Progress

    func refreshSyncedUserData() async {
        guard isAuthenticated else { return }
        await refreshLessonBookmarks()
        if let cw = try? await api.fetchContinueWatching() {
            continueWatching = cw
            for item in cw { storage.upsertWatchProgress(item) }
        }
    }

    func refreshLessonBookmarks() async {
        lessonBookmarks = storage.loadLessonBookmarks()
        guard isAuthenticated else { return }
        do {
            let remote = try await api.fetchLessonBookmarks()
            lessonBookmarks = remote
            storage.saveLessonBookmarks(remote)
            bookmarkError = nil
        } catch {
            bookmarkError = error.localizedDescription
        }
    }

    func isLessonBookmarked(_ lessonId: Int64) -> Bool {
        lessonBookmarks.contains { $0.lessonId == lessonId }
    }

    func toggleLessonBookmark(
        lessonId: Int64,
        courseId: Int64?,
        chapterId: Int64?,
        lessonTitle: String,
        courseTitle: String
    ) async {
        guard isAuthenticated else {
            bookmarkError = "Sign in to bookmark lessons."
            return
        }
        let exists = isLessonBookmarked(lessonId)
        do {
            if exists {
                try await api.removeLessonBookmark(lessonId: lessonId)
                lessonBookmarks.removeAll { $0.lessonId == lessonId }
            } else {
                try await api.addLessonBookmark(lessonId: lessonId)
                let newEntry = LessonBookmark(
                    lessonId: lessonId,
                    courseId: courseId,
                    chapterId: chapterId,
                    lessonTitle: lessonTitle,
                    courseTitle: courseTitle,
                    createdAt: ISO8601DateFormatter().string(from: Date())
                )
                lessonBookmarks.insert(newEntry, at: 0)
            }
            storage.saveLessonBookmarks(lessonBookmarks)
            bookmarkError = nil
        } catch {
            bookmarkError = error.localizedDescription
        }
    }

    func isCourseSaved(_ courseId: Int64) -> Bool {
        savedCourses.contains { $0.id == courseId }
    }

    func toggleCourseSaved(_ course: Course) {
        if isCourseSaved(course.id) {
            savedCourses.removeAll { $0.id == course.id }
        } else {
            savedCourses.insert(course, at: 0)
        }
        storage.saveCourses(savedCourses)
    }

    func recordWatchProgress(
        lessonId: Int64,
        courseId: Int64,
        lessonTitle: String,
        courseTitle: String,
        positionSeconds: Int64,
        durationSeconds: Int64
    ) {
        let completed = durationSeconds > 0 && Double(positionSeconds) / Double(durationSeconds) >= 0.92
        let entry = WatchProgress(
            lessonId: lessonId,
            courseId: courseId,
            lessonTitle: lessonTitle,
            courseTitle: courseTitle,
            positionSeconds: positionSeconds,
            durationSeconds: durationSeconds,
            completed: completed,
            updatedAtMs: Int64(Date().timeIntervalSince1970 * 1000)
        )
        storage.upsertWatchProgress(entry)
        continueWatching = storage.loadWatchProgress()
        if isAuthenticated {
            Task {
                await api.updateWatchProgress(
                    lessonId: lessonId,
                    positionSeconds: positionSeconds,
                    durationSeconds: durationSeconds,
                    completed: completed
                )
            }
        }
    }
}
