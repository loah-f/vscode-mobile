# Android runtime

This directory is reserved for the Android-native host and Debian userspace runtime.

The existing Code OSS mobile web target remains under `out-mobile/` and is built with `pnpm run bundle-mobile`. It is not an Android application and does not itself provide a Linux process runtime.

The v1 architecture and implementation gates are documented in [Debian Hybrid Installer v1](../docs/architecture/debian-hybrid-installer-v1.md). PRoot source pinning, artifact provenance and release requirements are documented in [PRoot Android artifact policy](PROOT-ARTIFACT-POLICY.md); the current [artifact lock manifest](native/proot/proot-artifact.lock.json) is intentionally unresolved and must not be used to install a binary.

The first native PRoot capability diagnostic is in [ptrace-probe](native/proot/ptrace-probe/README.md). It currently covers only the basic TRACEME/syscall-tracing stage; it is not built or integrated into the runtime gate.

Planned modules:

- `host/`: Kotlin Android host and WebView integration.
- `installer-core/`: platform-neutral Kotlin installer contracts and state machine.
- `installer-android/`: Android storage, background work and offline document import.
- `native/rootfs-engine/`: Rust OCI layer extraction.
- `native/proot/`: pinned PRoot Android builds.

No Gradle/Android Gradle Plugin version is pinned yet. Establish the supported Android SDK, minimum Android version, ABI matrix and CI environment before adding build configuration.
