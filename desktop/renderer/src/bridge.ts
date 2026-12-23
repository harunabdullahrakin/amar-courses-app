import type {
  AppLanguage,
  AppThemeMode,
  AuthSessionSnapshot,
  CatalogStructure,
  Chapter,
  Course,
  CourseLessonsPage,
  CourseStructure,
  DesktopConfigSummary,
  EnrolledCourse,
  GitHubUpdateInfo,
  LessonBookmark,
  McqAnswerFeedback,
  McqCatalog,
  McqQuestionsPage,
  MediaUploadStatus,
  OfflineDownloadItem,
  OfflineEligibility,
  PlaybackResult,
  ProviderCategory,
  ServerHealthStatus,
  StructuredTutorAnswer,
  Subject,
  SubjectOutlineResult,
  TutorPromptMode,
  UserPreferences,
  VideoLesson,
  WatchProgress
} from '../../electron/types';

export interface AmarStudyDesktopApi {
  getConfigSummary: () => Promise<DesktopConfigSummary>;
  getSession: () => Promise<AuthSessionSnapshot>;
  signInWithGooglePkce: () => Promise<AuthSessionSnapshot>;
  continueAsGuest: () => Promise<AuthSessionSnapshot>;
  refreshUserProfile: () => Promise<AuthSessionSnapshot>;
  logout: () => Promise<AuthSessionSnapshot>;

  getPreferences: () => Promise<UserPreferences>;
  setThemeMode: (mode: AppThemeMode) => Promise<UserPreferences>;
  setLanguage: (lang: AppLanguage) => Promise<UserPreferences>;

  getCatalogStructure: () => Promise<CatalogStructure>;
  getCourseStructure: (courseId: number) => Promise<CourseStructure>;
  getCourseLessons: (params: {
    courseId: number;
    offset?: number;
    unassigned?: boolean;
  }) => Promise<CourseLessonsPage>;
  getProviders: () => Promise<ProviderCategory[]>;
  getPublicCourses: () => Promise<Course[]>;
  getProviderCourses: (slug: string) => Promise<Course[]>;
  getMyCourses: () => Promise<EnrolledCourse[]>;
  getCourseDetails: (courseId: number) => Promise<Course>;
  getCourseSubjects: (courseId: number) => Promise<Subject[]>;
  getSubjectChapters: (subjectId: number) => Promise<Chapter[]>;
  getSubjectOutline: (subjectId: number) => Promise<SubjectOutlineResult>;
  getChapterLessons: (chapterId: number, courseId: number) => Promise<VideoLesson[]>;
  getLessonDetail: (lessonId: number, courseId: number, chapterId: number) => Promise<VideoLesson>;
  getLectureResources: (lessonId: number) => Promise<import('../../electron/types').LectureResources>;
  readLecturePdf: (lessonId: number, documentId: string) => Promise<ArrayBuffer>;

  getFavoriteCourseIds: () => Promise<number[]>;
  toggleFavoriteCourse: (courseId: number) => Promise<number[]>;
  getLessonBookmarks: () => Promise<LessonBookmark[]>;
  addLessonBookmark: (lessonId: number) => Promise<LessonBookmark[]>;
  removeLessonBookmark: (lessonId: number) => Promise<LessonBookmark[]>;

  getContinueWatching: () => Promise<WatchProgress[]>;
  saveWatchProgress: (entry: {
    lessonId: number | null;
    previewKey: string | null;
    courseId: number;
    lessonTitle: string;
    courseTitle: string;
    positionMs: number;
    durationMs: number;
    completed: boolean;
  }) => Promise<WatchProgress[]>;

  authorizeLessonPlayback: (params: {
    lessonId: number;
    lessonTitle: string;
    courseTitle: string;
    generation: number;
    preferOffline?: boolean;
    mode?: 'origin' | 'managed';
  }) => Promise<PlaybackResult>;
  udvashOriginAvailable: (lessonId: number) => Promise<boolean>;
  getYouTubeEmbed: (lessonId: number) => Promise<string | null>;
  fetchMediaUploadStatus: (mediaId: string) => Promise<MediaUploadStatus | null>;

  getMcqCatalog: (subject?: string, chapter?: string) => Promise<McqCatalog>;
  getMcqQuestions: (filters: {
    subject?: string;
    chapter?: string;
    topic?: string;
    examType?: string;
    board?: string;
    year?: number;
    tag?: string;
    limit?: number;
    after?: string | null;
  }) => Promise<McqQuestionsPage>;
  submitMcqAnswer: (questionId: string, choiceIndex: number) => Promise<McqAnswerFeedback>;

  checkLessonOfflineEligibility: (lessonId: number) => Promise<OfflineEligibility>;
  getOfflineDownloads: () => Promise<{ items: OfflineDownloadItem[]; totalBytes: number }>;
  enqueueOfflineDownload: (params: {
    lessonId: number;
    courseId: number;
    courseTitle: string;
    lessonTitle: string;
  }) => Promise<OfflineDownloadItem>;
  pauseOfflineDownload: (lessonId: number) => Promise<void>;
  resumeOfflineDownload: (lessonId: number) => Promise<void>;
  deleteOfflineDownload: (lessonId: number) => Promise<void>;
  recheckOfflineGrants: () => Promise<void>;

  openTutorLive: () => Promise<void>;
  askAiTutor: (params: {
    question: string;
    mode: TutorPromptMode;
    courseContext?: string;
    history: Array<{ role: 'user' | 'assistant'; text: string }>;
    attachment?: { mime_type: string; data: string };
  }) => Promise<StructuredTutorAnswer>;

  checkServerHealth: () => Promise<ServerHealthStatus>;
  checkGitHubUpdates: () => Promise<GitHubUpdateInfo>;
  openExternalReleaseUrl: (url: string) => Promise<void>;

  onSessionChanged: (callback: (session: AuthSessionSnapshot) => void) => () => void;
  onDownloadsChanged: (callback: (payload: { items: OfflineDownloadItem[]; totalBytes: number }) => void) => () => void;
}

declare global {
  interface Window {
    amarStudy: AmarStudyDesktopApi;
  }
}

export function getBridge(): AmarStudyDesktopApi {
  return window.amarStudy;
}
