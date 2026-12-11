# Amar Courses Android

## Staging playback build

Build the debug APK with the staging Worker selected.

```sh
./gradlew -PamarStaging=true :app:testDebugUnitTest :app:assembleDebug
```

On Windows, run the checked-in wrapper with `java -classpath gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain` in place of `./gradlew`.

Use Android SDK Platform 36.1 and the registered Android debug signing configuration. Set `GOOGLE_WEB_CLIENT_ID` in AI Studio Secrets or the local `.env` to the app's Google web OAuth client ID. Ordinary debug and release builds default to the production Worker.

For Google AI Studio's standard preview build, set `AMAR_STAGING=true` in that project's Secrets and rebuild the preview. The setting applies only to debug builds. An explicit `-PamarStaging` value overrides it.

Sign in to staging with the test account and enroll its staging user in course `90001`. Open **My Courses → Staging media test course → Playback test → Verified Telegram sample** and play lesson `90003`. Check that video starts and that seeking resumes at a new position.
