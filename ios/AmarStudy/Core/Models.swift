import Foundation

// MARK: - Flexible Primitives

struct FlexibleInt64: Codable, Hashable {
    let value: Int64

    init(_ value: Int64) {
        self.value = value
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if let intVal = try? container.decode(Int64.self) {
            self.value = intVal
        } else if let strVal = try? container.decode(String.self), let parsed = Int64(strVal.trimmingCharacters(in: .whitespacesAndNewlines)) {
            self.value = parsed
        } else if let doubleVal = try? container.decode(Double.self) {
            self.value = Int64(doubleVal)
        } else {
            throw DecodingError.typeMismatch(Int64.self, .init(codingPath: decoder.codingPath, debugDescription: "Expected Int64 or numeric String"))
        }
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(value)
    }
}

struct FlexibleBool: Codable, Hashable {
    let value: Bool

    init(_ value: Bool) { self.value = value }

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if let b = try? container.decode(Bool.self) {
            self.value = b
        } else if let i = try? container.decode(Int.self) {
            self.value = i != 0
        } else if let s = try? container.decode(String.self) {
            self.value = ["true", "1", "yes"].contains(s.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
        } else {
            self.value = false
        }
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(value)
    }
}

// MARK: - Auth & User

struct User: Codable, Equatable, Hashable {
    let id: String
    let name: String
    let email: String
    let role: String

    private static let adminRoles: Set<String> = ["admin", "superadmin", "super_admin", "owner", "staff"]

    var isAdmin: Bool {
        Self.adminRoles.contains(role.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
    }
}

struct AuthSession: Codable, Equatable {
    let token: String
    let expiresAt: String?
    let user: User
}

struct GoogleAuthRequestDTO: Encodable {
    let idToken: String

    enum CodingKeys: String, CodingKey {
        case idToken = "id_token"
    }
}

struct UserDTO: Decodable {
    let id: String?
    let name: String?
    let email: String?
    let role: String?

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        if let s = try? c.decode(String.self, forKey: .id) {
            id = s
        } else if let i = try? c.decode(Int64.self, forKey: .id) {
            id = String(i)
        } else {
            id = nil
        }
        name = try? c.decodeIfPresent(String.self, forKey: .name)
        email = try? c.decodeIfPresent(String.self, forKey: .email)
        role = try? c.decodeIfPresent(String.self, forKey: .role)
    }

    enum CodingKeys: String, CodingKey {
        case id, name, email, role
    }

    func toDomain() -> User? {
        guard let email = email, !email.isEmpty else { return nil }
        return User(
            id: id ?? email,
            name: (name?.isEmpty == false ? name : email) ?? "Student",
            email: email,
            role: (role?.isEmpty == false ? role : "student") ?? "student"
        )
    }
}

struct GoogleAuthResponseDTO: Decodable {
    let success: FlexibleBool?
    let token: String?
    let expiresAt: String?
    let user: UserDTO?
    let error: String?
    let message: String?

    enum CodingKeys: String, CodingKey {
        case success, token, user, error, message
        case expiresAt = "expires_at"
    }
}

struct MeResponseDTO: Decodable {
    let success: FlexibleBool?
    let user: UserDTO?
    let id: String?
    let name: String?
    let email: String?
    let role: String?

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        success = try? c.decodeIfPresent(FlexibleBool.self, forKey: .success)
        user = try? c.decodeIfPresent(UserDTO.self, forKey: .user)
        if let s = try? c.decode(String.self, forKey: .id) {
            id = s
        } else if let i = try? c.decode(Int64.self, forKey: .id) {
            id = String(i)
        } else {
            id = nil
        }
        name = try? c.decodeIfPresent(String.self, forKey: .name)
        email = try? c.decodeIfPresent(String.self, forKey: .email)
        role = try? c.decodeIfPresent(String.self, forKey: .role)
    }

    enum CodingKeys: String, CodingKey {
        case success, user, id, name, email, role
    }

    func toDomainUser() -> User? {
        if let nested = user?.toDomain() { return nested }
        guard let email = email, !email.isEmpty else { return nil }
        return User(
            id: id ?? email,
            name: (name?.isEmpty == false ? name : email) ?? "Student",
            email: email,
            role: (role?.isEmpty == false ? role : "student") ?? "student"
        )
    }
}

// MARK: - Providers & Courses

struct ProviderCategory: Identifiable, Hashable, Codable {
    let id: Int64
    let slug: String
    let name: String
    let banglaName: String
    let tagline: String
    let logoUrl: String?
    let courseCount: Int?
}

struct ProviderDTO: Decodable {
    let id: FlexibleInt64?
    let slug: String?
    let name: String?
    let description: String?
    let logoUrl: String?
    let courseCount: Int?

    enum CodingKeys: String, CodingKey {
        case id, slug, name, description
        case logoUrl = "logo_url"
        case courseCount = "course_count"
    }

    func toDomain() -> ProviderCategory? {
        guard let slug = slug?.trimmingCharacters(in: .whitespacesAndNewlines), !slug.isEmpty else { return nil }
        let displayName = name?.trimmingCharacters(in: .whitespacesAndNewlines).nonEmpty ?? slug.uppercased()
        return ProviderCategory(
            id: id?.value ?? Int64(abs(slug.hashValue)),
            slug: slug,
            name: displayName,
            banglaName: displayName,
            tagline: description?.nonEmpty ?? "Curated courses",
            logoUrl: logoUrl,
            courseCount: courseCount
        )
    }
}

struct ProvidersResponseDTO: Decodable {
    let success: FlexibleBool?
    let providers: [ProviderDTO]?
}

struct Course: Identifiable, Hashable, Codable {
    let id: Int64
    let title: String
    let description: String
    let thumbnailUrl: String?
    let pricePaisa: Int64
    let providerId: Int64?
    let providerSlug: String?

    var formattedPriceBDT: String {
        if pricePaisa <= 0 { return "Free" }
        let taka = pricePaisa / 100
        return "৳\(taka)"
    }
}

struct CourseDTO: Decodable {
    let id: FlexibleInt64?
    let title: String?
    let description: String?
    let thumbnailUrl: String?
    let pricePaisa: FlexibleInt64?
    let providerId: FlexibleInt64?
    let providerSlug: String?

    enum CodingKeys: String, CodingKey {
        case id, title, description
        case thumbnailUrl = "thumbnail_url"
        case pricePaisa = "price_paisa"
        case providerId = "provider_id"
        case providerSlug = "provider_slug"
    }

    func toDomain() -> Course? {
        guard let id = id?.value, id > 0 else { return nil }
        return Course(
            id: id,
            title: title?.nonEmpty ?? "Untitled Course",
            description: description ?? "",
            thumbnailUrl: thumbnailUrl,
            pricePaisa: pricePaisa?.value ?? 0,
            providerId: providerId?.value,
            providerSlug: providerSlug
        )
    }
}

struct CoursesListResponseDTO: Decodable {
    let success: FlexibleBool?
    let courses: [CourseDTO]?
}

struct CourseDetailsResponseDTO: Decodable {
    let success: FlexibleBool?
    let course: CourseDTO?
    let enrolled: FlexibleBool?
    let isEnrolled: FlexibleBool?

    enum CodingKeys: String, CodingKey {
        case success, course, enrolled
        case isEnrolled = "is_enrolled"
    }
}

struct EnrolledCourse: Identifiable, Hashable, Codable {
    let id: Int64
    let title: String
    let description: String
    let thumbnailUrl: String?
    let expiresAt: String?
}

struct EnrolledCourseDTO: Decodable {
    let id: FlexibleInt64?
    let courseId: FlexibleInt64?
    let title: String?
    let description: String?
    let thumbnailUrl: String?
    let expiresAt: String?

    enum CodingKeys: String, CodingKey {
        case id, title, description
        case courseId = "course_id"
        case thumbnailUrl = "thumbnail_url"
        case expiresAt = "expires_at"
    }

    func toDomain() -> EnrolledCourse? {
        let resolvedId = courseId?.value ?? id?.value ?? 0
        guard resolvedId > 0 else { return nil }
        return EnrolledCourse(
            id: resolvedId,
            title: title?.nonEmpty ?? "Enrolled Course",
            description: description ?? "",
            thumbnailUrl: thumbnailUrl,
            expiresAt: expiresAt
        )
    }
}

struct MyCoursesResponseDTO: Decodable {
    let success: FlexibleBool?
    let courses: [EnrolledCourseDTO]?
}

// MARK: - Curriculum

struct Subject: Identifiable, Hashable, Codable {
    let id: Int64
    let courseId: Int64
    let title: String
    let description: String
    let orderIndex: Int
    let chapterCount: Int?
    let lessonCount: Int?
}

struct SubjectDTO: Decodable {
    let id: FlexibleInt64?
    let courseId: FlexibleInt64?
    let title: String?
    let name: String?
    let description: String?
    let orderIndex: Int?
    let chapterCount: Int?
    let lessonCount: Int?

    enum CodingKeys: String, CodingKey {
        case id, title, name, description
        case courseId = "course_id"
        case orderIndex = "order_index"
        case chapterCount = "chapter_count"
        case lessonCount = "lesson_count"
    }

    func toDomain(fallbackCourseId: Int64) -> Subject? {
        guard let id = id?.value, id > 0 else { return nil }
        return Subject(
            id: id,
            courseId: courseId?.value ?? fallbackCourseId,
            title: title?.nonEmpty ?? name?.nonEmpty ?? "Subject \(id)",
            description: description ?? "",
            orderIndex: orderIndex ?? 0,
            chapterCount: chapterCount,
            lessonCount: lessonCount
        )
    }
}

struct SubjectsResponseDTO: Decodable {
    let success: FlexibleBool?
    let subjects: [SubjectDTO]?
}

struct Chapter: Identifiable, Hashable, Codable {
    let id: Int64
    let subjectId: Int64
    let title: String
    let description: String
    let orderIndex: Int
    let lessonCount: Int?
}

struct ChapterDTO: Decodable {
    let id: FlexibleInt64?
    let subjectId: FlexibleInt64?
    let title: String?
    let name: String?
    let description: String?
    let orderIndex: Int?
    let lessonCount: Int?

    enum CodingKeys: String, CodingKey {
        case id, title, name, description
        case subjectId = "subject_id"
        case orderIndex = "order_index"
        case lessonCount = "lesson_count"
    }

    func toDomain(fallbackSubjectId: Int64) -> Chapter? {
        guard let id = id?.value, id > 0 else { return nil }
        return Chapter(
            id: id,
            subjectId: subjectId?.value ?? fallbackSubjectId,
            title: title?.nonEmpty ?? name?.nonEmpty ?? "Chapter \(id)",
            description: description ?? "",
            orderIndex: orderIndex ?? 0,
            lessonCount: lessonCount
        )
    }
}

struct ChaptersResponseDTO: Decodable {
    let success: FlexibleBool?
    let chapters: [ChapterDTO]?
}

struct StudyDocument: Identifiable, Hashable, Codable {
    let id: String
    let lessonId: Int64?
    let title: String
    let type: String
    let summary: String
}

struct VideoLesson: Identifiable, Hashable, Codable {
    let id: Int64
    let chapterId: Int64
    let courseId: Int64
    let title: String
    let description: String
    let durationSeconds: Int64
    let orderIndex: Int
    let lessonType: String?
    let hasVideo: Bool
    let documents: [StudyDocument]

    var isPlayableVideo: Bool {
        lessonType?.lowercased() == "video" || hasVideo
    }

    var durationLabel: String {
        guard durationSeconds > 0 else { return "" }
        return formatPlaybackDuration(seconds: Double(durationSeconds))
    }
}

struct LessonDTO: Decodable {
    let id: FlexibleInt64?
    let chapterId: FlexibleInt64?
    let courseId: FlexibleInt64?
    let title: String?
    let name: String?
    let description: String?
    let durationSeconds: FlexibleInt64?
    let orderIndex: Int?
    let lessonType: String?
    let hasVideo: FlexibleBool?

    enum CodingKeys: String, CodingKey {
        case id, title, name, description
        case chapterId = "chapter_id"
        case courseId = "course_id"
        case durationSeconds = "duration_seconds"
        case orderIndex = "order_index"
        case lessonType = "lesson_type"
        case hasVideo = "has_video"
    }

    func toDomain(fallbackChapterId: Int64, fallbackCourseId: Int64) -> VideoLesson? {
        guard let id = id?.value, id > 0 else { return nil }
        return VideoLesson(
            id: id,
            chapterId: chapterId?.value ?? fallbackChapterId,
            courseId: courseId?.value ?? fallbackCourseId,
            title: title?.nonEmpty ?? name?.nonEmpty ?? "Lesson \(id)",
            description: description ?? "",
            durationSeconds: durationSeconds?.value ?? 0,
            orderIndex: orderIndex ?? 0,
            lessonType: lessonType,
            hasVideo: hasVideo?.value ?? true,
            documents: []
        )
    }
}

struct LessonsResponseDTO: Decodable {
    let success: FlexibleBool?
    let lessons: [LessonDTO]?
}

struct LessonDetailResponseDTO: Decodable {
    let success: FlexibleBool?
    let lesson: LessonDTO?
    let isBookmarked: FlexibleBool?

    enum CodingKeys: String, CodingKey {
        case success, lesson
        case isBookmarked = "is_bookmarked"
    }
}

// MARK: - Lesson Bookmarks (Strict Backend Compatibility, No Invented IDs)

struct LessonBookmark: Identifiable, Hashable, Codable {
    var id: Int64 { lessonId }
    let lessonId: Int64
    let courseId: Int64?
    let chapterId: Int64?
    let lessonTitle: String
    let courseTitle: String
    let createdAt: String?
}

struct NestedLessonRefDTO: Decodable {
    let id: FlexibleInt64?
    let title: String?
    let courseId: FlexibleInt64?
    let chapterId: FlexibleInt64?

    enum CodingKeys: String, CodingKey {
        case id, title
        case courseId = "course_id"
        case chapterId = "chapter_id"
    }
}

struct LessonBookmarkDTO: Decodable {
    let lessonIdSnake: FlexibleInt64?
    let lessonIdCamel: FlexibleInt64?
    let nestedLesson: NestedLessonRefDTO?
    let rowId: FlexibleInt64?
    let courseIdSnake: FlexibleInt64?
    let courseIdCamel: FlexibleInt64?
    let chapterIdSnake: FlexibleInt64?
    let chapterIdCamel: FlexibleInt64?
    let lessonTitleSnake: String?
    let lessonTitleCamel: String?
    let title: String?
    let name: String?
    let courseTitleSnake: String?
    let courseTitleCamel: String?
    let createdAtSnake: String?
    let createdAtCamel: String?
    let bookmarkedAt: String?

    enum CodingKeys: String, CodingKey {
        case lessonIdSnake = "lesson_id"
        case lessonIdCamel = "lessonId"
        case nestedLesson = "lesson"
        case rowId = "id"
        case courseIdSnake = "course_id"
        case courseIdCamel = "courseId"
        case chapterIdSnake = "chapter_id"
        case chapterIdCamel = "chapterId"
        case lessonTitleSnake = "lesson_title"
        case lessonTitleCamel = "lessonTitle"
        case title, name
        case courseTitleSnake = "course_title"
        case courseTitleCamel = "courseTitle"
        case createdAtSnake = "created_at"
        case createdAtCamel = "createdAt"
        case bookmarkedAt = "bookmarked_at"
    }

    func resolvedLessonId() -> Int64? {
        let candidates = [
            lessonIdSnake?.value,
            lessonIdCamel?.value,
            nestedLesson?.id?.value,
            rowId?.value
        ]
        return candidates.compactMap { $0 }.first(where: { $0 > 0 })
    }

    func toDomainOrNil() -> LessonBookmark? {
        guard let lid = resolvedLessonId() else { return nil }
        let resolvedTitle = [lessonTitleSnake, lessonTitleCamel, nestedLesson?.title, title, name]
            .compactMap { $0?.nonEmpty }
            .first ?? "Lesson #\(lid)"
        let resolvedCourseTitle = [courseTitleSnake, courseTitleCamel]
            .compactMap { $0?.nonEmpty }
            .first ?? ""
        return LessonBookmark(
            lessonId: lid,
            courseId: courseIdSnake?.value ?? courseIdCamel?.value ?? nestedLesson?.courseId?.value,
            chapterId: chapterIdSnake?.value ?? chapterIdCamel?.value ?? nestedLesson?.chapterId?.value,
            lessonTitle: resolvedTitle,
            courseTitle: resolvedCourseTitle,
            createdAt: createdAtSnake ?? createdAtCamel ?? bookmarkedAt
        )
    }
}

struct BookmarksResponseDTO: Decodable {
    let success: FlexibleBool?
    let bookmarks: [LessonBookmarkDTO]?
    let items: [LessonBookmarkDTO]?
    let lessons: [LessonBookmarkDTO]?
    let data: [LessonBookmarkDTO]?
    let error: String?
    let message: String?

    var allRawItems: [LessonBookmarkDTO] {
        bookmarks ?? items ?? lessons ?? data ?? []
    }
}

struct BookmarkLessonRequestDTO: Encodable {
    let lessonId: Int64

    enum CodingKeys: String, CodingKey {
        case lessonId = "lesson_id"
    }
}

struct BookmarkMutationResponseDTO: Decodable {
    let success: FlexibleBool?
    let error: String?
    let message: String?
}

// MARK: - Playback & Watch Progress

struct PlaybackMedia: Equatable {
    let lessonId: Int64
    let title: String
    let subtitle: String
    let streamUrl: URL
    let headers: [String: String]
    let expiresAt: String?
    let isHls: Bool
    let mediaId: String?
    let playbackStatus: String?
    let deliverySource: String?
    let phase: String?
    let downloadProgressPercent: Int?
    let uploadProgressPercent: Int?
    let authorizationGeneration: Int
}

enum PlaybackAuthorizationResult: Equatable {
    case ready(PlaybackMedia)
    case preparing(retryAfterSeconds: Int, message: String, progressPercent: Int?)
    case failed(String)
    case mediaNotLinked(String)
    case pendingIntegration(String)
    case mediaSourceUnavailable(String)
    case unavailable(String)
    case accessDenied(String)
    case sessionExpired(String)
    case networkError(String)
}

struct LessonPlayResponseDTO: Decodable {
    let success: FlexibleBool?
    let status: String?
    let url: String?
    let headers: [String: String]?
    let expiresAt: String?
    let mediaId: String?
    let deliverySource: String?
    let phase: String?
    let progressPercent: Double?
    let downloadProgress: Double?
    let uploadProgress: Double?
    let retryAfterSeconds: Int?
    let code: String?
    let error: String?
    let message: String?

    enum CodingKeys: String, CodingKey {
        case success, status, url, headers, phase, code, error, message
        case expiresAt = "expires_at"
        case mediaId = "media_id"
        case deliverySource = "delivery_source"
        case progressPercent = "progress_percent"
        case downloadProgress = "download_progress"
        case uploadProgress = "upload_progress"
        case retryAfterSeconds = "retry_after"
    }
}

struct WatchProgress: Identifiable, Hashable, Codable {
    var id: String { "lesson_\(lessonId)" }
    let lessonId: Int64
    let courseId: Int64
    let lessonTitle: String
    let courseTitle: String
    let positionSeconds: Int64
    let durationSeconds: Int64
    let completed: Bool
    let updatedAtMs: Int64

    var progressFraction: Double {
        guard durationSeconds > 0 else { return 0 }
        return min(max(Double(positionSeconds) / Double(durationSeconds), 0), 1)
    }
}

struct WatchProgressRequestDTO: Encodable {
    let lessonId: Int64
    let positionSeconds: Int64
    let durationSeconds: Int64
    let completed: Bool

    enum CodingKeys: String, CodingKey {
        case lessonId = "lesson_id"
        case positionSeconds = "position_seconds"
        case durationSeconds = "duration_seconds"
        case completed
    }
}

struct ContinueWatchingItemDTO: Decodable {
    let lessonId: FlexibleInt64?
    let courseId: FlexibleInt64?
    let lessonTitle: String?
    let title: String?
    let courseTitle: String?
    let positionSeconds: FlexibleInt64?
    let durationSeconds: FlexibleInt64?
    let completed: FlexibleBool?

    enum CodingKeys: String, CodingKey {
        case lessonId = "lesson_id"
        case courseId = "course_id"
        case lessonTitle = "lesson_title"
        case title
        case courseTitle = "course_title"
        case positionSeconds = "position_seconds"
        case durationSeconds = "duration_seconds"
        case completed
    }

    func toDomain() -> WatchProgress? {
        guard let lid = lessonId?.value, lid > 0 else { return nil }
        return WatchProgress(
            lessonId: lid,
            courseId: courseId?.value ?? 0,
            lessonTitle: lessonTitle?.nonEmpty ?? title?.nonEmpty ?? "Lesson #\(lid)",
            courseTitle: courseTitle ?? "",
            positionSeconds: max(0, positionSeconds?.value ?? 0),
            durationSeconds: max(0, durationSeconds?.value ?? 0),
            completed: completed?.value ?? false,
            updatedAtMs: Int64(Date().timeIntervalSince1970 * 1000)
        )
    }
}

struct ContinueWatchingResponseDTO: Decodable {
    let success: FlexibleBool?
    let items: [ContinueWatchingItemDTO]?
    let lessons: [ContinueWatchingItemDTO]?
}

struct HealthStatus: Equatable {
    let isHealthy: Bool
    let latencyMs: Int
    let statusText: String
}

// MARK: - Admin-Only Video Source Visibility Helper

enum VideoSourceVisibility {
    /// Video delivery source labels (Telegram, Origin, Direct) are strictly restricted to admins.
    /// Regular students and guests always receive `nil`.
    static func displayLabel(deliverySource: String?, isAdmin: Bool) -> String? {
        guard isAdmin else { return nil }
        guard let raw = deliverySource?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(),
              !raw.isEmpty else {
            return nil
        }
        switch raw {
        case "origin": return "Source: Origin"
        case "telegram": return "Source: Telegram"
        case "direct": return "Source: Direct"
        default: return "Source: \(raw.prefix(1).uppercased())\(raw.dropFirst())"
        }
    }
}

// MARK: - Amar Tutor Structured Response

enum TutorPromptMode: String, CaseIterable, Identifiable {
    case auto = "Auto"
    case graph = "Graph"
    case stepByStep = "Step-by-Step"
    case quizMe = "Quiz Me"

    var id: String { rawValue }
}

struct TutorStep: Identifiable, Codable, Hashable {
    var id: String { "\(title)-\(detail.prefix(24))" }
    let title: String
    let detail: String
    let takeaway: String?
}

struct TutorGraphPoint: Identifiable, Codable, Hashable {
    var id: String { "\(label)-\(x)-\(y)" }
    let label: String
    let x: Double
    let y: Double
}

struct TutorGraph: Codable, Hashable {
    let title: String
    let chartType: String
    let xLabel: String
    let yLabel: String
    let caption: String?
    let points: [TutorGraphPoint]
}

struct TutorQuizItem: Identifiable, Codable, Hashable {
    var id: String { question }
    let question: String
    let options: [String]
    let correctIndex: Int
    let explanation: String
}

struct StructuredTutorAnswer: Codable, Hashable {
    let summary: String
    let formulas: [String]?
    let steps: [TutorStep]?
    let graph: TutorGraph?
    let quiz: [TutorQuizItem]?
    let followUps: [String]?
}

// MARK: - Helpers

extension String {
    var nonEmpty: String? {
        let trimmed = trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }
}

func formatPlaybackDuration(seconds: Double) -> String {
    guard seconds.isFinite && seconds >= 0 else { return "00:00" }
    let total = Int(seconds)
    let hours = total / 3600
    let minutes = (total % 3600) / 60
    let secs = total % 60
    if hours > 0 {
        return String(format: "%d:%02d:%02d", hours, minutes, secs)
    }
    return String(format: "%02d:%02d", minutes, secs)
}
