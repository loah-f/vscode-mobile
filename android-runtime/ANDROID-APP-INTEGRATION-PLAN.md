# Android app integration plan

Date: 2026-12-16

## Purpose

Define the next implementation boundary for the native diagnostics and the
existing Kotlin installer sources without pretending that an Android app or
APK already exists.

The repository currently contains platform-neutral Kotlin sources under
`installer-core`, Android-facing Kotlin source files under
`installer-android`, and standalone native diagnostic executables under
`native/proot/ptrace-probe`. There is not yet a Gradle Android application
module in this repository.

## Current verified state

- The four diagnostic C targets compile for `arm64-v8a` with Android API 29
  using the official NDK r30 LTS in GitHub Actions.
- CI validates each output as ELF64/AArch64 and uploads a diagnostic artifact.
- The binaries have not been executed on a physical Android device.
- The Kotlin sources have not yet been compiled by Gradle.
- No Android manifest, Activity, APK, JNI bridge, or instrumentation test
  target exists in this repository.

## Integration decisions

### Keep the Code OSS web editor separate

The Android host app is a separate layer. Do not replace or restructure the
existing Code OSS web build to introduce Android Gradle configuration.
Place the native host project in a dedicated directory (proposed:
`android-app/`) and consume the installer sources as explicit modules.

### Build a minimal diagnostic host before a product UI

The first Android app milestone should be a developer-only diagnostic host,
not the full editor UI. It needs only:

- a minimal Activity with a clear diagnostic status screen;
- runtime facts: API level, supported ABIs, kernel release, app target SDK;
- a controlled runner for the native probes;
- bounded stdout/stderr capture and process timeouts;
- exportable diagnostic results with sensitive paths redacted;
- no root requirement and no arbitrary shell command input.

### Decide how native probes are launched

Do not blindly copy the current standalone executables into writable app
storage and assume Android will permit execution. Android executable loading,
SELinux policy, linker behavior, APK native-library extraction, and target SDK
must be tested on-device.

Evaluate these packaging approaches in order:

1. **Native shared-library/JNI harness:** expose a small JNI entry point and
   run the probe logic in a controlled native child process where required.
   This avoids relying on arbitrary executable files in writable app data,
   but requires refactoring each probe away from a standalone-only `main()`.
2. **Packaged executable in the app's native library directory:** only if
   Android package extraction and the device's execution policy permit it.
   Verify the actual path, permissions, linker behavior, and SELinux result
   on API 29 and a current Android release.
3. **Private app files directory extraction:** do not adopt unless a real
   device test proves execution is allowed for the selected target SDK and
   Android versions. A successful chmod is not proof that execve is allowed.

The selected approach must preserve the diagnostic's process relationship:
the tracer must be the parent of the tracee. Running a probe through an
unrelated terminal app does not validate the VSCode Mobile app context.

### Gradle structure

After selecting a compatible Android Gradle Plugin, Gradle wrapper, Kotlin
plugin, and JDK combination from official compatibility documentation, create
a dedicated Gradle build under `android-app/`. Do not guess versions or
introduce an unverified toolchain.

Proposed modules:

- `:app`: minimal diagnostic host, manifest, Activity, instrumentation tests.
- `:installer-core`: existing platform-neutral Kotlin policy and state
  machine sources plus JVM unit tests.
- `:installer-android`: Android process runner and platform adapters.
- Native CMake targets: imported or built through the NDK only after the
  packaging/launch model has been validated.

The first Gradle task must compile the existing Kotlin sources and run the
core unit tests before adding app behavior.

## Required implementation sequence

1. Confirm current repository baseline and preserve the Code OSS root build.
2. Select and document a supported Gradle/AGP/Kotlin/JDK matrix from official
   documentation.
3. Create the minimal Gradle project and wire existing Kotlin source sets.
4. Compile Kotlin and run unit tests; fix compiler/test failures before UI work.
5. Build a diagnostic-only debug APK for `arm64-v8a`.
6. Implement the selected native probe packaging/launch mechanism.
7. Run basic ptrace, fork/exec, clone/thread, and optional seccomp probes from
   the app process on physical devices.
8. Feed only validated probe results into `RuntimeProbeGate`.
9. Add PRoot smoke tests and a tiny Debian rootfs test before installer work.

## Safety and release gates

- Never treat a missing probe, timeout, launch denial, or unknown result as
  success.
- Seccomp is optional; ordinary ptrace must work without it.
- Do not install Debian or enable PRoot when the runtime gate is unsupported.
- Do not download or execute an unverified PRoot artifact.
- Do not call the diagnostic APK a production VSCode Mobile release.
- Keep the user-visible status explicit: source written, compiled, device
  tested, and production-approved are distinct states.

## Open technical risks

- Android SELinux and target-SDK-dependent executable loading.
- ptrace restrictions and vendor kernel differences.
- correct tracing and cleanup of all fork/clone descendants.
- process/thread wait semantics for the clone-thread diagnostic.
- Kotlin runner process cleanup and bounded output handling.
- PRoot behavior with the actual Debian rootfs, not just isolated probes.

## Current milestone

**Native diagnostic compilation: passed.**
**Android app/Gradle integration: not started.**
**Physical-device validation: not started.**
**Production runtime approval: blocked.**
