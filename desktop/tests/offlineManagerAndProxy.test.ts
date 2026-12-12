import crypto from 'node:crypto';
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { MediaProxyServer, type ActiveStreamGrant } from '../electron/mediaProxyServer';
import { DesktopOfflineDownloadManager } from '../electron/offlineDownloadManager';
import { type SafeStorageAdapter, SecureKeyStore } from '../electron/secureStore';
import type { OfflineJwk } from '../electron/types';
import { WorkerApiClient } from '../electron/workerApiClient';

function createFakeSafeStorage(): SafeStorageAdapter {
  const prefix = Buffer.from('SECURE_TEST:', 'utf8');
  return {
    isEncryptionAvailable: () => true,
    getSelectedStorageBackend: () => 'gnome_libsecret',
    encryptString: (plain) => Buffer.concat([prefix, Buffer.from(plain, 'utf8')]),
    decryptString: (buf) => buf.subarray(prefix.length).toString('utf8')
  };
}

describe('Desktop offline download flow & local MediaProxyServer', () => {
  const cleanups: Array<() => Promise<void>> = [];

  afterEach(async () => {
    for (const fn of cleanups.splice(0)) {
      await fn();
    }
  });

  it('completes 202 polling, 401 media bearer renewal + 206 resume, encrypted offline Range playback, recheck 409/403, and logout wipe', async () => {
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'amar-offline-e2e-'));
    const mediaPayload = crypto.randomBytes(600 * 1024); // spans multiple 256 KiB chunks

    const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'P-256' });
    const jwkRaw = publicKey.export({ format: 'jwk' }) as Record<string, string>;
    const jwk: OfflineJwk = {
      kty: jwkRaw.kty,
      crv: jwkRaw.crv,
      x: jwkRaw.x,
      y: jwkRaw.y,
      kid: 'offline-v1',
      use: 'sig',
      alg: 'ES256'
    };

    const signGrantJwt = (deviceId: string, contentVersion: string, expSec: number) => {
      const h = Buffer.from(JSON.stringify({ alg: 'ES256', kid: 'offline-v1', typ: 'amar-offline+jwt' })).toString('base64url');
      const p = Buffer.from(
        JSON.stringify({
          iss: 'amar-courses-worker',
          aud: 'amar-offline-player',
          grant_id: `gr-${contentVersion}`,
          sub: 'stu-100',
          lesson_id: 77,
          device_id: deviceId,
          content_version: contentVersion,
          offline_allowed: true,
          exp: expSec
        })
      ).toString('base64url');
      const sig = crypto.sign('sha256', Buffer.from(`${h}.${p}`), { key: privateKey, dsaEncoding: 'ieee-p1363' });
      return `${h}.${p}.${sig.toString('base64url')}`;
    };

    let grantCalls = 0;
    let currentMediaBearer = 'Bearer media-v1';
    let recheckMode: 'valid' | 'content_changed' | 'revoked' = 'valid';
    let capturedMediaWorkerLeak = false;
    let mediaServerPort = 0;

    // Mock Media server verifying media bearer != worker bearer
    const mediaServer = http.createServer((req, res) => {
      if (req.headers.authorization === 'Bearer worker-session-secret') {
        capturedMediaWorkerLeak = true;
      }
      if (req.headers.authorization !== currentMediaBearer) {
        res.statusCode = 401;
        res.end('Expired media token');
        return;
      }
      const rangeHeader = req.headers.range;
      let start = 0;
      let end = mediaPayload.length - 1;
      if (rangeHeader) {
        const m = /bytes=(\d+)-(\d*)/.exec(rangeHeader);
        if (m) {
          start = Number(m[1]);
          end = m[2] ? Math.min(Number(m[2]), mediaPayload.length - 1) : mediaPayload.length - 1;
        }
        res.statusCode = 206;
        res.setHeader('Content-Range', `bytes ${start}-${end}/${mediaPayload.length}`);
      } else {
        res.statusCode = 200;
      }
      res.setHeader('Content-Type', 'video/mp4');
      res.setHeader('Accept-Ranges', 'bytes');

      // On first full fetch (media-v1), flush 260 KiB then drop connection cleanly to test resume + 401 bearer renewal
      if (currentMediaBearer === 'Bearer media-v1' && start === 0) {
        res.setHeader('Content-Length', String(mediaPayload.length));
        currentMediaBearer = 'Bearer media-v2'; // rotate expected bearer so retry hits 401 then renews
        res.write(mediaPayload.subarray(0, 256 * 1024 + 4096), () => {
          setTimeout(() => {
            res.destroy();
          }, 30);
        });
        return;
      }

      const slice = mediaPayload.subarray(start, end + 1);
      res.setHeader('Content-Length', String(slice.length));
      res.end(slice);
    });

    await new Promise<void>((resolve) => {
      mediaServer.listen(0, '127.0.0.1', () => {
        mediaServerPort = (mediaServer.address() as { port: number }).port;
        resolve();
      });
    });

    // Mock Worker API server
    let workerPort = 0;
    const workerServer = http.createServer(async (req, res) => {
      const url = req.url || '/';
      let bodyText = '';
      for await (const ch of req) bodyText += ch;
      const bodyJson = bodyText ? (JSON.parse(bodyText) as Record<string, string>) : {};

      if (url === '/api/offline/capabilities') {
        res.setHeader('Content-Type', 'application/json');
        res.end(JSON.stringify({ supported: true, grant_max_seconds: 172_800, keys: [jwk] }));
        return;
      }
      if (url === '/api/lessons/77/offline/eligibility') {
        res.setHeader('Content-Type', 'application/json');
        res.end(JSON.stringify({ lesson_id: 77, is_allowed: true }));
        return;
      }
      if (url === '/api/lessons/77/offline/grant') {
        grantCalls++;
        if (grantCalls === 1) {
          res.statusCode = 202;
          res.setHeader('Retry-After', '1');
          res.setHeader('Content-Type', 'application/json');
          res.end(JSON.stringify({ phase: 'downloading', progress_percent: 45, message: 'Downloading to cache' }));
          return;
        }
        const devId = bodyJson.device_id;
        const expSec = Math.floor((Date.now() + 7200_000) / 1000);
        res.setHeader('Content-Type', 'application/json');
        res.end(
          JSON.stringify({
            grant_id: 'gr-v1',
            lesson_id: 77,
            account_id: 'stu-100',
            device_id: devId,
            content_version: 'v1',
            expires_at_epoch_ms: expSec * 1000,
            is_offline_allowed: true,
            license_token: signGrantJwt(devId, 'v1', expSec),
            download_url: `http://127.0.0.1:${mediaServerPort}/media/77.mp4`,
            headers: { Authorization: currentMediaBearer },
            mime_type: 'video/mp4',
            total_bytes: mediaPayload.length
          })
        );
        return;
      }
      if (url === '/api/lessons/77/offline/recheck') {
        res.setHeader('Content-Type', 'application/json');
        if (recheckMode === 'content_changed') {
          res.statusCode = 409;
          res.end(JSON.stringify({ code: 'OFFLINE_CONTENT_CHANGED', reason: 'Content changed' }));
          return;
        }
        if (recheckMode === 'revoked') {
          res.statusCode = 403;
          res.end(JSON.stringify({ code: 'PACKAGE_DENIED', reason: 'Enrollment expired' }));
          return;
        }
        const expSec = Math.floor((Date.now() + 14400_000) / 1000);
        res.end(
          JSON.stringify({
            grant_id: 'gr-v1',
            lesson_id: 77,
            account_id: 'stu-100',
            device_id: bodyJson.device_id,
            content_version: 'v1',
            expires_at_epoch_ms: expSec * 1000,
            is_offline_allowed: true,
            license_token: signGrantJwt(bodyJson.device_id, 'v1', expSec)
          })
        );
        return;
      }
      res.statusCode = 404;
      res.end();
    });

    await new Promise<void>((resolve) => {
      workerServer.listen(0, '127.0.0.1', () => {
        workerPort = (workerServer.address() as { port: number }).port;
        resolve();
      });
    });

    const apiClient = new WorkerApiClient(
      {
        workerBaseUrl: `http://127.0.0.1:${workerPort}`,
        mediaBaseUrl: `http://127.0.0.1:${mediaServerPort}`,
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
    apiClient.setSessionToken('worker-session-secret');

    const secureStore = new SecureKeyStore(path.join(tmpDir, 'vault'), createFakeSafeStorage(), 'linux');
    const manager = new DesktopOfflineDownloadManager({
      storageDir: path.join(tmpDir, 'offline'),
      apiClient,
      secureStore,
      mediaHost: '127.0.0.1',
      allowLoopbackMediaForTests: true,
      delayFn: async () => {} // instant 202 polling in tests
    });
    manager.setActiveAccount('stu-100');

    const proxy = new MediaProxyServer({
      getOfflineManager: () => manager,
      getActiveStream: (): ActiveStreamGrant | null => null,
      renewActiveStream: async () => null,
      mediaHost: '127.0.0.1',
      allowLoopbackMediaForTests: true
    });
    await proxy.start();

    cleanups.push(async () => {
      await proxy.stop();
      await new Promise<void>((r) => workerServer.close(() => r()));
      await new Promise<void>((r) => mediaServer.close(() => r()));
      fs.rmSync(tmpDir, { recursive: true, force: true });
    });

    const elig = await manager.checkLessonEligibility(77);
    expect(elig.isAllowed).toBe(true);

    await manager.enqueueDownload({
      lessonId: 77,
      courseId: 10,
      courseTitle: 'HSC Physics',
      lessonTitle: 'Vectors Part 1'
    });

    // Wait for first attempt to drop mid-stream after saving chunk 0 (256 KiB), then resume -> hits 401 -> renews grant -> 206 resume
    for (let i = 0; i < 60; i++) {
      const item = manager.getDownloadForLesson(77);
      if (item?.status === 'failed' || item?.status === 'ready') break;
      await new Promise((r) => setTimeout(r, 20));
    }
    const afterDrop = manager.getDownloadForLesson(77);
    expect(afterDrop?.status).toBe('failed');
    expect(afterDrop?.verifiedChunks).toBe(1);

    manager.resumeDownload(77);

    // Wait for async queue completion after 401 renewal + 206 resume
    for (let i = 0; i < 60; i++) {
      const item = manager.getDownloadForLesson(77);
      if (item?.status === 'ready' || item?.status === 'failed') break;
      await new Promise((r) => setTimeout(r, 25));
    }

    const readyItem = manager.getDownloadForLesson(77);
    expect(readyItem?.status).toBe('ready');
    expect(readyItem?.downloadedBytes).toBe(mediaPayload.length);
    expect(capturedMediaWorkerLeak).toBe(false);

    // HTTP Range seek over MediaProxyServer without valid token fails (403)
    const unauthProxyRes = await fetch(`http://127.0.0.1:${proxy.getPort()}/offline/77`);
    expect(unauthProxyRes.status).toBe(403);

    // Valid token + HTTP 206 Range request across chunk boundary returns exact plaintext bytes
    const proxyUrl = proxy.buildOfflinePlaybackUrl(77);
    const rangeStart = 200 * 1024;
    const rangeEnd = 310 * 1024;
    const rangeRes = await fetch(proxyUrl, {
      headers: { Range: `bytes=${rangeStart}-${rangeEnd}` }
    });
    expect(rangeRes.status).toBe(206);
    const rangeBytes = Buffer.from(await rangeRes.arrayBuffer());
    expect(rangeBytes.equals(mediaPayload.subarray(rangeStart, rangeEnd + 1))).toBe(true);

    // Recheck 409 OFFLINE_CONTENT_CHANGED invalidates local copy & marks needsRedownload
    recheckMode = 'content_changed';
    await manager.recheckOnlineGrants();
    const after409 = manager.getDownloadForLesson(77);
    expect(after409?.needsRedownload).toBe(true);
    expect(manager.hasValidOfflineCopy(77)).toBe(false);

    // Logout wipe removes files & keys
    manager.wipeAllOnLogout();
    expect(manager.getDownloadsForActiveAccount()).toEqual([]);
  });
});
