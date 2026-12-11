# Amar Courses Android

## Staging playback build

Every push to `main` builds a signed APK and publishes it under [GitHub Releases](https://github.com/harunabdullahrakin/amar-courses-app/releases). Install `amar-courses-staging.apk`. It uses the separate `com.aistudio.amarcourses.xmkqvr.staging` package and can coexist with Amar Courses. The GitHub signing certificate and this package must be registered as an Android OAuth client to test Google sign-in.

Debug builds, including the Google AI Studio preview, default to the staging Worker.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

On Windows, run the checked-in wrapper with `java -classpath gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain` in place of `./gradlew`.

Use Android SDK Platform 36.1 and the registered Android debug signing configuration. Set `GOOGLE_WEB_CLIENT_ID` in AI Studio Secrets or the local `.env` to the app's Google web OAuth client ID. Release builds use the production Worker. For a debug build against production, pass `-PamarStaging=false`.

Sign in to staging with the test account and enroll its staging user in course `90001`. Open **My Courses → Staging media test course → Playback test → Verified Telegram sample** and play lesson `90003`. Check that video starts and that seeking resumes at a new position.
