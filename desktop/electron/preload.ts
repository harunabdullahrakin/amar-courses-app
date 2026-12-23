import { contextBridge, ipcRenderer } from 'electron';
import type {
  AppLanguage,
  AppThemeMode,
  AuthSessionSnapshot,
  DesktopConfigSummary,
  McqQuestionsPage,
  OfflineDownloadItem,
  PlaybackResult,
  TutorPromptMode,
  UserPreferences,
  WatchProgress
} from './types';

export interface AmarStudyDesktopBridge {
  getConfigSummary: () => Promise<DesktopConfigSummary>;
  getSession: () => Promise<AuthSessionSnapshot>;
  signInWithGooglePkce: () => Promise<AuthSessionSnapshot>;
  continueAsGuest: () => Promise<AuthSessionSnapshot>;
  refreshUserProfile: () => Promise<AuthSessionSnapshot>;
  logout: () => Promise<AuthSessionSnapshot>;

  getPreferences: () => Promise<UserPreferences>;
  setThemeMode: (mode: AppThemeMode) => Promise<UserPreferences>;
  setLanguage: (lang: AppLanguage) => Promise<UserPreferences>;

  getCatalogStructure: () => Promise<import('./types').CatalogStructure>;
  getCourseStructure: (courseId: number) => Promise<import('./types').CourseStructure>;
  getCourseLessons: (params: {
    courseId: number;
    offset?: number;
    unassigned?: boolean;
  }) => Promise<import('./types').CourseLessonsPage>;
  getProviders: () => Promise<import('./types').ProviderCategory[]>;
  getPublicCourses: () => Promise<import('./types').Course[]>;
  getProviderCourses: (slug: string) => Promise<import('./types').Course[]>;
  getMyCourses: () => Promise<import('./types').EnrolledCourse[]>;
  getCourseDetails: (courseId: number) => Promise<import('./types').Course>;
  getCourseSubjects: (courseId: number) => Promise<import('./types').Subject[]>;
  getSubjectChapters: (subjectId: number) => Promise<import('./types').Chapter[]>;
  getSubjectOutline: (subjectId: number) => Promise<import('./types').SubjectOutlineResult>;
  getChapterLessons: (chapterId: number, courseId: number) => Promise<import('./types').VideoLesson[]>;
  getLessonDetail: (lessonId: number, courseId: number, chapterId: number) => Promise<import('./types').VideoLesson>;
  getLectureResources: (lessonId: number) => Promise<import('./types').LectureResources>;
  readLecturePdf: (lessonId: number, documentId: string) => Promise<ArrayBuffer>;

  getFavoriteCourseIds: () => Promise<number[]>;
  toggleFavoriteCourse: (courseId: number) => Promise<number[]>;
  getLessonBookmarks: () => Promise<import('./types').LessonBookmark[]>;
  addLessonBookmark: (lessonId: number) => Promise<import('./types').LessonBookmark[]>;
  removeLessonBookmark: (lessonId: number) => Promise<import('./types').LessonBookmark[]>;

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
  fetchMediaUploadStatus: (mediaId: string) => Promise<import('./types').MediaUploadStatus | null>;

  getMcqCatalog: (subject?: string, chapter?: string) => Promise<import('./types').McqCatalog>;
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
  submitMcqAnswer: (questionId: string, choiceIndex: number) => Promise<import('./types').McqAnswerFeedback>;

  checkLessonOfflineEligibility: (lessonId: number) => Promise<import('./types').OfflineEligibility>;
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
  }) => Promise<import('./types').StructuredTutorAnswer>;

  checkServerHealth: () => Promise<import('./types').ServerHealthStatus>;
  checkGitHubUpdates: () => Promise<import('./types').GitHubUpdateInfo>;
  openExternalReleaseUrl: (url: string) => Promise<void>;

  onSessionChanged: (callback: (session: AuthSessionSnapshot) => void) => () => void;
  onDownloadsChanged: (callback: (payload: { items: OfflineDownloadItem[]; totalBytes: number }) => void) => () => void;
}

const api: AmarStudyDesktopBridge = {
  getConfigSummary: () => ipcRenderer.invoke('app:getConfigSummary'),
  getSession: () => ipcRenderer.invoke('auth:getSession'),
  signInWithGooglePkce: () => ipcRenderer.invoke('auth:signInWithGooglePkce'),
  continueAsGuest: () => ipcRenderer.invoke('auth:continueAsGuest'),
  refreshUserProfile: () => ipcRenderer.invoke('auth:refreshUserProfile'),
  logout: () => ipcRenderer.invoke('auth:logout'),

  getPreferences: () => ipcRenderer.invoke('prefs:get'),
  setThemeMode: (mode) => ipcRenderer.invoke('prefs:setThemeMode', mode),
  setLanguage: (lang) => ipcRenderer.invoke('prefs:setLanguage', lang),

  getCatalogStructure: () => ipcRenderer.invoke('catalog:getStructure'),
  getCourseStructure: (courseId) => ipcRenderer.invoke('course:getStructure', courseId),
  getCourseLessons: (params) => ipcRenderer.invoke('course:getLessons', params),
  getProviders: () => ipcRenderer.invoke('catalog:getProviders'),
  getPublicCourses: () => ipcRenderer.invoke('catalog:getPublicCourses'),
  getProviderCourses: (slug) => ipcRenderer.invoke('catalog:getProviderCourses', slug),
  getMyCourses: () => ipcRenderer.invoke('catalog:getMyCourses'),
  getCourseDetails: (courseId) => ipcRenderer.invoke('catalog:getCourseDetails', courseId),
  getCourseSubjects: (courseId) => ipcRenderer.invoke('catalog:getCourseSubjects', courseId),
  getSubjectChapters: (subjectId) => ipcRenderer.invoke('catalog:getSubjectChapters', subjectId),
  getSubjectOutline: (subjectId) => ipcRenderer.invoke('catalog:getSubjectOutline', subjectId),
  getChapterLessons: (chapterId, courseId) => ipcRenderer.invoke('catalog:getChapterLessons', chapterId, courseId),
  getLessonDetail: (lessonId, courseId, chapterId) =>
    ipcRenderer.invoke('catalog:getLessonDetail', lessonId, courseId, chapterId),
  getLectureResources: lessonId => ipcRenderer.invoke('catalog:getLectureResources',lessonId),
  readLecturePdf: (lessonId,documentId) => ipcRenderer.invoke('catalog:readLecturePdf',lessonId,documentId),

  getFavoriteCourseIds: () => ipcRenderer.invoke('saved:getFavoriteCourseIds'),
  toggleFavoriteCourse: (courseId) => ipcRenderer.invoke('saved:toggleFavoriteCourse', courseId),
  getLessonBookmarks: () => ipcRenderer.invoke('saved:getLessonBookmarks'),
  addLessonBookmark: (lessonId) => ipcRenderer.invoke('saved:addLessonBookmark', lessonId),
  removeLessonBookmark: (lessonId) => ipcRenderer.invoke('saved:removeLessonBookmark', lessonId),

  getContinueWatching: () => ipcRenderer.invoke('progress:getContinueWatching'),
  saveWatchProgress: (entry) => ipcRenderer.invoke('progress:save', entry),

  authorizeLessonPlayback: (params) => ipcRenderer.invoke('player:authorize', params),
  udvashOriginAvailable: (lessonId) => ipcRenderer.invoke('player:udvashOriginAvailable', lessonId),
  getYouTubeEmbed: (lessonId) => ipcRenderer.invoke('player:getYouTubeEmbed', lessonId),
  fetchMediaUploadStatus: (mediaId) => ipcRenderer.invoke('player:fetchUploadStatus', mediaId),

  getMcqCatalog: (subject, chapter) => ipcRenderer.invoke('mcq:getCatalog', subject, chapter),
  getMcqQuestions: (filters) => ipcRenderer.invoke('mcq:getQuestions', filters),
  submitMcqAnswer: (questionId, choiceIndex) => ipcRenderer.invoke('mcq:submitAnswer', questionId, choiceIndex),

  checkLessonOfflineEligibility: (lessonId) => ipcRenderer.invoke('offline:checkEligibility', lessonId),
  getOfflineDownloads: () => ipcRenderer.invoke('offline:getAll'),
  enqueueOfflineDownload: (params) => ipcRenderer.invoke('offline:enqueue', params),
  pauseOfflineDownload: (lessonId) => ipcRenderer.invoke('offline:pause', lessonId),
  resumeOfflineDownload: (lessonId) => ipcRenderer.invoke('offline:resume', lessonId),
  deleteOfflineDownload: (lessonId) => ipcRenderer.invoke('offline:delete', lessonId),
  recheckOfflineGrants: () => ipcRenderer.invoke('offline:recheckAll'),

  openTutorLive: () => ipcRenderer.invoke('tutor:live'),
  askAiTutor: (params) => ipcRenderer.invoke('tutor:ask', params),
  checkServerHealth: () => ipcRenderer.invoke('system:checkHealth'),
  checkGitHubUpdates: () => ipcRenderer.invoke('system:checkUpdates'),
  openExternalReleaseUrl: (url) => ipcRenderer.invoke('system:openExternalUrl', url),

  onSessionChanged: (callback) => {
    const listener = (_event: Electron.IpcRendererEvent, session: AuthSessionSnapshot) => callback(session);
    ipcRenderer.on('auth:sessionChanged', listener);
    return () => ipcRenderer.removeListener('auth:sessionChanged', listener);
  },
  onDownloadsChanged: (callback) => {
    const listener = (
      _event: Electron.IpcRendererEvent,
      payload: { items: OfflineDownloadItem[]; totalBytes: number }
    ) => callback(payload);
    ipcRenderer.on('offline:downloadsChanged', listener);
    return () => ipcRenderer.removeListener('offline:downloadsChanged', listener);
  }
};

contextBridge.exposeInMainWorld('amarStudy', api);
