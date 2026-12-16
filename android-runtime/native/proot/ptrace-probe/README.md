# Native PRoot capability probe

## Stage 1: basic ptrace

`ptrace_probe.c` is a deliberately small diagnostic for the Android app
process context. It tests only:

1. child `PTRACE_TRACEME`;
2. the child's initial `SIGSTOP`;
3. parent `PTRACE_SETOPTIONS(PTRACE_O_TRACESYSGOOD)`;
4. parent `PTRACE_SYSCALL` and at least one syscall entry/exit stop pair;
5. a bounded wait and child cleanup on failure.

It does **not** test fork/clone event delivery, exec tracing, seccomp,
PRoot itself, or a Debian rootfs. A passing result is necessary but not
sufficient for runtime approval.

### Build with the NDK (CMake harness)

A standalone CMake harness builds all four probes for `arm64-v8a` and
Android API 29+, with warnings treated as errors. CMake independently rejects
other ABIs and API levels below 29. It requires CMake 3.22.1+ and Ninja.
Set `ANDROID_NDK_HOME` to the installed NDK and run:

```sh
export ANDROID_NDK_HOME="$HOME/Android/Sdk/ndk/<installed-version>"
./build-android-arm64.sh
```

The script uses the NDK CMake toolchain and writes outputs to
`build/android-arm64/`. This harness is not yet wired into Gradle or the
Android app. It has not yet been executed in CI or against an installed NDK
in this development session.

### Run

Run only as a diagnostic child of the VSCode Mobile app process, not from
an unrelated shell if the goal is to measure the app's actual restrictions.
Capture stdout, stderr, exit code, Android API level, ABI, target SDK and
kernel release. The output is one JSON object per line. A nonzero exit code
or any `status=fail` means the baseline failed. Never treat missing output
or a timeout as success.

The probe uses a five-second monotonic deadline. It does not execute arbitrary
guest code. On a failed wait/resume path it attempts to kill and reap the
tracee. Device-level review is still required before relying on this cleanup
for production process trees.

## Stage 2: fork/exec process-tree probe

`process_tree_probe.c` is a separate diagnostic executable. It starts a
TRACEME tracee which forks one child; that child execs the fixed Android
system shell command `/system/bin/sh -c "exit 0"`. The parent tracer enables
`PTRACE_O_TRACEFORK`, `PTRACE_O_TRACEEXEC` and `PTRACE_O_TRACEEXIT`,
tracks the automatically attached child, and waits for both processes.
The tracee parent intentionally does not call `waitpid()` for that child:
the ptrace tracer is the sole consumer of the traced tasks' wait statuses.

Built automatically by `./build-android-arm64.sh` as part of the four-target harness.

This probe intentionally uses an Android system executable, not a Debian
guest binary. It verifies Android ptrace event delivery only. It does not
prove PRoot's full clone behavior, multithreaded tracing, arbitrary exec
compatibility, or Debian rootfs operation. It has a seven-second monotonic
deadline and attempts to kill/reap tracked tracees on failure.

Run it as a child of the app process. A device may restrict shell execution
or ptrace differently from a developer shell; record the exact app context.
The source has not been compiled or run yet.

## Stage 3: clone/thread event probe

`clone_thread_probe.c` creates a single Linux thread with the `clone()`
wrapper and the required `CLONE_VM | CLONE_FS | CLONE_FILES |
CLONE_SIGHAND | CLONE_THREAD` flags. The tracer enables
`PTRACE_O_TRACECLONE`, reads the new TID with `PTRACE_GETEVENTMSG`,
resumes the newly attached task, and observes task exit notifications. Both
process-tree probes wait for and reap only TIDs they explicitly track; they
do not use a catch-all `waitpid(-1)` that could consume an unrelated child
owned by the host app.

Built automatically by `./build-android-arm64.sh` as part of the four-target harness.

This checks one thread-creation path only. It does not cover all clone flag
combinations, pthread behavior, concurrent thread stress, fork-from-thread,
or PRoot's full process model. It has a bounded tracer deadline and attempts
to kill/reap tracked tasks on failure. Run it inside the app process context.

## Stage 4: optional seccomp event probe

`seccomp_probe.c` installs a minimal classic-BPF filter in a traced child.
The filter returns `SECCOMP_RET_TRACE` for `getpid` and allows other
syscalls. The parent requests `PTRACE_O_TRACESECCOMP` and checks for
`PTRACE_EVENT_SECCOMP`.

Built automatically by `./build-android-arm64.sh` as part of the four-target harness.

Interpretation:

- `status=pass` for the event means this specific seccomp tracing path worked.
- `status=unsupported` means the option, filter, or event path was unavailable
  in this app/device context. This must not invalidate ordinary ptrace if
  stages 1-3 pass.
- `status=fail` indicates a probe execution error and needs investigation.

This probe does not establish that PRoot's complete seccomp filter is safe or
compatible. It has not been compiled or executed on Android. Seccomp remains
an optional optimization; the ordinary ptrace fallback remains mandatory.

## Remaining stages

- Stress multiple simultaneous clone/fork descendants and validate all cleanup paths.
- Validate cleanup under forced timeout and injected failures on-device.
- Integrate the probe result with `RuntimeProbeGate`.
- Run on physical Android 10/API 29+ ARM64 devices and current Android
  versions from at least two vendors where possible.
- Run PRoot and Debian guest smoke tests on-device.

## Status

Source added for review. Not compiled, not run on Android, and not connected
to the installer gate. Shipping remains blocked.

## Automated build (GitHub Actions)

The repository workflow at `.github/workflows/build-ptrace-probes-android-arm64.yml`
runs on manual dispatch and relevant pushes to the feature branch. The
successful run #3 (commit `dc1729743329d846950ff43e389c755e31164549`)
downloaded the official Android NDK r30 LTS archive, verified it against the
SHA-1 checksum published by Google, verified the exact NDK revision, and
built the four ARM64/API 29 diagnostic executables. Google's downloads page publishes SHA-1 (not SHA-256)
for this archive; the workflow uses that published value and does not claim
SHA-256 archive verification. It checks ELF headers, generates SHA-256
checksums for the resulting probe binaries, and uploads a 14-day diagnostic
artifact.

The successful run uploaded artifact
`vscode-mobile-ptrace-probes-arm64-api29` (14-day retention). A successful
CI build proves compilation and ELF architecture only; it does not prove
that ptrace works on a physical Android device. Device execution,
installer-gate integration, and production approval remain separate steps.
