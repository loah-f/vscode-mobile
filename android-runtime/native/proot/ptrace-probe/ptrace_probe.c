/*
 * VSCode Mobile: minimal Android ptrace capability probe.
 *
 * Stage 1 only: PTRACE_TRACEME, initial SIGSTOP, and PTRACE_SYSCALL
 * entry/exit stops. This deliberately does not test fork/clone, exec,
 * seccomp, PRoot, or Debian userspace.
 *
 * Build with an Android NDK clang targeting a supported Android API.
 */

#define _GNU_SOURCE
#include <errno.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ptrace.h>
#include <sys/syscall.h>
#include <sys/types.h>
#include <sys/utsname.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#ifndef __WALL
#define __WALL 0x40000000
#endif

#define PROBE_TIMEOUT_MS 5000

static long long monotonic_ms(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return -1;
    return (long long)ts.tv_sec * 1000LL + ts.tv_nsec / 1000000LL;
}

static void emit(const char *step, const char *status, int err,
                 long value) {
    printf("{\"step\":\"%s\",\"status\":\"%s\","
           "\"errno\":%d,\"value\":%ld}\n",
           step, status, err, value);
    fflush(stdout);
}

static int wait_until(pid_t pid, int *status, long long deadline) {
    for (;;) {
        pid_t got = waitpid(pid, status, __WALL | WNOHANG);
        if (got == pid) return 1;
        if (got < 0 && errno != EINTR) return -1;
        if (monotonic_ms() >= deadline) {
            errno = ETIMEDOUT;
            return 0;
        }
        struct timespec pause = {.tv_sec = 0, .tv_nsec = 10000000};
        nanosleep(&pause, NULL);
    }
}

static void stop_and_reap(pid_t pid) {
    if (pid <= 0) return;
    (void)ptrace(PTRACE_KILL, pid, NULL, NULL);
    (void)kill(pid, SIGKILL);
    while (waitpid(pid, NULL, __WALL) < 0 && errno == EINTR) {}
}

int main(void) {
    struct utsname uts;
    if (uname(&uts) == 0) {
        printf("{\"step\":\"kernel\",\"release\":\"%s\"}\n",
               uts.release);
    }

    pid_t child = fork();
    if (child < 0) {
        emit("fork_probe_process", "fail", errno, -1);
        return 2;
    }

    if (child == 0) {
        if (ptrace(PTRACE_TRACEME, 0, NULL, NULL) != 0) _exit(101);
        raise(SIGSTOP);
        (void)syscall(SYS_getpid);
        _exit(0);
    }

    long long start = monotonic_ms();
    if (start < 0) {
        emit("clock", "fail", errno, -1);
        stop_and_reap(child);
        return 2;
    }
    long long deadline = start + PROBE_TIMEOUT_MS;
    int status = 0;
    int waited = wait_until(child, &status, deadline);
    if (waited != 1 || !WIFSTOPPED(status) || WSTOPSIG(status) != SIGSTOP) {
        int err = waited == 0 ? ETIMEDOUT : (waited < 0 ? errno : EPROTO);
        emit("ptrace_traceme_initial_stop", "fail", err, status);
        stop_and_reap(child);
        return 3;
    }
    emit("ptrace_traceme_initial_stop", "pass", 0, WSTOPSIG(status));

    if (ptrace(PTRACE_SETOPTIONS, child, NULL,
               (void *)(uintptr_t)PTRACE_O_TRACESYSGOOD) != 0) {
        int err = errno;
        emit("ptrace_setoptions", "fail", err, 0);
        stop_and_reap(child);
        return 4;
    }
    emit("ptrace_setoptions", "pass", 0, PTRACE_O_TRACESYSGOOD);

    if (ptrace(PTRACE_SYSCALL, child, NULL, NULL) != 0) {
        int err = errno;
        emit("ptrace_syscall_resume", "fail", err, 0);
        stop_and_reap(child);
        return 5;
    }

    int syscall_stops = 0;
    for (;;) {
        waited = wait_until(child, &status, deadline);
        if (waited != 1) {
            int err = waited == 0 ? ETIMEDOUT : errno;
            emit("ptrace_syscall_stops", "fail", err, syscall_stops);
            stop_and_reap(child);
            return 6;
        }
        if (WIFEXITED(status)) {
            if (WEXITSTATUS(status) != 0 || syscall_stops < 2) {
                emit("ptrace_syscall_stops", "fail",
                     WEXITSTATUS(status) ? ECHILD : EPROTO, syscall_stops);
                return 7;
            }
            emit("ptrace_syscall_stops", "pass", 0, syscall_stops);
            emit("probe", "pass", 0, 1);
            return 0;
        }
        if (WIFSIGNALED(status)) {
            emit("tracee_exit", "fail", 0, WTERMSIG(status));
            return 8;
        }
        if (!WIFSTOPPED(status)) continue;

        if ((unsigned)WSTOPSIG(status) == ((unsigned)SIGTRAP | 0x80U)) {
            syscall_stops++;
        }

        if (ptrace(PTRACE_SYSCALL, child, NULL, NULL) != 0) {
            int err = errno;
            emit("ptrace_syscall_resume", "fail", err, syscall_stops);
            stop_and_reap(child);
            return 9;
        }
    }
}
