/*
 * VSCode Mobile: Android ptrace clone/thread probe (stage 3).
 *
 * A TRACEME tracee creates one CLONE_THREAD task. The tracer must observe
 * PTRACE_EVENT_CLONE, resume the new TID, and reap both task lifecycles.
 * This is a focused capability diagnostic, not a PRoot conformance test.
 */

#define _GNU_SOURCE
#include <errno.h>
#include <sched.h>
#include <signal.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/mman.h>
#include <sys/ptrace.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#ifndef __WALL
#define __WALL 0x40000000
#endif

#define TIMEOUT_MS 7000
#define MAX_TASKS 8
#define STACK_SIZE (1024U * 1024U)

static pid_t tasks[MAX_TASKS];
static size_t task_count;
static _Atomic int thread_ran = 0;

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

static int add_task(pid_t tid) {
    for (size_t i = 0; i < task_count; ++i)
        if (tasks[i] == tid) return 1;
    if (task_count == MAX_TASKS) return 0;
    tasks[task_count++] = tid;
    return 1;
}

static void remove_task(pid_t tid) {
    for (size_t i = 0; i < task_count; ++i) {
        if (tasks[i] == tid) {
            tasks[i] = tasks[task_count - 1];
            --task_count;
            return;
        }
    }
}

static void kill_reap_all(void) {
    for (size_t i = 0; i < task_count; ++i) {
        (void)ptrace(PTRACE_KILL, tasks[i], NULL, NULL);
        (void)kill(tasks[i], SIGKILL);
    }
    while (task_count) {
        int status;
        pid_t tracked = tasks[task_count - 1];
        pid_t got = waitpid(tracked, &status, __WALL);
        if (got == tracked || (got < 0 && errno == ECHILD))
            remove_task(tracked);
        else if (got < 0 && errno == EINTR) continue;
        else break;
    }
}

static int thread_entry(void *unused) {
    (void)unused;
    atomic_store_explicit(&thread_ran, 1, memory_order_release);
    return 0;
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

        void *stack = mmap(NULL, STACK_SIZE, PROT_READ | PROT_WRITE,
                           MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
        if (stack == MAP_FAILED) _exit(102);
        void *stack_top = (char *)stack + STACK_SIZE;
        int flags = CLONE_VM | CLONE_FS | CLONE_FILES |
                    CLONE_SIGHAND | CLONE_THREAD;
        int tid = clone(thread_entry, stack_top, flags, NULL);
        if (tid < 0) _exit(103);

        long long deadline = now_ms() + 3000;
        while (!atomic_load_explicit(&thread_ran, memory_order_acquire)) {
            if (now_ms() >= deadline) _exit(104);
            sched_yield();
        }
        /* Keep the stack mapped until process exit; the child thread may
         * still be completing its clone wrapper return path. */
        _exit(0);
    }

    if (!add_task(root)) {
        report("track_root", "fail", ENOSPC, root);
        (void)kill(root, SIGKILL);
        (void)waitpid(root, NULL, 0);
        return 3;
    }

    long long start = now_ms();
    if (start < 0) {
        report("clock", "fail", errno, -1);
        kill_reap_all();
        return 4;
    }
    long long deadline = start + TIMEOUT_MS;
    int status = 0, initial_seen = 0, clone_events = 0, exits = 0;

    while (task_count) {
        pid_t tid = 0;
        int wait_error = 0;
        for (size_t i = 0; i < task_count; ++i) {
            pid_t candidate = waitpid(tasks[i], &status, __WALL | WNOHANG);
            if (candidate > 0) { tid = candidate; break; }
            if (candidate < 0 && errno != EINTR && errno != ECHILD) {
                wait_error = errno;
                break;
            }
        }
        if (wait_error != 0) {
            report("wait_tracked_task", "fail", wait_error, (long)task_count);
            kill_reap_all();
            return 6;
        }
        if (tid == 0) {
            if (now_ms() >= deadline) {
                report("clone_thread_timeout", "fail", ETIMEDOUT,
                       (long)task_count);
                kill_reap_all();
                return 5;
            }
            struct timespec pause = {.tv_sec = 0, .tv_nsec = 10000000};
            nanosleep(&pause, NULL);
            continue;
        }
        if (WIFEXITED(status) || WIFSIGNALED(status)) {
            exits++;
            remove_task(tid);
            continue;
        }
        if (!WIFSTOPPED(status)) continue;

        int sig = WSTOPSIG(status);
        unsigned event = (unsigned)status >> 16;
        int deliver = sig;

        if (tid == root && !initial_seen && sig == SIGSTOP) {
            initial_seen = 1;
            unsigned long options = PTRACE_O_TRACECLONE | PTRACE_O_TRACEEXIT;
            if (ptrace(PTRACE_SETOPTIONS, root, NULL,
                       (void *)(uintptr_t)options) != 0) {
                int err = errno;
                report("set_clone_options", "fail", err, 0);
                kill_reap_all();
                return 7;
            }
            report("initial_traceme_stop", "pass", 0, SIGSTOP);
            deliver = 0;
        } else if (sig == SIGTRAP && event == PTRACE_EVENT_CLONE) {
            unsigned long new_tid = 0;
            if (ptrace(PTRACE_GETEVENTMSG, tid, NULL, &new_tid) != 0 ||
                new_tid == 0 || !add_task((pid_t)new_tid)) {
                int err = errno ? errno : ENOSPC;
                report("clone_event", "fail", err, (long)new_tid);
                kill_reap_all();
                return 8;
            }
            clone_events++;
            report("clone_event", "pass", 0, (long)new_tid);
            deliver = 0;
        } else if (sig == SIGTRAP && event == PTRACE_EVENT_EXIT) {
            deliver = 0;
        } else if (sig == SIGSTOP) {
            /* Initial stop of the newly attached thread. */
            deliver = 0;
        }

        if (ptrace(PTRACE_CONT, tid, NULL,
                   (void *)(intptr_t)deliver) != 0) {
            int err = errno;
            report("resume_task", "fail", err, tid);
            kill_reap_all();
            return 9;
        }
    }

    if (!initial_seen || clone_events < 1 || exits < 2) {
        report("clone_thread", "fail", EPROTO,
               (long)(clone_events * 100 + exits));
        return 10;
    }
    report("clone_thread", "pass", 0, exits);
    return 0;
}
