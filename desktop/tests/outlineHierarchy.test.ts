import http from 'node:http';
import { afterEach, describe, expect, it } from 'vitest';
import {
  buildLegacyChapterTree,
  countTreeLessons,
  filterPublishedTree,
  resolveSubjectLessonCount,
  resolveSubjectTree
} from '../electron/outlineTree';
import { WorkerApiClient } from '../electron/workerApiClient';

describe('Recursive outline hierarchy, unified providers discovery, and next_lesson parity', () => {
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

  it('discovers providers via /api/providers + /api/providers/{slug}/courses, resolves Udvash 90002 & 120016 + ACS 120010 outlines, and parses next_lesson', async () => {
    const seenPaths: string[] = [];
    let workerPort = 0;

    const server = http.createServer((req, res) => {
      seenPaths.push(`${req.method} ${req.url}`);
      res.setHeader('Content-Type', 'application/json');

      if (req.url === '/api/providers') {
        res.end(
          JSON.stringify({
            success: true,
            providers: [
              { id: 2, slug: 'udvash', name: 'Udvash', bangla_name: 'উদ্ভাস', sort_order: 20 },
              { id: 1, slug: 'acs', name: 'ACS', bangla_name: 'এসিএস', sort_order: 1 },
              { id: 9, slug: 'archive', name: 'Archive', bangla_name: 'আর্কাইভ', sort_order: 99 }
            ]
          })
        );
        return;
      }

      if (req.url === '/api/providers/udvash/courses') {
        res.end(
          JSON.stringify({
            success: true,
            courses: [
              { id: 120016, title: 'Udvash 2nd Year', price_paisa: 0 },
              { id: 90002, title: 'Udvash 1st Year', price_paisa: 0 }
            ]
          })
        );
        return;
      }

      if (req.url === '/api/providers/acs/courses') {
        res.end(
          JSON.stringify({
            success: true,
            courses: [{ id: 120010, title: 'ACS HSC Batch', price_paisa: 0 }]
          })
        );
        return;
      }

      if (req.url === '/api/providers/archive/courses') {
        res.end(
          JSON.stringify({
            success: true,
            courses: [{ id: 70001, title: 'Archive Batch', price_paisa: 0 }]
          })
        );
        return;
      }

      if (req.url === '/api/courses/90002/structure') {
        res.end(
          JSON.stringify({
            success: true,
            course: { id: 90002, title: 'Udvash 1st Year' },
            subjects: [
              {
                id: 501,
                title: 'Physics',
                lesson_count: 20,
                outline: [
                  {
                    kind: 'folder',
                    title: 'অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ',
                    path: ['অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ'],
                    published: true,
                    children: [
                      { kind: 'chapter', id: 1001, title: 'Archive', published: true, lesson_count: 8 },
                      { kind: 'chapter', id: 1002, title: 'Regular Live', published: true, lesson_count: 6 },
                      { kind: 'chapter', id: 1003, title: 'One Shot', published: true, lesson_count: 4 },
                      { kind: 'chapter', id: 1004, title: 'Solve', published: true, lesson_count: 2 },
                      { kind: 'chapter', id: 1005, title: 'Unpublished Hidden Group', published: false, lesson_count: 9 }
                    ]
                  }
                ]
              }
            ]
          })
        );
        return;
      }

      if (req.url === '/api/courses/120016/structure') {
        res.end(
          JSON.stringify({
            success: true,
            course: { id: 120016, title: 'Udvash 2nd Year' },
            subjects: [
              {
                id: 601,
                title: 'Physics',
                outline: [
                  {
                    kind: 'folder',
                    title: 'অধ্যায়-১ : তাপগতিবিদ্যা',
                    path: ['অধ্যায়-১ : তাপগতিবিদ্যা'],
                    published: true,
                    children: [
                      { kind: 'chapter', id: 2001, title: 'Archive', published: true, lesson_count: 10 },
                      { kind: 'chapter', id: 2002, title: 'Regular Live', published: true, lesson_count: 5 }
                    ]
                  }
                ]
              }
            ]
          })
        );
        return;
      }

      if (req.url === '/api/subjects/501/chapters') {
        res.end(
          JSON.stringify({
            success: true,
            outline: [
              {
                kind: 'folder',
                title: 'অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ',
                path: ['অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ'],
                children: [{ kind: 'chapter', id: 1001, title: 'Archive', published: true, lesson_count: 8 }]
              }
            ]
          })
        );
        return;
      }

      if (req.url === '/api/lessons/801') {
        res.end(
          JSON.stringify({
            success: true,
            lesson: { id: 801, chapter_id: 1001, course_id: 90002, title: 'Lecture 1' },
            next_lesson: { id: 802, title: 'Lecture 2', chapter_id: 1001, course_id: 90002 }
          })
        );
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

    // Unified provider catalog discovery preserves server order + Bangla names
    const catalog = await api.discoverCatalog();
    expect(catalog.providers.map((p) => p.slug)).toEqual(['udvash', 'acs', 'archive']);
    expect(catalog.providers.map((p) => p.banglaName)).toEqual(['উদ্ভাস', 'এসিএস', 'আর্কাইভ']);
    expect(catalog.providers[0].courses?.map((c) => c.id)).toEqual([120016, 90002]);
    expect(seenPaths).toContain('GET /api/providers');
    expect(seenPaths).toContain('GET /api/providers/udvash/courses');

    // Udvash 1st Year (90002) Physics outline preserves Bangla chapter + class groups & filters unpublished
    const s1 = await api.getCourseStructure(90002);
    const tree1 = resolveSubjectTree(s1.subjects[0]);
    expect(tree1).toHaveLength(1);
    expect(tree1[0].kind).toBe('folder');
    if (tree1[0].kind === 'folder') {
      expect(tree1[0].title).toBe('অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ');
      expect(tree1[0].children.map((n) => n.title)).toEqual([
        'Archive',
        'Regular Live',
        'One Shot',
        'Solve'
      ]);
    }
    expect(resolveSubjectLessonCount(s1.subjects[0])).toBe(20);

    // Udvash 2nd Year (120016) Physics outline
    const s2 = await api.getCourseStructure(120016);
    const tree2 = resolveSubjectTree(s2.subjects[0]);
    expect(tree2).toHaveLength(1);
    expect(tree2[0].title).toBe('অধ্যায়-১ : তাপগতিবিদ্যা');
    expect(countTreeLessons(tree2)).toBe(15);

    // Separate /api/subjects/{id}/chapters outline hydration
    const sep = await api.getSubjectOutline(501);
    expect(sep.hasOutline).toBe(true);
    expect(sep.outline[0].title).toBe('অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ');

    // Lesson detail next_lesson
    const lesson = await api.getLessonDetail(801, 90002);
    expect(lesson.nextLesson).toEqual({
      id: 802,
      title: 'Lecture 2',
      chapterId: 1001,
      courseId: 90002
    });
  });

  it('uses explicit empty outline [] as source of truth and uses legacy chapters only when outline is absent', () => {
    const emptyOutlineTree = resolveSubjectTree({
      id: 1,
      courseId: 90002,
      title: 'Physics',
      description: '',
      orderIndex: 1,
      hasOutline: true,
      outline: [],
      chapters: [
        {
          id: 99,
          subjectId: 1,
          title: 'Legacy Should Be Ignored',
          description: '',
          orderIndex: 1,
          lessonCount: 4,
          published: true
        }
      ]
    });
    expect(emptyOutlineTree).toEqual([]);

    const legacyTree = resolveSubjectTree({
      id: 2,
      courseId: 120010,
      title: 'ACS Chemistry',
      description: '',
      orderIndex: 1,
      hasOutline: false,
      chapters: [
        {
          id: 201,
          subjectId: 2,
          title: 'Archive',
          description: '',
          orderIndex: 2,
          lessonCount: 3,
          sectionPath: ['অধ্যায়-১'],
          published: true
        },
        {
          id: 202,
          subjectId: 2,
          title: 'One Shot',
          description: '',
          orderIndex: 1,
          lessonCount: 2,
          sectionTitle: 'অধ্যায়-১',
          published: true
        },
        {
          id: 203,
          subjectId: 2,
          title: 'Draft',
          description: '',
          orderIndex: 3,
          lessonCount: 1,
          sectionTitle: 'অধ্যায়-১',
          published: false
        }
      ]
    });

    expect(legacyTree).toHaveLength(1);
    expect(legacyTree[0].kind).toBe('folder');
    if (legacyTree[0].kind === 'folder') {
      expect(legacyTree[0].title).toBe('অধ্যায়-১');
      expect(legacyTree[0].children.map((c) => c.title)).toEqual(['Archive', 'One Shot']);
    }

    // Verify filterPublishedTree strips empty folder shells caused by unpublished children
    const pruned = filterPublishedTree([
      {
        kind: 'folder',
        title: 'All Unpublished Folder',
        path: ['All Unpublished Folder'],
        published: true,
        children: [
          { kind: 'chapter', id: 300, title: 'Hidden', published: false, lessonCount: 1 }
        ]
      }
    ]);
    expect(pruned).toEqual([]);
    expect(buildLegacyChapterTree([])).toEqual([]);
  });
});
