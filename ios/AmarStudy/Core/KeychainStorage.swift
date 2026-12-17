import Foundation
import Security

final class KeychainStorage {
    static let shared = KeychainStorage()

    private let service = "com.amarstudy.harunabdullah.session"
    private let account = "amarstudy_auth_session_v1"

    private init() {}

    func saveSession(_ session: AuthSession) {
        guard let data = try? JSONEncoder().encode(session) else { return }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        SecItemDelete(query as CFDictionary)

        var addQuery = query
        addQuery[kSecValueData as String] = data
        addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(addQuery as CFDictionary, nil)
    }

    func loadSession() -> AuthSession? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess, let data = result as? Data else { return nil }
        return try? JSONDecoder().decode(AuthSession.self, from: data)
    }

    func clearSession() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        SecItemDelete(query as CFDictionary)
    }
}

final class LocalPersistenceStore {
    static let shared = LocalPersistenceStore()

    private let defaults: UserDefaults
    private let lessonBookmarksKey = "amarstudy_synced_lesson_bookmarks_v1"
    private let courseBookmarksKey = "amarstudy_saved_courses_v1"
    private let watchProgressKey = "amarstudy_watch_progress_v1"
    private let catalogStructureKey = "amarstudy_catalog_structure_v1"
    private let themeModeKey = "amarstudy_theme_mode_v1"
    private let languageKey = "amarstudy_language_v1"

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    // MARK: - Catalog Structure Cache
    func loadCatalogStructure() -> CatalogStructure? {
        guard let data = defaults.data(forKey: catalogStructureKey),
              var decoded = try? JSONDecoder().decode(CatalogStructure.self, from: data) else {
            return nil
        }
        decoded.isFromOfflineCache = true
        return decoded
    }

    func saveCatalogStructure(_ catalog: CatalogStructure) {
        var clean = catalog
        clean.isFromOfflineCache = false
        if let data = try? JSONEncoder().encode(clean) {
            defaults.set(data, forKey: catalogStructureKey)
        }
    }

    func clearCatalogStructure() {
        defaults.removeObject(forKey: catalogStructureKey)
    }

    // MARK: - Lesson Bookmarks Cache
    func loadLessonBookmarks() -> [LessonBookmark] {
        guard let data = defaults.data(forKey: lessonBookmarksKey),
              let decoded = try? JSONDecoder().decode([LessonBookmark].self, from: data) else {
            return []
        }
        return decoded
    }

    func saveLessonBookmarks(_ bookmarks: [LessonBookmark]) {
        if let data = try? JSONEncoder().encode(bookmarks) {
            defaults.set(data, forKey: lessonBookmarksKey)
        }
    }

    func clearLessonBookmarks() {
        defaults.removeObject(forKey: lessonBookmarksKey)
    }

    // MARK: - Course Bookmarks
    func loadSavedCourses() -> [Course] {
        guard let data = defaults.data(forKey: courseBookmarksKey),
              let decoded = try? JSONDecoder().decode([Course].self, from: data) else {
            return []
        }
        return decoded
    }

    func saveCourses(_ courses: [Course]) {
        if let data = try? JSONEncoder().encode(courses) {
            defaults.set(data, forKey: courseBookmarksKey)
        }
    }

    // MARK: - Watch Progress Cache
    func loadWatchProgress() -> [WatchProgress] {
        guard let data = defaults.data(forKey: watchProgressKey),
              let decoded = try? JSONDecoder().decode([WatchProgress].self, from: data) else {
            return []
        }
        return decoded.sorted { $0.updatedAtMs > $1.updatedAtMs }
    }

    func upsertWatchProgress(_ item: WatchProgress) {
        var list = loadWatchProgress().filter { $0.lessonId != item.lessonId }
        list.insert(item, at: 0)
        if list.count > 25 { list = Array(list.prefix(25)) }
        if let data = try? JSONEncoder().encode(list) {
            defaults.set(data, forKey: watchProgressKey)
        }
    }

    func clearWatchProgress() {
        defaults.removeObject(forKey: watchProgressKey)
    }

    // MARK: - Preferences
    func loadThemeMode() -> AppThemeMode {
        guard let raw = defaults.string(forKey: themeModeKey),
              let mode = AppThemeMode(rawValue: raw) else { return .system }
        return mode
    }

    func saveThemeMode(_ mode: AppThemeMode) {
        defaults.set(mode.rawValue, forKey: themeModeKey)
    }

    func loadLanguage() -> AppLanguage {
        guard let raw = defaults.string(forKey: languageKey),
              let lang = AppLanguage(rawValue: raw) else { return .english }
        return lang
    }

    func saveLanguage(_ language: AppLanguage) {
        defaults.set(language.rawValue, forKey: languageKey)
    }
}
