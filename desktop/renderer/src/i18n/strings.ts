import type { AppLanguage } from '../../../electron/types';

export interface DesktopStrings {
  appName: string;
  tagline: string;
  navHome: string;
  navCatalog: string;
  navMyCourses: string;
  navSaved: string;
  navMcq: string;
  navDownloads: string;
  navAiTutor: string;
  navSettings: string;
  signInWithGoogle: string;
  continueAsGuest: string;
  guestBanner: string;
  searchPlaceholder: string;
  continueWatching: string;
  categories: string;
  myCourses: string;
  featuredCourses: string;
  allCourses: string;
  openCourse: string;
  playLesson: string;
  downloadOffline: string;
  pause: string;
  resume: string;
  retry: string;
  redownload: string;
  deleteOffline: string;
  recheckOnline: string;
  savedBookmarksTab: string;
  savedFavoritesTab: string;
  mcqTitle: string;
  mcqSubject: string;
  mcqChapter: string;
  mcqTopic: string;
  mcqSubmit: string;
  mcqNext: string;
  mcqNextPage: string;
  mcqFinishSession: string;
  mcqRetryMissed: string;
  downloadsTitle: string;
  downloadsStorageUsed: string;
  downloadsEmpty: string;
  tutorTitle: string;
  tutorPlaceholder: string;
  tutorSend: string;
  settingsTitle: string;
  themeLabel: string;
  languageLabel: string;
  serverHealthLabel: string;
  checkHealth: string;
  updatesLabel: string;
  checkUpdates: string;
  logoutLabel: string;
  logoutConfirm: string;
  allLessonsTab: string;
  directLessonsOnly: string;
  refreshLabel: string;
  offlineCatalogNotice: string;
  accessExpiredTitle: string;
  accessExpiredHint: string;
  otherCoursesTitle: string;
  loadMore: string;
  emptyChapterNotice: string;
  emptySubjectOutlineNotice: string;
  allSubjectsLabel: string;
  nextClassLabel: string;
  classesLabel: string;
  expiredBadge: string;
}

export const EN_STRINGS: DesktopStrings = {
  appName: 'AmarStudy',
  tagline: 'Learn smarter with structured lessons, offline study & MCQ practice',
  navHome: 'Home',
  navCatalog: 'Catalog',
  navMyCourses: 'My Courses',
  navSaved: 'Saved',
  navMcq: 'MCQ Practice',
  navDownloads: 'Downloads',
  navAiTutor: 'AI Tutor',
  navSettings: 'Settings',
  signInWithGoogle: 'Sign in with Google',
  continueAsGuest: 'Browse Catalog as Guest',
  guestBanner: 'Guest mode — Sign in with Google to sync courses, bookmarks, MCQ & offline downloads',
  searchPlaceholder: 'Search courses, subjects, or exam categories...',
  continueWatching: 'Continue Watching',
  categories: 'Exam & Course Categories',
  myCourses: 'My Enrolled Courses',
  featuredCourses: 'Featured Courses',
  allCourses: 'Explore Courses',
  openCourse: 'Open Course',
  playLesson: 'Play Lesson',
  downloadOffline: 'Download Offline',
  pause: 'Pause',
  resume: 'Resume',
  retry: 'Retry',
  redownload: 'Re-download',
  deleteOffline: 'Delete',
  recheckOnline: 'Recheck Access',
  savedBookmarksTab: 'Lesson Bookmarks',
  savedFavoritesTab: 'Favorite Courses',
  mcqTitle: 'MCQ Practice Bank',
  mcqSubject: 'Subject',
  mcqChapter: 'Chapter',
  mcqTopic: 'Topic',
  mcqSubmit: 'Submit Answer',
  mcqNext: 'Next Question',
  mcqNextPage: 'Load More Questions',
  mcqFinishSession: 'Finish & View Summary',
  mcqRetryMissed: 'Retry Missed Questions',
  downloadsTitle: 'Encrypted Offline Downloads',
  downloadsStorageUsed: 'Encrypted Storage Used',
  downloadsEmpty: 'No offline downloads yet. Download eligible video lessons from any enrolled course.',
  tutorTitle: 'Amar AI Tutor',
  tutorPlaceholder: 'Ask a physics, math, chemistry, or board exam question...',
  tutorSend: 'Ask Tutor',
  settingsTitle: 'Settings & Diagnostics',
  themeLabel: 'Appearance',
  languageLabel: 'Language',
  serverHealthLabel: 'Server Connection',
  checkHealth: 'Run Health Check',
  updatesLabel: 'Desktop App Updates',
  checkUpdates: 'Check GitHub Releases',
  logoutLabel: 'Sign Out',
  logoutConfirm: 'Signing out removes your session and deletes all downloaded offline videos and keys from this computer. Continue?',
  allLessonsTab: 'All Lessons',
  directLessonsOnly: 'Course direct only (unassigned)',
  refreshLabel: 'Refresh',
  offlineCatalogNotice: 'Offline mode — showing saved catalog. Connect to refresh courses and lessons.',
  accessExpiredTitle: 'Course Access Expired',
  accessExpiredHint: 'Your enrollment for this course has expired or is no longer active for this account.',
  otherCoursesTitle: 'Other Courses',
  loadMore: 'Load more lessons',
  emptyChapterNotice: 'No lessons in this chapter yet.',
  emptySubjectOutlineNotice: 'No chapters or class groups in this subject yet.',
  allSubjectsLabel: 'All Subjects',
  nextClassLabel: 'Next class',
  classesLabel: 'Classes',
  expiredBadge: 'Expired'
};

export const BN_STRINGS: DesktopStrings = {
  appName: 'আমারস্টাডি',
  tagline: 'সাজানো লেসন, অফলাইন ভিডিও এবং এমসিকিউ প্র্যাকটিসের মাধ্যমে স্মার্টভাবে শিখুন',
  navHome: 'হোম',
  navCatalog: 'কোর্স ক্যাটালগ',
  navMyCourses: 'আমার কোর্স',
  navSaved: 'সেভড',
  navMcq: 'এমসিকিউ প্র্যাকটিস',
  navDownloads: 'ডাউনলোডস',
  navAiTutor: 'এআই টিউটর',
  navSettings: 'সেটিংস',
  signInWithGoogle: 'গুগল দিয়ে সাইন ইন করুন',
  continueAsGuest: 'গেস্ট হিসেবে কোর্স দেখুন',
  guestBanner: 'গেস্ট মোড — এনরোল করা কোর্স, বুকমার্ক, এমসিকিউ ও অফলাইন ভিডিও পেতে গুগল দিয়ে সাইন ইন করুন',
  searchPlaceholder: 'কোর্স, বিষয় বা পরীক্ষার বিভাগ খুঁজুন...',
  continueWatching: 'যেখান থেকে শেষ করেছিলেন',
  categories: 'বিভাগ ও পরীক্ষা',
  myCourses: 'আমার এনরোল করা কোর্স',
  featuredCourses: 'জনপ্রিয় কোর্সসমূহ',
  allCourses: 'সব কোর্স দেখুন',
  openCourse: 'কোর্স খুলুন',
  playLesson: 'লেসন দেখুন',
  downloadOffline: 'অফলাইনে ডাউনলোড',
  pause: 'বিরতি',
  resume: 'চালিয়ে যান',
  retry: 'আবার চেষ্টা করুন',
  redownload: 'পুনরায় ডাউনলোড',
  deleteOffline: 'মুছে ফেলুন',
  recheckOnline: 'অ্যাক্সেস যাচাই করুন',
  savedBookmarksTab: 'বুকমার্ক করা লেসন',
  savedFavoritesTab: 'পছন্দের কোর্স',
  mcqTitle: 'এমসিকিউ প্র্যাকটিস ব্যাংক',
  mcqSubject: 'বিষয়',
  mcqChapter: 'অধ্যায়',
  mcqTopic: 'টপিক',
  mcqSubmit: 'উত্তর জমা দিন',
  mcqNext: 'পরবর্তী প্রশ্ন',
  mcqNextPage: 'আরও প্রশ্ন লোড করুন',
  mcqFinishSession: 'সেশন শেষ ও ফলাফল দেখুন',
  mcqRetryMissed: 'ভুল উত্তরগুলো আবার দিন',
  downloadsTitle: 'এনক্রিপ্টেড অফলাইন ডাউনলোডস',
  downloadsStorageUsed: 'ব্যবহৃত এনক্রিপ্টেড স্টোরেজ',
  downloadsEmpty: 'এখনো কোনো অফলাইন ডাউনলোড নেই। কোর্স থেকে যোগ্য ভিডিও ডাউনলোড করুন।',
  tutorTitle: 'আমার এআই টিউটর',
  tutorPlaceholder: 'পদার্থ, গণিত, রসায়ন বা বোর্ড পরীক্ষার প্রশ্ন লিখুন...',
  tutorSend: 'টিউটরকে জিজ্ঞাসা করুন',
  settingsTitle: 'সেটিংস ও ডায়াগনস্টিকস',
  themeLabel: 'থিম মোড',
  languageLabel: 'ভাষা',
  serverHealthLabel: 'সার্ভার সংযোগ',
  checkHealth: 'সংযোগ পরীক্ষা করুন',
  updatesLabel: 'ডেস্কটপ অ্যাপ আপডেট',
  checkUpdates: 'নতুন আপডেট খুঁজুন',
  logoutLabel: 'সাইন আউট',
  logoutConfirm: 'সাইন আউট করলে আপনার সেশন এবং এই কম্পিউটারে সংরক্ষিত সব এনক্রিপ্টেড অফলাইন ভিডিও ও কী মুছে যাবে। চালিয়ে যাবেন?',
  allLessonsTab: 'সব লেসন',
  directLessonsOnly: 'সরাসরি কোর্স লেসন',
  refreshLabel: 'রিফ্রেশ',
  offlineCatalogNotice: 'অফলাইন মোড — সংরক্ষিত ক্যাটালগ দেখানো হচ্ছে। আপডেট করতে ইন্টারনেটে সংযুক্ত হন।',
  accessExpiredTitle: 'কোর্সের মেয়াদ শেষ হয়েছে',
  accessExpiredHint: 'এই কোর্সে আপনার এনরোলমেন্টের মেয়াদ শেষ অথবা অ্যাক্সেস সক্রিয় নয়।',
  otherCoursesTitle: 'অন্যান্য কোর্স',
  loadMore: 'আরও লেসন দেখুন',
  emptyChapterNotice: 'এই অধ্যায়ে এখনো কোনো লেসন যোগ করা হয়নি।',
  emptySubjectOutlineNotice: 'এই বিষয়ে এখনো কোনো অধ্যায় বা গ্রুপ যোগ করা হয়নি।',
  allSubjectsLabel: 'সকল বিষয়',
  nextClassLabel: 'পরবর্তী ক্লাস',
  classesLabel: 'ক্লাসসমূহ',
  expiredBadge: 'মেয়াদোত্তীর্ণ'
};

export function getStrings(lang: AppLanguage): DesktopStrings {
  return lang === 'bn' ? BN_STRINGS : EN_STRINGS;
}
