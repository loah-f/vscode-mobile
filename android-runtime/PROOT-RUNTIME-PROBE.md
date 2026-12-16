# PRoot device runtime probe

## Purpose

The static Android compatibility check is only a preliminary gate. This probe
must launch the actual pinned PRoot binary against a minimal ARM64 Linux
rootfs on the target device before the installer is allowed to proceed.

## Probe command contract

The Android/native adapter should invoke PRoot with an argument array (never a
shell-interpolated host command), using the staged rootfs and its shell. The
logical guest command should:

1. verify that `/bin/sh` exists and is executable;
2. run that shell;
3. print exactly `VSCODE_MOBILE_PROOT_OK` on its own output line; and
4. exit with status zero.

The policy accepts the probe only when the process launched, did not time out,
returned exit code zero, and emitted the expected marker. A zero exit code by
itself is insufficient.

## Adapter requirements

- Use the pinned PRoot build matching `arm64-v8a`; verify its packaged digest.
- Resolve executable placement based on Android packaging rules. Do not assume
  arbitrary app data directories permit execution.
- Enforce a short timeout (default 10 seconds; hard maximum 30 seconds).
- Bound captured output, sanitize diagnostics, and avoid logging environment
  secrets or full user paths.
- On timeout, terminate the process and descendants where possible, then
  return a timeout result; never reinterpret timeout as success.
- Keep PRoot arguments as a list and avoid constructing a host shell command.
- Record launch errors, non-zero exit, timeout and marker mismatch separately.
- Do not enable installation unless the probe result is `PASSED`.

## Core implementation

`RuntimeProbePolicy` is platform-neutral and evaluates a structured execution
result. It does not itself spawn processes and does not prove device support.
The Android host/native adapter that performs the actual invocation has not
been implemented yet.

## Security and scope

PRoot is not a security boundary against malicious guest code. The Android app
sandbox remains the primary boundary. The probe only establishes that this
specific packaged PRoot executable can launch a minimal shell in the tested
rootfs on this device.
