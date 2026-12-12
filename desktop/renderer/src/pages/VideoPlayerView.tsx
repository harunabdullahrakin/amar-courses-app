import {
  AlertTriangle,
  ArrowLeft,
  Bookmark,
  BookmarkCheck,
  Download,
  Loader2,
  Maximize,
  Minimize,
  Pause,
  Play,
  RefreshCw,
  RotateCcw,
  RotateCw,
  ShieldCheck,
  Volume2,
  VolumeX
} from 'lucide-react';
import React, { useCallback, useEffect, useRef, useState } from 'react';
import type { OfflineDownloadItem, OfflineEligibility, PlaybackMedia } from '../../../electron/types';
import { getBridge } from '../bridge';
import { formatDurationMs } from './utils';

interface VideoPlayerViewProps {
  lessonId: number;
  courseId: number;
  lessonTitle: string;
  courseTitle: string;
  initialPositionMs?: number;
  isAdmin: boolean;
  isBookmarked: boolean;
  offlineItem: OfflineDownloadItem | null;
  offlineSupported: boolean;
  onToggleBookmark: (lessonId: number) => void;
  onEnqueueDownload: (params: {
    lessonId: number;
    courseId: number;
    courseTitle: string;
    lessonTitle: string;
  }) => void;
  onBack: () => void;
}

export const VideoPlayerView: React.FC<VideoPlayerViewProps> = ({
  lessonId,
  courseId,
  lessonTitle,
  courseTitle,
  initialPositionMs = 0,
  isAdmin,
  isBookmarked,
  offlineItem,
  offlineSupported,
  onToggleBookmark,
  onEnqueueDownload,
  onBack
}) => {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const stageRef = useRef<HTMLDivElement | null>(null);
  const generationRef = useRef(0);
  const lastSavedSecRef = useRef(-1);

  const [proxyUrl, setProxyUrl] = useState<string | null>(null);
  const [media, setMedia] = useState<PlaybackMedia | null>(null);
  const [preparingState, setPreparingState] = useState<{
    message: string;
    progressPercent: number | null;
    retryAfterSeconds: number;
  } | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [eligibility, setEligibility] = useState<OfflineEligibility | null>(null);

  // Instant optimistic transport state (mirrors Android/iOS fix so Play button never lags)
  const [wantsToPlay, setWantsToPlay] = useState(false);
  const [isPlaying, setIsPlaying] = useState(false);
  const [isBuffering, setIsBuffering] = useState(false);
  const [hasEnded, setHasEnded] = useState(false);
  const [currentTimeSec, setCurrentTimeSec] = useState(Math.max(0, initialPositionMs / 1000));
  const [durationSec, setDurationSec] = useState(0);
  const [playbackRate, setPlaybackRate] = useState(1);
  const [isMuted, setIsMuted] = useState(false);
  const [isFullscreen, setIsFullscreen] = useState(false);
  const [uploadPercent, setUploadPercent] = useState<number | null>(null);
  const [deliverySource, setDeliverySource] = useState<string | null>(null);

  const persistProgress = useCallback(
    (posSec: number, durSec: number, completed: boolean) => {
      if (lessonId <= 0) return;
      void getBridge()
        .saveWatchProgress({
          lessonId,
          previewKey: null,
          courseId,
          lessonTitle,
          courseTitle,
          positionMs: Math.round(posSec * 1000),
          durationMs: Math.round(durSec * 1000),
          completed
        })
        .catch(() => {});
    },
    [lessonId, courseId, lessonTitle, courseTitle]
  );

  const authorize = useCallback(
    async (preferOffline = true) => {
      const gen = ++generationRef.current;
      setLoading(true);
      setErrorMessage(null);
      setPreparingState(null);

      try {
        const result = await getBridge().authorizeLessonPlayback({
          lessonId,
          lessonTitle,
          courseTitle,
          generation: gen,
          preferOffline
        });
        if (generationRef.current !== gen) return;

        if (result.kind === 'ready') {
          setProxyUrl(result.proxyUrl);
          setMedia(result.media);
          setDeliverySource(result.media.deliverySource);
          setUploadPercent(result.media.uploadProgressPercent);
          setPreparingState(null);
          setLoading(false);
        } else if (result.kind === 'preparing') {
          setPreparingState({
            message: result.message,
            progressPercent: result.progressPercent,
            retryAfterSeconds: result.retryAfterSeconds
          });
          setLoading(false);
        } else {
          setErrorMessage(result.message);
          setLoading(false);
        }
      } catch (err) {
        if (generationRef.current === gen) {
          setErrorMessage(err instanceof Error ? err.message : 'Unable to start playback.');
          setLoading(false);
        }
      }
    },
    [lessonId, lessonTitle, courseTitle]
  );

  useEffect(() => {
    void authorize(true);
    if (offlineSupported) {
      void getBridge()
        .checkLessonOfflineEligibility(lessonId)
        .then(setEligibility)
        .catch(() => {});
    }
    return () => {
      generationRef.current++;
    };
  }, [authorize, lessonId, offlineSupported]);

  // 202 retry timer while server prepares stream
  useEffect(() => {
    if (!preparingState) return;
    const timer = setTimeout(() => {
      void authorize(true);
    }, Math.max(1, preparingState.retryAfterSeconds) * 1000);
    return () => clearTimeout(timer);
  }, [preparingState, authorize]);

  // Poll Telegram background upload status while streaming from origin (`streamable`) without interrupting playback
  useEffect(() => {
    if (!media?.mediaId || media.isOfflinePlayback || media.playbackStatus !== 'streamable') return;
    let cancelled = false;
    const interval = setInterval(async () => {
      const status = await getBridge().fetchMediaUploadStatus(media.mediaId!);
      if (cancelled || !status) return;
      if (status.uploadProgressPercent !== null) setUploadPercent(status.uploadProgressPercent);
      if (status.status === 'ready') {
        setDeliverySource('telegram');
        setMedia((prev) => (prev ? { ...prev, playbackStatus: 'ready', deliverySource: 'telegram' } : prev));
        clearInterval(interval);
      }
    }, 4500);
    return () => {
      cancelled = true;
      clearInterval(interval);
    };
  }, [media?.mediaId, media?.isOfflinePlayback, media?.playbackStatus]);

  useEffect(() => {
    const onFsChange = () => {
      setIsFullscreen(Boolean(document.fullscreenElement));
    };
    document.addEventListener('fullscreenchange', onFsChange);
    return () => document.removeEventListener('fullscreenchange', onFsChange);
  }, []);

  const togglePlayPause = useCallback(() => {
    const el = videoRef.current;
    if (!el) return;
    if (hasEnded || (el.duration > 0 && el.currentTime >= el.duration - 0.35)) {
      setHasEnded(false);
      setWantsToPlay(true);
      el.currentTime = 0;
      void el.play().catch(() => setWantsToPlay(false));
      return;
    }
    if (wantsToPlay || !el.paused) {
      setWantsToPlay(false);
      el.pause();
    } else {
      setHasEnded(false);
      setWantsToPlay(true);
      void el.play().catch(() => setWantsToPlay(false));
    }
  }, [hasEnded, wantsToPlay]);

  const seekBy = useCallback((deltaSec: number) => {
    const el = videoRef.current;
    if (!el) return;
    const dur = Number.isFinite(el.duration) ? el.duration : durationSec;
    const target = Math.max(0, Math.min(dur || 0, el.currentTime + deltaSec));
    el.currentTime = target;
    setCurrentTimeSec(target);
    if (dur > 0 && target < dur - 0.5) setHasEnded(false);
  }, [durationSec]);

  const toggleFullscreen = useCallback(async () => {
    const stage = stageRef.current;
    if (!stage) return;
    if (document.fullscreenElement) {
      await document.exitFullscreen();
    } else {
      await stage.requestFullscreen();
    }
  }, []);

  // Keyboard shortcuts: Space/K play-pause, J/ArrowLeft -10s, L/ArrowRight +10s, F fullscreen
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const tag = (e.target as HTMLElement | null)?.tagName;
      if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return;
      if (e.code === 'Space' || e.key.toLowerCase() === 'k') {
        e.preventDefault();
        togglePlayPause();
      } else if (e.key === 'ArrowLeft' || e.key.toLowerCase() === 'j') {
        e.preventDefault();
        seekBy(-10);
      } else if (e.key === 'ArrowRight' || e.key.toLowerCase() === 'l') {
        e.preventDefault();
        seekBy(10);
      } else if (e.key.toLowerCase() === 'f') {
        e.preventDefault();
        void toggleFullscreen();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [togglePlayPause, seekBy, toggleFullscreen]);

  const showPauseIcon = (wantsToPlay || isPlaying) && !hasEnded;
  const adminSourceLabel = isAdmin ? formatAdminDeliverySource(deliverySource) : null;

  return (
    <div className="page-container">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 12 }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
          <button
            type="button"
            className="btn btn-outline"
            onClick={() => {
              const el = videoRef.current;
              if (el) {
                persistProgress(el.currentTime, el.duration || durationSec, hasEnded);
              }
              onBack();
            }}
          >
            <ArrowLeft size={16} /> Back
          </button>
          <div>
            <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>{courseTitle}</div>
            <h1 style={{ margin: 0, fontSize: 19 }}>{lessonTitle}</h1>
          </div>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
          {media?.isOfflinePlayback && (
            <span className="pill pill-success">
              <ShieldCheck size={14} /> Encrypted Offline Playback
            </span>
          )}
          {adminSourceLabel && (
            <span className="pill pill-primary">Source: {adminSourceLabel}</span>
          )}
          {media?.playbackStatus === 'streamable' && uploadPercent !== null && (
            <span className="pill">Caching video ({uploadPercent}%)</span>
          )}
          <button type="button" className="btn btn-outline" onClick={() => onToggleBookmark(lessonId)}>
            {isBookmarked ? <BookmarkCheck size={16} color="var(--primary)" /> : <Bookmark size={16} />}
            {isBookmarked ? 'Bookmarked' : 'Bookmark'}
          </button>
          {offlineSupported && eligibility?.isAllowed && (!offlineItem || offlineItem.status !== 'ready') && (
            <button
              type="button"
              className="btn btn-secondary"
              onClick={() => onEnqueueDownload({ lessonId, courseId, courseTitle, lessonTitle })}
            >
              <Download size={15} /> Download Offline
            </button>
          )}
        </div>
      </div>

      <div ref={stageRef} className="player-stage">
        {proxyUrl && !loading && !preparingState && !errorMessage ? (
          <video
            ref={videoRef}
            src={proxyUrl}
            playsInline
            muted={isMuted}
            onLoadedMetadata={(e) => {
              const el = e.currentTarget;
              setDurationSec(Number.isFinite(el.duration) ? el.duration : 0);
              if (initialPositionMs > 1500 && (!el.duration || initialPositionMs / 1000 < el.duration - 2)) {
                el.currentTime = initialPositionMs / 1000;
              }
            }}
            onPlay={() => {
              setIsPlaying(true);
              setWantsToPlay(true);
              setHasEnded(false);
            }}
            onPause={() => {
              setIsPlaying(false);
              setWantsToPlay(false);
              const el = videoRef.current;
              if (el) persistProgress(el.currentTime, el.duration || durationSec, false);
            }}
            onWaiting={() => setIsBuffering(true)}
            onCanPlay={() => setIsBuffering(false)}
            onPlaying={() => {
              setIsBuffering(false);
              setIsPlaying(true);
              setWantsToPlay(true);
            }}
            onEnded={(e) => {
              setIsPlaying(false);
              setWantsToPlay(false);
              setHasEnded(true);
              persistProgress(e.currentTarget.duration || durationSec, e.currentTarget.duration || durationSec, true);
            }}
            onTimeUpdate={(e) => {
              const el = e.currentTarget;
              setCurrentTimeSec(el.currentTime);
              if (Math.abs(el.currentTime - lastSavedSecRef.current) >= 5) {
                lastSavedSecRef.current = el.currentTime;
                persistProgress(el.currentTime, el.duration || durationSec, false);
              }
            }}
            onError={() => {
              setErrorMessage('Video stream failed to decode or connection was interrupted.');
            }}
          />
        ) : null}

        {loading && (
          <div
            style={{
              position: 'absolute',
              inset: 0,
              display: 'grid',
              placeItems: 'center',
              color: '#fff',
              gap: 10
            }}
          >
            <div style={{ textAlign: 'center' }}>
              <Loader2 size={32} className="spin" />
              <div style={{ marginTop: 10, fontWeight: 600 }}>Authorizing secure lesson stream...</div>
            </div>
          </div>
        )}

        {preparingState && (
          <div
            style={{
              position: 'absolute',
              inset: 0,
              display: 'grid',
              placeItems: 'center',
              color: '#fff',
              padding: 24,
              textAlign: 'center'
            }}
          >
            <div style={{ maxWidth: 420 }}>
              <Loader2 size={32} />
              <h3 style={{ margin: '12px 0 8px' }}>{preparingState.message}</h3>
              {preparingState.progressPercent !== null && (
                <div className="progress-track" style={{ marginBottom: 10 }}>
                  <div className="progress-fill" style={{ width: `${preparingState.progressPercent}%` }} />
                </div>
              )}
              <div style={{ fontSize: 13, opacity: 0.85, marginBottom: 14 }}>
                Auto-checking again in {preparingState.retryAfterSeconds}s...
              </div>
              <button type="button" className="btn btn-primary" onClick={() => void authorize(true)}>
                <RefreshCw size={15} /> Check Now
              </button>
            </div>
          </div>
        )}

        {errorMessage && (
          <div
            style={{
              position: 'absolute',
              inset: 0,
              display: 'grid',
              placeItems: 'center',
              color: '#fff',
              padding: 24,
              textAlign: 'center'
            }}
          >
            <div style={{ maxWidth: 460 }}>
              <AlertTriangle size={34} color="#fbbf24" />
              <h3 style={{ margin: '10px 0 8px' }}>Playback Unavailable</h3>
              <p style={{ margin: '0 0 16px', opacity: 0.88, fontSize: 14 }}>{errorMessage}</p>
              <button type="button" className="btn btn-primary" onClick={() => void authorize(true)}>
                <RefreshCw size={15} /> Retry Playback
              </button>
            </div>
          </div>
        )}
      </div>

      {proxyUrl && !preparingState && !errorMessage && (
        <div className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <input
            type="range"
            aria-label="Seek video position"
            min={0}
            max={Math.max(1, durationSec)}
            step={0.5}
            value={Math.min(currentTimeSec, Math.max(1, durationSec))}
            onChange={(e) => {
              const target = Number(e.target.value);
              const el = videoRef.current;
              if (el) el.currentTime = target;
              setCurrentTimeSec(target);
            }}
            style={{ width: '100%', accentColor: 'var(--primary)', cursor: 'pointer' }}
          />

          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 10 }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              <button
                type="button"
                className="btn btn-outline"
                aria-label="Rewind 10 seconds"
                onClick={() => seekBy(-10)}
              >
                <RotateCcw size={16} /> 10s
              </button>

              <button
                type="button"
                className="btn btn-primary"
                aria-label={hasEnded ? 'Replay' : showPauseIcon ? 'Pause' : 'Play'}
                onClick={togglePlayPause}
                style={{ minWidth: 112 }}
              >
                {hasEnded ? (
                  <>
                    <RotateCcw size={17} /> Replay
                  </>
                ) : showPauseIcon ? (
                  <>
                    <Pause size={17} /> Pause
                  </>
                ) : (
                  <>
                    <Play size={17} /> Play
                  </>
                )}
              </button>

              <button
                type="button"
                className="btn btn-outline"
                aria-label="Forward 10 seconds"
                onClick={() => seekBy(10)}
              >
                10s <RotateCw size={16} />
              </button>

              {isBuffering && wantsToPlay && !isPlaying && (
                <span className="pill">Buffering...</span>
              )}
            </div>

            <div style={{ display: 'flex', alignItems: 'center', gap: 10, fontSize: 13.5 }}>
              <span style={{ fontWeight: 700, fontVariantNumeric: 'tabular-nums' }}>
                {formatDurationMs(currentTimeSec * 1000)} / {formatDurationMs(durationSec * 1000)}
              </span>

              <select
                aria-label="Playback speed"
                className="input"
                style={{ width: 'auto', minHeight: 36, padding: '4px 10px' }}
                value={playbackRate}
                onChange={(e) => {
                  const rate = Number(e.target.value);
                  setPlaybackRate(rate);
                  if (videoRef.current) videoRef.current.playbackRate = rate;
                }}
              >
                {[0.75, 1, 1.25, 1.5, 2].map((r) => (
                  <option key={r} value={r}>
                    {r}x
                  </option>
                ))}
              </select>

              <button
                type="button"
                className="btn btn-outline"
                aria-label={isMuted ? 'Unmute' : 'Mute'}
                onClick={() => setIsMuted((m) => !m)}
              >
                {isMuted ? <VolumeX size={16} /> : <Volume2 size={16} />}
              </button>

              <button
                type="button"
                className="btn btn-outline"
                aria-label={isFullscreen ? 'Exit fullscreen' : 'Fullscreen'}
                onClick={() => void toggleFullscreen()}
              >
                {isFullscreen ? <Minimize size={16} /> : <Maximize size={16} />}
              </button>
            </div>
          </div>
          <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
            Keyboard shortcuts: Space / K (Play/Pause) • J / Left (-10s) • L / Right (+10s) • F (Fullscreen)
          </div>
        </div>
      )}
    </div>
  );
};

function formatAdminDeliverySource(source: string | null): string | null {
  switch (source?.trim().toLowerCase()) {
    case 'telegram':
      return 'Telegram';
    case 'direct':
      return 'Direct';
    case 'origin':
      return 'Origin Stream';
    case 'offline_encrypted':
      return 'Encrypted Offline';
    default:
      return null;
  }
}
