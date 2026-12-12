package com.example.data.repository

import com.example.domain.repository.AuthRepository
import com.example.domain.repository.BookmarkRepository
import com.example.domain.repository.CourseRepository
import com.example.domain.repository.CurriculumRepository
import com.example.domain.repository.HealthRepository
import com.example.domain.repository.LectureSheetOpener
import com.example.domain.repository.LessonBookmarkRepository
import com.example.domain.repository.LessonMaterialsRepository
import com.example.domain.repository.McqRepository
import com.example.domain.repository.PlaybackRepository
import com.example.domain.repository.UserPreferencesRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    @Singleton
    abstract fun bindCourseRepository(impl: CourseRepositoryImpl): CourseRepository

    @Binds
    @Singleton
    abstract fun bindHealthRepository(impl: HealthRepositoryImpl): HealthRepository

    @Binds
    @Singleton
    abstract fun bindCurriculumRepository(impl: LiveCurriculumRepositoryImpl): CurriculumRepository

    @Binds
    @Singleton
    abstract fun bindPlaybackRepository(impl: AuthorizedPlaybackRepositoryImpl): PlaybackRepository

    @Binds
    @Singleton
    abstract fun bindBookmarkRepository(impl: BookmarkRepositoryImpl): BookmarkRepository

    @Binds
    @Singleton
    abstract fun bindLessonBookmarkRepository(impl: SyncedLessonBookmarkRepositoryImpl): LessonBookmarkRepository

    @Binds
    @Singleton
    abstract fun bindUserPreferencesRepository(impl: UserPreferencesRepositoryImpl): UserPreferencesRepository

    @Binds
    @Singleton
    abstract fun bindMcqRepository(impl: McqRepositoryImpl): McqRepository

    @Binds
    @Singleton
    abstract fun bindLessonMaterialsRepository(impl: WorkerLessonMaterialsRepository): LessonMaterialsRepository

    @Binds
    @Singleton
    abstract fun bindLectureSheetOpener(impl: AndroidLectureSheetOpener): LectureSheetOpener
}
