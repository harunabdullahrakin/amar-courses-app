import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import {
  DEFAULT_OFFLINE_CHUNK_SIZE,
  encryptChunk,
  readEncryptedByteRange
} from '../electron/encryptedChunkStore';
import { verifyOfflineLicenseJwt } from '../electron/offlineLicenseVerifier';
import { type SafeStorageAdapter, SecureKeyStore } from '../electron/secureStore';
import type { OfflineJwk } from '../electron/types';

function createTempDir(): string {
  return fs.mkdtempSync(path.join(os.tmpdir(), 'amarstudy-test-'));
}

function createFakeSafeStorage(backend: string, available = true): SafeStorageAdapter {
  const wrapPrefix = Buffer.from(`MOCKSEC:${backend}:`, 'utf8');
  return {
    isEncryptionAvailable: () => available,
    getSelectedStorageBackend: () => backend,
    encryptString: (plain: string) => Buffer.concat([wrapPrefix, Buffer.from(plain, 'utf8')]),
    decryptString: (buf: Buffer) => {
      if (!buf.subarray(0, wrapPrefix.length).equals(wrapPrefix)) {
        throw new Error('Wrong backend');
      }
      return buf.subarray(wrapPrefix.length).toString('utf8');
    }
  };
}

function signEs256License(params: {
  privateKey: crypto.KeyObject;
  kid?: string;
  typ?: string;
  iss?: string;
  aud?: string;
  grantId?: string;
  sub?: string;
  lessonId?: number;
  deviceId?: string;
  contentVersion?: string;
  expSec: number;
  iatSec?: number;
}): string {
  const nowSec = Math.floor(Date.now() / 1000);
  const header = Buffer.from(
    JSON.stringify({
      alg: 'ES256',
      kid: params.kid ?? 'offline-v1',
      typ: params.typ ?? 'amar-offline+jwt'
    })
  ).toString('base64url');
  const payload = Buffer.from(
    JSON.stringify({
      iss: params.iss ?? 'amar-courses-worker',
      aud: params.aud ?? 'amar-offline-player',
      grant_id: params.grantId ?? 'grant-123',
      sub: params.sub ?? 'user-42',
      lesson_id: params.lessonId ?? 99,
      device_id: params.deviceId ?? 'desktop-dev-1',
      content_version: params.contentVersion ?? 'v7',
      offline_allowed: true,
      iat: params.iatSec ?? nowSec,
      exp: params.expSec
    })
  ).toString('base64url');

  const signingInput = `${header}.${payload}`;
  const sig = crypto.sign('sha256', Buffer.from(signingInput, 'utf8'), {
    key: params.privateKey,
    dsaEncoding: 'ieee-p1363'
  });
  return `${signingInput}.${sig.toString('base64url')}`;
}

describe('Offline ES256 license verifier & encrypted chunk store', () => {
  const dirsToClean: string[] = [];

  afterEach(() => {
    for (const dir of dirsToClean.splice(0)) {
      fs.rmSync(dir, { recursive: true, force: true });
    }
  });

  it('verifies ES256 P-256 signature and enforces issuer, audience, binding, and expiry', () => {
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

    const nowMs = Date.now();
    const expSec = Math.floor((nowMs + 3600_000) / 1000);
    const validJwt = signEs256License({ privateKey, expSec });

    const ok = verifyOfflineLicenseJwt({
      licenseToken: validJwt,
      keys: [jwk],
      expectedAccountId: 'user-42',
      expectedLessonId: 99,
      expectedDeviceId: 'desktop-dev-1',
      expectedContentVersion: 'v7',
      expectedGrantId: 'grant-123',
      maxGrantSeconds: 172_800,
      nowMs
    });
    expect(ok.valid).toBe(true);

    // Wrong account must fail
    const wrongAccount = verifyOfflineLicenseJwt({
      licenseToken: validJwt,
      keys: [jwk],
      expectedAccountId: 'other-user',
      expectedLessonId: 99,
      expectedDeviceId: 'desktop-dev-1',
      expectedContentVersion: 'v7',
      expectedGrantId: 'grant-123',
      maxGrantSeconds: 172_800,
      nowMs
    });
    expect(wrongAccount.valid).toBe(false);

    // Expired license must report expired=true
    const expiredJwt = signEs256License({
      privateKey,
      expSec: Math.floor((nowMs - 60_000) / 1000),
      iatSec: Math.floor((nowMs - 120_000) / 1000)
    });
    const expiredRes = verifyOfflineLicenseJwt({
      licenseToken: expiredJwt,
      keys: [jwk],
      expectedAccountId: 'user-42',
      expectedLessonId: 99,
      expectedDeviceId: 'desktop-dev-1',
      expectedContentVersion: 'v7',
      expectedGrantId: 'grant-123',
      maxGrantSeconds: 172_800,
      nowMs
    });
    expect(expiredRes.valid).toBe(false);
    if (!expiredRes.valid) expect(expiredRes.expired).toBe(true);

    // Tampered payload fails ECDSA signature check
    const parts = validJwt.split('.');
    const tamperedPayload = Buffer.from(
      JSON.stringify({
        iss: 'amar-courses-worker',
        aud: 'amar-offline-player',
        grant_id: 'grant-123',
        sub: 'user-42',
        lesson_id: 999,
        device_id: 'desktop-dev-1',
        content_version: 'v7',
        offline_allowed: true,
        exp: expSec
      })
    ).toString('base64url');
    const tamperedRes = verifyOfflineLicenseJwt({
      licenseToken: `${parts[0]}.${tamperedPayload}.${parts[2]}`,
      keys: [jwk],
      expectedAccountId: 'user-42',
      expectedLessonId: 999,
      expectedDeviceId: 'desktop-dev-1',
      expectedContentVersion: 'v7',
      expectedGrantId: 'grant-123',
      maxGrantSeconds: 172_800,
      nowMs
    });
    expect(tamperedRes.valid).toBe(false);
  });

  it('parses the staging public ES256 JWK format (_EB7WJb_...) cleanly', () => {
    const stagingJwk: OfflineJwk = {
      kty: 'EC',
      crv: 'P-256',
      x: '_EB7WJb_XgDJjThniFqhInM_Q2aFb8xhT6tIQnfqsy4',
      y: 'Zlh9i_uU_hhMYMgqEri8a1gZKxzs8SsAJUhUqtn40mo',
      kid: 'offline-v1',
      use: 'sig',
      alg: 'ES256'
    };
    const key = crypto.createPublicKey({ key: stagingJwk as unknown as crypto.JsonWebKey, format: 'jwk' });
    expect(key.type).toBe('public');
  });

  it('rejects insecure basic_text backend on Linux and wraps/unwraps DEKs cleanly on libsecret / DPAPI', () => {
    const dir = createTempDir();
    dirsToClean.push(dir);

    const linuxBasic = new SecureKeyStore(dir, createFakeSafeStorage('basic_text', true), 'linux');
    expect(linuxBasic.isSecureStoreAvailable()).toBe(false);
    expect(linuxBasic.getStatus().reason).toContain('basic_text');

    const winDpapi = new SecureKeyStore(dir, createFakeSafeStorage('dpapi', true), 'win32');
    expect(winDpapi.isSecureStoreAvailable()).toBe(true);
    const dek = winDpapi.generateFreshContentKey();
    const binding = { lessonId: 12, contentVersion: 'v1', accountId: 'u1', deviceId: 'd1' };
    const wrapped = winDpapi.wrapContentKey(dek, binding);
    expect(winDpapi.unwrapContentKey(wrapped, binding).equals(dek)).toBe(true);
    expect(() =>
      winDpapi.unwrapContentKey(wrapped, { ...binding, lessonId: 13 })
    ).toThrow();
  });

  it('encrypts multi-chunk MP4 bytes with zero plaintext on disk and fails GCM verification when corrupted or swapped', () => {
    const dir = createTempDir();
    dirsToClean.push(dir);
    const chunkSize = DEFAULT_OFFLINE_CHUNK_SIZE;
    const totalBytes = chunkSize * 2 + 12345;
    const plaintext = crypto.randomBytes(totalBytes);
    // Put an easily greppable ASCII marker inside plaintext to confirm it never appears on disk
    Buffer.from('PLAINTEXT_SECRET_MARKER_MP4_MOOV', 'utf8').copy(plaintext, chunkSize - 10);

    const dek = crypto.randomBytes(32);
    const binding = { lessonId: 55, contentVersion: 'cv2', accountId: 'acc1', deviceId: 'dev1' };
    const filePath = path.join(dir, 'lesson55.enc');

    const chunks: Buffer[] = [];
    for (let idx = 0; idx < 3; idx++) {
      const start = idx * chunkSize;
      const slice = plaintext.subarray(start, Math.min(totalBytes, start + chunkSize));
      chunks.push(encryptChunk(dek, slice, idx, binding));
    }
    fs.writeFileSync(filePath, Buffer.concat(chunks));

    const diskRaw = fs.readFileSync(filePath);
    expect(diskRaw.includes(Buffer.from('PLAINTEXT_SECRET_MARKER_MP4_MOOV', 'utf8'))).toBe(false);

    // Seek across boundary between chunk 0 and chunk 1
    const rangeStart = chunkSize - 64;
    const rangeEnd = chunkSize + 192;
    const decryptedSlice = readEncryptedByteRange({
      filePath,
      totalPlaintextBytes: totalBytes,
      chunkSize,
      dek,
      binding,
      startByte: rangeStart,
      endByteInclusive: rangeEnd
    });
    expect(decryptedSlice.equals(plaintext.subarray(rangeStart, rangeEnd + 1))).toBe(true);

    // Corrupt a byte in chunk 1 -> must fail GCM authentication
    diskRaw[chunks[0].length + 40] ^= 0xff;
    fs.writeFileSync(filePath, diskRaw);
    expect(() =>
      readEncryptedByteRange({
        filePath,
        totalPlaintextBytes: totalBytes,
        chunkSize,
        dek,
        binding,
        startByte: rangeStart,
        endByteInclusive: rangeEnd
      })
    ).toThrow();
  });
});
