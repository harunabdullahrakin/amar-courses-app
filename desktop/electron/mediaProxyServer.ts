import crypto from 'node:crypto';
import http, { type IncomingMessage, type ServerResponse } from 'node:http';
import { Readable } from 'node:stream';
import { URL } from 'node:url';
import type { DesktopOfflineDownloadManager } from './offlineDownloadManager';
import { isApprovedMediaHttpsUrl } from './workerApiClient';

export interface ActiveStreamGrant {
  lessonId: number;
  streamUrl: string;
  mediaHeaders: Record<string, string>;
  mimeType?: string;
  mode?: 'origin' | 'managed';
}

export interface MediaProxyHooks {
  getOfflineManager: () => DesktopOfflineDownloadManager;
  getActiveStream: (lessonId: number) => ActiveStreamGrant | null;
  renewActiveStream: (lessonId: number) => Promise<ActiveStreamGrant | null>;
  mediaHost: string;
  allowLoopbackMediaForTests?: boolean;
}

/**
 * Local loopback (`127.0.0.1`) HTTP media proxy authenticated via a per-launch random token.
 *
 * Responsibilities:
 * - `/offline/:lessonId?token=...`: verifies ES256 `offline-v1` license & device/account binding,
 *   unwraps per-download AES-256-GCM DEK from OS keyring, decrypts only the requested HTTP `Range`
 *   chunk(s) in memory, and streams `200`/`206` bytes directly to Chromium `<video>` (zero plaintext on disk).
 * - `/stream/:lessonId?token=...`: fetches approved `https://scholar.zone.id:443` stream URLs with
 *   media `Authorization`, never sends the Worker session bearer, rejects cross-origin redirects,
 *   handles HTTP `206` Range seeking seamlessly, and retries once after refreshing `/play` on `401`.
 */
export class MediaProxyServer {
  private readonly hooks: MediaProxyHooks;
  private readonly proxyToken: string;
  private readonly youtubeToken = crypto.randomBytes(24).toString('base64url');
  private server: http.Server | null = null;
  private port = 0;

  constructor(hooks: MediaProxyHooks) {
    this.hooks = hooks;
    this.proxyToken = crypto.randomBytes(24).toString('base64url');
  }

  async start(): Promise<number> {
    if (this.server && this.port > 0) return this.port;

    this.server = http.createServer((req, res) => {
      void this.handleRequest(req, res).catch((err) => {
        if (!res.headersSent) {
          res.statusCode = 500;
          res.setHeader('Content-Type', 'text/plain; charset=utf-8');
          res.end(err instanceof Error ? err.message : 'Media proxy error');
        } else {
          res.destroy();
        }
      });
    });

    await new Promise<void>((resolve, reject) => {
      this.server!.once('error', reject);
      this.server!.listen(0, '127.0.0.1', () => {
        const addr = this.server!.address();
        if (addr && typeof addr === 'object') {
          this.port = addr.port;
          resolve();
        } else {
          reject(new Error('Failed to bind local media proxy server.'));
        }
      });
    });

    return this.port;
  }

  async stop(): Promise<void> {
    if (!this.server) return;
    await new Promise<void>((resolve) => {
      this.server!.close(() => resolve());
    });
    this.server = null;
    this.port = 0;
  }

  getPort(): number {
    return this.port;
  }

  buildOfflinePlaybackUrl(lessonId: number): string {
    if (!this.port) throw new Error('Media proxy server has not started.');
    return `http://127.0.0.1:${this.port}/offline/${lessonId}?token=${encodeURIComponent(this.proxyToken)}&t=${Date.now()}`;
  }

  buildStreamPlaybackUrl(lessonId: number, generation: number): string {
    if (!this.port) throw new Error('Media proxy server has not started.');
    return `http://127.0.0.1:${this.port}/stream/${lessonId}?token=${encodeURIComponent(this.proxyToken)}&gen=${generation}`;
  }

  buildYouTubePlayerUrl(embed: string): string {
    const id = /^https:\/\/www\.youtube-nocookie\.com\/embed\/([A-Za-z0-9_-]{11})$/.exec(embed)?.[1];
    if (!id || !this.port) throw new Error('YouTube is unavailable.');
    return `http://127.0.0.1:${this.port}/player/youtube/${id}?token=${this.youtubeToken}`;
  }

  private async handleRequest(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const reqUrl = new URL(req.url || '/', 'http://127.0.0.1');
    const suppliedToken = reqUrl.searchParams.get('token') || '';
    const youtube = /^\/player\/youtube\/([A-Za-z0-9_-]{11})$/.exec(reqUrl.pathname);
    if (youtube && req.method === 'GET' && timingSafeEqualUtf8(suppliedToken, this.youtubeToken)) {
      const nonce = crypto.randomBytes(18).toString('base64');
      const start = Math.min(86400, Math.max(0, Math.floor(Number(reqUrl.searchParams.get('start')) || 0)));
      const origin = encodeURIComponent(`http://127.0.0.1:${this.port}`);
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      res.setHeader('Cache-Control', 'no-store');
      res.setHeader('Referrer-Policy', 'no-referrer');
      res.setHeader('Content-Security-Policy', `default-src 'none'; script-src 'nonce-${nonce}' https://www.youtube.com/iframe_api https://www.youtube.com/s/player/; style-src 'nonce-${nonce}'; frame-src https://www.youtube-nocookie.com; base-uri 'none'`);
      res.end(`<!doctype html><meta charset="utf-8"><title>YouTube player</title>
        <style nonce="${nonce}">html,body,iframe{width:100%;height:100%;margin:0;border:0;background:#000;display:block}</style>
        <iframe id="video" title="Official YouTube player" allow="autoplay; encrypted-media; picture-in-picture; fullscreen" allowfullscreen
          src="https://www.youtube-nocookie.com/embed/${youtube[1]}?enablejsapi=1&playsinline=1&origin=${origin}&start=${start}"></iframe>
        <script nonce="${nonce}">
          const emit = (type, details) => parent.postMessage({type, ...details}, '*');
          window.onYouTubeIframeAPIReady = () => new YT.Player('video', {events: {
            onReady: ({target}) => {
              emit('ready');
              const observer = new IntersectionObserver(([entry]) => {
                if (entry.intersectionRatio <= .5) return;
                observer.disconnect();
                target.playVideo();
              }, {threshold:[.51]});
              observer.observe(document.getElementById('video'));
              setInterval(() => {
                if (target.getPlayerState() === 1) emit('position', {seconds:target.getCurrentTime(), duration:target.getDuration()});
              }, 1000);
            },
            onStateChange: ({target,data}) => {
              if (data === 0 || data === 2) emit('position', {seconds:target.getCurrentTime(), duration:target.getDuration(), ended:data===0, paused:data===2});
            },
            onError: () => emit('failed')
          }});
        </script>
        <script src="https://www.youtube.com/iframe_api"></script>`);
      return;
    }
    if (!timingSafeEqualUtf8(suppliedToken, this.proxyToken)) {
      res.statusCode = 403;
      res.end('Forbidden');
      return;
    }

    if (req.method !== 'GET' && req.method !== 'HEAD') {
      res.statusCode = 405;
      res.end('Method Not Allowed');
      return;
    }

    const offlineMatch = /^\/offline\/(\d+)$/.exec(reqUrl.pathname);
    if (offlineMatch) {
      const lessonId = Number.parseInt(offlineMatch[1], 10);
      await this.handleOfflineRequest(lessonId, req, res);
      return;
    }

    const streamMatch = /^\/stream\/(\d+)$/.exec(reqUrl.pathname);
    if (streamMatch) {
      const lessonId = Number.parseInt(streamMatch[1], 10);
      await this.handleStreamRequest(lessonId, req, res);
      return;
    }

    res.statusCode = 404;
    res.end('Not Found');
  }

  private async handleOfflineRequest(lessonId: number, req: IncomingMessage, res: ServerResponse): Promise<void> {
    const manager = this.hooks.getOfflineManager();
    let desc;
    try {
      desc = manager.resolveForPlayback(lessonId);
    } catch (err) {
      res.statusCode = 403;
      res.setHeader('Content-Type', 'text/plain; charset=utf-8');
      res.end(err instanceof Error ? err.message : 'Offline playback is unavailable.');
      return;
    }

    // Zero wrapped key immediately because resolveForPlayback only needed to validate + inspect size/mime
    const totalBytes = desc.item.downloadedBytes;
    const mimeType = desc.item.mimeType || 'video/mp4';
    desc.dek.fill(0);

    if (totalBytes <= 0) {
      res.statusCode = 404;
      res.end('Offline video is empty.');
      return;
    }

    const parsedRange = parseHttpRangeHeader(req.headers.range, totalBytes);
    if (parsedRange === 'unsatisfiable') {
      res.statusCode = 416;
      res.setHeader('Content-Range', `bytes */${totalBytes}`);
      res.end();
      return;
    }

    const startByte = parsedRange ? parsedRange.start : 0;
    const endByte = parsedRange ? parsedRange.end : totalBytes - 1;
    const contentLength = endByte - startByte + 1;

    res.setHeader('Accept-Ranges', 'bytes');
    res.setHeader('Content-Type', mimeType);
    res.setHeader('Cache-Control', 'no-store');
    res.setHeader('Content-Length', String(contentLength));

    if (parsedRange) {
      res.statusCode = 206;
      res.setHeader('Content-Range', `bytes ${startByte}-${endByte}/${totalBytes}`);
    } else {
      res.statusCode = 200;
    }

    if (req.method === 'HEAD') {
      res.end();
      return;
    }

    // Stream ciphertext chunk-by-chunk (capped at 1 MiB slice per read) so whole video never buffers in RAM
    const sliceSize = 1024 * 1024;
    let cursor = startByte;
    let closed = false;
    req.on('close', () => {
      closed = true;
    });

    while (cursor <= endByte && !closed) {
      const sliceEnd = Math.min(endByte, cursor + sliceSize - 1);
      const { buffer } = manager.readPlaintextRange(lessonId, cursor, sliceEnd);
      try {
        const ok = res.write(buffer);
        if (!ok) {
          await new Promise<void>((resolve) => {
            res.once('drain', resolve);
          });
        }
      } finally {
        buffer.fill(0);
      }
      cursor = sliceEnd + 1;
    }

    if (!closed) {
      res.end();
    }
  }

  private async handleStreamRequest(lessonId: number, req: IncomingMessage, res: ServerResponse): Promise<void> {
    let grant = this.hooks.getActiveStream(lessonId);
    if (!grant) {
      grant = await this.hooks.renewActiveStream(lessonId);
    }
    if (!grant) {
      res.statusCode = 404;
      res.end('Stream grant unavailable.');
      return;
    }

    for (let attempt = 0; attempt < 2; attempt++) {
      if (!isApprovedMediaHttpsUrl(grant.streamUrl, this.hooks.mediaHost, this.hooks.allowLoopbackMediaForTests)) {
        res.statusCode = 403;
        res.end('Blocked unapproved media host.');
        return;
      }

      const upstreamHeaders = new Headers();
      for (const [k, v] of Object.entries(grant.mediaHeaders)) {
        if (k.toLowerCase() === 'authorization' && v) {
          upstreamHeaders.set('Authorization', v);
        }
      }
      if (req.headers.range) {
        upstreamHeaders.set('Range', Array.isArray(req.headers.range) ? req.headers.range[0] : req.headers.range);
      }

      const abortCtrl = new AbortController();
      const onClose = () => abortCtrl.abort();
      req.once('close', onClose);

      let upstreamRes: globalThis.Response;
      try {
        upstreamRes = await fetch(grant.streamUrl, {
          method: req.method || 'GET',
          headers: upstreamHeaders,
          redirect: 'manual',
          signal: abortCtrl.signal
        });
      } catch (err) {
        req.off('close', onClose);
        if (abortCtrl.signal.aborted) return;
        res.statusCode = 502;
        res.end(err instanceof Error ? err.message : 'Upstream stream error.');
        return;
      }

      if (upstreamRes.status >= 300 && upstreamRes.status < 400) {
        req.off('close', onClose);
        res.statusCode = 403;
        res.end('Blocked upstream redirect from media server.');
        return;
      }

      if (upstreamRes.status === 401 && attempt === 0) {
        req.off('close', onClose);
        const renewed = await this.hooks.renewActiveStream(lessonId);
        if (renewed) {
          grant = renewed;
          continue;
        }
      }

      res.statusCode = upstreamRes.status;
      res.setHeader('Cache-Control', 'no-store');

      for (const headerName of ['content-type', 'content-length', 'content-range', 'accept-ranges']) {
        const val = upstreamRes.headers.get(headerName);
        if (val) res.setHeader(headerName, val);
      }
      if (!res.getHeader('accept-ranges')) {
        res.setHeader('Accept-Ranges', 'bytes');
      }

      if (req.method === 'HEAD' || !upstreamRes.body) {
        req.off('close', onClose);
        res.end();
        return;
      }

      const nodeStream = Readable.fromWeb(upstreamRes.body as unknown as import('node:stream/web').ReadableStream<Uint8Array>);
      nodeStream.on('error', () => {
        if (!res.headersSent) res.statusCode = 502;
        res.destroy();
      });
      res.once('close', () => {
        req.off('close', onClose);
        nodeStream.destroy();
      });
      nodeStream.pipe(res);
      return;
    }
  }
}

export function parseHttpRangeHeader(
  rangeHeader: string | string[] | undefined,
  totalBytes: number
): { start: number; end: number } | 'unsatisfiable' | null {
  if (!rangeHeader) return null;
  const raw = Array.isArray(rangeHeader) ? rangeHeader[0] : rangeHeader;
  const match = /^bytes=(\d*)-(\d*)$/i.exec(raw.trim());
  if (!match) return 'unsatisfiable';
  const startStr = match[1];
  const endStr = match[2];
  if (!startStr && !endStr) return 'unsatisfiable';

  if (!startStr && endStr) {
    const suffixLength = Number.parseInt(endStr, 10);
    if (!Number.isFinite(suffixLength) || suffixLength <= 0) return 'unsatisfiable';
    const start = Math.max(0, totalBytes - suffixLength);
    return { start, end: totalBytes - 1 };
  }

  const start = Number.parseInt(startStr, 10);
  if (!Number.isFinite(start) || start < 0 || start >= totalBytes) {
    return 'unsatisfiable';
  }
  const parsedEnd = endStr ? Number.parseInt(endStr, 10) : totalBytes - 1;
  if (!Number.isFinite(parsedEnd) || parsedEnd < start) {
    return 'unsatisfiable';
  }
  return { start, end: Math.min(parsedEnd, totalBytes - 1) };
}

function timingSafeEqualUtf8(a: string, b: string): boolean {
  const bufA = Buffer.from(a, 'utf8');
  const bufB = Buffer.from(b, 'utf8');
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}
