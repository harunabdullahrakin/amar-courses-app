import { app, BrowserWindow, dialog, ipcMain, safeStorage, shell } from 'electron';
import path from 'node:path';
import { URL } from 'node:url';
import { loadRuntimeConfig } from './config';
import { LocalPrefsStore } from './localPrefsStore';
import { type ActiveStreamGrant, MediaProxyServer } from './mediaProxyServer';
import { signInWithGooglePkce } from './oauthPkce';
import { DesktopOfflineDownloadManager } from './offlineDownloadManager';
import { SecureKeyStore } from './secureStore';
import type {
  AppLanguage,
  AppThemeMode,
  AuthSessionSnapshot,
  DesktopConfigSummary,
  PlaybackResult,
  TutorPromptMode,
  User,
  WatchProgress
} from './types';
import { WorkerApiClient } from './workerApiClient';

const tutorLiveUrl = 'https://app.scholar.zone.id/tutor/live';
let tutorWindow: BrowserWindow | null = null;

const GUEST_ACCOUNT_KEY = '__guest__';

let mainWindow: BrowserWindow | null = null;
const activeStreams = new Map<number, ActiveStreamGrant>();

function sanitizeSessionSnapshot(raw: AuthSessionSnapshot | null): AuthSessionSnapshot {
  if (!raw) return { token: null, expiresAt: null, user: null, isGuest: false };
  return {
    token: null, // Never expose raw Worker session bearer to renderer DOM/JS
    expiresAt: raw.expiresAt,
    user: raw.user,
    isGuest: raw.isGuest
  };
}

function accountStorageKey(session: AuthSessionSnapshot): string {
  return session.user?.id ? `user_${session.user.id}` : GUEST_ACCOUNT_KEY;
}

function resolveUserIconPath(): string {
  const packaged = path.join(process.resourcesPath || '', 'assets', 'icon.png');
  const devPath = path.join(__dirname, '..', 'assets', 'icon.png');
  return app.isPackaged ? packaged : devPath;
}

async function createDesktopRuntime(): Promise<{
  createWindow: () => Promise<void>;
  shutdown: () => Promise<void>;
}> {
  const config = loadRuntimeConfig(process.env);
  const userDataDir = app.getPath('userData');
  const vaultDir = path.join(userDataDir, 'vault');
  const offlineDir = path.join(userDataDir, 'offline_media');
  const prefsDir = path.join(userDataDir, 'preferences');

  const secureStore = new SecureKeyStore(vaultDir, safeStorage, process.platform);
  const prefsStore = new LocalPrefsStore(prefsDir);

  let currentSession: AuthSessionSnapshot = {
    token: null,
    expiresAt: null,
    user: null,
    isGuest: false
  };

  // Restore encrypted session if OS credential storage is available
  const restoredJson = secureStore.loadSessionJson();
  if (restoredJson) {
    try {
      const parsed = JSON.parse(restoredJson) as {
        token?: string | null;
        expiresAt?: string | null;
        user?: User | null;
      };
      if (parsed.token && parsed.user) {
        currentSession = {
          token: parsed.token,
          expiresAt: parsed.expiresAt ?? null,
          user: parsed.user,
          isGuest: false
        };
      }
    } catch {
      secureStore.clearSession();
    }
  }

  const broadcastSession = () => {
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.webContents.send('auth:sessionChanged', sanitizeSessionSnapshot(currentSession));
    }
  };

  const apiClient = new WorkerApiClient(config, {
    onSessionExpired: () => {
      if (!currentSession.token) return;
      currentSession = { token: null, expiresAt: null, user: null, isGuest: false };
      apiClient.setSessionToken(null);
      secureStore.clearSession();
      activeStreams.clear();
      offlineManager.setActiveAccount(null);
      broadcastSession();
    }
  });
  apiClient.setSessionToken(currentSession.token);

  const offlineManager = new DesktopOfflineDownloadManager({
    storageDir: offlineDir,
    apiClient,
    secureStore,
    mediaHost: config.mediaHost
  });
  offlineManager.setActiveAccount(currentSession.user?.id || null);

  offlineManager.on('changed', (items) => {
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.webContents.send('offline:downloadsChanged', {
        items,
        totalBytes: offlineManager.getTotalStorageUsedBytes()
      });
    }
  });

  const mediaProxy = new MediaProxyServer({
    getOfflineManager: () => offlineManager,
    getActiveStream: (lessonId) => activeStreams.get(lessonId) ?? null,
    renewActiveStream: async (lessonId) => {
      const existing = activeStreams.get(lessonId);
      const auth = await apiClient.requestLessonPlayback(
        lessonId,
        existing ? `Lesson #${lessonId}` : `Lesson #${lessonId}`,
        '',
        Date.now(),
        existing?.mode
      );
      if (auth.kind !== 'ready') return null;
      const grant: ActiveStreamGrant = {
        lessonId,
        streamUrl: auth.media.streamUrl,
        mediaHeaders: auth.mediaHeaders,
        mode: existing?.mode,
        mimeType: auth.media.isHls ? 'application/vnd.apple.mpegurl' : 'video/mp4'
      };
      activeStreams.set(lessonId, grant);
      return grant;
    },
    mediaHost: config.mediaHost
  });
  await mediaProxy.start();

  // Trigger background refresh & recheck if already logged in
  if (currentSession.token) {
    void offlineManager.recheckOnlineGrants().catch(() => {});
  }

  // Register typed IPC handlers
  ipcMain.handle('app:getConfigSummary', (): DesktopConfigSummary => ({
    workerBaseUrl: config.workerBaseUrl,
    mediaBaseUrl: config.mediaBaseUrl,
    isStaging: config.isStaging,
    appVersion: app.getVersion(),
    githubRepo: config.githubRepo,
    oauthConfigured: Boolean(config.googleDesktopClientId),
    aiTutorConfigured: true,
    platform: process.platform,
    secureStorage: secureStore.getStatus()
  }));

  ipcMain.handle('auth:getSession', () => sanitizeSessionSnapshot(currentSession));

  ipcMain.handle('auth:continueAsGuest', () => {
    currentSession = { token: null, expiresAt: null, user: null, isGuest: true };
    apiClient.setSessionToken(null);
    activeStreams.clear();
    offlineManager.setActiveAccount(null);
    broadcastSession();
    return sanitizeSessionSnapshot(currentSession);
  });

  ipcMain.handle('auth:signInWithGooglePkce', async () => {
    const { idToken } = await signInWithGooglePkce({
      clientId: config.googleDesktopClientId,
      clientSecret: config.googleDesktopClientSecret || undefined,
      openExternalUrl: async (url) => {
        await shell.openExternal(url);
      }
    });
    const login = await apiClient.authenticateWithGoogle(idToken);
    currentSession = {
      token: login.token,
      expiresAt: login.expiresAt,
      user: login.user,
      isGuest: false
    };
    apiClient.setSessionToken(login.token);
    if (secureStore.isSecureStoreAvailable()) {
      secureStore.saveSessionJson(JSON.stringify(currentSession));
    }
    offlineManager.setActiveAccount(login.user.id);
    void offlineManager.recheckOnlineGrants().catch(() => {});
    broadcastSession();
    return sanitizeSessionSnapshot(currentSession);
  });

  ipcMain.handle('auth:refreshUserProfile', async () => {
    if (!currentSession.token) return sanitizeSessionSnapshot(currentSession);
    const freshUser = await apiClient.getMe();
    currentSession = { ...currentSession, user: freshUser };
    if (secureStore.isSecureStoreAvailable()) {
      secureStore.saveSessionJson(JSON.stringify(currentSession));
    }
    broadcastSession();
    return sanitizeSessionSnapshot(currentSession);
  });

  ipcMain.handle('auth:logout', async () => {
    const prevKey = accountStorageKey(currentSession);
    await apiClient.logout();
    currentSession = { token: null, expiresAt: null, user: null, isGuest: false };
    apiClient.setSessionToken(null);
    activeStreams.clear();
    secureStore.clearSession();
    offlineManager.wipeAllOnLogout();
    prefsStore.clearAccountWatchAndFavorites(prevKey);
    broadcastSession();
    return sanitizeSessionSnapshot(currentSession);
  });

  ipcMain.handle('prefs:get', () => prefsStore.getPreferences());
  ipcMain.handle('prefs:setThemeMode', (_e, mode: AppThemeMode) => prefsStore.updatePreferences({ themeMode: mode }));
  ipcMain.handle('prefs:setLanguage', (_e, language: AppLanguage) => prefsStore.updatePreferences({ language }));

  ipcMain.handle('catalog:getStructure', async () => {
    try {
      const fresh = await apiClient.discoverCatalog();
      prefsStore.saveCachedCatalogStructure(fresh);
      return fresh;
    } catch (err) {
      const cached = prefsStore.getCachedCatalogStructure();
      if (cached) return cached;
      throw err;
    }
  });
  ipcMain.handle('course:getStructure', (_e, courseId: number) => apiClient.getCourseStructure(courseId));
  ipcMain.handle(
    'course:getLessons',
    (_e, params: { courseId: number; offset?: number; unassigned?: boolean }) =>
      apiClient.getCourseLessons(params.courseId, params.offset ?? 0, Boolean(params.unassigned))
  );
  ipcMain.handle('catalog:getProviders', () => apiClient.getProviders());
  ipcMain.handle('catalog:getPublicCourses', () => apiClient.getPublicCourses());
  ipcMain.handle('catalog:getProviderCourses', (_e, slug: string) => apiClient.getProviderCourses(slug));
  ipcMain.handle('catalog:getMyCourses', () =>
    currentSession.token ? apiClient.getMyCourses() : Promise.resolve([])
  );
  ipcMain.handle('catalog:getCourseDetails', (_e, courseId: number) => apiClient.getCourseDetails(courseId));
  ipcMain.handle('catalog:getCourseSubjects', (_e, courseId: number) => apiClient.getCourseSubjects(courseId));
  ipcMain.handle('catalog:getSubjectChapters', (_e, subjectId: number) => apiClient.getSubjectChapters(subjectId));
  ipcMain.handle('catalog:getSubjectOutline', (_e, subjectId: number) => apiClient.getSubjectOutline(subjectId));
  ipcMain.handle('catalog:getChapterLessons', (_e, chapterId: number, courseId: number) =>
    apiClient.getChapterLessons(chapterId, courseId)
  );
  ipcMain.handle('catalog:getLessonDetail', (_e, lessonId: number, courseId: number, chapterId: number) =>
    apiClient.getLessonDetail(lessonId, courseId, chapterId)
  );
  ipcMain.handle('catalog:getLectureResources', (_e, lessonId: number) => apiClient.getLectureResources(lessonId));
  ipcMain.handle('catalog:readLecturePdf', (_e, lessonId: number, documentId: string) => apiClient.readLecturePdf(lessonId,documentId));

  ipcMain.handle('saved:getFavoriteCourseIds', () => prefsStore.getFavoriteCourseIds(accountStorageKey(currentSession)));
  ipcMain.handle('saved:toggleFavoriteCourse', (_e, courseId: number) =>
    prefsStore.toggleFavoriteCourse(accountStorageKey(currentSession), courseId)
  );

  ipcMain.handle('saved:getLessonBookmarks', () =>
    currentSession.token ? apiClient.getLessonBookmarks() : Promise.resolve([])
  );
  ipcMain.handle('saved:addLessonBookmark', async (_e, lessonId: number) => {
    await apiClient.addLessonBookmark(lessonId);
    return apiClient.getLessonBookmarks();
  });
  ipcMain.handle('saved:removeLessonBookmark', async (_e, lessonId: number) => {
    await apiClient.removeLessonBookmark(lessonId);
    return apiClient.getLessonBookmarks();
  });

  ipcMain.handle('progress:getContinueWatching', async () => {
    const key = accountStorageKey(currentSession);
    const localList = prefsStore.getWatchProgress(key);
    if (!currentSession.token) return localList.filter((item) => !item.completed);
    try {
      const serverList = await apiClient.getContinueWatching();
      const merged = new Map<string, WatchProgress>();
      for (const item of serverList) {
        merged.set(`lesson:${item.lessonId}`, item);
      }
      for (const item of localList) {
        const k = item.lessonId !== null ? `lesson:${item.lessonId}` : `preview:${item.previewKey}`;
        if (!merged.has(k)) merged.set(k, item);
      }
      return Array.from(merged.values())
        .filter((x) => !x.completed)
        .sort((a, b) => b.updatedAtMs - a.updatedAtMs);
    } catch {
      return localList.filter((item) => !item.completed);
    }
  });

  ipcMain.handle(
    'progress:save',
    async (
      _e,
      entry: {
        lessonId: number | null;
        previewKey: string | null;
        courseId: number;
        lessonTitle: string;
        courseTitle: string;
        positionMs: number;
        durationMs: number;
        completed: boolean;
      }
    ) => {
      const key = accountStorageKey(currentSession);
      const savedList = prefsStore.upsertWatchProgress(key, {
        ...entry,
        updatedAtMs: Date.now(),
        isSyncedFromServer: false
      });
      if (currentSession.token && entry.lessonId !== null && entry.lessonId > 0) {
        void apiClient
          .updateWatchProgress(entry.lessonId, entry.positionMs / 1000, entry.completed)
          .catch(() => {});
      }
      return savedList;
    }
  );

  ipcMain.handle(
    'player:authorize',
    async (
      _e,
      params: {
        lessonId: number;
        lessonTitle: string;
        courseTitle: string;
        generation: number;
        preferOffline?: boolean;
        mode?: 'origin' | 'managed';
      }
    ): Promise<PlaybackResult> => {
      if (params.mode !== 'origin' && params.preferOffline !== false && offlineManager.hasValidOfflineCopy(params.lessonId)) {
        const offlineItem = offlineManager.getDownloadForLesson(params.lessonId);
        return {
          kind: 'ready',
          proxyUrl: mediaProxy.buildOfflinePlaybackUrl(params.lessonId),
          media: {
            lessonId: params.lessonId,
            previewKey: null,
            title: params.lessonTitle,
            subtitle: params.courseTitle,
            streamUrl: '',
            expiresAt: offlineItem ? new Date(offlineItem.expiresAtEpochMs).toISOString() : null,
            isHls: false,
            isSamplePreview: false,
            isOfflinePlayback: true,
            mediaId: null,
            playbackStatus: 'ready',
            deliverySource: 'offline_encrypted',
            phase: null,
            downloadProgressPercent: 100,
            uploadProgressPercent: null,
            authorizationGeneration: params.generation
          }
        };
      }

      const auth = await apiClient.requestLessonPlayback(
        params.lessonId,
        params.lessonTitle,
        params.courseTitle,
        params.generation,
        params.mode === 'origin' || params.mode === 'managed' ? params.mode : undefined
      );

      if (auth.kind === 'ready') {
        activeStreams.set(params.lessonId, {
          lessonId: params.lessonId,
          streamUrl: auth.media.streamUrl,
          mode: params.mode,
          mediaHeaders: auth.mediaHeaders,
          mimeType: auth.media.isHls ? 'application/vnd.apple.mpegurl' : 'video/mp4'
        });
        return {
          kind: 'ready',
          media: auth.media,
          proxyUrl: mediaProxy.buildStreamPlaybackUrl(params.lessonId, params.generation)
        };
      }
      return auth;
    }
  );

  ipcMain.handle('player:udvashOriginAvailable', (_e, lessonId: number) => apiClient.udvashOriginAvailable(lessonId));
  ipcMain.handle('player:getYouTubeEmbed', async (_e, lessonId: number) => {
    const embed = await apiClient.getYouTubeEmbed(lessonId);
    return embed ? mediaProxy.buildYouTubePlayerUrl(embed) : null;
  });
  ipcMain.handle('player:fetchUploadStatus', (_e, mediaId: string) => apiClient.fetchMediaUploadStatus(mediaId));

  ipcMain.handle('mcq:getCatalog', (_e, subject?: string, chapter?: string) =>
    apiClient.getMcqCatalog(subject, chapter)
  );
  ipcMain.handle('mcq:getQuestions', (_e, filters) => apiClient.getMcqQuestions(filters));
  ipcMain.handle('mcq:submitAnswer', (_e, questionId: string, choiceIndex: number) =>
    apiClient.submitMcqAnswer(questionId, choiceIndex)
  );

  ipcMain.handle('offline:checkEligibility', (_e, lessonId: number) =>
    offlineManager.checkLessonEligibility(lessonId)
  );
  ipcMain.handle('offline:getAll', () => ({
    items: offlineManager.getDownloadsForActiveAccount(),
    totalBytes: offlineManager.getTotalStorageUsedBytes()
  }));
  ipcMain.handle(
    'offline:enqueue',
    (_e, params: { lessonId: number; courseId: number; courseTitle: string; lessonTitle: string }) =>
      offlineManager.enqueueDownload(params)
  );
  ipcMain.handle('offline:pause', (_e, lessonId: number) => offlineManager.pauseDownload(lessonId));
  ipcMain.handle('offline:resume', (_e, lessonId: number) => offlineManager.resumeDownload(lessonId));
  ipcMain.handle('offline:delete', (_e, lessonId: number) => offlineManager.deleteDownload(lessonId));
  ipcMain.handle('offline:recheckAll', () => offlineManager.recheckOnlineGrants());

  ipcMain.handle('tutor:live', async (event) => {
    const parent = mainWindow;
    if (!parent || event.sender !== parent.webContents) throw new Error('Invalid Tutor window.');
    if (tutorWindow && !tutorWindow.isDestroyed()) { tutorWindow.focus(); return; }
    const ticket = await apiClient.tutorAppTicket();
    if (tutorWindow && !tutorWindow.isDestroyed()) { tutorWindow.focus(); return; }
    const child = new BrowserWindow({
      parent, width: 860, height: 740, title: 'Amar Tutor Live',
      webPreferences: { sandbox: true, contextIsolation: true, nodeIntegration: false, partition: 'amar-tutor-live' }
    });
    tutorWindow = child;
    child.once('closed', () => { if (tutorWindow === child) tutorWindow = null; });
    child.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
    child.webContents.on('will-navigate', (navigation, target) => {
      if (target !== tutorLiveUrl) navigation.preventDefault();
    });
    child.webContents.session.setPermissionCheckHandler((contents, permission, origin, details) =>
      contents === child.webContents && permission === 'media' &&
      origin === 'https://app.scholar.zone.id' && details.isMainFrame &&
      (details.mediaType === 'audio' || details.mediaType === 'video')
    );
    child.webContents.session.setPermissionRequestHandler((contents, permission, done, details) => {
      if (contents !== child.webContents || permission !== 'media' || details.requestingUrl !== tutorLiveUrl) {
        done(false);
        return;
      }
      void dialog.showMessageBox(child, {
        type: 'question', buttons: ['Allow', 'Cancel'], defaultId: 1, cancelId: 1,
        message: 'Allow Amar Tutor Live to use the requested microphone or camera?'
      }).then(result => done(result.response === 0), () => done(false));
    });
    try {
      await child.loadURL(tutorLiveUrl,{
        postData: [{type:'rawData',bytes:Buffer.from('ticket=' + ticket)}],
        extraHeaders: 'Content-Type: application/x-www-form-urlencoded'
      });
    } catch (error) {
      if (!child.isDestroyed()) child.close();
      throw error;
    }
  });

  ipcMain.handle(
    'tutor:ask',
    (
      _e,
      params: {
        question: string;
        mode: TutorPromptMode;
        courseContext?: string;
        history: Array<{ role: 'user' | 'assistant'; text: string }>;
        attachment?: { mime_type: string; data: string };
      }
    ) => apiClient.askAiTutor(params)
  );

  ipcMain.handle('system:checkHealth', () => apiClient.checkServerHealth());
  ipcMain.handle('system:checkUpdates', () => apiClient.checkGitHubUpdates(app.getVersion()));
  ipcMain.handle('system:openExternalUrl', async (_e, rawUrl: string) => {
    const parsed = new URL(rawUrl);
    if (parsed.protocol !== 'https:') {
      throw new Error('Only HTTPS external links are allowed.');
    }
    await shell.openExternal(parsed.toString());
  });

  const createWindow = async () => {
    mainWindow = new BrowserWindow({
      width: 1280,
      height: 820,
      minWidth: 920,
      minHeight: 640,
      title: 'AmarStudy',
      backgroundColor: '#FAF8F5',
      icon: resolveUserIconPath(),
      webPreferences: {
        preload: path.join(__dirname, 'preload.js'),
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: true,
        webSecurity: true
      }
    });

    mainWindow.setMenuBarVisibility(false);
    // Packaged file:// pages do not supply a usable embed referrer.
    mainWindow.webContents.session.webRequest.onBeforeSendHeaders(
      { urls: ['https://www.youtube-nocookie.com/embed/*'] },
      (details, callback) => {
        const headers = Object.fromEntries(Object.entries(details.requestHeaders)
          .filter(([key]) => key.toLowerCase() !== 'referer'));
        callback({ requestHeaders: { ...headers, Referer: 'https://app.scholar.zone.id/' } });
      }
    );

    // Block in-app popups / arbitrary navigation to untrusted external URLs
    mainWindow.webContents.setWindowOpenHandler(({ url }) => {
      try {
        const parsed = new URL(url);
        if (parsed.protocol === 'https:') {
          void shell.openExternal(parsed.toString());
        }
      } catch {
        // Ignore invalid URLs
      }
      return { action: 'deny' };
    });

    mainWindow.webContents.on('will-navigate', (event, targetUrl) => {
      const devServerOrigin = process.env.VITE_DEV_SERVER_URL
        ? new URL(process.env.VITE_DEV_SERVER_URL).origin
        : null;
      if (targetUrl.startsWith('file://') || (devServerOrigin && targetUrl.startsWith(devServerOrigin))) {
        return;
      }
      event.preventDefault();
    });

    if (process.env.VITE_DEV_SERVER_URL) {
      await mainWindow.loadURL(process.env.VITE_DEV_SERVER_URL);
    } else {
      await mainWindow.loadFile(path.join(__dirname, '..', 'dist-renderer', 'index.html'));
    }

    mainWindow.on('closed', () => {
      mainWindow = null;
    });
  };

  return {
    createWindow,
    shutdown: async () => {
      await mediaProxy.stop();
    }
  };
}

let runtimeHandle: { createWindow: () => Promise<void>; shutdown: () => Promise<void> } | null = null;

app.whenReady().then(async () => {
  runtimeHandle = await createDesktopRuntime();
  await runtimeHandle.createWindow();

  app.on('activate', async () => {
    if (BrowserWindow.getAllWindows().length === 0 && runtimeHandle) {
      await runtimeHandle.createWindow();
    }
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') {
    app.quit();
  }
});

app.on('before-quit', () => {
  if (runtimeHandle) {
    void runtimeHandle.shutdown();
  }
});
