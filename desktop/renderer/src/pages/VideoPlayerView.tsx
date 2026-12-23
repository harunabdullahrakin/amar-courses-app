import {
  AlertTriangle,
  ArrowLeft,
  Bookmark,
  BookmarkCheck,
  ChevronRight,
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
import type {
  NextLessonRef,
  OfflineDownloadItem,
  OfflineEligibility,
  PlaybackMedia
} from '../../../electron/types';
import { getBridge } from '../bridge';
import { LectureResources } from './LectureResources';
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
  onOpenNextLesson?: (next: NextLessonRef, courseTitle: string) => void;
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
  onOpenNextLesson,
  onBack
}) => {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const youtubeFrame = useRef<HTMLIFrameElement | null>(null);
  const unavailableYouTube = useRef(false);
  const switchedManually = useRef(false);
  const [secondFailed, setSecondFailed] = useState(false);
  const [embedAttempt, setEmbedAttempt] = useState(0);
  const [playlist, setPlaylist] = useState<NextLessonRef[]>([]);
  const [server, setServer] = useState<'checking' | 'amar' | 'youtube' | 'origin'>('checking');
  const [youtubeUrl, setYoutubeUrl] = useState<string | null>(null);
  const [youtubeFrameUrl, setYoutubeFrameUrl] = useState<string | null>(null);
  const usingYouTube = server === 'youtube';
  const usingAmarStream = server === 'amar' || server === 'origin';
  const [originAvailable, setOriginAvailable] = useState(false);
  const modeRef = useRef<'origin' | 'managed' | undefined>(undefined);
  const stageRef = useRef<HTMLDivElement | null>(null);
  const generationRef = useRef(0);
  const lastSavedSecRef = useRef(-1);
  const resumePositionMsRef = useRef(initialPositionMs);
  const userPausedRef = useRef(false);
  const autoStartAttemptedRef = useRef(false);
  const activeStreamUrlRef = useRef<string | null>(null);
  const activeProxyUrlRef = useRef<string | null>(null);

  const [displayTitle, setDisplayTitle] = useState(lessonTitle);
  const [nextLesson, setNextLesson] = useState<NextLessonRef | null>(null);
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
  const [autoplayBlocked, setAutoplayBlocked] = useState(false);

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
    async (preferOffline = true, silentRenewal = false) => {
      const gen = ++generationRef.current;
      if (!silentRenewal) {
        setLoading(true);
        setErrorMessage(null);
        setPreparingState(null);
        setAutoplayBlocked(false);
      }

      try {
        const result = await getBridge().authorizeLessonPlayback({
          lessonId,
          lessonTitle,
          courseTitle,
          generation: gen,
          preferOffline,
          mode: modeRef.current
        });
        if (generationRef.current !== gen) return;

        if (result.kind === 'ready') {
          const prevStreamUrl = activeStreamUrlRef.current;
          const nextStreamUrl = result.media.streamUrl;
          const isSameUpstreamUrl =
            Boolean(activeProxyUrlRef.current) &&
            Boolean(prevStreamUrl) &&
            prevStreamUrl === nextStreamUrl &&
            !result.media.isOfflinePlayback;

          activeStreamUrlRef.current = nextStreamUrl;

          if (!isSameUpstreamUrl) {
            if (videoRef.current && videoRef.current.currentTime > 1) {
              resumePositionMsRef.current = Math.round(videoRef.current.currentTime * 1000);
            }
            activeProxyUrlRef.current = result.proxyUrl;
            setProxyUrl(result.proxyUrl);
            autoStartAttemptedRef.current = false;
          }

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
        } else if (!silentRenewal) {
          if (result.kind === 'access_denied' || result.kind === 'session_expired') {
            unavailableYouTube.current = true;
            setYoutubeUrl(null);
            setServer('amar');
          }
          setErrorMessage(result.message);
          setLoading(false);
        }
      } catch (err) {
        if (generationRef.current === gen && !silentRenewal) {
          setErrorMessage(err instanceof Error ? err.message : 'Unable to start playback.');
          setLoading(false);
        }
      }
    },
    [lessonId, lessonTitle, courseTitle]
  );

  // Reset per-lesson refs & load lesson details (`next_lesson`) + saved position + stream authorization
  useEffect(() => {
    unavailableYouTube.current = false;
    switchedManually.current = false;
    setSecondFailed(false);
    setPlaylist([]);
    setServer('checking');
    setOriginAvailable(false);
    modeRef.current = undefined;
    setYoutubeUrl(null);
    setYoutubeFrameUrl(null);
    setDisplayTitle(lessonTitle);
    setNextLesson(null);
    setProxyUrl(null);
    setMedia(null);
    setHasEnded(false);
    setIsPlaying(false);
    setWantsToPlay(false);
    setAutoplayBlocked(false);
    setDurationSec(0);
    setCurrentTimeSec(Math.max(0, initialPositionMs / 1000));
    resumePositionMsRef.current = initialPositionMs;
    userPausedRef.current = false;
    autoStartAttemptedRef.current = false;
    activeStreamUrlRef.current = null;
    activeProxyUrlRef.current = null;
    lastSavedSecRef.current = -1;

    let cancelled = false;

    const loadSavedPositionIfNeeded = async () => {
      if (initialPositionMs > 0) return;
      try {
        const list = await getBridge().getContinueWatching();
        if (cancelled) return;
        const match = list.find((item) => item.lessonId === lessonId && !item.completed);
        if (match && match.positionMs > 1500) {
          resumePositionMsRef.current = match.positionMs;
          setCurrentTimeSec(match.positionMs / 1000);
          const el = videoRef.current;
          if (el && el.readyState >= 1 && el.currentTime < 1) {
            el.currentTime = match.positionMs / 1000;
          }
        }
      } catch {
        // Optional resume lookup
      }
    };

    void loadSavedPositionIfNeeded();
    void getBridge()
      .getLessonDetail(lessonId, courseId, 0)
      .then((detail) => {
        if (cancelled) return;
        if (detail.title) setDisplayTitle(detail.title);
        setNextLesson(detail.nextLesson ?? null);
        setPlaylist(detail.playlist ?? []);
      })
      .catch(() => {
        if (!cancelled) setNextLesson(null);
      });

    void authorize(true, false);
    void getBridge().getYouTubeEmbed(lessonId).then(async (url) => {
      const origin = !url && await getBridge().udvashOriginAvailable(lessonId).catch(() => false);
      if (cancelled || unavailableYouTube.current) return;
      if (url) setYoutubeUrl(url);
      if (origin) {
        setOriginAvailable(true);
        modeRef.current = 'origin';
        activeStreamUrlRef.current = null;
        void authorize(false, false);
      }
      setServer(url ? 'youtube' : origin ? 'origin' : 'amar');
    }).catch(() => {
      if (!cancelled) setServer('amar');
    });

    if (offlineSupported) {
      void getBridge()
        .checkLessonOfflineEligibility(lessonId)
        .then((elig) => {
          if (!cancelled) setEligibility(elig);
        })
        .catch(() => {});
    }

    return () => {
      cancelled = true;
      generationRef.current++;
    };
  }, [lessonId, courseId, lessonTitle, initialPositionMs, offlineSupported, authorize]);

  useEffect(() => {
    if (!usingYouTube || !youtubeUrl || secondFailed) {
      setYoutubeFrameUrl(null);
      return;
    }
    const url = new URL(youtubeUrl);
    url.searchParams.set('start', String(Math.floor(resumePositionMsRef.current / 1000)));
    const fail = () => {
      if (switchedManually.current) setSecondFailed(true);
      else setServer('amar');
    };
    const timeLimit = setTimeout(fail, 15_000);
    const onMessage = (event: MessageEvent) => {
      if (event.source !== youtubeFrame.current?.contentWindow || event.origin !== url.origin) return;
      const { type, seconds, duration, ended, paused } = event.data ?? {};
      if (type === 'ready') clearTimeout(timeLimit);
      if (type === 'failed') fail();
      if (type !== 'position' || !Number.isFinite(seconds) || !Number.isFinite(duration) ||
          seconds < 0 || duration <= 0 || seconds > duration) return;
      resumePositionMsRef.current = Math.round(seconds * 1000);
      setCurrentTimeSec(seconds);
      setDurationSec(duration);
      if (ended || paused || Math.abs(seconds - lastSavedSecRef.current) >= 5) {
        lastSavedSecRef.current = seconds;
        persistProgress(seconds, duration, ended === true);
      }
    };
    window.addEventListener('message', onMessage);
    setYoutubeFrameUrl(url.href);
    return () => {
      clearTimeout(timeLimit);
      window.removeEventListener('message', onMessage);
    };
  }, [usingYouTube, youtubeUrl, persistProgress, secondFailed, embedAttempt]);

  function selectServer(next: 'amar' | 'youtube' | 'origin') {
    if (next === server) return;
    switchedManually.current = true;
    setSecondFailed(false);
    const video = videoRef.current;
    if (video) {
      resumePositionMsRef.current = Math.round(video.currentTime * 1000);
      if (Number.isFinite(video.duration)) persistProgress(video.currentTime, video.duration, video.ended);
      video.pause();
    } else if (durationSec > 0) persistProgress(currentTimeSec, durationSec, false);
    autoStartAttemptedRef.current = false;
    userPausedRef.current = false;
    setServer(next);
    if (originAvailable) {
      modeRef.current = next === 'origin' ? 'origin' : 'managed';
      activeStreamUrlRef.current = null;
      setProxyUrl(null);
      void authorize(false, false);
    }
  }

  // 202 retry timer while server prepares stream
  useEffect(() => {
    if (!preparingState) return;
    const timer = setTimeout(() => {
      void authorize(true, false);
    }, Math.max(1, preparingState.retryAfterSeconds) * 1000);
    return () => clearTimeout(timer);
  }, [preparingState, authorize]);

  // Proactive playback grant renewal before expiresAt so seeking/streaming never stalls
  useEffect(() => {
    if (!media?.expiresAt || media.isOfflinePlayback) return;
    const expiresAtMs = Date.parse(media.expiresAt);
    if (!Number.isFinite(expiresAtMs)) return;
    const delayMs = Math.max(5000, expiresAtMs - Date.now() - 60_000);
    const timer = setTimeout(() => {
      void authorize(true, true);
    }, delayMs);
    return () => clearTimeout(timer);
  }, [media?.expiresAt, media?.isOfflinePlayback, authorize]);

  // Poll Telegram background upload status while streaming from origin (`streamable`) without interrupting playback
  useEffect(() => {
    if (!media?.mediaId || media.isOfflinePlayback || media.playbackStatus !== 'streamable') return;
    let cancelled = false;
    const interval = setInterval(async () => {
      const status = await getBridge().fetchMediaUploadStatus(media.mediaId!);
      if (cancelled || !status) return;
      if (status.uploadProgressPercent !== null) setUploadPercent(status.uploadProgressPercent);
      if (status.status === 'ready') {
        if (modeRef.current === 'origin') { clearInterval(interval); return; }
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

  const attemptAutoPlay = useCallback((el: HTMLVideoElement) => {
    if (autoStartAttemptedRef.current || userPausedRef.current) return;
    autoStartAttemptedRef.current = true;
    setWantsToPlay(true);
    void el
      .play()
      .then(() => {
        setAutoplayBlocked(false);
      })
      .catch(() => {
        setWantsToPlay(false);
        setAutoplayBlocked(true);
      });
  }, []);

  const togglePlayPause = useCallback(() => {
    const el = videoRef.current;
    if (!el) return;
    setAutoplayBlocked(false);
    if (hasEnded || (el.duration > 0 && el.currentTime >= el.duration - 0.35)) {
      userPausedRef.current = false;
      setHasEnded(false);
      setWantsToPlay(true);
      el.currentTime = 0;
      void el.play().catch(() => {
        setWantsToPlay(false);
        setAutoplayBlocked(true);
      });
      return;
    }
    if (wantsToPlay || !el.paused) {
      userPausedRef.current = true;
      setWantsToPlay(false);
      el.pause();
    } else {
      userPausedRef.current = false;
      setHasEnded(false);
      setWantsToPlay(true);
      void el.play().catch(() => {
        setWantsToPlay(false);
        setAutoplayBlocked(true);
      });
    }
  }, [hasEnded, wantsToPlay]);

  const seekBy = useCallback(
    (deltaSec: number) => {
      const el = videoRef.current;
      if (!el) return;
      const dur = Number.isFinite(el.duration) ? el.duration : durationSec;
      const target = Math.max(0, Math.min(dur || 0, el.currentTime + deltaSec));
      el.currentTime = target;
      setCurrentTimeSec(target);
      if (dur > 0 && target < dur - 0.5) setHasEnded(false);
    },
    [durationSec]
  );

  const toggleFullscreen = useCallback(async () => {
    const stage = stageRef.current;
    if (!stage) return;
    if (document.fullscreenElement) {
      await document.exitFullscreen();
    } else {
      await stage.requestFullscreen();
    }
  }, []);

  const openPlaylistLesson = useCallback((entry: NextLessonRef) => {
    if (entry.id === lessonId || !onOpenNextLesson) return;
    const el = videoRef.current;
    if (el) {
      const dur = Number.isFinite(el.duration) ? el.duration : durationSec;
      const completed = hasEnded || (dur > 0 && el.currentTime >= dur - 2);
      persistProgress(el.currentTime, dur, completed);
    } else if (durationSec > 0) {
      persistProgress(resumePositionMsRef.current / 1000, durationSec, hasEnded);
    }
    generationRef.current++;
    onOpenNextLesson(entry, courseTitle);
  }, [lessonId, onOpenNextLesson, durationSec, hasEnded, persistProgress, courseTitle]);
  const handleOpenNext = () => { if (nextLesson) openPlaylistLesson(nextLesson); };

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const tag = (e.target as HTMLElement | null)?.tagName;
      if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || tag === 'BUTTON' || usingYouTube) return;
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
  }, [togglePlayPause, seekBy, toggleFullscreen, usingYouTube]);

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
              } else if (durationSec > 0) {
                persistProgress(resumePositionMsRef.current / 1000, durationSec, hasEnded);
              }
              onBack();
            }}
          >
            <ArrowLeft size={16} /> Back
          </button>
          <div>
            <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>{courseTitle}</div>
            <h1 style={{ margin: 0, fontSize: 19 }}>{displayTitle}</h1>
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
              onClick={() => onEnqueueDownload({ lessonId, courseId, courseTitle, lessonTitle: displayTitle })}
            >
              <Download size={15} /> Download Offline
            </button>
          )}
          {nextLesson && onOpenNextLesson && (
            <button type="button" className="btn btn-primary" onClick={handleOpenNext}>
              Next class <ChevronRight size={15} />
            </button>
          )}
        </div>
      </div>

      <section ref={stageRef} className="lesson-player" aria-label="Lesson player">
      {server !== 'checking' && !media?.isOfflinePlayback && (
        <div className="player-source-bar" role="group" aria-label="Playback servers">
          {(youtubeUrl || originAvailable) && <button type="button" aria-pressed={usingYouTube || server === 'origin'} title={isAdmin ? (youtubeUrl ? 'YouTube' : 'Udvash') : undefined} onClick={() => selectServer(youtubeUrl ? 'youtube' : 'origin')}>Server 1</button>}
          <button type="button" aria-pressed={server === 'amar'} title={isAdmin ? 'AmarStudy media' : undefined} onClick={() => selectServer('amar')}>Server 2</button>
          {usingYouTube && !proxyUrl && preparingState && <span role="status">Preparing Server 2</span>}
        </div>
      )}

      <div className="player-stage">
        {usingYouTube && secondFailed && (
          <div className="player-source-error" role="alert">
            <p>Server 1 could not play this lesson.</p>
            <button type="button" className="btn btn-primary" onClick={() => { setSecondFailed(false); setEmbedAttempt((value) => value + 1); }}>Retry</button>
          </div>
        )}
        {usingYouTube && !secondFailed && youtubeFrameUrl && (
          <iframe className="player-youtube-frame" ref={youtubeFrame} src={youtubeFrameUrl}
            title="Server 1 lesson player" allow="autoplay; encrypted-media; fullscreen; picture-in-picture" allowFullScreen />
        )}
        {usingAmarStream && proxyUrl && !loading && !preparingState && !errorMessage ? (
          <video
            ref={videoRef}
            src={proxyUrl}
            playsInline
            muted={isMuted}
            onLoadedMetadata={(e) => {
              const el = e.currentTarget;
              setDurationSec(Number.isFinite(el.duration) ? el.duration : 0);
              const resumeMs = resumePositionMsRef.current;
              if (resumeMs > 1500 && (!el.duration || resumeMs / 1000 < el.duration - 2)) {
                el.currentTime = resumeMs / 1000;
              }
              el.playbackRate = playbackRate;
              attemptAutoPlay(el);
            }}
            onPlay={() => {
              setIsPlaying(true);
              setWantsToPlay(true);
              setHasEnded(false);
              setAutoplayBlocked(false);
            }}
            onPause={() => {
              setIsPlaying(false);
              setWantsToPlay(false);
              const el = videoRef.current;
              if (el) persistProgress(el.currentTime, el.duration || durationSec, false);
            }}
            onWaiting={() => setIsBuffering(true)}
            onCanPlay={(e) => {
              setIsBuffering(false);
              attemptAutoPlay(e.currentTarget);
            }}
            onPlaying={() => {
              setIsBuffering(false);
              setIsPlaying(true);
              setWantsToPlay(true);
              setAutoplayBlocked(false);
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

        {usingAmarStream && autoplayBlocked && proxyUrl && !loading && !preparingState && !errorMessage && !isPlaying && (
          <div
            style={{
              position: 'absolute',
              inset: 0,
              display: 'grid',
              placeItems: 'center',
              background: 'rgba(0,0,0,0.45)',
              color: '#fff',
              padding: 24,
              textAlign: 'center'
            }}
          >
            <button type="button" className="btn btn-primary" style={{ padding: '12px 22px', fontSize: 15 }} onClick={togglePlayPause}>
              <Play size={18} /> Play Video
            </button>
          </div>
        )}

        {(server === 'checking' || (usingAmarStream && loading)) && (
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

        {usingAmarStream && preparingState && (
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
              <Loader2 size={32} className="spin" />
              <h3 style={{ margin: '12px 0 8px' }}>{preparingState.message}</h3>
              {preparingState.progressPercent !== null && (
                <div className="progress-track" style={{ marginBottom: 10 }}>
                  <div className="progress-fill" style={{ width: `${preparingState.progressPercent}%` }} />
                </div>
              )}
              <div style={{ fontSize: 13, opacity: 0.85, marginBottom: 14 }}>
                Auto-checking again in {preparingState.retryAfterSeconds}s...
              </div>
              <button type="button" className="btn btn-primary" onClick={() => void authorize(true, false)}>
                <RefreshCw size={15} /> Check Now
              </button>
            </div>
          </div>
        )}

        {usingAmarStream && errorMessage && (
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
              <button type="button" className="btn btn-primary" onClick={() => void authorize(true, false)}>
                <RefreshCw size={15} /> Retry Playback
              </button>
            </div>
          </div>
        )}
      </div>

      {usingAmarStream && proxyUrl && !preparingState && !errorMessage && (
        <div className="card player-transport">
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
            <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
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

              {nextLesson && onOpenNextLesson && (
                <button type="button" className="btn btn-secondary" onClick={handleOpenNext}>
                  Next class: {nextLesson.title} <ChevronRight size={15} />
                </button>
              )}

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
      </section>
      {!media?.isOfflinePlayback && <LectureResources lessonId={lessonId} />}
      {playlist.length > 1 && onOpenNextLesson && (
        <section className="card lesson-playlist" aria-label="Playlist">
          <h2>Playlist</h2>
          {playlist.map((entry, index) => (
            <button key={entry.id} type="button" className="btn btn-outline" aria-current={entry.id === lessonId}
              disabled={entry.id === lessonId} onClick={() => openPlaylistLesson(entry)}>{index + 1}. {entry.title}</button>
          ))}
        </section>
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
    case 'local':
      return 'Local';
    case 'offline_encrypted':
      return 'Encrypted Offline';
    default:
      return null;
  }
}
