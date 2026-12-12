"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
exports.CHUNK_FRAME_HEADER_SIZE = exports.CHUNK_TAG_SIZE = exports.CHUNK_NONCE_SIZE = exports.DEFAULT_OFFLINE_CHUNK_SIZE = void 0;
exports.chunkFileOffset = chunkFileOffset;
exports.buildChunkAad = buildChunkAad;
exports.encryptChunk = encryptChunk;
exports.decryptChunkAt = decryptChunkAt;
exports.readEncryptedByteRange = readEncryptedByteRange;
const node_crypto_1 = __importDefault(require("node:crypto"));
const node_fs_1 = __importDefault(require("node:fs"));
exports.DEFAULT_OFFLINE_CHUNK_SIZE = 256 * 1024; // 256 KiB plaintext chunks
exports.CHUNK_NONCE_SIZE = 12;
exports.CHUNK_TAG_SIZE = 16;
exports.CHUNK_FRAME_HEADER_SIZE = 4 + exports.CHUNK_NONCE_SIZE;
/**
 * Authenticated AES-256-GCM chunked ciphertext store matching the Android binary frame format:
 *   [4-byte uint32 BE plaintextLength][12-byte fresh random nonce][ciphertext + 16-byte GCM tag]
 *
 * Binds `lessonId`, `contentVersion`, `accountId`, `deviceId`, and `chunkIndex` into GCM AAD
 * so swapped, reordered, or corrupted chunks fail authentication immediately.
 * Never writes plaintext video to disk — only bounded in-memory buffers are used during seekable reads.
 */
function chunkFileOffset(chunkIndex, chunkSize) {
    const maxFrameSize = exports.CHUNK_FRAME_HEADER_SIZE + chunkSize + exports.CHUNK_TAG_SIZE;
    return chunkIndex * maxFrameSize;
}
function buildChunkAad(chunkIndex, binding) {
    return Buffer.from(`chunk|${binding.accountId}|${binding.deviceId}|${binding.lessonId}|${binding.contentVersion}|${chunkIndex}`, 'utf8');
}
function encryptChunk(dek, plaintext, chunkIndex, binding) {
    if (dek.length !== 32) {
        throw new Error('Content key must be 256 bits.');
    }
    const nonce = node_crypto_1.default.randomBytes(exports.CHUNK_NONCE_SIZE);
    const cipher = node_crypto_1.default.createCipheriv('aes-256-gcm', dek, nonce);
    cipher.setAAD(buildChunkAad(chunkIndex, binding));
    const encrypted = Buffer.concat([cipher.update(plaintext), cipher.final()]);
    const tag = cipher.getAuthTag();
    const header = Buffer.allocUnsafe(4);
    header.writeUInt32BE(plaintext.length, 0);
    return Buffer.concat([header, nonce, encrypted, tag]);
}
function decryptChunkAt(fd, chunkIndex, chunkSize, dek, binding) {
    const offset = chunkFileOffset(chunkIndex, chunkSize);
    const headerBuf = Buffer.allocUnsafe(4);
    const headerRead = node_fs_1.default.readSync(fd, headerBuf, 0, 4, offset);
    if (headerRead !== 4) {
        throw new Error(`Truncated offline chunk header at index ${chunkIndex}.`);
    }
    const plaintextLength = headerBuf.readUInt32BE(0);
    if (plaintextLength <= 0 || plaintextLength > chunkSize) {
        throw new Error(`Corrupt chunk length (${plaintextLength}) at index ${chunkIndex}.`);
    }
    const nonce = Buffer.allocUnsafe(exports.CHUNK_NONCE_SIZE);
    if (node_fs_1.default.readSync(fd, nonce, 0, exports.CHUNK_NONCE_SIZE, offset + 4) !== exports.CHUNK_NONCE_SIZE) {
        throw new Error(`Truncated nonce at chunk ${chunkIndex}.`);
    }
    const cipherPlusTagLen = plaintextLength + exports.CHUNK_TAG_SIZE;
    const cipherPlusTag = Buffer.allocUnsafe(cipherPlusTagLen);
    if (node_fs_1.default.readSync(fd, cipherPlusTag, 0, cipherPlusTagLen, offset + 4 + exports.CHUNK_NONCE_SIZE) !== cipherPlusTagLen) {
        throw new Error(`Truncated ciphertext at chunk ${chunkIndex}.`);
    }
    const ciphertext = cipherPlusTag.subarray(0, plaintextLength);
    const tag = cipherPlusTag.subarray(plaintextLength);
    const decipher = node_crypto_1.default.createDecipheriv('aes-256-gcm', dek, nonce);
    decipher.setAAD(buildChunkAad(chunkIndex, binding));
    decipher.setAuthTag(tag);
    return Buffer.concat([decipher.update(ciphertext), decipher.final()]);
}
/**
 * Reads an arbitrary byte range `[startByte, endByteInclusive]` across one or more encrypted chunks
 * directly into a bounded Buffer in memory without decrypting the rest of the file.
 */
function readEncryptedByteRange(params) {
    const { filePath, totalPlaintextBytes, chunkSize, dek, binding, startByte, endByteInclusive } = params;
    if (startByte < 0 || endByteInclusive < startByte || endByteInclusive >= totalPlaintextBytes) {
        throw new Error(`Invalid byte range ${startByte}-${endByteInclusive} for size ${totalPlaintextBytes}.`);
    }
    const firstChunk = Math.floor(startByte / chunkSize);
    const lastChunk = Math.floor(endByteInclusive / chunkSize);
    const parts = [];
    const fd = node_fs_1.default.openSync(filePath, 'r');
    try {
        for (let idx = firstChunk; idx <= lastChunk; idx++) {
            const chunkPlain = decryptChunkAt(fd, idx, chunkSize, dek, binding);
            const chunkStartByte = idx * chunkSize;
            const sliceStart = Math.max(0, startByte - chunkStartByte);
            const sliceEnd = Math.min(chunkPlain.length, endByteInclusive - chunkStartByte + 1);
            parts.push(chunkPlain.subarray(sliceStart, sliceEnd));
        }
    }
    finally {
        node_fs_1.default.closeSync(fd);
    }
    return Buffer.concat(parts);
}
