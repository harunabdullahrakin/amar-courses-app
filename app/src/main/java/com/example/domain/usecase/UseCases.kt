package com.example.domain.usecase

import com.example.core.common.AppResult
import com.example.domain.model.AuthSession
import com.example.domain.model.CatalogStructure
import com.example.domain.model.Course
import com.example.domain.model.CourseLessonsPage
import com.example.domain.model.CourseStructure
import com.example.domain.model.EnrolledCourse
import com.example.domain.model.HealthStatus
import com.example.domain.model.ProviderCategory
import com.example.domain.model.User
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.CourseRepository
import com.example.domain.repository.CurriculumRepository
import com.example.domain.repository.HealthRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject

class ValidateSessionUseCase @Inject constructor(
    private val authRepository: AuthRepository
) {
    suspend fun hasStoredSession(): Boolean = authRepository.hasStoredSession()
    suspend operator fun invoke(): AppResult<User> = authRepository.validateSession()
}

class SignInWithGoogleUseCase @Inject constructor(
    private val authRepository: AuthRepository
) {
    suspend operator fun invoke(idToken: String): AppResult<AuthSession> =
        authRepository.signInWithGoogle(idToken)
}

class LogoutUseCase @Inject constructor(
    private val authRepository: AuthRepository
) {
    suspend operator fun invoke(): AppResult<Unit> = authRepository.logout()
}

class GetProvidersUseCase @Inject constructor(
    private val curriculumRepository: CurriculumRepository
) {
    suspend operator fun invoke(): AppResult<List<ProviderCategory>> =
        curriculumRepository.getProviders()
}

class GetPublicCoursesUseCase @Inject constructor(
    private val courseRepository: CourseRepository
) {
    suspend operator fun invoke(): AppResult<List<Course>> = courseRepository.getPublicCourses()
}

class GetProviderCoursesUseCase @Inject constructor(
    private val courseRepository: CourseRepository
) {
    suspend operator fun invoke(slug: String): AppResult<List<Course>> =
        courseRepository.getProviderCourses(slug)
}

class GetCourseDetailsUseCase @Inject constructor(
    private val courseRepository: CourseRepository
) {
    suspend operator fun invoke(courseId: Long): AppResult<Course> =
        courseRepository.getCourseDetails(courseId)
}

class GetEnrolledCoursesUseCase @Inject constructor(
    private val courseRepository: CourseRepository
) {
    suspend operator fun invoke(): AppResult<List<EnrolledCourse>> = courseRepository.getMyCourses()
}

class GetCatalogStructureUseCase @Inject constructor(
    internal val curriculumRepository: CurriculumRepository
) {
    suspend operator fun invoke(): AppResult<CatalogStructure> =
        curriculumRepository.getCatalogStructure()

    suspend fun getCached(): CatalogStructure? =
        curriculumRepository.getCachedCatalogStructure()
}

class DiscoverCatalogUseCase @Inject constructor(
    private val curriculumRepository: CurriculumRepository,
    private val courseRepository: CourseRepository
) {
    suspend operator fun invoke(): AppResult<CatalogStructure> = coroutineScope {
        when (val providersResult = curriculumRepository.getProviders()) {
            is AppResult.Success -> {
                val providers = providersResult.data
                val hydratedProviders = providers.map { provider ->
                    async {
                        when (val coursesRes = courseRepository.getProviderCourses(provider.slug)) {
                            is AppResult.Success -> provider.copy(
                                courses = coursesRes.data,
                                courseCount = provider.courseCount ?: coursesRes.data.size
                            )
                            is AppResult.Error -> provider
                        }
                    }
                }.awaitAll()
                val structure = CatalogStructure(
                    providers = hydratedProviders,
                    unassignedCourses = emptyList(),
                    isFromOfflineCache = false
                )
                curriculumRepository.saveCatalogStructure(structure)
                AppResult.Success(structure)
            }
            is AppResult.Error -> {
                curriculumRepository.getCatalogStructure()
            }
        }
    }

    suspend fun getCached(): CatalogStructure? =
        curriculumRepository.getCachedCatalogStructure()
}

class GetCourseStructureUseCase @Inject constructor(
    private val curriculumRepository: CurriculumRepository
) {
    suspend operator fun invoke(courseId: Long): AppResult<CourseStructure> =
        curriculumRepository.getCourseStructure(courseId)
}

class GetCourseLessonsUseCase @Inject constructor(
    private val curriculumRepository: CurriculumRepository
) {
    suspend operator fun invoke(
        courseId: Long,
        offset: Int = 0,
        unassignedOnly: Boolean = false
    ): AppResult<CourseLessonsPage> =
        curriculumRepository.getCourseLessons(courseId, offset, unassignedOnly)
}

class CheckServerHealthUseCase @Inject constructor(
    private val healthRepository: HealthRepository
) {
    suspend operator fun invoke(): AppResult<HealthStatus> = healthRepository.checkHealth()
}
