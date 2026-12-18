package com.example.feature.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.example.R
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface StudyWidgetEntryPoint {
    fun studyWidgetStore(): StudyWidgetStore
    fun studyWidgetSyncController(): StudyWidgetSyncController
}

class StudyWidget(
    private val previewStateOverride: StudyWidgetRenderState? = null
) : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, STANDARD_SIZE, WIDE_SIZE)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = previewStateOverride ?: run {
            val appWidgetId = runCatching {
                GlanceAppWidgetManager(context).getAppWidgetId(id)
            }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)

            val store = runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    StudyWidgetEntryPoint::class.java
                ).studyWidgetStore()
            }.getOrElse { StudyWidgetStore(context.applicationContext) }

            store.resolveRenderState(appWidgetId)
        }

        provideContent {
            GlanceTheme {
                StudyWidgetContent(state = state)
            }
        }
    }

    companion object {
        val COMPACT_SIZE = DpSize(180.dp, 96.dp)
        val STANDARD_SIZE = DpSize(250.dp, 120.dp)
        val WIDE_SIZE = DpSize(320.dp, 150.dp)
    }
}

@Composable
private fun StudyWidgetContent(state: StudyWidgetRenderState) {
    val context = LocalContext.current
    val size = LocalSize.current
    val isCompact = size.width < 230.dp || size.height < 112.dp
    val showProgress = state.progressPercent != null && size.height >= 112.dp

    val primaryAction = resolvePrimaryAction(context, state)
    val headerAction = resolveHeaderAction(context, state)
    val secondaryAction = resolveSecondaryAction(context, state)

    val configureIntent = Intent(context, StudyWidgetConfigureActivity::class.java).apply {
        action = AppWidgetManager.ACTION_APPWIDGET_CONFIGURE
        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, state.appWidgetId)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .cornerRadius(20.dp)
            .background(GlanceTheme.colors.surface)
            .padding(horizontal = if (isCompact) 12.dp else 14.dp, vertical = if (isCompact) 10.dp else 12.dp),
        verticalAlignment = Alignment.Vertical.Top
    ) {
        // Header: Brand icon + Subject Badge + Progress % / Refresh
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Row(
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(headerAction),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_amarstudy_logo),
                    contentDescription = "AmarStudy",
                    modifier = GlanceModifier
                        .size(20.dp)
                        .cornerRadius(6.dp)
                )
                Spacer(modifier = GlanceModifier.width(7.dp))
                Box(
                    modifier = GlanceModifier
                        .cornerRadius(999.dp)
                        .background(GlanceTheme.colors.primaryContainer)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = state.badgeText,
                        maxLines = 1,
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimaryContainer,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }

            if (state.progressPercent != null) {
                Spacer(modifier = GlanceModifier.width(6.dp))
                Text(
                    text = "${state.progressPercent}%",
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.primary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            if (!isCompact && state.appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                Spacer(modifier = GlanceModifier.width(4.dp))
                Box(
                    modifier = GlanceModifier
                        .cornerRadius(999.dp)
                        .background(GlanceTheme.colors.secondaryContainer)
                        .clickable(actionStartActivity(configureIntent))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Subject",
                        maxLines = 1,
                        style = TextStyle(
                            color = GlanceTheme.colors.onSecondaryContainer,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    )
                }
            }
        }

        Spacer(modifier = GlanceModifier.height(if (isCompact) 6.dp else 8.dp))

        // Lesson headline & subtitle
        Column(
            modifier = GlanceModifier
                .fillMaxWidth()
                .defaultWeight()
                .clickable(primaryAction),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Text(
                text = state.headline,
                maxLines = if (isCompact) 1 else 2,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = if (isCompact) 13.sp else 15.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            if (state.subtitle.isNotBlank()) {
                Spacer(modifier = GlanceModifier.height(2.dp))
                Text(
                    text = state.subtitle,
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Normal
                    )
                )
            }
        }

        val progressPct = state.progressPercent
        if (showProgress && progressPct != null) {
            Spacer(modifier = GlanceModifier.height(6.dp))
            LinearProgressIndicator(
                progress = (progressPct.coerceIn(0, 100)) / 100f,
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .cornerRadius(999.dp),
                color = GlanceTheme.colors.primary,
                backgroundColor = GlanceTheme.colors.surfaceVariant
            )
        }

        Spacer(modifier = GlanceModifier.height(if (isCompact) 6.dp else 8.dp))

        // Action Pills Row: Primary (Resume / Start) + Secondary (Next Lesson)
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Box(
                modifier = GlanceModifier
                    .defaultWeight()
                    .height(if (isCompact) 34.dp else 38.dp)
                    .cornerRadius(999.dp)
                    .background(GlanceTheme.colors.primary)
                    .clickable(primaryAction)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = state.primaryActionLabel,
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.onPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            if (secondaryAction != null) {
                Spacer(modifier = GlanceModifier.width(8.dp))
                Box(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .height(if (isCompact) 34.dp else 38.dp)
                        .cornerRadius(999.dp)
                        .background(GlanceTheme.colors.secondaryContainer)
                        .clickable(secondaryAction)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isCompact && state.nextLesson != null) "Next" else state.nextActionLabel,
                        maxLines = 1,
                        style = TextStyle(
                            color = GlanceTheme.colors.onSecondaryContainer,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
        }
    }
}

private fun resolvePrimaryAction(context: Context, state: StudyWidgetRenderState): Action {
    return when {
        state.mode == WidgetDisplayMode.SIGNED_OUT ->
            actionStartActivity(WidgetLaunchCoordinator.buildLoginIntent(context))
        state.primaryLesson != null ->
            actionStartActivity(
                WidgetLaunchCoordinator.buildPlayerIntent(
                    context = context,
                    lesson = state.primaryLesson,
                    slotKey = "primary_${state.appWidgetId}"
                )
            )
        state.subjectTargetId != null ->
            actionStartActivity(
                WidgetLaunchCoordinator.buildSubjectIntent(
                    context = context,
                    courseId = state.subjectTargetCourseId ?: 0L,
                    subjectId = state.subjectTargetId,
                    subjectTitle = state.subjectTargetTitle ?: state.badgeText,
                    courseTitle = state.subjectTargetCourseTitle.orEmpty()
                )
            )
        else -> actionStartActivity(WidgetLaunchCoordinator.buildHomeIntent(context))
    }
}

private fun resolveSecondaryAction(context: Context, state: StudyWidgetRenderState): Action? {
    if (state.mode == WidgetDisplayMode.SIGNED_OUT) return null
    state.nextLesson?.let { next ->
        return actionStartActivity(
            WidgetLaunchCoordinator.buildPlayerIntent(
                context = context,
                lesson = next,
                slotKey = "next_${state.appWidgetId}"
            )
        )
    }
    if (state.primaryLesson != null && state.subjectTargetId != null) {
        return actionStartActivity(
            WidgetLaunchCoordinator.buildSubjectIntent(
                context = context,
                courseId = state.subjectTargetCourseId ?: 0L,
                subjectId = state.subjectTargetId,
                subjectTitle = state.subjectTargetTitle ?: state.badgeText,
                courseTitle = state.subjectTargetCourseTitle.orEmpty()
            )
        )
    }
    return null
}

private fun resolveHeaderAction(context: Context, state: StudyWidgetRenderState): Action {
    if (state.mode == WidgetDisplayMode.SIGNED_OUT) {
        return actionStartActivity(WidgetLaunchCoordinator.buildLoginIntent(context))
    }
    return if (state.subjectTargetId != null) {
        actionStartActivity(
            WidgetLaunchCoordinator.buildSubjectIntent(
                context = context,
                courseId = state.subjectTargetCourseId ?: 0L,
                subjectId = state.subjectTargetId,
                subjectTitle = state.subjectTargetTitle ?: state.badgeText,
                courseTitle = state.subjectTargetCourseTitle.orEmpty()
            )
        )
    } else {
        actionStartActivity(WidgetLaunchCoordinator.buildHomeIntent(context))
    }
}

class RefreshStudyWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        StudyWidget().update(context, glanceId)
    }
}
