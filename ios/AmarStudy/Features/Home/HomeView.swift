import SwiftUI

struct HomeView: View {
    @EnvironmentObject private var appState: AppState
    @Environment(\.colorScheme) private var scheme

    let onOpenTab: (MainTab) -> Void
    let onPlayLesson: (PlayerLaunchPayload) -> Void

    @State private var enrolledCourses: [EnrolledCourse] = []
    @State private var isLoading = true
    @State private var errorMessage: String?

    private var catalog: CatalogStructure {
        appState.catalogStructure ?? CatalogStructure(providers: [], unassignedCourses: [], isFromOfflineCache: false)
    }

    private var providers: [ProviderCategory] {
        catalog.providers
    }

    private var unassignedCourses: [Course] {
        catalog.unassignedCourses
    }

    private var courses: [Course] {
        catalog.allCourses
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                headerRow

                if appState.isOfflineMode || catalog.isFromOfflineCache {
                    offlineBanner
                }

                quickActionGrid

                if !appState.continueWatching.isEmpty {
                    continueWatchingSection
                }

                providersSection

                if !enrolledCourses.isEmpty {
                    enrolledSection
                }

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

    private var offlineBanner: some View {
        HStack(spacing: 10) {
            Image(systemName: "wifi.slash")
                .foregroundColor(AmarTheme.secondary(for: scheme))
            Text(appState.strings.offlineCatalogNotice)
                .font(.caption.weight(.medium))
                .foregroundStyle(.primary)
            Spacer()
            Button(appState.strings.refreshLabel) {
                Task { await loadDashboard() }
            }
            .font(.caption.bold())
            .foregroundColor(AmarTheme.primary(for: scheme))
        }
        .padding(12)
        .background(AmarTheme.secondary(for: scheme).opacity(0.12))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private var headerRow: some View {
        HStack {
            Button {
                onOpenTab(.myCourses)
            } label: {
                HStack(spacing: 5) {
                    Image(systemName: "flame.fill")
                        .font(.subheadline)
                        .foregroundColor(AmarTheme.brandOrangeLight)
                    Text("\(appState.continueWatching.count + enrolledCourses.count)")
                        .font(.subheadline.bold())
                        .foregroundStyle(.primary)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(AmarTheme.surfaceVariant(for: scheme))
                .overlay(Capsule().stroke(AmarTheme.border(for: scheme), lineWidth: 1))
                .clipShape(Capsule())
            }

            Spacer()

            HStack(spacing: 8) {
                AmarStudyLogoBadge(size: 34, cornerRadius: 10, padding: 4)
                Text(appState.strings.appName)
                    .font(.title3.bold())
            }

            Spacer()

            HStack(spacing: 8) {
                Button {
                    Task { await loadDashboard() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.primary)
                        .frame(width: 36, height: 36)
                        .background(AmarTheme.surfaceVariant(for: scheme))
                        .clipShape(Circle())
                }
                .accessibilityLabel(appState.strings.refreshLabel)

                Button {
                    onOpenTab(.profile)
                } label: {
                    UserAvatarView(name: appState.currentUser?.name, size: 40)
                }
                .accessibilityLabel(appState.strings.navProfile)
            }
        }
    }

    private var quickActionGrid: some View {
        HStack(spacing: 12) {
            quickActionTile(
                title: "Lessons",
                systemImage: "play.fill",
                colors: [Color(red: 0.23, green: 0.51, blue: 0.96), Color(red: 0.11, green: 0.31, blue: 0.85)]
            ) {
                onOpenTab(.myCourses)
            }
            NavigationLink {
                CoursesCatalogView(providerSlug: nil, titleOverride: nil, onPlayLesson: onPlayLesson)
            } label: {
                quickActionTileContent(
                    title: "Catalog",
                    systemImage: "books.vertical.fill",
                    colors: [Color(red: 0.96, green: 0.62, blue: 0.04), Color(red: 0.85, green: 0.47, blue: 0.02)]
                )
            }
            .buttonStyle(.plain)
            quickActionTile(
                title: "Saved",
                systemImage: "bookmark.fill",
                colors: [Color(red: 0.98, green: 0.44, blue: 0.52), Color(red: 0.88, green: 0.11, blue: 0.28)]
            ) {
                onOpenTab(.saved)
            }
            quickActionTile(
                title: appState.strings.navAskAi,
                systemImage: "sparkles",
                colors: [Color(red: 0.51, green: 0.55, blue: 0.97), Color(red: 0.31, green: 0.27, blue: 0.90)]
            ) {
                onOpenTab(.tutor)
            }
        }
    }

    private func quickActionTile(title: String, systemImage: String, colors: [Color], action: @escaping () -> Void) -> some View {
        Button(action: action) {
            quickActionTileContent(title: title, systemImage: systemImage, colors: colors)
        }
        .buttonStyle(.plain)
    }

    private func quickActionTileContent(title: String, systemImage: String, colors: [Color]) -> some View {
        VStack(spacing: 8) {
            ZStack {
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing))
                    .frame(width: 58, height: 58)
                Image(systemName: systemImage)
                    .font(.title2.bold())
                    .foregroundColor(.white)
            }
            Text(title)
                .font(.caption.weight(.semibold))
                .foregroundStyle(.primary)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity)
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
                                ZStack(alignment: .bottom) {
                                    Image("CoursePlaceholder")
                                        .resizable()
                                        .scaledToFill()
                                        .frame(width: 232, height: 130)
                                        .overlay(Color.black.opacity(0.32))
                                        .overlay {
                                            Image(systemName: "play.circle.fill")
                                                .font(.largeTitle)
                                                .foregroundColor(.white)
                                        }
                                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

                                    VStack(spacing: 6) {
                                        if item.durationSeconds > 0 {
                                            Text("\(Int(item.progressFraction * 100))% watched")
                                                .font(.caption2.bold())
                                                .foregroundColor(.white)
                                                .padding(.horizontal, 10)
                                                .padding(.vertical, 4)
                                                .background(Color.black.opacity(0.68))
                                                .clipShape(Capsule())
                                        }
                                        ProgressView(value: item.progressFraction)
                                            .tint(AmarTheme.emeraldAccent)
                                    }
                                    .padding(.bottom, 6)
                                }
                                Text(item.lessonTitle)
                                    .font(.subheadline.weight(.bold))
                                    .foregroundStyle(.primary)
                                    .lineLimit(1)
                                if !item.courseTitle.isEmpty {
                                    Text(item.courseTitle)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .lineLimit(1)
                                }
                            }
                            .frame(width: 232, alignment: .leading)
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

            if isLoading && providers.isEmpty && unassignedCourses.isEmpty {
                HStack(spacing: 12) {
                    ShimmerPlaceholder(height: 92)
                    ShimmerPlaceholder(height: 92)
                }
            } else {
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
                    ForEach(providers) { provider in
                        let providerLabel = appState.language == .bangla ? provider.banglaName : provider.name
                        NavigationLink {
                            CoursesCatalogView(providerSlug: provider.slug, titleOverride: providerLabel, onPlayLesson: onPlayLesson)
                        } label: {
                            HStack(spacing: 10) {
                                ProviderLogoView(provider: provider, size: 46)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(providerLabel)
                                        .font(.subheadline.bold())
                                        .foregroundStyle(.primary)
                                        .lineLimit(1)
                                    let count = provider.courses.isEmpty ? provider.courseCount : provider.courses.count
                                    if let count {
                                        Text("\(count) course\(count == 1 ? "" : "s")")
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

                    if !unassignedCourses.isEmpty {
                        NavigationLink {
                            CoursesCatalogView(
                                providerSlug: CatalogStructure.unassignedProviderSlug,
                                titleOverride: appState.strings.otherCoursesTitle,
                                onPlayLesson: onPlayLesson
                            )
                        } label: {
                            HStack(spacing: 10) {
                                ZStack {
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .fill(AmarTheme.secondary(for: scheme).opacity(0.16))
                                        .frame(width: 46, height: 46)
                                    Image(systemName: "square.grid.2x2.fill")
                                        .foregroundColor(AmarTheme.secondary(for: scheme))
                                }
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(appState.strings.otherCoursesTitle)
                                        .font(.subheadline.bold())
                                        .foregroundStyle(.primary)
                                        .lineLimit(1)
                                    Text("\(unassignedCourses.count) course\(unassignedCourses.count == 1 ? "" : "s")")
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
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
                                Label(
                                    course.isExpired ? appState.strings.expiredLabel : appState.strings.enrolledBadge,
                                    systemImage: course.isExpired ? "clock.badge.exclamationmark" : "checkmark.seal.fill"
                                )
                                .font(.caption2.bold())
                                .foregroundColor(course.isExpired ? AmarTheme.roseError : AmarTheme.secondary(for: scheme))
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
        async let catalogTask: CatalogStructure = appState.refreshCatalogStructure()
        async let myTask = appState.isAuthenticated ? (try? appState.api.fetchMyCourses()) : nil

        do {
            _ = try await catalogTask
        } catch {
            errorMessage = error.localizedDescription
        }
        enrolledCourses = (await myTask) ?? []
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
    @State private var selectedSlug: String?
    @State private var didInitSlug = false
    @State private var query = ""
    @State private var isLoading = true
    @State private var errorMessage: String?

    private var catalog: CatalogStructure {
        appState.catalogStructure ?? CatalogStructure(providers: [], unassignedCourses: [], isFromOfflineCache: false)
    }

    private var activeSlug: String? {
        didInitSlug ? selectedSlug : providerSlug
    }

    private var scopedCourses: [Course] {
        catalog.courses(forProviderSlug: activeSlug)
    }

    private var filteredCourses: [Course] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return scopedCourses }
        return scopedCourses.filter {
            $0.title.localizedCaseInsensitiveContains(trimmed) ||
            $0.description.localizedCaseInsensitiveContains(trimmed)
        }
    }

    private var navigationHeaderTitle: String {
        if let slug = activeSlug {
            if slug == CatalogStructure.unassignedProviderSlug {
                return appState.strings.otherCoursesTitle
            }
            if let provider = catalog.providers.first(where: { $0.slug.caseInsensitiveCompare(slug) == .orderedSame }) {
                return appState.language == .bangla ? provider.banglaName : provider.name
            }
        }
        return titleOverride ?? appState.strings.featuredCoursesTitle
    }

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 12) {
                if appState.isOfflineMode || catalog.isFromOfflineCache {
                    HStack(spacing: 8) {
                        Image(systemName: "wifi.slash")
                            .foregroundColor(AmarTheme.secondary(for: scheme))
                        Text(appState.strings.offlineCatalogNotice)
                            .font(.caption)
                        Spacer()
                    }
                    .padding(10)
                    .background(AmarTheme.secondary(for: scheme).opacity(0.12))
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                if !catalog.providers.isEmpty || !catalog.unassignedCourses.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            providerChip(label: "All", slug: nil)
                            ForEach(catalog.providers) { provider in
                                let label = appState.language == .bangla ? provider.banglaName : provider.name
                                providerChip(label: label, slug: provider.slug)
                            }
                            if !catalog.unassignedCourses.isEmpty {
                                providerChip(label: appState.strings.otherCoursesTitle, slug: CatalogStructure.unassignedProviderSlug)
                            }
                        }
                    }
                }

                if isLoading && filteredCourses.isEmpty {
                    ShimmerPlaceholder(height: 88)
                    ShimmerPlaceholder(height: 88)
                    ShimmerPlaceholder(height: 88)
                } else if let errorMessage, filteredCourses.isEmpty {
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
        .navigationTitle(navigationHeaderTitle)
        .searchable(text: $query, prompt: appState.strings.searchCoursesPlaceholder)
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
            if !didInitSlug {
                selectedSlug = providerSlug
                didInitSlug = true
            }
        }
        .refreshable { await load() }
        .task { await load() }
    }

    private func providerChip(label: String, slug: String?) -> some View {
        let isSelected = (activeSlug ?? "") == (slug ?? "")
        return Button {
            didInitSlug = true
            selectedSlug = slug
        } label: {
            Text(label)
                .font(.caption.weight(.semibold))
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(isSelected ? AmarTheme.primary(for: scheme) : AmarTheme.surface(for: scheme))
                .foregroundColor(isSelected ? .white : .primary)
                .overlay(
                    Capsule().stroke(isSelected ? Color.clear : AmarTheme.border(for: scheme), lineWidth: 1)
                )
                .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }

    private func load() async {
        isLoading = true
        errorMessage = nil
        do {
            _ = try await appState.refreshCatalogStructure()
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
                                    Label(
                                        course.isExpired ? appState.strings.expiredLabel : appState.strings.enrolledBadge,
                                        systemImage: course.isExpired ? "clock.badge.exclamationmark" : "checkmark.seal.fill"
                                    )
                                    .font(.caption2.bold())
                                    .foregroundColor(course.isExpired ? AmarTheme.roseError : AmarTheme.secondary(for: scheme))
                                    if let exp = course.expiresAt, !exp.isEmpty {
                                        Text("Access until \(exp.prefix(10))")
                                            .font(.caption2)
                                            .foregroundStyle(course.isExpired ? AmarTheme.roseError : .secondary)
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
