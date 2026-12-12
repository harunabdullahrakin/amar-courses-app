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
}
