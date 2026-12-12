import { readFileSync } from 'node:fs';
import { join } from 'node:path';

export const STAGING_WORKER_URL = 'https://course-platform-api-media-staging.harunabdullahrakin.workers.dev';
export const PROD_WORKER_URL = 'https://course-platform-api.harunabdullahrakin.workers.dev';
export const MEDIA_ORIGIN = 'https://scholar.zone.id';
export const MEDIA_HOST = 'scholar.zone.id';
export const DEFAULT_GITHUB_REPO = 'harunabdullahrakin/amar-courses-app';

export interface AppRuntimeConfig {
  workerBaseUrl: string;
  mediaBaseUrl: string;
  mediaHost: string;
  isStaging: boolean;
  githubRepo: string;
  googleDesktopClientId: string;
  googleDesktopClientSecret: string;
  aiTutorEndpoint: string;
  geminiApiKey: string;
}

/**
 * Resolves runtime endpoints and optional integrations from environment / build-time variables.
 * Never embeds hardcoded OAuth secrets or API keys.
 */
function bundledGoogleConfig(): { clientId?: string; clientSecret?: string } {
  if (!process.resourcesPath) return {};
  try {
    return JSON.parse(readFileSync(join(process.resourcesPath, 'amar-oauth.json'), 'utf8'));
  } catch {
    return {};
  }
}

export function loadRuntimeConfig(env: Record<string, string | undefined> = process.env): AppRuntimeConfig {
  const bundled = bundledGoogleConfig();
  const stagingFlag = (env.AMAR_USE_STAGING_WORKER ?? 'true').trim().toLowerCase();
  const isStaging = stagingFlag !== 'false' && stagingFlag !== '0' && stagingFlag !== 'no';

  const customWorker = env.AMAR_WORKER_BASE_URL?.trim();
  const workerBaseUrl = (customWorker && customWorker.startsWith('https://')
    ? customWorker
    : isStaging
      ? STAGING_WORKER_URL
      : PROD_WORKER_URL
  ).replace(/\/+$/, '');

  return {
    workerBaseUrl,
    mediaBaseUrl: MEDIA_ORIGIN,
    mediaHost: MEDIA_HOST,
    isStaging,
    githubRepo: (env.AMAR_GITHUB_REPO?.trim() || DEFAULT_GITHUB_REPO),
    googleDesktopClientId: env.GOOGLE_DESKTOP_CLIENT_ID?.trim() || bundled.clientId || '',
    googleDesktopClientSecret: env.GOOGLE_DESKTOP_CLIENT_SECRET?.trim() || bundled.clientSecret || '',
    aiTutorEndpoint: env.AMAR_AI_TUTOR_ENDPOINT?.trim() || '',
    geminiApiKey: env.AMAR_GEMINI_API_KEY?.trim() || ''
  };
}
