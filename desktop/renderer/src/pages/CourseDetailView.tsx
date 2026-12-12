import {
  ArrowLeft,
  Bookmark,
  BookmarkCheck,
  CheckCircle2,
  ChevronRight,
  Download,
  FileText,
  Heart,
  Play,
  ShieldCheck,
  X
} from 'lucide-react';
import React, { useEffect, useState } from 'react';
import type {
  Chapter,
  Course,
  OfflineDownloadItem,
  OfflineEligibility,
  StudyDocument,
  Subject,
  VideoLesson
} from '../../../electron/types';
import { getBridge } from '../bridge';
import type { DesktopStrings } from '../i18n/strings';
import { formatCoursePrice, formatDurationMs } from './utils';

interface CourseDetailViewProps {
  courseId: number;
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
  const [course, setCourse] = useState<Course | null>(null);
  const [subjects, setSubjects] = useState<Subject[]>([]);
  const [selectedSubject, setSelectedSubject] = useState<Subject | null>(null);
  const [chapters, setChapters] = useState<Chapter[]>([]);
  const [selectedChapter, setSelectedChapter] = useState<Chapter | null>(null);
  const [lessons, setLessons] = useState<VideoLesson[]>([]);
  const [selectedLesson, setSelectedLesson] = useState<VideoLesson | null>(null);
  const [eligibilityByLesson, setEligibilityByLesson] = useState<Map<number, OfflineEligibility>>(new Map());
  const [activeDoc, setActiveDoc] = useState<StudyDocument | null>(null);
  const [activeTab, setActiveTab] = useState<'overview' | 'subjects' | 'documents'>('subjects');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setError(null);
    setSelectedSubject(null);
    setSelectedChapter(null);
    setLessons([]);
    setSelectedLesson(null);

    Promise.all([getBridge().getCourseDetails(courseId), getBridge().getCourseSubjects(courseId)])
      .then(async ([courseData, subjList]) => {
        if (cancelled) return;
        setCourse(courseData);
        setSubjects(subjList);
        if (subjList.length > 0) {
          const firstSubj = subjList[0];
          setSelectedSubject(firstSubj);
          const chaps = await getBridge().getSubjectChapters(firstSubj.id);
          if (cancelled) return;
          setChapters(chaps);
          if (chaps.length > 0) {
            setSelectedChapter(chaps[0]);
            const less = await getBridge().getChapterLessons(chaps[0].id, courseId);
            if (!cancelled) setLessons(less);
          }
        }
      })
      .catch((err) => {
        if (!cancelled) setError(err instanceof Error ? err.message : 'Unable to load course details.');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [courseId]);

  const handleSelectSubject = async (subj: Subject) => {
    setSelectedSubject(subj);
    setSelectedChapter(null);
    setLessons([]);
    setSelectedLesson(null);
    const chaps = await getBridge().getSubjectChapters(subj.id);
    setChapters(chaps);
    if (chaps.length > 0) {
      setSelectedChapter(chaps[0]);
      const less = await getBridge().getChapterLessons(chaps[0].id, courseId);
      setLessons(less);
    }
  };

  const handleSelectChapter = async (chap: Chapter) => {
    setSelectedChapter(chap);
    setSelectedLesson(null);
    const less = await getBridge().getChapterLessons(chap.id, courseId);
    setLessons(less);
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

  const allDocuments = lessons.flatMap((l) => l.documents);

  return (
    <div className="page-container">
      <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
        <button type="button" className="btn btn-outline" onClick={onBack}>
          <ArrowLeft size={16} /> Back
        </button>
        <div style={{ fontSize: 13, color: 'var(--text-muted)' }}>
          Courses <ChevronRight size={13} style={{ verticalAlign: 'middle' }} /> {course?.title ?? `#${courseId}`}
        </div>
      </div>

      {loading ? (
        <div className="card">Loading curriculum...</div>
      ) : error ? (
        <div className="card" style={{ color: 'var(--danger)' }}>
          {error}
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
              Subjects &amp; Lessons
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

          {activeTab === 'subjects' && (
            <div style={{ display: 'grid', gridTemplateColumns: 'minmax(240px, 320px) 1fr', gap: 16 }}>
              <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
                <div>
                  <div style={{ fontSize: 12, fontWeight: 700, color: 'var(--text-muted)', marginBottom: 8 }}>
                    SUBJECTS
                  </div>
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                    {subjects.map((subj) => (
                      <button
                        key={subj.id}
                        type="button"
                        className={`nav-item ${selectedSubject?.id === subj.id ? 'active' : ''}`}
                        onClick={() => void handleSelectSubject(subj)}
                      >
                        {subj.title}
                      </button>
                    ))}
                  </div>
                </div>

                {chapters.length > 0 && (
                  <div>
                    <div style={{ fontSize: 12, fontWeight: 700, color: 'var(--text-muted)', marginBottom: 8 }}>
                      CHAPTERS
                    </div>
                    <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                      {chapters.map((chap) => (
                        <button
                          key={chap.id}
                          type="button"
                          className={`nav-item ${selectedChapter?.id === chap.id ? 'active' : ''}`}
                          onClick={() => void handleSelectChapter(chap)}
                        >
                          {chap.title}
                        </button>
                      ))}
                    </div>
                  </div>
                )}
              </div>

              <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <h3 style={{ margin: 0 }}>{selectedChapter?.title || selectedSubject?.title || 'Lessons'}</h3>
                  <span className="pill">{lessons.length} Lessons</span>
                </div>

                {lessons.length === 0 ? (
                  <div style={{ color: 'var(--text-muted)' }}>No lessons in this chapter yet.</div>
                ) : (
                  lessons.map((lesson) => {
                    const dl = downloadsByLessonId.get(lesson.id);
                    const isBookmarked = bookmarkedLessonIds.has(lesson.id);
                    const elig = eligibilityByLesson.get(lesson.id);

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
                              onClick={() => onPlayLesson(lesson, course.title)}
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
                                    onClick={() => onEnqueueDownload(selectedLesson, course.title)}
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
                          </div>
                        )}
                      </div>
                    );
                  })
                )}
              </div>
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
