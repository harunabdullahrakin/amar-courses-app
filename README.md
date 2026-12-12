# AmarStudy (Android, iOS, Windows & Linux)

[Download AmarStudy](https://harunabdullahrakin.github.io/amar-courses-app/) for Android, iPhone and iPad, Windows, or Linux. The site follows GitHub Releases.

## Staging releases (Android, iOS, Windows & Linux)

Every push to `main` builds Android (`amar-courses-staging.apk`), native SwiftUI iOS (`amarstudy-staging-ios.ipa`), Windows x64 (`amarstudy-desktop-windows-x64-*.exe`), and Linux x64 (`amarstudy-desktop-linux-x64-*.AppImage` and `.deb`) and publishes them together under [GitHub Releases](https://github.com/harunabdullahrakin/amar-courses-app/releases).

- **Android:** Install `amar-courses-staging.apk`. It uses the separate `com.aistudio.amarcourses.xmkqvr.staging` package and can coexist with production AmarStudy.
- **iOS:** Install `amarstudy-staging-ios.ipa` via AltStore, SideStore, TrollStore, Sideloadly, or Xcode signing. To open locally in Xcode on macOS, run `cd ios && xcodegen generate && open AmarStudy.xcodeproj`.
- **Desktop (Windows x64 & Linux x64):** Built from `desktop/` using Electron + React + TypeScript. Run locally with `npm --prefix desktop install && npm --prefix desktop test && npm --prefix desktop run build`. See [`docs/DESKTOP_FEATURE_PARITY.md`](docs/DESKTOP_FEATURE_PARITY.md) for feature parity and Google Desktop OAuth PKCE setup (`GOOGLE_DESKTOP_CLIENT_ID`).

Debug builds, including the Google AI Studio preview, default to the staging Worker.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

On Windows, run the checked-in wrapper with `java -classpath gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain` in place of `./gradlew`.

Use Android SDK Platform 36.1 and the registered Android debug signing configuration. Set `GOOGLE_WEB_CLIENT_ID` in AI Studio Secrets or the local `.env` to the app's Google web OAuth client ID. For iOS and Desktop CI builds, optional GitHub secrets `GOOGLE_IOS_CLIENT_ID`, `GOOGLE_DESKTOP_CLIENT_ID`, `AMAR_AI_TUTOR_ENDPOINT`, and `AMAR_GEMINI_API_KEY` enable Google Sign-In and Amar Tutor. Release builds use the production Worker. For a debug build against production, pass `-PamarStaging=false`.

## Staging test plan

Sign in to staging (`https://course-platform-api-media-staging.harunabdullahrakin.workers.dev`) on an enrolled Android device using the staging test account (enrolled in the published staging courses), and report phone playback and seek results separately from the JVM unit tests.

1. **ACS regression fixture (Telegram-backed):**
   - Path: **ACS → ACS Physics Cycle 1** (course `90001`) → **Physics** → **General** → lesson `90003`
   - Verify immediate playback start, scrub/seek via HTTP `206` byte ranges on `scholar.zone.id`, and resuming after seek.

2. **Live Udvash fixture (shared player & early-playback flow):**
   - Path: **Udvash → Udvash Science Course** (course `90002`, 487 video lessons across 5 subjects and 38 chapters) → **Physics 1st Paper** → **chapter 2** → **Archive class #12737**
   - Lesson ID: `92463` · Media ID: `udvash_b0b4168df20811352fa8955b2a6de105`
   - Verify `POST /api/lessons/92463/play` returning `200 streamable` (`delivery_source=origin`) starts Media3 immediately while Telegram upload runs, and verify seeking (HTTP `206` range requests on `scholar.zone.id`).
   - Once the media box reports `ready`, verify playback continues from Telegram (`delivery_source=telegram`) on the same signed URL without losing playback position.

3. **Multi-provider catalog check:**
   - Open a **Fahad Biology** course and an **Other Courses** entry to confirm all providers share the same catalog, curriculum, and playback path.


## Microsoft Store package

The **Build Windows Microsoft Store package** workflow creates an x64 AppX submission artifact. Microsoft accepts AppX in its MSIX submission flow and signs the Store copy once it passes certification.

In Partner Center, finish account and identity verification, reserve the app name, and open **Product identity**. Set these GitHub Actions repository variables to match it exactly:

| Variable | Partner Center value |
| --- | --- |
| `STORE_IDENTITY_NAME` | Package / Identity / Name |
| `STORE_PUBLISHER` | Package / Identity / Publisher |
| `STORE_PUBLISHER_DISPLAY_NAME` | Publisher display name |

Run the workflow with a new three-part package version. The workflow uses the same desktop Google OAuth configuration as the staging installers and checks the built manifest against the supplied identity before uploading it to GitHub Actions artifacts. Submit that artifact through Partner Center. The public download page can link to the Store once the listing is live.
