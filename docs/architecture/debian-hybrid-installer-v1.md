# Debian Hybrid Installer v1

Status: implementation baseline  
Target: Android ARM64 host for the existing Code OSS mobile web package  
Distribution: Debian 13 (Trixie), arm64  
Execution model: Debian userspace on the Android Linux kernel, initially through PRoot

## Repository findings

The current `main` branch is a Code OSS source tree. Its mobile target is an isolated web package produced by `pnpm run bundle-mobile` into `out-mobile/`. The existing mobile target and its dependency policy remain independent of the Android/Linux runtime.

This project does not currently expose an Android Gradle application module at the repository root. The Debian runtime must therefore be introduced as a separate Android host layer, rather than being inserted into the web bundle or desktop build.

Relevant existing files:

- `build/next/mobile.ts`: mobile web package builder.
- `build/next/MOBILE.md`: mobile package and validation contract.
- `build/next/mobileSmoke.ts`: browser smoke test for the mobile web package.
- `build/next/mobilePolicy.json`: reviewed browser dependency boundary.

## Goals

1. Install a real Debian ARM64 userspace with glibc, Bash, coreutils and APT.
2. Support online installation and importing a previously downloaded offline bundle.
3. Cache immutable OCI blobs by digest and reuse verified content.
4. Make installation resumable and recoverable after process death.
5. Never publish a partially extracted root filesystem as the active environment.
6. Keep the Android host, installer core and Code OSS web package independently testable.

## Non-goals for v1

- A separate Linux kernel or full virtual machine.
- Android root access.
- systemd as PID 1.
- Guaranteeing every desktop Linux program works on Android.
- Running arbitrary OCI images as containers.
- Mutating the existing Code OSS mobile web build pipeline.

## Runtime architecture

```text
Android Host (Kotlin)
  ├── Installer UI / lifecycle
  ├── DebianInstaller API
  ├── Download + offline import
  ├── OCI resolver + digest cache
  ├── Install journal + recovery
  └── Runtime Manager
        ├── PRoot executable (native Android ABI)
        └── Debian ARM64 rootfs (private app data)
              ├── glibc
              ├── Bash / coreutils
              ├── APT
              └── developer tools

Code OSS mobile web package (out-mobile/)
  └── authenticated host bridge / local RPC
        └── Runtime Manager
```

The Android host is a new integration layer. The existing web package remains a browser-facing UI and must not import Android, Node.js or native modules.

## Distribution and OCI resolution

- Initial image: official `docker.io/library/debian:13` image.
- Target platform: `linux/arm64`.
- Resolve the tag once, then persist the immutable manifest digest.
- Verify each downloaded blob against its OCI descriptor digest before caching.
- Verify the unpacked layer against the config's `rootfs.diff_ids` where applicable.
- Apply layers in manifest order, including OCI/Docker whiteouts and opaque-directory semantics.
- Preserve safe file modes, symlinks and hard links; reject path traversal and unsafe device nodes.
- Treat image authenticity separately from content integrity: SHA-256 alone does not authenticate an untrusted manifest. The app's offline bundle manifest must be authenticated by a trusted signing key or another explicitly trusted distribution channel.

The tag is a discovery input, not the permanent identity of an installed environment. Production manifests must pin the resolved digest.

## Hybrid online/offline contract

Both sources feed the same resolver, verifier and installer pipeline.

Online:
1. Resolve the registry manifest for linux/arm64.
2. Download missing blobs to a temporary cache file.
3. Support HTTP range resume only when the registry response and saved validator make it safe.
4. Verify the complete blob digest before promoting it into the cache.

Offline:
1. Import a bundle containing a signed app manifest, OCI manifest/config and required layer blobs.
2. Validate bundle identity, target architecture, sizes and signatures.
3. Verify every blob digest.
4. Promote verified blobs into the same content-addressed cache.

Cache key: algorithm + digest. Never key trusted cache entries only by filename or tag.

## Transactional installation and recovery

Use a journal with explicit states:

`CHECKING -> RESOLVING -> DOWNLOADING -> VERIFYING -> EXTRACTING -> CONFIGURING -> BOOT_TEST -> COMMITTING -> COMPLETED`

Failures transition to `FAILED` or `CANCELLED`; they must not replace the active rootfs.

- Extract into a unique staging directory on the same filesystem as the final rootfs.
- Persist progress at safe checkpoints.
- On restart, reconcile the journal with actual files and re-verify incomplete artifacts.
- Run rootfs tests before activation: `/etc/os-release`, `/bin/bash`, glibc loader and basic commands.
- Activate using a same-filesystem atomic rename where supported.
- Keep the previous valid environment until the new one passes its boot test.
- Do not assume directory rename semantics are atomic across filesystems.

## Android constraints and feasibility gate

PRoot provides a Linux userspace compatibility layer, not a kernel container or VM. It does not provide independent kernel namespaces/cgroups or a normal systemd boot. The Android app sandbox remains the primary security boundary.

Before committing to the complete installer, a device spike must validate:
- PRoot execution on supported Android versions and ABIs.
- ptrace behavior and SELinux policy on target devices.
- executable placement: app-private data may be mounted no-exec on modern Android; test a packaged native executable in the app's supported native-library location.
- storage quota, free-space estimation and low-storage recovery.
- WebView/host bridge lifecycle and process termination behavior.

Do not claim stronger isolation than the Android application sandbox plus PRoot actually provides.

## Initial module boundaries

- `android-runtime/host`: Android application shell and WebView/asset host.
- `android-runtime/installer-core`: platform-neutral Kotlin contracts, state machine and manifest models.
- `android-runtime/installer-android`: Android storage, WorkManager and URI import adapters.
- `android-runtime/native/rootfs-engine`: Rust OCI layer application and safe extraction.
- `android-runtime/native/proot`: pinned PRoot build and Android ABI packaging.
- `android-runtime/docs`: device matrix, threat model and test plans.

The exact Gradle/AGP/Kotlin versions and native packaging strategy must be selected after checking the repository's intended Android SDK/CI environment. Do not add a second root-level Gradle build that conflicts with the Code OSS pnpm build.

## Acceptance criteria for the first device milestone

1. Install/import a pinned Debian 13 ARM64 OCI bundle.
2. Reject a modified layer and an unauthenticated offline manifest.
3. Resume an interrupted download without accepting partial content.
4. Recover safely from process death during extraction.
5. Launch Bash through PRoot on a supported ARM64 Android device.
6. Confirm `cat /etc/os-release`, `ldd --version` (or loader verification), `apt-get update` and a simple shell script.
7. Preserve the prior rootfs if any installation or boot test fails.

## Next implementation slice

Build a platform-neutral installer core first: OCI descriptor models, manifest validation, digest verification, install-state journal and unit tests. In parallel, run the PRoot-on-device feasibility spike before implementing the full rootfs extractor.
