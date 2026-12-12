"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
exports.DesktopOfflineDownloadManager = void 0;
const node_events_1 = require("node:events");
const node_fs_1 = __importDefault(require("node:fs"));
const node_path_1 = __importDefault(require("node:path"));
const encryptedChunkStore_1 = require("./encryptedChunkStore");
const offlineLicenseVerifier_1 = require("./offlineLicenseVerifier");
const workerApiClient_1 = require("./workerApiClient");
const CAPABILITIES_CACHE_TTL_MS = 6 * 60 * 60 * 1000;
const MAX_MEDIA_BEARER_RENEWALS = 5;
const MAX_PREPARE_POLLS = 120;
const MEDIA_BEARER_REFRESH_LEAD_MS = 15_000;
class DesktopOfflineDownloadManager extends node_events_1.EventEmitter {
    storageDir;
    queueFilePath;
    apiClient;
    secureStore;
    capabilitiesStore;
    mediaHost;
    allowLoopbackMediaForTests;
    clockMs;
    delayFn;
    activeAccountId = null;
    itemsByKey = new Map();
    activeControllers = new Map();
    runningQueue = false;
    capabilitiesSnapshot = null;
    constructor(params) {
        super();
        this.storageDir = params.storageDir;
        node_fs_1.default.mkdirSync(this.storageDir, { recursive: true });
        this.queueFilePath = node_path_1.default.join(this.storageDir, 'offline_queue_v1.json');
        this.apiClient = params.apiClient;
        this.secureStore = params.secureStore;
        this.capabilitiesStore = new offlineLicenseVerifier_1.OfflineCapabilitiesStore(this.storageDir);
        this.mediaHost = params.mediaHost;
        this.allowLoopbackMediaForTests = params.allowLoopbackMediaForTests ?? false;
        this.clockMs = params.clockMs ?? (() => Date.now());
        this.delayFn = params.delayFn ?? ((ms) => new Promise((r) => setTimeout(r, ms)));
        this.capabilitiesSnapshot = this.capabilitiesStore.load();
        this.loadQueueFromDisk();
    }
    isPersistentOfflineSupported() {
        const sec = this.secureStore.getStatus();
        if (!sec.available) {
            return { supported: false, reason: sec.reason };
        }
        if (this.capabilitiesSnapshot && !this.capabilitiesSnapshot.supported) {
            return { supported: false, reason: 'Offline downloads are currently unavailable on this server.' };
        }
        return { supported: true, reason: null };
    }
    setActiveAccount(accountId) {
        const next = accountId?.trim() || null;
        if (this.activeAccountId === next) {
            this.publish();
            return;
        }
        // Abort any running downloads for previous account
        for (const ctrl of this.activeControllers.values()) {
            ctrl.abort();
        }
        this.activeControllers.clear();
        this.activeAccountId = next;
        this.enforceExpiry();
        this.publish();
    }
    getDownloadsForActiveAccount() {
        if (!this.activeAccountId)
            return [];
        return Array.from(this.itemsByKey.values())
            .filter((i) => i.accountId === this.activeAccountId)
            .sort((a, b) => b.updatedAtMs - a.updatedAtMs);
    }
    getDownloadForLesson(lessonId) {
        if (!this.activeAccountId)
            return null;
        return this.itemsByKey.get(this.itemKey(this.activeAccountId, lessonId)) ?? null;
    }
    getTotalStorageUsedBytes() {
        return this.getDownloadsForActiveAccount().reduce((sum, item) => {
            if (!item.ciphertextPath)
                return sum;
            try {
                const stat = node_fs_1.default.statSync(item.ciphertextPath);
                return sum + stat.size;
            }
            catch {
                return sum;
            }
        }, 0);
    }
    async refreshCapabilities(force = false) {
        const existing = this.capabilitiesSnapshot ?? this.capabilitiesStore.load();
        const now = this.clockMs();
        if (!force && existing && existing.supported && existing.keys.length > 0 && now - existing.fetchedAtEpochMs < CAPABILITIES_CACHE_TTL_MS) {
            this.capabilitiesSnapshot = existing;
            return existing;
        }
        const res = await this.apiClient.fetchOfflineCapabilities();
        if (res) {
            this.capabilitiesSnapshot = res.snapshot;
            this.capabilitiesStore.save(res.snapshot);
            return res.snapshot;
        }
        return existing;
    }
    async checkLessonEligibility(lessonId) {
        const sec = this.secureStore.getStatus();
        if (!sec.available) {
            return { lessonId, isAllowed: false, reason: sec.reason };
        }
        const caps = await this.refreshCapabilities(false);
        if (caps && !caps.supported) {
            return { lessonId, isAllowed: false, reason: 'Offline downloads are currently unavailable on this server.' };
        }
        return this.apiClient.checkLessonOfflineEligibility(lessonId);
    }
    hasValidOfflineCopy(lessonId) {
        const accountId = this.activeAccountId;
        if (!accountId || !this.secureStore.isSecureStoreAvailable())
            return false;
        const key = this.itemKey(accountId, lessonId);
        const item = this.itemsByKey.get(key);
        if (!item || item.status !== 'ready' || item.needsRedownload || item.accessRevoked)
            return false;
        const deviceId = this.secureStore.getOrCreateDeviceId();
        if (item.deviceId !== deviceId)
            return false;
        const now = this.clockMs();
        if (item.expiresAtEpochMs <= 0 || now >= item.expiresAtEpochMs) {
            this.itemsByKey.set(key, {
                ...item,
                status: 'expired',
                errorMessage: 'Offline access has expired. Connect to the internet to renew.',
                updatedAtMs: now
            });
            this.persistAndPublish();
            return false;
        }
        if (item.licenseToken) {
            const caps = this.capabilitiesSnapshot ?? this.capabilitiesStore.load();
            if (!caps || !caps.supported || caps.keys.length === 0)
                return false;
            const verified = (0, offlineLicenseVerifier_1.verifyOfflineLicenseJwt)({
                licenseToken: item.licenseToken,
                keys: caps.keys,
                expectedAccountId: accountId,
                expectedLessonId: lessonId,
                expectedDeviceId: deviceId,
                expectedContentVersion: item.contentVersion,
                expectedGrantId: item.grantId || null,
                maxGrantSeconds: caps.grantMaxSeconds,
                nowMs: now
            });
            if (!verified.valid) {
                if (verified.expired) {
                    this.itemsByKey.set(key, {
                        ...item,
                        status: 'expired',
                        errorMessage: verified.reason,
                        updatedAtMs: now
                    });
                    this.persistAndPublish();
                }
                return false;
            }
        }
        return this.isSafePrivatePath(item.ciphertextPath) && node_fs_1.default.existsSync(item.ciphertextPath);
    }
    resolveForPlayback(lessonId) {
        const accountId = this.activeAccountId;
        if (!accountId)
            throw new Error('Sign in required for offline playback.');
        const sec = this.secureStore.getStatus();
        if (!sec.available)
            throw new Error(sec.reason ?? 'OS credential storage is unavailable.');
        const deviceId = this.secureStore.getOrCreateDeviceId();
        const key = this.itemKey(accountId, lessonId);
        const item = this.itemsByKey.get(key);
        if (!item || item.status !== 'ready' || item.needsRedownload || item.accessRevoked) {
            throw new Error('Offline download is not ready or must be re-downloaded.');
        }
        const now = this.clockMs();
        if (item.expiresAtEpochMs <= 0 || now >= item.expiresAtEpochMs) {
            this.itemsByKey.set(key, {
                ...item,
                status: 'expired',
                errorMessage: 'Offline access has expired. Connect to the internet to renew.',
                updatedAtMs: now
            });
            this.persistAndPublish();
            throw new Error('Offline access has expired. Connect to the internet to renew.');
        }
        const caps = this.capabilitiesSnapshot ?? this.capabilitiesStore.load();
        if (!caps || !caps.supported || caps.keys.length === 0) {
            throw new Error('Offline verification keys are unavailable. Go online to verify.');
        }
        const verified = (0, offlineLicenseVerifier_1.verifyOfflineLicenseJwt)({
            licenseToken: item.licenseToken,
            keys: caps.keys,
            expectedAccountId: accountId,
            expectedLessonId: lessonId,
            expectedDeviceId: deviceId,
            expectedContentVersion: item.contentVersion,
            expectedGrantId: item.grantId || null,
            maxGrantSeconds: caps.grantMaxSeconds,
            nowMs: now
        });
        if (!verified.valid) {
            if (verified.expired) {
                this.itemsByKey.set(key, {
                    ...item,
                    status: 'expired',
                    errorMessage: verified.reason,
                    updatedAtMs: now
                });
                this.persistAndPublish();
            }
            throw new Error(verified.reason);
        }
        if (!this.isSafePrivatePath(item.ciphertextPath) || !node_fs_1.default.existsSync(item.ciphertextPath)) {
            throw new Error('Offline encrypted media file is missing.');
        }
        const binding = {
            lessonId,
            contentVersion: item.contentVersion,
            accountId,
            deviceId
        };
        const dek = this.secureStore.unwrapContentKey({ ivBase64: item.wrappedKeyIvBase64, cipherBase64: item.wrappedKeyCipherBase64 }, binding);
        return { item, dek, binding };
    }
    readPlaintextRange(lessonId, startByte, endByteInclusive) {
        const desc = this.resolveForPlayback(lessonId);
        try {
            const totalBytes = desc.item.downloadedBytes;
            const chunkBuf = (0, encryptedChunkStore_1.readEncryptedByteRange)({
                filePath: desc.item.ciphertextPath,
                totalPlaintextBytes: totalBytes,
                chunkSize: desc.item.chunkSize,
                dek: desc.dek,
                binding: desc.binding,
                startByte,
                endByteInclusive
            });
            return {
                buffer: chunkBuf,
                totalBytes,
                mimeType: desc.item.mimeType || 'video/mp4'
            };
        }
        finally {
            desc.dek.fill(0);
        }
    }
    async enqueueDownload(params) {
        const accountId = this.activeAccountId;
        if (!accountId)
            throw new Error('Sign in to download lessons for offline playback.');
        const sec = this.secureStore.getStatus();
        if (!sec.available)
            throw new Error(sec.reason ?? 'OS credential storage unavailable.');
        const deviceId = this.secureStore.getOrCreateDeviceId();
        const key = this.itemKey(accountId, params.lessonId);
        const existing = this.itemsByKey.get(key);
        const now = this.clockMs();
        const item = {
            accountId,
            deviceId,
            lessonId: params.lessonId,
            courseId: params.courseId,
            courseTitle: params.courseTitle,
            lessonTitle: params.lessonTitle,
            contentVersion: existing?.contentVersion ?? '',
            status: 'queued',
            downloadedBytes: existing?.downloadedBytes ?? 0,
            totalBytes: existing?.totalBytes ?? null,
            verifiedChunks: existing?.verifiedChunks ?? 0,
            totalChunks: existing?.totalChunks ?? null,
            chunkSize: existing?.chunkSize ?? encryptedChunkStore_1.DEFAULT_OFFLINE_CHUNK_SIZE,
            expiresAtEpochMs: existing?.expiresAtEpochMs ?? 0,
            grantId: existing?.grantId ?? '',
            licenseToken: existing?.licenseToken ?? '',
            downloadExpiresAtEpochMs: existing?.downloadExpiresAtEpochMs ?? null,
            preparingPhase: null,
            preparingProgressPercent: null,
            needsRedownload: false,
            accessRevoked: false,
            ciphertextPath: existing?.ciphertextPath ?? '',
            wrappedKeyIvBase64: existing?.wrappedKeyIvBase64 ?? '',
            wrappedKeyCipherBase64: existing?.wrappedKeyCipherBase64 ?? '',
            downloadUrl: existing?.downloadUrl ?? '',
            mimeType: existing?.mimeType ?? 'video/mp4',
            errorMessage: null,
            updatedAtMs: now
        };
        this.itemsByKey.set(key, item);
        this.persistAndPublish();
        void this.pumpQueue();
        return item;
    }
    pauseDownload(lessonId) {
        const accountId = this.activeAccountId;
        if (!accountId)
            return;
        const key = this.itemKey(accountId, lessonId);
        const ctrl = this.activeControllers.get(key);
        if (ctrl) {
            ctrl.abort();
            this.activeControllers.delete(key);
        }
        const existing = this.itemsByKey.get(key);
        if (existing && (existing.status === 'queued' || existing.status === 'downloading')) {
            this.itemsByKey.set(key, {
                ...existing,
                status: 'paused',
                preparingPhase: null,
                preparingProgressPercent: null,
                updatedAtMs: this.clockMs()
            });
            this.persistAndPublish();
        }
    }
    resumeDownload(lessonId) {
        const accountId = this.activeAccountId;
        if (!accountId)
            return;
        const key = this.itemKey(accountId, lessonId);
        const existing = this.itemsByKey.get(key);
        if (!existing || existing.accessRevoked)
            return;
        if (existing.needsRedownload) {
            this.safeDeleteFile(existing.ciphertextPath);
        }
        this.itemsByKey.set(key, {
            ...existing,
            status: 'queued',
            downloadedBytes: existing.needsRedownload ? 0 : existing.downloadedBytes,
            verifiedChunks: existing.needsRedownload ? 0 : existing.verifiedChunks,
            wrappedKeyIvBase64: existing.needsRedownload ? '' : existing.wrappedKeyIvBase64,
            wrappedKeyCipherBase64: existing.needsRedownload ? '' : existing.wrappedKeyCipherBase64,
            licenseToken: existing.needsRedownload ? '' : existing.licenseToken,
            needsRedownload: false,
            errorMessage: null,
            updatedAtMs: this.clockMs()
        });
        this.persistAndPublish();
        void this.pumpQueue();
    }
    deleteDownload(lessonId) {
        const accountId = this.activeAccountId;
        if (!accountId)
            return;
        const key = this.itemKey(accountId, lessonId);
        const ctrl = this.activeControllers.get(key);
        if (ctrl) {
            ctrl.abort();
            this.activeControllers.delete(key);
        }
        const existing = this.itemsByKey.get(key);
        if (existing) {
            this.safeDeleteFile(existing.ciphertextPath);
            this.itemsByKey.delete(key);
            this.persistAndPublish();
        }
    }
    clearAccountDownloads(accountId) {
        const clean = accountId.trim();
        if (!clean)
            return;
        for (const [key, item] of Array.from(this.itemsByKey.entries())) {
            if (item.accountId === clean) {
                const ctrl = this.activeControllers.get(key);
                if (ctrl) {
                    ctrl.abort();
                    this.activeControllers.delete(key);
                }
                this.safeDeleteFile(item.ciphertextPath);
                this.itemsByKey.delete(key);
            }
        }
        this.persistAndPublish();
    }
    wipeAllOnLogout() {
        for (const ctrl of this.activeControllers.values()) {
            ctrl.abort();
        }
        this.activeControllers.clear();
        for (const item of this.itemsByKey.values()) {
            this.safeDeleteFile(item.ciphertextPath);
        }
        this.itemsByKey.clear();
        this.secureStore.wipeMasterKey();
        this.activeAccountId = null;
        this.persistAndPublish();
    }
    enforceExpiry() {
        const now = this.clockMs();
        let changed = false;
        for (const [key, item] of this.itemsByKey.entries()) {
            if (item.status === 'ready' && (item.expiresAtEpochMs <= 0 || now >= item.expiresAtEpochMs)) {
                this.itemsByKey.set(key, {
                    ...item,
                    status: 'expired',
                    errorMessage: 'Offline access has expired. Connect to the internet to renew.',
                    updatedAtMs: now
                });
                changed = true;
            }
        }
        if (changed)
            this.persistAndPublish();
    }
    async recheckOnlineGrants() {
        const accountId = this.activeAccountId;
        if (!accountId)
            return;
        this.enforceExpiry();
        await this.refreshCapabilities(false);
        const deviceId = this.secureStore.getOrCreateDeviceId();
        const candidates = Array.from(this.itemsByKey.values()).filter((i) => i.accountId === accountId &&
            Boolean(i.contentVersion) &&
            (i.status === 'ready' || (i.status === 'expired' && !i.needsRedownload)));
        for (const item of candidates) {
            const key = this.itemKey(accountId, item.lessonId);
            const recheck = await this.apiClient.recheckLessonOfflineGrant(item.lessonId, accountId, deviceId, item.contentVersion);
            if (recheck.kind === 'valid') {
                const caps = this.capabilitiesSnapshot ?? (await this.refreshCapabilities(true));
                if (!caps || !caps.supported || caps.keys.length === 0)
                    continue;
                const verified = (0, offlineLicenseVerifier_1.verifyOfflineLicenseJwt)({
                    licenseToken: recheck.licenseToken,
                    keys: caps.keys,
                    expectedAccountId: accountId,
                    expectedLessonId: item.lessonId,
                    expectedDeviceId: deviceId,
                    expectedContentVersion: recheck.contentVersion,
                    expectedGrantId: recheck.grantId,
                    maxGrantSeconds: caps.grantMaxSeconds,
                    nowMs: this.clockMs()
                });
                if (verified.valid) {
                    const respExp = resolveExpiryMs(recheck.expiresAtEpochMs, recheck.expiresAtIso) ?? verified.license.expiresAtEpochMs;
                    const effExp = Math.min(respExp, verified.license.expiresAtEpochMs);
                    const hasFile = item.ciphertextPath && node_fs_1.default.existsSync(item.ciphertextPath) && Boolean(item.wrappedKeyCipherBase64);
                    this.itemsByKey.set(key, {
                        ...item,
                        status: hasFile && this.clockMs() < effExp ? 'ready' : item.status,
                        expiresAtEpochMs: effExp,
                        licenseToken: recheck.licenseToken || item.licenseToken,
                        grantId: recheck.grantId || item.grantId,
                        errorMessage: hasFile && this.clockMs() < effExp ? null : item.errorMessage,
                        updatedAtMs: this.clockMs()
                    });
                    this.persistAndPublish();
                }
                else if (verified.expired) {
                    this.itemsByKey.set(key, {
                        ...item,
                        status: 'expired',
                        errorMessage: verified.reason,
                        updatedAtMs: this.clockMs()
                    });
                    this.persistAndPublish();
                }
                else {
                    this.safeDeleteFile(item.ciphertextPath);
                    this.itemsByKey.set(key, {
                        ...item,
                        status: 'failed',
                        downloadedBytes: 0,
                        verifiedChunks: 0,
                        wrappedKeyIvBase64: '',
                        wrappedKeyCipherBase64: '',
                        licenseToken: '',
                        accessRevoked: true,
                        errorMessage: verified.reason,
                        updatedAtMs: this.clockMs()
                    });
                    this.persistAndPublish();
                }
            }
            else if (recheck.kind === 'content_changed') {
                this.safeDeleteFile(item.ciphertextPath);
                this.itemsByKey.set(key, {
                    ...item,
                    status: 'expired',
                    downloadedBytes: 0,
                    verifiedChunks: 0,
                    wrappedKeyIvBase64: '',
                    wrappedKeyCipherBase64: '',
                    licenseToken: '',
                    needsRedownload: true,
                    accessRevoked: false,
                    errorMessage: recheck.reason,
                    updatedAtMs: this.clockMs()
                });
                this.persistAndPublish();
            }
            else if (recheck.kind === 'revoked') {
                this.safeDeleteFile(item.ciphertextPath);
                this.itemsByKey.set(key, {
                    ...item,
                    status: 'failed',
                    downloadedBytes: 0,
                    verifiedChunks: 0,
                    wrappedKeyIvBase64: '',
                    wrappedKeyCipherBase64: '',
                    licenseToken: '',
                    accessRevoked: true,
                    needsRedownload: false,
                    errorMessage: recheck.reason,
                    updatedAtMs: this.clockMs()
                });
                this.persistAndPublish();
            }
            else if (recheck.kind === 'expired') {
                this.itemsByKey.set(key, {
                    ...item,
                    status: 'expired',
                    errorMessage: recheck.reason,
                    updatedAtMs: this.clockMs()
                });
                this.persistAndPublish();
            }
        }
    }
    async pumpQueue() {
        if (this.runningQueue)
            return;
        this.runningQueue = true;
        try {
            while (true) {
                const accountId = this.activeAccountId;
                if (!accountId)
                    break;
                const nextItem = Array.from(this.itemsByKey.values()).find((i) => i.accountId === accountId && i.status === 'queued');
                if (!nextItem)
                    break;
                await this.executeDownloadForLesson(nextItem.lessonId);
            }
        }
        finally {
            this.runningQueue = false;
        }
    }
    async executeDownloadForLesson(lessonId) {
        const accountId = this.activeAccountId;
        if (!accountId)
            return;
        const key = this.itemKey(accountId, lessonId);
        const initial = this.itemsByKey.get(key);
        if (!initial)
            return;
        if (!this.secureStore.isSecureStoreAvailable()) {
            this.markFailed(key, this.secureStore.getStatus().reason ?? 'OS credential storage unavailable.');
            return;
        }
        const deviceId = this.secureStore.getOrCreateDeviceId();
        const ctrl = new AbortController();
        this.activeControllers.set(key, ctrl);
        let rawDek = null;
        try {
            this.updateItem(key, {
                status: 'downloading',
                preparingPhase: null,
                preparingProgressPercent: null,
                needsRedownload: false,
                accessRevoked: false,
                errorMessage: null
            });
            let grant = await this.awaitVerifiedGrant(key, lessonId, accountId, deviceId, ctrl.signal);
            if (!grant)
                return;
            const chunkSize = Math.max(1024, initial.chunkSize || encryptedChunkStore_1.DEFAULT_OFFLINE_CHUNK_SIZE);
            const targetPath = node_path_1.default.join(this.storageDir, `${sanitizeFileSegment(accountId)}_${lessonId}.enc`);
            const canResume = initial.contentVersion === grant.contentVersion &&
                initial.verifiedChunks > 0 &&
                initial.ciphertextPath === targetPath &&
                Boolean(initial.wrappedKeyIvBase64) &&
                Boolean(initial.wrappedKeyCipherBase64) &&
                node_fs_1.default.existsSync(targetPath);
            let binding = {
                lessonId,
                contentVersion: grant.contentVersion,
                accountId,
                deviceId
            };
            let currentVerifiedChunks = 0;
            let currentDownloadedBytes = 0;
            let wrappedKey = { ivBase64: initial.wrappedKeyIvBase64, cipherBase64: initial.wrappedKeyCipherBase64 };
            if (canResume) {
                try {
                    rawDek = this.secureStore.unwrapContentKey(wrappedKey, binding);
                    currentVerifiedChunks = initial.verifiedChunks;
                    currentDownloadedBytes = currentVerifiedChunks * chunkSize;
                }
                catch {
                    this.safeDeleteFile(targetPath);
                    rawDek = this.secureStore.generateFreshContentKey();
                    wrappedKey = this.secureStore.wrapContentKey(rawDek, binding);
                }
            }
            else {
                this.safeDeleteFile(initial.ciphertextPath);
                rawDek = this.secureStore.generateFreshContentKey();
                wrappedKey = this.secureStore.wrapContentKey(rawDek, binding);
            }
            let renewalCount = 0;
            while (true) {
                if (ctrl.signal.aborted)
                    return;
                this.updateItem(key, {
                    contentVersion: grant.contentVersion,
                    totalBytes: grant.totalBytes ?? this.itemsByKey.get(key)?.totalBytes ?? null,
                    downloadedBytes: currentDownloadedBytes,
                    verifiedChunks: currentVerifiedChunks,
                    expiresAtEpochMs: grant.effectiveExpiryMs,
                    grantId: grant.grantId,
                    licenseToken: grant.licenseToken,
                    downloadExpiresAtEpochMs: grant.downloadExpiresAtEpochMs,
                    preparingPhase: null,
                    preparingProgressPercent: null,
                    ciphertextPath: targetPath,
                    wrappedKeyIvBase64: wrappedKey.ivBase64,
                    wrappedKeyCipherBase64: wrappedKey.cipherBase64,
                    downloadUrl: grant.downloadUrl,
                    mimeType: grant.mimeType
                });
                // Strict origin check before sending media Authorization
                if (!(0, workerApiClient_1.isApprovedMediaHttpsUrl)(grant.downloadUrl, this.mediaHost, this.allowLoopbackMediaForTests)) {
                    this.markFailed(key, 'Blocked unapproved media download origin.');
                    return;
                }
                const headers = new Headers();
                if (grant.mediaAuthHeader) {
                    headers.set('Authorization', grant.mediaAuthHeader);
                }
                if (currentDownloadedBytes > 0) {
                    headers.set('Range', `bytes=${currentDownloadedBytes}-`);
                }
                const response = await fetch(grant.downloadUrl, {
                    method: 'GET',
                    headers,
                    redirect: 'manual',
                    signal: ctrl.signal
                });
                // Reject cross-origin redirects rather than leaking media bearer
                if (response.status >= 300 && response.status < 400) {
                    this.markFailed(key, 'Blocked redirect during offline media download.');
                    return;
                }
                if (response.status === 401 && renewalCount < MAX_MEDIA_BEARER_RENEWALS) {
                    renewalCount++;
                    const renewed = await this.awaitVerifiedGrant(key, lessonId, accountId, deviceId, ctrl.signal);
                    if (!renewed)
                        return;
                    if (renewed.contentVersion !== grant.contentVersion) {
                        this.safeDeleteFile(targetPath);
                        rawDek.fill(0);
                        binding = { lessonId, contentVersion: renewed.contentVersion, accountId, deviceId };
                        rawDek = this.secureStore.generateFreshContentKey();
                        wrappedKey = this.secureStore.wrapContentKey(rawDek, binding);
                        currentVerifiedChunks = 0;
                        currentDownloadedBytes = 0;
                    }
                    grant = renewed;
                    continue;
                }
                if (!response.ok && response.status !== 206) {
                    this.markFailed(key, `Download failed (HTTP ${response.status}).`);
                    return;
                }
                // Server ignored Range and returned 200 OK -> restart cleanly with fresh key
                if (currentDownloadedBytes > 0 && response.status === 200) {
                    this.safeDeleteFile(targetPath);
                    rawDek.fill(0);
                    rawDek = this.secureStore.generateFreshContentKey();
                    wrappedKey = this.secureStore.wrapContentKey(rawDek, binding);
                    currentVerifiedChunks = 0;
                    currentDownloadedBytes = 0;
                }
                const contentLenHeader = Number.parseInt(response.headers.get('content-length') || '', 10);
                const resolvedTotalBytes = response.status === 206 && Number.isFinite(contentLenHeader) && contentLenHeader > 0
                    ? currentDownloadedBytes + contentLenHeader
                    : response.status === 200 && Number.isFinite(contentLenHeader) && contentLenHeader > 0
                        ? contentLenHeader
                        : grant.totalBytes;
                if (resolvedTotalBytes) {
                    this.updateItem(key, {
                        totalBytes: resolvedTotalBytes,
                        totalChunks: Math.ceil(resolvedTotalBytes / chunkSize)
                    });
                }
                const body = response.body;
                if (!body) {
                    this.markFailed(key, 'Empty response body from media server.');
                    return;
                }
                const fd = node_fs_1.default.openSync(targetPath, node_fs_1.default.existsSync(targetPath) ? 'r+' : 'w+');
                let pending = Buffer.alloc(0);
                let shouldRenewMidStream = false;
                try {
                    const resumeOffset = (0, encryptedChunkStore_1.chunkFileOffset)(currentVerifiedChunks, chunkSize);
                    node_fs_1.default.ftruncateSync(fd, resumeOffset);
                    const reader = body.getReader();
                    while (true) {
                        if (ctrl.signal.aborted)
                            return;
                        if (grant.downloadExpiresAtEpochMs &&
                            this.clockMs() >= grant.downloadExpiresAtEpochMs - MEDIA_BEARER_REFRESH_LEAD_MS &&
                            renewalCount < MAX_MEDIA_BEARER_RENEWALS &&
                            pending.length === 0 &&
                            currentVerifiedChunks > 0) {
                            renewalCount++;
                            shouldRenewMidStream = true;
                            await reader.cancel();
                            break;
                        }
                        const { done, value } = await reader.read();
                        if (done)
                            break;
                        if (!value || value.length === 0)
                            continue;
                        pending = Buffer.concat([pending, Buffer.from(value)]);
                        while (pending.length >= chunkSize) {
                            const plainChunk = pending.subarray(0, chunkSize);
                            pending = pending.subarray(chunkSize);
                            const frame = (0, encryptedChunkStore_1.encryptChunk)(rawDek, plainChunk, currentVerifiedChunks, binding);
                            const offset = (0, encryptedChunkStore_1.chunkFileOffset)(currentVerifiedChunks, chunkSize);
                            node_fs_1.default.writeSync(fd, frame, 0, frame.length, offset);
                            currentVerifiedChunks++;
                            currentDownloadedBytes += plainChunk.length;
                            this.updateItem(key, {
                                downloadedBytes: currentDownloadedBytes,
                                verifiedChunks: currentVerifiedChunks
                            });
                        }
                    }
                    if (!shouldRenewMidStream && pending.length > 0) {
                        const frame = (0, encryptedChunkStore_1.encryptChunk)(rawDek, pending, currentVerifiedChunks, binding);
                        const offset = (0, encryptedChunkStore_1.chunkFileOffset)(currentVerifiedChunks, chunkSize);
                        node_fs_1.default.writeSync(fd, frame, 0, frame.length, offset);
                        currentVerifiedChunks++;
                        currentDownloadedBytes += pending.length;
                        pending = Buffer.alloc(0);
                    }
                    node_fs_1.default.fsyncSync(fd);
                }
                finally {
                    node_fs_1.default.closeSync(fd);
                    pending.fill(0);
                }
                if (shouldRenewMidStream) {
                    const renewed = await this.awaitVerifiedGrant(key, lessonId, accountId, deviceId, ctrl.signal);
                    if (!renewed)
                        return;
                    if (renewed.contentVersion !== grant.contentVersion) {
                        this.safeDeleteFile(targetPath);
                        rawDek.fill(0);
                        binding = { lessonId, contentVersion: renewed.contentVersion, accountId, deviceId };
                        rawDek = this.secureStore.generateFreshContentKey();
                        wrappedKey = this.secureStore.wrapContentKey(rawDek, binding);
                        currentVerifiedChunks = 0;
                        currentDownloadedBytes = 0;
                    }
                    grant = renewed;
                    continue;
                }
                if (currentDownloadedBytes <= 0 || currentVerifiedChunks <= 0) {
                    this.markFailed(key, 'Downloaded stream contained no media bytes.');
                    return;
                }
                this.updateItem(key, {
                    status: 'verifying',
                    downloadedBytes: currentDownloadedBytes,
                    totalBytes: resolvedTotalBytes ?? currentDownloadedBytes,
                    verifiedChunks: currentVerifiedChunks,
                    totalChunks: currentVerifiedChunks
                });
                // Verify first & last chunk decrypt cleanly with GCM authentication
                (0, encryptedChunkStore_1.readEncryptedByteRange)({
                    filePath: targetPath,
                    totalPlaintextBytes: currentDownloadedBytes,
                    chunkSize,
                    dek: rawDek,
                    binding,
                    startByte: 0,
                    endByteInclusive: Math.min(31, currentDownloadedBytes - 1)
                });
                if (currentDownloadedBytes > 1) {
                    (0, encryptedChunkStore_1.readEncryptedByteRange)({
                        filePath: targetPath,
                        totalPlaintextBytes: currentDownloadedBytes,
                        chunkSize,
                        dek: rawDek,
                        binding,
                        startByte: Math.max(0, currentDownloadedBytes - 32),
                        endByteInclusive: currentDownloadedBytes - 1
                    });
                }
                this.updateItem(key, {
                    status: 'ready',
                    downloadedBytes: currentDownloadedBytes,
                    totalBytes: currentDownloadedBytes,
                    verifiedChunks: currentVerifiedChunks,
                    totalChunks: currentVerifiedChunks,
                    preparingPhase: null,
                    preparingProgressPercent: null,
                    needsRedownload: false,
                    accessRevoked: false,
                    errorMessage: null
                });
                return;
            }
        }
        catch (err) {
            if (ctrl.signal.aborted) {
                const latest = this.itemsByKey.get(key);
                if (latest && latest.status === 'downloading') {
                    this.updateItem(key, { status: 'paused', preparingPhase: null, preparingProgressPercent: null });
                }
                return;
            }
            this.markFailed(key, err instanceof Error ? err.message : 'Offline download failed.');
        }
        finally {
            rawDek?.fill(0);
            this.activeControllers.delete(key);
        }
    }
    async awaitVerifiedGrant(key, lessonId, accountId, deviceId, signal) {
        let caps = (await this.refreshCapabilities(false)) ?? (await this.refreshCapabilities(true));
        if (!caps || !caps.supported || caps.keys.length === 0) {
            this.markFailed(key, 'Offline downloads are currently unavailable on this server.');
            return null;
        }
        for (let poll = 0; poll <= MAX_PREPARE_POLLS; poll++) {
            if (signal.aborted)
                return null;
            const res = await this.apiClient.requestLessonOfflineGrant(lessonId, deviceId);
            if (res.kind === 'preparing') {
                if (poll === MAX_PREPARE_POLLS) {
                    this.markFailed(key, 'Video preparation for offline download timed out. Click Retry to check again.');
                    return null;
                }
                this.updateItem(key, {
                    status: 'downloading',
                    preparingPhase: res.phase ?? res.message,
                    preparingProgressPercent: res.progressPercent,
                    errorMessage: null
                });
                await this.delayFn(res.retryAfterSeconds * 1000);
                continue;
            }
            if (res.kind === 'denied') {
                this.updateItem(key, {
                    status: 'failed',
                    accessRevoked: true,
                    preparingPhase: null,
                    preparingProgressPercent: null,
                    errorMessage: res.reason
                });
                return null;
            }
            if (res.kind === 'error') {
                this.markFailed(key, res.message);
                return null;
            }
            const g = res.grant;
            if (!g.grantId || !g.contentVersion || !g.downloadUrl || !g.licenseToken) {
                this.markFailed(key, 'Incomplete offline grant response from server.');
                return null;
            }
            if (g.accountId !== accountId || g.deviceId !== deviceId || g.lessonId !== lessonId) {
                this.markFailed(key, 'Offline grant binding did not match this account, device, or lesson.');
                return null;
            }
            if (!(0, workerApiClient_1.isApprovedMediaHttpsUrl)(g.downloadUrl, this.mediaHost, this.allowLoopbackMediaForTests)) {
                this.markFailed(key, 'Blocked unapproved media download origin.');
                return null;
            }
            const mediaAuthHeader = g.headers.Authorization || '';
            if (!mediaAuthHeader.startsWith('Bearer ') || mediaAuthHeader.length <= 7) {
                this.markFailed(key, 'Offline grant is missing a valid media bearer header.');
                return null;
            }
            if (mediaAuthHeader.slice(7).trim() === g.licenseToken.trim()) {
                this.markFailed(key, 'Offline license token and media bearer must be separate credentials.');
                return null;
            }
            const now = this.clockMs();
            let verified = (0, offlineLicenseVerifier_1.verifyOfflineLicenseJwt)({
                licenseToken: g.licenseToken,
                keys: caps.keys,
                expectedAccountId: accountId,
                expectedLessonId: lessonId,
                expectedDeviceId: deviceId,
                expectedContentVersion: g.contentVersion,
                expectedGrantId: g.grantId,
                maxGrantSeconds: caps.grantMaxSeconds,
                nowMs: now
            });
            if (!verified.valid && !verified.expired) {
                const refreshedCaps = await this.refreshCapabilities(true);
                if (refreshedCaps && refreshedCaps.supported && refreshedCaps.keys.length > 0) {
                    caps = refreshedCaps;
                    verified = (0, offlineLicenseVerifier_1.verifyOfflineLicenseJwt)({
                        licenseToken: g.licenseToken,
                        keys: caps.keys,
                        expectedAccountId: accountId,
                        expectedLessonId: lessonId,
                        expectedDeviceId: deviceId,
                        expectedContentVersion: g.contentVersion,
                        expectedGrantId: g.grantId,
                        maxGrantSeconds: caps.grantMaxSeconds,
                        nowMs: now
                    });
                }
            }
            if (!verified.valid) {
                if (verified.expired) {
                    this.updateItem(key, {
                        status: 'expired',
                        errorMessage: verified.reason
                    });
                }
                else {
                    this.markFailed(key, verified.reason);
                }
                return null;
            }
            const respExp = resolveExpiryMs(g.expiresAtEpochMs, g.expiresAtIso) ?? verified.license.expiresAtEpochMs;
            const maxWindowExp = now + Math.min(offlineLicenseVerifier_1.MAX_LICENSE_LIFETIME_SECONDS, caps.grantMaxSeconds) * 1000;
            const effectiveExpiryMs = Math.min(respExp, verified.license.expiresAtEpochMs, maxWindowExp);
            if (effectiveExpiryMs <= now) {
                this.updateItem(key, {
                    status: 'expired',
                    errorMessage: 'Offline access has expired. Connect to the internet to renew.'
                });
                return null;
            }
            return { ...g, effectiveExpiryMs, mediaAuthHeader };
        }
        return null;
    }
    itemKey(accountId, lessonId) {
        return `${accountId}::${lessonId}`;
    }
    updateItem(key, patch) {
        const existing = this.itemsByKey.get(key);
        if (!existing)
            return;
        this.itemsByKey.set(key, {
            ...existing,
            ...patch,
            updatedAtMs: this.clockMs()
        });
        this.persistAndPublish();
    }
    markFailed(key, message) {
        this.updateItem(key, {
            status: 'failed',
            preparingPhase: null,
            preparingProgressPercent: null,
            errorMessage: message
        });
    }
    isSafePrivatePath(candidate) {
        if (!candidate)
            return false;
        const base = node_path_1.default.resolve(this.storageDir);
        const resolved = node_path_1.default.resolve(candidate);
        return resolved.startsWith(`${base}${node_path_1.default.sep}`);
    }
    safeDeleteFile(filePath) {
        if (!filePath || !this.isSafePrivatePath(filePath))
            return;
        try {
            if (node_fs_1.default.existsSync(filePath))
                node_fs_1.default.unlinkSync(filePath);
        }
        catch {
            // Ignore cleanup errors
        }
    }
    loadQueueFromDisk() {
        if (!node_fs_1.default.existsSync(this.queueFilePath))
            return;
        try {
            const raw = JSON.parse(node_fs_1.default.readFileSync(this.queueFilePath, 'utf8'));
            if (!Array.isArray(raw))
                return;
            for (const item of raw) {
                const sanitizedStatus = item.status === 'downloading' || item.status === 'verifying' ? 'queued' : item.status;
                this.itemsByKey.set(this.itemKey(item.accountId, item.lessonId), {
                    ...item,
                    status: sanitizedStatus
                });
            }
        }
        catch {
            this.itemsByKey.clear();
        }
    }
    persistAndPublish() {
        const tmp = `${this.queueFilePath}.tmp`;
        const list = Array.from(this.itemsByKey.values());
        node_fs_1.default.writeFileSync(tmp, JSON.stringify(list), { encoding: 'utf8', mode: 0o600 });
        node_fs_1.default.renameSync(tmp, this.queueFilePath);
        this.publish();
    }
    publish() {
        this.emit('changed', this.getDownloadsForActiveAccount());
    }
}
exports.DesktopOfflineDownloadManager = DesktopOfflineDownloadManager;
function sanitizeFileSegment(raw) {
    return raw.replace(/[^A-Za-z0-9_.-]/g, '_');
}
function resolveExpiryMs(epochMs, iso) {
    if (epochMs !== null && epochMs > 0)
        return epochMs;
    if (!iso)
        return null;
    if (/^\d+$/.test(iso)) {
        const n = Number(iso);
        return n < 10_000_000_000 ? n * 1000 : n;
    }
    const parsed = Date.parse(iso);
    return Number.isFinite(parsed) ? parsed : null;
}
