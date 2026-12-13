"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.DEFAULT_GITHUB_REPO = exports.MEDIA_HOST = exports.MEDIA_ORIGIN = exports.PROD_WORKER_URL = exports.STAGING_WORKER_URL = void 0;
exports.loadRuntimeConfig = loadRuntimeConfig;
const node_fs_1 = require("node:fs");
const node_path_1 = require("node:path");
exports.STAGING_WORKER_URL = 'https://course-platform-api-media-staging.harunabdullahrakin.workers.dev';
exports.PROD_WORKER_URL = 'https://course-platform-api.harunabdullahrakin.workers.dev';
exports.MEDIA_ORIGIN = 'https://scholar.zone.id';
exports.MEDIA_HOST = 'scholar.zone.id';
exports.DEFAULT_GITHUB_REPO = 'harunabdullahrakin/amar-courses-app';
/**
 * Resolves runtime endpoints and optional integrations from environment / build-time variables.
 * Never embeds hardcoded OAuth secrets or API keys.
 */
function bundledGoogleConfig() {
    if (!process.resourcesPath)
        return {};
    try {
        return JSON.parse((0, node_fs_1.readFileSync)((0, node_path_1.join)(process.resourcesPath, 'amar-oauth.json'), 'utf8'));
    }
    catch {
        return {};
    }
}
function loadRuntimeConfig(env = process.env) {
    const bundled = bundledGoogleConfig();
    const stagingFlag = (env.AMAR_USE_STAGING_WORKER ?? 'true').trim().toLowerCase();
    const isStaging = stagingFlag !== 'false' && stagingFlag !== '0' && stagingFlag !== 'no';
    const customWorker = env.AMAR_WORKER_BASE_URL?.trim();
    const workerBaseUrl = (customWorker && customWorker.startsWith('https://')
        ? customWorker
        : isStaging
            ? exports.STAGING_WORKER_URL
            : exports.PROD_WORKER_URL).replace(/\/+$/, '');
    return {
        workerBaseUrl,
        mediaBaseUrl: exports.MEDIA_ORIGIN,
        mediaHost: exports.MEDIA_HOST,
        isStaging,
        githubRepo: (env.AMAR_GITHUB_REPO?.trim() || exports.DEFAULT_GITHUB_REPO),
        googleDesktopClientId: env.GOOGLE_DESKTOP_CLIENT_ID?.trim() || bundled.clientId || '',
        googleDesktopClientSecret: env.GOOGLE_DESKTOP_CLIENT_SECRET?.trim() || bundled.clientSecret || '',
        aiTutorEndpoint: env.AMAR_AI_TUTOR_ENDPOINT?.trim() || '',
        geminiApiKey: env.AMAR_GEMINI_API_KEY?.trim() || ''
    };
}
