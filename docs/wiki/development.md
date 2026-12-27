# Development

## Building

Requires JDK 17 and the Android SDK (compileSdk 36).

```
./gradlew :dsp:test :app:testDebugUnitTest   # unit tests (also renders docs/screenshots)
./gradlew :app:lintRelease :app:assembleRelease
```

All signal processing lives in the pure-Kotlin `:dsp` module and is tested on the JVM against simulated systems (linear, low-pass, quadratic/cubic nonlinearity with known harmonic levels, a frequency-limited rattle, latency jitter between averages, rooms with known reverberation time per band). The methods are described in [ALGORITHMS.md](../ALGORITHMS.md) and, with formulas, in the [in-app wiki articles](../../app/src/main/assets/wiki/index.md).

The screenshots in `docs/screenshots` are rendered by the screenshot tests from a simulated loudspeaker (bass roll-off, rising bass distortion, a rattle around 120 Hz) and a simulated hall, each in light (`name.png`) and dark (`name-dark.png`).

The app targets arm64-v8a only (`abiFilters`): the only native code is ARCore's client library (for the room map's camera tracking), which is kept to arm64, and CI checks that.

The room map uses [ARCore](https://developers.google.com/ar) (`com.google.ar:core`) as an optional dependency: the manifest marks it optional, so the app installs and runs on phones without it. Its use is subject to the [Google APIs Terms of Service](https://developers.google.com/terms) and the [ARCore Additional Terms of Service](https://developers.google.com/ar/develop/terms).

## CI

`.github/workflows/ci.yml` runs on every branch push. Work happens on branches that are merged into `main` via pull request.

- **Tests**: unit tests (DSP and app), lint, and the screenshot tests. Changed screenshots are committed to `docs/screenshots` on the branch that was pushed.
- **Release build** (after the tests pass): checks the signing secrets, builds the signed arm64 release APK, verifies signature and ABI, and uploads the APK unzipped as a workflow artifact. On the run page, the artifact link (also in the run summary) downloads the `.apk` directly (needs a GitHub login). The build number shown in the app (Settings, About) is the CI run number.
- **Nightly**: every push to `main` also replaces the `nightly` pre-release, so the newest main build is always at a fixed URL that works without login: [Audio-Analyzer-nightly-arm64.apk](https://github.com/KaiFra/PA-Analyzer/releases/download/nightly/Audio-Analyzer-nightly-arm64.apk)

Pushing a tag like `v0.5.0` also publishes a GitHub release with the signed APK; the tag becomes the version name.

## Releasing

1. In [CHANGELOG.md](../../CHANGELOG.md), replace *unreleased* in the version's heading with the date, and add its link at the end of the file (`[0.5.0]: https://github.com/KaiFra/PA-Analyzer/releases/tag/v0.5.0`). Name under *Not tested with real hardware* what was only simulated.
2. Set the next version in `app/build.gradle.kts` if it isn't there yet, and merge to `main`.
3. Go through the [phone checklist](../TESTING.md) with the nightly build.
4. Tag `main` and push the tag. The release notes are the version's section of the changelog (`.github/scripts/release-notes.sh`); without it, or while it says *unreleased*, the run fails before it builds.

## Release signing

Release signing uses these repository secrets; the build job stops with a specific error if one is missing or wrong (bad base64, wrong keystore password, unknown alias, wrong key password):

| Secret | Content |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Key alias |
| `ANDROID_KEY_PASSWORD` | Optional: only if the key has its own password (older JKS keystores). Otherwise the keystore password is used. |
