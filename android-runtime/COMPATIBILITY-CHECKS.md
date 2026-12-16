# Android device compatibility checks

## v1 support gate

The initial target is Android 10 or newer (API 29+) on 64-bit ARM.
The platform-neutral `CompatibilityPolicy` checks:

- Android API level is at least 29.
- The device advertises `arm64-v8a` or `aarch64`.
- Available app storage meets the installer-provided estimate.

The storage requirement must be calculated from the selected OCI image,
compressed downloads, extracted layers, staging space and a safety margin.
Do not hard-code one device-wide storage number.

## A static pass is not a PRoot compatibility guarantee

SDK and ABI checks cannot prove that PRoot works on a particular device.
Before enabling installation, the Android host must run a bounded device-side
probe that:

1. Places the pinned PRoot executable and a minimal ARM64 Linux test rootfs in
   an app-private location that is actually executable on that device.
2. Starts PRoot with a minimal shell command and a strict timeout.
3. Captures exit status and sanitized diagnostic output.
4. Records failures separately (for example executable mount restrictions,
   ptrace denial, SELinux restrictions, unsupported syscalls or process launch
   failures).
5. Cleans up probe files and never treats a timeout or unknown result as success.

Do not infer PRoot support from SDK level, ABI, filesystem access, or a
successful download alone. Android OEM builds and security policies can differ.

## Android adapter responsibilities

When the Android host module is created, implement an adapter that gathers
`Build.VERSION.SDK_INT`, `Build.SUPPORTED_ABIS`, and available bytes from the
actual app-private target filesystem (for example, with `StatFs` on that path).

Pass those values into `CompatibilityPolicy`. Keep Android framework imports
out of `installer-core`. The adapter must also run the real PRoot probe.

## User-facing outcomes

- `BLOCKED`: show every blocking reason and do not start installation.
- `READY_FOR_RUNTIME_PROBE`: static requirements passed; run the PRoot probe.
- Only a separate successful runtime-probe result may enable installation.

These files are implementation foundations, not a claim that an Android APK,
PRoot binary, or end-to-end installer is already working.
