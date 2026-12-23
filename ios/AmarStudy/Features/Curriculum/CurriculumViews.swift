import SwiftUI

struct CourseDetailView: View {
    let courseId: Int64
    let initialTitle: String
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme

    @State private var course: Course?
    @State private var enrollment: EnrolledCourse?
    @State private var isEnrolled = false
    @State private var isAccessExpired = false
    @State private var structure: CourseStructure?
    @State private var selectedTab = 0
    @State private var isLoading = true
    @State private var errorMessage: String?
    @State private var structureErrorMessage: String?

    @State private var unassignedOnly = false
    @State private var allLessons: [VideoLesson] = []
    @State private var allLessonsTotal: Int?
    @State private var allLessonsHasMore = false
    @State private var allLessonsNextOffset: Int?
    @State private var allLessonsLoadedOnce = false
    @State private var isLoadingAllLessons = false
    @State private var isLoadingMoreLessons = false
    @State private var allLessonsError: String?

    private var subjects: [Subject] {
        structure?.subjects ?? []
    }

    private var directChapters: [Chapter] {
        structure?.directChapters ?? []
    }

    var body: some View {
        ScrollView(.vertical, showsIndicators: true) {
            VStack(alignment: .leading, spacing: 18) {
                CourseThumbnailView(urlString: course?.thumbnailUrl, height: 196)

                VStack(alignment: .leading, spacing: 8) {
                    HStack(alignment: .top) {
                        Text(course?.title ?? initialTitle)
                            .font(.title2.bold())
                        Spacer()
                        if let c = course {
                            Button {
                                appState.toggleCourseSaved(c)
                            } label: {
                                Image(systemName: appState.isCourseSaved(c.id) ? "bookmark.fill" : "bookmark")
                                    .font(.title3)
                                    .foregroundColor(AmarTheme.primary(for: scheme))
                                    .frame(width: 44, height: 44)
                            }
                        }
                    }

                    HStack(spacing: 8) {
                        if isAccessExpired {
                            Label(appState.strings.expiredLabel, systemImage: "clock.badge.exclamationmark")
                                .font(.caption.bold())
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(AmarTheme.roseError.opacity(0.14))
                                .foregroundColor(AmarTheme.roseError)
                                .clipShape(Capsule())
                        } else if isEnrolled || enrollment != nil {
                            Label(appState.strings.enrolledBadge, systemImage: "checkmark.seal.fill")
                                .font(.caption.bold())
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(AmarTheme.secondary(for: scheme).opacity(0.15))
                                .foregroundColor(AmarTheme.secondary(for: scheme))
                                .clipShape(Capsule())
                        } else if let c = course {
                            Text(c.formattedPriceBDT)
                                .font(.caption.bold())
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(AmarTheme.primary(for: scheme).opacity(0.14))
                                .foregroundColor(AmarTheme.primary(for: scheme))
                                .clipShape(Capsule())
                        }

                        NavigationLink {
                            AmarTutorView(courseContext: course?.title ?? initialTitle)
                        } label: {
                            Label("Ask Amar Tutor", systemImage: "sparkles")
                                .font(.caption.bold())
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(AmarTheme.primary(for: scheme))
                                .foregroundColor(.white)
                                .clipShape(Capsule())
                        }
                    }

                    if let exp = enrollment?.expiresAt, !exp.isEmpty {
                        Text("Access until \(exp.prefix(10))")
                            .font(.caption)
                            .foregroundColor(isAccessExpired ? AmarTheme.roseError : Color.secondary)
                    }
                }

                Picker("Course Section", selection: $selectedTab) {
                    Text(appState.strings.subjectsTitle).tag(0)
                    Text(appState.strings.allLessonsTitle).tag(1)
                    Text(appState.strings.overviewTitle).tag(2)
                }
                .pickerStyle(.segmented)

                if selectedTab == 0 {
                    subjectsTabContent
                } else if selectedTab == 1 {
                    allLessonsTabContent
                } else {
                    overviewTabContent
                }
            }
            .padding(16)
            .frame(maxWidth: 820)
            .frame(maxWidth: .infinity)
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationTitle(course?.title ?? initialTitle)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    Task { await load() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
                .accessibilityLabel(appState.strings.refreshLabel)
            }
        }
        .onChange(of: selectedTab) { newTab in
            if newTab == 1 && !allLessonsLoadedOnce && !isLoadingAllLessons {
                Task { await loadAllLessons(reset: true) }
            }
        }
        .refreshable { await load() }
        .task { await load() }
    }

    @ViewBuilder
    private var subjectsTabContent: some View {
        if !appState.isAuthenticated {
            VStack(spacing: 12) {
                Image(systemName: "lock.fill")
                    .font(.title)
                    .foregroundColor(AmarTheme.primary(for: scheme))
                Text("Sign in to browse subjects, chapters, and lessons.")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                Button(appState.strings.signIn) {
                    appState.openLoginScreen()
                }
                .buttonStyle(.borderedProminent)
                .tint(AmarTheme.primary(for: scheme))
            }
            .frame(maxWidth: .infinity)
            .padding(24)
        } else if isAccessExpired {
            expiredAccessView
        } else if isLoading && subjects.isEmpty && directChapters.isEmpty {
            ShimmerPlaceholder(height: 68)
            ShimmerPlaceholder(height: 68)
        } else if let structureErrorMessage, subjects.isEmpty && directChapters.isEmpty {
            VStack(spacing: 10) {
                Text(structureErrorMessage).font(.footnote).foregroundStyle(.secondary)
                Button(appState.strings.retry) { Task { await load() } }
                    .buttonStyle(.borderedProminent)
            }
            .frame(maxWidth: .infinity)
            .padding(16)
        } else if let errorMessage, course == nil {
            VStack(spacing: 10) {
                Text(errorMessage).font(.footnote).foregroundStyle(.secondary)
                Button(appState.strings.retry) { Task { await load() } }
                    .buttonStyle(.borderedProminent)
            }
            .frame(maxWidth: .infinity)
            .padding(16)
        } else if subjects.isEmpty && directChapters.isEmpty && structure?.hasUnassignedLessons != true {
            VStack(spacing: 10) {
                Text("Curriculum subjects will appear here once available.")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                Button(appState.strings.refreshLabel) {
                    Task { await load() }
                }
                .buttonStyle(.bordered)
            }
            .frame(maxWidth: .infinity)
            .padding(16)
        } else {
            let directTree = structure.map { OutlineTreeHelper.resolveCourseDirectTree(structure: $0) } ?? []
            LazyVStack(spacing: 14) {
                if structure?.hasUnassignedLessons == true {
                    Button {
                        unassignedOnly = true
                        selectedTab = 1
                        Task { await loadAllLessons(reset: true) }
                    } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "play.square.stack.fill")
                                .foregroundColor(AmarTheme.secondary(for: scheme))
                            VStack(alignment: .leading, spacing: 2) {
                                Text(appState.strings.directLessonsOnly)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.primary)
                                if let count = structure?.unassignedLessonsCount {
                                    Text("\(count) lesson\(count == 1 ? "" : "s")")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .foregroundStyle(.tertiary)
                        }
                        .padding(12)
                        .background(AmarTheme.secondary(for: scheme).opacity(0.12))
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }

                if !subjects.isEmpty {
                    LazyVGrid(
                        columns: [
                            GridItem(.flexible(), spacing: 12),
                            GridItem(.flexible(), spacing: 12)
                        ],
                        spacing: 12
                    ) {
                        ForEach(subjects) { subject in
                            let resolvedLessonCount = OutlineTreeHelper.resolveSubjectLessonCount(subject)
                            NavigationLink {
                                SubjectOutlineView(
                                    courseId: courseId,
                                    courseTitle: course?.title ?? initialTitle,
                                    subject: subject,
                                    nodesOverride: nil,
                                    breadcrumbTrail: [course?.title ?? initialTitle, subject.title],
                                    onPlayLesson: onPlayLesson
                                )
                            } label: {
                                VStack(alignment: .leading, spacing: 10) {
                                    HStack {
                                        ZStack {
                                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                                .fill(AmarTheme.primary(for: scheme).opacity(0.14))
                                                .frame(width: 40, height: 40)
                                            Image(systemName: "book.closed.fill")
                                                .foregroundColor(AmarTheme.primary(for: scheme))
                                        }
                                        Spacer()
                                        Image(systemName: "chevron.right")
                                            .font(.caption.weight(.semibold))
                                            .foregroundStyle(.tertiary)
                                    }

                                    Text(subject.title)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(.primary)
                                        .lineLimit(2)
                                        .multilineTextAlignment(.leading)

                                    Spacer(minLength: 0)

                                    if let lessonCount = resolvedLessonCount {
                                        Text("\(lessonCount) \(lessonCount == 1 ? "class" : "classes")")
                                            .font(.caption.weight(.medium))
                                            .foregroundStyle(.secondary)
                                    } else if let chCount = subject.chapterCount {
                                        Text("\(chCount) \(chCount == 1 ? "group" : "groups")")
                                            .font(.caption.weight(.medium))
                                            .foregroundStyle(.secondary)
                                    }
                                }
                                .padding(14)
                                .frame(maxWidth: .infinity, minHeight: 124, alignment: .topLeading)
                                .background(AmarTheme.surface(for: scheme))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                                        .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
                                )
                                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }

                if !directTree.isEmpty {
                    Text(appState.strings.chaptersTitle)
                        .font(.headline)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.top, 4)

                    OutlineNodesListView(
                        nodes: directTree,
                        courseId: courseId,
                        courseTitle: course?.title ?? initialTitle,
                        subject: nil,
                        breadcrumbTrail: [course?.title ?? initialTitle],
                        onPlayLesson: onPlayLesson
                    )
                }
            }
        }
    }

    @ViewBuilder
    private var allLessonsTabContent: some View {
        if !appState.isAuthenticated {
            VStack(spacing: 12) {
                Image(systemName: "lock.fill")
                    .font(.title)
                    .foregroundColor(AmarTheme.primary(for: scheme))
                Text("Sign in to browse all lessons in this course.")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                Button(appState.strings.signIn) {
                    appState.openLoginScreen()
                }
                .buttonStyle(.borderedProminent)
                .tint(AmarTheme.primary(for: scheme))
            }
            .frame(maxWidth: .infinity)
            .padding(24)
        } else if isAccessExpired {
            expiredAccessView
        } else {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Button {
                        unassignedOnly.toggle()
                        Task { await loadAllLessons(reset: true) }
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: unassignedOnly ? "checkmark.circle.fill" : "circle")
                            Text(appState.strings.directLessonsOnly)
                        }
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .background(unassignedOnly ? AmarTheme.primary(for: scheme) : AmarTheme.surface(for: scheme))
                        .foregroundColor(unassignedOnly ? .white : .primary)
                        .overlay(
                            Capsule().stroke(unassignedOnly ? Color.clear : AmarTheme.border(for: scheme), lineWidth: 1)
                        )
                        .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)

                    Spacer()

                    if allLessonsLoadedOnce {
                        let count = allLessonsTotal ?? allLessons.count
                        Text("\(count) lesson\(count == 1 ? "" : "s")")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }

                if isLoadingAllLessons {
                    ShimmerPlaceholder(height: 74)
                    ShimmerPlaceholder(height: 74)
                    ShimmerPlaceholder(height: 74)
                } else if let allLessonsError, allLessons.isEmpty {
                    VStack(spacing: 10) {
                        Text(allLessonsError).font(.footnote).foregroundStyle(.secondary)
                        Button(appState.strings.retry) {
                            Task { await loadAllLessons(reset: true) }
                        }
                        .buttonStyle(.borderedProminent)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(16)
                } else if allLessons.isEmpty {
                    VStack(spacing: 10) {
                        Text(unassignedOnly ? "No direct course lessons found." : "No lessons available yet.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                        Button(appState.strings.refreshLabel) {
                            Task { await loadAllLessons(reset: true) }
                        }
                        .buttonStyle(.bordered)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(20)
                } else {
                    LazyVStack(spacing: 10) {
                        ForEach(allLessons) { lesson in
                            LessonRowCardView(
                                lesson: lesson,
                                courseId: courseId,
                                courseTitle: course?.title ?? initialTitle,
                                onPlayLesson: onPlayLesson
                            )
                        }

                        if allLessonsHasMore {
                            Button {
                                Task { await loadAllLessons(reset: false) }
                            } label: {
                                Group {
                                    if isLoadingMoreLessons {
                                        ProgressView()
                                    } else {
                                        Text(appState.strings.loadMore)
                                            .font(.subheadline.weight(.semibold))
                                    }
                                }
                                .frame(maxWidth: .infinity)
                                .frame(minHeight: 44)
                            }
                            .buttonStyle(.bordered)
                            .disabled(isLoadingMoreLessons)
                        }
                    }
                }
            }
        }
    }

    private var overviewTabContent: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(appState.strings.overviewTitle)
                .font(.headline)
            let desc = (course?.description ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            Text(desc.isEmpty ? "Full course syllabus, chapter breakdowns, lecture sheets, and recorded video classes." : desc)
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .background(AmarTheme.surface(for: scheme))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private var expiredAccessView: some View {
        VStack(spacing: 12) {
            Image(systemName: "clock.badge.exclamationmark.fill")
                .font(.largeTitle)
                .foregroundColor(AmarTheme.roseError)
            Text(appState.strings.accessExpiredTitle)
                .font(.headline)
            Text(appState.strings.accessExpiredHint)
                .font(.footnote)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            Button(appState.strings.refreshLabel) {
                Task { await load() }
            }
            .buttonStyle(.borderedProminent)
            .tint(AmarTheme.primary(for: scheme))
        }
        .frame(maxWidth: .infinity)
        .padding(24)
        .background(AmarTheme.roseError.opacity(0.08))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func load() async {
        isLoading = true
        errorMessage = nil
        structureErrorMessage = nil
        isAccessExpired = false

        if course == nil {
            course = appState.catalogStructure?.findCourse(courseId)
        }

        async let detailsResult: (Course, Bool)? = try? appState.api.fetchCourseDetails(courseId: courseId)
        async let myCoursesResult: [EnrolledCourse]? = appState.isAuthenticated ? (try? appState.api.fetchMyCourses()) : nil

        if let (fetchedCourse, enrolledFlag) = await detailsResult {
            course = fetchedCourse
            isEnrolled = enrolledFlag
        }
        if let enrolledList = await myCoursesResult {
            let match = enrolledList.first { $0.id == courseId }
            enrollment = match
            if let match, !match.isExpired {
                isEnrolled = true
            }
        }

        let enrollmentExpired = enrollment?.isExpired == true

        if appState.isAuthenticated {
            do {
                let fetchedStructure = try await appState.api.fetchCourseStructure(courseId: courseId)
                structure = fetchedStructure
                if let structureCourse = fetchedStructure.course {
                    course = structureCourse
                }
                isAccessExpired = enrollmentExpired && fetchedStructure.subjects.isEmpty && !fetchedStructure.hasUnassignedLessons
            } catch let apiError as APIError {
                if case .forbidden(let msg) = apiError {
                    isAccessExpired = true
                    structureErrorMessage = msg
                } else {
                    isAccessExpired = enrollmentExpired
                    structureErrorMessage = apiError.localizedDescription
                }
            } catch {
                isAccessExpired = enrollmentExpired
                structureErrorMessage = error.localizedDescription
            }

            if allLessonsLoadedOnce && !isAccessExpired {
                await loadAllLessons(reset: true)
            }
        } else {
            structure = nil
        }

        if course == nil {
            errorMessage = structureErrorMessage ?? "Course not found."
        }
        isLoading = false
    }

    private func loadAllLessons(reset: Bool) async {
        guard appState.isAuthenticated else { return }
        if reset {
            isLoadingAllLessons = true
        } else {
            isLoadingMoreLessons = true
        }
        allLessonsError = nil

        let offset = reset ? 0 : (allLessonsNextOffset ?? allLessons.count)
        do {
            let page = try await appState.api.fetchCourseLessons(
                courseId: courseId,
                offset: offset,
                unassigned: unassignedOnly
            )
            if reset {
                allLessons = page.lessons
            } else {
                var seen = Set(allLessons.map(\.id))
                for item in page.lessons where seen.insert(item.id).inserted {
                    allLessons.append(item)
                }
            }
            allLessonsTotal = page.total
            allLessonsHasMore = page.hasMore
            allLessonsNextOffset = page.nextOffset
            allLessonsLoadedOnce = true
        } catch let apiError as APIError {
            if case .forbidden = apiError {
                isAccessExpired = true
            }
            allLessonsError = apiError.localizedDescription
            allLessonsLoadedOnce = true
        } catch {
            allLessonsError = error.localizedDescription
            allLessonsLoadedOnce = true
        }

        isLoadingAllLessons = false
        isLoadingMoreLessons = false
    }
}

private struct LessonRowCardView: View {
    let lesson: VideoLesson
    let courseId: Int64
    let courseTitle: String
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme

    private var hierarchySubtitle: String {
        [lesson.subjectTitle, lesson.chapterTitle]
            .compactMap { $0?.nonEmpty }
            .joined(separator: " • ")
    }

    var body: some View {
        HStack(spacing: 10) {
            Button {
                let savedResume = appState.continueWatching
                    .first(where: { $0.lessonId == lesson.id })?.positionSeconds ?? 0
                onPlayLesson(
                    PlayerLaunchPayload(
                        lessonId: lesson.id,
                        courseId: courseId,
                        lessonTitle: lesson.title,
                        courseTitle: courseTitle,
                        resumeSeconds: savedResume
                    )
                )
            } label: {
                HStack(spacing: 12) {
                    ZStack {
                        Circle()
                            .fill(AmarTheme.primary(for: scheme).opacity(0.15))
                            .frame(width: 42, height: 42)
                        Image(systemName: lesson.isPlayableVideo ? "play.fill" : "doc.text.fill")
                            .foregroundColor(AmarTheme.primary(for: scheme))
                    }
                    VStack(alignment: .leading, spacing: 3) {
                        if !hierarchySubtitle.isEmpty {
                            Text(hierarchySubtitle)
                                .font(.caption2.weight(.semibold))
                                .foregroundColor(AmarTheme.primary(for: scheme))
                                .lineLimit(1)
                        }
                        Text(lesson.title)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.primary)
                            .multilineTextAlignment(.leading)
                        if !lesson.durationLabel.isEmpty {
                            Text(lesson.durationLabel)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                    Spacer()
                }
            }
            .buttonStyle(.plain)

            Button {
                Task {
                    await appState.toggleLessonBookmark(
                        lessonId: lesson.id,
                        courseId: courseId,
                        chapterId: lesson.chapterId > 0 ? lesson.chapterId : nil,
                        lessonTitle: lesson.title,
                        courseTitle: courseTitle
                    )
                }
            } label: {
                Image(systemName: appState.isLessonBookmarked(lesson.id) ? "bookmark.fill" : "bookmark")
                    .foregroundColor(AmarTheme.primary(for: scheme))
                    .frame(width: 44, height: 44)
            }
            .accessibilityLabel(appState.isLessonBookmarked(lesson.id) ? "Remove bookmark" : "Bookmark lesson")
        }
        .padding(12)
        .background(AmarTheme.surface(for: scheme))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

struct OutlineNodesListView: View {
    let nodes: [SubjectTreeNode]
    let courseId: Int64
    let courseTitle: String
    let subject: Subject?
    let breadcrumbTrail: [String]
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        LazyVStack(spacing: 10) {
            ForEach(nodes) { node in
                switch node {
                case .folder(let folder):
                    let childLessons = OutlineTreeHelper.countTreeLessons(folder.children)
                    let groupCount = OutlineTreeHelper.countTreeGroups(folder.children)
                    NavigationLink {
                        SubjectOutlineView(
                            courseId: courseId,
                            courseTitle: courseTitle,
                            subject: subject,
                            nodesOverride: folder.children,
                            breadcrumbTrail: breadcrumbTrail + [folder.title],
                            onPlayLesson: onPlayLesson
                        )
                    } label: {
                        HStack(spacing: 12) {
                            ZStack {
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .fill(AmarTheme.primary(for: scheme).opacity(0.14))
                                    .frame(width: 42, height: 42)
                                Image(systemName: "folder.fill")
                                    .foregroundColor(AmarTheme.primary(for: scheme))
                            }
                            VStack(alignment: .leading, spacing: 2) {
                                Text(folder.title)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.primary)
                                    .multilineTextAlignment(.leading)
                                if let childLessons {
                                    Text("\(groupCount) \(groupCount == 1 ? "group" : "groups") • \(childLessons) \(childLessons == 1 ? "class" : "classes")")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                } else {
                                    Text("\(groupCount) \(groupCount == 1 ? "group" : "groups")")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .foregroundStyle(.tertiary)
                        }
                        .padding(12)
                        .background(AmarTheme.surface(for: scheme))
                        .overlay(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .buttonStyle(.plain)

                case .chapter(let chapterNode):
                    NavigationLink {
                        ChapterLessonsView(
                            courseId: courseId,
                            courseTitle: courseTitle,
                            chapter: chapterNode.toChapter(fallbackSubjectId: subject?.id ?? 0),
                            onPlayLesson: onPlayLesson
                        )
                    } label: {
                        HStack(spacing: 12) {
                            ZStack {
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .fill(AmarTheme.secondary(for: scheme).opacity(0.14))
                                    .frame(width: 42, height: 42)
                                Image(systemName: "play.rectangle.on.rectangle.fill")
                                    .foregroundColor(AmarTheme.secondary(for: scheme))
                            }
                            VStack(alignment: .leading, spacing: 2) {
                                Text(chapterNode.title)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.primary)
                                    .multilineTextAlignment(.leading)
                                if let count = chapterNode.lessonCount {
                                    Text(count == 0 ? "No lessons yet" : "\(count) \(count == 1 ? "lesson" : "lessons")")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .foregroundStyle(.tertiary)
                        }
                        .padding(12)
                        .background(AmarTheme.surface(for: scheme))
                        .overlay(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

struct SubjectOutlineView: View {
    let courseId: Int64
    let courseTitle: String
    let subject: Subject?
    let nodesOverride: [SubjectTreeNode]?
    let breadcrumbTrail: [String]
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @Environment(\.dismiss) private var dismiss
    @State private var nodes: [SubjectTreeNode] = []
    @State private var resolvedTitle: String?
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                if !breadcrumbTrail.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 6) {
                            Button {
                                dismiss()
                            } label: {
                                Label(
                                    nodesOverride == nil ? appState.strings.allSubjectsTitle : (breadcrumbTrail.dropLast().last ?? appState.strings.allSubjectsTitle),
                                    systemImage: "chevron.left"
                                )
                                .font(.caption.weight(.semibold))
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(AmarTheme.surfaceVariant(for: scheme))
                                .foregroundColor(AmarTheme.primary(for: scheme))
                                .clipShape(Capsule())
                            }
                            .buttonStyle(.plain)

                            Text(breadcrumbTrail.joined(separator: " / "))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        }
                    }
                }

                if isLoading && nodes.isEmpty {
                    ShimmerPlaceholder(height: 68)
                    ShimmerPlaceholder(height: 68)
                } else if let errorMessage, nodes.isEmpty {
                    VStack(spacing: 10) {
                        Text(errorMessage).font(.footnote).foregroundStyle(.secondary)
                        Button(appState.strings.retry) { Task { await load() } }
                            .buttonStyle(.borderedProminent)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(24)
                } else if nodes.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "folder")
                            .font(.title2)
                            .foregroundStyle(.secondary)
                        Text(appState.strings.emptySubjectOutlineNotice)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                        Button(appState.strings.refreshLabel) { Task { await load() } }
                            .buttonStyle(.bordered)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(28)
                } else {
                    OutlineNodesListView(
                        nodes: nodes,
                        courseId: courseId,
                        courseTitle: courseTitle,
                        subject: subject,
                        breadcrumbTrail: breadcrumbTrail,
                        onPlayLesson: onPlayLesson
                    )
                }
            }
            .padding(16)
            .frame(maxWidth: 820)
            .frame(maxWidth: .infinity)
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationTitle(resolvedTitle ?? breadcrumbTrail.last ?? subject?.title ?? appState.strings.chaptersTitle)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    Task { await load() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
                .accessibilityLabel(appState.strings.refreshLabel)
            }
        }
        .onAppear {
            if let nodesOverride {
                nodes = OutlineTreeHelper.filterPublishedTree(nodesOverride)
            } else if let subject {
                nodes = OutlineTreeHelper.resolveSubjectTree(subject: subject)
            }
        }
        .refreshable { await load() }
        .task {
            if nodesOverride == nil, let subject, !subject.hasOutline && subject.chapters.isEmpty {
                await load()
            }
        }
    }

    private func load() async {
        guard nodesOverride == nil, let subject else { return }
        isLoading = true
        errorMessage = nil
        do {
            if courseId > 0 {
                let structure = try await appState.api.fetchCourseStructure(courseId: courseId)
                if let matched = structure.subjects.first(where: { $0.id == subject.id }) {
                    resolvedTitle = matched.title
                    let tree = OutlineTreeHelper.resolveSubjectTree(subject: matched)
                    if matched.hasOutline || !tree.isEmpty {
                        nodes = tree
                    } else {
                        let subOutline = try await appState.api.fetchSubjectOutline(subjectId: subject.id)
                        nodes = subOutline.hasOutline
                            ? OutlineTreeHelper.filterPublishedTree(subOutline.outline)
                            : OutlineTreeHelper.buildLegacyChapterTree(chapters: subOutline.chapters)
                    }
                } else {
                    let subOutline = try await appState.api.fetchSubjectOutline(subjectId: subject.id)
                    nodes = subOutline.hasOutline
                        ? OutlineTreeHelper.filterPublishedTree(subOutline.outline)
                        : OutlineTreeHelper.buildLegacyChapterTree(chapters: subOutline.chapters)
                }
            } else {
                let subOutline = try await appState.api.fetchSubjectOutline(subjectId: subject.id)
                nodes = subOutline.hasOutline
                    ? OutlineTreeHelper.filterPublishedTree(subOutline.outline)
                    : OutlineTreeHelper.buildLegacyChapterTree(chapters: subOutline.chapters)
            }
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
}

struct SubjectChaptersView: View {
    let courseId: Int64
    let courseTitle: String
    let subject: Subject
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    var body: some View {
        SubjectOutlineView(
            courseId: courseId,
            courseTitle: courseTitle,
            subject: subject,
            nodesOverride: nil,
            breadcrumbTrail: [courseTitle, subject.title].filter { !$0.isEmpty },
            onPlayLesson: onPlayLesson
        )
    }
}

struct ChapterLessonsView: View {
    let courseId: Int64
    let courseTitle: String
    let chapter: Chapter
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @State private var lessons: [VideoLesson] = []
    @State private var isLoading = true
    @State private var errorMessage: String?

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 10) {
                if let bookmarkErr = appState.bookmarkError {
                    Text(bookmarkErr)
                        .font(.caption)
                        .foregroundColor(AmarTheme.roseError)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(10)
                        .background(AmarTheme.roseError.opacity(0.1))
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }

                if isLoading && lessons.isEmpty {
                    ShimmerPlaceholder(height: 74)
                    ShimmerPlaceholder(height: 74)
                    ShimmerPlaceholder(height: 74)
                } else if let errorMessage, lessons.isEmpty {
                    VStack(spacing: 10) {
                        Text(errorMessage).font(.footnote).foregroundStyle(.secondary)
                        Button(appState.strings.retry) { Task { await load() } }
                            .buttonStyle(.borderedProminent)
                    }
                    .padding(24)
                } else if lessons.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "play.slash")
                            .font(.title2)
                            .foregroundStyle(.secondary)
                        Text("No lessons available")
                            .font(.headline)
                        Text("Lessons in this chapter will appear here when published.")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Button(appState.strings.refreshLabel) { Task { await load() } }
                            .buttonStyle(.bordered)
                    }
                    .padding(28)
                } else {
                    ForEach(lessons) { lesson in
                        LessonRowCardView(
                            lesson: lesson,
                            courseId: courseId,
                            courseTitle: courseTitle,
                            onPlayLesson: onPlayLesson
                        )
                    }
                }
            }
            .padding(16)
            .frame(maxWidth: 820)
            .frame(maxWidth: .infinity)
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationTitle(chapter.title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    Task { await load() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
                .accessibilityLabel(appState.strings.refreshLabel)
            }
        }
        .refreshable { await load() }
        .task { await load() }
    }

    private func load() async {
        isLoading = true
        errorMessage = nil
        do {
            lessons = try await appState.api.fetchLessons(chapterId: chapter.id, courseId: courseId)
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
}

struct LessonDetailView: View {
    let lessonId: Int64
    let courseId: Int64
    let chapterId: Int64
    let courseTitle: String
    let fallbackTitle: String
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @State private var lesson: VideoLesson?
    @State private var isLoading = true
    @State private var errorMessage: String?

    var body: some View {
        ScrollView(.vertical, showsIndicators: true) {
            VStack(alignment: .leading, spacing: 18) {
                VStack(alignment: .leading, spacing: 6) {
                    Text(lesson?.title ?? fallbackTitle)
                        .font(.title2.bold())
                    if !courseTitle.isEmpty {
                        Text(courseTitle)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                }

                HStack(spacing: 12) {
                    if lesson?.isPlayableVideo != false {
                    Button {
                        let savedResume = appState.continueWatching
                            .first(where: { $0.lessonId == lessonId })?.positionSeconds ?? 0
                        onPlayLesson(
                            PlayerLaunchPayload(
                                lessonId: lessonId,
                                courseId: courseId,
                                lessonTitle: lesson?.title ?? fallbackTitle,
                                courseTitle: courseTitle,
                                resumeSeconds: savedResume
                            )
                        )
                    } label: {
                        Label(appState.strings.watchNow, systemImage: "play.fill")
                            .font(.headline)
                            .frame(maxWidth: .infinity)
                            .frame(minHeight: 50)
                            .foregroundColor(.white)
                            .background(AmarTheme.primary(for: scheme))
                            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    }

                    Button {
                        Task {
                            await appState.toggleLessonBookmark(
                                lessonId: lessonId,
                                courseId: courseId > 0 ? courseId : nil,
                                chapterId: chapterId > 0 ? chapterId : nil,
                                lessonTitle: lesson?.title ?? fallbackTitle,
                                courseTitle: courseTitle
                            )
                        }
                    } label: {
                        Image(systemName: appState.isLessonBookmarked(lessonId) ? "bookmark.fill" : "bookmark")
                            .font(.title3)
                            .foregroundColor(AmarTheme.primary(for: scheme))
                            .frame(width: 50, height: 50)
                            .background(AmarTheme.surface(for: scheme))
                            .overlay(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
                            )
                            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                }

                LectureResourcePanel(api: appState.api, lessonId: lessonId, linkedVideo: lesson?.lessonType == "link")

                if let desc = lesson?.description, !desc.isEmpty {
                    Text(desc)
                        .font(.body)
                        .foregroundStyle(.secondary)
                }

                if let errorMessage {
                    Text(errorMessage).font(.footnote).foregroundColor(AmarTheme.roseError)
                }
            }
            .padding(16)
            .frame(maxWidth: 760)
            .frame(maxWidth: .infinity)
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationTitle(lesson?.title ?? fallbackTitle)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    Task { await load() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
                .accessibilityLabel(appState.strings.refreshLabel)
            }
        }
        .refreshable { await load() }
        .task { await load() }
    }

    private func load() async {
        isLoading = true
        errorMessage = nil
        do {
            let (fetched, _) = try await appState.api.fetchLessonDetail(lessonId: lessonId, chapterId: chapterId, courseId: courseId)
            lesson = fetched
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
}
