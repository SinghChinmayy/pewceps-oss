# Pewceps

General health tracker. One app, many small components. Each component lives in its own
folder and only talks to the others through a shared metrics layer.

## Components (build in phases)

1. **Workouts**: sessions, sets, progress over time.
2. **Google Health data**: fetch and store data from Google Health.
3. **Meds and supplements**: schedule, doses, reminders, history.
4. **Skincare plan**: routines and plans in the app.
5. **Meal AI**: meal photos to trend analysis.
6. **Metrics**: shared layer that combines the components above into trends.

## Status

M0 skeleton: Kotlin + Jetpack Compose app that builds and opens a themed "Body" placeholder screen.

## Build

Native Android (Kotlin, Jetpack Compose, Gradle multi-module). Builds run on the Mac, no CI.

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # JDK 21
./gradlew assembleDebug            # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk
./gradlew test                     # unit tests
```

- **JDK:** use Android Studio's bundled JDK 21. The system `java` is 1.8 and must not be used.
- **SDK:** put `sdk.dir=/path/to/Android/sdk` in `local.properties` (git-ignored),
  or set `ANDROID_HOME`.
- **Release signing:** copy `keystore.properties.example` to `keystore.properties` (git-ignored) and
  fill it in. Without it, the release build is signed with the debug key and Gradle prints a warning.
- Modules: `:app` (shell), `:core:common` (pure Kotlin: UUIDv7, units), `:core:ui` (theme).

## Release

Releases are built on the Mac (no CI) and published to GitHub Releases, where Obtainium picks them up.

```sh
tool/release.sh v0.1.0          # stable release
tool/release.sh v0.1.0-rc1      # a -suffix tag becomes a pre-release
```

- Needs: on `main`, clean tree, `HEAD == origin/main`, the tag and release unused, `gh` logged in.
- The script reads the signing key from `$PEWCEPS_KEY_DIR` (default `~/.config/pewceps/keys/`):
  `pewceps-release.jks` + `key.properties`. It writes a
  temporary `keystore.properties` and deletes it on exit. Never commit a key or its passwords.
- After the build it checks the APK signer SHA-256 against the expected key and aborts on mismatch.
- Output: `build/pewceps-<tag>.apk`, uploaded with `gh release create` (tag created on `main`).
  `versionCode` is the commit count of `HEAD`.
- Installing on a phone: add the repo's GitHub Releases to Obtainium.

## License and data

Code is MIT licensed (see `LICENSE`). Some third-party data used during development is not included in this
repository while licensing and permissions are sorted out: the INDB nutrient workbook (`server/data/`), the RepDB
exercise dataset and images, and reference screenshots and icons of other apps. Features that depend on them
(Indian dish search, exercise illustrations) won't work in a fresh clone until those files are added locally.
The exercemus exercise data in `tool/exercise-seed/sources/exercemus/` is MIT licensed by its authors.
