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

### Build (manual, not yet wired into Gradle/CMake)

From an Android NDK environment, for example:

```sh
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang" \
  -std=c11 -Wall -Wextra -Werror -O2 \
  ptrace_probe.c -o ptrace_probe
```

The command is a proposed build invocation; it has not been executed in CI.
The source is ARM64-oriented through the build target, but contains no
Android SDK or Gradle integration yet.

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

Build with the same NDK compiler command as stage 1, substituting
`process_tree_probe.c` and output name `process_tree_probe`.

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
process-tree probes now wait for and reap only TIDs they explicitly track;
they do not use a catch-all `waitpid(-1)` that could consume an unrelated
child owned by the host app.

Build with the same NDK command as stage 1, substituting
`clone_thread_probe.c` and output name `clone_thread_probe`.

This checks one thread-creation path only. It does not cover all clone flag
combinations, pthread behavior, concurrent thread stress, fork-from-thread,
or PRoot's full process model. It has a bounded tracer deadline and attempts
to kill/reap tracked tasks on failure. Run it inside the app process context.



## Stage 4: optional seccomp event probe

`seccomp_probe.c` installs a minimal classic-BPF filter in a traced child.
The filter returns `SECCOMP_RET_TRACE` for `getpid` and allows other
syscalls. The parent requests `PTRACE_O_TRACESECCOMP` and checks for
`PTRACE_EVENT_SECCOMP`.

Build with the same NDK command as stage 1, substituting
`seccomp_probe.c` and output name `seccomp_probe`.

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
