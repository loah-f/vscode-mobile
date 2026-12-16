# PRoot device runtime probe

## Purpose

The static Android compatibility check is only a preliminary gate. This probe
must launch the actual pinned PRoot binary against a minimal ARM64 Linux
rootfs on the target device before the installer is allowed to proceed.

## Probe command contract

The Android/native adapter invokes PRoot with an argument array (never a
shell-interpolated host command), using the staged rootfs and its shell. The
logical guest command must:

1. verify that `/bin/sh` exists and is executable;
2. run that shell;
3. print exactly `VSCODE_MOBILE_PROOT_OK` on its own output line; and
4. exit with status zero.

The policy accepts the probe only when the process launched, did not time out,
returned exit code zero, and emitted the expected marker. A zero exit code
by itself is insufficient.

## Process runner added

`installer-android/ProotProbeRunner.kt` now provides a first process-runner
implementation. It:

- accepts the exact PRoot executable and staged rootfs paths from its caller;
- validates that the executable and rootfs shell are present;
- passes arguments directly through `ProcessBuilder`, without a host shell;
- merges stderr into stdout and drains output while enforcing a character cap;
- enforces a configurable timeout (10 seconds by default; 30 seconds maximum);
- terminates the PRoot process on timeout and returns a structured execution
  result for `RuntimeProbePolicy` to evaluate.

This is adapter source code, not yet an Android-integrated or device-verified
implementation. It has not been compiled in this repository.

## Remaining Android integration requirements

- Package and pin a PRoot executable matching `arm64-v8a`; verify its digest.
- Resolve an executable location supported by Android packaging rules. Do not
  assume arbitrary app data directories permit execution.
- Confirm how the packaged executable obtains required native libraries.
- Connect this runner to the Android host and pass its result through
  `RuntimeProbePolicy`. Installation must remain disabled unless the result is
  `PASSED`.
- On timeout, this first runner terminates the PRoot process. The Android/native
  integration must verify whether guest descendants are also stopped on each
  supported device; if not, use a process-group/native supervisor strategy.
- Bound captured output, sanitize diagnostics, and avoid logging environment
  secrets or full user paths.

## Security and scope

PRoot is not a security boundary against malicious guest code. The Android app
sandbox remains the primary boundary. The probe only establishes that this
specific packaged PRoot executable can launch a minimal shell in the tested
rootfs on this device.


## Policy and adapter wiring added

Two small integration layers now connect the existing pieces:

- `installer-android/ProotRuntimeProbe.kt` calls `ProotProbeRunner` and
  immediately evaluates its structured execution with `RuntimeProbePolicy`.
- `installer-core/RuntimeProbeGate.kt` combines the static compatibility
  report with the runtime result. It skips the runtime probe when static
  compatibility is blocked and exposes `installationAllowed` only when the
  device is statically compatible **and** the probe status is `PASSED`.
  A missing runtime result remains a closed gate.

These are source-level integration steps. They have not yet been compiled,
unit-tested, wired into an Android application lifecycle, or verified on a
physical device. The caller must still supply the real device information,
storage estimate, pinned PRoot executable and staged rootfs.
