"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
exports.SecureKeyStore = void 0;
const node_crypto_1 = __importDefault(require("node:crypto"));
const node_fs_1 = __importDefault(require("node:fs"));
const node_path_1 = __importDefault(require("node:path"));
/**
 * Protects session bearer tokens and per-download 256-bit content encryption keys using
 * OS-backed encryption:
 * - Windows: DPAPI via Electron `safeStorage`
 * - Linux: libsecret / KWallet (`gnome_libsecret` / `kwallet*`) via Electron `safeStorage`
 *
 * Explicitly rejects `basic_text` fallback on Linux so secrets or offline encryption keys are
 * never written with weak static keys; when no secure OS key store is available, persistent
 * offline downloads are cleanly disabled.
 */
class SecureKeyStore {
    storePath;
    safeStorage;
    platform;
    cachedMasterKey = null;
    constructor(baseDir, safeStorage, platform = process.platform) {
        node_fs_1.default.mkdirSync(baseDir, { recursive: true });
        this.storePath = node_path_1.default.join(baseDir, 'amarstudy_secure_vault_v1.json');
        this.safeStorage = safeStorage;
        this.platform = platform;
    }
    getStatus() {
        if (!this.safeStorage) {
            return {
                available: false,
                backend: 'unavailable',
                reason: 'OS credential storage is unavailable in this environment.'
            };
        }
        let encryptionAvailable = false;
        try {
            encryptionAvailable = this.safeStorage.isEncryptionAvailable();
        }
        catch {
            encryptionAvailable = false;
        }
        const backend = typeof this.safeStorage.getSelectedStorageBackend === 'function'
            ? String(this.safeStorage.getSelectedStorageBackend() || 'unknown')
            : this.platform === 'win32'
                ? 'dpapi'
                : 'os_keyring';
        if (!encryptionAvailable) {
            return {
                available: false,
                backend,
                reason: this.platform === 'linux'
                    ? 'No unlocked Secret Service keyring (libsecret/KWallet) is available. Persistent offline downloads are disabled on this session.'
                    : 'OS credential encryption is unavailable. Persistent offline downloads are disabled.'
            };
        }
        if (this.platform === 'linux' && backend === 'basic_text') {
            return {
                available: false,
                backend,
                reason: 'Refusing insecure basic_text storage on Linux. Unlock GNOME Keyring or KWallet to enable persistent offline downloads.'
            };
        }
        return {
            available: true,
            backend,
            reason: null
        };
    }
    isSecureStoreAvailable() {
        return this.getStatus().available;
    }
    getOrCreateDeviceId() {
        const existing = this.readEnvelope();
        if (existing.deviceId && existing.deviceId.trim().length > 0) {
            return existing.deviceId;
        }
        const generated = `desktop-${node_crypto_1.default.randomUUID()}`;
        this.writeEnvelope({ ...existing, deviceId: generated });
        return generated;
    }
    saveSessionJson(sessionJson) {
        const status = this.getStatus();
        if (!status.available || !this.safeStorage) {
            throw new Error(status.reason ?? 'OS secure storage unavailable.');
        }
        const encrypted = this.safeStorage.encryptString(sessionJson);
        const current = this.readEnvelope();
        this.writeEnvelope({
            ...current,
            sessionProtectedBase64: encrypted.toString('base64')
        });
    }
    loadSessionJson() {
        const status = this.getStatus();
        if (!status.available || !this.safeStorage) {
            return null;
        }
        const current = this.readEnvelope();
        if (!current.sessionProtectedBase64)
            return null;
        try {
            const buf = Buffer.from(current.sessionProtectedBase64, 'base64');
            return this.safeStorage.decryptString(buf);
        }
        catch {
            return null;
        }
    }
    clearSession() {
        const current = this.readEnvelope();
        delete current.sessionProtectedBase64;
        this.writeEnvelope(current);
    }
    generateFreshContentKey() {
        return node_crypto_1.default.randomBytes(32);
    }
    wrapContentKey(rawDek, binding) {
        const masterKey = this.getOrCreateMasterKey();
        const iv = node_crypto_1.default.randomBytes(12);
        const cipher = node_crypto_1.default.createCipheriv('aes-256-gcm', masterKey, iv);
        cipher.setAAD(this.keyWrapAad(binding));
        const encrypted = Buffer.concat([cipher.update(rawDek), cipher.final()]);
        const tag = cipher.getAuthTag();
        return {
            ivBase64: iv.toString('base64'),
            cipherBase64: Buffer.concat([encrypted, tag]).toString('base64')
        };
    }
    unwrapContentKey(wrapped, binding) {
        const masterKey = this.getOrCreateMasterKey();
        const iv = Buffer.from(wrapped.ivBase64, 'base64');
        const combined = Buffer.from(wrapped.cipherBase64, 'base64');
        if (iv.length !== 12 || combined.length <= 16) {
            throw new Error('Malformed wrapped offline key.');
        }
        const ciphertext = combined.subarray(0, combined.length - 16);
        const tag = combined.subarray(combined.length - 16);
        const decipher = node_crypto_1.default.createDecipheriv('aes-256-gcm', masterKey, iv);
        decipher.setAAD(this.keyWrapAad(binding));
        decipher.setAuthTag(tag);
        return Buffer.concat([decipher.update(ciphertext), decipher.final()]);
    }
    /**
     * Rotates the OS-protected master key and clears all wrapped key state on logout / wipe.
     */
    wipeMasterKey() {
        if (this.cachedMasterKey) {
            this.cachedMasterKey.fill(0);
            this.cachedMasterKey = null;
        }
        const current = this.readEnvelope();
        delete current.masterKeyProtectedBase64;
        this.writeEnvelope(current);
    }
    getOrCreateMasterKey() {
        const status = this.getStatus();
        if (!status.available || !this.safeStorage) {
            throw new Error(status.reason ?? 'OS secure credential storage unavailable.');
        }
        if (this.cachedMasterKey)
            return this.cachedMasterKey;
        const current = this.readEnvelope();
        if (current.masterKeyProtectedBase64) {
            try {
                const protectedBuf = Buffer.from(current.masterKeyProtectedBase64, 'base64');
                const hexOrB64 = this.safeStorage.decryptString(protectedBuf);
                const key = Buffer.from(hexOrB64, 'base64');
                if (key.length === 32) {
                    this.cachedMasterKey = key;
                    return key;
                }
            }
            catch {
                // Fall through to mint a new master key if keyring changed
            }
        }
        const freshMaster = node_crypto_1.default.randomBytes(32);
        const protectedBuf = this.safeStorage.encryptString(freshMaster.toString('base64'));
        this.writeEnvelope({
            ...current,
            masterKeyProtectedBase64: protectedBuf.toString('base64')
        });
        this.cachedMasterKey = freshMaster;
        return freshMaster;
    }
    keyWrapAad(binding) {
        return Buffer.from(`wrap|${binding.accountId}|${binding.deviceId}|${binding.lessonId}|${binding.contentVersion}`, 'utf8');
    }
    readEnvelope() {
        if (!node_fs_1.default.existsSync(this.storePath))
            return {};
        try {
            const parsed = JSON.parse(node_fs_1.default.readFileSync(this.storePath, 'utf8'));
            return typeof parsed === 'object' && parsed !== null ? parsed : {};
        }
        catch {
            return {};
        }
    }
    writeEnvelope(envelope) {
        const tmp = `${this.storePath}.tmp`;
        node_fs_1.default.writeFileSync(tmp, JSON.stringify(envelope), { encoding: 'utf8', mode: 0o600 });
        node_fs_1.default.renameSync(tmp, this.storePath);
    }
}
exports.SecureKeyStore = SecureKeyStore;
