# Android ptrace/seccomp validation plan

Date: 2026-12-16

## Decision

Do not copy a Termux ptrace/seccomp patch into VSCode Mobile yet. First
establish the behavior of the pinned upstream PRoot build on the supported
Android runtime (Android 10 / API 29+, arm64-v8a).

PRoot depends on tracing its child processes. The first hard gate is
`PTRACE_TRACEME` plus a functioning parent-side ptrace/wait loop. Seccomp
acceleration is a separate, optional optimization and must never be treated
as proof that basic ptrace works.

## Source observations

### Pinned upstream PRoot

At `proot-me/proot@25dc6a3134891f98a79f57ce1c2c1b23ff15cad1`:

- `src/tracee/event.c` starts the guest child with
  `ptrace(PTRACE_TRACEME)`, stops it with `SIGSTOP`, and has the parent
  process handle trace events.
- The event loop requests the normal fork/clone/exec/exit ptrace options plus
  `PTRACE_O_TRACESECCOMP`.
- If setting the seccomp ptrace option fails, this version retries with the
  ordinary ptrace options. This is the intended slower tracing fallback.
- `src/syscall/seccomp.c` installs a seccomp filter returning
  `SECCOMP_RET_TRACE` for PRoot-relevant syscalls. Failure to install the
  filter is returned to the caller; the launch path currently ignores that
  return value, leaving ordinary ptrace as the fallback.

### Termux comparison tree

At `termux/proot@313522956f1b189a231ae26e06b345c323eb8f44`:

- `src/tracee/event.c` contains an Android kernel-version helper intended
  to account for old Android kernels that backported seccomp filtering but
  did not implement `PTRACE_EVENT_SECCOMP` correctly.
- The helper's presence alone is not evidence that it is active in the
  runtime path; it must be traced through call sites before adoption.
- The same tree has additional changes in syscall entry/exit and seccomp
  handling. These are broader behavioral changes, not a safe one-line
  compatibility patch.

The Android kernel version string is not a sufficient runtime capability
test: vendor kernels may backport features, and version strings can be
nonstandard. We should test the operation we need and observe its result.

## Required probe sequence

Implement this as a small native diagnostic/probe, separate from the
installer's success decision until it has been validated.

1. **Process launch:** create a child process and confirm it can be waited on.
2. **TRACEME:** child calls `PTRACE_TRACEME`; record errno if denied.
3. **Initial stop:** child raises `SIGSTOP`; parent must receive a stopped
   status using `waitpid(..., __WALL)`.
4. **Syscall tracing:** set `PTRACE_O_TRACESYSGOOD`, resume with
   `PTRACE_SYSCALL`, and confirm entry/exit stops for a harmless syscall.
5. **Process tree:** trace a child that forks/creates a child process and
   confirm fork/clone events and wait/reap behavior. The current
   `process_tree_probe.c` covers one fork event; `clone_thread_probe.c`
   covers one `CLONE_THREAD` event. Both probes restrict wait/reap operations
   to explicitly tracked tracee IDs to avoid consuming unrelated host-app
   child processes.
6. **Exec transition:** trace a harmless executable transition and confirm
   the exec event and continued tracing. The current `process_tree_probe.c`
   covers a controlled `/system/bin/sh -c "exit 0"` exec.
7. **Seccomp availability:** only after steps 1-6 pass, attempt a minimal
   `SECCOMP_RET_TRACE` filter with `PR_SET_NO_NEW_PRIVS` and
   `PR_SET_SECCOMP`; record whether the filter installs and whether the
   expected ptrace seccomp event is observed. The new `seccomp_probe.c`
   exercises this isolated path for `getpid`; it does not replace testing
   PRoot's actual filter.
8. **Fallback:** repeat the process-tree and exec tests with seccomp disabled.
   This is the required baseline path; the runtime must not depend on seccomp
   acceleration to pass.

The probe must have a hard timeout, reap/kill all children on every failure,
and emit structured results including operation, success, errno, and kernel
release. It must not run arbitrary guest code.

## Failure classification

- `PTRACE_TRACEME` fails with `EPERM` or `EACCES`: ptrace is unavailable
  in this app/device execution context; mark runtime unsupported.
- `waitpid` never receives the expected stop or syscall events: fail the
  probe and clean up the process tree.
- Ordinary syscall tracing works but seccomp filter installation fails:
  keep the non-seccomp PTRACE_SYSCALL path; do not reject the runtime solely
  for missing acceleration.
- Filter installation succeeds but the expected seccomp ptrace event is not
  observed: disable seccomp acceleration and use the ordinary ptrace path.
- Fork/clone or exec tracing fails: reject the runtime even if the initial
  TRACEME check passed.

Never silently convert a timeout or unknown result into success.

## Device validation matrix

At minimum, validate on physical arm64 devices for:

- Android 10 / API 29 (minimum supported API);
- a current Android release;
- at least two device/kernel vendors where possible.

Record Android API, ABI, kernel release, app target SDK, probe build ID,
result per step, errno, and cleanup result. Emulator-only success is not
sufficient for release approval.

## Release gate

No PRoot artifact is approved until:

- the basic ptrace sequence passes on the supported device matrix;
- fork/clone, exec and process cleanup pass;
- seccomp either passes its event test or is explicitly disabled with the
  ordinary ptrace path verified;
- the probe is integrated into the runtime gate and instrumentation tests;
- the actual PRoot binary passes Debian guest smoke tests on-device.

## Current status

- Source inspection: completed for the two pinned references.
- Native diagnostics: stages 1-3 cover basic TRACEME/syscall tracing, fork/exec, and clone/thread; stage 4 adds an isolated optional seccomp event probe under `native/proot/ptrace-probe/`.
- PRoot's production seccomp behavior: not validated; the new probe tests only a minimal getpid filter.
- Native build: passed in GitHub Actions run #3 using official NDK r30 LTS; all four binaries compiled and passed ELF64/AArch64 checks. Artifact: `vscode-mobile-ptrace-probes-arm64-api29`. Run: https://github.com/loah-f/vscode-mobile/actions/runs/49896808962.
- Physical Android device tests: not run.
- Runtime gate integration: not done; neither diagnostic is wired into the installer.
- Shipping status: blocked.
