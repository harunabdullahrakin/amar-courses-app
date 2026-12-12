import SwiftUI

struct CourseDetailView: View {
    let courseId: Int64
    let initialTitle: String
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @State private var course: Course?
    @State private var isEnrolled = false
    @State private var subjects: [Subject] = []
    @State private var isLoading = true
    @State private var errorMessage: String?

    var body: some View {
        ScrollView {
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
                        if isEnrolled {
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

                    if let desc = course?.description, !desc.isEmpty {
                        Text(desc)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                }

                Divider()

                Text(appState.strings.subjectsTitle)
                    .font(.headline)

                if isLoading && subjects.isEmpty {
                    ShimmerPlaceholder(height: 68)
                    ShimmerPlaceholder(height: 68)
                } else if let errorMessage, subjects.isEmpty {
                    VStack(spacing: 10) {
                        Text(errorMessage).font(.footnote).foregroundStyle(.secondary)
                        Button(appState.strings.retry) { Task { await load() } }
                            .buttonStyle(.borderedProminent)
                    }
                } else if subjects.isEmpty {
                    Text("Curriculum subjects will appear here once available.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                } else {
                    LazyVStack(spacing: 10) {
                        ForEach(subjects) { subject in
                            NavigationLink {
                                SubjectChaptersView(
                                    courseId: courseId,
                                    courseTitle: course?.title ?? initialTitle,
                                    subject: subject,
                                    onPlayLesson: onPlayLesson
                                )
                            } label: {
                                HStack(spacing: 12) {
                                    ZStack {
                                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                                            .fill(AmarTheme.primary(for: scheme).opacity(0.14))
                                            .frame(width: 42, height: 42)
                                        Image(systemName: "book.closed.fill")
                                            .foregroundColor(AmarTheme.primary(for: scheme))
                                    }
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(subject.title)
                                            .font(.subheadline.weight(.semibold))
                                            .foregroundStyle(.primary)
                                            .multilineTextAlignment(.leading)
                                        if let count = subject.chapterCount {
                                            Text("\(count) chapters")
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
                        }
                    }
                }
            }
            .padding(16)
            .frame(maxWidth: 820)
            .frame(maxWidth: .infinity)
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationTitle(course?.title ?? initialTitle)
        .navigationBarTitleDisplayMode(.inline)
        .refreshable { await load() }
        .task { await load() }
    }

    private func load() async {
        isLoading = true
        errorMessage = nil
        do {
            let (details, enrolled) = try await appState.api.fetchCourseDetails(courseId: courseId)
            course = details
            isEnrolled = enrolled
        } catch {
            errorMessage = error.localizedDescription
        }
        if let subs = try? await appState.api.fetchSubjects(courseId: courseId) {
            subjects = subs
        }
        isLoading = false
    }
}

struct SubjectChaptersView: View {
    let courseId: Int64
    let courseTitle: String
    let subject: Subject
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @State private var chapters: [Chapter] = []
    @State private var isLoading = true
    @State private var errorMessage: String?

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 10) {
                if isLoading && chapters.isEmpty {
                    ShimmerPlaceholder(height: 68)
                    ShimmerPlaceholder(height: 68)
                } else if let errorMessage, chapters.isEmpty {
                    VStack(spacing: 10) {
                        Text(errorMessage).font(.footnote).foregroundStyle(.secondary)
                        Button(appState.strings.retry) { Task { await load() } }
                            .buttonStyle(.borderedProminent)
                    }
                } else {
                    ForEach(chapters) { chapter in
                        NavigationLink {
                            ChapterLessonsView(
                                courseId: courseId,
                                courseTitle: courseTitle,
                                chapter: chapter,
                                onPlayLesson: onPlayLesson
                            )
                        } label: {
                            HStack(spacing: 12) {
                                ZStack {
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .fill(AmarTheme.secondary(for: scheme).opacity(0.14))
                                        .frame(width: 42, height: 42)
                                    Image(systemName: "folder.fill")
                                        .foregroundColor(AmarTheme.secondary(for: scheme))
                                }
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(chapter.title)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(.primary)
                                        .multilineTextAlignment(.leading)
                                    if let count = chapter.lessonCount {
                                        Text("\(count) lessons")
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
                    }
                }
            }
            .padding(16)
            .frame(maxWidth: 820)
            .frame(maxWidth: .infinity)
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationTitle(subject.title)
        .navigationBarTitleDisplayMode(.inline)
        .refreshable { await load() }
        .task { await load() }
    }

    private func load() async {
        isLoading = true
        errorMessage = nil
        do {
            chapters = try await appState.api.fetchChapters(subjectId: subject.id)
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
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
                } else {
                    ForEach(lessons) { lesson in
                        HStack(spacing: 10) {
                            Button {
                                onPlayLesson(
                                    PlayerLaunchPayload(
                                        lessonId: lesson.id,
                                        courseId: courseId,
                                        lessonTitle: lesson.title,
                                        courseTitle: courseTitle,
                                        resumeSeconds: 0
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
                                        chapterId: chapter.id,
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
            }
            .padding(16)
            .frame(maxWidth: 820)
            .frame(maxWidth: .infinity)
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationTitle(chapter.title)
        .navigationBarTitleDisplayMode(.inline)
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
        ScrollView {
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
                    Button {
                        onPlayLesson(
                            PlayerLaunchPayload(
                                lessonId: lessonId,
                                courseId: courseId,
                                lessonTitle: lesson?.title ?? fallbackTitle,
                                courseTitle: courseTitle,
                                resumeSeconds: 0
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
        .task {
            isLoading = true
            do {
                let (fetched, _) = try await appState.api.fetchLessonDetail(lessonId: lessonId, chapterId: chapterId, courseId: courseId)
                lesson = fetched
            } catch {
                errorMessage = error.localizedDescription
            }
            isLoading = false
        }
    }
}
