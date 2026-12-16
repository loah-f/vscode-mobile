# Android diagnostic host (early development)

This is a separate Gradle build for the Android host layer. It deliberately
does not modify the Code OSS root build.

## Toolchain

- Android Gradle Plugin: 8.13.2
- Gradle: 8.13
- Kotlin Gradle Plugin: 2.3.10
- JDK: 17
- Android compile SDK: 36
- Android minimum SDK: 29
- Debug application ID: `com.vscodemobile.dev.debug`

The selected versions are pinned (no dynamic version ranges). AGP 8.13.2
documents Gradle 8.13 and JDK 17 compatibility and Kotlin 2.3 support. Kotlin
2.3.10's published compatibility range includes AGP 8.13 and Gradle 8.13.

## Build

With JDK 17, Gradle 8.13, and Android SDK platform 36 installed:

```sh
gradle -p android-app :installer-core:test :installer-android:build
gradle -p android-app :app:assembleDebug
```

The CI workflow `.github/workflows/android-diagnostic-host.yml` performs
these commands and uploads the debug APK for 14 days. It uses the Android SDK
preinstalled on the GitHub-hosted Ubuntu runner and installs only the required
platform/build-tools packages, rather than invoking the deprecated
`sdkmanager tools` package through an SDK setup action.

## Scope and limitations

The current Activity is a diagnostic placeholder. It reports Android API,
release, supported ABIs, device model, and kernel release. It does not run
ptrace probes, install PRoot, download Debian, or provide the Code OSS editor.

The existing Kotlin source directories are wired as JVM modules so they can
be compiled and tested before we introduce Android-specific APIs. This is
an intentional first integration step; the process runner still needs review
for Android lifecycle, cancellation, process-tree cleanup, and device policy.

The native C probe executables are not packaged in this APK yet. Their
successful CI compilation is separate from execution inside the app process.

## Next gates

1. Resolve any Gradle/Kotlin compilation or unit-test failures in CI.
2. Produce and inspect the debug APK.
3. Install on a physical API 29+ arm64 device.
4. Verify native executable loading and ptrace behavior from the app process.
5. Only then connect the validated result to the runtime gate.
