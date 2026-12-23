export type AppThemeMode = 'system' | 'light' | 'dark';
export type AppLanguage = 'en' | 'bn';

export interface User {
  id: string;
  name: string;
  email: string;
  role: string;
  isAdmin: boolean;
}

export interface ProviderCategory {
  id: number;
  slug: string;
  name: string;
  banglaName?: string | null;
  description: string;
  logoUrl: string | null;
  courseCount: number | null;
  sortOrder?: number;
  courses?: Course[];
}

export interface Course {
  id: number;
  title: string;
  description: string;
  thumbnailUrl: string | null;
  pricePaisa: number | null;
  providerId: number | null;
  providerSlug: string | null;
  unassignedLessonsCount?: number | null;
}

export interface EnrolledCourse {
  id: number;
  title: string;
  description: string;
  thumbnailUrl: string | null;
  expiresAt: string | null;
  isExpired?: boolean;
}

export type SubjectTreeNode =
  | {
      kind: 'folder';
      title: string;
      path: string[];
      published: boolean;
      children: SubjectTreeNode[];
    }
  | {
      kind: 'chapter';
      id: number;
      title: string;
      description: string;
      lessonCount: number | null;
      published: boolean;
    };

export interface Subject {
  id: number;
  courseId: number;
  title: string;
  description: string;
  orderIndex: number;
  chapterCount: number | null;
  lessonCount: number | null;
  hasOutline?: boolean;
  outline?: SubjectTreeNode[];
  chapters?: Chapter[];
}

export interface Chapter {
  id: number;
  subjectId: number;
  title: string;
  description: string;
  orderIndex: number;
  lessonCount: number | null;
  published?: boolean;
  sectionPath?: string[];
  sectionTitle?: string | null;
}

export interface SubjectOutlineResult {
  hasOutline: boolean;
  outline: SubjectTreeNode[];
  chapters: Chapter[];
}

export interface StudyDocument {
  id: string;
  title: string;
  type: string;
  mimeType: string | null;
  pages: number | null;
  fileSize: string | null;
  summary: string | null;
}

export interface NextLessonRef {
  id: number;
  title: string;
  chapterId: number | null;
  courseId: number | null;
}

export interface VideoLesson {
  playlist?: NextLessonRef[];
  id: number;
  chapterId: number;
  courseId: number;
  title: string;
  description: string;
  durationSeconds: number;
  orderIndex: number;
  lessonType: string;
  hasVideo: boolean;
  isPlayableVideo: boolean;
  documents: StudyDocument[];
  subjectId?: number | null;
  subjectTitle?: string | null;
  chapterTitle?: string | null;
  isUnassignedToChapter?: boolean;
  nextLesson?: NextLessonRef | null;
}

export interface CatalogStructure {
  providers: ProviderCategory[];
  unassignedCourses: Course[];
  isFromOfflineCache: boolean;
}

export interface CourseStructure {
  course: Course | null;
  subjects: Subject[];
  directChapters: Chapter[];
  hasDirectOutline?: boolean;
  directOutline?: SubjectTreeNode[];
  hasUnassignedLessons: boolean;
  unassignedLessonsCount: number | null;
  allLessonsCount: number | null;
}

export interface CourseLessonsPage {
  lessons: VideoLesson[];
  offset: number;
  total: number | null;
  hasMore: boolean;
  nextOffset: number | null;
}

export interface LessonBookmark {
  lessonId: number;
  courseId: number | null;
  chapterId: number | null;
  lessonTitle: string;
  courseTitle: string;
  createdAt: string | null;
}

export interface WatchProgress {
  lessonId: number | null;
  previewKey: string | null;
  courseId: number;
  lessonTitle: string;
  courseTitle: string;
  positionMs: number;
  durationMs: number;
  completed: boolean;
  updatedAtMs: number;
  isSyncedFromServer: boolean;
}

export interface PlaybackMedia {
  lessonId: number | null;
  previewKey: string | null;
  title: string;
  subtitle: string;
  streamUrl: string;
  expiresAt: string | null;
  isHls: boolean;
  isSamplePreview: boolean;
  isOfflinePlayback: boolean;
  mediaId: string | null;
  playbackStatus: string | null;
  deliverySource: string | null;
  phase: string | null;
  downloadProgressPercent: number | null;
  uploadProgressPercent: number | null;
  authorizationGeneration: number;
}

export type PlaybackResult =
  | { kind: 'ready'; media: PlaybackMedia; proxyUrl: string }
  | { kind: 'preparing'; retryAfterSeconds: number; message: string; progressPercent: number | null }
  | { kind: 'failed'; message: string }
  | { kind: 'media_not_linked'; message: string }
  | { kind: 'pending_integration'; message: string }
  | { kind: 'media_source_unavailable'; message: string }
  | { kind: 'unavailable'; message: string }
  | { kind: 'access_denied'; message: string }
  | { kind: 'session_expired'; message: string }
  | { kind: 'network_error'; message: string };

export interface MediaUploadStatus {
  status: string;
  downloadProgressPercent: number | null;
  uploadProgressPercent: number | null;
  streamAvailable: boolean;
}

export interface McqCatalog {
  level: string;
  values: string[];
  examTypes: string[];
  boards: string[];
  years: number[];
  tags: string[];
}

export interface McqQuestion {
  id: string;
  question: string;
  choices: string[];
  subject: string | null;
  chapter: string | null;
  topic: string | null;
  examType: string | null;
  board: string | null;
  examYear: number | null;
  tags: string[];
}

export interface McqQuestionsPage {
  questions: McqQuestion[];
  nextAfter: string | null;
}

export interface McqAnswerFeedback {
  correct: boolean;
  correctIndex: number;
  explanation: string | null;
}

export interface OfflineJwk {
  kty: string;
  crv: string;
  x: string;
  y: string;
  kid: string;
  use?: string;
  alg?: string;
}

export interface OfflineCapabilitiesSnapshot {
  supported: boolean;
  grantMaxSeconds: number;
  keys: OfflineJwk[];
  fetchedAtEpochMs: number;
}

export interface OfflineEligibility {
  lessonId: number;
  isAllowed: boolean;
  reason: string | null;
}

export type OfflineDownloadStatus =
  | 'queued'
  | 'downloading'
  | 'paused'
  | 'verifying'
  | 'ready'
  | 'expired'
  | 'failed';

export interface OfflineDownloadItem {
  accountId: string;
  deviceId: string;
  lessonId: number;
  courseId: number;
  courseTitle: string;
  lessonTitle: string;
  contentVersion: string;
  status: OfflineDownloadStatus;
  downloadedBytes: number;
  totalBytes: number | null;
  verifiedChunks: number;
  totalChunks: number | null;
  chunkSize: number;
  expiresAtEpochMs: number;
  grantId: string;
  licenseToken: string;
  downloadExpiresAtEpochMs: number | null;
  preparingPhase: string | null;
  preparingProgressPercent: number | null;
  needsRedownload: boolean;
  accessRevoked: boolean;
  ciphertextPath: string;
  wrappedKeyIvBase64: string;
  wrappedKeyCipherBase64: string;
  downloadUrl: string;
  mimeType: string;
  errorMessage: string | null;
  updatedAtMs: number;
}

export interface SecureStorageStatus {
  available: boolean;
  backend: string;
  reason: string | null;
}

export interface ServerHealthStatus {
  online: boolean;
  latencyMs: number | null;
  checkedAtMs: number;
  message: string;
}

export interface GitHubUpdateInfo {
  hasUpdate: boolean;
  currentVersion: string;
  latestVersion: string;
  tagName: string;
  releaseName: string;
  notes: string;
  releaseUrl: string;
  installerUrl: string | null;
  installerName: string | null;
  sha256Url: string | null;
  isPrerelease: boolean;
}

export type TutorPromptMode = 'AUTO' | 'GRAPH' | 'STEP_BY_STEP' | 'QUIZ_ME';

export interface StructuredTutorAnswer {
  summary: string;
  formulas: string[];
  steps: { title: string; detail: string; takeaway: string }[];
  graph: {
    title: string;
    chartType: 'LINE' | 'BAR';
    xLabel: string;
    yLabel: string;
    caption: string;
    points: { label: string; x: number; y: number }[];
  } | null;
  quiz: {
    question: string;
    options: string[];
    correctIndex: number;
    explanation: string;
  }[];
  followUps: string[];
}

export interface DesktopConfigSummary {
  workerBaseUrl: string;
  mediaBaseUrl: string;
  isStaging: boolean;
  appVersion: string;
  githubRepo: string;
  oauthConfigured: boolean;
  aiTutorConfigured: boolean;
  platform: string;
  secureStorage: SecureStorageStatus;
}

export interface AuthSessionSnapshot {
  token: string | null;
  expiresAt: string | null;
  user: User | null;
  isGuest: boolean;
}

export interface UserPreferences {
  themeMode: AppThemeMode;
  language: AppLanguage;
}
export type LectureResources = {
  documents?: Array<{id:string;title:string;mime_type:string}>;
  drive_previews?: string[];
  youtube_available?: boolean;
};
