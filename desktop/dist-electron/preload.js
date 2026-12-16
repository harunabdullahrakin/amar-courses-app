"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
const electron_1 = require("electron");
const api = {
    getConfigSummary: () => electron_1.ipcRenderer.invoke('app:getConfigSummary'),
    getSession: () => electron_1.ipcRenderer.invoke('auth:getSession'),
    signInWithGooglePkce: () => electron_1.ipcRenderer.invoke('auth:signInWithGooglePkce'),
    continueAsGuest: () => electron_1.ipcRenderer.invoke('auth:continueAsGuest'),
    refreshUserProfile: () => electron_1.ipcRenderer.invoke('auth:refreshUserProfile'),
    logout: () => electron_1.ipcRenderer.invoke('auth:logout'),
    getPreferences: () => electron_1.ipcRenderer.invoke('prefs:get'),
    setThemeMode: (mode) => electron_1.ipcRenderer.invoke('prefs:setThemeMode', mode),
    setLanguage: (lang) => electron_1.ipcRenderer.invoke('prefs:setLanguage', lang),
    getCatalogStructure: () => electron_1.ipcRenderer.invoke('catalog:getStructure'),
    getCourseStructure: (courseId) => electron_1.ipcRenderer.invoke('course:getStructure', courseId),
    getCourseLessons: (params) => electron_1.ipcRenderer.invoke('course:getLessons', params),
    getProviders: () => electron_1.ipcRenderer.invoke('catalog:getProviders'),
    getPublicCourses: () => electron_1.ipcRenderer.invoke('catalog:getPublicCourses'),
    getProviderCourses: (slug) => electron_1.ipcRenderer.invoke('catalog:getProviderCourses', slug),
    getMyCourses: () => electron_1.ipcRenderer.invoke('catalog:getMyCourses'),
    getCourseDetails: (courseId) => electron_1.ipcRenderer.invoke('catalog:getCourseDetails', courseId),
    getCourseSubjects: (courseId) => electron_1.ipcRenderer.invoke('catalog:getCourseSubjects', courseId),
    getSubjectChapters: (subjectId) => electron_1.ipcRenderer.invoke('catalog:getSubjectChapters', subjectId),
    getSubjectOutline: (subjectId) => electron_1.ipcRenderer.invoke('catalog:getSubjectOutline', subjectId),
    getChapterLessons: (chapterId, courseId) => electron_1.ipcRenderer.invoke('catalog:getChapterLessons', chapterId, courseId),
    getLessonDetail: (lessonId, courseId, chapterId) => electron_1.ipcRenderer.invoke('catalog:getLessonDetail', lessonId, courseId, chapterId),
    getFavoriteCourseIds: () => electron_1.ipcRenderer.invoke('saved:getFavoriteCourseIds'),
    toggleFavoriteCourse: (courseId) => electron_1.ipcRenderer.invoke('saved:toggleFavoriteCourse', courseId),
    getLessonBookmarks: () => electron_1.ipcRenderer.invoke('saved:getLessonBookmarks'),
    addLessonBookmark: (lessonId) => electron_1.ipcRenderer.invoke('saved:addLessonBookmark', lessonId),
    removeLessonBookmark: (lessonId) => electron_1.ipcRenderer.invoke('saved:removeLessonBookmark', lessonId),
    getContinueWatching: () => electron_1.ipcRenderer.invoke('progress:getContinueWatching'),
    saveWatchProgress: (entry) => electron_1.ipcRenderer.invoke('progress:save', entry),
    authorizeLessonPlayback: (params) => electron_1.ipcRenderer.invoke('player:authorize', params),
    fetchMediaUploadStatus: (mediaId) => electron_1.ipcRenderer.invoke('player:fetchUploadStatus', mediaId),
    getMcqCatalog: (subject, chapter) => electron_1.ipcRenderer.invoke('mcq:getCatalog', subject, chapter),
    getMcqQuestions: (filters) => electron_1.ipcRenderer.invoke('mcq:getQuestions', filters),
    submitMcqAnswer: (questionId, choiceIndex) => electron_1.ipcRenderer.invoke('mcq:submitAnswer', questionId, choiceIndex),
    checkLessonOfflineEligibility: (lessonId) => electron_1.ipcRenderer.invoke('offline:checkEligibility', lessonId),
    getOfflineDownloads: () => electron_1.ipcRenderer.invoke('offline:getAll'),
    enqueueOfflineDownload: (params) => electron_1.ipcRenderer.invoke('offline:enqueue', params),
    pauseOfflineDownload: (lessonId) => electron_1.ipcRenderer.invoke('offline:pause', lessonId),
    resumeOfflineDownload: (lessonId) => electron_1.ipcRenderer.invoke('offline:resume', lessonId),
    deleteOfflineDownload: (lessonId) => electron_1.ipcRenderer.invoke('offline:delete', lessonId),
    recheckOfflineGrants: () => electron_1.ipcRenderer.invoke('offline:recheckAll'),
    askAiTutor: (params) => electron_1.ipcRenderer.invoke('tutor:ask', params),
    checkServerHealth: () => electron_1.ipcRenderer.invoke('system:checkHealth'),
    checkGitHubUpdates: () => electron_1.ipcRenderer.invoke('system:checkUpdates'),
    openExternalReleaseUrl: (url) => electron_1.ipcRenderer.invoke('system:openExternalUrl', url),
    onSessionChanged: (callback) => {
        const listener = (_event, session) => callback(session);
        electron_1.ipcRenderer.on('auth:sessionChanged', listener);
        return () => electron_1.ipcRenderer.removeListener('auth:sessionChanged', listener);
    },
    onDownloadsChanged: (callback) => {
        const listener = (_event, payload) => callback(payload);
        electron_1.ipcRenderer.on('offline:downloadsChanged', listener);
        return () => electron_1.ipcRenderer.removeListener('offline:downloadsChanged', listener);
    }
};
electron_1.contextBridge.exposeInMainWorld('amarStudy', api);
