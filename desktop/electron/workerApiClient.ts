import crypto from 'node:crypto';
import { URL } from 'node:url';
import type { AppRuntimeConfig } from './config';
import type {
  CatalogStructure,
  Chapter,
  Course,
  CourseLessonsPage,
  CourseStructure,
  EnrolledCourse,
  GitHubUpdateInfo,
  LessonBookmark,
  McqAnswerFeedback,
  McqCatalog,
  McqQuestionsPage,
  MediaUploadStatus,
  NextLessonRef,
  OfflineCapabilitiesSnapshot,
  OfflineEligibility,
  OfflineJwk,
  PlaybackMedia,
  ProviderCategory,
  ServerHealthStatus,
  StructuredTutorAnswer,
  StudyDocument,
  Subject,
  SubjectOutlineResult,
  SubjectTreeNode,
  TutorPromptMode,
  User,
  VideoLesson,
  WatchProgress
} from './types';
import { countTreeLessons } from './outlineTree';

export type PlayAuthorizeResponse =
  | { kind: 'ready'; media: PlaybackMedia; mediaHeaders: Record<string, string> }
  | { kind: 'preparing'; retryAfterSeconds: number; message: string; progressPercent: number | null }
  | { kind: 'failed'; message: string }
  | { kind: 'media_not_linked'; message: string }
  | { kind: 'pending_integration'; message: string }
  | { kind: 'media_source_unavailable'; message: string }
  | { kind: 'unavailable'; message: string }
  | { kind: 'access_denied'; message: string }
  | { kind: 'session_expired'; message: string }
  | { kind: 'network_error'; message: string };

export interface RawGrantResponse {
  grantId: string;
  lessonId: number;
  accountId: string;
  deviceId: string;
  contentVersion: string;
  expiresAtEpochMs: number | null;
  expiresAtIso: string | null;
  isOfflineAllowed: boolean;
  licenseToken: string;
  downloadUrl: string;
  headers: Record<string, string>;
  downloadExpiresAtEpochMs: number | null;
  mimeType: string;
  totalBytes: number | null;
}

export type WorkerGrantApiResult =
  | { kind: 'granted'; grant: RawGrantResponse }
  | { kind: 'preparing'; retryAfterSeconds: number; phase: string | null; progressPercent: number | null; message: string }
  | { kind: 'denied'; reason: string; code: string | null }
  | { kind: 'error'; message: string; httpCode?: number };

export type WorkerRecheckApiResult =
  | {
      kind: 'valid';
      grantId: string | null;
      lessonId: number;
      accountId: string;
      deviceId: string;
      contentVersion: string;
      expiresAtEpochMs: number | null;
      expiresAtIso: string | null;
      licenseToken: string;
    }
  | { kind: 'content_changed'; reason: string }
  | { kind: 'revoked'; reason: string }
  | { kind: 'expired'; reason: string }
  | { kind: 'unreachable' }
  | { kind: 'not_supported' };

export class WorkerApiError extends Error {
  readonly statusCode: number;
  constructor(message: string, statusCode: number) {
    super(message);
    this.statusCode = statusCode;
  }
}

export function isApprovedMediaHttpsUrl(rawUrl: string, allowedHost: string, allowLoopbackForTests = false): boolean {
  let parsed: URL;
  try {
    parsed = new URL(rawUrl);
  } catch {
    return false;
  }
  if (parsed.username || parsed.password) return false;
  if (allowLoopbackForTests && (parsed.hostname === '127.0.0.1' || parsed.hostname === 'localhost')) {
    return parsed.protocol === 'http:' || parsed.protocol === 'https:';
  }
  const effectivePort = parsed.port ? Number(parsed.port) : parsed.protocol === 'https:' ? 443 : 0;
  return (
    parsed.protocol === 'https:' &&
    effectivePort === 443 &&
    parsed.hostname.toLowerCase() === allowedHost.toLowerCase()
  );
}

/**
 * Worker HTTP API client strictly enforcing token boundary separation:
 * - Sends Worker session bearer ONLY to the configured Worker origin.
 * - Sends Media `Authorization` ONLY to `https://scholar.zone.id:443`.
 * - Fires `onSessionExpired` on Worker HTTP 401 so cached sessions expire cleanly.
 */
export class WorkerApiClient {
  private readonly config: AppRuntimeConfig;
  private readonly allowLoopbackMediaForTests: boolean;
  private workerSessionToken: string | null = null;
  private onSessionExpired?: () => void;

  constructor(
    config: AppRuntimeConfig,
    options?: { allowLoopbackMediaForTests?: boolean; onSessionExpired?: () => void }
  ) {
    this.config = config;
    this.allowLoopbackMediaForTests = options?.allowLoopbackMediaForTests ?? false;
    this.onSessionExpired = options?.onSessionExpired;
  }

  setSessionToken(token: string | null): void {
    this.workerSessionToken = token?.trim() || null;
  }

  getSessionToken(): string | null {
    return this.workerSessionToken;
  }

  private async workerFetch(pathAndQuery: string, init: RequestInit = {}, sendAuth = true): Promise<Response> {
    const cleanPath = pathAndQuery.startsWith('/') ? pathAndQuery : `/${pathAndQuery}`;
    const url = `${this.config.workerBaseUrl}${cleanPath}`;
    const headers = new Headers(init.headers);
    if (!headers.has('Accept')) headers.set('Accept', 'application/json');
    if (init.body && !headers.has('Content-Type')) {
      headers.set('Content-Type', 'application/json');
    }

    // Strict origin check: never send Worker session token anywhere except configured Worker origin
    const targetOrigin = new URL(url).origin;
    const workerOrigin = new URL(this.config.workerBaseUrl).origin;
    if (sendAuth && this.workerSessionToken && targetOrigin === workerOrigin) {
      headers.set('Authorization', `Bearer ${this.workerSessionToken}`);
    }

    const res = await fetch(url, { ...init, headers });
    if (res.status === 401 && sendAuth && this.workerSessionToken && !cleanPath.startsWith('/api/auth/google')) {
      this.onSessionExpired?.();
    }
    return res;
  }

  private async workerJson<T = Record<string, unknown>>(
    pathAndQuery: string,
    init: RequestInit = {},
    sendAuth = true
  ): Promise<T> {
    const res = await this.workerFetch(pathAndQuery, init, sendAuth);
    const raw = await res.text();
    let parsed: Record<string, unknown> = {};
    if (raw.trim()) {
      try {
        parsed = JSON.parse(raw) as Record<string, unknown>;
      } catch {
        parsed = {};
      }
    }
    if (!res.ok) {
      const msg =
        asNonEmptyString(parsed.error) ||
        asNonEmptyString(parsed.message) ||
        asNonEmptyString(parsed.reason) ||
        `Request failed (HTTP ${res.status}).`;
      throw new WorkerApiError(msg, res.status);
    }
    return parsed as T;
  }

  async authenticateWithGoogle(idToken: string): Promise<{ token: string; expiresAt: string | null; user: User }> {
    const data = await this.workerJson<Record<string, unknown>>(
      '/api/auth/google',
      {
        method: 'POST',
        body: JSON.stringify({ id_token: idToken })
      },
      false
    );
    const token = asNonEmptyString(data.token);
    const rawUser = asRecord(data.user);
    if (!token || !rawUser) {
      throw new WorkerApiError(asNonEmptyString(data.error) || 'Invalid login response from server.', 500);
    }
    const user = mapUser(rawUser);
    return {
      token,
      expiresAt: asNonEmptyString(data.expires_at),
      user
    };
  }

  async getMe(): Promise<User> {
    const data = await this.workerJson<Record<string, unknown>>('/api/auth/me');
    const rawUser = asRecord(data.user) ?? data;
    return mapUser(rawUser);
  }

  async logout(): Promise<void> {
    try {
      await this.workerFetch('/api/auth/logout', { method: 'POST' }, true);
    } catch {
      // Clear local session regardless of server logout reachability
    }
  }

  async getCatalogStructure(): Promise<CatalogStructure> {
    const data = await this.workerJson<Record<string, unknown>>('/api/catalog/structure', {}, false);
    const rawProviders = Array.isArray(data.providers) ? data.providers : [];
    const providers = rawProviders.map((item, idx) => mapProvider(asRecord(item) ?? {}, idx));
    const rawUnassigned = Array.isArray(data.unassigned_courses) ? data.unassigned_courses : [];
    const unassignedCourses = rawUnassigned.map((item) => mapCourse(asRecord(item) ?? {}));
    return {
      providers,
      unassignedCourses,
      isFromOfflineCache: false
    };
  }

  /**
   * Unified catalog discovery matching https://app.scholar.zone.id:
   * GET /api/providers -> GET /api/providers/{slug}/courses on the same code path
   * for all providers (including Archive), preserving exact API order & labels.
   */
  async discoverCatalog(): Promise<CatalogStructure> {
    try {
      const providerList = await this.getProviders();
      if (providerList.length > 0) {
        const hydrated = await Promise.all(
          providerList.map(async (provider) => {
            const fetchedCourses = await this.getProviderCourses(provider.slug).catch(
              () => provider.courses ?? []
            );
            const resolvedCourses =
              fetchedCourses.length > 0 || !provider.courses?.length
                ? fetchedCourses.map((c) => ({
                    ...c,
                    providerId: c.providerId ?? provider.id,
                    providerSlug: c.providerSlug ?? provider.slug
                  }))
                : provider.courses;
            return {
              ...provider,
              courses: resolvedCourses,
              courseCount: provider.courseCount ?? resolvedCourses.length
            };
          })
        );
        return {
          providers: hydrated,
          unassignedCourses: [],
          isFromOfflineCache: false
        };
      }
    } catch {
      // Fall back to /api/catalog/structure if /api/providers fails
    }
    return this.getCatalogStructure();
  }

  async getCourseStructure(courseId: number): Promise<CourseStructure> {
    const data = await this.workerJson<Record<string, unknown>>(`/api/courses/${courseId}/structure`, {}, true);
    const rawCourse = asRecord(data.course);
    const rawSubjects = Array.isArray(data.subjects) ? data.subjects : [];
    const subjects = rawSubjects.map((item, idx) => mapSubject(asRecord(item) ?? {}, courseId, idx));
    const rawDirectChapters = Array.isArray(data.chapters) ? data.chapters : [];
    const directChapters = rawDirectChapters.map((item, idx) => mapChapter(asRecord(item) ?? {}, 0, idx));
    const hasDirectOutline = Array.isArray(data.outline);
    const directOutline = hasDirectOutline
      ? (data.outline as unknown[]).map((item, idx) => mapOutlineNode(asRecord(item) ?? {}, 0, idx))
      : undefined;
    const unassignedCount = asNumber(data.unassigned_lessons_count) ?? asNumber(data.direct_lessons_count);
    const hasUnassigned =
      typeof data.has_unassigned_lessons === 'boolean'
        ? data.has_unassigned_lessons
        : (unassignedCount ?? 0) > 0;
    const allLessonsCount = asNumber(data.all_lessons_count) ?? asNumber(data.total_lessons);
    return {
      course: rawCourse ? mapCourse(rawCourse) : null,
      subjects,
      directChapters,
      hasDirectOutline,
      directOutline,
      hasUnassignedLessons: hasUnassigned,
      unassignedLessonsCount: unassignedCount,
      allLessonsCount
    };
  }

  async getCourseLessons(courseId: number, offset = 0, unassigned = false): Promise<CourseLessonsPage> {
    const safeOffset = Math.max(0, Math.trunc(offset));
    const q = new URLSearchParams();
    q.set('offset', String(safeOffset));
    if (unassigned) q.set('unassigned', '1');
    const data = await this.workerJson<Record<string, unknown>>(
      `/api/courses/${courseId}/lessons?${q.toString()}`,
      {},
      true
    );
    const rawList = Array.isArray(data.lessons) ? data.lessons : Array.isArray(data.items) ? data.items : [];
    const lessons = rawList.map((item, idx) => mapLesson(asRecord(item) ?? {}, courseId, 0, idx));
    const resolvedOffset = asNumber(data.offset) ?? safeOffset;
    const total = asNumber(data.total) ?? asNumber(data.count);
    const nextOffsetRaw = asNumber(data.next_offset);
    const explicitHasMore = typeof data.has_more === 'boolean' ? data.has_more : null;
    const hasMore =
      explicitHasMore !== null
        ? explicitHasMore
        : nextOffsetRaw !== null
          ? nextOffsetRaw > resolvedOffset && lessons.length > 0
          : total !== null && lessons.length > 0
            ? resolvedOffset + lessons.length < total
            : false;
    const nextOffset =
      nextOffsetRaw !== null
        ? nextOffsetRaw
        : hasMore
          ? resolvedOffset + Math.max(1, lessons.length)
          : null;
    return {
      lessons,
      offset: resolvedOffset,
      total,
      hasMore,
      nextOffset
    };
  }

  async getProviders(): Promise<ProviderCategory[]> {
    const data = await this.workerJson<Record<string, unknown>>('/api/providers', {}, true);
    const list = Array.isArray(data.providers) ? data.providers : [];
    return list.map((item, idx) => mapProvider(asRecord(item) ?? {}, idx));
  }

  async getPublicCourses(): Promise<Course[]> {
    const data = await this.workerJson<Record<string, unknown>>('/api/courses', {}, true);
    return mapCoursesList(data.courses);
  }

  async getProviderCourses(slug: string): Promise<Course[]> {
    const data = await this.workerJson<Record<string, unknown>>(
      `/api/providers/${encodeURIComponent(slug)}/courses`,
      {},
      true
    );
    return mapCoursesList(data.courses);
  }

  async getMyCourses(): Promise<EnrolledCourse[]> {
    const data = await this.workerJson<Record<string, unknown>>('/api/my-courses', {}, true);
    const list = Array.isArray(data.courses) ? data.courses : [];
    return list.map((item) => {
      const row = asRecord(item) ?? {};
      const expiresAt = asNonEmptyString(row.expires_at);
      const expiryMs = expiresAt ? Date.parse(expiresAt) : Number.NaN;
      return {
        id: asNumber(row.id) ?? 0,
        title: asNonEmptyString(row.title) ?? 'Course',
        description: asNonEmptyString(row.description) ?? '',
        thumbnailUrl: asNonEmptyString(row.thumbnail_url),
        expiresAt,
        isExpired: Number.isFinite(expiryMs) ? expiryMs <= Date.now() : false
      };
    });
  }

  async getCourseDetails(courseId: number): Promise<Course> {
    const data = await this.workerJson<Record<string, unknown>>(`/api/courses/${courseId}`, {}, true);
    const row = asRecord(data.course) ?? data;
    return mapCourse(row);
  }

  async getCourseSubjects(courseId: number): Promise<Subject[]> {
    const data = await this.workerJson<Record<string, unknown>>(`/api/courses/${courseId}/subjects`, {}, true);
    const list = Array.isArray(data.subjects) ? data.subjects : [];
    return list.map((item, idx) => mapSubject(asRecord(item) ?? {}, courseId, idx));
  }

  async getSubjectChapters(subjectId: number): Promise<Chapter[]> {
    const data = await this.workerJson<Record<string, unknown>>(`/api/subjects/${subjectId}/chapters`, {}, true);
    const list = Array.isArray(data.chapters) ? data.chapters : [];
    return list.map((item, idx) => mapChapter(asRecord(item) ?? {}, subjectId, idx));
  }

  async getSubjectOutline(subjectId: number): Promise<SubjectOutlineResult> {
    const data = await this.workerJson<Record<string, unknown>>(`/api/subjects/${subjectId}/chapters`, {}, true);
    const hasOutline = Array.isArray(data.outline);
    const outline = hasOutline
      ? (data.outline as unknown[]).map((item, idx) => mapOutlineNode(asRecord(item) ?? {}, subjectId, idx))
      : [];
    const list = Array.isArray(data.chapters) ? data.chapters : [];
    const chapters = list.map((item, idx) => mapChapter(asRecord(item) ?? {}, subjectId, idx));
    return { hasOutline, outline, chapters };
  }

  async getChapterLessons(chapterId: number, courseId: number): Promise<VideoLesson[]> {
    const data = await this.workerJson<Record<string, unknown>>(`/api/chapters/${chapterId}/lessons`, {}, true);
    const list = Array.isArray(data.lessons) ? data.lessons : [];
    return list.map((item, idx) => mapLesson(asRecord(item) ?? {}, courseId, chapterId, idx));
  }

  async getLessonDetail(lessonId: number, courseId: number, chapterId: number): Promise<VideoLesson> {
    const data = await this.workerJson<Record<string, unknown>>(`/api/lessons/${lessonId}`, {}, true);
    const row = asRecord(data.lesson) ?? (asPositiveInt(data.id) ? data : null);
    if (!row) throw new WorkerApiError('Lesson details were unavailable.', 404);
    const extraDocs = Array.isArray(data.documents) ? data.documents : undefined;
    const rawNextLesson = asRecord(data.next_lesson) ?? asRecord(row.next_lesson);
    const lesson = mapLesson(row, courseId, chapterId, 0, extraDocs, rawNextLesson);
    const playlist = Array.isArray(data.playlist) ? data.playlist.flatMap(entry => {
      const item = mapNextLessonRef(asRecord(entry));
      return item ? [item] : [];
    }) : [];
    return { ...lesson, playlist };
  }

  async getYouTubeEmbed(lessonId: number): Promise<string | null> {
    if (!Number.isSafeInteger(lessonId) || lessonId <= 0) return null;
    const materials = await this.workerJson<{ youtube_available?: boolean }>(`/api/lessons/${lessonId}/materials`, {}, true);
    if (materials.youtube_available !== true) return null;
    const { embed_url } = await this.workerJson<{ embed_url?: string }>(`/api/lessons/${lessonId}/youtube`, {}, true);
    return typeof embed_url === 'string' && /^https:\/\/www\.youtube-nocookie\.com\/embed\/[\w-]{11}$/.test(embed_url)
      ? embed_url : null;
  }

  async getLessonBookmarks(): Promise<LessonBookmark[]> {
    const data = await this.workerJson<Record<string, unknown>>('/api/bookmarks', {}, true);
    if (data.success === false) {
      throw new WorkerApiError(asNonEmptyString(data.error) || 'Unable to load bookmarks.', 400);
    }
    const raw =
      (Array.isArray(data.bookmarks) && data.bookmarks) ||
      (Array.isArray(data.items) && data.items) ||
      (Array.isArray(data.lessons) && data.lessons) ||
      (Array.isArray(data.data) && data.data) ||
      [];
    const result: LessonBookmark[] = [];
    for (const entry of raw) {
      const row = asRecord(entry);
      if (!row) continue;
      const nestedLesson = asRecord(row.lesson);
      const nestedCourse = asRecord(row.course);
      const lessonId =
        asPositiveInt(row.lesson_id) ??
        asPositiveInt(row.lessonId) ??
        asPositiveInt(nestedLesson?.id) ??
        asPositiveInt(row.id);
      if (!lessonId) continue;
      result.push({
        lessonId,
        courseId: asPositiveInt(row.course_id) ?? asPositiveInt(row.courseId) ?? asPositiveInt(nestedLesson?.course_id) ?? asPositiveInt(nestedCourse?.id),
        chapterId: asPositiveInt(row.chapter_id) ?? asPositiveInt(row.chapterId) ?? asPositiveInt(nestedLesson?.chapter_id),
        lessonTitle:
          asNonEmptyString(row.lesson_title) ??
          asNonEmptyString(row.lessonTitle) ??
          asNonEmptyString(nestedLesson?.title) ??
          asNonEmptyString(row.title) ??
          asNonEmptyString(row.name) ??
          `Lesson #${lessonId}`,
        courseTitle:
          asNonEmptyString(row.course_title) ??
          asNonEmptyString(row.courseTitle) ??
          asNonEmptyString(nestedCourse?.title) ??
          '',
        createdAt: asNonEmptyString(row.created_at) ?? asNonEmptyString(row.createdAt) ?? asNonEmptyString(row.bookmarked_at)
      });
    }
    return result;
  }

  async addLessonBookmark(lessonId: number): Promise<void> {
    await this.workerJson('/api/bookmarks', {
      method: 'POST',
      body: JSON.stringify({ lesson_id: lessonId })
    });
  }

  async removeLessonBookmark(lessonId: number): Promise<void> {
    await this.workerJson(`/api/bookmarks/${lessonId}`, { method: 'DELETE' });
  }

  async updateWatchProgress(lessonId: number, positionSeconds: number, completed: boolean): Promise<void> {
    if (lessonId <= 0) return;
    await this.workerJson('/api/progress', {
      method: 'POST',
      body: JSON.stringify({
        lesson_id: lessonId,
        position_seconds: Math.max(0, Math.floor(positionSeconds)),
        completed
      })
    });
  }

  async getContinueWatching(): Promise<WatchProgress[]> {
    const data = await this.workerJson<Record<string, unknown>>('/api/continue-watching', {}, true);
    const raw =
      (Array.isArray(data.items) && data.items) ||
      (Array.isArray(data.lessons) && data.lessons) ||
      (Array.isArray(data.continue_watching) && data.continue_watching) ||
      [];
    return raw
      .map((item): WatchProgress | null => {
        const row = asRecord(item);
        if (!row) return null;
        const lessonId = asPositiveInt(row.lesson_id) ?? asPositiveInt(row.id);
        if (!lessonId) return null;
        const posSec = asNumber(row.position_seconds) ?? asNumber(row.progress_seconds) ?? 0;
        const durSec = asNumber(row.duration_seconds) ?? 0;
        const completed = Boolean(row.completed);
        return {
          lessonId,
          previewKey: null,
          courseId: asPositiveInt(row.course_id) ?? 0,
          lessonTitle: asNonEmptyString(row.lesson_title) ?? asNonEmptyString(row.title) ?? `Lesson #${lessonId}`,
          courseTitle: asNonEmptyString(row.course_title) ?? '',
          positionMs: Math.max(0, posSec * 1000),
          durationMs: Math.max(0, durSec * 1000),
          completed,
          updatedAtMs: Date.now(),
          isSyncedFromServer: true
        };
      })
      .filter((x): x is WatchProgress => x !== null && !x.completed);
  }

  async requestLessonPlayback(
    lessonId: number,
    lessonTitle: string,
    courseTitle: string,
    generation: number
  ): Promise<PlayAuthorizeResponse> {
    let res: Response;
    try {
      res = await this.workerFetch(`/api/lessons/${lessonId}/play`, { method: 'POST' }, true);
    } catch {
      return {
        kind: 'network_error',
        message: 'Network error while requesting playback authorization. Please check your connection.'
      };
    }

    const raw = await res.text();
    let body: Record<string, unknown> = {};
    if (raw.trim()) {
      try {
        body = JSON.parse(raw) as Record<string, unknown>;
      } catch {
        body = {};
      }
    }

    if (res.status === 200) {
      const status = asNonEmptyString(body.status)?.toLowerCase() ?? null;
      if (status === 'failed') {
        return {
          kind: 'failed',
          message:
            asNonEmptyString(body.error) ||
            asNonEmptyString(body.message) ||
            'Video preparation failed. Click Retry to try again.'
        };
      }

      const streamUrl = asNonEmptyString(body.url) || '';
      const rawHeaders = asRecord(body.headers) ?? {};
      const authKey = Object.keys(rawHeaders).find((k) => k.toLowerCase() === 'authorization');
      const authorization = authKey ? asNonEmptyString(rawHeaders[authKey]) : null;
      if (
        !streamUrl ||
        !isApprovedMediaHttpsUrl(streamUrl, this.config.mediaHost, this.allowLoopbackMediaForTests) ||
        !authorization ||
        !authorization.startsWith('Bearer ') ||
        authorization.length <= 7
      ) {
        return {
          kind: 'unavailable',
          message: asNonEmptyString(body.error) || asNonEmptyString(body.message) || 'Invalid stream URL or playback authorization.'
        };
      }

      const playbackStatus = status === 'streamable' || status === 'ready' ? status : null;
      const deliverySource =
        asNonEmptyString(body.delivery_source)?.toLowerCase() ??
        (playbackStatus === 'streamable' ? 'origin' : playbackStatus === 'ready' ? 'telegram' : null);
      const phase = asNonEmptyString(body.phase)?.toLowerCase() ?? null;
      const dlPct =
        asNumber(body.download_progress) ?? (phase === 'downloading' ? asNumber(body.progress_percent) : null);
      const ulPct =
        asNumber(body.upload_progress) ?? (phase === 'uploading' ? asNumber(body.progress_percent) : null);

      return {
        kind: 'ready',
        mediaHeaders: { Authorization: authorization },
        media: {
          lessonId,
          previewKey: null,
          title: lessonTitle,
          subtitle: courseTitle,
          streamUrl,
          expiresAt: asNonEmptyString(body.expires_at),
          isHls: streamUrl.toLowerCase().includes('.m3u8'),
          isSamplePreview: false,
          isOfflinePlayback: false,
          mediaId: asNonEmptyString(body.media_id),
          playbackStatus,
          deliverySource,
          phase,
          downloadProgressPercent: dlPct !== null ? clampPercent(dlPct) : null,
          uploadProgressPercent: ulPct !== null ? clampPercent(ulPct) : null,
          authorizationGeneration: generation
        }
      };
    }

    if (res.status === 202) {
      const headerRetry = Number.parseFloat(res.headers.get('Retry-After') || '');
      const bodyRetry = asNumber(body.retry_after_seconds);
      const retryAfterSeconds = Math.min(60, Math.max(1, Math.round(Number.isFinite(headerRetry) ? headerRetry : (bodyRetry ?? 3))));
      const phase = asNonEmptyString(body.phase)?.toLowerCase() ?? '';
      const message =
        phase === 'queued'
          ? 'Video queued'
          : phase === 'resolving'
            ? 'Resolving video source'
            : phase === 'downloading'
              ? 'Downloading the video'
              : phase === 'uploading'
                ? 'Finishing video preparation'
                : phase === 'verifying'
                  ? 'Verifying the saved video'
                  : phase === 'downloaded' || phase === 'ready'
                    ? 'Getting the video ready to play'
                    : asNonEmptyString(body.message) || 'Getting video ready';
      const pct = asNumber(body.progress_percent) ?? asNumber(body.download_progress) ?? asNumber(body.upload_progress);
      return {
        kind: 'preparing',
        retryAfterSeconds,
        message,
        progressPercent: pct !== null ? clampPercent(pct) : null
      };
    }

    if (res.status === 401) {
      return { kind: 'session_expired', message: asNonEmptyString(body.error) || 'Session expired. Please sign in again.' };
    }
    if (res.status === 403) {
      return { kind: 'access_denied', message: asNonEmptyString(body.error) || 'You do not have access to play this lesson.' };
    }

    const code = asNonEmptyString(body.code)?.toUpperCase() || '';
    if (code === 'MEDIA_NOT_LINKED') {
      return { kind: 'media_not_linked', message: 'This lesson has no video yet. Check back soon.' };
    }
    if (code === 'MEDIA_SOURCE_UNAVAILABLE') {
      return { kind: 'media_source_unavailable', message: 'Video source is temporarily offline. Try again in a few minutes.' };
    }
    if (res.status === 404 || res.status === 409) {
      return { kind: 'unavailable', message: asNonEmptyString(body.error) || 'This lesson video is unavailable for your account.' };
    }
    if (res.status === 503 && body.status === 'failed') {
      return { kind: 'failed', message: asNonEmptyString(body.error) || 'Video preparation failed.' };
    }
    if (res.status === 503) {
      return { kind: 'pending_integration', message: asNonEmptyString(body.error) || 'Playback is unavailable on this server.' };
    }
    return {
      kind: 'network_error',
      message: asNonEmptyString(body.error) || asNonEmptyString(body.message) || `Playback request failed (HTTP ${res.status}).`
    };
  }

  async fetchMediaUploadStatus(mediaId: string): Promise<MediaUploadStatus | null> {
    const clean = mediaId.trim();
    if (!clean) return null;
    try {
      const url = `${this.config.mediaBaseUrl}/api/v1/media/${encodeURIComponent(clean)}/status`;
      const res = await fetch(url, { method: 'GET' });
      if (!res.ok) return null;
      const dto = (await res.json()) as Record<string, unknown>;
      const status = asNonEmptyString(dto.status)?.toLowerCase();
      if (!status) return null;
      const dl = asNumber(dto.download_progress);
      const ul = asNumber(dto.upload_progress);
      return {
        status,
        downloadProgressPercent: dl !== null ? clampPercent(dl) : null,
        uploadProgressPercent: ul !== null ? clampPercent(ul) : null,
        streamAvailable: typeof dto.stream_available === 'boolean' ? dto.stream_available : true
      };
    } catch {
      return null;
    }
  }

  async getMcqCatalog(subject?: string, chapter?: string): Promise<McqCatalog> {
    const q = new URLSearchParams();
    if (subject?.trim()) q.set('subject', subject.trim());
    if (chapter?.trim()) q.set('chapter', chapter.trim());
    const qs = q.toString() ? `?${q.toString()}` : '';
    const data = await this.workerJson<Record<string, unknown>>(`/api/mcq/catalog${qs}`, {}, true);
    if (data.success === false) {
      throw new WorkerApiError(asNonEmptyString(data.error) || 'Failed to load MCQ catalog.', 400);
    }
    return {
      level: asNonEmptyString(data.level) ?? '',
      values: toCleanStringArray(data.values),
      examTypes: toCleanStringArray(data.exam_types),
      boards: toCleanStringArray(data.boards),
      years: Array.isArray(data.years)
        ? Array.from(new Set(data.years.map(asPositiveInt).filter((n): n is number => n !== null))).sort((a, b) => b - a)
        : [],
      tags: toCleanStringArray(data.tags)
    };
  }

  async getMcqQuestions(filters: {
    subject?: string;
    chapter?: string;
    topic?: string;
    examType?: string;
    board?: string;
    year?: number;
    tag?: string;
    limit?: number;
    after?: string | null;
  }): Promise<McqQuestionsPage> {
    const q = new URLSearchParams();
    if (filters.subject) q.set('subject', filters.subject);
    if (filters.chapter) q.set('chapter', filters.chapter);
    if (filters.topic) q.set('topic', filters.topic);
    if (filters.examType) q.set('exam_type', filters.examType);
    if (filters.board) q.set('board', filters.board);
    if (filters.year) q.set('year', String(filters.year));
    if (filters.tag) q.set('tag', filters.tag);
    if (filters.limit) q.set('limit', String(filters.limit));
    if (filters.after) q.set('after', filters.after);
    const qs = q.toString() ? `?${q.toString()}` : '';
    const data = await this.workerJson<Record<string, unknown>>(`/api/mcq/questions${qs}`, {}, true);
    if (data.success === false) {
      throw new WorkerApiError(asNonEmptyString(data.error) || 'Failed to load MCQ questions.', 400);
    }
    const rawList = Array.isArray(data.questions) ? data.questions : [];
    return {
      questions: rawList
        .map((item) => {
          const row = asRecord(item);
          if (!row) return null;
          const id = asFlexibleId(row.id);
          const question = asNonEmptyString(row.question);
          const choices = toCleanStringArray(row.choices);
          if (!id || !question || choices.length === 0) return null;
          return {
            id,
            question,
            choices,
            subject: asNonEmptyString(row.subject),
            chapter: asNonEmptyString(row.chapter),
            topic: asNonEmptyString(row.topic),
            examType: asNonEmptyString(row.exam_type),
            board: asNonEmptyString(row.board),
            examYear: asPositiveInt(row.exam_year),
            tags: toCleanStringArray(row.tags)
          };
        })
        .filter((x): x is NonNullable<typeof x> => x !== null),
      nextAfter: asFlexibleId(data.next_after)
    };
  }

  async submitMcqAnswer(questionId: string, choiceIndex: number): Promise<McqAnswerFeedback> {
    const data = await this.workerJson<Record<string, unknown>>(
      `/api/mcq/questions/${encodeURIComponent(questionId)}/answer`,
      {
        method: 'POST',
        body: JSON.stringify({ choice_index: choiceIndex })
      },
      true
    );
    if (data.success === false) {
      throw new WorkerApiError(asNonEmptyString(data.error) || 'Failed to score MCQ answer.', 400);
    }
    return {
      correct: Boolean(data.correct),
      correctIndex: asNumber(data.correct_index) ?? -1,
      explanation: asNonEmptyString(data.explanation)
    };
  }

  // Offline API endpoints (Worker session bearer kept strictly on Worker; capabilities is public)
  async fetchOfflineCapabilities(): Promise<{ snapshot: OfflineCapabilitiesSnapshot; httpCode: number } | null> {
    try {
      const res = await this.workerFetch('/api/offline/capabilities', { method: 'GET' }, false);
      if (res.status === 404 || res.status === 501) {
        return {
          httpCode: res.status,
          snapshot: {
            supported: false,
            grantMaxSeconds: 172_800,
            keys: [],
            fetchedAtEpochMs: Date.now()
          }
        };
      }
      if (!res.ok) return null;
      const body = (await res.json()) as Record<string, unknown>;
      const rawKeys = Array.isArray(body.keys) ? body.keys : [];
      const keys: OfflineJwk[] = rawKeys
        .map((k): OfflineJwk | null => {
          const row = asRecord(k);
          if (!row) return null;
          const kty = asNonEmptyString(row.kty);
          const crv = asNonEmptyString(row.crv);
          const x = asNonEmptyString(row.x);
          const y = asNonEmptyString(row.y);
          const kid = asNonEmptyString(row.kid);
          if (!kty || !crv || !x || !y || !kid) return null;
          return {
            kty,
            crv,
            x,
            y,
            kid,
            use: asNonEmptyString(row.use) ?? undefined,
            alg: asNonEmptyString(row.alg) ?? undefined
          };
        })
        .filter((k): k is OfflineJwk => k !== null);

      const maxSecRaw = asNumber(body.grant_max_seconds) ?? 172_800;
      const maxSec = Math.min(172_800, Math.max(60, maxSecRaw));
      return {
        httpCode: 200,
        snapshot: {
          supported: body.supported === true && keys.length > 0,
          grantMaxSeconds: maxSec,
          keys,
          fetchedAtEpochMs: Date.now()
        }
      };
    } catch {
      return null;
    }
  }

  async checkLessonOfflineEligibility(lessonId: number): Promise<OfflineEligibility> {
    if (lessonId <= 0) return { lessonId, isAllowed: false, reason: 'Invalid lesson.' };
    try {
      const res = await this.workerFetch(`/api/lessons/${lessonId}/offline/eligibility`, { method: 'GET' }, true);
      const body = (await res.json().catch(() => ({}))) as Record<string, unknown>;
      if (res.status === 200) {
        const isAllowed = body.is_allowed === true;
        return {
          lessonId: asNumber(body.lesson_id) ?? lessonId,
          isAllowed,
          reason: isAllowed
            ? null
            : formatOfflineDenialMessage(
                asNonEmptyString(body.code),
                asNonEmptyString(body.reason) ?? asNonEmptyString(body.error) ?? asNonEmptyString(body.message),
                'Offline downloads are not included in your current course package.'
              )
        };
      }
      if (res.status === 401) {
        return { lessonId, isAllowed: false, reason: 'Sign in to download lessons for offline study.' };
      }
      if (res.status === 403) {
        return {
          lessonId,
          isAllowed: false,
          reason: formatOfflineDenialMessage(
            asNonEmptyString(body.code),
            asNonEmptyString(body.reason) ?? asNonEmptyString(body.error) ?? asNonEmptyString(body.message),
            'Offline downloads are not included in your current course package.'
          )
        };
      }
      return {
        lessonId,
        isAllowed: false,
        reason:
          asNonEmptyString(body.reason) ??
          asNonEmptyString(body.error) ??
          `Offline downloads are unavailable (HTTP ${res.status}).`
      };
    } catch {
      return {
        lessonId,
        isAllowed: false,
        reason: 'Connect to the internet to check offline download eligibility.'
      };
    }
  }

  async requestLessonOfflineGrant(lessonId: number, deviceId: string): Promise<WorkerGrantApiResult> {
    let res: Response;
    try {
      res = await this.workerFetch(
        `/api/lessons/${lessonId}/offline/grant`,
        {
          method: 'POST',
          body: JSON.stringify({ device_id: deviceId })
        },
        true
      );
    } catch {
      return {
        kind: 'error',
        message: 'Network error while requesting offline download access. Please check your connection.'
      };
    }

    const body = (await res.json().catch(() => ({}))) as Record<string, unknown>;
    if (res.status === 200) {
      if (body.is_offline_allowed === false) {
        return {
          kind: 'denied',
          code: asNonEmptyString(body.code),
          reason: formatOfflineDenialMessage(
            asNonEmptyString(body.code),
            asNonEmptyString(body.reason) ?? asNonEmptyString(body.error) ?? asNonEmptyString(body.message),
            'Offline downloads are not included in your current course package.'
          )
        };
      }

      const rawHeaders = asRecord(body.headers) ?? {};
      const authKey = Object.keys(rawHeaders).find((k) => k.toLowerCase() === 'authorization');
      const authVal = authKey ? asNonEmptyString(rawHeaders[authKey]) : null;
      const grantId = asNonEmptyString(body.grant_id) ?? '';
      const accountId = asNonEmptyString(body.account_id) ?? '';
      const respDeviceId = asNonEmptyString(body.device_id) ?? '';
      const contentVersion = asNonEmptyString(body.content_version) ?? '';
      const licenseToken = asNonEmptyString(body.license_token) ?? '';
      const downloadUrl = asNonEmptyString(body.download_url) ?? '';

      return {
        kind: 'granted',
        grant: {
          grantId,
          lessonId: asNumber(body.lesson_id) ?? lessonId,
          accountId,
          deviceId: respDeviceId,
          contentVersion,
          expiresAtEpochMs: asNumber(body.expires_at_epoch_ms),
          expiresAtIso: asNonEmptyString(body.expires_at),
          isOfflineAllowed: true,
          licenseToken,
          downloadUrl,
          headers: authVal ? { Authorization: authVal } : {},
          downloadExpiresAtEpochMs: parseTimestampMs(
            asNumber(body.download_expires_at_epoch_ms),
            asNonEmptyString(body.download_expires_at)
          ),
          mimeType: asNonEmptyString(body.mime_type) ?? 'video/mp4',
          totalBytes: asPositiveInt(body.total_bytes)
        }
      };
    }

    if (res.status === 202) {
      const headerRetry = Number.parseFloat(res.headers.get('Retry-After') || '');
      const bodyRetry = asNumber(body.retry_after_seconds);
      const retryAfterSeconds = Math.min(60, Math.max(1, Math.round(Number.isFinite(headerRetry) ? headerRetry : (bodyRetry ?? 3))));
      const phase = asNonEmptyString(body.phase)?.toLowerCase() ?? null;
      const rawPct = asNumber(body.progress_percent);
      const progressPercent = rawPct !== null ? clampPercent(rawPct) : null;
      return {
        kind: 'preparing',
        retryAfterSeconds,
        phase,
        progressPercent,
        message: formatPreparingOfflineMessage(phase, asNonEmptyString(body.message), progressPercent)
      };
    }

    if (res.status === 401) {
      return { kind: 'error', message: 'Session expired. Please sign in again.', httpCode: 401 };
    }
    if (res.status === 403) {
      return {
        kind: 'denied',
        code: asNonEmptyString(body.code),
        reason: formatOfflineDenialMessage(
          asNonEmptyString(body.code),
          asNonEmptyString(body.reason) ?? asNonEmptyString(body.error) ?? asNonEmptyString(body.message),
          'Offline downloads are not included in your current course package.'
        )
      };
    }
    return {
      kind: 'error',
      httpCode: res.status,
      message:
        asNonEmptyString(body.reason) ??
        asNonEmptyString(body.error) ??
        asNonEmptyString(body.message) ??
        `Offline grant request failed (HTTP ${res.status}).`
    };
  }

  async recheckLessonOfflineGrant(
    lessonId: number,
    accountId: string,
    deviceId: string,
    contentVersion: string
  ): Promise<WorkerRecheckApiResult> {
    let res: Response;
    try {
      res = await this.workerFetch(
        `/api/lessons/${lessonId}/offline/recheck`,
        {
          method: 'POST',
          body: JSON.stringify({ device_id: deviceId, content_version: contentVersion })
        },
        true
      );
    } catch {
      return { kind: 'unreachable' };
    }

    if (res.status === 404 && !res.headers.get('content-type')?.includes('json')) {
      return { kind: 'not_supported' };
    }

    const body = (await res.json().catch(() => ({}))) as Record<string, unknown>;
    if (res.status === 200) {
      if (body.is_offline_allowed === false) {
        return {
          kind: 'revoked',
          reason: formatOfflineDenialMessage(
            asNonEmptyString(body.code),
            asNonEmptyString(body.reason) ?? asNonEmptyString(body.error) ?? asNonEmptyString(body.message),
            'Offline access is no longer available for your account or package.'
          )
        };
      }
      const respVersion = asNonEmptyString(body.content_version) ?? contentVersion;
      if (respVersion !== contentVersion) {
        return {
          kind: 'content_changed',
          reason: 'This lesson video was updated on the server and must be downloaded again.'
        };
      }
      return {
        kind: 'valid',
        grantId: asNonEmptyString(body.grant_id),
        lessonId: asNumber(body.lesson_id) ?? lessonId,
        accountId: asNonEmptyString(body.account_id) ?? accountId,
        deviceId: asNonEmptyString(body.device_id) ?? deviceId,
        contentVersion: respVersion,
        expiresAtEpochMs: asNumber(body.expires_at_epoch_ms),
        expiresAtIso: asNonEmptyString(body.expires_at),
        licenseToken: asNonEmptyString(body.license_token) ?? ''
      };
    }

    if (res.status === 403) {
      return {
        kind: 'revoked',
        reason: formatOfflineDenialMessage(
          asNonEmptyString(body.code),
          asNonEmptyString(body.reason) ?? asNonEmptyString(body.error) ?? asNonEmptyString(body.message),
          'Offline access is no longer available for your account or package.'
        )
      };
    }
    if (res.status === 409) {
      return {
        kind: 'content_changed',
        reason: 'This lesson video was updated on the server and must be downloaded again.'
      };
    }
    if (res.status === 404) {
      return {
        kind: 'revoked',
        reason: asNonEmptyString(body.reason) ?? 'This lesson is no longer available for offline playback.'
      };
    }
    if (res.status === 401) {
      return { kind: 'expired', reason: 'Session expired. Sign in again to renew offline access.' };
    }
    return { kind: 'unreachable' };
  }

  async checkServerHealth(): Promise<ServerHealthStatus> {
    const start = Date.now();
    try {
      const res = await this.workerFetch('/health', { method: 'GET' }, false);
      const latencyMs = Date.now() - start;
      if (res.ok) {
        return {
          online: true,
          latencyMs,
          checkedAtMs: Date.now(),
          message: 'Connected to AmarStudy server'
        };
      }
      return {
        online: false,
        latencyMs,
        checkedAtMs: Date.now(),
        message: `Server responded with HTTP ${res.status}`
      };
    } catch {
      return {
        online: false,
        latencyMs: null,
        checkedAtMs: Date.now(),
        message: 'Unable to reach AmarStudy server'
      };
    }
  }

  async checkGitHubUpdates(currentVersion: string): Promise<GitHubUpdateInfo> {
    const repo = this.config.githubRepo;
    if (!/^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(repo)) {
      throw new Error('GitHub release repository is not configured.');
    }

    const res = await fetch(`https://api.github.com/repos/${repo}/releases?per_page=15`, {
      headers: {
        Accept: 'application/vnd.github+json',
        'User-Agent': `AmarStudy-Desktop/${currentVersion}`
      }
    });
    if (!res.ok) {
      throw new Error(`GitHub Releases returned HTTP ${res.status}.`);
    }

    const releases = (await res.json()) as Array<{
      tag_name?: string;
      name?: string;
      body?: string;
      draft?: boolean;
      prerelease?: boolean;
      html_url?: string;
      assets?: Array<{ name?: string; browser_download_url?: string }>;
    }>;

    const valid = releases.filter((r) => !r.draft && (this.config.isStaging ? true : !r.prerelease));
    const candidate = valid[0];
    if (!candidate) {
      return {
        hasUpdate: false,
        currentVersion,
        latestVersion: currentVersion,
        tagName: '',
        releaseName: '',
        notes: '',
        releaseUrl: `https://github.com/${repo}/releases`,
        installerUrl: null,
        installerName: null,
        sha256Url: null,
        isPrerelease: false
      };
    }

    const tagName = candidate.tag_name || '';
    const releaseName = candidate.name || tagName;
    const latestVersion = extractVersionFromRelease(tagName, releaseName) ?? currentVersion;
    const hasUpdate = compareSemver(latestVersion, currentVersion) > 0;

    const assets = candidate.assets || [];
    const targetAsset =
      process.platform === 'win32'
        ? assets.find((a) => (a.name || '').toLowerCase().endsWith('.exe'))
        : assets.find((a) => {
            const lower = (a.name || '').toLowerCase();
            return lower.endsWith('.appimage') || lower.endsWith('.deb');
          });
    const shaAsset = targetAsset
      ? assets.find((a) => (a.name || '').toLowerCase() === `${(targetAsset.name || '').toLowerCase()}.sha256`)
      : undefined;

    const installerUrl =
      targetAsset?.browser_download_url && isTrustedGitHubUrl(targetAsset.browser_download_url)
        ? targetAsset.browser_download_url
        : null;
    const sha256Url =
      shaAsset?.browser_download_url && isTrustedGitHubUrl(shaAsset.browser_download_url)
        ? shaAsset.browser_download_url
        : null;
    const releaseUrl =
      candidate.html_url && isTrustedGitHubUrl(candidate.html_url)
        ? candidate.html_url
        : `https://github.com/${repo}/releases`;

    return {
      hasUpdate,
      currentVersion,
      latestVersion,
      tagName,
      releaseName,
      notes: candidate.body || '',
      releaseUrl,
      installerUrl,
      installerName: targetAsset?.name || null,
      sha256Url,
      isPrerelease: Boolean(candidate.prerelease)
    };
  }

  async askAiTutor(params: {
    question: string;
    mode: TutorPromptMode;
    courseContext?: string;
    history: Array<{ role: 'user' | 'assistant'; text: string }>;
  }): Promise<StructuredTutorAnswer> {
    const endpoint = this.config.aiTutorEndpoint;
    const apiKey = this.config.geminiApiKey;

    if (!endpoint && !apiKey) {
      throw new Error(
        'Amar Tutor is not configured on this desktop build. Set AMAR_AI_TUTOR_ENDPOINT or AMAR_GEMINI_API_KEY to enable live AI tutoring.'
      );
    }

    const systemInstruction = [
      'You are AmarStudy AI Tutor for Bangladeshi SSC/HSC/admission students.',
      `Requested response style mode: ${params.mode}.`,
      params.courseContext ? `Course context: ${params.courseContext}.` : '',
      'Respond ONLY with a single JSON object matching schema:',
      '{"summary":string,"formulas":string[],"steps":[{"title":string,"detail":string,"takeaway":string}],"graph":null|{"title":string,"chartType":"LINE"|"BAR","xLabel":string,"yLabel":string,"caption":string,"points":[{"label":string,"x":number,"y":number}]},"quiz":[{"question":string,"options":string[],"correctIndex":number,"explanation":string}],"followUps":string[]}'
    ]
      .filter(Boolean)
      .join('\n');

    if (endpoint) {
      const headers: Record<string, string> = { 'Content-Type': 'application/json' };
      if (this.workerSessionToken && endpoint.startsWith(this.config.workerBaseUrl)) {
        headers.Authorization = `Bearer ${this.workerSessionToken}`;
      }
      const res = await fetch(endpoint, {
        method: 'POST',
        headers,
        body: JSON.stringify({
          prompt: params.question,
          mode: params.mode,
          courseContext: params.courseContext || null,
          history: params.history.slice(-6)
        })
      });
      if (!res.ok) {
        throw new Error(`AI Tutor service returned HTTP ${res.status}.`);
      }
      const raw = await res.text();
      return parseTutorJson(raw);
    }

    // Direct Gemini REST call when AMAR_GEMINI_API_KEY is explicitly configured for desktop
    const url = 'https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent';
    const contents = [
      ...params.history.slice(-6).map((h) => ({
        role: h.role === 'assistant' ? 'model' : 'user',
        parts: [{ text: h.text }]
      })),
      { role: 'user', parts: [{ text: params.question }] }
    ];
    const res = await fetch(url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'x-goog-api-key': apiKey
      },
      body: JSON.stringify({
        systemInstruction: { parts: [{ text: systemInstruction }] },
        contents,
        generationConfig: {
          responseMimeType: 'application/json',
          temperature: 0.3
        }
      })
    });
    if (!res.ok) {
      throw new Error(`Gemini AI Tutor request failed (HTTP ${res.status}).`);
    }
    const payload = (await res.json()) as {
      candidates?: Array<{ content?: { parts?: Array<{ text?: string }> } }>;
    };
    const text = payload.candidates?.[0]?.content?.parts?.[0]?.text || '';
    return parseTutorJson(text);
  }
}

export function formatOfflineDenialMessage(code: string | null, reason: string | null, fallback: string): string {
  const norm = (code || '').trim().toUpperCase();
  const clean = reason?.trim() || null;
  if (norm.includes('PACKAGE') || clean?.toLowerCase().includes('package')) {
    return clean && clean.includes(' ') ? clean : 'Offline downloads are not included in your current course package.';
  }
  if (norm.includes('EXPIRED') || clean?.toLowerCase().includes('expired')) {
    return clean && clean.includes(' ') ? clean : 'Offline access has expired. Connect to the internet to renew.';
  }
  if (norm === 'OFFLINE_CONTENT_CHANGED') {
    return 'This lesson video was updated on the server and must be downloaded again.';
  }
  if (norm.includes('ENROLL') || clean?.toLowerCase().includes('enroll')) {
    return clean && clean.includes(' ') ? clean : 'Active course enrollment is required for offline downloads.';
  }
  if (clean && clean.includes(' ')) return clean;
  return fallback;
}

export function formatPreparingOfflineMessage(phase: string | null, serverMessage: string | null, pct: number | null): string {
  const base =
    phase === 'queued'
      ? 'Preparing video (queued)'
      : phase === 'resolving'
        ? 'Preparing video source'
        : phase === 'downloading'
          ? 'Preparing video on server'
          : phase === 'uploading'
            ? 'Finalizing offline video'
            : phase === 'verifying'
              ? 'Verifying video file'
              : serverMessage?.trim() || 'Preparing video for offline download';
  return pct !== null ? `${base} (${pct}%)` : base;
}

function mapUser(raw: Record<string, unknown>): User {
  const role = asNonEmptyString(raw.role)?.toLowerCase() ?? 'student';
  return {
    id: asFlexibleId(raw.id) ?? '',
    name: asNonEmptyString(raw.name) ?? asNonEmptyString(raw.email) ?? 'AmarStudy Student',
    email: asNonEmptyString(raw.email) ?? '',
    role,
    isAdmin: role === 'admin' || role === 'super_admin' || role === 'superadmin'
  };
}

function mapProvider(row: Record<string, unknown>, idx: number): ProviderCategory {
  const id = asNumber(row.id) ?? idx + 1;
  const name = asNonEmptyString(row.name) ?? asNonEmptyString(row.title) ?? `Provider #${id}`;
  const banglaName =
    asNonEmptyString(row.bangla_name) ??
    asNonEmptyString(row.name_bn) ??
    asNonEmptyString(row.title_bn);
  const slug =
    asNonEmptyString(row.slug) ??
    (name
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-+|-+$/g, '') || `provider-${id}`);
  const rawCourses = Array.isArray(row.courses) ? row.courses : [];
  const courses = rawCourses.map((c) => mapCourse(asRecord(c) ?? {}, id, slug));
  return {
    id,
    slug,
    name,
    banglaName,
    description: asNonEmptyString(row.description) ?? '',
    logoUrl: asNonEmptyString(row.logo_url),
    courseCount: asNumber(row.course_count) ?? (rawCourses.length > 0 ? rawCourses.length : null),
    sortOrder: asNumber(row.sort_order) ?? asNumber(row.order_index) ?? idx,
    courses
  };
}

function mapCoursesList(rawList: unknown): Course[] {
  if (!Array.isArray(rawList)) return [];
  return rawList.map((item) => mapCourse(asRecord(item) ?? {}));
}

function mapCourse(
  row: Record<string, unknown>,
  fallbackProviderId: number | null = null,
  fallbackProviderSlug: string | null = null
): Course {
  return {
    id: asNumber(row.id) ?? 0,
    title: asNonEmptyString(row.title) ?? 'Untitled Course',
    description: asNonEmptyString(row.description) ?? '',
    thumbnailUrl: asNonEmptyString(row.thumbnail_url),
    pricePaisa: asNumber(row.price_paisa),
    providerId: asNumber(row.provider_id) ?? fallbackProviderId,
    providerSlug: asNonEmptyString(row.provider_slug) ?? fallbackProviderSlug,
    unassignedLessonsCount: asNumber(row.unassigned_lessons_count)
  };
}

function toOrderedStringArray(v: unknown): string[] {
  if (!Array.isArray(v)) return [];
  return v
    .filter((x): x is string => typeof x === 'string')
    .map((x) => x.trim())
    .filter(Boolean);
}

function mapOutlineNode(row: Record<string, unknown>, fallbackSubjectId: number, idx: number): SubjectTreeNode {
  const kindRaw = asNonEmptyString(row.kind)?.toLowerCase();
  const isFolder = kindRaw === 'folder' || (kindRaw !== 'chapter' && Array.isArray(row.children));
  const published = row.published !== false && row.is_published !== false;
  if (isFolder) {
    const rawChildren = Array.isArray(row.children) ? row.children : [];
    const children = rawChildren.map((c, cIdx) => mapOutlineNode(asRecord(c) ?? {}, fallbackSubjectId, cIdx));
    return {
      kind: 'folder',
      title: asNonEmptyString(row.title) ?? asNonEmptyString(row.name) ?? `Folder ${idx + 1}`,
      path: toOrderedStringArray(row.path),
      published,
      children
    };
  }
  return {
    kind: 'chapter',
    id: asPositiveInt(row.id) ?? asPositiveInt(row.chapter_id) ?? idx + 1,
    title: asNonEmptyString(row.title) ?? asNonEmptyString(row.name) ?? `Chapter ${idx + 1}`,
    description: asNonEmptyString(row.description) ?? '',
    lessonCount: asNumber(row.lesson_count),
    published
  };
}

function mapSubject(row: Record<string, unknown>, fallbackCourseId: number, idx: number): Subject {
  const id = asNumber(row.id) ?? idx + 1;
  const rawChapters = Array.isArray(row.chapters) ? row.chapters : [];
  const chapters = rawChapters.map((c, cIdx) => mapChapter(asRecord(c) ?? {}, id, cIdx));
  const hasOutline = Array.isArray(row.outline);
  const outline = hasOutline
    ? (row.outline as unknown[]).map((n, nIdx) => mapOutlineNode(asRecord(n) ?? {}, id, nIdx))
    : undefined;
  const explicitLessonCount = asNumber(row.lesson_count);
  const derivedLessonCount =
    explicitLessonCount !== null
      ? explicitLessonCount
      : outline && outline.length > 0
        ? countTreeLessons(outline, false)
        : chapters.length > 0
          ? chapters.reduce((sum, ch) => sum + (ch.published !== false ? Math.max(0, ch.lessonCount ?? 0) : 0), 0)
          : null;
  return {
    id,
    courseId: asNumber(row.course_id) ?? fallbackCourseId,
    title: asNonEmptyString(row.title) ?? asNonEmptyString(row.name) ?? `Subject ${idx + 1}`,
    description: asNonEmptyString(row.description) ?? '',
    orderIndex: asNumber(row.order_index) ?? asNumber(row.sort_order) ?? asNumber(row.position) ?? idx,
    chapterCount: asNumber(row.chapter_count) ?? (rawChapters.length > 0 ? rawChapters.length : null),
    lessonCount: derivedLessonCount,
    hasOutline,
    outline,
    chapters
  };
}

function mapChapter(row: Record<string, unknown>, fallbackSubjectId: number, idx: number): Chapter {
  const sectionPath = Array.isArray(row.section_path) ? toOrderedStringArray(row.section_path) : undefined;
  return {
    id: asNumber(row.id) ?? idx + 1,
    subjectId: asNumber(row.subject_id) ?? fallbackSubjectId,
    title: asNonEmptyString(row.title) ?? asNonEmptyString(row.name) ?? `Chapter ${idx + 1}`,
    description: asNonEmptyString(row.description) ?? '',
    orderIndex: asNumber(row.order_index) ?? asNumber(row.sort_order) ?? asNumber(row.position) ?? idx,
    lessonCount: asNumber(row.lesson_count),
    published: row.published !== false && row.is_published !== false,
    sectionPath,
    sectionTitle: asNonEmptyString(row.section_title)
  };
}

function mapNextLessonRef(rawNext: Record<string, unknown> | null | undefined): NextLessonRef | null {
  if (!rawNext) return null;
  const id = asPositiveInt(rawNext.id) ?? asPositiveInt(rawNext.lesson_id);
  if (!id) return null;
  return {
    id,
    title: asNonEmptyString(rawNext.title) ?? asNonEmptyString(rawNext.name) ?? `Lesson #${id}`,
    chapterId: asPositiveInt(rawNext.chapter_id),
    courseId: asPositiveInt(rawNext.course_id)
  };
}

function mapLesson(
  row: Record<string, unknown>,
  fallbackCourseId: number,
  fallbackChapterId: number,
  index: number,
  extraDocs?: unknown[],
  rawNextLesson?: Record<string, unknown> | null
): VideoLesson {
  const rawDocs = Array.isArray(row.documents) ? row.documents : extraDocs ?? [];
  const documents: StudyDocument[] = rawDocs.map((d, docIdx) => {
    const doc = asRecord(d) ?? {};
    return {
      id: asFlexibleId(doc.id) ?? `doc-${docIdx + 1}`,
      title: asNonEmptyString(doc.title) ?? asNonEmptyString(doc.name) ?? asNonEmptyString(doc.file_name) ?? `Document ${docIdx + 1}`,
      type: asNonEmptyString(doc.type) ?? 'PDF',
      mimeType: asNonEmptyString(doc.mime_type),
      pages: asNumber(doc.pages),
      fileSize: asNonEmptyString(doc.file_size),
      summary: asNonEmptyString(doc.summary)
    };
  });

  if (documents.length === 0) {
    const singleTitle =
      asNonEmptyString(row.document_title) ??
      asNonEmptyString(row.lecture_sheet_title) ??
      asNonEmptyString(row.pdf_title) ??
      asNonEmptyString(row.file_name);
    if (singleTitle) {
      documents.push({
        id: 'doc-primary',
        title: singleTitle,
        type: 'PDF',
        mimeType: 'application/pdf',
        pages: null,
        fileSize: asNonEmptyString(row.file_size),
        summary: asNonEmptyString(row.description)
      });
    }
  }

  const lessonType = (asNonEmptyString(row.lesson_type) ?? 'video').toLowerCase();
  const hasVideo = typeof row.has_video === 'boolean' ? row.has_video : lessonType !== 'document' && lessonType !== 'pdf';
  const resolvedChapterId = asNumber(row.chapter_id) ?? fallbackChapterId;
  const resolvedNext = mapNextLessonRef(rawNextLesson ?? asRecord(row.next_lesson));
  return {
    id: asNumber(row.id) ?? index + 1,
    chapterId: resolvedChapterId,
    courseId: asNumber(row.course_id) ?? fallbackCourseId,
    title: asNonEmptyString(row.title) ?? asNonEmptyString(row.name) ?? `Lesson ${index + 1}`,
    description: asNonEmptyString(row.description) ?? '',
    durationSeconds: asNumber(row.duration_seconds) ?? asNumber(row.duration) ?? 0,
    orderIndex: asNumber(row.order_index) ?? asNumber(row.sort_order) ?? asNumber(row.position) ?? index,
    lessonType,
    hasVideo,
    isPlayableVideo: hasVideo,
    documents,
    subjectId: asNumber(row.subject_id),
    subjectTitle: asNonEmptyString(row.subject_title),
    chapterTitle: asNonEmptyString(row.chapter_title),
    isUnassignedToChapter: resolvedChapterId <= 0,
    nextLesson: resolvedNext
  };
}

function parseTutorJson(raw: string): StructuredTutorAnswer {
  const cleaned = raw.trim().replace(/^```json\s*/i, '').replace(/```$/i, '').trim();
  const root = JSON.parse(cleaned) as Record<string, unknown>;
  const graphObj = asRecord(root.graph);
  const pointsRaw = Array.isArray(graphObj?.points) ? graphObj.points : [];
  const points = pointsRaw
    .map((pt, i) => {
      const p = asRecord(pt);
      if (!p) return null;
      const y = asNumber(p.y);
      if (y === null) return null;
      const x = asNumber(p.x) ?? i;
      return {
        label: asNonEmptyString(p.label) ?? String(x),
        x,
        y
      };
    })
    .filter((x): x is NonNullable<typeof x> => x !== null);

  return {
    summary: asNonEmptyString(root.summary) ?? cleaned,
    formulas: toCleanStringArray(root.formulas),
    steps: (Array.isArray(root.steps) ? root.steps : [])
      .map((s, idx) => {
        const st = asRecord(s);
        if (!st) return null;
        return {
          title: asNonEmptyString(st.title) ?? `Step ${idx + 1}`,
          detail: asNonEmptyString(st.detail) ?? '',
          takeaway: asNonEmptyString(st.takeaway) ?? ''
        };
      })
      .filter((x): x is NonNullable<typeof x> => x !== null),
    graph:
      graphObj && points.length >= 2
        ? {
            title: asNonEmptyString(graphObj.title) ?? 'Interactive Graph',
            chartType: asNonEmptyString(graphObj.chartType)?.toUpperCase() === 'BAR' ? 'BAR' : 'LINE',
            xLabel: asNonEmptyString(graphObj.xLabel) ?? 'X',
            yLabel: asNonEmptyString(graphObj.yLabel) ?? 'Y',
            caption: asNonEmptyString(graphObj.caption) ?? '',
            points:
              asNonEmptyString(graphObj.chartType)?.toUpperCase() === 'BAR'
                ? points
                : [...points].sort((a, b) => a.x - b.x)
          }
        : null,
    quiz: (Array.isArray(root.quiz) ? root.quiz : [])
      .map((q) => {
        const qr = asRecord(q);
        if (!qr) return null;
        const question = asNonEmptyString(qr.question);
        const options = toCleanStringArray(qr.options);
        if (!question || options.length < 2) return null;
        const idx = Math.max(0, Math.min(options.length - 1, asNumber(qr.correctIndex) ?? 0));
        return {
          question,
          options,
          correctIndex: idx,
          explanation: asNonEmptyString(qr.explanation) ?? ''
        };
      })
      .filter((x): x is NonNullable<typeof x> => x !== null),
    followUps: toCleanStringArray(root.followUps).slice(0, 4)
  };
}

function asRecord(v: unknown): Record<string, unknown> | null {
  return typeof v === 'object' && v !== null && !Array.isArray(v) ? (v as Record<string, unknown>) : null;
}

function asNonEmptyString(v: unknown): string | null {
  return typeof v === 'string' && v.trim().length > 0 ? v.trim() : null;
}

function asNumber(v: unknown): number | null {
  if (typeof v === 'number' && Number.isFinite(v)) return v;
  if (typeof v === 'string' && v.trim() && Number.isFinite(Number(v.trim()))) return Number(v.trim());
  return null;
}

function asPositiveInt(v: unknown): number | null {
  const n = asNumber(v);
  if (n === null) return null;
  const i = Math.trunc(n);
  return i > 0 ? i : null;
}

function asFlexibleId(v: unknown): string | null {
  if (typeof v === 'string' && v.trim()) return v.trim();
  if (typeof v === 'number' && Number.isFinite(v)) return String(Math.trunc(v));
  return null;
}

function toCleanStringArray(v: unknown): string[] {
  if (!Array.isArray(v)) return [];
  return Array.from(
    new Set(
      v
        .filter((x): x is string => typeof x === 'string')
        .map((x) => x.trim())
        .filter(Boolean)
    )
  );
}

function clampPercent(n: number): number {
  return Math.max(0, Math.min(100, Math.round(n)));
}

function parseTimestampMs(epochMs: number | null, iso: string | null): number | null {
  if (epochMs !== null && epochMs > 0) return epochMs;
  if (!iso) return null;
  if (/^\d+$/.test(iso)) {
    const num = Number(iso);
    return num < 10_000_000_000 ? num * 1000 : num;
  }
  const parsed = Date.parse(iso);
  return Number.isFinite(parsed) ? parsed : null;
}

export function isTrustedGitHubUrl(rawUrl: string): boolean {
  try {
    const u = new URL(rawUrl);
    if (u.protocol !== 'https:') return false;
    const h = u.hostname.toLowerCase();
    return h === 'github.com' || h === 'api.github.com' || h === 'objects.githubusercontent.com' || h.endsWith('.githubusercontent.com');
  } catch {
    return false;
  }
}

export function extractVersionFromRelease(tag: string, name: string): string | null {
  const combined = `${tag} ${name}`;
  const semver = combined.match(/(\d+\.\d+\.\d+)/);
  if (semver) return semver[1];
  const stagingBuild = combined.match(/(?:staging|v)?(\d+)(?:\.(\d+))?/i);
  if (stagingBuild) return `0.0.${stagingBuild[1]}`;
  return null;
}

export function compareSemver(a: string, b: string): number {
  const pa = a.split('.').map((x) => Number.parseInt(x, 10) || 0);
  const pb = b.split('.').map((x) => Number.parseInt(x, 10) || 0);
  const len = Math.max(pa.length, pb.length);
  for (let i = 0; i < len; i++) {
    const va = pa[i] ?? 0;
    const vb = pb[i] ?? 0;
    if (va !== vb) return va - vb;
  }
  return 0;
}

export function sha256Buffer(buf: Buffer): string {
  return crypto.createHash('sha256').update(buf).digest('hex');
}
