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
    let sortOrder: Int
    let courses: [Course]

    init(
        id: Int64,
        slug: String,
        name: String,
        banglaName: String,
        tagline: String,
        logoUrl: String?,
        courseCount: Int?,
        sortOrder: Int = 0,
        courses: [Course] = []
    ) {
        self.id = id
        self.slug = slug
        self.name = name
        self.banglaName = banglaName
        self.tagline = tagline
        self.logoUrl = logoUrl
        self.courseCount = courseCount
        self.sortOrder = sortOrder
        self.courses = courses
    }
}

struct ProviderDTO: Decodable {
    let id: FlexibleInt64?
    let slug: String?
    let name: String?
    let banglaName: String?
    let description: String?
    let tagline: String?
    let logoUrl: String?
    let courseCount: Int?
    let sortOrder: Int?
    let courses: [CourseDTO]?

    enum CodingKeys: String, CodingKey {
        case id, slug, name, description, tagline, courses
        case banglaName = "bangla_name"
        case logoUrl = "logo_url"
        case courseCount = "course_count"
        case sortOrder = "sort_order"
    }

    func toDomain() -> ProviderCategory? {
        guard let slug = slug?.trimmingCharacters(in: .whitespacesAndNewlines), !slug.isEmpty else { return nil }
        let displayName = name?.trimmingCharacters(in: .whitespacesAndNewlines).nonEmpty ?? slug.uppercased()
        let mappedCourses = (courses ?? []).compactMap { $0.toDomain() }
        return ProviderCategory(
            id: id?.value ?? Int64(abs(slug.hashValue)),
            slug: slug,
            name: displayName,
            banglaName: banglaName?.nonEmpty ?? displayName,
            tagline: tagline?.nonEmpty ?? description?.nonEmpty ?? "Curated courses",
            logoUrl: logoUrl,
            courseCount: courseCount ?? (mappedCourses.isEmpty ? nil : mappedCourses.count),
            sortOrder: sortOrder ?? 0,
            courses: mappedCourses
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
    let name: String?
    let description: String?
    let thumbnailUrl: String?
    let pricePaisa: FlexibleInt64?
    let providerId: FlexibleInt64?
    let providerSlug: String?

    enum CodingKeys: String, CodingKey {
        case id, title, name, description
        case thumbnailUrl = "thumbnail_url"
        case pricePaisa = "price_paisa"
        case providerId = "provider_id"
        case providerSlug = "provider_slug"
    }

    func toDomain() -> Course? {
        guard let id = id?.value, id > 0 else { return nil }
        return Course(
            id: id,
            title: title?.nonEmpty ?? name?.nonEmpty ?? "Untitled Course",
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

struct CatalogStructure: Codable, Equatable {
    static let unassignedProviderSlug = "__unassigned__"

    let providers: [ProviderCategory]
    let unassignedCourses: [Course]
    var isFromOfflineCache: Bool = false

    var allCourses: [Course] {
        var seen = Set<Int64>()
        var combined: [Course] = []
        for provider in providers {
            for course in provider.courses where seen.insert(course.id).inserted {
                combined.append(course)
            }
        }
        for course in unassignedCourses where seen.insert(course.id).inserted {
            combined.append(course)
        }
        return combined
    }

    func findCourse(_ courseId: Int64) -> Course? {
        allCourses.first { $0.id == courseId }
    }

    func courses(forProviderSlug slug: String?) -> [Course] {
        guard let slug, !slug.isEmpty else { return allCourses }
        if slug == Self.unassignedProviderSlug { return unassignedCourses }
        return providers.first { $0.slug.caseInsensitiveCompare(slug) == .orderedSame }?.courses ?? []
    }
}

struct CatalogStructureResponseDTO: Decodable {
    let success: FlexibleBool?
    let providers: [ProviderDTO]?
    let unassignedCourses: [CourseDTO]?

    enum CodingKeys: String, CodingKey {
        case success, providers
        case unassignedCourses = "unassigned_courses"
    }

    func toDomain() -> CatalogStructure {
        CatalogStructure(
            providers: (providers ?? []).compactMap { $0.toDomain() },
            unassignedCourses: (unassignedCourses ?? []).compactMap { $0.toDomain() },
            isFromOfflineCache: false
        )
    }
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

    var isExpired: Bool {
        guard let expiresAt, !expiresAt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            return false
        }
        let trimmed = expiresAt.trimmingCharacters(in: .whitespacesAndNewlines)
        let fractional = ISO8601DateFormatter()
        fractional.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = fractional.date(from: trimmed) {
            return date <= Date()
        }
        let standard = ISO8601DateFormatter()
        standard.formatOptions = [.withInternetDateTime]
        if let date = standard.date(from: trimmed) {
            return date <= Date()
        }
        return false
    }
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

enum SubjectTreeNode: Identifiable, Hashable, Codable {
    struct FolderNode: Identifiable, Hashable, Codable {
        let id: String
        let title: String
        let description: String
        let path: [String]
        let published: Bool
        let children: [SubjectTreeNode]
    }

    struct ChapterNode: Identifiable, Hashable, Codable {
        let id: String
        let chapterId: Int64
        let title: String
        let description: String
        let published: Bool
        let lessonCount: Int?
        let orderIndex: Int

        func toChapter(fallbackSubjectId: Int64) -> Chapter {
            Chapter(
                id: chapterId,
                subjectId: fallbackSubjectId,
                title: title,
                description: description,
                orderIndex: orderIndex,
                lessonCount: lessonCount,
                published: published
            )
        }
    }

    case folder(FolderNode)
    case chapter(ChapterNode)

    var id: String {
        switch self {
        case .folder(let f): return f.id
        case .chapter(let c): return c.id
        }
    }

    var title: String {
        switch self {
        case .folder(let f): return f.title
        case .chapter(let c): return c.title
        }
    }

    var published: Bool {
        switch self {
        case .folder(let f): return f.published
        case .chapter(let c): return c.published
        }
    }
}

final class OutlineNodeDTO: Decodable {
    let kind: String?
    let id: FlexibleInt64?
    let chapterId: FlexibleInt64?
    let title: String?
    let name: String?
    let description: String?
    let path: [String]?
    let children: [OutlineNodeDTO]?
    let published: FlexibleBool?
    let isPublished: FlexibleBool?
    let lessonCount: Int?
    let orderIndex: Int?

    enum CodingKeys: String, CodingKey {
        case kind, id, title, name, description, path, children, published
        case chapterId = "chapter_id"
        case isPublished = "is_published"
        case lessonCount = "lesson_count"
        case orderIndex = "order_index"
    }

    func toDomain(index: Int, parentPath: [String] = []) -> SubjectTreeNode? {
        let normalizedKind = kind?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let isPublishedFlag = (published?.value ?? isPublished?.value) ?? true
        let resolvedTitle = title?.nonEmpty ?? name?.nonEmpty

        if normalizedKind == "folder" || (normalizedKind == nil && children != nil) {
            let folderTitle = resolvedTitle ?? path?.last?.nonEmpty ?? "Folder \(index + 1)"
            let currentPath = (path?.compactMap { $0.nonEmpty }.isEmpty == false)
                ? (path?.compactMap { $0.nonEmpty } ?? parentPath + [folderTitle])
                : (parentPath + [folderTitle])
            let mappedChildren = (children ?? []).enumerated().compactMap { childIdx, childDto in
                childDto.toDomain(index: childIdx, parentPath: currentPath)
            }
            let nodeId = "folder_\(currentPath.joined(separator: "/"))_\(index)"
            return .folder(
                SubjectTreeNode.FolderNode(
                    id: nodeId,
                    title: folderTitle,
                    description: description ?? "",
                    path: currentPath,
                    published: isPublishedFlag,
                    children: mappedChildren
                )
            )
        }

        let resolvedId = chapterId?.value ?? id?.value ?? 0
        guard resolvedId > 0 else { return nil }
        return .chapter(
            SubjectTreeNode.ChapterNode(
                id: "chapter_\(resolvedId)",
                chapterId: resolvedId,
                title: resolvedTitle ?? "Chapter \(resolvedId)",
                description: description ?? "",
                published: isPublishedFlag,
                lessonCount: lessonCount,
                orderIndex: orderIndex ?? index
            )
        )
    }
}

enum OutlineTreeHelper {
    static func filterPublishedTree(_ nodes: [SubjectTreeNode], includeUnpublished: Bool = false) -> [SubjectTreeNode] {
        var result: [SubjectTreeNode] = []
        for node in nodes {
            guard includeUnpublished || node.published else { continue }
            switch node {
            case .chapter:
                result.append(node)
            case .folder(let folder):
                let filteredChildren = filterPublishedTree(folder.children, includeUnpublished: includeUnpublished)
                // Preserve folders if unpublished are included or if children are non-empty;
                // if server explicitly sends an empty published folder keep it only if it had no unpublished-filtered children.
                if !filteredChildren.isEmpty || folder.children.isEmpty {
                    result.append(
                        .folder(
                            SubjectTreeNode.FolderNode(
                                id: folder.id,
                                title: folder.title,
                                description: folder.description,
                                path: folder.path,
                                published: folder.published,
                                children: filteredChildren
                            )
                        )
                    )
                }
            }
        }
        return result
    }

    static func buildLegacyChapterTree(chapters: [Chapter], includeUnpublished: Bool = false) -> [SubjectTreeNode] {
        let visible = includeUnpublished ? chapters : chapters.filter { $0.published }
        final class MutableFolder {
            let id: String
            let title: String
            let path: [String]
            var subfolders: [String: MutableFolder] = [:]
            var order: [EitherItem] = []

            init(id: String, title: String, path: [String]) {
                self.id = id
                self.title = title
                self.path = path
            }
        }
        enum EitherItem {
            case folder(MutableFolder)
            case chapter(SubjectTreeNode.ChapterNode)
        }

        let root = MutableFolder(id: "root", title: "", path: [])
        for (idx, chapter) in visible.enumerated() {
            let segments: [String] = {
                let cleaned = chapter.sectionPath.compactMap { $0.nonEmpty }
                if !cleaned.isEmpty { return cleaned }
                if let st = chapter.sectionTitle?.nonEmpty { return [st] }
                return []
            }()

            var current = root
            var builtPath: [String] = []
            for segment in segments {
                builtPath.append(segment)
                if let existing = current.subfolders[segment] {
                    current = existing
                } else {
                    let created = MutableFolder(
                        id: "legacy_\(builtPath.joined(separator: "/"))",
                        title: segment,
                        path: builtPath
                    )
                    current.subfolders[segment] = created
                    current.order.append(.folder(created))
                    current = created
                }
            }

            current.order.append(
                .chapter(
                    SubjectTreeNode.ChapterNode(
                        id: "chapter_\(chapter.id)",
                        chapterId: chapter.id,
                        title: chapter.title,
                        description: chapter.description,
                        published: chapter.published,
                        lessonCount: chapter.lessonCount,
                        orderIndex: idx
                    )
                )
            )
        }

        func materialize(_ folder: MutableFolder) -> [SubjectTreeNode] {
            folder.order.map { item in
                switch item {
                case .folder(let sub):
                    return .folder(
                        SubjectTreeNode.FolderNode(
                            id: sub.id,
                            title: sub.title,
                            description: "",
                            path: sub.path,
                            published: true,
                            children: materialize(sub)
                        )
                    )
                case .chapter(let ch):
                    return .chapter(ch)
                }
            }
        }

        return materialize(root)
    }

    /// Uses `outline` as the single source of truth whenever provided (`hasOutline == true`, including empty `[]`).
    /// Falls back to flat `chapters` ONLY when `outline` is absent (`hasOutline == false`).
    static func resolveSubjectTree(subject: Subject, includeUnpublished: Bool = false) -> [SubjectTreeNode] {
        if subject.hasOutline {
            return filterPublishedTree(subject.outline, includeUnpublished: includeUnpublished)
        }
        return buildLegacyChapterTree(chapters: subject.chapters, includeUnpublished: includeUnpublished)
    }

    static func resolveCourseDirectTree(structure: CourseStructure, includeUnpublished: Bool = false) -> [SubjectTreeNode] {
        if structure.hasDirectOutline {
            return filterPublishedTree(structure.directOutline, includeUnpublished: includeUnpublished)
        }
        return buildLegacyChapterTree(chapters: structure.directChapters, includeUnpublished: includeUnpublished)
    }

    static func countTreeLessons(_ nodes: [SubjectTreeNode]) -> Int? {
        var total = 0
        var hasKnown = false
        for node in nodes {
            switch node {
            case .chapter(let ch):
                if let count = ch.lessonCount {
                    total += count
                    hasKnown = true
                }
            case .folder(let folder):
                if let childCount = countTreeLessons(folder.children) {
                    total += childCount
                    hasKnown = true
                }
            }
        }
        return hasKnown ? total : nil
    }

    static func countTreeGroups(_ nodes: [SubjectTreeNode]) -> Int {
        var total = 0
        for node in nodes {
            switch node {
            case .chapter:
                total += 1
            case .folder(let folder):
                total += countTreeGroups(folder.children)
            }
        }
        return total
    }

    static func resolveSubjectLessonCount(_ subject: Subject) -> Int? {
        if let explicit = subject.lessonCount { return explicit }
        let tree = resolveSubjectTree(subject: subject)
        if let treeCount = countTreeLessons(tree) { return treeCount }
        let chapterCounts = subject.chapters.filter { $0.published }.compactMap(\.lessonCount)
        return chapterCounts.isEmpty ? nil : chapterCounts.reduce(0, +)
    }
}

struct Subject: Identifiable, Hashable, Codable {
    let id: Int64
    let courseId: Int64
    let title: String
    let description: String
    let orderIndex: Int
    let chapterCount: Int?
    let lessonCount: Int?
    let chapters: [Chapter]
    let hasOutline: Bool
    let outline: [SubjectTreeNode]

    init(
        id: Int64,
        courseId: Int64,
        title: String,
        description: String,
        orderIndex: Int,
        chapterCount: Int?,
        lessonCount: Int?,
        chapters: [Chapter] = [],
        hasOutline: Bool = false,
        outline: [SubjectTreeNode] = []
    ) {
        self.id = id
        self.courseId = courseId
        self.title = title
        self.description = description
        self.orderIndex = orderIndex
        self.chapterCount = chapterCount
        self.lessonCount = lessonCount
        self.chapters = chapters
        self.hasOutline = hasOutline
        self.outline = outline
    }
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
    let chapters: [ChapterDTO]?
    let outline: [OutlineNodeDTO]?

    enum CodingKeys: String, CodingKey {
        case id, title, name, description, chapters, outline
        case courseId = "course_id"
        case orderIndex = "order_index"
        case chapterCount = "chapter_count"
        case lessonCount = "lesson_count"
    }

    func toDomain(fallbackCourseId: Int64) -> Subject? {
        guard let id = id?.value, id > 0 else { return nil }
        let nestedChapters = (chapters ?? []).compactMap { $0.toDomain(fallbackSubjectId: id) }
        let hasOutline = outline != nil
        let mappedOutline = (outline ?? []).enumerated().compactMap { idx, dto in
            dto.toDomain(index: idx)
        }
        return Subject(
            id: id,
            courseId: courseId?.value ?? fallbackCourseId,
            title: title?.nonEmpty ?? name?.nonEmpty ?? "Subject \(id)",
            description: description ?? "",
            orderIndex: orderIndex ?? 0,
            chapterCount: chapterCount ?? (nestedChapters.isEmpty ? nil : nestedChapters.count),
            lessonCount: lessonCount,
            chapters: nestedChapters,
            hasOutline: hasOutline,
            outline: mappedOutline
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
    let published: Bool
    let sectionPath: [String]
    let sectionTitle: String?

    init(
        id: Int64,
        subjectId: Int64,
        title: String,
        description: String,
        orderIndex: Int,
        lessonCount: Int?,
        published: Bool = true,
        sectionPath: [String] = [],
        sectionTitle: String? = nil
    ) {
        self.id = id
        self.subjectId = subjectId
        self.title = title
        self.description = description
        self.orderIndex = orderIndex
        self.lessonCount = lessonCount
        self.published = published
        self.sectionPath = sectionPath
        self.sectionTitle = sectionTitle
    }
}

struct ChapterDTO: Decodable {
    let id: FlexibleInt64?
    let subjectId: FlexibleInt64?
    let title: String?
    let name: String?
    let description: String?
    let orderIndex: Int?
    let lessonCount: Int?
    let published: FlexibleBool?
    let isPublished: FlexibleBool?
    let sectionPath: [String]?
    let sectionTitle: String?

    enum CodingKeys: String, CodingKey {
        case id, title, name, description, published
        case subjectId = "subject_id"
        case orderIndex = "order_index"
        case lessonCount = "lesson_count"
        case isPublished = "is_published"
        case sectionPath = "section_path"
        case sectionTitle = "section_title"
    }

    func toDomain(fallbackSubjectId: Int64) -> Chapter? {
        guard let id = id?.value, id > 0 else { return nil }
        let cleanedPath = (sectionPath ?? []).compactMap { $0.nonEmpty }
        return Chapter(
            id: id,
            subjectId: subjectId?.value ?? fallbackSubjectId,
            title: title?.nonEmpty ?? name?.nonEmpty ?? "Chapter \(id)",
            description: description ?? "",
            orderIndex: orderIndex ?? 0,
            lessonCount: lessonCount,
            published: (published?.value ?? isPublished?.value) ?? true,
            sectionPath: cleanedPath,
            sectionTitle: sectionTitle?.nonEmpty
        )
    }
}

struct SubjectOutlineResult: Equatable {
    let chapters: [Chapter]
    let hasOutline: Bool
    let outline: [SubjectTreeNode]
}

struct ChaptersResponseDTO: Decodable {
    let success: FlexibleBool?
    let chapters: [ChapterDTO]?
    let outline: [OutlineNodeDTO]?

    func toOutlineResult(fallbackSubjectId: Int64) -> SubjectOutlineResult {
        let mappedChapters = (chapters ?? []).compactMap { $0.toDomain(fallbackSubjectId: fallbackSubjectId) }
        let hasOutline = outline != nil
        let mappedOutline = (outline ?? []).enumerated().compactMap { idx, dto in
            dto.toDomain(index: idx)
        }
        return SubjectOutlineResult(chapters: mappedChapters, hasOutline: hasOutline, outline: mappedOutline)
    }
}

struct StudyDocument: Identifiable, Hashable, Codable {
    let id: String
    let lessonId: Int64?
    let title: String
    let type: String
    let summary: String
}

struct NextLessonRef: Identifiable, Hashable, Codable {
    let id: Int64
    let title: String
    let chapterId: Int64?
    let courseId: Int64?
}

struct NextLessonRefDTO: Decodable {
    let id: FlexibleInt64?
    let title: String?
    let name: String?
    let chapterId: FlexibleInt64?
    let courseId: FlexibleInt64?

    enum CodingKeys: String, CodingKey {
        case id, title, name
        case chapterId = "chapter_id"
        case courseId = "course_id"
    }

    func toDomain(fallbackCourseId: Int64) -> NextLessonRef? {
        guard let id = id?.value, id > 0 else { return nil }
        return NextLessonRef(
            id: id,
            title: title?.nonEmpty ?? name?.nonEmpty ?? "Lesson \(id)",
            chapterId: chapterId?.value,
            courseId: courseId?.value ?? (fallbackCourseId > 0 ? fallbackCourseId : nil)
        )
    }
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
    let subjectId: Int64?
    let subjectTitle: String?
    let chapterTitle: String?
    let nextLesson: NextLessonRef?
    var playlist: [NextLessonRef]? = nil

    init(
        id: Int64,
        chapterId: Int64,
        courseId: Int64,
        title: String,
        description: String,
        durationSeconds: Int64,
        orderIndex: Int,
        lessonType: String?,
        hasVideo: Bool,
        documents: [StudyDocument],
        subjectId: Int64? = nil,
        subjectTitle: String? = nil,
        chapterTitle: String? = nil,
        nextLesson: NextLessonRef? = nil
    ) {
        self.id = id
        self.chapterId = chapterId
        self.courseId = courseId
        self.title = title
        self.description = description
        self.durationSeconds = durationSeconds
        self.orderIndex = orderIndex
        self.lessonType = lessonType
        self.hasVideo = hasVideo
        self.documents = documents
        self.subjectId = subjectId
        self.subjectTitle = subjectTitle
        self.chapterTitle = chapterTitle
        self.nextLesson = nextLesson
    }

    var isPlayableVideo: Bool {
        lessonType?.lowercased() == "video" || hasVideo
    }

    var isUnassignedToChapter: Bool {
        chapterId <= 0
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
    let subjectId: FlexibleInt64?
    let subjectTitle: String?
    let chapterTitle: String?
    let nextLesson: NextLessonRefDTO?

    enum CodingKeys: String, CodingKey {
        case id, title, name, description
        case chapterId = "chapter_id"
        case courseId = "course_id"
        case durationSeconds = "duration_seconds"
        case orderIndex = "order_index"
        case lessonType = "lesson_type"
        case hasVideo = "has_video"
        case subjectId = "subject_id"
        case subjectTitle = "subject_title"
        case chapterTitle = "chapter_title"
        case nextLesson = "next_lesson"
    }

    func toDomain(fallbackChapterId: Int64, fallbackCourseId: Int64, nextLessonOverride: NextLessonRef? = nil) -> VideoLesson? {
        guard let id = id?.value, id > 0 else { return nil }
        let resolvedCourseId = courseId?.value ?? fallbackCourseId
        return VideoLesson(
            id: id,
            chapterId: chapterId?.value ?? fallbackChapterId,
            courseId: resolvedCourseId,
            title: title?.nonEmpty ?? name?.nonEmpty ?? "Lesson \(id)",
            description: description ?? "",
            durationSeconds: durationSeconds?.value ?? 0,
            orderIndex: orderIndex ?? 0,
            lessonType: lessonType,
            hasVideo: hasVideo?.value ?? true,
            documents: [],
            subjectId: subjectId?.value,
            subjectTitle: subjectTitle?.nonEmpty,
            chapterTitle: chapterTitle?.nonEmpty,
            nextLesson: nextLessonOverride ?? nextLesson?.toDomain(fallbackCourseId: resolvedCourseId)
        )
    }
}

struct LessonsResponseDTO: Decodable {
    let success: FlexibleBool?
    let lessons: [LessonDTO]?
}

struct CourseStructure: Equatable {
    let course: Course?
    let subjects: [Subject]
    let directChapters: [Chapter]
    let hasDirectOutline: Bool
    let directOutline: [SubjectTreeNode]
    let unassignedLessonsCount: Int?
    let hasUnassignedLessons: Bool
    let allLessonsCount: Int?

    init(
        course: Course?,
        subjects: [Subject],
        directChapters: [Chapter],
        hasDirectOutline: Bool = false,
        directOutline: [SubjectTreeNode] = [],
        unassignedLessonsCount: Int?,
        hasUnassignedLessons: Bool,
        allLessonsCount: Int?
    ) {
        self.course = course
        self.subjects = subjects
        self.directChapters = directChapters
        self.hasDirectOutline = hasDirectOutline
        self.directOutline = directOutline
        self.unassignedLessonsCount = unassignedLessonsCount
        self.hasUnassignedLessons = hasUnassignedLessons
        self.allLessonsCount = allLessonsCount
    }
}

struct CourseStructureResponseDTO: Decodable {
    let success: FlexibleBool?
    let course: CourseDTO?
    let subjects: [SubjectDTO]?
    let chapters: [ChapterDTO]?
    let directChapters: [ChapterDTO]?
    let outline: [OutlineNodeDTO]?
    let unassignedLessonsCount: Int?
    let hasUnassignedLessons: FlexibleBool?
    let allLessonsCount: Int?
    let unassignedLessons: [LessonDTO]?

    enum CodingKeys: String, CodingKey {
        case success, course, subjects, chapters, outline
        case directChapters = "direct_chapters"
        case unassignedLessonsCount = "unassigned_lessons_count"
        case hasUnassignedLessons = "has_unassigned_lessons"
        case allLessonsCount = "all_lessons_count"
        case unassignedLessons = "unassigned_lessons"
    }

    func toDomain(fallbackCourseId: Int64) -> CourseStructure {
        let resolvedCourseId = course?.id?.value ?? fallbackCourseId
        let mappedSubjects = (subjects ?? []).compactMap { $0.toDomain(fallbackCourseId: resolvedCourseId) }
        let mappedDirectChapters = ((directChapters ?? chapters) ?? []).compactMap {
            $0.toDomain(fallbackSubjectId: 0)
        }
        let hasDirectOutline = outline != nil
        let mappedDirectOutline = (outline ?? []).enumerated().compactMap { idx, dto in
            dto.toDomain(index: idx)
        }
        let resolvedUnassignedCount = unassignedLessonsCount ?? unassignedLessons?.count
        let hasUnassigned = (hasUnassignedLessons?.value == true)
            || ((resolvedUnassignedCount ?? 0) > 0)
            || (unassignedLessons?.isEmpty == false)
        return CourseStructure(
            course: course?.toDomain(),
            subjects: mappedSubjects,
            directChapters: mappedDirectChapters,
            hasDirectOutline: hasDirectOutline,
            directOutline: mappedDirectOutline,
            unassignedLessonsCount: resolvedUnassignedCount,
            hasUnassignedLessons: hasUnassigned,
            allLessonsCount: allLessonsCount
        )
    }
}

struct CourseLessonsPage: Equatable {
    let lessons: [VideoLesson]
    let offset: Int
    let total: Int?
    let hasMore: Bool
    let nextOffset: Int?
}

struct CourseLessonsResponseDTO: Decodable {
    let success: FlexibleBool?
    let lessons: [LessonDTO]?
    let offset: Int?
    let limit: Int?
    let total: Int?
    let hasMore: FlexibleBool?
    let nextOffset: Int?

    enum CodingKeys: String, CodingKey {
        case success, lessons, offset, limit, total
        case hasMore = "has_more"
        case nextOffset = "next_offset"
    }

    func toDomain(fallbackCourseId: Int64, requestedOffset: Int) -> CourseLessonsPage {
        let resolvedOffset = offset ?? requestedOffset
        let mapped = (lessons ?? []).compactMap {
            $0.toDomain(fallbackChapterId: 0, fallbackCourseId: fallbackCourseId)
        }
        let computedHasMore: Bool = {
            if let explicit = hasMore?.value { return explicit }
            if let nextOffset { return nextOffset > resolvedOffset && !mapped.isEmpty }
            if let total { return (resolvedOffset + mapped.count) < total }
            return false
        }()
        let resolvedNext = nextOffset ?? (computedHasMore ? resolvedOffset + mapped.count : nil)
        return CourseLessonsPage(
            lessons: mapped,
            offset: resolvedOffset,
            total: total,
            hasMore: computedHasMore,
            nextOffset: resolvedNext
        )
    }
}

struct LessonDetailResponseDTO: Decodable {
    let success: FlexibleBool?
    let lesson: LessonDTO?
    let isBookmarked: FlexibleBool?
    let nextLesson: NextLessonRefDTO?
    let playlist: [NextLessonRefDTO]?

    enum CodingKeys: String, CodingKey {
        case success, lesson, playlist
        case isBookmarked = "is_bookmarked"
        case nextLesson = "next_lesson"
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
    let retryAfterSecondsAlt: Int?
    let code: String?
    let error: String?
    let message: String?

    var resolvedRetryAfterSeconds: Int? {
        retryAfterSecondsAlt ?? retryAfterSeconds
    }

    enum CodingKeys: String, CodingKey {
        case success, status, url, headers, phase, code, error, message
        case expiresAt = "expires_at"
        case mediaId = "media_id"
        case deliverySource = "delivery_source"
        case progressPercent = "progress_percent"
        case downloadProgress = "download_progress"
        case uploadProgress = "upload_progress"
        case retryAfterSeconds = "retry_after"
        case retryAfterSecondsAlt = "retry_after_seconds"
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
        case "local": return "Source: Local"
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
