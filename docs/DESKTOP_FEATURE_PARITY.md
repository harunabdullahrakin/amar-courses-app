# AmarStudy Desktop Feature-Parity Checklist (Windows x64 & Linux x64)

This document inventories every feature and API integration in the AmarStudy Android app (`app/`) and tracks parity for the Windows x64 and Linux x64 Electron + React + TypeScript desktop student apps (`desktop/`).

- **Staging Worker Origin:** `https://course-platform-api-media-staging.harunabdullahrakin.workers.dev`
- **Production Worker Origin:** `https://course-platform-api.harunabdullahrakin.workers.dev`
- **Media Delivery Origin:** `https://scholar.zone.id`

## 1. Feature Parity Matrix

| Feature Area | Android Implementation | Endpoints / Contract | Desktop Parity Status |
| :--- | :--- | :--- | :--- |
| **Branding & Design System** | AmarStudy logo (`ic_amarstudy_logo.png`), hero banner (`img_amarstudy_banner.jpg`), warm orange `#EA580C`/`#F97316` & warm ivory/obsidian Material 3 palettes, English & Bangla UI + Bangla typography | Local bundled assets + bilingual strings | Implemented (`desktop/assets/`, custom CSS tokens + Google Fonts Noto Sans Bengali / Plus Jakarta Sans) |
| **Authentication & Session** | Startup session verification, Google Sign-In, Guest public browsing, centralized 401 expiry prompt, Logout wiping user cache & offline keys | `GET /api/auth/me`, `POST /api/auth/google`, `POST /api/auth/logout` | Implemented (System browser OAuth 2.0 PKCE S256 loopback + secure OS storage; see §2 for desktop OAuth coordination) |
| **Home Dashboard** | Greeting + search bar, Quick Access (AI Tutor, MCQ Practice, Offline Downloads), Continue Watching rail, Providers rail, My Enrolled Courses, Featured Courses | `GET /api/providers`, `GET /api/courses`, `GET /api/my-courses`, `GET /api/continue-watching` | Implemented with responsive multi-column desktop layout |
| **Provider & Course Catalog** | Dynamic providers (ACS, Udvash, Fahad Biology, Other Courses, etc.), provider filter, search query, price/BDT badge, local course favorites | `GET /api/providers`, `GET /api/providers/{slug}/courses`, `GET /api/courses` | Implemented via provider-agnostic APIs |
| **Course Details & Curriculum** | Overview, Subjects tab, Documents tab; Subject → Chapter → Lesson cascading hierarchy; Lesson detail + attached lecture sheets / PDFs metadata | `GET /api/courses/{id}`, `GET /api/courses/{id}/subjects`, `GET /api/subjects/{id}/chapters`, `GET /api/chapters/{id}/lessons`, `GET /api/lessons/{id}` | Implemented |
| **Authorized Online Video Player** | `200 ready`/`streamable`, `202` preparing polling (`Retry-After`, `phase`, `progress_percent`), `401` bearer renewal preserving position, `403`/`404`/`409`/`503` clear states, proactive JWT refresh (`expires_at - 60s`), `GET /api/v1/media/{id}/status` non-blocking upload badge, `streamable` origin → Telegram transition preserving playhead, HTTP `206` Range seeking, playback speed (`0.75x–2.0x`), keyboard/fullscreen controls | `POST /api/lessons/{id}/play`, `GET https://scholar.zone.id/api/v1/media/{mediaId}/status`, `https://scholar.zone.id` streaming + `Range` | Implemented via local `127.0.0.1` loopback media proxy (strictly attaches media bearer ONLY to `https://scholar.zone.id:443`; never leaks Worker bearer) |
| **Admin-Only Delivery Source Visibility** | Shows `Source: Telegram / Direct / Origin` only when `user.role == "admin"` or `"super_admin"`; hidden from students | `user.role` + `delivery_source` | Implemented cleanly on desktop & mobile |
| **Watch Progress Sync** | Local progress persistence + periodic/event-driven `POST /api/progress` (`lesson_id`, `position_seconds`, `completed`) | `POST /api/progress`, `GET /api/continue-watching` | Implemented |
| **Synced Bookmarks & Favorites** | Synced lesson bookmark toggle/list + local course favorites | `GET /api/bookmarks`, `POST /api/bookmarks`, `DELETE /api/bookmarks/{lessonId}` | Implemented |
| **Encrypted Offline Downloads** | Public capabilities & ES256 `offline-v1` verification keys; per-lesson eligibility (`is_allowed`, package denial reason); `POST /grant` with `202` Retry-After/phase/progress; `POST /recheck` handling `200` renewal, `403` revoked, `409 OFFLINE_CONTENT_CHANGED`; AES-256-GCM chunked store (no plaintext on disk), OS key wrapping, HTTP `Range` resume verifying `content_version`, seekable in-memory decryption, queue persistence, pause/resume/retry/cancel/delete, total storage meter, account-switch/logout wipe | `GET /api/offline/capabilities`, `GET /api/lessons/{id}/offline/eligibility`, `POST /api/lessons/{id}/offline/grant`, `POST /api/lessons/{id}/offline/recheck` | Implemented (Electron `safeStorage` + Node `crypto` AES-256-GCM + ES256 JWS verifier; automatically disables persistent offline downloads when no secure OS keyring/DPAPI backend is available) |
| **MCQ Practice** | Cascading Subject → Chapter → Topic selectors, dynamic exam type / board / year / tag chips, empty states, cursor pagination (`after`), Bangla/English card typography, server-scored submissions (`choice_index` 0-based) with `correct_index` & `explanation`, local session summary & Retry Missed | `GET /api/mcq/catalog`, `GET /api/mcq/questions`, `POST /api/mcq/questions/{id}/answer` | Implemented |
| **AI Tutor (Amar Tutor)** | Modes (`Auto`, `Graph`, `Step-by-step`, `Quiz Me`), optional course context, structured JSON summary, formulas, expandable step cards, interactive SVG line/bar chart, inline mini-quiz, suggested follow-ups | Optional `AMAR_AI_TUTOR_ENDPOINT` or `AMAR_GEMINI_API_KEY` | Implemented; shows clear setup/unavailable message when unconfigured rather than fake mock answers |
| **Settings, Health & App Updates** | Light/Dark/System theme, English/Bangla language, Server Health check (`/health` + latency), GitHub Releases update check (`harunabdullahrakin/amar-courses-app`) for Windows/Linux assets + release download/open, About AmarStudy, Logout | `GET /health`, GitHub Releases REST API | Implemented |

---

## 2. Desktop Google Sign-In & Worker Audience Coordination

Desktop apps cannot use Android Credential Manager or embed an OAuth client secret safely in public client binaries. Instead, the Windows and Linux apps implement **OAuth 2.0 Authorization Code Flow with PKCE (`S256`)** via the user's default system browser and an ephemeral loopback listener (`http://127.0.0.1:<randomPort>/oauth2/callback`).

Before enabling interactive Google Sign-In on Windows and Linux against staging/production:

1. **Google Cloud Console OAuth Client**:
   - Create a **Desktop app** (or **Web application** with loopback redirect support) OAuth 2.0 Client ID for AmarStudy Desktop, and provide it via `GOOGLE_DESKTOP_CLIENT_ID` (GitHub Actions secret / `.env`).
   - Note: Google's Desktop OAuth client type (`installed`) may still emit a client secret that Google marks as non-confidential for installed apps; if Google requires `client_secret` during `https://oauth2.googleapis.com/token` exchange for your client type, set optional `GOOGLE_DESKTOP_CLIENT_SECRET` in build env/secrets, or configure a public PKCE client without a secret requirement.
2. **Cloudflare Worker `GOOGLE_CLIENT_ID` Audience Allowlist**:
   - Currently the Worker verifies the Google `id_token`'s `aud` claim against its configured `GOOGLE_CLIENT_ID` (Web/Android client ID).
   - Add the Desktop OAuth Client ID to the Worker's allowed `GOOGLE_CLIENT_ID` audience list (`POST /api/auth/google`) so tokens issued to Windows and Linux desktop logins pass audience validation on staging and production.

If `GOOGLE_DESKTOP_CLIENT_ID` is not configured at runtime, the Desktop Sign-In screen displays clear instructions and keeps **Browse Public Courses** (Guest Mode) fully usable.
