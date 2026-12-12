"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
exports.OfflineCapabilitiesStore = exports.MAX_LICENSE_LIFETIME_SECONDS = exports.EXPECTED_AUDIENCE = exports.EXPECTED_ISSUER = exports.EXPECTED_TYP = exports.EXPECTED_KID = exports.EXPECTED_ALG = void 0;
exports.decodeBase64Url = decodeBase64Url;
exports.encodeBase64Url = encodeBase64Url;
exports.verifyOfflineLicenseJwt = verifyOfflineLicenseJwt;
const node_crypto_1 = __importDefault(require("node:crypto"));
const node_fs_1 = __importDefault(require("node:fs"));
const node_path_1 = __importDefault(require("node:path"));
exports.EXPECTED_ALG = 'ES256';
exports.EXPECTED_KID = 'offline-v1';
exports.EXPECTED_TYP = 'amar-offline+jwt';
exports.EXPECTED_ISSUER = 'amar-courses-worker';
exports.EXPECTED_AUDIENCE = 'amar-offline-player';
exports.MAX_LICENSE_LIFETIME_SECONDS = 172_800; // 48 hours
const CLOCK_SKEW_TOLERANCE_MS = 60_000;
class OfflineCapabilitiesStore {
    filePath;
    cached = null;
    constructor(storageDir) {
        node_fs_1.default.mkdirSync(storageDir, { recursive: true });
        this.filePath = node_path_1.default.join(storageDir, 'offline_capabilities_v1.json');
    }
    load() {
        if (this.cached)
            return this.cached;
        if (!node_fs_1.default.existsSync(this.filePath))
            return null;
        try {
            const parsed = JSON.parse(node_fs_1.default.readFileSync(this.filePath, 'utf8'));
            this.cached = parsed;
            return parsed;
        }
        catch {
            return null;
        }
    }
    save(snapshot) {
        const tmp = `${this.filePath}.tmp`;
        node_fs_1.default.writeFileSync(tmp, JSON.stringify(snapshot), { encoding: 'utf8', mode: 0o600 });
        node_fs_1.default.renameSync(tmp, this.filePath);
        this.cached = snapshot;
    }
}
exports.OfflineCapabilitiesStore = OfflineCapabilitiesStore;
function decodeBase64Url(input) {
    const normalized = input.trim().replace(/-/g, '+').replace(/_/g, '/');
    const padLen = (4 - (normalized.length % 4)) % 4;
    return Buffer.from(normalized + '='.repeat(padLen), 'base64');
}
function encodeBase64Url(bytes) {
    return bytes.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}
function verifyOfflineLicenseJwt(params) {
    const nowMs = params.nowMs ?? Date.now();
    const trimmed = (params.licenseToken || '').trim();
    if (!trimmed) {
        return { valid: false, expired: false, reason: 'Missing offline license token.' };
    }
    const parts = trimmed.split('.');
    if (parts.length !== 3 || parts.some((p) => p.length === 0)) {
        return { valid: false, expired: false, reason: 'Malformed offline license token.' };
    }
    let header;
    let payload;
    let rawSignature;
    try {
        header = JSON.parse(decodeBase64Url(parts[0]).toString('utf8'));
        payload = JSON.parse(decodeBase64Url(parts[1]).toString('utf8'));
        rawSignature = decodeBase64Url(parts[2]);
    }
    catch {
        return { valid: false, expired: false, reason: 'Unable to decode offline license token.' };
    }
    if (header.alg !== exports.EXPECTED_ALG) {
        return { valid: false, expired: false, reason: `Unsupported license algorithm: ${String(header.alg)}.` };
    }
    if (header.kid !== exports.EXPECTED_KID) {
        return { valid: false, expired: false, reason: `Unexpected license key ID: ${String(header.kid)}.` };
    }
    if (header.typ !== exports.EXPECTED_TYP) {
        return { valid: false, expired: false, reason: `Unexpected license token type: ${String(header.typ)}.` };
    }
    if (rawSignature.length !== 64) {
        return { valid: false, expired: false, reason: 'Invalid ES256 signature length.' };
    }
    const matchingJwk = params.keys.find((k) => k.kid === exports.EXPECTED_KID &&
        k.kty?.toUpperCase() === 'EC' &&
        k.crv?.toUpperCase() === 'P-256' &&
        (!k.alg || k.alg === exports.EXPECTED_ALG) &&
        (!k.use || k.use.toLowerCase() === 'sig'));
    if (!matchingJwk) {
        return { valid: false, expired: false, reason: 'No matching offline-v1 ES256 verification key available.' };
    }
    let signatureVerified = false;
    try {
        const publicKey = node_crypto_1.default.createPublicKey({
            key: {
                kty: 'EC',
                crv: 'P-256',
                x: matchingJwk.x,
                y: matchingJwk.y
            },
            format: 'jwk'
        });
        const signingInput = Buffer.from(`${parts[0]}.${parts[1]}`, 'ascii');
        signatureVerified = node_crypto_1.default.verify('sha256', signingInput, { key: publicKey, dsaEncoding: 'ieee-p1363' }, rawSignature);
    }
    catch {
        return { valid: false, expired: false, reason: 'Failed to verify ES256 public key.' };
    }
    if (!signatureVerified) {
        return { valid: false, expired: false, reason: 'Offline license cryptographic signature failed verification.' };
    }
    if (payload.iss !== exports.EXPECTED_ISSUER) {
        return { valid: false, expired: false, reason: 'Invalid license issuer.' };
    }
    const audMatches = payload.aud === exports.EXPECTED_AUDIENCE ||
        (Array.isArray(payload.aud) && payload.aud.includes(exports.EXPECTED_AUDIENCE));
    if (!audMatches) {
        return { valid: false, expired: false, reason: 'Invalid license audience.' };
    }
    const claimAccountId = typeof payload.account_id === 'string' && payload.account_id.trim()
        ? payload.account_id.trim()
        : null;
    const claimSub = typeof payload.sub === 'string' && payload.sub.trim() ? payload.sub.trim() : null;
    const resolvedAccountId = claimAccountId ?? claimSub;
    if (!resolvedAccountId || resolvedAccountId !== params.expectedAccountId) {
        return { valid: false, expired: false, reason: 'Offline license account binding mismatch.' };
    }
    if (claimAccountId && claimSub && claimSub !== params.expectedAccountId && claimSub !== claimAccountId) {
        return { valid: false, expired: false, reason: 'Offline license subject binding mismatch.' };
    }
    const claimLessonId = parseFiniteInt(payload.lesson_id);
    if (claimLessonId === null || claimLessonId !== params.expectedLessonId) {
        return { valid: false, expired: false, reason: 'Offline license lesson binding mismatch.' };
    }
    const claimDeviceId = typeof payload.device_id === 'string' ? payload.device_id.trim() : '';
    if (!claimDeviceId || claimDeviceId !== params.expectedDeviceId) {
        return { valid: false, expired: false, reason: 'Offline license device binding mismatch.' };
    }
    const claimContentVersion = typeof payload.content_version === 'string' ? payload.content_version.trim() : '';
    if (!claimContentVersion || claimContentVersion !== params.expectedContentVersion) {
        return { valid: false, expired: false, reason: 'Offline license content version mismatch.' };
    }
    const claimGrantId = (typeof payload.grant_id === 'string' && payload.grant_id.trim()) ||
        (typeof payload.jti === 'string' && payload.jti.trim()) ||
        null;
    if (params.expectedGrantId && claimGrantId && claimGrantId !== params.expectedGrantId) {
        return { valid: false, expired: false, reason: 'Offline license grant ID mismatch.' };
    }
    const expSec = parseFiniteInt(payload.exp);
    if (expSec === null) {
        return { valid: false, expired: false, reason: 'Offline license is missing expiry.' };
    }
    const expMs = expSec * 1000;
    const nbfSec = parseFiniteInt(payload.nbf);
    if (nbfSec !== null && nowMs + CLOCK_SKEW_TOLERANCE_MS < nbfSec * 1000) {
        return { valid: false, expired: false, reason: 'Offline license is not yet valid.' };
    }
    const iatSec = parseFiniteInt(payload.iat);
    const iatMs = iatSec !== null ? iatSec * 1000 : null;
    const maxSeconds = Math.min(exports.MAX_LICENSE_LIFETIME_SECONDS, Math.max(60, params.maxGrantSeconds ?? exports.MAX_LICENSE_LIFETIME_SECONDS));
    if (iatMs !== null && expMs - iatMs > maxSeconds * 1000 + CLOCK_SKEW_TOLERANCE_MS) {
        return { valid: false, expired: false, reason: 'Offline license exceeds maximum 48-hour duration.' };
    }
    if (expMs > nowMs + maxSeconds * 1000 + CLOCK_SKEW_TOLERANCE_MS) {
        return { valid: false, expired: false, reason: 'Offline license expiry exceeds allowed 48-hour window.' };
    }
    if (nowMs >= expMs) {
        return {
            valid: false,
            expired: true,
            reason: 'Offline access has expired. Connect to the internet to renew.',
            expiresAtEpochMs: expMs
        };
    }
    return {
        valid: true,
        expired: false,
        license: {
            grantId: claimGrantId,
            accountId: resolvedAccountId,
            lessonId: claimLessonId,
            deviceId: claimDeviceId,
            contentVersion: claimContentVersion,
            issuedAtEpochMs: iatMs,
            expiresAtEpochMs: expMs
        }
    };
}
function parseFiniteInt(raw) {
    if (typeof raw === 'number' && Number.isFinite(raw) && Number.isInteger(raw)) {
        return raw;
    }
    if (typeof raw === 'string' && /^-?\d+$/.test(raw.trim())) {
        const parsed = Number.parseInt(raw.trim(), 10);
        return Number.isSafeInteger(parsed) ? parsed : null;
    }
    return null;
}
