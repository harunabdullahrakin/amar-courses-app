"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
const electron_1 = require("electron");
const node_path_1 = __importDefault(require("node:path"));
const node_url_1 = require("node:url");
const config_1 = require("./config");
const localPrefsStore_1 = require("./localPrefsStore");
const mediaProxyServer_1 = require("./mediaProxyServer");
const oauthPkce_1 = require("./oauthPkce");
const offlineDownloadManager_1 = require("./offlineDownloadManager");
const secureStore_1 = require("./secureStore");
const workerApiClient_1 = require("./workerApiClient");
const GUEST_ACCOUNT_KEY = '__guest__';
let mainWindow = null;
const activeStreams = new Map();
function sanitizeSessionSnapshot(raw) {
    if (!raw)
        return { token: null, expiresAt: null, user: null, isGuest: false };
    return {
        token: null, // Never expose raw Worker session bearer to renderer DOM/JS
        expiresAt: raw.expiresAt,
        user: raw.user,
        isGuest: raw.isGuest
    };
}
function accountStorageKey(session) {
    return session.user?.id ? `user_${session.user.id}` : GUEST_ACCOUNT_KEY;
}
function resolveUserIconPath() {
    const packaged = node_path_1.default.join(process.resourcesPath || '', 'assets', 'icon.png');
    const devPath = node_path_1.default.join(__dirname, '..', 'assets', 'icon.png');
    return electron_1.app.isPackaged ? packaged : devPath;
}
async function createDesktopRuntime() {
    const config = (0, config_1.loadRuntimeConfig)(process.env);
    const userDataDir = electron_1.app.getPath('userData');
    const vaultDir = node_path_1.default.join(userDataDir, 'vault');
    const offlineDir = node_path_1.default.join(userDataDir, 'offline_media');
    const prefsDir = node_path_1.default.join(userDataDir, 'preferences');
    const secureStore = new secureStore_1.SecureKeyStore(vaultDir, electron_1.safeStorage, process.platform);
    const prefsStore = new localPrefsStore_1.LocalPrefsStore(prefsDir);
    let currentSession = {
        token: null,
        expiresAt: null,
        user: null,
        isGuest: false
    };
    // Restore encrypted session if OS credential storage is available
    const restoredJson = secureStore.loadSessionJson();
    if (restoredJson) {
        try {
            const parsed = JSON.parse(restoredJson);
            if (parsed.token && parsed.user) {
                currentSession = {
                    token: parsed.token,
                    expiresAt: parsed.expiresAt ?? null,
                    user: parsed.user,
                    isGuest: false
                };
            }
        }
        catch {
            secureStore.clearSession();
        }
    }
    const broadcastSession = () => {
        if (mainWindow && !mainWindow.isDestroyed()) {
            mainWindow.webContents.send('auth:sessionChanged', sanitizeSessionSnapshot(currentSession));
        }
    };
    const apiClient = new workerApiClient_1.WorkerApiClient(config, {
        onSessionExpired: () => {
            if (!currentSession.token)
                return;
            currentSession = { token: null, expiresAt: null, user: null, isGuest: false };
            apiClient.setSessionToken(null);
            secureStore.clearSession();
            activeStreams.clear();
            offlineManager.setActiveAccount(null);
            broadcastSession();
        }
    });
    apiClient.setSessionToken(currentSession.token);
    const offlineManager = new offlineDownloadManager_1.DesktopOfflineDownloadManager({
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
    const mediaProxy = new mediaProxyServer_1.MediaProxyServer({
        getOfflineManager: () => offlineManager,
        getActiveStream: (lessonId) => activeStreams.get(lessonId) ?? null,
        renewActiveStream: async (lessonId) => {
            const existing = activeStreams.get(lessonId);
            const auth = await apiClient.requestLessonPlayback(lessonId, existing ? `Lesson #${lessonId}` : `Lesson #${lessonId}`, '', Date.now());
            if (auth.kind !== 'ready')
                return null;
            const grant = {
                lessonId,
                streamUrl: auth.media.streamUrl,
                mediaHeaders: auth.mediaHeaders,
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
        void offlineManager.recheckOnlineGrants().catch(() => { });
    }
    // Register typed IPC handlers
    electron_1.ipcMain.handle('app:getConfigSummary', () => ({
        workerBaseUrl: config.workerBaseUrl,
        mediaBaseUrl: config.mediaBaseUrl,
        isStaging: config.isStaging,
        appVersion: electron_1.app.getVersion(),
        githubRepo: config.githubRepo,
        oauthConfigured: Boolean(config.googleDesktopClientId),
        aiTutorConfigured: Boolean(config.aiTutorEndpoint || config.geminiApiKey),
        platform: process.platform,
        secureStorage: secureStore.getStatus()
    }));
    electron_1.ipcMain.handle('auth:getSession', () => sanitizeSessionSnapshot(currentSession));
    electron_1.ipcMain.handle('auth:continueAsGuest', () => {
        currentSession = { token: null, expiresAt: null, user: null, isGuest: true };
        apiClient.setSessionToken(null);
        activeStreams.clear();
        offlineManager.setActiveAccount(null);
        broadcastSession();
        return sanitizeSessionSnapshot(currentSession);
    });
    electron_1.ipcMain.handle('auth:signInWithGooglePkce', async () => {
        const { idToken } = await (0, oauthPkce_1.signInWithGooglePkce)({
            clientId: config.googleDesktopClientId,
            clientSecret: config.googleDesktopClientSecret || undefined,
            openExternalUrl: async (url) => {
                await electron_1.shell.openExternal(url);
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
        void offlineManager.recheckOnlineGrants().catch(() => { });
        broadcastSession();
        return sanitizeSessionSnapshot(currentSession);
    });
    electron_1.ipcMain.handle('auth:refreshUserProfile', async () => {
        if (!currentSession.token)
            return sanitizeSessionSnapshot(currentSession);
        const freshUser = await apiClient.getMe();
        currentSession = { ...currentSession, user: freshUser };
        if (secureStore.isSecureStoreAvailable()) {
            secureStore.saveSessionJson(JSON.stringify(currentSession));
        }
        broadcastSession();
        return sanitizeSessionSnapshot(currentSession);
    });
    electron_1.ipcMain.handle('auth:logout', async () => {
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
    electron_1.ipcMain.handle('prefs:get', () => prefsStore.getPreferences());
    electron_1.ipcMain.handle('prefs:setThemeMode', (_e, mode) => prefsStore.updatePreferences({ themeMode: mode }));
    electron_1.ipcMain.handle('prefs:setLanguage', (_e, language) => prefsStore.updatePreferences({ language }));
    electron_1.ipcMain.handle('catalog:getStructure', async () => {
        try {
            const fresh = await apiClient.discoverCatalog();
            prefsStore.saveCachedCatalogStructure(fresh);
            return fresh;
        }
        catch (err) {
            const cached = prefsStore.getCachedCatalogStructure();
            if (cached)
                return cached;
            throw err;
        }
    });
    electron_1.ipcMain.handle('course:getStructure', (_e, courseId) => apiClient.getCourseStructure(courseId));
    electron_1.ipcMain.handle('course:getLessons', (_e, params) => apiClient.getCourseLessons(params.courseId, params.offset ?? 0, Boolean(params.unassigned)));
    electron_1.ipcMain.handle('catalog:getProviders', () => apiClient.getProviders());
    electron_1.ipcMain.handle('catalog:getPublicCourses', () => apiClient.getPublicCourses());
    electron_1.ipcMain.handle('catalog:getProviderCourses', (_e, slug) => apiClient.getProviderCourses(slug));
    electron_1.ipcMain.handle('catalog:getMyCourses', () => currentSession.token ? apiClient.getMyCourses() : Promise.resolve([]));
    electron_1.ipcMain.handle('catalog:getCourseDetails', (_e, courseId) => apiClient.getCourseDetails(courseId));
    electron_1.ipcMain.handle('catalog:getCourseSubjects', (_e, courseId) => apiClient.getCourseSubjects(courseId));
    electron_1.ipcMain.handle('catalog:getSubjectChapters', (_e, subjectId) => apiClient.getSubjectChapters(subjectId));
    electron_1.ipcMain.handle('catalog:getSubjectOutline', (_e, subjectId) => apiClient.getSubjectOutline(subjectId));
    electron_1.ipcMain.handle('catalog:getChapterLessons', (_e, chapterId, courseId) => apiClient.getChapterLessons(chapterId, courseId));
    electron_1.ipcMain.handle('catalog:getLessonDetail', (_e, lessonId, courseId, chapterId) => apiClient.getLessonDetail(lessonId, courseId, chapterId));
    electron_1.ipcMain.handle('saved:getFavoriteCourseIds', () => prefsStore.getFavoriteCourseIds(accountStorageKey(currentSession)));
    electron_1.ipcMain.handle('saved:toggleFavoriteCourse', (_e, courseId) => prefsStore.toggleFavoriteCourse(accountStorageKey(currentSession), courseId));
    electron_1.ipcMain.handle('saved:getLessonBookmarks', () => currentSession.token ? apiClient.getLessonBookmarks() : Promise.resolve([]));
    electron_1.ipcMain.handle('saved:addLessonBookmark', async (_e, lessonId) => {
        await apiClient.addLessonBookmark(lessonId);
        return apiClient.getLessonBookmarks();
    });
    electron_1.ipcMain.handle('saved:removeLessonBookmark', async (_e, lessonId) => {
        await apiClient.removeLessonBookmark(lessonId);
        return apiClient.getLessonBookmarks();
    });
    electron_1.ipcMain.handle('progress:getContinueWatching', async () => {
        const key = accountStorageKey(currentSession);
        const localList = prefsStore.getWatchProgress(key);
        if (!currentSession.token)
            return localList.filter((item) => !item.completed);
        try {
            const serverList = await apiClient.getContinueWatching();
            const merged = new Map();
            for (const item of serverList) {
                merged.set(`lesson:${item.lessonId}`, item);
            }
            for (const item of localList) {
                const k = item.lessonId !== null ? `lesson:${item.lessonId}` : `preview:${item.previewKey}`;
                if (!merged.has(k))
                    merged.set(k, item);
            }
            return Array.from(merged.values())
                .filter((x) => !x.completed)
                .sort((a, b) => b.updatedAtMs - a.updatedAtMs);
        }
        catch {
            return localList.filter((item) => !item.completed);
        }
    });
    electron_1.ipcMain.handle('progress:save', async (_e, entry) => {
        const key = accountStorageKey(currentSession);
        const savedList = prefsStore.upsertWatchProgress(key, {
            ...entry,
            updatedAtMs: Date.now(),
            isSyncedFromServer: false
        });
        if (currentSession.token && entry.lessonId !== null && entry.lessonId > 0) {
            void apiClient
                .updateWatchProgress(entry.lessonId, entry.positionMs / 1000, entry.completed)
                .catch(() => { });
        }
        return savedList;
    });
    electron_1.ipcMain.handle('player:authorize', async (_e, params) => {
        if (params.preferOffline !== false && offlineManager.hasValidOfflineCopy(params.lessonId)) {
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
        const auth = await apiClient.requestLessonPlayback(params.lessonId, params.lessonTitle, params.courseTitle, params.generation);
        if (auth.kind === 'ready') {
            activeStreams.set(params.lessonId, {
                lessonId: params.lessonId,
                streamUrl: auth.media.streamUrl,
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
    });
    electron_1.ipcMain.handle('player:fetchUploadStatus', (_e, mediaId) => apiClient.fetchMediaUploadStatus(mediaId));
    electron_1.ipcMain.handle('mcq:getCatalog', (_e, subject, chapter) => apiClient.getMcqCatalog(subject, chapter));
    electron_1.ipcMain.handle('mcq:getQuestions', (_e, filters) => apiClient.getMcqQuestions(filters));
    electron_1.ipcMain.handle('mcq:submitAnswer', (_e, questionId, choiceIndex) => apiClient.submitMcqAnswer(questionId, choiceIndex));
    electron_1.ipcMain.handle('offline:checkEligibility', (_e, lessonId) => offlineManager.checkLessonEligibility(lessonId));
    electron_1.ipcMain.handle('offline:getAll', () => ({
        items: offlineManager.getDownloadsForActiveAccount(),
        totalBytes: offlineManager.getTotalStorageUsedBytes()
    }));
    electron_1.ipcMain.handle('offline:enqueue', (_e, params) => offlineManager.enqueueDownload(params));
    electron_1.ipcMain.handle('offline:pause', (_e, lessonId) => offlineManager.pauseDownload(lessonId));
    electron_1.ipcMain.handle('offline:resume', (_e, lessonId) => offlineManager.resumeDownload(lessonId));
    electron_1.ipcMain.handle('offline:delete', (_e, lessonId) => offlineManager.deleteDownload(lessonId));
    electron_1.ipcMain.handle('offline:recheckAll', () => offlineManager.recheckOnlineGrants());
    electron_1.ipcMain.handle('tutor:ask', (_e, params) => apiClient.askAiTutor(params));
    electron_1.ipcMain.handle('system:checkHealth', () => apiClient.checkServerHealth());
    electron_1.ipcMain.handle('system:checkUpdates', () => apiClient.checkGitHubUpdates(electron_1.app.getVersion()));
    electron_1.ipcMain.handle('system:openExternalUrl', async (_e, rawUrl) => {
        const parsed = new node_url_1.URL(rawUrl);
        if (parsed.protocol !== 'https:') {
            throw new Error('Only HTTPS external links are allowed.');
        }
        await electron_1.shell.openExternal(parsed.toString());
    });
    const createWindow = async () => {
        mainWindow = new electron_1.BrowserWindow({
            width: 1280,
            height: 820,
            minWidth: 920,
            minHeight: 640,
            title: 'AmarStudy',
            backgroundColor: '#FAF8F5',
            icon: resolveUserIconPath(),
            webPreferences: {
                preload: node_path_1.default.join(__dirname, 'preload.js'),
                contextIsolation: true,
                nodeIntegration: false,
                sandbox: true,
                webSecurity: true
            }
        });
        mainWindow.setMenuBarVisibility(false);
        // Block in-app popups / arbitrary navigation to untrusted external URLs
        mainWindow.webContents.setWindowOpenHandler(({ url }) => {
            try {
                const parsed = new node_url_1.URL(url);
                if (parsed.protocol === 'https:') {
                    void electron_1.shell.openExternal(parsed.toString());
                }
            }
            catch {
                // Ignore invalid URLs
            }
            return { action: 'deny' };
        });
        mainWindow.webContents.on('will-navigate', (event, targetUrl) => {
            const devServerOrigin = process.env.VITE_DEV_SERVER_URL
                ? new node_url_1.URL(process.env.VITE_DEV_SERVER_URL).origin
                : null;
            if (targetUrl.startsWith('file://') || (devServerOrigin && targetUrl.startsWith(devServerOrigin))) {
                return;
            }
            event.preventDefault();
        });
        if (process.env.VITE_DEV_SERVER_URL) {
            await mainWindow.loadURL(process.env.VITE_DEV_SERVER_URL);
        }
        else {
            await mainWindow.loadFile(node_path_1.default.join(__dirname, '..', 'dist-renderer', 'index.html'));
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
let runtimeHandle = null;
electron_1.app.whenReady().then(async () => {
    runtimeHandle = await createDesktopRuntime();
    await runtimeHandle.createWindow();
    electron_1.app.on('activate', async () => {
        if (electron_1.BrowserWindow.getAllWindows().length === 0 && runtimeHandle) {
            await runtimeHandle.createWindow();
        }
    });
});
electron_1.app.on('window-all-closed', () => {
    if (process.platform !== 'darwin') {
        electron_1.app.quit();
    }
});
electron_1.app.on('before-quit', () => {
    if (runtimeHandle) {
        void runtimeHandle.shutdown();
    }
});
