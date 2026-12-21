package com.example.core.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.core.common.LocalAppStrings
import com.example.core.security.SessionEvent
import com.example.domain.model.AppLanguage
import com.example.feature.aitutor.AskGeminiScreen
import com.example.feature.auth.LoginScreen
import com.example.feature.auth.SplashScreen
import com.example.feature.bookmarks.SavedScreen
import com.example.feature.coursedetails.ChapterDetailsScreen
import com.example.feature.coursedetails.CourseDetailsScreen
import com.example.feature.coursedetails.DocumentViewerScreen
import com.example.feature.coursedetails.LessonDetailsScreen
import com.example.feature.coursedetails.SubjectDetailsScreen
import com.example.feature.courses.CoursesCatalogScreen
import com.example.feature.downloads.DownloadsScreen
import com.example.feature.home.HomeScreen
import com.example.feature.mcq.McqPracticeScreen
import com.example.feature.mycourses.MyCoursesScreen
import com.example.feature.player.VideoPlayerScreen
import com.example.feature.profile.ProfileScreen
import com.example.feature.widget.StudyWidgetLaunchRequest
import kotlinx.coroutines.flow.SharedFlow

private data class TopLevelTab(
    val route: Any,
    val contentLabel: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun AmarCoursesAppRoot(
    language: AppLanguage,
    sessionEvents: SharedFlow<SessionEvent>,
    pendingWidgetRequest: StudyWidgetLaunchRequest? = null,
    onConsumeWidgetRequest: (Long) -> Unit = {},
    navController: NavHostController = rememberNavController()
) {
    val strings = LocalAppStrings.current
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val topLevelTabs = listOf(
        TopLevelTab(
            route = HomeRoute,
            contentLabel = strings.navHome,
            selectedIcon = Icons.Rounded.Home,
            unselectedIcon = Icons.Outlined.Home,
            testTag = "nav_home"
        ),
        TopLevelTab(
            route = MyCoursesRoute,
            contentLabel = strings.navMyCourses,
            selectedIcon = Icons.Rounded.School,
            unselectedIcon = Icons.Outlined.School,
            testTag = "nav_my_courses"
        ),
        TopLevelTab(
            route = AskAiRoute,
            contentLabel = strings.navAskAi,
            selectedIcon = Icons.Rounded.AutoAwesome,
            unselectedIcon = Icons.Outlined.AutoAwesome,
            testTag = "nav_ask_ai"
        ),
        TopLevelTab(
            route = McqPracticeRoute,
            contentLabel = strings.navPractice,
            selectedIcon = Icons.Rounded.Quiz,
            unselectedIcon = Icons.Outlined.Quiz,
            testTag = "nav_mcq"
        ),
        TopLevelTab(
            route = SavedRoute,
            contentLabel = strings.navSaved,
            selectedIcon = Icons.Rounded.Bookmark,
            unselectedIcon = Icons.Outlined.BookmarkBorder,
            testTag = "nav_saved"
        ),
        TopLevelTab(
            route = ProfileRoute,
            contentLabel = strings.navProfile,
            selectedIcon = Icons.Rounded.Person,
            unselectedIcon = Icons.Outlined.PersonOutline,
            testTag = "nav_profile"
        )
    )

    val showTopLevelChrome = currentDestination != null && (
        currentDestination.hasRoute(HomeRoute::class) ||
            currentDestination.hasRoute(MyCoursesRoute::class) ||
            currentDestination.hasRoute(SavedRoute::class) ||
            currentDestination.hasRoute(AskAiRoute::class) ||
            currentDestination.hasRoute(McqPracticeRoute::class) ||
            currentDestination.hasRoute(ProfileRoute::class)
        )

    // Centralized HTTP 401 session expiration handler
    LaunchedEffect(sessionEvents) {
        sessionEvents.collect { event ->
            if (event is SessionEvent.Expired) {
                val alreadyOnAuth = currentDestination?.hasRoute(LoginRoute::class) == true ||
                    currentDestination?.hasRoute(SplashRoute::class) == true
                if (!alreadyOnAuth) {
                    navController.navigate(LoginRoute(sessionExpired = true)) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    // Consume Study Widget deep links once navigation moves past SplashRoute (and LoginRoute for lesson/subject targets).
    LaunchedEffect(pendingWidgetRequest, currentDestination) {
        val request = pendingWidgetRequest ?: return@LaunchedEffect
        val dest = currentDestination ?: return@LaunchedEffect
        if (dest.hasRoute(SplashRoute::class)) return@LaunchedEffect

        when (request) {
            is StudyWidgetLaunchRequest.Login -> {
                if (!dest.hasRoute(LoginRoute::class)) {
                    navController.navigate(LoginRoute(sessionExpired = false)) {
                        launchSingleTop = true
                    }
                }
                onConsumeWidgetRequest(request.requestId)
            }
            is StudyWidgetLaunchRequest.Home -> {
                if (dest.hasRoute(LoginRoute::class)) return@LaunchedEffect
                if (!dest.hasRoute(HomeRoute::class)) {
                    navController.navigate(HomeRoute) {
                        popUpTo<HomeRoute> { inclusive = false }
                        launchSingleTop = true
                    }
                }
                onConsumeWidgetRequest(request.requestId)
            }
            is StudyWidgetLaunchRequest.Subject -> {
                if (dest.hasRoute(LoginRoute::class)) return@LaunchedEffect
                if (request.courseId > 0L) {
                    navController.navigate(
                        SubjectDetailsRoute(
                            courseId = request.courseId,
                            subjectId = request.subjectId,
                            subjectTitle = request.subjectTitle,
                            courseTitle = request.courseTitle
                        )
                    ) {
                        launchSingleTop = true
                    }
                } else {
                    navController.navigate(HomeRoute) { launchSingleTop = true }
                }
                onConsumeWidgetRequest(request.requestId)
            }
            is StudyWidgetLaunchRequest.Player -> {
                if (dest.hasRoute(LoginRoute::class)) return@LaunchedEffect
                if (dest.hasRoute(VideoPlayerRoute::class)) {
                    navController.popBackStack()
                }
                navController.navigate(
                    VideoPlayerRoute(
                        lessonId = request.lessonId,
                        courseId = request.courseId,
                        lessonTitle = request.lessonTitle,
                        courseTitle = request.courseTitle,
                        previewKey = null,
                        offlineOnly = false
                    )
                ) {
                    launchSingleTop = true
                }
                onConsumeWidgetRequest(request.requestId)
            }
        }
    }

    val navigateToTab: (Any) -> Unit = { target ->
        if (currentDestination?.hasRoute(target::class) != true) {
            navController.navigate(target) {
                popUpTo<HomeRoute> {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        if (useNavigationRail && showTopLevelChrome) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    header = {
                        com.example.core.designsystem.components.AmarStudyLogoBadge(
                            size = 40.dp,
                            cornerRadius = 11.dp,
                            innerPadding = 5.dp,
                            shadowElevation = 2.dp,
                            contentDescription = strings.appName,
                            modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
                        )
                    }
                ) {
                    topLevelTabs.forEach { tab ->
                        val isSelected = currentDestination.hasRoute(tab.route::class)
                        NavigationRailItem(
                            selected = isSelected,
                            onClick = { navigateToTab(tab.route) },
                            icon = {
                                Icon(
                                    imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.contentLabel
                                )
                            },
                            label = if (tab.route is McqPracticeRoute) ({ Text(tab.contentLabel) }) else null,
                            alwaysShowLabel = tab.route is McqPracticeRoute,
                            modifier = Modifier.testTag(tab.testTag)
                        )
                    }
                }
                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    modifier = Modifier.weight(1f)
                ) { innerPadding ->
                    AmarCoursesNavHost(
                        navController = navController,
                        language = language,
                        onNavigateToTab = navigateToTab,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                    )
                }
            }
        } else {
            Scaffold(
                contentWindowInsets = if (showTopLevelChrome) WindowInsets.safeDrawing else WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (showTopLevelChrome) {
                        DockedStudyNavBar(
                            tabs = topLevelTabs,
                            isTabSelected = { tab -> currentDestination.hasRoute(tab.route::class) },
                            onTabSelected = { tab -> navigateToTab(tab.route) }
                        )
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                ) {
                    AmarCoursesNavHost(
                        navController = navController,
                        language = language,
                        onNavigateToTab = navigateToTab,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun DockedStudyNavBar(
    tabs: List<TopLevelTab>,
    isTabSelected: (TopLevelTab) -> Boolean,
    onTabSelected: (TopLevelTab) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { tab ->
                    val selected = isTabSelected(tab)
                    val pillColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color.Transparent
                        },
                        animationSpec = spring(),
                        label = "navPillColor"
                    )
                    val contentTint by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = spring(),
                        label = "navContentTint"
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(60.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .semantics {
                                this.selected = selected
                                this.contentDescription = tab.contentLabel
                            }
                            .testTag(tab.testTag)
                            .clickable(
                                role = Role.Tab,
                                onClick = { onTabSelected(tab) }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .widthIn(min = 48.dp)
                                .height(30.dp)
                                .clip(CircleShape)
                                .background(pillColor)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = null,
                                tint = contentTint,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Text(
                            text = tab.contentLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = contentTint,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AmarCoursesNavHost(
    navController: NavHostController,
    language: AppLanguage,
    onNavigateToTab: (Any) -> Unit,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = SplashRoute,
        modifier = modifier
    ) {
        composable<SplashRoute> {
            SplashScreen(
                onNavigateToHome = {
                    navController.navigate(HomeRoute) {
                        popUpTo(SplashRoute) { inclusive = true }
                    }
                },
                onOpenDownloads = { navController.navigate(DownloadsRoute) { launchSingleTop = true } },
                onNavigateToLogin = { expired ->
                    navController.navigate(LoginRoute(sessionExpired = expired)) {
                        popUpTo(SplashRoute) { inclusive = true }
                    }
                }
            )
        }

        composable<LoginRoute> { entry ->
            val args = entry.toRoute<LoginRoute>()
            LoginScreen(
                sessionExpired = args.sessionExpired,
                onLoginSuccess = {
                    navController.navigate(HomeRoute) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }

        composable<HomeRoute> {
            HomeScreen(
                language = language,
                onCourseClick = { courseId ->
                    navController.navigate(CourseDetailsRoute(courseId))
                },
                onSeeAllCourses = {
                    navController.navigate(CoursesCatalogRoute)
                },
                onProviderClick = { providerSlug, providerName ->
                    navController.navigate(ProviderCoursesRoute(providerSlug, providerName))
                },
                onResumeLesson = { lessonId, courseId, lessonTitle, courseTitle, previewKey ->
                    navController.navigate(
                        VideoPlayerRoute(
                            lessonId = lessonId,
                            courseId = courseId,
                            lessonTitle = lessonTitle,
                            courseTitle = courseTitle,
                            previewKey = previewKey
                        )
                    )
                },
                onProfileClick = { onNavigateToTab(ProfileRoute) },
                onSeeAllMyCourses = { onNavigateToTab(MyCoursesRoute) },
                onOpenAskAi = { onNavigateToTab(AskAiRoute) },
                onOpenMcqPractice = { navController.navigate(McqPracticeRoute) },
                onOpenDownloads = { navController.navigate(DownloadsRoute) }
            )
        }

        composable<MyCoursesRoute> {
            MyCoursesScreen(
                onCourseClick = { courseId ->
                    navController.navigate(CourseDetailsRoute(courseId))
                },
                onExploreCatalog = {
                    navController.navigate(CoursesCatalogRoute)
                },
                onSignInClick = {
                    navController.navigate(LoginRoute(sessionExpired = false))
                }
            )
        }

        composable<SavedRoute> {
            SavedScreen(
                language = language,
                onCourseClick = { courseId ->
                    navController.navigate(CourseDetailsRoute(courseId))
                },
                onLessonClick = { lessonId, courseId, chapterId, courseTitle ->
                    navController.navigate(LessonDetailsRoute(lessonId, courseId, chapterId, courseTitle))
                },
                onExploreCatalog = {
                    navController.navigate(CoursesCatalogRoute)
                },
                onSignInClick = {
                    navController.navigate(LoginRoute(sessionExpired = false))
                }
            )
        }

        composable<AskAiRoute> {
            AskGeminiScreen(
                showBackButton = false
            )
        }

        composable<CourseAskAiRoute> { entry ->
            val args = entry.toRoute<CourseAskAiRoute>()
            AskGeminiScreen(
                courseContext = args.courseTitle,
                showBackButton = true,
                onBack = { navController.popBackStack() }
            )
        }

        composable<ProfileRoute> {
            ProfileScreen(
                onLoggedOut = {
                    navController.navigate(LoginRoute(sessionExpired = false)) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onSignInClick = {
                    navController.navigate(LoginRoute(sessionExpired = false))
                },
                onOpenDownloads = {
                    navController.navigate(DownloadsRoute)
                }
            )
        }

        composable<CoursesCatalogRoute> {
            CoursesCatalogScreen(
                language = language,
                onNavigateBack = { navController.popBackStack() },
                onCourseClick = { courseId ->
                    navController.navigate(CourseDetailsRoute(courseId))
                }
            )
        }

        composable<ProviderCoursesRoute> { entry ->
            val args = entry.toRoute<ProviderCoursesRoute>()
            CoursesCatalogScreen(
                language = language,
                titleOverride = args.providerName,
                providerSlug = args.providerSlug,
                onNavigateBack = { navController.popBackStack() },
                onCourseClick = { courseId ->
                    navController.navigate(CourseDetailsRoute(courseId))
                }
            )
        }

        composable<CourseDetailsRoute> { entry ->
            val args = entry.toRoute<CourseDetailsRoute>()
            CourseDetailsScreen(
                courseId = args.courseId,
                language = language,
                onNavigateBack = { navController.popBackStack() },
                onSubjectClick = { courseId, subjectId, subjectTitle, courseTitle ->
                    navController.navigate(
                        SubjectDetailsRoute(courseId, subjectId, subjectTitle, courseTitle)
                    )
                },
                onPlaySamplePreview = { courseId, courseTitle, previewKey ->
                    navController.navigate(
                        VideoPlayerRoute(
                            lessonId = -1L,
                            courseId = courseId,
                            lessonTitle = "Sample Stream Preview",
                            courseTitle = courseTitle,
                            previewKey = previewKey
                        )
                    )
                },
                onSignInClick = {
                    navController.navigate(LoginRoute(sessionExpired = false))
                },
                onAskGeminiAboutCourse = { courseTitle ->
                    navController.navigate(CourseAskAiRoute(courseTitle))
                },
                onChapterClick = { courseId, subjectId, chapterId, chapterTitle, courseTitle ->
                    navController.navigate(
                        ChapterDetailsRoute(courseId, subjectId, chapterId, chapterTitle, courseTitle)
                    )
                },
                onLessonClick = { lessonId, courseId, chapterId, courseTitle ->
                    navController.navigate(
                        LessonDetailsRoute(lessonId, courseId, chapterId, courseTitle)
                    )
                },
                onPlayLesson = { lessonId, courseId, lessonTitle, courseTitle ->
                    navController.navigate(
                        VideoPlayerRoute(
                            lessonId = lessonId,
                            courseId = courseId,
                            lessonTitle = lessonTitle,
                            courseTitle = courseTitle,
                            previewKey = null
                        )
                    )
                }
            )
        }

        composable<SubjectDetailsRoute> { entry ->
            val args = entry.toRoute<SubjectDetailsRoute>()
            SubjectDetailsScreen(
                courseId = args.courseId,
                subjectId = args.subjectId,
                subjectTitle = args.subjectTitle,
                courseTitle = args.courseTitle,
                onNavigateBack = { navController.popBackStack() },
                onChapterClick = { courseId, subjectId, chapterId, chapterTitle, courseTitle ->
                    navController.navigate(
                        ChapterDetailsRoute(courseId, subjectId, chapterId, chapterTitle, courseTitle)
                    )
                },
                onLessonClick = { lessonId, courseId, chapterId, courseTitle ->
                    navController.navigate(
                        LessonDetailsRoute(lessonId, courseId, chapterId, courseTitle)
                    )
                },
                onPlayLesson = { lessonId, courseId, lessonTitle, courseTitle ->
                    navController.navigate(
                        VideoPlayerRoute(
                            lessonId = lessonId,
                            courseId = courseId,
                            lessonTitle = lessonTitle,
                            courseTitle = courseTitle,
                            previewKey = null
                        )
                    )
                }
            )
        }

        composable<ChapterDetailsRoute> { entry ->
            val args = entry.toRoute<ChapterDetailsRoute>()
            ChapterDetailsScreen(
                courseId = args.courseId,
                chapterId = args.chapterId,
                chapterTitle = args.chapterTitle,
                courseTitle = args.courseTitle,
                onNavigateBack = { navController.popBackStack() },
                onLessonClick = { lessonId, courseId, chapterId, courseTitle ->
                    navController.navigate(
                        LessonDetailsRoute(lessonId, courseId, chapterId, courseTitle)
                    )
                },
                onPlayLesson = { lessonId, courseId, lessonTitle, courseTitle ->
                    navController.navigate(
                        VideoPlayerRoute(
                            lessonId = lessonId,
                            courseId = courseId,
                            lessonTitle = lessonTitle,
                            courseTitle = courseTitle,
                            previewKey = null
                        )
                    )
                }
            )
        }

        composable<LessonDetailsRoute> { entry ->
            val args = entry.toRoute<LessonDetailsRoute>()
            LessonDetailsScreen(
                lessonId = args.lessonId,
                courseId = args.courseId,
                chapterId = args.chapterId,
                courseTitle = args.courseTitle,
                onNavigateBack = { navController.popBackStack() },
                onPlayLesson = { lessonId, courseId, lessonTitle, courseTitle ->
                    navController.navigate(
                        VideoPlayerRoute(
                            lessonId = lessonId,
                            courseId = courseId,
                            lessonTitle = lessonTitle,
                            courseTitle = courseTitle,
                            previewKey = null
                        )
                    )
                },
                onDocumentClick = { lessonId, title, type, summary ->
                    navController.navigate(DocumentViewerRoute(lessonId, title, type, summary))
                }
            )
        }

        composable<VideoPlayerRoute> { entry ->
            val args = entry.toRoute<VideoPlayerRoute>()
            VideoPlayerScreen(
                lessonId = args.lessonId,
                courseId = args.courseId,
                lessonTitle = args.lessonTitle,
                courseTitle = args.courseTitle,
                previewKey = args.previewKey,
                offlineOnly = args.offlineOnly,
                onNavigateBack = { navController.popBackStack() },
                onOpenDocument = { lessonId, title, type, summary ->
                    navController.navigate(DocumentViewerRoute(lessonId, title, type, summary))
                }
            )
        }

        composable<DocumentViewerRoute> { entry ->
            val args = entry.toRoute<DocumentViewerRoute>()
            DocumentViewerScreen(
                lessonId = args.lessonId,
                documentTitle = args.documentTitle,
                documentType = args.documentType,
                summary = args.summary,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable<McqPracticeRoute> {
            McqPracticeScreen(
                onNavigateBack = { navController.popBackStack() },
                onSignInClick = {
                    navController.navigate(LoginRoute(sessionExpired = false))
                }
            )
        }

        composable<DownloadsRoute> {
            DownloadsScreen(
                onNavigateBack = { navController.popBackStack() },
                onPlayOfflineLesson = { lessonId, courseId, lessonTitle, courseTitle ->
                    navController.navigate(
                        VideoPlayerRoute(
                            lessonId = lessonId,
                            courseId = courseId,
                            lessonTitle = lessonTitle,
                            courseTitle = courseTitle,
                            offlineOnly = true
                        )
                    )
                }
            )
        }
    }
}
