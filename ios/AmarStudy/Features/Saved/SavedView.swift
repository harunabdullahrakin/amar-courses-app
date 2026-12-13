import SwiftUI

struct SavedView: View {
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @State private var selectedTab = 0

    var body: some View {
        VStack(spacing: 0) {
            Picker("Saved Category", selection: $selectedTab) {
                Text(appState.strings.savedLessonsTab).tag(0)
                Text(appState.strings.savedCoursesTab).tag(1)
            }
            .pickerStyle(.segmented)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)

            ScrollView {
                LazyVStack(spacing: 12) {
                    if selectedTab == 0 {
                        savedLessonsContent
                    } else {
                        savedCoursesContent
                    }
                }
                .padding(16)
                .frame(maxWidth: 820)
                .frame(maxWidth: .infinity)
            }
            .refreshable {
                await refreshAll()
            }
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationTitle(appState.strings.navSaved)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    Task { await refreshAll() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
                .accessibilityLabel(appState.strings.refreshLabel)
            }
        }
        .task {
            await refreshAll()
        }
    }

    private func refreshAll() async {
        await appState.refreshLessonBookmarks()
        _ = try? await appState.refreshCatalogStructure()
    }

    @ViewBuilder
    private var savedLessonsContent: some View {
        if let err = appState.bookmarkError {
            HStack(spacing: 8) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .foregroundColor(AmarTheme.roseError)
                Text(err)
                    .font(.caption)
                    .foregroundColor(AmarTheme.roseError)
                Spacer()
            }
            .padding(12)
            .background(AmarTheme.roseError.opacity(0.1))
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }

        if !appState.isAuthenticated && appState.lessonBookmarks.isEmpty {
            VStack(spacing: 14) {
                Image(systemName: "bookmark.circle.fill")
                    .font(.system(size: 52))
                    .foregroundColor(AmarTheme.primary(for: scheme))
                Text("Sign in to sync your saved lessons")
                    .font(.headline)
                Button(appState.strings.signIn) {
                    appState.openLoginScreen()
                }
                .buttonStyle(.borderedProminent)
                .tint(AmarTheme.primary(for: scheme))
            }
            .padding(32)
        } else if appState.lessonBookmarks.isEmpty {
            emptyState
        } else {
            ForEach(appState.lessonBookmarks) { bookmark in
                HStack(spacing: 10) {
                    NavigationLink {
                        LessonDetailView(
                            lessonId: bookmark.lessonId,
                            courseId: bookmark.courseId ?? 0,
                            chapterId: bookmark.chapterId ?? 0,
                            courseTitle: bookmark.courseTitle,
                            fallbackTitle: bookmark.lessonTitle,
                            onPlayLesson: onPlayLesson
                        )
                    } label: {
                        HStack(spacing: 12) {
                            ZStack {
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .fill(AmarTheme.primary(for: scheme).opacity(0.15))
                                    .frame(width: 44, height: 44)
                                Image(systemName: "play.rectangle.fill")
                                    .foregroundColor(AmarTheme.primary(for: scheme))
                            }
                            VStack(alignment: .leading, spacing: 3) {
                                Text(bookmark.lessonTitle)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.primary)
                                    .lineLimit(2)
                                    .multilineTextAlignment(.leading)
                                if !bookmark.courseTitle.isEmpty {
                                    Text(bookmark.courseTitle)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .lineLimit(1)
                                }
                            }
                            Spacer()
                        }
                    }

                    Button {
                        Task {
                            await appState.toggleLessonBookmark(
                                lessonId: bookmark.lessonId,
                                courseId: bookmark.courseId,
                                chapterId: bookmark.chapterId,
                                lessonTitle: bookmark.lessonTitle,
                                courseTitle: bookmark.courseTitle
                            )
                        }
                    } label: {
                        Image(systemName: "trash")
                            .foregroundColor(AmarTheme.roseError)
                            .frame(width: 44, height: 44)
                    }
                    .accessibilityLabel("Remove bookmark")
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

    @ViewBuilder
    private var savedCoursesContent: some View {
        if appState.savedCourses.isEmpty {
            emptyState
        } else {
            ForEach(appState.savedCourses) { saved in
                let resolved = appState.catalogStructure?.findCourse(saved.id) ?? saved
                CourseRowCard(course: resolved, onPlayLesson: onPlayLesson)
            }
        }
    }

    private var emptyState: some View {
        VStack(spacing: 10) {
            Image(systemName: "bookmark.slash")
                .font(.system(size: 42))
                .foregroundStyle(.secondary)
            Text(appState.strings.noBookmarksTitle)
                .font(.headline)
            Text(appState.strings.noBookmarksSubtitle)
                .font(.caption)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
        .padding(36)
    }
}
