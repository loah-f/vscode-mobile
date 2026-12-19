# Native PTY session adapter — implementation note

Status: experimental JNI foundation; not yet connected to RuntimeManager.

## What this change introduces

- A native launcher that allocates a PTY, creates a child session, attaches the slave side as stdin/stdout/stderr, and calls `execve` with caller-provided argv and environment arrays.
- Native operations for bounded-buffer reads/writes, terminal resize, process-group signals, timed child wait, and master descriptor close.
- A Kotlin wrapper that validates absolute executable and working-directory paths and serializes the environment as individual `KEY=value` entries.

## Important limitations

This is not yet a complete `PtySession` or a verified Debian launcher. The adapter is deliberately not wired into `RuntimeManager` until device tests pass.

- The caller must construct and validate the exact PRoot argv and minimal environment from the v0.1 contract.
- The caller must use a dedicated I/O reader thread; reads are blocking.
- `read` retries `EINTR`, returns `0` for EOF (including PTY-master `EIO` after slave closure), a positive byte count on success, or negative `errno` on failure.
- `write` retries `EINTR` and returns the number of bytes written; callers must handle partial writes. Negative values represent `-errno`.
- `waitFor` uses monotonic elapsed time; it returns `-1` for timeout, `-2` for wait/clock failure, and `-3` for invalid arguments. Otherwise it returns the exit code or `128 + signal`.
- Kotlin rejects NUL characters in argv and working-directory strings; JNI rejects a null environment array.
- The caller must coordinate close/wait/signal operations and prevent descriptor reuse races. This change does not solve concurrent close versus a blocked read.
- The child exits with 126 for PTY/session setup errors and 127 when `execve` fails. The current API reports the exit status but does not yet provide a dedicated exec-error pipe.
- Process-group signaling must be tested against PRoot's traced descendants on the physical device; killing the group is not yet proof of complete descendant cleanup.
- Forking from a multithreaded Android app is sensitive. The child path intentionally avoids JNI, allocation, logging, and nonessential library calls after `fork`, but this must be reviewed and tested on supported Android versions.
- The existing capability probe remains unchanged and independent.

## Required validation before integration

1. Build the Android ARM64 debug APK with NDK/CMake warnings treated as errors.
2. Start a harmless test executable through the adapter and verify a PTY reports itself as a TTY.
3. Verify bidirectional byte I/O, resize reporting, Ctrl-C behavior, EOF handling and repeated start/stop.
4. Verify timeout, exec failure, Activity recreation and process-group cleanup.
5. Only after these tests, add a concrete `PtySession` / `ProotLauncher` and connect it to `RuntimeManager`.
