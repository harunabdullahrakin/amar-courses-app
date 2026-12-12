import crypto from 'node:crypto';
import fs from 'node:fs';
import type { ChunkKeyBinding } from './secureStore';

export const DEFAULT_OFFLINE_CHUNK_SIZE = 256 * 1024; // 256 KiB plaintext chunks
export const CHUNK_NONCE_SIZE = 12;
export const CHUNK_TAG_SIZE = 16;
export const CHUNK_FRAME_HEADER_SIZE = 4 + CHUNK_NONCE_SIZE;

/**
 * Authenticated AES-256-GCM chunked ciphertext store matching the Android binary frame format:
 *   [4-byte uint32 BE plaintextLength][12-byte fresh random nonce][ciphertext + 16-byte GCM tag]
 *
 * Binds `lessonId`, `contentVersion`, `accountId`, `deviceId`, and `chunkIndex` into GCM AAD
 * so swapped, reordered, or corrupted chunks fail authentication immediately.
 * Never writes plaintext video to disk — only bounded in-memory buffers are used during seekable reads.
 */
export function chunkFileOffset(chunkIndex: number, chunkSize: number): number {
  const maxFrameSize = CHUNK_FRAME_HEADER_SIZE + chunkSize + CHUNK_TAG_SIZE;
  return chunkIndex * maxFrameSize;
}

export function buildChunkAad(chunkIndex: number, binding: ChunkKeyBinding): Buffer {
  return Buffer.from(
    `chunk|${binding.accountId}|${binding.deviceId}|${binding.lessonId}|${binding.contentVersion}|${chunkIndex}`,
    'utf8'
  );
}

export function encryptChunk(
  dek: Buffer,
  plaintext: Buffer,
  chunkIndex: number,
  binding: ChunkKeyBinding
): Buffer {
  if (dek.length !== 32) {
    throw new Error('Content key must be 256 bits.');
  }
  const nonce = crypto.randomBytes(CHUNK_NONCE_SIZE);
  const cipher = crypto.createCipheriv('aes-256-gcm', dek, nonce);
  cipher.setAAD(buildChunkAad(chunkIndex, binding));
  const encrypted = Buffer.concat([cipher.update(plaintext), cipher.final()]);
  const tag = cipher.getAuthTag();

  const header = Buffer.allocUnsafe(4);
  header.writeUInt32BE(plaintext.length, 0);
  return Buffer.concat([header, nonce, encrypted, tag]);
}

export function decryptChunkAt(
  fd: number,
  chunkIndex: number,
  chunkSize: number,
  dek: Buffer,
  binding: ChunkKeyBinding
): Buffer {
  const offset = chunkFileOffset(chunkIndex, chunkSize);
  const headerBuf = Buffer.allocUnsafe(4);
  const headerRead = fs.readSync(fd, headerBuf, 0, 4, offset);
  if (headerRead !== 4) {
    throw new Error(`Truncated offline chunk header at index ${chunkIndex}.`);
  }
  const plaintextLength = headerBuf.readUInt32BE(0);
  if (plaintextLength <= 0 || plaintextLength > chunkSize) {
    throw new Error(`Corrupt chunk length (${plaintextLength}) at index ${chunkIndex}.`);
  }

  const nonce = Buffer.allocUnsafe(CHUNK_NONCE_SIZE);
  if (fs.readSync(fd, nonce, 0, CHUNK_NONCE_SIZE, offset + 4) !== CHUNK_NONCE_SIZE) {
    throw new Error(`Truncated nonce at chunk ${chunkIndex}.`);
  }

  const cipherPlusTagLen = plaintextLength + CHUNK_TAG_SIZE;
  const cipherPlusTag = Buffer.allocUnsafe(cipherPlusTagLen);
  if (fs.readSync(fd, cipherPlusTag, 0, cipherPlusTagLen, offset + 4 + CHUNK_NONCE_SIZE) !== cipherPlusTagLen) {
    throw new Error(`Truncated ciphertext at chunk ${chunkIndex}.`);
  }

  const ciphertext = cipherPlusTag.subarray(0, plaintextLength);
  const tag = cipherPlusTag.subarray(plaintextLength);

  const decipher = crypto.createDecipheriv('aes-256-gcm', dek, nonce);
  decipher.setAAD(buildChunkAad(chunkIndex, binding));
  decipher.setAuthTag(tag);
  return Buffer.concat([decipher.update(ciphertext), decipher.final()]);
}

/**
 * Reads an arbitrary byte range `[startByte, endByteInclusive]` across one or more encrypted chunks
 * directly into a bounded Buffer in memory without decrypting the rest of the file.
 */
export function readEncryptedByteRange(params: {
  filePath: string;
  totalPlaintextBytes: number;
  chunkSize: number;
  dek: Buffer;
  binding: ChunkKeyBinding;
  startByte: number;
  endByteInclusive: number;
}): Buffer {
  const { filePath, totalPlaintextBytes, chunkSize, dek, binding, startByte, endByteInclusive } = params;
  if (startByte < 0 || endByteInclusive < startByte || endByteInclusive >= totalPlaintextBytes) {
    throw new Error(`Invalid byte range ${startByte}-${endByteInclusive} for size ${totalPlaintextBytes}.`);
  }

  const firstChunk = Math.floor(startByte / chunkSize);
  const lastChunk = Math.floor(endByteInclusive / chunkSize);
  const parts: Buffer[] = [];
  const fd = fs.openSync(filePath, 'r');
  try {
    for (let idx = firstChunk; idx <= lastChunk; idx++) {
      const chunkPlain = decryptChunkAt(fd, idx, chunkSize, dek, binding);
      const chunkStartByte = idx * chunkSize;
      const sliceStart = Math.max(0, startByte - chunkStartByte);
      const sliceEnd = Math.min(chunkPlain.length, endByteInclusive - chunkStartByte + 1);
      parts.push(chunkPlain.subarray(sliceStart, sliceEnd));
    }
  } finally {
    fs.closeSync(fd);
  }
  return Buffer.concat(parts);
}
