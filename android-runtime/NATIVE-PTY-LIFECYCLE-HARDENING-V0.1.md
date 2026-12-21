# Native PTY lifecycle hardening plan (v0.1)

## Status

Implementation plan for `fix/native-pty-lifecycle-v0.1`. This document does not claim that the native lifecycle is fixed or device-validated.

## Problems being addressed

The current adapter exposes a raw PTY master file descriptor to independent JNI calls. A blocking `read()` can overlap `close()`; closing a descriptor from another thread is not a reliable cancellation mechanism and descriptor-number reuse can create races.

The current child setup also exits with status 126/127 on setup or `execve()` failure without reporting the failing stage and errno to the parent.

## Required design

### 1. Session-owned descriptors

Replace the packed `pid + masterFd` handle with an opaque native session identifier. A native session owns:

- PTY master descriptor;
- cancellation descriptor (prefer `eventfd(EFD_CLOEXEC | EFD_NONBLOCK)`, with a pipe fallback only if required by supported Android API levels);
- child PID and process-group/session identity;
- lifecycle state: STARTING, RUNNING, EXITED, CLOSING, CLOSED;
- synchronization protecting state and active operations.

No Kotlin caller should close a raw descriptor.

### 2. Interruptible reads

Use `poll()` on both the PTY master and cancellation descriptor. Do not hold the session mutex while waiting in `poll()`.

A read operation must:
1. acquire the session and register itself as active unless closing has begun;
2. poll the PTY and cancellation descriptor;
3. return a documented cancellation result when cancellation is signaled;
4. unregister itself and notify close waiters.

### 3. Close ordering

Close must be idempotent and follow this order:

1. mark CLOSING so no new operation can enter;
2. signal the cancellation descriptor;
3. wait for active operations to leave;
4. signal/terminate the child process group according to the RuntimeManager shutdown policy;
5. reap the direct child with a bounded wait and escalation policy;
6. close owned descriptors and mark CLOSED.

Do not use cross-thread `close(masterFd)` as the read-cancellation primitive.

### 4. Exec error reporting

Create an exec-error pipe before `fork()`; mark the child write end close-on-exec. On child setup or `execve()` failure, write a small fixed-size record containing stage and errno using only async-signal-safe operations, then `_exit()`. Successful `execve()` closes the pipe automatically. The parent reads the pipe and does not report STARTED until EOF indicates successful exec.

The child path must avoid JNI, allocation, logging, stdio, and non-async-signal-safe helpers after `fork()`. Review Android runtime/fork constraints separately; this pipe does not itself prove fork safety.

### 5. Descriptor inheritance

Use close-on-exec at creation for all parent-only descriptors. In the child, close known PTY/cancellation/pipe descriptors that must not survive exec. Audit any additional descriptors inherited from the multithreaded Android process; do not assume closing only the PTY master is sufficient.

## Required tests

Host/native tests where possible, followed by Android ARM64 device tests:

- blocked read is cancelled by close within a bounded interval;
- repeated close is harmless;
- concurrent read/write/resize/close does not use a recycled descriptor;
- no operation starts after CLOSING;
- exec success is distinguished from missing executable, invalid cwd, and setup failures;
- child exits are reaped;
- process-group shutdown handles a child that creates descendants;
- repeated start/stop does not leak descriptors or processes.

## Validation boundary

A successful compile is not proof of lifecycle correctness. Keep the PR draft until NDK warnings-as-errors build and physical-device tests pass. Do not merge this branch into the runtime branch until review and tests are complete.
