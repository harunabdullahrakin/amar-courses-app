package com.example.data.repository

import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.core.network.safeApiCall
import com.example.data.model.toDomain
import com.example.data.remote.AmarCoursesApiService
import com.example.domain.model.Course
import com.example.domain.model.EnrolledCourse
import com.example.domain.model.HealthStatus
import com.example.domain.repository.CourseRepository
import com.example.domain.repository.HealthRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CourseRepositoryImpl @Inject constructor(
    private val apiService: AmarCoursesApiService
) : CourseRepository {

    override suspend fun getPublicCourses(): AppResult<List<Course>> {
        return when (val result = safeApiCall { apiService.getPublicCourses() }) {
            is AppResult.Success -> {
                val list = result.data.courses.orEmpty().map { it.toDomain() }
                AppResult.Success(list)
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun getProviderCourses(slug: String): AppResult<List<Course>> {
        return when (val result = safeApiCall { apiService.getProviderCourses(slug) }) {
            is AppResult.Success -> {
                val list = result.data.courses.orEmpty().map { it.toDomain() }
                AppResult.Success(list)
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun getCourseDetails(courseId: Long): AppResult<Course> {
        return when (val result = safeApiCall { apiService.getCourseDetails(courseId) }) {
            is AppResult.Success -> {
                val course = result.data.course?.toDomain()
                if (course != null) {
                    AppResult.Success(course)
                } else {
                    AppResult.Error(
                        message = "Course details were unavailable.",
                        kind = ErrorKind.SERVER
                    )
                }
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun getMyCourses(): AppResult<List<EnrolledCourse>> {
        return when (val result = safeApiCall { apiService.getMyCourses() }) {
            is AppResult.Success -> {
                val list = result.data.courses.orEmpty().map { it.toDomain() }
                AppResult.Success(list)
            }
            is AppResult.Error -> result
        }
    }
}

@Singleton
class HealthRepositoryImpl @Inject constructor(
    private val apiService: AmarCoursesApiService
) : HealthRepository {

    override suspend fun checkHealth(): AppResult<HealthStatus> {
        val start = System.currentTimeMillis()
        return when (val result = safeApiCall { apiService.checkHealth() }) {
            is AppResult.Success -> {
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                val response = result.data
                val statusLabel = if (response.isSuccessful) {
                    "HTTP ${response.code()} OK"
                } else {
                    "HTTP ${response.code()}"
                }
                AppResult.Success(
                    HealthStatus(
                        isHealthy = response.isSuccessful,
                        latencyMs = elapsed,
                        statusText = statusLabel
                    )
                )
            }
            is AppResult.Error -> result
        }
    }
}
