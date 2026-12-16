import Foundation
import SwiftUI

enum AppThemeMode: String, CaseIterable, Codable, Identifiable {
    case system
    case light
    case dark

    var id: String { rawValue }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }
}

enum AppLanguage: String, CaseIterable, Codable, Identifiable {
    case english = "en"
    case bangla = "bn"

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .english: return "English"
        case .bangla: return "বাংলা"
        }
    }
}

struct AppStrings {
    let appName: String
    let appTagline: String
    let navHome: String
    let navMyCourses: String
    let navAskAi: String
    let navSaved: String
    let navProfile: String
    let signInTitle: String
    let signInSubtitle: String
    let continueWithGoogle: String
    let signInWithToken: String
    let browsePublicCourses: String
    let sessionExpiredMessage: String
    let welcomeBack: String
    let guestGreeting: String
    let continueWatching: String
    let providersTitle: String
    let myCoursesTitle: String
    let featuredCoursesTitle: String
    let seeAll: String
    let searchCoursesPlaceholder: String
    let enrolledBadge: String
    let expiredLabel: String
    let subjectsTitle: String
    let allLessonsTitle: String
    let overviewTitle: String
    let directLessonsOnly: String
    let refreshLabel: String
    let offlineCatalogNotice: String
    let accessExpiredTitle: String
    let accessExpiredHint: String
    let otherCoursesTitle: String
    let loadMore: String
    let chaptersTitle: String
    let lessonsTitle: String
    let watchNow: String
    let savedLessonsTab: String
    let savedCoursesTab: String
    let noBookmarksTitle: String
    let noBookmarksSubtitle: String
    let askTutorTitle: String
    let askTutorSubtitle: String
    let askTutorPlaceholder: String
    let retry: String
    let signOut: String
    let signIn: String
    let appearance: String
    let language: String
    let serverStatus: String
    let aboutTitle: String
    let aboutDescription: String
    let screenCaptureProtected: String
    let playbackSpeed: String
    let gettingVideoReady: String
    let videoErrorTitle: String
    let allSubjectsTitle: String
    let classesTitle: String
    let nextClassLabel: String
    let emptySubjectOutlineNotice: String

    static func forLanguage(_ language: AppLanguage) -> AppStrings {
        switch language {
        case .english:
            return AppStrings(
                appName: "AmarStudy",
                appTagline: "Smart Learning for Bangladesh",
                navHome: "Home",
                navMyCourses: "My Courses",
                navAskAi: "Amar Tutor",
                navSaved: "Saved",
                navProfile: "Profile",
                signInTitle: "Welcome to AmarStudy",
                signInSubtitle: "Sign in to access your enrolled courses, synced bookmarks, and watch progress.",
                continueWithGoogle: "Continue with Google",
                signInWithToken: "Sign in with Session Token",
                browsePublicCourses: "Browse Public Courses",
                sessionExpiredMessage: "Your session expired. Please sign in again.",
                welcomeBack: "Welcome back",
                guestGreeting: "Explore AmarStudy",
                continueWatching: "Continue Watching",
                providersTitle: "Course Providers",
                myCoursesTitle: "My Courses",
                featuredCoursesTitle: "Featured Courses",
                seeAll: "See all",
                searchCoursesPlaceholder: "Search courses...",
                enrolledBadge: "Enrolled",
                expiredLabel: "Expired",
                subjectsTitle: "Subjects",
                allLessonsTitle: "All Lessons",
                overviewTitle: "Overview",
                directLessonsOnly: "Course direct only",
                refreshLabel: "Refresh",
                offlineCatalogNotice: "Offline mode — showing saved catalog",
                accessExpiredTitle: "Course access expired",
                accessExpiredHint: "Your enrollment for this course has expired or is inactive. Refresh or contact support to renew access.",
                otherCoursesTitle: "Other Courses",
                loadMore: "Load more",
                chaptersTitle: "Chapters",
                lessonsTitle: "Lessons",
                watchNow: "Watch Lesson",
                savedLessonsTab: "Lessons",
                savedCoursesTab: "Courses",
                noBookmarksTitle: "Nothing saved yet",
                noBookmarksSubtitle: "Bookmark lessons or courses to find them quickly here.",
                askTutorTitle: "Amar Tutor",
                askTutorSubtitle: "Interactive Bangla & English study tutor with graphs, steps, and quick quizzes.",
                askTutorPlaceholder: "Ask a physics, math, chemistry, or biology question...",
                retry: "Retry",
                signOut: "Sign Out",
                signIn: "Sign In",
                appearance: "Appearance",
                language: "Language",
                serverStatus: "Server Health",
                aboutTitle: "About AmarStudy",
                aboutDescription: "AmarStudy brings together HSC, SSC, Engineering, Medical, and Varsity courses with fast adaptive streaming, synced bookmarks, and interactive study tools.",
                screenCaptureProtected: "Screen capture protected",
                playbackSpeed: "Playback speed",
                gettingVideoReady: "Getting video ready",
                videoErrorTitle: "Unable to play video",
                allSubjectsTitle: "All Subjects",
                classesTitle: "Classes",
                nextClassLabel: "Next class",
                emptySubjectOutlineNotice: "No published chapters or class groups yet."
            )
        case .bangla:
            return AppStrings(
                appName: "আমারস্টাডি",
                appTagline: "বাংলাদেশের স্মার্ট লার্নিং প্ল্যাটফর্ম",
                navHome: "হোম",
                navMyCourses: "আমার কোর্স",
                navAskAi: "আমার টিউটর",
                navSaved: "সংরক্ষিত",
                navProfile: "প্রোফাইল",
                signInTitle: "আমারস্টাডিতে স্বাগতম",
                signInSubtitle: "আপনার কোর্স, সংরক্ষিত লেসন ও অগ্রগতি দেখতে সাইন ইন করুন।",
                continueWithGoogle: "Google দিয়ে সাইন ইন করুন",
                signInWithToken: "সেশন টোকেন দিয়ে সাইন ইন",
                browsePublicCourses: "পাবলিক কোর্স দেখুন",
                sessionExpiredMessage: "আপনার সেশনের মেয়াদ শেষ হয়েছে। অনুগ্রহ করে আবার সাইন ইন করুন।",
                welcomeBack: "স্বাগতম",
                guestGreeting: "আমারস্টাডি ঘুরে দেখুন",
                continueWatching: "যেখান থেকে শেষ করেছেন",
                providersTitle: "কোর্স প্রোভাইডার",
                myCoursesTitle: "আমার কোর্সসমূহ",
                featuredCoursesTitle: "জনপ্রিয় কোর্সসমূহ",
                seeAll: "সব দেখুন",
                searchCoursesPlaceholder: "কোর্স খুঁজুন...",
                enrolledBadge: "এনরোল্ড",
                expiredLabel: "মেয়াদোত্তীর্ণ",
                subjectsTitle: "বিষয়সমূহ",
                allLessonsTitle: "সব লেসন",
                overviewTitle: "সংক্ষিপ্ত বিবরণ",
                directLessonsOnly: "সরাসরি কোর্সের লেসন",
                refreshLabel: "রিফ্রেশ",
                offlineCatalogNotice: "অফলাইন মোড — সংরক্ষিত ক্যাটালগ দেখানো হচ্ছে",
                accessExpiredTitle: "কোর্সের মেয়াদ শেষ হয়েছে",
                accessExpiredHint: "এই কোর্সে আপনার এনরোলমেন্টের মেয়াদ শেষ বা নিষ্ক্রিয়। রিফ্রেশ করুন অথবা সহায়তায় যোগাযোগ করুন।",
                otherCoursesTitle: "অন্যান্য কোর্স",
                loadMore: "আরও দেখুন",
                chaptersTitle: "অধ্যায়সমূহ",
                lessonsTitle: "লেসনসমূহ",
                watchNow: "ক্লাস দেখুন",
                savedLessonsTab: "লেসন",
                savedCoursesTab: "কোর্স",
                noBookmarksTitle: "এখনো কিছু সংরক্ষিত নেই",
                noBookmarksSubtitle: "দ্রুত খুঁজে পেতে আপনার পছন্দের লেসন বা কোর্স বুকমার্ক করুন।",
                askTutorTitle: "আমার টিউটর",
                askTutorSubtitle: "গ্রাফ, ধাপে ধাপে ব্যাখ্যা ও কুইজসহ বাংলা ও ইংরেজি স্টাডি টিউটর।",
                askTutorPlaceholder: "পদার্থবিজ্ঞান, গণিত, রসায়ন বা জীববিজ্ঞানের প্রশ্ন লিখুন...",
                retry: "আবার চেষ্টা করুন",
                signOut: "সাইন আউট",
                signIn: "সাইন ইন",
                appearance: "থিম",
                language: "ভাষা",
                serverStatus: "সার্ভার স্ট্যাটাস",
                aboutTitle: "আমারস্টাডি সম্পর্কে",
                aboutDescription: "আমারস্টাডিতে এইচএসসি, এসএসসি, ইঞ্জিনিয়ারিং, মেডিকেল ও বিশ্ববিদ্যালয় ভর্তি কোর্স, দ্রুত ভিডিও স্ট্রিমিং এবং সংরক্ষিত লেসন একসাথে পাবেন।",
                screenCaptureProtected: "স্ক্রিন ক্যাপচার সুরক্ষিত",
                playbackSpeed: "প্লেব্যাক স্পিড",
                gettingVideoReady: "ভিডিও প্রস্তুত করা হচ্ছে",
                videoErrorTitle: "ভিডিও চালু করা যায়নি",
                allSubjectsTitle: "সব বিষয়",
                classesTitle: "ক্লাসসমূহ",
                nextClassLabel: "পরবর্তী ক্লাস",
                emptySubjectOutlineNotice: "এখনো কোনো প্রকাশিত অধ্যায় বা ক্লাস গ্রুপ নেই।"
            )
        }
    }
}
