/*
 * VSCode Mobile: optional seccomp/ptrace event probe (stage 4).
 *
 * Installs a tiny SECCOMP_RET_TRACE filter for getpid in a TRACEME tracee.
 * The parent must receive PTRACE_EVENT_SECCOMP. Failure to install or
 * observe the event is reported as unsupported/failed acceleration; it
 * must not be interpreted as failure of ordinary ptrace tracing.
 */

#define _GNU_SOURCE
#include <errno.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <stddef.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <sys/prctl.h>
#include <sys/ptrace.h>
#include <sys/syscall.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#ifndef __WALL
#define __WALL 0x40000000
#endif

#define TIMEOUT_MS 5000
#define CHILD_FILTER_FAILED 111
#define CHILD_SYSCALL_FAILED 112

static long long now_ms(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return -1;
    return (long long)ts.tv_sec * 1000LL + ts.tv_nsec / 1000000LL;
}

static void report(const char *step, const char *status, int err, long value) {
    printf("{\"step\":\"%s\",\"status\":\"%s\","
           "\"errno\":%d,\"value\":%ld}\n", step, status, err, value);
    fflush(stdout);
}

static void kill_reap(pid_t child) {
    if (child <= 0) return;
    (void)ptrace(PTRACE_KILL, child, NULL, NULL);
    (void)kill(child, SIGKILL);
    while (waitpid(child, NULL, __WALL) < 0 && errno == EINTR) {}
}

static int wait_child(pid_t child, int *status, long long deadline) {
    for (;;) {
        pid_t got = waitpid(child, status, __WALL | WNOHANG);
        if (got == child) return 1;
        if (got < 0 && errno != EINTR) return -1;
        if (now_ms() >= deadline) {
            errno = ETIMEDOUT;
            return 0;
        }
        struct timespec pause = {.tv_sec = 0, .tv_nsec = 10000000};
        nanosleep(&pause, NULL);
    }
}

int main(void) {
    pid_t child = fork();
    if (child < 0) {
        report("probe_fork", "fail", errno, -1);
        return 2;
    }

    if (child == 0) {
        if (ptrace(PTRACE_TRACEME, 0, NULL, NULL) != 0) _exit(101);
        raise(SIGSTOP);

        struct sock_filter instructions[] = {
            BPF_STMT(BPF_LD | BPF_W | BPF_ABS,
                     (unsigned int)offsetof(struct seccomp_data, nr)),
            BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, (unsigned int)SYS_getpid, 0, 1),
            BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_TRACE),
            BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW)
        };
        struct sock_fprog program = {
            .len = (unsigned short)(sizeof(instructions) / sizeof(instructions[0])),
            .filter = instructions
        };

        if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) != 0) _exit(CHILD_FILTER_FAILED);
        if (prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &program) != 0)
            _exit(CHILD_FILTER_FAILED);
        if (syscall(SYS_getpid) < 0) _exit(CHILD_SYSCALL_FAILED);
        _exit(0);
    }

    long long start = now_ms();
    if (start < 0) {
        report("clock", "fail", errno, -1);
        kill_reap(child);
        return 3;
    }
    long long deadline = start + TIMEOUT_MS;
    int status = 0;
    int waited = wait_child(child, &status, deadline);
    if (waited != 1 || !WIFSTOPPED(status) || WSTOPSIG(status) != SIGSTOP) {
        int err = waited == 0 ? ETIMEDOUT : (waited < 0 ? errno : EPROTO);
        report("initial_traceme_stop", "fail", err, status);
        kill_reap(child);
        return 4;
    }

    if (ptrace(PTRACE_SETOPTIONS, child, NULL,
               (void *)(uintptr_t)PTRACE_O_TRACESECCOMP) != 0) {
        int err = errno;
        report("seccomp_ptrace_option", "unsupported", err, 0);
        kill_reap(child);
        return 10;
    }
    report("seccomp_ptrace_option", "pass", 0, PTRACE_O_TRACESECCOMP);

    if (ptrace(PTRACE_CONT, child, NULL, NULL) != 0) {
        int err = errno;
        report("resume_tracee", "fail", err, 0);
        kill_reap(child);
        return 5;
    }

    int seccomp_event_seen = 0;
    for (;;) {
        waited = wait_child(child, &status, deadline);
        if (waited != 1) {
            int err = waited == 0 ? ETIMEDOUT : errno;
            report("seccomp_event", "unsupported", err, seccomp_event_seen);
            kill_reap(child);
            return 11;
        }
        if (WIFEXITED(status)) {
            int code = WEXITSTATUS(status);
            if (code == CHILD_FILTER_FAILED) {
                report("seccomp_filter_install", "unsupported", 0, code);
                return 12;
            }
            if (code != 0 || !seccomp_event_seen) {
                report("seccomp_probe", "fail",
                       code == CHILD_SYSCALL_FAILED ? EIO : EPROTO,
                       seccomp_event_seen);
                return 6;
            }
            report("seccomp_filter_install", "pass", 0, 1);
            report("seccomp_event", "pass", 0, 1);
            report("probe", "pass", 0, 1);
            return 0;
        }
        if (WIFSIGNALED(status)) {
            report("tracee_signal_exit", "fail", 0, WTERMSIG(status));
            return 7;
        }
        if (!WIFSTOPPED(status)) continue;

        unsigned event = (unsigned)status >> 16;
        if (WSTOPSIG(status) == SIGTRAP && event == PTRACE_EVENT_SECCOMP) {
            seccomp_event_seen = 1;
            report("seccomp_event", "pass", 0, child);
        }

        if (ptrace(PTRACE_CONT, child, NULL, NULL) != 0) {
            int err = errno;
            report("resume_tracee", "fail", err, 0);
            kill_reap(child);
            return 8;
        }
    }
}
