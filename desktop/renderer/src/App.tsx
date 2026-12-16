import {
  Bookmark,
  BookOpen,
  ClipboardCheck,
  Download,
  GraduationCap,
  HardDriveDownload,
  Home,
  LogIn,
  Moon,
  Settings,
  Sparkles,
  Sun
} from 'lucide-react';
import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type {
  AppLanguage,
  AppThemeMode,
  AuthSessionSnapshot,
  CatalogStructure,
  Course,
  DesktopConfigSummary,
  EnrolledCourse,
  GitHubUpdateInfo,
  LessonBookmark,
  OfflineDownloadItem,
  ProviderCategory,
  ServerHealthStatus,
  UserPreferences,
  VideoLesson,
  WatchProgress
} from '../../electron/types';
import { getBridge } from './bridge';
import { getStrings } from './i18n/strings';
import { AiTutorView } from './pages/AiTutorView';
import { CatalogView, UNASSIGNED_PROVIDER_SLUG } from './pages/CatalogView';
import { CourseDetailView } from './pages/CourseDetailView';
import { DownloadsView } from './pages/DownloadsView';
import { HomeView } from './pages/HomeView';
import { LoginView } from './pages/LoginView';
import { McqPracticeView } from './pages/McqPracticeView';
import { SavedView } from './pages/SavedView';
import { SettingsView } from './pages/SettingsView';
import { VideoPlayerView } from './pages/VideoPlayerView';

type ActiveTab = 'home' | 'catalog' | 'my_courses' | 'saved' | 'mcq' | 'downloads' | 'tutor' | 'settings';

interface PlayerRoute {
  lessonId: number;
  courseId: number;
  lessonTitle: string;
  courseTitle: string;
  initialPositionMs: number;
}

export const App: React.FC = () => {
  const bridge = getBridge();

  const [config, setConfig] = useState<DesktopConfigSummary | null>(null);
  const [session, setSession] = useState<AuthSessionSnapshot>({
    token: null,
    expiresAt: null,
    user: null,
    isGuest: false
  });
  const [prefs, setPrefs] = useState<UserPreferences>({ themeMode: 'system', language: 'en' });
  const [systemDark, setSystemDark] = useState(
    () => window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false
  );

  const [booting, setBooting] = useState(true);
  const [authBusy, setAuthBusy] = useState(false);
  const [authError, setAuthError] = useState<string | null>(null);

  const [activeTab, setActiveTab] = useState<ActiveTab>('home');
  const [selectedCourseId, setSelectedCourseId] = useState<number | null>(null);
  const [playerRoute, setPlayerRoute] = useState<PlayerRoute | null>(null);

  const [searchQuery, setSearchQuery] = useState('');
  const [providers, setProviders] = useState<ProviderCategory[]>([]);
  const [unassignedCourses, setUnassignedCourses] = useState<Course[]>([]);
  const [isOfflineCatalog, setIsOfflineCatalog] = useState(false);
  const [selectedProviderSlug, setSelectedProviderSlug] = useState<string | null>(null);
  const [publicCourses, setPublicCourses] = useState<Course[]>([]);
  const [enrolledCourses, setEnrolledCourses] = useState<EnrolledCourse[]>([]);
  const [continueWatching, setContinueWatching] = useState<WatchProgress[]>([]);
  const [favoriteCourseIds, setFavoriteCourseIds] = useState<number[]>([]);
  const [bookmarks, setBookmarks] = useState<LessonBookmark[]>([]);
  const [downloads, setDownloads] = useState<OfflineDownloadItem[]>([]);
  const [downloadsTotalBytes, setDownloadsTotalBytes] = useState(0);
  const [loadingFeed, setLoadingFeed] = useState(false);

  const [healthStatus, setHealthStatus] = useState<ServerHealthStatus | null>(null);
  const [updateInfo, setUpdateInfo] = useState<GitHubUpdateInfo | null>(null);
  const [showUpdatePrompt, setShowUpdatePrompt] = useState(false);
  const [toastMessage, setToastMessage] = useState<string | null>(null);
  const initialFeedLoadedRef = useRef(false);

  const showToast = useCallback((msg: string) => {
    setToastMessage(msg);
    setTimeout(() => {
      setToastMessage((curr) => (curr === msg ? null : curr));
    }, 4500);
  }, []);

  // Watch OS color scheme changes when themeMode === 'system'
  useEffect(() => {
    const mq = window.matchMedia?.('(prefers-color-scheme: dark)');
    if (!mq) return;
    const listener = (e: MediaQueryListEvent) => setSystemDark(e.matches);
    mq.addEventListener('change', listener);
    return () => mq.removeEventListener('change', listener);
  }, []);

  const effectiveDark = prefs.themeMode === 'dark' || (prefs.themeMode === 'system' && systemDark);
  useEffect(() => {
    document.documentElement.setAttribute('data-theme', effectiveDark ? 'dark' : 'light');
  }, [effectiveDark]);

  const applyCatalogStructure = useCallback((structure: CatalogStructure) => {
    setProviders(structure.providers);
    setUnassignedCourses(structure.unassignedCourses);
    setIsOfflineCatalog(structure.isFromOfflineCache);
    const seen = new Set<number>();
    const combined: Course[] = [];
    for (const p of structure.providers) {
      for (const c of p.courses ?? []) {
        if (!seen.has(c.id)) {
          seen.add(c.id);
          combined.push(c);
        }
      }
    }
    for (const c of structure.unassignedCourses) {
      if (!seen.has(c.id)) {
        seen.add(c.id);
        combined.push(c);
      }
    }
    setPublicCourses(combined);
  }, []);

  const loadAccountAndCatalog = useCallback(
    async (isLoggedIn: boolean) => {
      setLoadingFeed(true);
      try {
        const [catalogRes, favList, cwList, dlState] = await Promise.all([
          bridge.getCatalogStructure().catch((): CatalogStructure => ({
            providers: [],
            unassignedCourses: [],
            isFromOfflineCache: true
          })),
          bridge.getFavoriteCourseIds().catch(() => []),
          bridge.getContinueWatching().catch(() => []),
          bridge.getOfflineDownloads().catch(() => ({ items: [], totalBytes: 0 }))
        ]);
        applyCatalogStructure(catalogRes);
        setFavoriteCourseIds(favList);
        setContinueWatching(cwList);
        setDownloads(dlState.items);
        setDownloadsTotalBytes(dlState.totalBytes);

        if (isLoggedIn) {
          const [myList, bmList] = await Promise.all([
            bridge.getMyCourses().catch(() => []),
            bridge.getLessonBookmarks().catch(() => [])
          ]);
          setEnrolledCourses(myList);
          setBookmarks(bmList);
        } else {
          setEnrolledCourses([]);
          setBookmarks([]);
        }
      } finally {
        initialFeedLoadedRef.current = true;
        setLoadingFeed(false);
      }
    },
    [applyCatalogStructure, bridge]
  );

  useEffect(() => {
    let mounted = true;
    Promise.all([bridge.getConfigSummary(), bridge.getSession(), bridge.getPreferences()])
      .then(([cfg, sess, prefState]) => {
        if (!mounted) return;
        setConfig(cfg);
        setSession(sess);
        setPrefs(prefState);
        if (sess.user || sess.isGuest) {
          void loadAccountAndCatalog(Boolean(sess.user));
        }
        // Check GitHub Releases silently on launch
        void bridge
          .checkGitHubUpdates()
          .then((info) => {
            if (!mounted) return;
            setUpdateInfo(info);
            if (info.hasUpdate) setShowUpdatePrompt(true);
          })
          .catch(() => {});
      })
      .finally(() => {
        if (mounted) setBooting(false);
      });

    const offSession = bridge.onSessionChanged((nextSess) => {
      setSession(nextSess);
      if (nextSess.user || nextSess.isGuest) {
        void loadAccountAndCatalog(Boolean(nextSess.user));
      } else {
        setSelectedCourseId(null);
        setPlayerRoute(null);
        setEnrolledCourses([]);
        setBookmarks([]);
      }
    });

    const offDownloads = bridge.onDownloadsChanged((payload) => {
      setDownloads(payload.items);
      setDownloadsTotalBytes(payload.totalBytes);
    });

    return () => {
      mounted = false;
      offSession();
      offDownloads();
    };
  }, [bridge, loadAccountAndCatalog]);

  // Refresh catalog and account views when switching top-level catalog tabs
  useEffect(() => {
    if (!initialFeedLoadedRef.current) return;
    if (!session.user && !session.isGuest) return;
    if (selectedCourseId !== null || playerRoute !== null) return;
    if (activeTab === 'home' || activeTab === 'catalog' || activeTab === 'my_courses' || activeTab === 'saved') {
      void loadAccountAndCatalog(Boolean(session.user));
    }
  }, [activeTab, selectedCourseId, playerRoute, session.user, session.isGuest, loadAccountAndCatalog]);

  const strings = getStrings(prefs.language);
  const isAuthenticated = Boolean(session.user);
  const showShell = Boolean(session.user || session.isGuest);

  const bookmarkedLessonIds = useMemo(() => new Set(bookmarks.map((b) => b.lessonId)), [bookmarks]);
  const downloadsByLessonId = useMemo(() => {
    const map = new Map<number, OfflineDownloadItem>();
    for (const d of downloads) map.set(d.lessonId, d);
    return map;
  }, [downloads]);
  const favoriteCourses = useMemo(
    () => publicCourses.filter((c) => favoriteCourseIds.includes(c.id)),
    [publicCourses, favoriteCourseIds]
  );

  const providerCourses = useMemo(() => {
    if (!selectedProviderSlug) return null;
    if (selectedProviderSlug === UNASSIGNED_PROVIDER_SLUG) return unassignedCourses;
    const provider = providers.find((p) => p.slug === selectedProviderSlug);
    if (provider?.courses && provider.courses.length > 0) return provider.courses;
    return publicCourses.filter((c) => c.providerSlug === selectedProviderSlug);
  }, [selectedProviderSlug, providers, unassignedCourses, publicCourses]);

  const handleSelectProvider = (slug: string | null) => {
    setSelectedProviderSlug(slug);
    setSelectedCourseId(null);
    setPlayerRoute(null);
    setActiveTab('catalog');
  };

  const handleToggleFavorite = async (courseId: number) => {
    const updated = await bridge.toggleFavoriteCourse(courseId);
    setFavoriteCourseIds(updated);
  };

  const handleToggleBookmark = async (lessonId: number) => {
    if (!isAuthenticated) {
      showToast('Sign in with Google to sync lesson bookmarks.');
      return;
    }
    try {
      const updated = bookmarkedLessonIds.has(lessonId)
        ? await bridge.removeLessonBookmark(lessonId)
        : await bridge.addLessonBookmark(lessonId);
      setBookmarks(updated);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Unable to update bookmark.');
    }
  };

  const handleEnqueueDownload = async (params: {
    lessonId: number;
    courseId: number;
    courseTitle: string;
    lessonTitle: string;
  }) => {
    try {
      await bridge.enqueueOfflineDownload(params);
      showToast(`Queued offline download: ${params.lessonTitle}`);
    } catch (err) {
      showToast(err instanceof Error ? err.message : 'Unable to start download.');
    }
  };

  if (booting) {
    return (
      <div style={{ height: '100vh', display: 'grid', placeItems: 'center' }}>
        <div className="card">Loading AmarStudy Desktop...</div>
      </div>
    );
  }

  if (!showShell) {
    return (
      <LoginView
        strings={strings}
        config={config}
        busy={authBusy}
        errorMessage={authError}
        onGoogleSignIn={async () => {
          setAuthBusy(true);
          setAuthError(null);
          try {
            const next = await bridge.signInWithGooglePkce();
            setSession(next);
          } catch (err) {
            setAuthError(err instanceof Error ? err.message : 'Google Sign-In failed.');
          } finally {
            setAuthBusy(false);
          }
        }}
        onGuestBrowse={async () => {
          setAuthBusy(true);
          setAuthError(null);
          try {
            const next = await bridge.continueAsGuest();
            setSession(next);
          } finally {
            setAuthBusy(false);
          }
        }}
      />
    );
  }

  const activeDownloadsCount = downloads.filter(
    (d) => d.status === 'queued' || d.status === 'downloading' || d.status === 'verifying'
  ).length;

  const navItems: Array<{ id: ActiveTab; label: string; icon: React.ReactNode; badge?: number }> = [
    { id: 'home', label: strings.navHome, icon: <Home size={18} /> },
    { id: 'catalog', label: strings.navCatalog, icon: <BookOpen size={18} /> },
    { id: 'my_courses', label: strings.navMyCourses, icon: <GraduationCap size={18} /> },
    { id: 'saved', label: strings.navSaved, icon: <Bookmark size={18} /> },
    { id: 'mcq', label: strings.navMcq, icon: <ClipboardCheck size={18} /> },
    {
      id: 'downloads',
      label: strings.navDownloads,
      icon: <HardDriveDownload size={18} />,
      badge: activeDownloadsCount > 0 ? activeDownloadsCount : undefined
    },
    { id: 'tutor', label: strings.navAiTutor, icon: <Sparkles size={18} /> },
    { id: 'settings', label: strings.navSettings, icon: <Settings size={18} /> }
  ];

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand-row">
          <img src="./assets/logo.png" alt="AmarStudy Logo" />
          <div className="sidebar-label">
            <div className="brand-title">{strings.appName}</div>
            <div style={{ fontSize: 11, color: 'var(--text-muted)' }}>
              {config?.isStaging ? 'Staging' : 'Production'}
            </div>
          </div>
        </div>

        <nav className="nav-list">
          {navItems.map((item) => (
            <button
              key={item.id}
              type="button"
              className={`nav-item ${!playerRoute && selectedCourseId === null && activeTab === item.id ? 'active' : ''}`}
              onClick={() => {
                setPlayerRoute(null);
                setSelectedCourseId(null);
                setActiveTab(item.id);
              }}
            >
              {item.icon}
              <span className="sidebar-label">{item.label}</span>
              {item.badge !== undefined && <span className="nav-badge">{item.badge}</span>}
            </button>
          ))}
        </nav>

        <button
          type="button"
          className="nav-item"
          onClick={async () => {
            const nextMode: AppThemeMode = effectiveDark ? 'light' : 'dark';
            const updated = await bridge.setThemeMode(nextMode);
            setPrefs(updated);
          }}
        >
          {effectiveDark ? <Sun size={18} /> : <Moon size={18} />}
          <span className="sidebar-label">{effectiveDark ? 'Light Theme' : 'Dark Theme'}</span>
        </button>
      </aside>

      <div className="main-column">
        <header className="topbar">
          <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
            {session.isGuest && !session.user ? (
              <span className="pill pill-warning">{strings.guestBanner}</span>
            ) : (
              <span style={{ fontSize: 13.5, fontWeight: 700 }}>
                {session.user?.name} {session.user?.isAdmin ? '• Admin' : ''}
              </span>
            )}
          </div>

          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            {session.isGuest && !session.user && (
              <button
                type="button"
                className="btn btn-primary"
                onClick={async () => {
                  try {
                    await bridge.signInWithGooglePkce();
                  } catch (err) {
                    showToast(err instanceof Error ? err.message : 'Google Sign-In failed.');
                  }
                }}
              >
                <LogIn size={15} /> {strings.signInWithGoogle}
              </button>
            )}
            <button
              type="button"
              className="btn btn-outline"
              onClick={async () => {
                const nextLang: AppLanguage = prefs.language === 'en' ? 'bn' : 'en';
                const updated = await bridge.setLanguage(nextLang);
                setPrefs(updated);
              }}
            >
              {prefs.language === 'en' ? 'বাংলা' : 'EN'}
            </button>
          </div>
        </header>

        <main className="main-scroll">
          {playerRoute && (
            <VideoPlayerView
              lessonId={playerRoute.lessonId}
              courseId={playerRoute.courseId}
              lessonTitle={playerRoute.lessonTitle}
              courseTitle={playerRoute.courseTitle}
              initialPositionMs={playerRoute.initialPositionMs}
              isAdmin={Boolean(session.user?.isAdmin)}
              isBookmarked={bookmarkedLessonIds.has(playerRoute.lessonId)}
              offlineItem={downloadsByLessonId.get(playerRoute.lessonId) ?? null}
              offlineSupported={Boolean(config?.secureStorage.available)}
              onToggleBookmark={(id) => void handleToggleBookmark(id)}
              onEnqueueDownload={(params) => void handleEnqueueDownload(params)}
              onOpenNextLesson={(next, nextCourseTitle) =>
                setPlayerRoute({
                  lessonId: next.id,
                  courseId: next.courseId ?? playerRoute.courseId,
                  lessonTitle: next.title,
                  courseTitle: nextCourseTitle,
                  initialPositionMs: 0
                })
              }
              onBack={() => {
                setPlayerRoute(null);
                void bridge.getContinueWatching().then(setContinueWatching).catch(() => {});
              }}
            />
          )}

          {selectedCourseId !== null && (
            <div style={playerRoute ? { display: 'none' } : undefined} aria-hidden={Boolean(playerRoute)}>
              <CourseDetailView
                courseId={selectedCourseId}
                fallbackCourse={publicCourses.find((c) => c.id === selectedCourseId) ?? null}
                enrolledCourse={enrolledCourses.find((c) => c.id === selectedCourseId) ?? null}
                strings={strings}
                isFavorite={favoriteCourseIds.includes(selectedCourseId)}
                bookmarkedLessonIds={bookmarkedLessonIds}
                downloadsByLessonId={downloadsByLessonId}
                offlineSupported={Boolean(config?.secureStorage.available)}
                offlineDisabledReason={config?.secureStorage.reason ?? null}
                onToggleFavorite={(id) => void handleToggleFavorite(id)}
                onToggleBookmark={(id) => void handleToggleBookmark(id)}
                onBack={() => setSelectedCourseId(null)}
                onPlayLesson={(lesson: VideoLesson, courseTitle: string) =>
                  setPlayerRoute({
                    lessonId: lesson.id,
                    courseId: lesson.courseId,
                    lessonTitle: lesson.title,
                    courseTitle,
                    initialPositionMs: 0
                  })
                }
                onEnqueueDownload={(lesson: VideoLesson, courseTitle: string) =>
                  void handleEnqueueDownload({
                    lessonId: lesson.id,
                    courseId: lesson.courseId,
                    courseTitle,
                    lessonTitle: lesson.title
                  })
                }
              />
            </div>
          )}

          {!playerRoute && selectedCourseId === null && (
            activeTab === 'home' ? (
            <HomeView
              strings={strings}
              language={prefs.language}
              user={session.user}
              searchQuery={searchQuery}
              onSearchChange={setSearchQuery}
              providers={providers}
              unassignedCourses={unassignedCourses}
              isOfflineCatalog={isOfflineCatalog}
              enrolledCourses={enrolledCourses}
              publicCourses={publicCourses}
              continueWatching={continueWatching}
              loading={loadingFeed}
              onRefreshCatalog={() => void loadAccountAndCatalog(Boolean(session.user))}
              onOpenCourse={(id) => setSelectedCourseId(id)}
              onOpenProvider={(slug) => handleSelectProvider(slug)}
              onResumeWatch={(item) => {
                if (!item.lessonId) return;
                setPlayerRoute({
                  lessonId: item.lessonId,
                  courseId: item.courseId,
                  lessonTitle: item.lessonTitle,
                  courseTitle: item.courseTitle,
                  initialPositionMs: item.positionMs
                });
              }}
              onNavigateTab={(tab) => setActiveTab(tab)}
            />
          ) : activeTab === 'catalog' || activeTab === 'my_courses' ? (
            <CatalogView
              mode={activeTab}
              strings={strings}
              language={prefs.language}
              providers={providers}
              unassignedCourses={unassignedCourses}
              isOfflineCatalog={isOfflineCatalog}
              loading={loadingFeed}
              selectedProviderSlug={selectedProviderSlug}
              onSelectProvider={(slug) => handleSelectProvider(slug)}
              onRefreshCatalog={() => void loadAccountAndCatalog(Boolean(session.user))}
              publicCourses={publicCourses}
              providerCourses={providerCourses}
              enrolledCourses={enrolledCourses}
              searchQuery={searchQuery}
              onSearchChange={setSearchQuery}
              onOpenCourse={(id) => setSelectedCourseId(id)}
            />
          ) : activeTab === 'saved' ? (
            <SavedView
              strings={strings}
              bookmarks={bookmarks}
              favoriteCourses={favoriteCourses}
              onRemoveBookmark={(id) => void handleToggleBookmark(id)}
              onToggleFavoriteCourse={(id) => void handleToggleFavorite(id)}
              onOpenCourse={(id) => setSelectedCourseId(id)}
              onPlayBookmarkedLesson={(bm) =>
                setPlayerRoute({
                  lessonId: bm.lessonId,
                  courseId: bm.courseId ?? 0,
                  lessonTitle: bm.lessonTitle,
                  courseTitle: bm.courseTitle,
                  initialPositionMs: 0
                })
              }
            />
          ) : activeTab === 'mcq' ? (
            <McqPracticeView strings={strings} isAuthenticated={isAuthenticated} />
          ) : activeTab === 'downloads' ? (
            <DownloadsView
              strings={strings}
              isAuthenticated={isAuthenticated}
              secureStorage={config?.secureStorage ?? null}
              items={downloads}
              totalStorageBytes={downloadsTotalBytes}
              onPlayOffline={(item) =>
                setPlayerRoute({
                  lessonId: item.lessonId,
                  courseId: item.courseId,
                  lessonTitle: item.lessonTitle,
                  courseTitle: item.courseTitle,
                  initialPositionMs: 0
                })
              }
              onPause={(id) => void bridge.pauseOfflineDownload(id)}
              onResume={(id) => void bridge.resumeOfflineDownload(id)}
              onDelete={(id) => void bridge.deleteOfflineDownload(id)}
              onRecheckAll={() =>
                void bridge
                  .recheckOfflineGrants()
                  .then(() => showToast('Offline access rechecked with server.'))
              }
            />
          ) : activeTab === 'tutor' ? (
            <AiTutorView
              strings={strings}
              aiTutorConfigured={Boolean(config?.aiTutorConfigured)}
              courses={publicCourses}
            />
          ) : (
            <SettingsView
              strings={strings}
              user={session.user}
              config={config}
              prefs={prefs}
              healthStatus={healthStatus}
              updateInfo={updateInfo}
              onChangeTheme={(mode) => void bridge.setThemeMode(mode).then(setPrefs)}
              onChangeLanguage={(lang) => void bridge.setLanguage(lang).then(setPrefs)}
              onCheckHealth={async () => {
                const res = await bridge.checkServerHealth();
                setHealthStatus(res);
              }}
              onCheckUpdates={async () => {
                const res = await bridge.checkGitHubUpdates();
                setUpdateInfo(res);
                if (res.hasUpdate) setShowUpdatePrompt(true);
              }}
              onRefreshProfile={async () => {
                const updated = await bridge.refreshUserProfile();
                setSession(updated);
                showToast('Student profile refreshed.');
              }}
              onLogout={async () => {
                await bridge.logout();
                setSelectedCourseId(null);
                setPlayerRoute(null);
                setActiveTab('home');
              }}
            />
          ))}
        </main>
      </div>

      {toastMessage && (
        <div
          style={{
            position: 'fixed',
            bottom: 20,
            right: 24,
            background: 'var(--text)',
            color: 'var(--bg)',
            padding: '10px 16px',
            borderRadius: 12,
            fontWeight: 600,
            fontSize: 13.5,
            boxShadow: 'var(--shadow)',
            zIndex: 70
          }}
        >
          {toastMessage}
        </div>
      )}

      {showUpdatePrompt && updateInfo?.hasUpdate && (
        <div className="modal-backdrop" onClick={() => setShowUpdatePrompt(false)}>
          <div className="modal-panel" style={{ maxWidth: 480 }} onClick={(e) => e.stopPropagation()}>
            <h3 style={{ marginTop: 0 }}>New Desktop Update Available (v{updateInfo.latestVersion})</h3>
            <p style={{ color: 'var(--text-muted)', lineHeight: 1.6 }}>
              {updateInfo.notes || 'A newer AmarStudy Desktop release is available on GitHub Releases.'}
            </p>
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10 }}>
              <button type="button" className="btn btn-outline" onClick={() => setShowUpdatePrompt(false)}>
                Later
              </button>
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => {
                  void bridge.openExternalReleaseUrl(updateInfo.installerUrl || updateInfo.releaseUrl);
                  setShowUpdatePrompt(false);
                }}
              >
                <Download size={15} /> {updateInfo.installerName ? `Download ${updateInfo.installerName}` : 'Open Release'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
