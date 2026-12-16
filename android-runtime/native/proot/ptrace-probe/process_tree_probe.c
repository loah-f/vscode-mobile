/*
 * VSCode Mobile: Android ptrace process-tree/exec probe (stage 2).
 *
 * The tracee creates one child. That child execs the Android system shell
 * with a fixed, harmless command. The tracer must observe FORK and EXEC
 * events and reap both tracees. This is a diagnostic, not a PRoot test.
 */

#define _GNU_SOURCE
#include <errno.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/ptrace.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#ifndef __WALL
#define __WALL 0x40000000
#endif

#define TIMEOUT_MS 7000
#define MAX_TRACEES 8

static pid_t tracees[MAX_TRACEES];
static size_t tracee_count;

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

static int add_tracee(pid_t pid) {
    for (size_t i = 0; i < tracee_count; ++i)
        if (tracees[i] == pid) return 1;
    if (tracee_count == MAX_TRACEES) return 0;
    tracees[tracee_count++] = pid;
    return 1;
}

static void remove_tracee(pid_t pid) {
    for (size_t i = 0; i < tracee_count; ++i) {
        if (tracees[i] == pid) {
            tracees[i] = tracees[tracee_count - 1];
            --tracee_count;
            return;
        }
    }
}

static void kill_and_reap_all(void) {
    for (size_t i = 0; i < tracee_count; ++i) {
        (void)ptrace(PTRACE_KILL, tracees[i], NULL, NULL);
        (void)kill(tracees[i], SIGKILL);
    }
    while (tracee_count > 0) {
        int status;
        pid_t tracked = tracees[tracee_count - 1];
        pid_t got = waitpid(tracked, &status, __WALL);
        if (got == tracked || (got < 0 && errno == ECHILD))
            remove_tracee(tracked);
        else if (got < 0 && errno == EINTR) continue;
        else break;
    }
}

static int resume_tracee(pid_t pid, int signal_to_deliver) {
    return ptrace(PTRACE_CONT, pid, NULL,
                  (void *)(intptr_t)signal_to_deliver) == 0;
}

int main(void) {
    pid_t root = fork();
    if (root < 0) {
        report("probe_fork", "fail", errno, -1);
        return 2;
    }

    if (root == 0) {
        if (ptrace(PTRACE_TRACEME, 0, NULL, NULL) != 0) _exit(101);
        raise(SIGSTOP);
        pid_t child = fork();
        if (child < 0) _exit(102);
        if (child == 0) {
            char *const argv[] = {(char *)"sh", (char *)"-c",
                                  (char *)"exit 0", NULL};
            char *const envp[] = {(char *)"PATH=/system/bin", NULL};
            execve("/system/bin/sh", argv, envp);
            _exit(103);
        }
        int status = 0;
        while (waitpid(child, &status, 0) < 0) {
            if (errno == EINTR) continue;
            _exit(104);
        }
        _exit(WIFEXITED(status) && WEXITSTATUS(status) == 0 ? 0 : 105);
    }

    if (!add_tracee(root)) {
        report("track_root", "fail", ENOSPC, root);
        (void)kill(root, SIGKILL);
        (void)waitpid(root, NULL, 0);
        return 3;
    }

    long long start = now_ms();
    if (start < 0) {
        report("clock", "fail", errno, -1);
        kill_and_reap_all();
        return 4;
    }
    const long long deadline = start + TIMEOUT_MS;
    int status = 0;
    int fork_events = 0, exec_events = 0, exits = 0;
    int initial_seen = 0;

    for (;;) {
        if (tracee_count == 0) break;
        pid_t pid = 0;
        int wait_error = 0;
        for (size_t i = 0; i < tracee_count; ++i) {
            pid_t candidate = waitpid(tracees[i], &status, __WALL | WNOHANG);
            if (candidate > 0) { pid = candidate; break; }
            if (candidate < 0 && errno != EINTR && errno != ECHILD) {
                wait_error = errno;
                break;
            }
        }
        if (wait_error != 0) {
            report("wait_tracked_tracee", "fail", wait_error,
                   (long)tracee_count);
            kill_and_reap_all();
            return 6;
        }
        if (pid == 0) {
            if (now_ms() >= deadline) {
                report("process_tree_timeout", "fail", ETIMEDOUT,
                       (long)tracee_count);
                kill_and_reap_all();
                return 5;
            }
            struct timespec pause = {.tv_sec = 0, .tv_nsec = 10000000};
            nanosleep(&pause, NULL);
            continue;
        }
        if (WIFEXITED(status) || WIFSIGNALED(status)) {
            exits++;
            remove_tracee(pid);
            continue;
        }
        if (!WIFSTOPPED(status)) continue;

        int sig = WSTOPSIG(status);
        unsigned event = (unsigned)status >> 16;
        int deliver = sig;

        if (pid == root && !initial_seen && sig == SIGSTOP) {
            initial_seen = 1;
            unsigned long options = PTRACE_O_TRACEFORK | PTRACE_O_TRACEEXEC |
                                    PTRACE_O_TRACEEXIT;
            if (ptrace(PTRACE_SETOPTIONS, root, NULL,
                       (void *)(uintptr_t)options) != 0) {
                int err = errno;
                report("set_process_event_options", "fail", err, 0);
                kill_and_reap_all();
                return 7;
            }
            report("initial_traceme_stop", "pass", 0, SIGSTOP);
            deliver = 0;
        } else if (sig == SIGTRAP && event == PTRACE_EVENT_FORK) {
            unsigned long new_pid = 0;
            if (ptrace(PTRACE_GETEVENTMSG, pid, NULL, &new_pid) != 0 ||
                new_pid == 0 || !add_tracee((pid_t)new_pid)) {
                int err = errno ? errno : ENOSPC;
                report("fork_event", "fail", err, (long)new_pid);
                kill_and_reap_all();
                return 8;
            }
            fork_events++;
            report("fork_event", "pass", 0, (long)new_pid);
            deliver = 0;
        } else if (sig == SIGTRAP && event == PTRACE_EVENT_EXEC) {
            exec_events++;
            report("exec_event", "pass", 0, pid);
            deliver = 0;
        } else if (sig == SIGTRAP && event == PTRACE_EVENT_EXIT) {
            deliver = 0;
        } else if (sig == SIGSTOP) {
            /* Initial stop of an automatically attached fork child. */
            deliver = 0;
        }

        if (!resume_tracee(pid, deliver)) {
            int err = errno;
            report("resume_tracee", "fail", err, pid);
            kill_and_reap_all();
            return 9;
        }
    }

    if (!initial_seen || fork_events < 1 || exec_events < 1 || exits < 2) {
        report("process_tree_exec", "fail", EPROTO,
               (long)(fork_events * 100 + exec_events * 10 + exits));
        return 10;
    }
    report("process_tree_exec", "pass", 0, exits);
    return 0;
}
