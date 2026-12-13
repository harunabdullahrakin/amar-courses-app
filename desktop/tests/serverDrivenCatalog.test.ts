import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { LocalPrefsStore } from '../electron/localPrefsStore';
import { WorkerApiClient, WorkerApiError } from '../electron/workerApiClient';

describe('Server-driven catalog, course structure, pagination, expiry, and offline startup', () => {
  const cleanups: Array<() => Promise<void>> = [];

  afterEach(async () => {
    for (const fn of cleanups.splice(0)) await fn();
  });

  function createTestClient(workerPort: number) {
    const api = new WorkerApiClient({
      workerBaseUrl: `http://127.0.0.1:${workerPort}`,
      mediaBaseUrl: 'https://scholar.zone.id',
      mediaHost: 'scholar.zone.id',
      isStaging: true,
      githubRepo: 'harunabdullahrakin/amar-courses-app',
      googleDesktopClientId: '',
      googleDesktopClientSecret: '',
      aiTutorEndpoint: '',
      geminiApiKey: ''
    });
    api.setSessionToken('desktop-worker-token');
    return api;
  }

  it('preserves API order for newly added providers, unassigned courses, reordered/moved content, empty chapters, and All lessons pagination', async () => {
    const capturedRequests: Array<{ url: string; auth: string | undefined }> = [];
    let workerPort = 0;
    const server = http.createServer((req, res) => {
      capturedRequests.push({ url: req.url || '', auth: req.headers.authorization });
      res.setHeader('Content-Type', 'application/json');

      if (req.url === '/api/catalog/structure') {
        res.end(
          JSON.stringify({
            success: true,
            providers: [
              {
                id: 88,
                slug: 'new-provider',
                name: 'Freshly Added Academy',
                sort_order: 99,
                courses: [
                  { id: 302, title: 'Second ID First', price_paisa: 0 },
                  { id: 301, title: 'First ID Second', price_paisa: 49900 }
                ]
              },
              {
                id: 1,
                slug: 'acs',
                name: 'ACS Updated',
                sort_order: 1,
                courses: [{ id: 100, title: 'Physics Cycle', price_paisa: 120000 }]
              }
            ],
            unassigned_courses: [{ id: 901, title: 'Direct Course Without Provider', price_paisa: 0 }]
          })
        );
        return;
      }

      if (req.url === '/api/courses/100/structure') {
        res.end(
          JSON.stringify({
            success: true,
            course: { id: 100, title: 'Physics Cycle Renamed', price_paisa: 120000 },
            subjects: [
              {
                id: 22,
                title: 'Moved Subject Second ID First',
                order_index: 10,
                chapters: [
                  { id: 501, title: 'Empty Chapter', order_index: 3, lesson_count: 0 },
                  { id: 500, title: 'Mechanics Moved', order_index: 1, lesson_count: 1 }
                ]
              }
            ],
            has_unassigned_lessons: true,
            unassigned_lessons_count: 1,
            all_lessons_count: 2
          })
        );
        return;
      }

      if (req.url === '/api/chapters/501/lessons') {
        res.end(JSON.stringify({ success: true, lessons: [] }));
        return;
      }

      if (req.url === '/api/courses/100/lessons?offset=0') {
        res.end(
          JSON.stringify({
            success: true,
            lessons: [
              {
                id: 9001,
                chapter_id: 500,
                subject_id: 22,
                subject_title: 'Moved Subject Second ID First',
                chapter_title: 'Mechanics Moved',
                title: 'Lesson 1',
                lesson_type: 'video',
                has_video: true
              }
            ],
            offset: 0,
            total: 2,
            has_more: true,
            next_offset: 1
          })
        );
        return;
      }

      if (req.url === '/api/courses/100/lessons?offset=0&unassigned=1') {
        res.end(
          JSON.stringify({
            success: true,
            lessons: [
              {
                id: 9002,
                chapter_id: null,
                title: 'Unassigned Direct Lesson',
                lesson_type: 'video',
                has_video: true
              }
            ],
            offset: 0,
            total: 1,
            has_more: false
          })
        );
        return;
      }

      if (req.url === '/api/courses/403/structure') {
        res.statusCode = 403;
        res.end(JSON.stringify({ success: false, error: 'Enrollment expired' }));
        return;
      }

      res.statusCode = 404;
      res.end('{}');
    });

    await new Promise<void>((resolve) =>
      server.listen(0, '127.0.0.1', () => {
        workerPort = (server.address() as { port: number }).port;
        resolve();
      })
    );
    cleanups.push(() => new Promise<void>((resolve) => server.close(() => resolve())));

    const api = createTestClient(workerPort);

    // 1. /api/catalog/structure (public, exact order preserved)
    const catalog = await api.getCatalogStructure();
    expect(catalog.providers.map((p) => p.name)).toEqual(['Freshly Added Academy', 'ACS Updated']);
    expect(catalog.providers[0].courses?.map((c) => c.id)).toEqual([302, 301]);
    expect(catalog.unassignedCourses.map((c) => c.id)).toEqual([901]);
    expect(catalog.isFromOfflineCache).toBe(false);
    // Public catalog endpoint does not require/attach bearer token
    expect(capturedRequests[0]).toEqual({ url: '/api/catalog/structure', auth: undefined });

    // 2. /api/courses/100/structure (authenticated, preserves exact chapter order & empty chapter)
    const structure = await api.getCourseStructure(100);
    expect(structure.course?.title).toBe('Physics Cycle Renamed');
    expect(structure.subjects.map((s) => s.id)).toEqual([22]);
    expect(structure.subjects[0].chapters?.map((c) => c.id)).toEqual([501, 500]);
    expect(structure.subjects[0].chapters?.[0].lessonCount).toBe(0);
    expect(structure.hasUnassignedLessons).toBe(true);
    expect(structure.unassignedLessonsCount).toBe(1);
    expect(capturedRequests.find((r) => r.url === '/api/courses/100/structure')?.auth).toBe('Bearer desktop-worker-token');

    // Empty chapter returns []
    const emptyChap = await api.getChapterLessons(501, 100);
    expect(emptyChap).toEqual([]);

    // 3. All lessons pagination & unassigned=1
    const page0 = await api.getCourseLessons(100, 0, false);
    expect(page0.lessons.map((l) => l.id)).toEqual([9001]);
    expect(page0.lessons[0].subjectTitle).toBe('Moved Subject Second ID First');
    expect(page0.hasMore).toBe(true);
    expect(page0.nextOffset).toBe(1);

    const directOnly = await api.getCourseLessons(100, 0, true);
    expect(directOnly.lessons.map((l) => l.id)).toEqual([9002]);
    expect(directOnly.lessons[0].isUnassignedToChapter).toBe(true);
    expect(directOnly.hasMore).toBe(false);

    // 4. Expired access (HTTP 403) raises WorkerApiError with statusCode === 403
    await expect(api.getCourseStructure(403)).rejects.toMatchObject({
      statusCode: 403,
      message: 'Enrollment expired'
    } satisfies Partial<WorkerApiError>);

    // 5. Offline startup cache via LocalPrefsStore
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'amar-desktop-catalog-'));
    cleanups.push(async () => fs.rmSync(tmpDir, { recursive: true, force: true }));
    const prefs = new LocalPrefsStore(tmpDir);
    expect(prefs.getCachedCatalogStructure()).toBeNull();
    prefs.saveCachedCatalogStructure(catalog);

    const reopened = new LocalPrefsStore(tmpDir);
    const offlineSnapshot = reopened.getCachedCatalogStructure();
    expect(offlineSnapshot).not.toBeNull();
    expect(offlineSnapshot?.isFromOfflineCache).toBe(true);
    expect(offlineSnapshot?.providers.map((p) => p.name)).toEqual(['Freshly Added Academy', 'ACS Updated']);
    expect(offlineSnapshot?.unassignedCourses.map((c) => c.id)).toEqual([901]);
  });
});
