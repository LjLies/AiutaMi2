# Building AiutaMi

The build requires JDK 17+ and the Android SDK with platform 37.2 (`platforms;android-37.2`).

```bash
./gradlew assembleDebug
```

```bash
./gradlew testDebugUnitTest
```

For Lombardy's own crowding index the build needs credentials: see [REGIONS.md](REGIONS.md).

Render the screens to PNG files:

```bash
./gradlew testDebugUnitTest --tests '*ScreenshotTest*' -Pscreenshots=/tmp/shots
```

The store screenshots come out in `/tmp/shots/store/<locale>/`; copy them to
`fastlane/metadata/android/<locale>/images/phoneScreenshots/`. They show what the services answered on
22 December 2026 (`app/src/test/resources/live/`).

[`.github/workflows/build.yml`](../.github/workflows/build.yml) builds, tests and lints every push, the
way F-Droid's build server does.
