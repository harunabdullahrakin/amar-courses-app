import { CheckCircle2, ClipboardCheck, RotateCcw, XCircle } from 'lucide-react';
import React, { useCallback, useEffect, useState } from 'react';
import type { McqAnswerFeedback, McqCatalog, McqQuestion } from '../../../electron/types';
import { getBridge } from '../bridge';
import type { DesktopStrings } from '../i18n/strings';

interface McqPracticeViewProps {
  strings: DesktopStrings;
  isAuthenticated: boolean;
}

export const McqPracticeView: React.FC<McqPracticeViewProps> = ({ strings, isAuthenticated }) => {
  const [subjects, setSubjects] = useState<string[]>([]);
  const [chapters, setChapters] = useState<string[]>([]);
  const [topics, setTopics] = useState<string[]>([]);

  const [selectedSubject, setSelectedSubject] = useState<string>('');
  const [selectedChapter, setSelectedChapter] = useState<string>('');
  const [selectedTopic, setSelectedTopic] = useState<string>('');
  const [selectedExamType, setSelectedExamType] = useState<string>('');
  const [selectedBoard, setSelectedBoard] = useState<string>('');
  const [selectedYear, setSelectedYear] = useState<number | undefined>(undefined);
  const [selectedTag, setSelectedTag] = useState<string>('');

  const [catalogMeta, setCatalogMeta] = useState<McqCatalog | null>(null);
  const [questions, setQuestions] = useState<McqQuestion[]>([]);
  const [nextAfter, setNextAfter] = useState<string | null>(null);
  const [currentIndex, setCurrentIndex] = useState(0);
  const [selectedChoice, setSelectedChoice] = useState<number | null>(null);
  const [feedback, setFeedback] = useState<McqAnswerFeedback | null>(null);
  const [resultsById, setResultsById] = useState<Map<string, boolean>>(new Map());
  const [missedIds, setMissedIds] = useState<Set<string>>(new Set());
  const [showSummary, setShowSummary] = useState(false);

  const [loading, setLoading] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadQuestions = useCallback(
    async (cursor?: string | null, append = false) => {
      if (!isAuthenticated) return;
      setLoading(true);
      setError(null);
      try {
        const page = await getBridge().getMcqQuestions({
          subject: selectedSubject || undefined,
          chapter: selectedChapter || undefined,
          topic: selectedTopic || undefined,
          examType: selectedExamType || undefined,
          board: selectedBoard || undefined,
          year: selectedYear,
          tag: selectedTag || undefined,
          limit: 15,
          after: cursor ?? undefined
        });
        setQuestions((prev) => (append ? [...prev, ...page.questions] : page.questions));
        setNextAfter(page.nextAfter);
        if (!append) {
          setCurrentIndex(0);
          setSelectedChoice(null);
          setFeedback(null);
          setResultsById(new Map());
          setMissedIds(new Set());
          setShowSummary(false);
        }
      } catch (err) {
        setError(err instanceof Error ? err.message : 'Unable to load MCQ questions.');
      } finally {
        setLoading(false);
      }
    },
    [
      isAuthenticated,
      selectedSubject,
      selectedChapter,
      selectedTopic,
      selectedExamType,
      selectedBoard,
      selectedYear,
      selectedTag
    ]
  );

  // Load root subjects + server exam_type / board / year / tag lists
  useEffect(() => {
    if (!isAuthenticated) return;
    getBridge()
      .getMcqCatalog()
      .then((cat) => {
        setSubjects(cat.values);
        setCatalogMeta(cat);
      })
      .catch((err) => setError(err instanceof Error ? err.message : 'Unable to load MCQ catalog.'));
  }, [isAuthenticated]);

  // Load chapters when subject changes
  useEffect(() => {
    if (!isAuthenticated) return;
    if (!selectedSubject) {
      setChapters([]);
      setTopics([]);
      setSelectedChapter('');
      setSelectedTopic('');
      return;
    }
    getBridge()
      .getMcqCatalog(selectedSubject)
      .then((cat) => {
        setChapters(cat.values);
        setCatalogMeta(cat);
      })
      .catch(() => {});
  }, [isAuthenticated, selectedSubject]);

  // Load topics when chapter changes
  useEffect(() => {
    if (!isAuthenticated || !selectedSubject || !selectedChapter) {
      setTopics([]);
      setSelectedTopic('');
      return;
    }
    getBridge()
      .getMcqCatalog(selectedSubject, selectedChapter)
      .then((cat) => {
        setTopics(cat.values);
        setCatalogMeta(cat);
      })
      .catch(() => {});
  }, [isAuthenticated, selectedSubject, selectedChapter]);

  // Fetch initial/filtered questions when filters change
  useEffect(() => {
    void loadQuestions(null, false);
  }, [loadQuestions]);

  if (!isAuthenticated) {
    return (
      <div className="page-container">
        <h1 style={{ margin: 0, fontSize: 24 }}>{strings.mcqTitle}</h1>
        <div className="card">Sign in with your Google student account to practice MCQ questions and view explanations.</div>
      </div>
    );
  }

  const activeQuestion = questions[currentIndex] ?? null;
  const totalAnswered = resultsById.size;
  const correctCount = Array.from(resultsById.values()).filter(Boolean).length;
  const incorrectCount = totalAnswered - correctCount;

  const handleSubmit = async () => {
    if (!activeQuestion || selectedChoice === null) return;
    setSubmitting(true);
    setError(null);
    try {
      const res = await getBridge().submitMcqAnswer(activeQuestion.id, selectedChoice);
      setFeedback(res);
      setResultsById((prev) => new Map(prev).set(activeQuestion.id, res.correct));
      setMissedIds((prev) => {
        const next = new Set(prev);
        if (res.correct) next.delete(activeQuestion.id);
        else next.add(activeQuestion.id);
        return next;
      });
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to grade answer.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleNext = () => {
    if (currentIndex + 1 < questions.length) {
      setCurrentIndex((i) => i + 1);
      setSelectedChoice(null);
      setFeedback(null);
    } else {
      setShowSummary(true);
    }
  };

  const handleRetryMissed = () => {
    const missedList = questions.filter((q) => missedIds.has(q.id));
    if (missedList.length === 0) return;
    setQuestions(missedList);
    setCurrentIndex(0);
    setSelectedChoice(null);
    setFeedback(null);
    setResultsById(new Map());
    setMissedIds(new Set());
    setShowSummary(false);
  };

  return (
    <div className="page-container">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 12 }}>
        <h1 style={{ margin: 0, fontSize: 24 }}>{strings.mcqTitle}</h1>
        {totalAnswered > 0 && (
          <div style={{ display: 'flex', gap: 8 }}>
            <span className="pill pill-success">Correct: {correctCount}</span>
            <span className="pill pill-danger">Incorrect: {incorrectCount}</span>
          </div>
        )}
      </div>

      {/* Cascading Subject -> Chapter -> Topic & server-driven filter chips */}
      <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))', gap: 10 }}>
          <label style={{ display: 'flex', flexDirection: 'column', gap: 4, fontSize: 12.5, fontWeight: 700 }}>
            {strings.mcqSubject}
            <select
              className="input"
              value={selectedSubject}
              onChange={(e) => {
                setSelectedSubject(e.target.value);
                setSelectedChapter('');
                setSelectedTopic('');
              }}
            >
              <option value="">All Subjects</option>
              {subjects.map((s) => (
                <option key={s} value={s}>
                  {s}
                </option>
              ))}
            </select>
          </label>

          <label style={{ display: 'flex', flexDirection: 'column', gap: 4, fontSize: 12.5, fontWeight: 700 }}>
            {strings.mcqChapter}
            <select
              className="input"
              value={selectedChapter}
              disabled={!selectedSubject || chapters.length === 0}
              onChange={(e) => {
                setSelectedChapter(e.target.value);
                setSelectedTopic('');
              }}
            >
              <option value="">All Chapters</option>
              {chapters.map((c) => (
                <option key={c} value={c}>
                  {c}
                </option>
              ))}
            </select>
          </label>

          <label style={{ display: 'flex', flexDirection: 'column', gap: 4, fontSize: 12.5, fontWeight: 700 }}>
            {strings.mcqTopic}
            <select
              className="input"
              value={selectedTopic}
              disabled={!selectedChapter || topics.length === 0}
              onChange={(e) => setSelectedTopic(e.target.value)}
            >
              <option value="">All Topics</option>
              {topics.map((t) => (
                <option key={t} value={t}>
                  {t}
                </option>
              ))}
            </select>
          </label>
        </div>

        {catalogMeta && (catalogMeta.examTypes.length > 0 || catalogMeta.boards.length > 0 || catalogMeta.years.length > 0 || catalogMeta.tags.length > 0) && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
            {catalogMeta.examTypes.length > 0 && (
              <div className="chip-row">
                {catalogMeta.examTypes.map((et) => (
                  <button
                    key={et}
                    type="button"
                    className={`chip ${selectedExamType === et ? 'selected' : ''}`}
                    onClick={() => setSelectedExamType((prev) => (prev === et ? '' : et))}
                  >
                    {et}
                  </button>
                ))}
              </div>
            )}
            {catalogMeta.boards.length > 0 && (
              <div className="chip-row">
                {catalogMeta.boards.map((b) => (
                  <button
                    key={b}
                    type="button"
                    className={`chip ${selectedBoard === b ? 'selected' : ''}`}
                    onClick={() => setSelectedBoard((prev) => (prev === b ? '' : b))}
                  >
                    {b}
                  </button>
                ))}
              </div>
            )}
            <div className="chip-row">
              {catalogMeta.years.map((y) => (
                <button
                  key={y}
                  type="button"
                  className={`chip ${selectedYear === y ? 'selected' : ''}`}
                  onClick={() => setSelectedYear((prev) => (prev === y ? undefined : y))}
                >
                  {y}
                </button>
              ))}
              {catalogMeta.tags.map((tag) => (
                <button
                  key={tag}
                  type="button"
                  className={`chip ${selectedTag === tag ? 'selected' : ''}`}
                  onClick={() => setSelectedTag((prev) => (prev === tag ? '' : tag))}
                >
                  #{tag}
                </button>
              ))}
            </div>
          </div>
        )}
      </div>

      {error && (
        <div className="card" style={{ color: 'var(--danger)' }}>
          {error}
        </div>
      )}

      {loading && questions.length === 0 ? (
        <div className="card">Loading MCQ questions...</div>
      ) : questions.length === 0 ? (
        <div className="card" style={{ textAlign: 'center', padding: 36 }}>
          <ClipboardCheck size={34} color="var(--primary)" />
          <h3 style={{ margin: '10px 0 6px' }}>No Questions Available</h3>
          <p style={{ margin: 0, color: 'var(--text-muted)' }}>
            No published MCQ questions match these filters yet. Clear a filter or check back after new questions are published.
          </p>
        </div>
      ) : showSummary ? (
        <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 14, textAlign: 'center', padding: 32 }}>
          <h2 style={{ margin: 0 }}>Practice Session Summary</h2>
          <div style={{ display: 'flex', justifyContent: 'center', gap: 16 }}>
            <span className="pill pill-success" style={{ fontSize: 15, padding: '8px 16px' }}>
              Correct: {correctCount}
            </span>
            <span className="pill pill-danger" style={{ fontSize: 15, padding: '8px 16px' }}>
              Incorrect: {incorrectCount}
            </span>
          </div>
          <div style={{ display: 'flex', justifyContent: 'center', gap: 10 }}>
            {missedIds.size > 0 && (
              <button type="button" className="btn btn-primary" onClick={handleRetryMissed}>
                <RotateCcw size={15} /> {strings.mcqRetryMissed} ({missedIds.size})
              </button>
            )}
            <button type="button" className="btn btn-outline" onClick={() => void loadQuestions(null, false)}>
              Restart Filter Set
            </button>
          </div>
        </div>
      ) : activeQuestion ? (
        <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
            <span className="pill pill-primary">
              Question {currentIndex + 1} of {questions.length}
            </span>
            <div className="chip-row">
              {activeQuestion.examType && <span className="pill">{activeQuestion.examType}</span>}
              {activeQuestion.board && <span className="pill">{activeQuestion.board}</span>}
              {activeQuestion.examYear && <span className="pill">{activeQuestion.examYear}</span>}
            </div>
          </div>

          <div style={{ fontSize: 18, fontWeight: 700, lineHeight: 1.6 }}>{activeQuestion.question}</div>

          <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            {activeQuestion.choices.map((choice, idx) => {
              const isSelected = selectedChoice === idx;
              const isCorrectChoice = feedback && idx === feedback.correctIndex;
              const isWrongSelected = feedback && isSelected && !feedback.correct;

              let borderColor = 'var(--border)';
              let background = 'var(--surface)';
              if (feedback) {
                if (isCorrectChoice) {
                  borderColor = 'var(--success)';
                  background = 'var(--success-soft)';
                } else if (isWrongSelected) {
                  borderColor = 'var(--danger)';
                  background = 'var(--danger-soft)';
                }
              } else if (isSelected) {
                borderColor = 'var(--primary)';
                background = 'var(--primary-soft)';
              }

              return (
                <button
                  key={idx}
                  type="button"
                  disabled={Boolean(feedback)}
                  onClick={() => setSelectedChoice(idx)}
                  style={{
                    textAlign: 'left',
                    padding: '13px 16px',
                    borderRadius: 12,
                    border: `2px solid ${borderColor}`,
                    background,
                    cursor: feedback ? 'default' : 'pointer',
                    display: 'flex',
                    alignItems: 'center',
                    gap: 12,
                    fontSize: 15,
                    lineHeight: 1.5
                  }}
                >
                  <span className="pill" style={{ minWidth: 28, justifyContent: 'center' }}>
                    {String.fromCharCode(65 + idx)}
                  </span>
                  <span style={{ flex: 1 }}>{choice}</span>
                  {feedback && isCorrectChoice && <CheckCircle2 size={18} color="var(--success)" />}
                  {feedback && isWrongSelected && <XCircle size={18} color="var(--danger)" />}
                </button>
              );
            })}
          </div>

          {feedback && (
            <div
              className="card-subtle"
              style={{
                borderColor: feedback.correct ? 'var(--success)' : 'var(--danger)',
                background: feedback.correct ? 'var(--success-soft)' : 'var(--danger-soft)'
              }}
            >
              <div style={{ fontWeight: 700, marginBottom: 4 }}>
                {feedback.correct ? 'Correct Answer!' : 'Incorrect Answer'}
              </div>
              {feedback.explanation && (
                <div style={{ fontSize: 14, lineHeight: 1.55 }}>{feedback.explanation}</div>
              )}
            </div>
          )}

          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 10 }}>
            <div style={{ display: 'flex', gap: 10 }}>
              {!feedback ? (
                <button
                  type="button"
                  className="btn btn-primary"
                  disabled={selectedChoice === null || submitting}
                  onClick={() => void handleSubmit()}
                >
                  {submitting ? 'Checking...' : strings.mcqSubmit}
                </button>
              ) : (
                <button type="button" className="btn btn-primary" onClick={handleNext}>
                  {currentIndex + 1 < questions.length ? strings.mcqNext : strings.mcqFinishSession}
                </button>
              )}
              <button type="button" className="btn btn-outline" onClick={() => setShowSummary(true)}>
                {strings.mcqFinishSession}
              </button>
            </div>

            {nextAfter && (
              <button
                type="button"
                className="btn btn-outline"
                disabled={loading}
                onClick={() => void loadQuestions(nextAfter, true)}
              >
                {strings.mcqNextPage}
              </button>
            )}
          </div>
        </div>
      ) : null}
    </div>
  );
};
