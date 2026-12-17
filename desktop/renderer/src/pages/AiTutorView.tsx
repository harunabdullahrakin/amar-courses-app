import { Send, Sparkles } from 'lucide-react';
import React, { useState } from 'react';
import type { Course, StructuredTutorAnswer, TutorPromptMode } from '../../../electron/types';
import { getBridge } from '../bridge';
import type { DesktopStrings } from '../i18n/strings';

interface AiTutorViewProps {
  strings: DesktopStrings;
  aiTutorConfigured: boolean;
  courses: Course[];
}

interface TutorTurn {
  id: string;
  question: string;
  mode: TutorPromptMode;
  answer: StructuredTutorAnswer;
}

async function prepareTutorUpload(file: File): Promise<Blob> {
  const maxBytes = 8 * 1024 * 1024;
  if (file.size > maxBytes) throw new Error('Choose a file up to 8 MB.');
  if (file.type !== 'image/png' && (file.type || !/\.png$/i.test(file.name))) return file;
  let image: ImageBitmap | undefined;
  try {
    image = await createImageBitmap(file);
    const scale = Math.min(1, 2560 / Math.max(image.width, image.height));
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(image.width * scale));
    canvas.height = Math.max(1, Math.round(image.height * scale));
    const context = canvas.getContext('2d', { alpha: false });
    if (!context) throw new Error('Image canvas unavailable');
    context.fillStyle = '#fff';
    context.fillRect(0, 0, canvas.width, canvas.height);
    context.drawImage(image, 0, 0, canvas.width, canvas.height);
    const jpeg = await new Promise<Blob | null>(resolve => canvas.toBlob(resolve, 'image/jpeg', .9));
    if (!jpeg || jpeg.type !== 'image/jpeg') throw new Error('Image encoding unavailable');
    if (jpeg.size > maxBytes) throw new Error('Encoded image exceeds upload limit');
    return jpeg;
  } catch {
    throw new Error('This PNG could not be prepared. Try a different or smaller image.');
  } finally {
    image?.close();
  }
}

export const AiTutorView: React.FC<AiTutorViewProps> = ({ strings, aiTutorConfigured, courses }) => {
  const [mode, setMode] = useState<TutorPromptMode>('AUTO');
  const [selectedCourseTitle, setSelectedCourseTitle] = useState<string>('');
  const [prompt, setPrompt] = useState('');
  const [attachment, setAttachment] = useState<File | null>(null);
  const [turns, setTurns] = useState<TutorTurn[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const ask = async (questionText: string) => {
    const clean = questionText.trim() || (attachment ? 'Explain the attached study material.' : '');
    if (!clean || busy) return;
    setBusy(true);
    setError(null);
    try {
      const history = turns.flatMap((t) => [
        { role: 'user' as const, text: t.question },
        { role: 'assistant' as const, text: t.answer.summary }
      ]);
      let media;
      if (attachment) {
        const upload = await prepareTutorUpload(attachment);
        const data = await new Promise<string>((resolve, reject) => {
          const reader = new FileReader();
          reader.onload = () => resolve(String(reader.result).split(',')[1]);
          reader.onerror = () => reject(new Error('The attachment could not be read.'));
          reader.readAsDataURL(upload);
        });
        media = { mime_type: upload.type, data };
      }
      const answer = await getBridge().askAiTutor({
        question: clean,
        mode,
        courseContext: selectedCourseTitle || undefined,
        history,
        attachment: media
      });
      setTurns((prev) => [...prev, { id: `${Date.now()}`, question: clean, mode, answer }]);
      setPrompt('');
      setAttachment(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to reach AI Tutor.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="page-container">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 12 }}>
        <h1 style={{ margin: 0, fontSize: 24 }}>{strings.tutorTitle}</h1>
        <select
          className="input"
          style={{ width: 'auto', minWidth: 220 }}
          value={selectedCourseTitle}
          onChange={(e) => setSelectedCourseTitle(e.target.value)}
        >
          <option value="">General SSC / HSC Context</option>
          {courses.map((c) => (
            <option key={c.id} value={c.title}>
              {c.title}
            </option>
          ))}
        </select>
      </div>

      {!aiTutorConfigured && (
        <div
          className="card-subtle"
          style={{
            borderColor: 'var(--warning)',
            background: 'var(--warning-soft)',
            color: 'var(--warning)',
            fontSize: 13.5
          }}
        >
          Amar Tutor is unavailable in this build.
        </div>
      )}

      <button type="button" className="btn btn-outline" onClick={() => void getBridge().openTutorLive().catch(err => setError(err instanceof Error ? err.message : 'Could not open Live.'))}>
        Open live conversation
      </button>
      <div className="chip-row">
        {(['AUTO', 'STEP_BY_STEP', 'GRAPH', 'QUIZ_ME'] as TutorPromptMode[]).map((m) => (
          <button
            key={m}
            type="button"
            className={`chip ${mode === m ? 'selected' : ''}`}
            onClick={() => setMode(m)}
          >
            {m === 'AUTO'
              ? 'Auto'
              : m === 'STEP_BY_STEP'
                ? 'Step-by-Step'
                : m === 'GRAPH'
                  ? 'Visual Graph'
                  : 'Quiz Me'}
          </button>
        ))}
      </div>

      <form
        className="card"
        style={{ display: 'flex', gap: 10 }}
        onSubmit={(e) => {
          e.preventDefault();
          void ask(prompt);
        }}
      >
        <input
          className="input"
          placeholder={strings.tutorPlaceholder}
          value={prompt}
          onChange={(e) => setPrompt(e.target.value)}
        />
        <input type="file" aria-label="Attach image or short video"
          key={attachment ? 'attached' : turns.length} accept="image/jpeg,image/png,image/webp,video/mp4,video/webm,video/quicktime"
          onChange={(event) => setAttachment(event.target.files?.[0] ?? null)} />
        <button type="submit" className="btn btn-primary" disabled={busy || (!prompt.trim() && !attachment)}>
          <Send size={15} /> {busy ? 'Thinking...' : strings.tutorSend}
        </button>
      </form>

      {error && (
        <div className="card" style={{ color: 'var(--danger)' }}>
          {error}
        </div>
      )}

      {turns.length === 0 && (
        <div className="card" style={{ textAlign: 'center', padding: 30, color: 'var(--text-muted)' }}>
          <Sparkles size={28} color="var(--primary)" />
          <p style={{ marginBottom: 0 }}>
            Ask any conceptual question in Bangla or English to get formulas, step-by-step solutions, interactive graphs,
            or mini-quizzes.
          </p>
        </div>
      )}

      {turns.map((turn) => (
        <div key={turn.id} className="card" style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <div style={{ fontWeight: 800, color: 'var(--primary)' }}>Q: {turn.question}</div>
          <div style={{ lineHeight: 1.65 }}>{turn.answer.summary}</div>

          {turn.answer.formulas.length > 0 && (

      <div className="chip-row">
              {turn.answer.formulas.map((f, i) => (
                <span key={i} className="pill pill-primary" style={{ fontFamily: 'monospace' }}>
                  {f}
                </span>
              ))}
            </div>
          )}

          {turn.answer.steps.length > 0 && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              {turn.answer.steps.map((s, i) => (
                <div key={i} className="card-subtle">
                  <div style={{ fontWeight: 700, marginBottom: 4 }}>
                    Step {i + 1}: {s.title}
                  </div>
                  <div style={{ fontSize: 14, color: 'var(--text-muted)', lineHeight: 1.5 }}>{s.detail}</div>
                  {s.takeaway && <div style={{ fontSize: 13, marginTop: 6, color: 'var(--secondary)' }}>Takeaway: {s.takeaway}</div>}
                </div>
              ))}
            </div>
          )}

          {turn.answer.graph && turn.answer.graph.points.length > 0 && (
            <TutorChart graph={turn.answer.graph} />
          )}

          {turn.answer.followUps.length > 0 && (

      <div className="chip-row">
              {turn.answer.followUps.map((fu, i) => (
                <button key={i} type="button" className="chip" onClick={() => void ask(fu)}>
                  {fu}
                </button>
              ))}
            </div>
          )}
        </div>
      ))}
    </div>
  );
};

const TutorChart: React.FC<{ graph: NonNullable<StructuredTutorAnswer['graph']> }> = ({ graph }) => {
  const pts = graph.points;
  const minX = Math.min(...pts.map((p) => p.x));
  const maxX = Math.max(...pts.map((p) => p.x));
  const minY = Math.min(...pts.map((p) => p.y), 0);
  const maxY = Math.max(...pts.map((p) => p.y), 1);
  const w = 520;
  const h = 190;
  const pad = 28;
  const mapX = (x: number) =>
    maxX === minX ? w / 2 : pad + ((x - minX) / (maxX - minX)) * (w - pad * 2);
  const mapY = (y: number) =>
    maxY === minY ? h / 2 : h - pad - ((y - minY) / (maxY - minY)) * (h - pad * 2);

  return (
    <div className="card-subtle">
      <div style={{ fontWeight: 700, marginBottom: 6 }}>{graph.title}</div>
      <svg viewBox={`0 0 ${w} ${h}`} style={{ width: '100%', maxWidth: 560, height: 'auto' }}>
        <line x1={pad} y1={h - pad} x2={w - pad} y2={h - pad} stroke="var(--border)" strokeWidth="2" />
        <line x1={pad} y1={pad} x2={pad} y2={h - pad} stroke="var(--border)" strokeWidth="2" />
        <polyline
          fill="none"
          stroke="var(--primary)"
          strokeWidth="3"
          points={pts.map((p) => `${mapX(p.x)},${mapY(p.y)}`).join(' ')}
        />
        {pts.map((p, idx) => (
          <circle key={idx} cx={mapX(p.x)} cy={mapY(p.y)} r="4" fill="var(--secondary)" />
        ))}
      </svg>
      {graph.caption && <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>{graph.caption}</div>}
    </div>
  );
};
