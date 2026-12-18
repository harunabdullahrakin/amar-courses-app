# AmarStudy Offline Video Download Optimization — Backend Specification

> **Repository Scope Note:** This repository contains only the Android, iOS, and Desktop client applications. The Cloudflare Worker, Telegram storage layer, and `x96mini` media server live outside this repository. All Android client negotiations implemented in this upgrade are **100% backward compatible** with the existing Worker endpoints.

---

## 1. Backward-Compatible API Contract Additions

### 1.1 `POST /api/offline/lessons/{lessonId}/eligibility`
Add the following **optional** fields alongside existing `lesson_id`, `is_allowed`, and `reason`:

```json
{
  "success": true,
  "lesson_id": 123,
  "is_allowed": true,
  "default_quality": "480p",
  "duration_seconds": 3240,
  "variants": [
    {
      "quality": "360p",
      "label": "Data Saver (360p)",
      "codec": "h264",
      "mime_type": "video/mp4",
      "source_type": "MP4",
      "width": 640,
      "height": 360,
      "bitrate_bps": 420000,
      "estimated_bytes": 170100000,
      "is_recommended": false
    },
    {
      "quality": "480p",
      "label": "Standard (480p)",
      "codec": "h264",
      "mime_type": "video/mp4",
      "source_type": "MP4",
      "width": 854,
      "height": 480,
      "bitrate_bps": 720000,
      "estimated_bytes": 291600000,
      "is_recommended": true
    },
    {
      "quality": "720p",
      "label": "High Quality (720p)",
      "codec": "h264",
      "mime_type": "video/mp4",
      "source_type": "MP4",
      "width": 1280,
      "height": 720,
      "bitrate_bps": 1400000,
      "estimated_bytes": 567000000,
      "is_recommended": false
    },
    {
      "quality": "original",
      "label": "Original",
      "codec": "h264",
      "mime_type": "video/mp4",
      "source_type": "MP4",
      "bitrate_bps": 2800000,
      "estimated_bytes": 1134000000,
      "is_recommended": false
    }
  ]
}
```

### 1.2 `POST /api/offline/lessons/{lessonId}/grant`
**Client request body** (additive fields ignored cleanly by older Worker versions):
```json
{
  "device_id": "...",
  "preferred_quality": "480p",
  "supported_codecs": ["h265", "h264"],
  "accepted_formats": ["mp4", "hls", "dash"]
}
```

**Worker response (`200 OK`)** — additive fields:
```json
{
  "success": true,
  "grant_id": "g_...",
  "lesson_id": 123,
  "account_id": "u_...",
  "device_id": "...",
  "content_version": "v4-480p-h264",
  "expires_at_epoch_ms": 1790000000000,
  "is_offline_allowed": true,
  "license_token": "<ES256 offline-v1 JWT>",
  "download_url": "https://scholar.zone.id/offline/media/123_480p.mp4",
  "headers": {
    "Authorization": "Bearer <short-lived-media-token>"
  },
  "download_expires_at_epoch_ms": 1788000000000,
  "mime_type": "video/mp4",
  "total_bytes": 291600000,
  "selected_quality": "480p",
  "codec": "h264",
  "source_type": "MP4",
  "variants": [ ... ]
}
```

- When the optimized variant is still being transcoded or staged into Telegram cache, continue returning **`202 Accepted`** with `status: "preparing"`, `retry_after_seconds`, `phase`, and `progress_percent`. The Android client already polls `202` cooperatively.
- Bind the ES256 `license_token` (`offline-v1`) to `(account_id, device_id, lesson_id, content_version, grant_id)` exactly as before; include the selected variant suffix or source hash in `content_version` so version checks remain exact.

---

## 2. Single-Pass Transcoding & Shared Cache Across All Providers

Preserve the existing shared infrastructure (**Cloudflare Worker + Telegram Storage + `x96mini`**) across **ACS, Udvash, Fahad Biology, and future providers**:

1. **Resolution Order (Zero Unnecessary Transcoding):**
   - **Step A — Reuse Cached Optimized Variant:** Look up `(provider, canonical_media_key, content_version, quality, codec)` in Cloudflare D1/KV. If already stored in Telegram / origin disk cache, return `download_url` immediately (`200 OK`).
   - **Step B — Prefer Upstream Lower-Bitrate Rendition:** If the provider (Udvash CDN, Bunny/Cloudflare Stream, YouTube/muxed HLS/DASH, etc.) already exposes an authorized `480p` / `360p` / `720p` stream, fetch/remux or serve that authorized variant directly instead of downloading and re-encoding a multi-gigabyte `1080p` MP4.
   - **Step C — Single-Pass Transcode on Demand:** Only if no matching rendition exists, enqueue **one** background transcode job for `(canonical_media_key, content_version, quality, codec)`. Deduplicate concurrent requests for the same key (other students asking for the same `480p` lesson attach to the same job and receive `202 preparing` until the single Telegram upload finishes).

2. **Never Block Online Playback:**
   - `POST /api/lessons/{id}/play` (`200 streamable`) MUST stay completely independent of offline transcoding queues so online watching starts immediately.
   - If the `x96mini` media server handles both online proxying and offline encoding, run offline transcodes at low priority (`concurrency = 1`, `nice -n 15`, `ionice -c 3`) so CPU and disk I/O never starve live online streams.

---

## 3. Recommended FFmpeg Profiles for Lecture Clarity (Board Text + Audio)

Lectures differ from movies: slides, handwriting, whiteboards, and speech clarity matter more than high frame rates.

- **Default `480p` (`h264`, recommended):**
  ```bash
  ffmpeg -y -i input.mp4 \
    -vf "scale=-2:480:flags=lanczos" \
    -r 24 \
    -c:v libx264 -profile:v high -level 3.1 -preset veryfast -crf 24 \
    -maxrate 750k -bufsize 1500k -pix_fmt yuv420p \
    -g 48 -keyint_min 48 -sc_threshold 0 \
    -c:a aac -b:a 96k -ac 2 -ar 44100 \
    -movflags +faststart \
    output_480p_h264.mp4
  ```
- **Data Saver `360p` (`h264`):**
  - `scale=-2:360:flags=lanczos`, `-crf 26 -maxrate 400k -bufsize 800k`, `-c:a aac -b:a 64k`, `-movflags +faststart`
- **High Quality `720p` (`h264`):**
  - `scale=-2:720:flags=lanczos`, `-crf 23 -maxrate 1400k -bufsize 2800k`, `-c:a aac -b:a 112k`, `-movflags +faststart`
- **Optional `H.265` (`hevc`, only when `"h265"` is in `supported_codecs`):**
  - Replace `-c:v libx264 ...` with `-c:v libx265 -tag:v hvc1 -preset faster -crf 26 -maxrate 550k -bufsize 1100k` (for 480p) — ~25–35% smaller at equivalent board readability.

> `-movflags +faststart` places the `moov` atom at the beginning of the MP4 so Media3 can start seeking and playing immediately, and also improves progressive cache reuse.

---

## 4. `scholar.zone.id` HTTP Range & Concurrency Requirements

To maximize the Android client's adaptive multi-connection `Range` downloader (`2..4` parallel workers in 1 MiB slices) and online stream cache reuse:

1. Return **`Accept-Ranges: bytes`**, exact **`Content-Length`**, and a stable **`ETag`** on `https://scholar.zone.id/...` media responses (both `/play` online streams and `/offline` downloads).
2. Return **`206 Partial Content`** with `Content-Range: bytes <start>-<end>/<total>` for `Range: bytes=<start>-<end>` requests.
3. Keep HTTP/2 multiplexing and keep-alive enabled in Cloudflare / Nginx in front of `x96mini` so up to 4 concurrent range connections from a single client succeed cleanly without connection resets.
4. Keep authorization isolated: the short-lived `Authorization: Bearer ...` header returned in `grant.headers` must remain scoped strictly to `scholar.zone.id` (never the Worker session token).
