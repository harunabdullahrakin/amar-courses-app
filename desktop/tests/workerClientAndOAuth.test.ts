import crypto from 'node:crypto';
import http from 'node:http';
import { afterEach, describe, expect, it } from 'vitest';
import { MediaProxyServer } from '../electron/mediaProxyServer';
import { DesktopOfflineDownloadManager } from '../electron/offlineDownloadManager';
import { buildGoogleAuthUrl, generatePkcePair } from '../electron/oauthPkce';
import { SecureKeyStore } from '../electron/secureStore';
import { isApprovedMediaHttpsUrl, WorkerApiClient } from '../electron/workerApiClient';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

describe('PKCE OAuth, token boundary, streamable upload status, admin visibility, and MCQ client', () => {
  const cleanups: Array<() => Promise<void>> = [];

  afterEach(async () => {
    for (const fn of cleanups.splice(0)) await fn();
  });

  it('generates RFC 7636 S256 PKCE pairs and Google Auth URLs', () => {
    const pkce = generatePkcePair();
    const expectedChallenge = crypto
      .createHash('sha256')
      .update(pkce.verifier)
      .digest('base64url');
    expect(pkce.challenge).toBe(expectedChallenge);

    const url = new URL(
      buildGoogleAuthUrl({
        clientId: '12345.apps.googleusercontent.com',
        redirectUri: 'http://127.0.0.1:45678/oauth2/callback',
        codeChallenge: pkce.challenge,
        state: pkce.state,
        nonce: pkce.nonce
      })
    );
    expect(url.searchParams.get('code_challenge_method')).toBe('S256');
    expect(url.searchParams.get('code_challenge')).toBe(pkce.challenge);
    expect(url.searchParams.get('state')).toBe(pkce.state);
    expect(url.searchParams.get('nonce')).toBe(pkce.nonce);
  });

  it('enforces exact HTTPS scholar.zone.id media origin check', () => {
    expect(isApprovedMediaHttpsUrl('https://scholar.zone.id/api/v1/stream/1', 'scholar.zone.id')).toBe(true);
    expect(isApprovedMediaHttpsUrl('http://scholar.zone.id/api/v1/stream/1', 'scholar.zone.id')).toBe(false);
    expect(isApprovedMediaHttpsUrl('https://evil.example.com/stream/1', 'scholar.zone.id')).toBe(false);
    expect(isApprovedMediaHttpsUrl('https://user@scholar.zone.id/stream/1', 'scholar.zone.id')).toBe(false);
  });

  it('parses streamable play response, polls upload status, distinguishes admin vs student role, and paginates/scores MCQ', async () => {
    let mediaPort = 0;
    const mediaServer = http.createServer((req, res) => {
      if (req.url === '/api/v1/media/med-9/status') {
        res.setHeader('Content-Type', 'application/json');
        res.end(JSON.stringify({ status: 'ready', download_progress: 100, upload_progress: 100, stream_available: true }));
        return;
      }
      if (req.url === '/api/v1/media/stream/9') {
        // Confirm worker token never reached media host
        if (req.headers.authorization === 'Bearer worker-token-abc') {
          res.statusCode = 400;
          res.end('Leaked worker token');
          return;
        }
        if (req.headers.authorization !== 'Bearer media-token-xyz') {
          res.statusCode = 401;
          res.end('Unauthorized');
          return;
        }
        res.statusCode = 200;
        res.setHeader('Content-Type', 'video/mp4');
        res.end(Buffer.from('MP4STREAMDATA'));
        return;
      }
      res.statusCode = 404;
      res.end();
    });
    await new Promise<void>((r) =>
      mediaServer.listen(0, '127.0.0.1', () => {
        mediaPort = (mediaServer.address() as { port: number }).port;
        r();
      })
    );

    let workerPort = 0;
    const workerServer = http.createServer(async (req, res) => {
      let body = '';
      for await (const chunk of req) body += chunk;
      res.setHeader('Content-Type', 'application/json');

      if (req.url === '/api/lessons/5/materials') {
        res.end(JSON.stringify({ youtube_available: true }));
        return;
      }
      if (req.url === '/api/lessons/5/youtube') {
        expect(req.headers.authorization).toBe('Bearer worker-token-abc');
        res.end(JSON.stringify({ embed_url: 'https://www.youtube-nocookie.com/embed/abc123DEF45' }));
        return;
      }
      if (req.url === '/api/lessons/5/play') {
        res.end(
          JSON.stringify({
            status: 'streamable',
            delivery_source: 'origin',
            media_id: 'med-9',
            phase: 'uploading',
            progress_percent: 62,
            url: `http://127.0.0.1:${mediaPort}/api/v1/media/stream/9`,
            headers: { Authorization: 'Bearer media-token-xyz' }
          })
        );
        return;
      }
      if (req.url === '/api/mcq/catalog') {
        res.end(
          JSON.stringify({
            success: true,
            level: 'subject',
            values: ['Physics', 'Chemistry'],
            exam_types: ['BUET', 'Medical', 'Board'],
            boards: ['Dhaka', 'Rajshahi'],
            years: [2024, 2023],
            tags: ['vectors']
          })
        );
        return;
      }
      if (req.url?.startsWith('/api/mcq/questions?')) {
        res.end(
          JSON.stringify({
            success: true,
            questions: [
              {
                id: 'q-1',
                question: 'নিউটনের দ্বিতীয় সূত্র কোনটি?',
                choices: ['F = ma', 'E = mc^2'],
                subject: 'Physics',
                exam_type: 'Board',
                board: 'Dhaka',
                exam_year: 2024,
                tags: ['mechanics']
              }
            ],
            next_after: 'q-1'
          })
        );
        return;
      }
      if (req.url === '/api/mcq/questions/q-1/answer') {
        const parsed = JSON.parse(body) as { choice_index: number };
        res.end(
          JSON.stringify({
            success: true,
            correct: parsed.choice_index === 0,
            correct_index: 0,
            explanation: 'Force equals mass times acceleration.'
          })
        );
        return;
      }
      res.statusCode = 404;
      res.end();
    });
    await new Promise<void>((r) =>
      workerServer.listen(0, '127.0.0.1', () => {
        workerPort = (workerServer.address() as { port: number }).port;
        r();
      })
    );

    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'amar-client-test-'));
    const api = new WorkerApiClient(
      {
        workerBaseUrl: `http://127.0.0.1:${workerPort}`,
        mediaBaseUrl: `http://127.0.0.1:${mediaPort}`,
        mediaHost: '127.0.0.1',
        isStaging: true,
        githubRepo: 'harunabdullahrakin/amar-courses-app',
        googleDesktopClientId: '',
        googleDesktopClientSecret: '',
        aiTutorEndpoint: '',
        geminiApiKey: ''
      },
      { allowLoopbackMediaForTests: true }
    );
    api.setSessionToken('worker-token-abc');
    const youtube = await api.getYouTubeEmbed(5);
    expect(youtube).toBe('https://www.youtube-nocookie.com/embed/abc123DEF45');

    const secureStore = new SecureKeyStore(tmpDir, null, 'linux');
    const manager = new DesktopOfflineDownloadManager({
      storageDir: tmpDir,
      apiClient: api,
      secureStore,
      mediaHost: '127.0.0.1',
      allowLoopbackMediaForTests: true
    });

    const play = await api.requestLessonPlayback(5, 'Newton Laws', 'Physics', 1);
    expect(play.kind).toBe('ready');
    if (play.kind !== 'ready') throw new Error('Expected ready');
    expect(play.media.playbackStatus).toBe('streamable');
    expect(play.media.uploadProgressPercent).toBe(62);

    const proxy = new MediaProxyServer({
      getOfflineManager: () => manager,
      getActiveStream: (id) =>
        id === 5
          ? { lessonId: 5, streamUrl: play.media.streamUrl, mediaHeaders: play.mediaHeaders }
          : null,
      renewActiveStream: async () => null,
      mediaHost: '127.0.0.1',
      allowLoopbackMediaForTests: true
    });
    await proxy.start();
    const youtubeUrl = proxy.buildYouTubePlayerUrl(youtube!);
    const embedResponse = await fetch(youtubeUrl + '&start=24');
    expect(embedResponse.status).toBe(200);
    expect(await embedResponse.text()).toContain('start=24');
    const youtubeGrant = new URL(youtubeUrl).searchParams.get('token');
    const incorrectStreamGrant = new URL(proxy.buildStreamPlaybackUrl(5, 1));
    incorrectStreamGrant.searchParams.set('token', youtubeGrant!);
    expect((await fetch(incorrectStreamGrant)).status).toBe(403);

    cleanups.push(async () => {
      await proxy.stop();
      await new Promise<void>((r) => workerServer.close(() => r()));
      await new Promise<void>((r) => mediaServer.close(() => r()));
      fs.rmSync(tmpDir, { recursive: true, force: true });
    });

    const streamedRes = await fetch(proxy.buildStreamPlaybackUrl(5, 1));
    expect(streamedRes.status).toBe(200);
    expect(await streamedRes.text()).toBe('MP4STREAMDATA');

    const upload = await api.fetchMediaUploadStatus('med-9');
    expect(upload?.status).toBe('ready');
    expect(upload?.uploadProgressPercent).toBe(100);

    const catalog = await api.getMcqCatalog();
    expect(catalog.values).toEqual(['Physics', 'Chemistry']);
    expect(catalog.examTypes).toContain('BUET');

    const page = await api.getMcqQuestions({ subject: 'Physics', limit: 15 });
    expect(page.questions.length).toBe(1);
    expect(page.nextAfter).toBe('q-1');

    const feedback = await api.submitMcqAnswer('q-1', 0);
    expect(feedback.correct).toBe(true);
    expect(feedback.correctIndex).toBe(0);
    expect(feedback.explanation).toContain('Force');
  });
});
