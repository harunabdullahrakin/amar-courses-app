import SwiftUI

struct HomeView: View {
    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme

    let onOpenTab: (MainTab) -> Void
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @State private var providers: [ProviderCategory] = []
    @State private var courses: [Course] = []
    @State private var enrolledCourses: [EnrolledCourse] = []
    @State private var isLoading = true
    @State private var errorMessage: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                headerRow

                AmarStudyBannerCard(cornerRadius: 20)

                if !appState.continueWatching.isEmpty {
                    continueWatchingSection
                }

                providersSection

                if !enrolledCourses.isEmpty {
                    enrolledSection
                }

                aiTutorBanner

                featuredCoursesSection
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .frame(maxWidth: 900)
            .frame(maxWidth: .infinity)
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationBarHidden(true)
        .refreshable {
            await loadDashboard()
        }
        .task {
            await loadDashboard()
        }
    }

    private var headerRow: some View {
        HStack(spacing: 12) {
            AmarStudyLogoBadge(size: 44, cornerRadius: 12, padding: 5)
            VStack(alignment: .leading, spacing: 2) {
                Text(appState.strings.appName)
                    .font(.headline.bold())
                Text(appState.currentUser.map { "\(appState.strings.welcomeBack), \($0.name)" } ?? appState.strings.guestGreeting)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            Spacer()
            Button {
                onOpenTab(.profile)
            } label: {
                UserAvatarView(name: appState.currentUser?.name, size: 40)
            }
            .accessibilityLabel(appState.strings.navProfile)
        }
    }

    private var continueWatchingSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(appState.strings.continueWatching)
                .font(.title3.bold())

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) {
                    ForEach(appState.continueWatching.prefix(6)) { item in
                        Button {
                            onPlayLesson(
                                PlayerLaunchPayload(
                                    lessonId: item.lessonId,
                                    courseId: item.courseId,
                                    lessonTitle: item.lessonTitle,
                                    courseTitle: item.courseTitle,
                                    resumeSeconds: item.positionSeconds
                                )
                            )
                        } label: {
                            VStack(alignment: .leading, spacing: 8) {
                                HStack {
                                    Image(systemName: "play.circle.fill")
                                        .font(.title2)
                                        .foregroundColor(AmarTheme.primary(for: scheme))
                                    Spacer()
                                    if item.durationSeconds > 0 {
                                        Text("\(Int(item.progressFraction * 100))%")
                                            .font(.caption2.bold())
                                            .foregroundStyle(.secondary)
                                    }
                                }
                                Text(item.lessonTitle)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.primary)
                                    .lineLimit(2)
                                    .multilineTextAlignment(.leading)
                                if !item.courseTitle.isEmpty {
                                    Text(item.courseTitle)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .lineLimit(1)
                                }
                                ProgressView(value: item.progressFraction)
                                    .tint(AmarTheme.primary(for: scheme))
                            }
                            .padding(14)
                            .frame(width: 230, alignment: .leading)
                            .background(AmarTheme.surface(for: scheme))
                            .overlay(
                                RoundedRectangle(cornerRadius: 16, style: .continuous)
                                    .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
                            )
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                        }
                    }
                }
            }
        }
    }

    private var providersSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(appState.strings.providersTitle)
                    .font(.title3.bold())
                Spacer()
                NavigationLink {
                    CoursesCatalogView(providerSlug: nil, titleOverride: nil, onPlayLesson: onPlayLesson)
                } label: {
                    Text(appState.strings.seeAll)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AmarTheme.primary(for: scheme))
                }
            }

            if isLoading && providers.isEmpty {
                HStack(spacing: 12) {
                    ShimmerPlaceholder(height: 92)
                    ShimmerPlaceholder(height: 92)
                }
            } else {
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
                    ForEach(providers) { provider in
                        NavigationLink {
                            CoursesCatalogView(providerSlug: provider.slug, titleOverride: provider.name, onPlayLesson: onPlayLesson)
                        } label: {
                            HStack(spacing: 10) {
                                ProviderLogoView(provider: provider, size: 46)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(provider.name)
                                        .font(.subheadline.bold())
                                        .foregroundStyle(.primary)
                                        .lineLimit(1)
                                    if let count = provider.courseCount {
                                        Text("\(count) courses")
                                            .font(.caption2)
                                            .foregroundStyle(.secondary)
                                    } else {
                                        Text(provider.tagline)
                                            .font(.caption2)
                                            .foregroundStyle(.secondary)
                                            .lineLimit(1)
                                    }
                                }
                                Spacer(minLength: 0)
                            }
                            .padding(12)
                            .frame(maxWidth: .infinity, minHeight: 72, alignment: .leading)
                            .background(AmarTheme.surface(for: scheme))
                            .overlay(
                                RoundedRectangle(cornerRadius: 16, style: .continuous)
                                    .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
                            )
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                        }
                    }
                }
            }
        }
    }

    private var enrolledSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(appState.strings.myCoursesTitle)
                    .font(.title3.bold())
                Spacer()
                Button(appState.strings.seeAll) {
                    onOpenTab(.myCourses)
                }
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AmarTheme.primary(for: scheme))
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) {
                    ForEach(enrolledCourses.prefix(6)) { course in
                        NavigationLink {
                            CourseDetailView(courseId: course.id, initialTitle: course.title, onPlayLesson: onPlayLesson)
                        } label: {
                            VStack(alignment: .leading, spacing: 8) {
                                CourseThumbnailView(urlString: course.thumbnailUrl, height: 104)
                                Text(course.title)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.primary)
                                    .lineLimit(2)
                                    .multilineTextAlignment(.leading)
                                Label(appState.strings.enrolledBadge, systemImage: "checkmark.seal.fill")
                                    .font(.caption2.bold())
                                    .foregroundColor(AmarTheme.secondary(for: scheme))
                            }
                            .padding(10)
                            .frame(width: 210, alignment: .leading)
                            .background(AmarTheme.surface(for: scheme))
                            .overlay(
                                RoundedRectangle(cornerRadius: 16, style: .continuous)
                                    .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
                            )
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                        }
                    }
                }
            }
        }
    }

    private var aiTutorBanner: some View {
        Button {
            onOpenTab(.tutor)
        } label: {
            HStack(spacing: 14) {
                ZStack {
                    Circle()
                        .fill(Color.white.opacity(0.2))
                        .frame(width: 48, height: 48)
                    Image(systemName: "sparkles")
                        .font(.title3.bold())
                        .foregroundColor(.white)
                }
                VStack(alignment: .leading, spacing: 3) {
                    Text(appState.strings.askTutorTitle)
                        .font(.headline.bold())
                        .foregroundColor(.white)
                    Text(appState.strings.askTutorSubtitle)
                        .font(.caption)
                        .foregroundColor(.white.opacity(0.9))
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                }
                Spacer()
                Image(systemName: "chevron.right")
                    .foregroundColor(.white.opacity(0.85))
            }
            .padding(16)
            .background(
                LinearGradient(
                    colors: [AmarTheme.brandOrange, AmarTheme.academicTeal],
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )
            )
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
    }

    private var featuredCoursesSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(appState.strings.featuredCoursesTitle)
                    .font(.title3.bold())
                Spacer()
                NavigationLink {
                    CoursesCatalogView(providerSlug: nil, titleOverride: nil, onPlayLesson: onPlayLesson)
                } label: {
                    Text(appState.strings.seeAll)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AmarTheme.primary(for: scheme))
                }
            }

            if let errorMessage, courses.isEmpty {
                VStack(spacing: 10) {
                    Text(errorMessage).font(.footnote).foregroundStyle(.secondary)
                    Button(appState.strings.retry) {
                        Task { await loadDashboard() }
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(AmarTheme.primary(for: scheme))
                }
                .frame(maxWidth: .infinity)
                .padding(20)
            } else if isLoading && courses.isEmpty {
                VStack(spacing: 12) {
                    ShimmerPlaceholder(height: 88)
                    ShimmerPlaceholder(height: 88)
                }
            } else {
                LazyVStack(spacing: 12) {
                    ForEach(courses.prefix(8)) { course in
                        CourseRowCard(course: course, onPlayLesson: onPlayLesson)
                    }
                }
            }
        }
    }

    private func loadDashboard() async {
        isLoading = true
        errorMessage = nil
        async let provTask = try? appState.api.fetchProviders()
        async let coursesTask = appState.api.fetchPublicCourses()
        async let myTask = appState.isAuthenticated ? (try? appState.api.fetchMyCourses()) : nil

        providers = (await provTask) ?? []
        enrolledCourses = (await myTask) ?? []
        do {
            courses = try await coursesTask
        } catch {
            errorMessage = error.localizedDescription
        }
        await appState.refreshSyncedUserData()
        isLoading = false
    }
}

struct CourseThumbnailView: View {
    let urlString: String?
    var height: CGFloat = 110

    var body: some View {
        Group {
            if let urlString, let url = URL(string: urlString), urlString.hasPrefix("https://") {
                AsyncImage(url: url) { phase in
                    switch phase {
                    case .success(let image):
                        image.resizable().scaledToFill()
                    default:
                        Image("CoursePlaceholder").resizable().scaledToFill()
                    }
                }
            } else {
                Image("CoursePlaceholder").resizable().scaledToFill()
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: height)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

struct CourseRowCard: View {
    let course: Course
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        HStack(spacing: 8) {
            NavigationLink {
                CourseDetailView(courseId: course.id, initialTitle: course.title, onPlayLesson: onPlayLesson)
            } label: {
                HStack(spacing: 12) {
                    CourseThumbnailView(urlString: course.thumbnailUrl, height: 74)
                        .frame(width: 112)

                    VStack(alignment: .leading, spacing: 4) {
                        Text(course.title)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.primary)
                            .lineLimit(2)
                            .multilineTextAlignment(.leading)

                        if !course.description.isEmpty {
                            Text(course.description)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        }

                        Text(course.formattedPriceBDT)
                            .font(.caption.bold())
                            .foregroundColor(AmarTheme.primary(for: scheme))
                    }
                    Spacer(minLength: 4)
                }
            }
            .buttonStyle(.plain)

            Button {
                appState.toggleCourseSaved(course)
            } label: {
                Image(systemName: appState.isCourseSaved(course.id) ? "bookmark.fill" : "bookmark")
                    .foregroundColor(AmarTheme.primary(for: scheme))
                    .frame(width: 44, height: 44)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(appState.isCourseSaved(course.id) ? "Remove saved course" : "Save course")
        }
        .padding(10)
        .background(AmarTheme.surface(for: scheme))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

struct CoursesCatalogView: View {
    let providerSlug: String?
    let titleOverride: String?
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @State private var courses: [Course] = []
    @State private var query = ""
    @State private var isLoading = true
    @State private var errorMessage: String?

    private var filteredCourses: [Course] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return courses }
        return courses.filter {
            $0.title.localizedCaseInsensitiveContains(trimmed) ||
            $0.description.localizedCaseInsensitiveContains(trimmed)
        }
    }

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 12) {
                if isLoading && courses.isEmpty {
                    ShimmerPlaceholder(height: 88)
                    ShimmerPlaceholder(height: 88)
                    ShimmerPlaceholder(height: 88)
                } else if let errorMessage, courses.isEmpty {
                    VStack(spacing: 10) {
                        Text(errorMessage).font(.footnote).foregroundStyle(.secondary)
                        Button(appState.strings.retry) { Task { await load() } }
                            .buttonStyle(.borderedProminent)
                            .tint(AmarTheme.primary(for: scheme))
                    }
                    .padding(24)
                } else if filteredCourses.isEmpty {
                    Text("No courses match your search.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .padding(32)
                } else {
                    ForEach(filteredCourses) { course in
                        CourseRowCard(course: course, onPlayLesson: onPlayLesson)
                    }
                }
            }
            .padding(16)
            .frame(maxWidth: 820)
            .frame(maxWidth: .infinity)
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationTitle(titleOverride ?? appState.strings.featuredCoursesTitle)
        .searchable(text: $query, prompt: appState.strings.searchCoursesPlaceholder)
        .refreshable { await load() }
        .task { await load() }
    }

    private func load() async {
        isLoading = true
        errorMessage = nil
        do {
            if let slug = providerSlug {
                courses = try await appState.api.fetchProviderCourses(slug: slug)
            } else {
                courses = try await appState.api.fetchPublicCourses()
            }
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
}

struct MyCoursesView: View {
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme
    @State private var courses: [EnrolledCourse] = []
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                if !appState.isAuthenticated {
                    VStack(spacing: 14) {
                        Image(systemName: "graduationcap.circle.fill")
                            .font(.system(size: 56))
                            .foregroundColor(AmarTheme.primary(for: scheme))
                        Text("Sign in to view your enrolled courses")
                            .font(.headline)
                        Button(appState.strings.signIn) {
                            appState.openLoginScreen()
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(AmarTheme.primary(for: scheme))
                    }
                    .padding(36)
                } else if isLoading && courses.isEmpty {
                    ShimmerPlaceholder(height: 92)
                    ShimmerPlaceholder(height: 92)
                } else if let errorMessage, courses.isEmpty {
                    VStack(spacing: 10) {
                        Text(errorMessage).font(.footnote).foregroundStyle(.secondary)
                        Button(appState.strings.retry) { Task { await load() } }
                            .buttonStyle(.borderedProminent)
                    }
                    .padding(24)
                } else if courses.isEmpty {
                    VStack(spacing: 12) {
                        Image(systemName: "books.vertical")
                            .font(.system(size: 46))
                            .foregroundStyle(.secondary)
                        Text("No enrolled courses yet")
                            .font(.headline)
                        NavigationLink {
                            CoursesCatalogView(providerSlug: nil, titleOverride: nil, onPlayLesson: onPlayLesson)
                        } label: {
                            Text(appState.strings.browsePublicCourses)
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(AmarTheme.primary(for: scheme))
                    }
                    .padding(32)
                } else {
                    ForEach(courses) { course in
                        NavigationLink {
                            CourseDetailView(courseId: course.id, initialTitle: course.title, onPlayLesson: onPlayLesson)
                        } label: {
                            HStack(spacing: 12) {
                                CourseThumbnailView(urlString: course.thumbnailUrl, height: 78)
                                    .frame(width: 118)
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(course.title)
                                        .font(.subheadline.bold())
                                        .foregroundStyle(.primary)
                                        .lineLimit(2)
                                        .multilineTextAlignment(.leading)
                                    Label(appState.strings.enrolledBadge, systemImage: "checkmark.seal.fill")
                                        .font(.caption2.bold())
                                        .foregroundColor(AmarTheme.secondary(for: scheme))
                                    if let exp = course.expiresAt, !exp.isEmpty {
                                        Text("Access until \(exp.prefix(10))")
                                            .font(.caption2)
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
                                RoundedRectangle(cornerRadius: 16, style: .continuous)
                                    .stroke(AmarTheme.border(for: scheme), lineWidth: 1)
                            )
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                        }
                    }
                }
            }
            .padding(16)
            .frame(maxWidth: 820)
            .frame(maxWidth: .infinity)
        }
        .background(AmarTheme.background(for: scheme).ignoresSafeArea())
        .navigationTitle(appState.strings.myCoursesTitle)
        .refreshable { await load() }
        .task { await load() }
    }

    private func load() async {
        guard appState.isAuthenticated else { return }
        isLoading = true
        errorMessage = nil
        do {
            courses = try await appState.api.fetchMyCourses()
        } catch {
            errorMessage = error.localizedDescription
        }
        isLoading = false
    }
}
