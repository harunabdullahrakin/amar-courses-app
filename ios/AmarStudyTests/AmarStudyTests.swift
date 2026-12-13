import XCTest
@testable import AmarStudy

final class AmarStudyTests: XCTestCase {

    func testVideoSourceVisibility_isAdminOnly() {
        let student = User(id: "1", name: "Student", email: "s@amarstudy.com", role: "student")
        let guest = User(id: "2", name: "Guest", email: "g@amarstudy.com", role: "")
        let admin = User(id: "3", name: "Admin", email: "a@amarstudy.com", role: "admin")
        let superAdmin = User(id: "4", name: "Super", email: "sa@amarstudy.com", role: "SUPER_ADMIN")

        XCTAssertFalse(student.isAdmin)
        XCTAssertFalse(guest.isAdmin)
        XCTAssertTrue(admin.isAdmin)
        XCTAssertTrue(superAdmin.isAdmin)

        // Regular users NEVER see video delivery sources (Telegram / Direct / Origin)
        XCTAssertNil(VideoSourceVisibility.displayLabel(deliverySource: "telegram", isAdmin: student.isAdmin))
        XCTAssertNil(VideoSourceVisibility.displayLabel(deliverySource: "direct", isAdmin: student.isAdmin))
        XCTAssertNil(VideoSourceVisibility.displayLabel(deliverySource: "origin", isAdmin: guest.isAdmin))

        // Admins DO see formatted delivery sources
        XCTAssertEqual(VideoSourceVisibility.displayLabel(deliverySource: "telegram", isAdmin: admin.isAdmin), "Source: Telegram")
        XCTAssertEqual(VideoSourceVisibility.displayLabel(deliverySource: "direct", isAdmin: admin.isAdmin), "Source: Direct")
        XCTAssertEqual(VideoSourceVisibility.displayLabel(deliverySource: "origin", isAdmin: superAdmin.isAdmin), "Source: Origin")
    }

    func testWorkerAndMediaHostTokenIsolation() {
        let workerURL = URL(string: "https://\(APIConfig.workerHost)/api/lessons/90003/play")!
        let mediaURL = URL(string: "https://scholar.zone.id/api/v1/stream/test")!
        let foreignURL = URL(string: "https://example.com/api/me")!

        XCTAssertTrue(APIConfig.shouldAttachWorkerSessionToken(to: workerURL))
        XCTAssertFalse(APIConfig.shouldAttachWorkerSessionToken(to: mediaURL))
        XCTAssertFalse(APIConfig.shouldAttachWorkerSessionToken(to: foreignURL))

        // Valid authorized stream on scholar.zone.id
        let valid = APIConfig.validateAuthorizedMediaStream(
            urlString: "https://scholar.zone.id/api/v1/stream/abc",
            headers: ["Authorization": "Bearer short_lived_token"]
        )
        XCTAssertNotNil(valid)

        // Reject HTTP or untrusted hosts
        XCTAssertNil(APIConfig.validateAuthorizedMediaStream(
            urlString: "http://scholar.zone.id/api/v1/stream/abc",
            headers: ["Authorization": "Bearer short_lived_token"]
        ))
        XCTAssertNil(APIConfig.validateAuthorizedMediaStream(
            urlString: "https://evil.example.com/stream.mp4",
            headers: ["Authorization": "Bearer short_lived_token"]
        ))
    }

    func testLessonBookmarkFlexibleDecodingAndStrictValidation() throws {
        let json = """
        {
          "success": true,
          "bookmarks": [
            {"id": 90003, "title": "ACS Lecture 1", "course_title": "ACS Physics"},
            {"lesson_id": 92463, "id": 12, "lesson_title": "Udvash Class", "course_id": 90002},
            {"lessonId": 95001, "lessonTitle": "Fahad Bio"},
            {"lesson": {"id": 96001, "title": "Nested Lesson"}}
          ]
        }
        """.data(using: .utf8)!

        let decoded = try JSONDecoder().decode(BookmarksResponseDTO.self, from: json)
        let domain = decoded.allRawItems.compactMap { $0.toDomainOrNil() }
        XCTAssertEqual(domain.count, 4)
        XCTAssertEqual(domain[0].lessonId, 90003)
        XCTAssertEqual(domain[1].lessonId, 92463) // lesson_id takes precedence over row id
        XCTAssertEqual(domain[2].lessonId, 95001)
        XCTAssertEqual(domain[3].lessonId, 96001)

        // Invalid bookmark lacking any valid lesson ID returns nil (never invents an ID)
        let invalidJson = """
        {"title": "Broken row without ID"}
        """.data(using: .utf8)!
        let invalidDto = try JSONDecoder().decode(LessonBookmarkDTO.self, from: invalidJson)
        XCTAssertNil(invalidDto.toDomainOrNil())
    }

    func testCatalogStructurePreservesAPIOrderNewProvidersAndOfflineCache() throws {
        let json = """
        {
          "success": true,
          "providers": [
            {
              "id": 99,
              "slug": "new-academy",
              "name": "Fresh Provider First",
              "sort_order": 50,
              "courses": [
                {"id": 202, "title": "Second Added Course", "price_paisa": 0},
                {"id": 101, "title": "First ID Second", "price_paisa": 50000}
              ]
            },
            {
              "id": 1,
              "slug": "acs",
              "name": "ACS Renamed",
              "sort_order": 1,
              "courses": [
                {"id": 300, "title": "ACS Physics", "price_paisa": 120000}
              ]
            }
          ],
          "unassigned_courses": [
            {"id": 999, "title": "Direct Course Without Provider", "price_paisa": 0}
          ]
        }
        """.data(using: .utf8)!

        let dto = try JSONDecoder().decode(CatalogStructureResponseDTO.self, from: json)
        let structure = dto.toDomain()

        // Preserves exact server order
        XCTAssertEqual(structure.providers.map(\.name), ["Fresh Provider First", "ACS Renamed"])
        XCTAssertEqual(structure.providers[0].courses.map(\.id), [202, 101])
        XCTAssertEqual(structure.unassignedCourses.map(\.id), [999])
        XCTAssertEqual(structure.allCourses.map(\.id), [202, 101, 300, 999])
        XCTAssertEqual(structure.courses(forProviderSlug: CatalogStructure.unassignedProviderSlug).map(\.id), [999])

        // Offline cache round-trip restores offline snapshot cleanly
        let store = LocalPersistenceStore()
        store.clearCatalogStructure()
        store.saveCatalogStructure(structure)
        let cached = store.loadCatalogStructure()
        XCTAssertNotNil(cached)
        XCTAssertTrue(cached?.isFromOfflineCache ?? false)
        XCTAssertEqual(cached?.providers.map(\.name), ["Fresh Provider First", "ACS Renamed"])
        XCTAssertEqual(cached?.unassignedCourses.map(\.id), [999])
        store.clearCatalogStructure()
    }

    func testCourseStructureAllLessonsPaginationEmptyChaptersAndExpiredAccess() throws {
        let structureJson = """
        {
          "success": true,
          "course": {"id": 500, "title": "Renamed Course"},
          "subjects": [
            {
              "id": 20,
              "title": "Renamed Subject B First",
              "order_index": 9,
              "chapters": [
                {"id": 201, "title": "Empty Chapter", "order_index": 2, "lesson_count": 0},
                {"id": 200, "title": "Moved Chapter", "order_index": 1, "lesson_count": 1}
              ]
            }
          ],
          "has_unassigned_lessons": true,
          "unassigned_lessons_count": 1,
          "all_lessons_count": 2
        }
        """.data(using: .utf8)!

        let structure = try JSONDecoder()
            .decode(CourseStructureResponseDTO.self, from: structureJson)
            .toDomain(fallbackCourseId: 500)

        XCTAssertEqual(structure.course?.title, "Renamed Course")
        XCTAssertEqual(structure.subjects.map(\.id), [20])
        XCTAssertEqual(structure.subjects[0].chapters.map(\.id), [201, 200])
        XCTAssertEqual(structure.subjects[0].chapters[0].lessonCount, 0)
        XCTAssertTrue(structure.hasUnassignedLessons)
        XCTAssertEqual(structure.unassignedLessonsCount, 1)

        let lessonsJson = """
        {
          "success": true,
          "lessons": [
            {
              "id": 8881,
              "chapter_id": null,
              "subject_id": 20,
              "subject_title": "Renamed Subject B First",
              "title": "Direct Lesson",
              "lesson_type": "video",
              "has_video": true
            }
          ],
          "offset": 0,
          "total": 2,
          "has_more": true,
          "next_offset": 1
        }
        """.data(using: .utf8)!

        let page = try JSONDecoder()
            .decode(CourseLessonsResponseDTO.self, from: lessonsJson)
            .toDomain(fallbackCourseId: 500, requestedOffset: 0)
        XCTAssertEqual(page.lessons.map(\.id), [8881])
        XCTAssertTrue(page.lessons[0].isUnassignedToChapter)
        XCTAssertTrue(page.hasMore)
        XCTAssertEqual(page.nextOffset, 1)

        let expiredCourse = EnrolledCourse(
            id: 500,
            title: "Renamed Course",
            description: "",
            thumbnailUrl: nil,
            expiresAt: "2020-01-01T00:00:00Z"
        )
        XCTAssertTrue(expiredCourse.isExpired)
    }
}
