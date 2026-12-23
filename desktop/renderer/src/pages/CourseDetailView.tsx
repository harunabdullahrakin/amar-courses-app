import {
  AlertTriangle,
  ArrowLeft,
  BookOpen,
  Bookmark,
  BookmarkCheck,
  CheckCircle2,
  ChevronRight,
  Download,
  FileText,
  Folder,
  Heart,
  Layers,
  Play,
  RefreshCw,
  ShieldCheck,
  X
} from 'lucide-react';
import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  countTreeGroups,
  countTreeLessons,
  resolveCourseDirectTree,
  resolveSubjectLessonCount,
  resolveSubjectTree
} from '../../../electron/outlineTree';
import type {
  Course,
  CourseStructure,
  EnrolledCourse,
  OfflineDownloadItem,
  OfflineEligibility,
  StudyDocument,
  Subject,
  SubjectTreeNode,
  VideoLesson
} from '../../../electron/types';
import { getBridge } from '../bridge';
import { LectureResources } from './LectureResources';
import type { DesktopStrings } from '../i18n/strings';
import { formatCoursePrice, formatDurationMs, isEnrollmentExpired } from './utils';

type FolderNode = Extract<SubjectTreeNode, { kind: 'folder' }>;
type ChapterGroupNode = Extract<SubjectTreeNode, { kind: 'chapter' }>;

interface CourseDetailViewProps {
  courseId: number;
  fallbackCourse: Course | null;
  enrolledCourse: EnrolledCourse | null;
  strings: DesktopStrings;
  isFavorite: boolean;
  bookmarkedLessonIds: Set<number>;
  downloadsByLessonId: Map<number, OfflineDownloadItem>;
  offlineSupported: boolean;
  offlineDisabledReason: string | null;
  onToggleFavorite: (courseId: number) => void;
  onToggleBookmark: (lessonId: number) => void;
  onBack: () => void;
  onPlayLesson: (lesson: VideoLesson, courseTitle: string) => void;
  onEnqueueDownload: (lesson: VideoLesson, courseTitle: string) => void;
}

export const CourseDetailView: React.FC<CourseDetailViewProps> = ({
  courseId,
  fallbackCourse,
  enrolledCourse,
  strings,
  isFavorite,
  bookmarkedLessonIds,
  downloadsByLessonId,
  offlineSupported,
  offlineDisabledReason,
  onToggleFavorite,
  onToggleBookmark,
  onBack,
  onPlayLesson,
  onEnqueueDownload
}) => {
  const [course, setCourse] = useState<Course | null>(fallbackCourse);
  const [structure, setStructure] = useState<CourseStructure | null>(null);
  const [selectedSubject, setSelectedSubject] = useState<Subject | null>(null);
  const [folderStack, setFolderStack] = useState<FolderNode[]>([]);
  const [selectedGroup, setSelectedGroup] = useState<ChapterGroupNode | null>(null);
  const [loadingOutline, setLoadingOutline] = useState(false);
  const [loadingLessons, setLoadingLessons] = useState(false);

  const [lessons, setLessons] = useState<VideoLesson[]>([]);
  const [allLessons, setAllLessons] = useState<VideoLesson[]>([]);
  const [allLessonsHasMore, setAllLessonsHasMore] = useState(false);
  const [allLessonsNextOffset, setAllLessonsNextOffset] = useState<number | null>(null);
  const [allLessonsTotal, setAllLessonsTotal] = useState<number | null>(null);
  const [unassignedOnly, setUnassignedOnly] = useState(false);
  const [loadingAllLessons, setLoadingAllLessons] = useState(false);
  const [selectedLesson, setSelectedLesson] = useState<VideoLesson | null>(null);
  const [eligibilityByLesson, setEligibilityByLesson] = useState<Map<number, OfflineEligibility>>(new Map());
  const [activeDoc, setActiveDoc] = useState<StudyDocument | null>(null);
  const [activeTab, setActiveTab] = useState<'subjects' | 'all_lessons' | 'documents' | 'overview'>('subjects');
  const [loading, setLoading] = useState(true);
  const [accessExpired, setAccessExpired] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const enrolledExpired = isEnrollmentExpired(enrolledCourse?.expiresAt, enrolledCourse?.isExpired);

  const loadCourseStructure = useCallback(async () => {
    setLoading(true);
    setError(null);
    setAccessExpired(false);
    try {
      const nextStructure = await getBridge().getCourseStructure(courseId);
      const resolvedCourse =
        nextStructure.course ?? fallbackCourse ?? (await getBridge().getCourseDetails(courseId).catch(() => null));
      setCourse(resolvedCourse);
      setStructure(nextStructure);

      if (enrolledExpired) {
        setAccessExpired(true);
        setLoading(false);
        return;
      }

      // Preserve current drill-down selection if reloading in place and items still exist
      setSelectedSubject((prevSubj) => {
        if (!prevSubj) return null;
        return nextStructure.subjects.find((s) => s.id === prevSubj.id) ?? null;
      });
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Unable to load course structure.';
      const statusCode = (err as { statusCode?: number } | null)?.statusCode;
      if (statusCode === 403 || msg.toLowerCase().includes('403') || msg.toLowerCase().includes('expired')) {
        setAccessExpired(true);
      } else {
        setError(msg);
      }
    } finally {
      setLoading(false);
    }
  }, [courseId, enrolledExpired, fallbackCourse]);

  const loadAllLessonsPage = useCallback(
    async (offset: number, unassignedFilter: boolean, append: boolean) => {
      setLoadingAllLessons(true);
      try {
        const page = await getBridge().getCourseLessons({
          courseId,
          offset,
          unassigned: unassignedFilter
        });
        setAllLessons((prev) => (append ? [...prev, ...page.lessons] : page.lessons));
        setAllLessonsHasMore(page.hasMore);
        setAllLessonsNextOffset(page.nextOffset);
        setAllLessonsTotal(page.total);
      } catch (err) {
        const msg = err instanceof Error ? err.message : 'Unable to load lessons.';
        if (msg.toLowerCase().includes('403') || msg.toLowerCase().includes('expired')) {
          setAccessExpired(true);
        } else {
          setError(msg);
        }
      } finally {
        setLoadingAllLessons(false);
      }
    },
    [courseId]
  );

  useEffect(() => {
    setSelectedSubject(null);
    setFolderStack([]);
    setSelectedGroup(null);
    setLessons([]);
    setAllLessons([]);
    setSelectedLesson(null);
    setUnassignedOnly(false);
    void loadCourseStructure();
  }, [loadCourseStructure]);

  useEffect(() => {
    if (activeTab === 'all_lessons' && !accessExpired) {
      void loadAllLessonsPage(0, unassignedOnly, false);
    }
  }, [activeTab, unassignedOnly, accessExpired, loadAllLessonsPage]);

  const subjects = structure?.subjects ?? [];
  const hasUnassignedLessons = structure?.hasUnassignedLessons ?? false;
  const unassignedLessonsCount = structure?.unassignedLessonsCount ?? null;

  const rootTreeNodes = useMemo<SubjectTreeNode[]>(() => {
    if (selectedSubject) {
      return resolveSubjectTree(selectedSubject, false);
    }
    if (subjects.length === 0 && structure) {
      return resolveCourseDirectTree(structure, false);
    }
    return [];
  }, [selectedSubject, subjects.length, structure]);

  const currentNodes = useMemo<SubjectTreeNode[]>(() => {
    if (folderStack.length === 0) return rootTreeNodes;
    return folderStack[folderStack.length - 1].children;
  }, [folderStack, rootTreeNodes]);

  const handleSelectSubject = async (subj: Subject) => {
    setSelectedSubject(subj);
    setFolderStack([]);
    setSelectedGroup(null);
    setLessons([]);
    setSelectedLesson(null);

    if (!subj.hasOutline && (!subj.chapters || subj.chapters.length === 0)) {
      setLoadingOutline(true);
      try {
        const result = await getBridge().getSubjectOutline(subj.id);
        const updatedSubj: Subject = {
          ...subj,
          hasOutline: result.hasOutline,
          outline: result.hasOutline ? result.outline : undefined,
          chapters: result.chapters
        };
        setSelectedSubject(updatedSubj);
        setStructure((prev) =>
          prev
            ? {
                ...prev,
                subjects: prev.subjects.map((s) => (s.id === subj.id ? updatedSubj : s))
              }
            : prev
        );
      } catch {
        // Keep existing subject object
      } finally {
        setLoadingOutline(false);
      }
    }
  };

  const handleOpenFolder = (folder: FolderNode) => {
    setSelectedGroup(null);
    setLessons([]);
    setSelectedLesson(null);
    setFolderStack((prev) => [...prev, folder]);
  };

  const handleSelectGroup = async (group: ChapterGroupNode) => {
    setSelectedGroup(group);
    setSelectedLesson(null);
    setLessons([]);
    setLoadingLessons(true);
    try {
      const loaded = await getBridge().getChapterLessons(group.id, courseId);
      setLessons(loaded);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to load chapter lessons.');
    } finally {
      setLoadingLessons(false);
    }
  };

  const handleStepBackHierarchy = () => {
    if (selectedGroup) {
      setSelectedGroup(null);
      setLessons([]);
      setSelectedLesson(null);
      return;
    }
    if (folderStack.length > 0) {
      setFolderStack((prev) => prev.slice(0, -1));
      return;
    }
    if (selectedSubject) {
      setSelectedSubject(null);
      setFolderStack([]);
    }
  };

  const handleInspectLesson = async (lesson: VideoLesson) => {
    setSelectedLesson(lesson);
    try {
      const detailed = await getBridge().getLessonDetail(lesson.id, courseId, lesson.chapterId);
      setSelectedLesson(detailed);
    } catch {
      // Keep summary fields
    }
    if (lesson.isPlayableVideo && !eligibilityByLesson.has(lesson.id)) {
      const elig = await getBridge().checkLessonOfflineEligibility(lesson.id);
      setEligibilityByLesson((prev) => new Map(prev).set(lesson.id, elig));
    }
  };

  const allDocuments = useMemo(
    () => (activeTab === 'all_lessons' ? allLessons : lessons).flatMap((l) => l.documents),
    [activeTab, allLessons, lessons]
  );

  const renderLessonRow = (lesson: VideoLesson, courseTitle: string) => {
    const dl = downloadsByLessonId.get(lesson.id);
    const isBookmarked = bookmarkedLessonIds.has(lesson.id);
    const elig = eligibilityByLesson.get(lesson.id);
    const hierarchyMeta = [lesson.subjectTitle, lesson.chapterTitle].filter(Boolean).join(' • ');

    return (
      <div
        key={lesson.id}
        className="card-subtle"
        style={{
          display: 'flex',
          flexDirection: 'column',
          gap: 10,
          borderColor: selectedLesson?.id === lesson.id ? 'var(--primary)' : undefined
        }}
      >
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
          <div style={{ flex: '1 1 260px', cursor: 'pointer' }} onClick={() => void handleInspectLesson(lesson)}>
            <div style={{ fontWeight: 700, fontSize: 15 }}>{lesson.title}</div>
            <div style={{ fontSize: 12.5, color: 'var(--text-muted)', marginTop: 2 }}>
              {hierarchyMeta ? `${hierarchyMeta} • ` : ''}
              {lesson.durationSeconds > 0 ? formatDurationMs(lesson.durationSeconds * 1000) : 'Video Lesson'}
              {lesson.documents.length > 0 ? ` • ${lesson.documents.length} Document(s)` : ''}
            </div>
          </div>

          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <button
              type="button"
              className="btn btn-outline"
              title={isBookmarked ? 'Remove bookmark' : 'Bookmark lesson'}
              onClick={() => onToggleBookmark(lesson.id)}
            >
              {isBookmarked ? <BookmarkCheck size={16} color="var(--primary)" /> : <Bookmark size={16} />}
            </button>

            {dl?.status === 'ready' && (
              <span className="pill pill-success">
                <ShieldCheck size={13} /> Offline Ready
              </span>
            )}

            <button
              type="button"
              className="btn btn-primary"
              disabled={!lesson.isPlayableVideo}
              onClick={() => onPlayLesson(lesson, courseTitle)}
            >
              <Play size={15} /> {strings.playLesson}
            </button>
          </div>
        </div>

        {selectedLesson?.id === lesson.id && (
          <div style={{ borderTop: '1px solid var(--border)', paddingTop: 10, display: 'flex', flexDirection: 'column', gap: 10 }}>
            {selectedLesson.description && (
              <div style={{ fontSize: 13.5, color: 'var(--text-muted)' }}>{selectedLesson.description}</div>
            )}

            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8, alignItems: 'center' }}>
              {!offlineSupported ? (
                <span className="pill pill-warning">{offlineDisabledReason || 'Offline downloads disabled'}</span>
              ) : elig?.isAllowed ? (
                dl?.status === 'ready' ? (
                  <span className="pill pill-success">
                    <CheckCircle2 size={14} /> Saved Encrypted Offline
                  </span>
                ) : (
                  <button
                    type="button"
                    className="btn btn-secondary"
                    onClick={() => onEnqueueDownload(selectedLesson, courseTitle)}
                  >
                    <Download size={15} /> {strings.downloadOffline}
                  </button>
                )
              ) : elig ? (
                <span className="pill pill-warning">{elig.reason || 'Not eligible for offline download'}</span>
              ) : (
                <span className="pill">Checking offline eligibility...</span>
              )}

              {selectedLesson.documents.map((doc) => (
                <button
                  key={doc.id}
                  type="button"
                  className="btn btn-outline"
                  onClick={() => setActiveDoc(doc)}
                >
                  <FileText size={14} /> {doc.title}
                </button>
              ))}
            </div>
            <LectureResources lessonId={selectedLesson.id} linkedVideo={!selectedLesson.isPlayableVideo} />
          </div>
        )}
      </div>
    );
  };

  const showingInsideHierarchy = selectedSubject !== null || (subjects.length === 0 && structure !== null);
  const backLevelLabel = selectedGroup
    ? folderStack[folderStack.length - 1]?.title || selectedSubject?.title || strings.allSubjectsLabel
    : folderStack.length > 0
      ? folderStack[folderStack.length - 2]?.title || selectedSubject?.title || strings.allSubjectsLabel
      : strings.allSubjectsLabel;

  return (
    <div className="page-container">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 10 }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
          <button type="button" className="btn btn-outline" onClick={onBack}>
            <ArrowLeft size={16} /> Back
          </button>
          <div style={{ fontSize: 13, color: 'var(--text-muted)' }}>
            Courses <ChevronRight size={13} style={{ verticalAlign: 'middle' }} /> {course?.title ?? `#${courseId}`}
          </div>
        </div>
        <button type="button" className="btn btn-outline" disabled={loading} onClick={() => void loadCourseStructure()}>
          <RefreshCw size={15} /> {strings.refreshLabel}
        </button>
      </div>

      {loading ? (
        <div className="card">Loading curriculum...</div>
      ) : accessExpired ? (
        <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12, alignItems: 'flex-start' }}>
          <span className="pill pill-warning">
            <AlertTriangle size={14} /> {strings.accessExpiredTitle}
          </span>
          <h2 style={{ margin: 0 }}>{course?.title ?? enrolledCourse?.title ?? `Course #${courseId}`}</h2>
          <p style={{ margin: 0, color: 'var(--text-muted)', lineHeight: 1.5 }}>{strings.accessExpiredHint}</p>
          <div style={{ display: 'flex', gap: 8 }}>
            <button type="button" className="btn btn-primary" onClick={() => void loadCourseStructure()}>
              <RefreshCw size={15} /> {strings.retry}
            </button>
            <button type="button" className="btn btn-outline" onClick={onBack}>
              Back
            </button>
          </div>
        </div>
      ) : error ? (
        <div className="card" style={{ color: 'var(--danger)', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
          <span>{error}</span>
          <button type="button" className="btn btn-outline" onClick={() => void loadCourseStructure()}>
            <RefreshCw size={14} /> {strings.retry}
          </button>
        </div>
      ) : course ? (
        <>
          <div className="card" style={{ display: 'flex', flexWrap: 'wrap', gap: 18, alignItems: 'center' }}>
            {course.thumbnailUrl && (
              <img
                src={course.thumbnailUrl}
                alt={course.title}
                style={{ width: 220, height: 124, objectFit: 'cover', borderRadius: 12 }}
              />
            )}
            <div style={{ flex: '1 1 320px' }}>
              <div style={{ display: 'flex', gap: 8, alignItems: 'center', marginBottom: 8 }}>
                <span className="pill">{formatCoursePrice(course.pricePaisa)}</span>
                <span className="pill pill-primary">{subjects.length} Subjects</span>
              </div>
              <h1 style={{ margin: '0 0 8px', fontSize: 22 }}>{course.title}</h1>
              <p style={{ margin: 0, color: 'var(--text-muted)', fontSize: 14, lineHeight: 1.5 }}>{course.description}</p>
            </div>
            <button
              type="button"
              className={`btn ${isFavorite ? 'btn-primary' : 'btn-outline'}`}
              onClick={() => onToggleFavorite(course.id)}
            >
              <Heart size={16} fill={isFavorite ? 'currentColor' : 'none'} />
              {isFavorite ? 'Favorited' : 'Favorite'}
            </button>
          </div>

          <div className="chip-row">
            <button
              type="button"
              className={`chip ${activeTab === 'subjects' ? 'selected' : ''}`}
              onClick={() => setActiveTab('subjects')}
            >
              Subjects &amp; Chapters
            </button>
            <button
              type="button"
              className={`chip ${activeTab === 'all_lessons' ? 'selected' : ''}`}
              onClick={() => setActiveTab('all_lessons')}
            >
              {strings.allLessonsTab}
              {allLessonsTotal !== null ? ` (${allLessonsTotal})` : ''}
            </button>
            <button
              type="button"
              className={`chip ${activeTab === 'documents' ? 'selected' : ''}`}
              onClick={() => setActiveTab('documents')}
            >
              Documents ({allDocuments.length})
            </button>
            <button
              type="button"
              className={`chip ${activeTab === 'overview' ? 'selected' : ''}`}
              onClick={() => setActiveTab('overview')}
            >
              Overview
            </button>
          </div>

          {activeTab === 'overview' && (
            <div className="card">
              <h3 style={{ marginTop: 0 }}>About This Course</h3>
              <p style={{ color: 'var(--text-muted)', lineHeight: 1.65 }}>
                {course.description || 'Structured lessons, lecture documents, and offline encrypted downloads.'}
              </p>
            </div>
          )}

          {activeTab === 'documents' && (
            <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
              {allDocuments.length === 0 ? (
                <div style={{ color: 'var(--text-muted)' }}>No lecture sheets or documents attached to this chapter yet.</div>
              ) : (
                allDocuments.map((doc) => (
                  <div
                    key={doc.id}
                    className="card-subtle"
                    style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12 }}
                  >
                    <div>
                      <div style={{ fontWeight: 700 }}>{doc.title}</div>
                      <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>
                        {doc.type} {doc.pages ? `• ${doc.pages} pages` : ''} {doc.fileSize ? `• ${doc.fileSize}` : ''}
                      </div>
                    </div>
                    <button type="button" className="btn btn-outline" onClick={() => setActiveDoc(doc)}>
                      <FileText size={15} /> Read Notes
                    </button>
                  </div>
                ))
              )}
            </div>
          )}

          {activeTab === 'all_lessons' && (
            <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
                <div className="chip-row">
                  <button
                    type="button"
                    className={`chip ${!unassignedOnly ? 'selected' : ''}`}
                    onClick={() => setUnassignedOnly(false)}
                  >
                    {strings.allLessonsTab}
                  </button>
                  <button
                    type="button"
                    className={`chip ${unassignedOnly ? 'selected' : ''}`}
                    onClick={() => setUnassignedOnly(true)}
                  >
                    {strings.directLessonsOnly}
                    {unassignedLessonsCount !== null ? ` (${unassignedLessonsCount})` : ''}
                  </button>
                </div>
                <span className="pill">{allLessons.length} Loaded</span>
              </div>

              {loadingAllLessons && allLessons.length === 0 ? (
                <div style={{ color: 'var(--text-muted)' }}>Loading course lessons...</div>
              ) : allLessons.length === 0 ? (
                <div style={{ color: 'var(--text-muted)' }}>No lessons found in this view.</div>
              ) : (
                <>
                  {allLessons.map((lesson) => renderLessonRow(lesson, course.title))}
                  {allLessonsHasMore && allLessonsNextOffset !== null && (
                    <button
                      type="button"
                      className="btn btn-outline"
                      disabled={loadingAllLessons}
                      onClick={() => void loadAllLessonsPage(allLessonsNextOffset, unassignedOnly, true)}
                    >
                      {strings.loadMore}
                    </button>
                  )}
                </>
              )}
            </div>
          )}

          {activeTab === 'subjects' && (
            <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
              {hasUnassignedLessons && !showingInsideHierarchy && (
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12 }}>
                  <button
                    type="button"
                    className="btn btn-secondary"
                    onClick={() => {
                      setUnassignedOnly(true);
                      setActiveTab('all_lessons');
                    }}
                  >
                    {strings.directLessonsOnly}
                    {unassignedLessonsCount !== null ? ` (${unassignedLessonsCount})` : ''}
                  </button>
                </div>
              )}

              {!showingInsideHierarchy ? (
                subjects.length === 0 ? (
                  <div style={{ color: 'var(--text-muted)' }}>No subjects published in this course yet.</div>
                ) : (
                  <>
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                      <h2 style={{ margin: 0, fontSize: 18 }}>{strings.allSubjectsLabel}</h2>
                      <span className="pill">{subjects.length} Subjects</span>
                    </div>
                    <div className="subject-grid">
                      {subjects.map((subj) => {
                        const subjLessons = resolveSubjectLessonCount(subj);
                        return (
                          <button
                            key={subj.id}
                            type="button"
                            className="outline-card"
                            onClick={() => void handleSelectSubject(subj)}
                          >
                            <div style={{ display: 'flex', alignItems: 'center', gap: 12, minWidth: 0 }}>
                              <div
                                style={{
                                  width: 42,
                                  height: 42,
                                  borderRadius: 12,
                                  background: 'var(--primary-soft)',
                                  color: 'var(--primary)',
                                  display: 'grid',
                                  placeItems: 'center',
                                  flexShrink: 0
                                }}
                              >
                                <BookOpen size={20} />
                              </div>
                              <div style={{ minWidth: 0 }}>
                                <div style={{ fontWeight: 700, fontSize: 15.5, lineHeight: 1.35 }}>
                                  {subj.title}
                                </div>
                                {subj.description && (
                                  <div
                                    style={{
                                      fontSize: 12.5,
                                      color: 'var(--text-muted)',
                                      marginTop: 2,
                                      whiteSpace: 'nowrap',
                                      overflow: 'hidden',
                                      textOverflow: 'ellipsis'
                                    }}
                                  >
                                    {subj.description}
                                  </div>
                                )}
                                <div style={{ display: 'flex', gap: 6, marginTop: 8, flexWrap: 'wrap' }}>
                                  <span className="pill pill-primary">{subjLessons} Lessons</span>
                                  {subj.chapterCount !== null && subj.chapterCount > 0 && (
                                    <span className="pill">{subj.chapterCount} Groups</span>
                                  )}
                                </div>
                              </div>
                            </div>
                            <ChevronRight size={18} style={{ color: 'var(--text-muted)', flexShrink: 0 }} />
                          </button>
                        );
                      })}
                    </div>
                  </>
                )
              ) : (
                <>
                  {/* Hierarchy Breadcrumb & Back Navigation */}
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 10 }}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: 6, flexWrap: 'wrap' }}>
                      {(selectedSubject !== null || folderStack.length > 0 || selectedGroup !== null) && (
                        <button
                          type="button"
                          className="btn btn-outline"
                          onClick={handleStepBackHierarchy}
                        >
                          <ArrowLeft size={15} /> Back to {backLevelLabel}
                        </button>
                      )}
                    </div>

                    <div style={{ display: 'flex', alignItems: 'center', gap: 4, flexWrap: 'wrap', fontSize: 13 }}>
                      {subjects.length > 0 && (
                        <button
                          type="button"
                          className="chip"
                          onClick={() => {
                            setSelectedSubject(null);
                            setFolderStack([]);
                            setSelectedGroup(null);
                            setLessons([]);
                          }}
                        >
                          {strings.allSubjectsLabel}
                        </button>
                      )}
                      {selectedSubject && (
                        <>
                          {subjects.length > 0 && <ChevronRight size={14} style={{ color: 'var(--text-muted)' }} />}
                          <button
                            type="button"
                            className={`chip ${folderStack.length === 0 && !selectedGroup ? 'selected' : ''}`}
                            onClick={() => {
                              setFolderStack([]);
                              setSelectedGroup(null);
                              setLessons([]);
                            }}
                          >
                            {selectedSubject.title}
                          </button>
                        </>
                      )}
                      {folderStack.map((folder, idx) => {
                        const isLeafBreadcrumb = idx === folderStack.length - 1 && !selectedGroup;
                        return (
                          <React.Fragment key={`${folder.title}-${idx}`}>
                            <ChevronRight size={14} style={{ color: 'var(--text-muted)' }} />
                            <button
                              type="button"
                              className={`chip ${isLeafBreadcrumb ? 'selected' : ''}`}
                              onClick={() => {
                                setSelectedGroup(null);
                                setLessons([]);
                                setFolderStack((prev) => prev.slice(0, idx + 1));
                              }}
                            >
                              {folder.title}
                            </button>
                          </React.Fragment>
                        );
                      })}
                      {selectedGroup && (
                        <>
                          <ChevronRight size={14} style={{ color: 'var(--text-muted)' }} />
                          <span className="chip selected">{selectedGroup.title}</span>
                        </>
                      )}
                    </div>
                  </div>

                  {selectedGroup ? (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
                        <h2 style={{ margin: 0, fontSize: 18 }}>{selectedGroup.title}</h2>
                        <span className="pill pill-primary">
                          {loadingLessons ? 'Loading...' : `${lessons.length} ${strings.classesLabel}`}
                        </span>
                      </div>
                      {loadingLessons ? (
                        <div className="card-subtle" style={{ color: 'var(--text-muted)' }}>Loading lessons...</div>
                      ) : lessons.length === 0 ? (
                        <div className="card-subtle" style={{ color: 'var(--text-muted)' }}>{strings.emptyChapterNotice}</div>
                      ) : (
                        lessons.map((lesson) => renderLessonRow(lesson, course.title))
                      )}
                    </div>
                  ) : loadingOutline ? (
                    <div className="card-subtle" style={{ color: 'var(--text-muted)' }}>Loading chapters &amp; groups...</div>
                  ) : currentNodes.length === 0 ? (
                    <div className="card-subtle" style={{ color: 'var(--text-muted)' }}>
                      {strings.emptySubjectOutlineNotice}
                    </div>
                  ) : (
                    <div className="subject-grid">
                      {currentNodes.map((node, idx) => {
                        if (node.kind === 'folder') {
                          const childGroups = countTreeGroups(node.children, false);
                          const childLessons = countTreeLessons(node.children, false);
                          return (
                            <button
                              key={`folder-${node.title}-${idx}`}
                              type="button"
                              className="outline-card"
                              onClick={() => handleOpenFolder(node)}
                            >
                              <div style={{ display: 'flex', alignItems: 'center', gap: 12, minWidth: 0 }}>
                                <div
                                  style={{
                                    width: 40,
                                    height: 40,
                                    borderRadius: 11,
                                    background: 'var(--primary-soft)',
                                    color: 'var(--primary)',
                                    display: 'grid',
                                    placeItems: 'center',
                                    flexShrink: 0
                                  }}
                                >
                                  <Folder size={19} />
                                </div>
                                <div style={{ minWidth: 0 }}>
                                  <div style={{ fontWeight: 700, fontSize: 15, lineHeight: 1.35 }}>{node.title}</div>
                                  <div style={{ display: 'flex', gap: 6, marginTop: 6, flexWrap: 'wrap' }}>
                                    {childGroups > 0 && <span className="pill">{childGroups} Groups</span>}
                                    {childLessons > 0 && <span className="pill pill-primary">{childLessons} Lessons</span>}
                                  </div>
                                </div>
                              </div>
                              <ChevronRight size={18} style={{ color: 'var(--text-muted)', flexShrink: 0 }} />
                            </button>
                          );
                        }

                        return (
                          <button
                            key={`chapter-${node.id}-${idx}`}
                            type="button"
                            className="outline-card"
                            onClick={() => void handleSelectGroup(node)}
                          >
                            <div style={{ display: 'flex', alignItems: 'center', gap: 12, minWidth: 0 }}>
                              <div
                                style={{
                                  width: 40,
                                  height: 40,
                                  borderRadius: 11,
                                  background: 'var(--secondary-soft)',
                                  color: 'var(--secondary)',
                                  display: 'grid',
                                  placeItems: 'center',
                                  flexShrink: 0
                                }}
                              >
                                <Layers size={19} />
                              </div>
                              <div style={{ minWidth: 0 }}>
                                <div style={{ fontWeight: 700, fontSize: 15, lineHeight: 1.35 }}>{node.title}</div>
                                {node.description && (
                                  <div style={{ fontSize: 12.5, color: 'var(--text-muted)', marginTop: 2 }}>
                                    {node.description}
                                  </div>
                                )}
                                <div style={{ display: 'flex', gap: 6, marginTop: 6, flexWrap: 'wrap' }}>
                                  {node.lessonCount !== null && (
                                    <span className="pill pill-primary">{node.lessonCount} Lessons</span>
                                  )}
                                </div>
                              </div>
                            </div>
                            <ChevronRight size={18} style={{ color: 'var(--text-muted)', flexShrink: 0 }} />
                          </button>
                        );
                      })}
                    </div>
                  )}
                </>
              )}
            </div>
          )}
        </>
      ) : null}

      {activeDoc && (
        <div className="modal-backdrop" onClick={() => setActiveDoc(null)}>
          <div className="modal-panel" onClick={(e) => e.stopPropagation()}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
              <h3 style={{ margin: 0 }}>{activeDoc.title}</h3>
              <button type="button" className="btn btn-outline" onClick={() => setActiveDoc(null)}>
                <X size={16} /> Close
              </button>
            </div>
            <div style={{ fontSize: 13, color: 'var(--text-muted)', marginBottom: 14 }}>
              Type: {activeDoc.type} {activeDoc.pages ? `• ${activeDoc.pages} pages` : ''}{' '}
              {activeDoc.fileSize ? `• ${activeDoc.fileSize}` : ''}
            </div>
            <div className="card-subtle" style={{ whiteSpace: 'pre-wrap', lineHeight: 1.65 }}>
              {activeDoc.summary || 'No text summary provided for this document.'}
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
