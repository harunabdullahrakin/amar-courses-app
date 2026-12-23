import Foundation

enum APIError: LocalizedError {
    case unauthorized(String)
    case forbidden(String)
    case invalidResponse(String)
    case serverError(Int, String)
    case network(String)

    var errorDescription: String? {
        switch self {
        case .unauthorized(let msg),
             .forbidden(let msg),
             .invalidResponse(let msg),
             .serverError(_, let msg),
             .network(let msg):
            return msg
        }
    }
}

enum APIConfig {
    static let stagingWorkerHost = "course-platform-api-media-staging.harunabdullahrakin.workers.dev"
    static let productionWorkerHost = "course-platform-api.harunabdullahrakin.workers.dev"
    static let mediaHost = "scholar.zone.id"

    static var useStagingWorker: Bool {
        let raw = Bundle.main.object(forInfoDictionaryKey: "AMAR_USE_STAGING_WORKER") as? String ?? "YES"
        return raw.uppercased() == "YES" || raw.lowercased() == "true" || raw == "1"
    }

    static var workerHost: String {
        useStagingWorker ? stagingWorkerHost : productionWorkerHost
    }

    static var baseURL: URL {
        URL(string: "https://\(workerHost)/")!
    }

    /// Ensures the Worker session bearer token is NEVER sent to the media host or any non-Worker host.
    static func shouldAttachWorkerSessionToken(to url: URL) -> Bool {
        guard url.scheme?.lowercased() == "https",
              let host = url.host?.lowercased() else {
            return false
        }
        return host == workerHost.lowercased() && host != mediaHost.lowercased()
    }

    /// Validates that a media stream URL is strictly HTTPS on the approved media host (`scholar.zone.id`)
    /// with a valid Bearer playback token.
    static func validateAuthorizedMediaStream(urlString: String?, headers: [String: String]?) -> (URL, [String: String])? {
        guard let trimmed = urlString?.trimmingCharacters(in: .whitespacesAndNewlines),
              let url = URL(string: trimmed),
              url.scheme?.lowercased() == "https",
              url.host?.lowercased() == mediaHost.lowercased(),
              (url.port == nil || url.port == 443),
              url.user == nil, url.password == nil else {
            return nil
        }

        guard let authPair = headers?.first(where: { $0.key.caseInsensitiveCompare("Authorization") == .orderedSame }),
              authPair.value.hasPrefix("Bearer "),
              authPair.value.count > "Bearer ".count else {
            return nil
        }

        return (url, ["Authorization": authPair.value])
    }
}

final class APIClient {
    static let shared = APIClient()

    private let session: URLSession
    private let decoder: JSONDecoder
    private let encoder: JSONEncoder

    var sessionTokenProvider: (() -> String?)?
    var onUnauthorized: (() -> Void)?

    init(session: URLSession? = nil) {
        if let custom = session {
            self.session = custom
        } else {
            let config = URLSessionConfiguration.default
            config.timeoutIntervalForRequest = 25
            config.timeoutIntervalForResource = 60
            self.session = URLSession(configuration: config)
        }
        self.decoder = JSONDecoder()
        self.encoder = JSONEncoder()
    }

    private func buildRequest(
        path: String,
        queryItems: [URLQueryItem] = [],
        method: String = "GET",
        body: Data? = nil,
        attachAuth: Bool = true
    ) -> URLRequest {
        let cleanPath = path.hasPrefix("/") ? String(path.dropFirst()) : path
        let baseUrl = APIConfig.baseURL.appendingPathComponent(cleanPath)
        let url: URL
        if !queryItems.isEmpty,
           var components = URLComponents(url: baseUrl, resolvingAgainstBaseURL: false) {
            components.queryItems = queryItems
            url = components.url ?? baseUrl
        } else {
            url = baseUrl
        }
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        if body != nil {
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = body
        }
        if attachAuth,
           APIConfig.shouldAttachWorkerSessionToken(to: url),
           let token = sessionTokenProvider?(),
           !token.isEmpty {
            req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        return req
    }

    private func perform<T: Decodable>(_ request: URLRequest) async throws -> T {
        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await session.data(for: request)
        } catch {
            throw APIError.network(error.localizedDescription)
        }

        guard let http = response as? HTTPURLResponse else {
            throw APIError.invalidResponse("Unexpected response from server.")
        }

        if http.statusCode == 401 {
            if request.value(forHTTPHeaderField: "Authorization") != nil {
                onUnauthorized?()
            }
            throw APIError.unauthorized("Session expired. Please sign in again.")
        }

        if http.statusCode == 403 {
            let msg = extractErrorMessage(from: data) ?? "Access denied or expired for this account."
            throw APIError.forbidden(msg)
        }

        guard (200...299).contains(http.statusCode) else {
            let fallbackMsg = extractErrorMessage(from: data) ?? "Server returned status \(http.statusCode)."
            throw APIError.serverError(http.statusCode, fallbackMsg)
        }

        do {
            return try decoder.decode(T.self, from: data)
        } catch {
            throw APIError.invalidResponse("Could not parse server response: \(error.localizedDescription)")
        }
    }

    func fetchLectureResources(lessonId: Int64) async throws -> LectureResources {
        try await perform(buildRequest(path: "api/lessons/\(lessonId)/materials"))
    }

    func readLecturePDF(lessonId: Int64, documentId: String) async throws -> Data {
        guard documentId.range(of: "^[0-9]{1,15}$", options: .regularExpression) != nil else {
            throw APIError.invalidResponse("Lecture sheet unavailable.")
        }
        let request = buildRequest(path: "api/lessons/\(lessonId)/materials/\(documentId)")
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200,
              http.mimeType == "application/pdf", data.count <= 50 * 1024 * 1024 else {
            throw APIError.invalidResponse("Lecture sheet unavailable.")
        }
        return data
    }

    private func extractErrorMessage(from data: Data) -> String? {
        guard let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        return (obj["error"] as? String)?.nonEmpty ?? (obj["message"] as? String)?.nonEmpty
    }

    // MARK: - Auth

    func authenticateWithGoogle(idToken: String) async throws -> AuthSession {
        let body = try encoder.encode(GoogleAuthRequestDTO(idToken: idToken))
        let req = buildRequest(path: "api/auth/google", method: "POST", body: body, attachAuth: false)
        let dto: GoogleAuthResponseDTO = try await perform(req)
        guard dto.success?.value == true, let token = dto.token?.nonEmpty, let user = dto.user?.toDomain() else {
            throw APIError.unauthorized(dto.error ?? dto.message ?? "AmarStudy could not verify this Google sign-in.")
        }
        return AuthSession(token: token, expiresAt: dto.expiresAt, user: user)
    }

    func fetchMe(overrideToken: String? = nil) async throws -> User {
        var req = buildRequest(path: "api/auth/me", method: "GET", attachAuth: overrideToken == nil)
        if let token = overrideToken?.nonEmpty, let url = req.url, APIConfig.shouldAttachWorkerSessionToken(to: url) {
            req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        let dto: MeResponseDTO = try await perform(req)
        guard let user = dto.toDomainUser() else {
            throw APIError.unauthorized("Invalid session response from server.")
        }
        return user
    }

    func logout() async {
        let req = buildRequest(path: "api/auth/logout", method: "POST", attachAuth: true)
        _ = try? await session.data(for: req)
    }

    // MARK: - Catalog & Providers

    func fetchCatalogStructure() async throws -> CatalogStructure {
        let req = buildRequest(path: "api/catalog/structure", attachAuth: false)
        let dto: CatalogStructureResponseDTO = try await perform(req)
        return dto.toDomain()
    }

    func fetchUnifiedCatalogStructure() async throws -> CatalogStructure {
        do {
            let providers = try await fetchProviders()
            if providers.isEmpty {
                return try await fetchCatalogStructure()
            }
            let coursesByIndex: [Int: [Course]] = await withTaskGroup(of: (Int, [Course]).self) { group in
                for (idx, provider) in providers.enumerated() {
                    group.addTask { [weak self] in
                        guard let self else { return (idx, provider.courses) }
                        let fetched = (try? await self.fetchProviderCourses(slug: provider.slug)) ?? provider.courses
                        return (idx, fetched)
                    }
                }
                var map: [Int: [Course]] = [:]
                for await (idx, courses) in group {
                    map[idx] = courses
                }
                return map
            }

            let hydratedProviders: [ProviderCategory] = providers.enumerated().map { idx, provider in
                let courses = coursesByIndex[idx] ?? provider.courses
                return ProviderCategory(
                    id: provider.id,
                    slug: provider.slug,
                    name: provider.name,
                    banglaName: provider.banglaName,
                    tagline: provider.tagline,
                    logoUrl: provider.logoUrl,
                    courseCount: provider.courseCount ?? courses.count,
                    sortOrder: provider.sortOrder,
                    courses: courses
                )
            }
            return CatalogStructure(providers: hydratedProviders, unassignedCourses: [], isFromOfflineCache: false)
        } catch {
            return try await fetchCatalogStructure()
        }
    }

    func fetchProviders() async throws -> [ProviderCategory] {
        let req = buildRequest(path: "api/providers", attachAuth: false)
        let dto: ProvidersResponseDTO = try await perform(req)
        return (dto.providers ?? []).compactMap { $0.toDomain() }
    }

    func fetchProviderCourses(slug: String) async throws -> [Course] {
        let encoded = slug.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? slug
        let req = buildRequest(path: "api/providers/\(encoded)/courses", attachAuth: false)
        let dto: CoursesListResponseDTO = try await perform(req)
        return (dto.courses ?? []).compactMap { $0.toDomain() }
    }

    func fetchPublicCourses() async throws -> [Course] {
        let req = buildRequest(path: "api/courses", attachAuth: false)
        let dto: CoursesListResponseDTO = try await perform(req)
        return (dto.courses ?? []).compactMap { $0.toDomain() }
    }

    func fetchCourseDetails(courseId: Int64) async throws -> (Course, Bool) {
        let req = buildRequest(path: "api/courses/\(courseId)", attachAuth: true)
        let dto: CourseDetailsResponseDTO = try await perform(req)
        guard let course = dto.course?.toDomain() else {
            throw APIError.invalidResponse("Course details unavailable.")
        }
        let enrolled = (dto.enrolled?.value ?? false) || (dto.isEnrolled?.value ?? false)
        return (course, enrolled)
    }

    func fetchMyCourses() async throws -> [EnrolledCourse] {
        let req = buildRequest(path: "api/my-courses", attachAuth: true)
        let dto: MyCoursesResponseDTO = try await perform(req)
        return (dto.courses ?? []).compactMap { $0.toDomain() }
    }

    // MARK: - Curriculum

    func fetchCourseStructure(courseId: Int64) async throws -> CourseStructure {
        let req = buildRequest(path: "api/courses/\(courseId)/structure", attachAuth: true)
        let dto: CourseStructureResponseDTO = try await perform(req)
        return dto.toDomain(fallbackCourseId: courseId)
    }

    func fetchCourseLessons(courseId: Int64, offset: Int = 0, unassigned: Bool = false) async throws -> CourseLessonsPage {
        var queryItems = [URLQueryItem(name: "offset", value: "\(max(0, offset))")]
        if unassigned {
            queryItems.append(URLQueryItem(name: "unassigned", value: "1"))
        }
        let req = buildRequest(
            path: "api/courses/\(courseId)/lessons",
            queryItems: queryItems,
            attachAuth: true
        )
        let dto: CourseLessonsResponseDTO = try await perform(req)
        return dto.toDomain(fallbackCourseId: courseId, requestedOffset: max(0, offset))
    }

    func fetchSubjects(courseId: Int64) async throws -> [Subject] {
        let req = buildRequest(path: "api/courses/\(courseId)/subjects", attachAuth: true)
        let dto: SubjectsResponseDTO = try await perform(req)
        return (dto.subjects ?? []).compactMap { $0.toDomain(fallbackCourseId: courseId) }
    }

    func fetchChapters(subjectId: Int64) async throws -> [Chapter] {
        let result = try await fetchSubjectOutline(subjectId: subjectId)
        return result.chapters
    }

    func fetchSubjectOutline(subjectId: Int64) async throws -> SubjectOutlineResult {
        let req = buildRequest(path: "api/subjects/\(subjectId)/chapters", attachAuth: true)
        let dto: ChaptersResponseDTO = try await perform(req)
        return dto.toOutlineResult(fallbackSubjectId: subjectId)
    }

    func fetchLessons(chapterId: Int64, courseId: Int64) async throws -> [VideoLesson] {
        let req = buildRequest(path: "api/chapters/\(chapterId)/lessons", attachAuth: true)
        let dto: LessonsResponseDTO = try await perform(req)
        return (dto.lessons ?? []).compactMap { $0.toDomain(fallbackChapterId: chapterId, fallbackCourseId: courseId) }
    }

    func tutorAppTicket() async throws -> String {
        struct Reply: Decodable { let ticket: String }
        let reply: Reply = try await perform(buildRequest(path: "api/tutor/app-ticket", method: "POST"))
        return reply.ticket
    }

    func askTutor(prompt: String, history: [[String:String]], attachment: [String:String]?) async throws -> StructuredTutorAnswer {
        struct Reply: Decodable { let answer: StructuredTutorAnswer }
        var payload: [String: Any] = ["prompt": prompt, "history": history]
        if let attachment { payload["attachment"] = attachment }
        let data = try JSONSerialization.data(withJSONObject: payload)
        let reply: Reply = try await perform(buildRequest(path: "api/tutor/chat", method: "POST", body: data))
        return reply.answer
    }

    func udvashOriginAvailable(lessonId: Int64) async -> Bool {
        struct Materials: Decodable { let udvash_origin_available: Bool? }
        let request = buildRequest(path: "api/lessons/\(lessonId)/materials")
        let materials: Materials? = try? await perform(request)
        return materials?.udvash_origin_available == true
    }

    func fetchYouTubeEmbed(lessonId: Int64) async throws -> URL? {
        struct Materials: Decodable { let youtube_available: Bool? }
        struct Embed: Decodable { let embed_url: String }
        guard lessonId > 0 else { return nil }
        let path = "/api/lessons/\(lessonId)"
        let materials: Materials = try await perform(buildRequest(path: path + "/materials"))
        guard materials.youtube_available == true else { return nil }
        let embed: Embed = try await perform(buildRequest(path: path + "/youtube"))
        guard embed.embed_url.range(of: #"^https://www[.]youtube-nocookie[.]com/embed/[A-Za-z0-9_-]{11}$"#,
                                   options: .regularExpression) != nil else { return nil }
        return URL(string: embed.embed_url)
    }

    func fetchLessonDetail(lessonId: Int64, chapterId: Int64, courseId: Int64) async throws -> (VideoLesson, Bool) {
        let req = buildRequest(path: "api/lessons/\(lessonId)", attachAuth: true)
        let dto: LessonDetailResponseDTO = try await perform(req)
        let topLevelNext = dto.nextLesson?.toDomain(fallbackCourseId: courseId)
        guard var lesson = dto.lesson?.toDomain(
            fallbackChapterId: chapterId,
            fallbackCourseId: courseId,
            nextLessonOverride: topLevelNext
        ) else {
            throw APIError.invalidResponse("Lesson details unavailable.")
        }
        lesson.playlist = dto.playlist?.compactMap { $0.toDomain(fallbackCourseId: courseId) }
        return (lesson, dto.isBookmarked?.value ?? false)
    }

    // MARK: - Bookmarks (Strict Validation, No Invented IDs)

    func fetchLessonBookmarks() async throws -> [LessonBookmark] {
        let req = buildRequest(path: "api/bookmarks", attachAuth: true)
        let dto: BookmarksResponseDTO = try await perform(req)
        if dto.success?.value == false {
            throw APIError.serverError(400, dto.error ?? dto.message ?? "Could not load bookmarks.")
        }
        let rawItems = dto.allRawItems
        var parsed: [LessonBookmark] = []
        for item in rawItems {
            guard let domain = item.toDomainOrNil() else {
                throw APIError.invalidResponse("Received a bookmark record without a valid lesson ID from server.")
            }
            parsed.append(domain)
        }
        return parsed
    }

    func addLessonBookmark(lessonId: Int64) async throws {
        let body = try encoder.encode(BookmarkLessonRequestDTO(lessonId: lessonId))
        let req = buildRequest(path: "api/bookmarks", method: "POST", body: body, attachAuth: true)
        let dto: BookmarkMutationResponseDTO = try await perform(req)
        if dto.success?.value == false {
            throw APIError.serverError(400, dto.error ?? dto.message ?? "Could not add bookmark.")
        }
    }

    func removeLessonBookmark(lessonId: Int64) async throws {
        let req = buildRequest(path: "api/bookmarks/\(lessonId)", method: "DELETE", attachAuth: true)
        let dto: BookmarkMutationResponseDTO = try await perform(req)
        if dto.success?.value == false {
            throw APIError.serverError(400, dto.error ?? dto.message ?? "Could not remove bookmark.")
        }
    }

    // MARK: - Watch Progress & Continue Watching

    func updateWatchProgress(lessonId: Int64, positionSeconds: Int64, durationSeconds: Int64, completed: Bool) async {
        let payload = WatchProgressRequestDTO(
            lessonId: lessonId,
            positionSeconds: max(0, positionSeconds),
            durationSeconds: max(0, durationSeconds),
            completed: completed
        )
        guard let body = try? encoder.encode(payload) else { return }
        let req = buildRequest(path: "api/progress", method: "POST", body: body, attachAuth: true)
        _ = try? await session.data(for: req)
    }

    func fetchContinueWatching() async throws -> [WatchProgress] {
        let req = buildRequest(path: "api/continue-watching", attachAuth: true)
        let dto: ContinueWatchingResponseDTO = try await perform(req)
        let items = dto.items ?? dto.lessons ?? []
        return items.compactMap { $0.toDomain() }
    }

    // MARK: - Shared Early-Streaming Playback Authorization

    func requestLessonPlayback(
        lessonId: Int64,
        lessonTitle: String,
        courseTitle: String,
        generation: Int,
        mode: String? = nil
    ) async -> PlaybackAuthorizationResult {
        let query = mode.map { [URLQueryItem(name: "mode", value: $0)] } ?? []
        let req = buildRequest(path: "api/lessons/\(lessonId)/play", queryItems: query, method: "POST", attachAuth: true)
        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await session.data(for: req)
        } catch {
            return .networkError("Network error while requesting playback authorization. Please check your connection.")
        }

        guard let http = response as? HTTPURLResponse else {
            return .networkError("Invalid server response.")
        }

        let body = try? decoder.decode(LessonPlayResponseDTO.self, from: data)

        switch http.statusCode {
        case 200:
            let normalizedStatus = body?.status?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if normalizedStatus == "failed" {
                return .failed(body?.error?.nonEmpty ?? body?.message?.nonEmpty ?? "Video preparation failed. Tap Retry to try again.")
            }
            guard let (streamURL, authHeaders) = APIConfig.validateAuthorizedMediaStream(urlString: body?.url, headers: body?.headers) else {
                return .unavailable(body?.error?.nonEmpty ?? body?.message?.nonEmpty ?? "Invalid stream URL or playback authorization.")
            }

            let isHls = streamURL.absoluteString.lowercased().contains(".m3u8")
            let playbackStatus = (normalizedStatus == "streamable" || normalizedStatus == "ready") ? normalizedStatus : nil
            let deliverySource = body?.deliverySource?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased().nonEmpty
                ?? (playbackStatus == "streamable" ? "origin" : (playbackStatus == "ready" ? "telegram" : nil))
            let phase = body?.phase?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased().nonEmpty
            let dlPct = (body?.downloadProgress ?? (phase == "downloading" ? body?.progressPercent : nil)).map { Int($0.rounded()) }
            let ulPct = (body?.uploadProgress ?? (phase == "uploading" ? body?.progressPercent : nil)).map { Int($0.rounded()) }

            return .ready(
                PlaybackMedia(
                    lessonId: lessonId,
                    title: lessonTitle,
                    subtitle: courseTitle,
                    streamUrl: streamURL,
                    headers: authHeaders,
                    expiresAt: body?.expiresAt,
                    isHls: isHls,
                    mediaId: body?.mediaId?.nonEmpty,
                    playbackStatus: playbackStatus,
                    deliverySource: deliverySource,
                    phase: phase,
                    downloadProgressPercent: dlPct.flatMap { (0...100).contains($0) ? $0 : nil },
                    uploadProgressPercent: ulPct.flatMap { (0...100).contains($0) ? $0 : nil },
                    authorizationGeneration: generation
                )
            )

        case 202:
            let headerRetry = http.value(forHTTPHeaderField: "Retry-After")
                .flatMap { Double($0.trimmingCharacters(in: .whitespacesAndNewlines)) }
                .map { Int($0.rounded()) }
            let retryAfter = min(max(headerRetry ?? body?.resolvedRetryAfterSeconds ?? 3, 1), 30)
            let phase = body?.phase?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let message: String
            switch phase {
            case "queued": message = "Video queued"
            case "resolving": message = "Resolving video source"
            case "downloading": message = "Downloading the video"
            case "uploading": message = "Finishing video preparation"
            case "verifying": message = "Verifying the saved video"
            case "downloaded", "ready": message = "Getting the video ready to play"
            default: message = body?.message?.nonEmpty ?? "Getting video ready"
            }
            let pct = (body?.progressPercent ?? body?.downloadProgress ?? body?.uploadProgress)
                .map { Int($0.rounded()) }
                .flatMap { (0...100).contains($0) ? $0 : nil }
            return .preparing(retryAfterSeconds: retryAfter, message: message, progressPercent: pct)

        case 401:
            onUnauthorized?()
            return .sessionExpired(body?.error?.nonEmpty ?? body?.message?.nonEmpty ?? "Session expired. Please sign in again.")

        case 403:
            return .accessDenied(body?.error?.nonEmpty ?? body?.message?.nonEmpty ?? "You do not have access to play this lesson.")

        case 404, 409:
            if body?.code?.caseInsensitiveCompare("MEDIA_NOT_LINKED") == .orderedSame {
                return .mediaNotLinked("This lesson has no video yet. Check back soon.")
            }
            return .unavailable(body?.error?.nonEmpty ?? "This lesson is unavailable for your account.")

        case 503:
            if body?.code?.caseInsensitiveCompare("MEDIA_SOURCE_UNAVAILABLE") == .orderedSame {
                return .mediaSourceUnavailable("Video source is temporarily offline. Try again in a few minutes.")
            }
            if body?.code?.caseInsensitiveCompare("MEDIA_UNAVAILABLE") == .orderedSame {
                return .networkError("The media server couldn’t prepare this video. Tap Retry to check again.")
            }
            if body?.status?.caseInsensitiveCompare("failed") == .orderedSame {
                return .failed(body?.error?.nonEmpty ?? "Video preparation failed. Tap Retry to try again.")
            }
            return .pendingIntegration(body?.error?.nonEmpty ?? "Playback is unavailable on this server.")

        default:
            return .networkError(body?.error?.nonEmpty ?? "Playback request failed (HTTP \(http.statusCode)).")
        }
    }

    // MARK: - Health Check

    func checkHealth() async -> HealthStatus {
        let start = Date()
        let req = buildRequest(path: "health", attachAuth: false)
        do {
            let (_, resp) = try await session.data(for: req)
            let latency = Int(Date().timeIntervalSince(start) * 1000)
            let ok = (resp as? HTTPURLResponse).map { (200...299).contains($0.statusCode) } ?? false
            return HealthStatus(isHealthy: ok, latencyMs: latency, statusText: ok ? "Online" : "Degraded")
        } catch {
            let latency = Int(Date().timeIntervalSince(start) * 1000)
            return HealthStatus(isHealthy: false, latencyMs: latency, statusText: "Offline")
        }
    }
}
