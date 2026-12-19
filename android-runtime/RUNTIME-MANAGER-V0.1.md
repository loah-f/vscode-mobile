# Runtime Manager v0.1

Status: proposed implementation contract  
Target: Android ARM64, Galaxy S20 FE first device  
Userspace: Debian 13 (Trixie), ARM64  
Execution: Termux-patched PRoot, no Android root

## Repository baseline

The default `main` branch is the Code OSS source tree. Its `bundle-mobile` target builds a dedicated Agents mobile web package; it is not an Android APK and is not the full editor workbench.

Earlier experimental branches contain Android Gradle hosts and Debian installer prototypes, but they diverge from current `main`. Their code must be reviewed and selectively ported; do not merge either branch wholesale.

The PRoot binary and Debian rootfs have been exercised from Termux on a Galaxy S20 FE. That proves the userspace works in the Termux app context, not yet that the same executable can run from the VSCode Mobile app sandbox.

## v0.1 objective

Provide one app-owned Debian session that can be started, kept alive, interacted with, resized, and stopped by the Android host. The first user-facing milestone is a real Bash terminal connected to the editor UI.

A terminal that only sends complete commands through stdin/stdout is not sufficient for the intended experience. v0.1 should use a pseudo-terminal (PTY), so Bash can detect an interactive terminal and terminal applications can receive terminal dimensions and control sequences.

## Components

- **RuntimeManager** — owns runtime state and session lifecycle. States: STOPPED, STARTING, RUNNING, STOPPING, FAILED.
- **ProotLauncher** — validates executable/rootfs paths and constructs an argument array and environment. It must not build a shell-interpolated command string.
- **PtySession** — creates the PTY, launches PRoot as its child, exposes byte streams, supports resize, and reports exit status.
- **TerminalBridge** — transports terminal input, output, resize events and lifecycle events between the Android host and the web workbench.
- **RuntimeDiagnostics** — records bounded, redacted diagnostics without treating an unverified or timed-out probe as success.

## Launch contract

The launcher must use the exact PRoot syntax verified on the target device. In particular, do not insert a `--` separator: the tested PRoot build does not accept it.

The initial environment should be explicit and minimal:

- PRoot executable from a location proven executable by Android for the app's target SDK.
- Debian rootfs in the app's private storage after a separate installation/import flow.
- `PROOT_TMP_DIR` inside app-private writable storage.
- `--link2symlink` to emulate hard links required by package managers.
- Bind `/proc` and the Android `/dev/random` and `/dev/urandom` devices only after the app-context paths and permissions are verified.
- Do not require `/sys`; the current Android device denied the attempted bind.
- Do not change Android permissions, SELinux policy, or mount state to bypass platform restrictions.

The initial shell command is Bash with a stable working directory. The launcher passes arguments as an argv array and supplies a controlled environment.

## PTY and web terminal boundary

The web terminal renderer should remain separate from process execution. The Android host owns the PTY and PRoot process; the workbench only sends input and receives output through a narrow, authenticated local bridge.

The bridge contract needs these operations:

- start a session with a requested working directory;
- write terminal input bytes;
- resize rows and columns;
- receive output bytes and process/lifecycle events;
- stop the session and confirm process cleanup.

Do not assume desktop `node-pty` can be loaded inside Android WebView. Its native Node addon is not an Android host integration. Evaluate an Android NDK/JNI PTY adapter and verify it on a physical device before selecting it.

## Safety and reliability requirements

- Android's application sandbox remains the primary security boundary. PRoot is a userspace compatibility layer, not a VM or a stronger security sandbox.
- Never execute an unverified PRoot artifact or install a rootfs before its manifest and content are verified.
- Bound captured diagnostic output; do not buffer unlimited terminal output in memory.
- Handle Activity recreation, app backgrounding, cancellation, process death and stale sessions.
- Stop the PRoot process tree on explicit session shutdown; test descendant cleanup.
- Keep runtime files in app-private storage and do not expose arbitrary filesystem paths through the bridge.
- A failed start, missing executable, timeout, or unknown probe result must fail closed.

## Implementation sequence

1. Reconcile the experimental Android host and installer code with current `main`; port only reviewed files.
2. Build a minimal Android host APK and prove the packaged PRoot executable can launch from the app process on the physical device.
3. Implement and test the PTY adapter independently, including input/output, resize, signals and cleanup.
4. Implement `RuntimeManager` and the PRoot launch contract with unit tests.
5. Start a persistent Debian Bash session from the APK and verify `/etc/os-release`, `id`, `node --version` and a simple script.
6. Connect the PTY session to the web terminal through the host bridge.
7. Only then connect the terminal UI to the Code OSS workbench and build an installable developer APK.

## Acceptance criteria for v0.1

- The APK starts PRoot from its own app process without root.
- A persistent interactive Bash session opens in Debian 13 ARM64.
- Input, output, terminal resize and Ctrl-C work.
- `pwd`, `ls`, `node --version` and a small Node.js program work from that session.
- Closing the terminal stops the session and its descendants without leaving orphan processes.
- The app reports unsupported execution or PTY behavior clearly instead of silently falling back to a simulated terminal.

## Explicitly out of scope

- Claiming that the full VS Code editor is already integrated into the APK.
- Shipping a production installer or runtime before artifact provenance and device validation are complete.
- Supporting every Linux program or systemd as PID 1.
- Treating the Termux test result as proof that execution from the Android app sandbox works.

## Physical-device validation — 2026-12-19

The Runtime Manager 0.3.0 diagnostic APK was tested on a Samsung Galaxy S20 FE (SM-G780G), Android 13 (API 33), ARM64.

Confirmed results:

- **PRoot app-process launch: SUCCESS.** The packaged ARM64 PRoot executable ran from the Android application process with exit code 0. The reported build identifier was `31352295-dirty`.
- **PTY allocation: SUCCESS.** The native JNI probe opened a PTY pair, configured and read back a size of 80 columns by 24 rows, and closed both descriptors successfully.

These results validate app-context PRoot binary execution and PTY allocation/configuration on this device. They do **not** yet validate a PRoot process attached to the PTY, Debian rootfs startup, an interactive Bash session, terminal I/O/signals, or process-tree cleanup. The Debian runtime remains uninstalled in this diagnostic APK, and the interactive PTY session remains unimplemented.

