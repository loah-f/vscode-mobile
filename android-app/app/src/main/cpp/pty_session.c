#define _GNU_SOURCE
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <poll.h>
#include <pthread.h>
#include <sys/eventfd.h>
#include <sys/wait.h>
#include <termios.h>
#include <time.h>
#include <unistd.h>

typedef struct {
    int stage;
    int error_number;
} exec_error_record;

enum {
    CHILD_STAGE_SETSID = 1,
    CHILD_STAGE_OPEN_SLAVE = 2,
    CHILD_STAGE_CTTY = 3,
    CHILD_STAGE_DUP_STDIN = 4,
    CHILD_STAGE_DUP_STDOUT = 5,
    CHILD_STAGE_DUP_STDERR = 6,
    CHILD_STAGE_CHDIR = 7,
    CHILD_STAGE_EXECVE = 8
};

/* Called only in the post-fork child; write() is async-signal-safe. */
static void child_report_error(int fd, int stage, int error_number) {
    exec_error_record record = { .stage = stage, .error_number = error_number };
    const char *cursor = (const char *)&record;
    size_t remaining = sizeof(record);
    while (remaining > 0) {
        ssize_t count = write(fd, cursor, remaining);
        if (count > 0) {
            cursor += count;
            remaining -= (size_t)count;
        } else if (count < 0 && errno == EINTR) {
            continue;
        } else {
            break;
        }
    }
    _exit(126);
}


typedef struct PtySession {
    uint64_t id;
    int master_fd;
    int cancel_fd;
    pid_t child_pid;
    int closing;
    unsigned int active_operations;
    pthread_mutex_t mutex;
    pthread_mutex_t wait_mutex;
    pthread_cond_t idle;
    struct PtySession *next;
} PtySession;

static pthread_mutex_t registry_mutex = PTHREAD_MUTEX_INITIALIZER;
static PtySession *sessions = NULL;
static uint64_t next_session_id = 1;

static PtySession *session_acquire(uint64_t id) {
    pthread_mutex_lock(&registry_mutex);
    PtySession *session = sessions;
    while (session != NULL && session->id != id) session = session->next;
    if (session != NULL) {
        pthread_mutex_lock(&session->mutex);
        if (session->closing) {
            pthread_mutex_unlock(&session->mutex);
            session = NULL;
        } else {
            session->active_operations++;
            pthread_mutex_unlock(&session->mutex);
        }
    }
    pthread_mutex_unlock(&registry_mutex);
    return session;
}

static void session_release(PtySession *session) {
    pthread_mutex_lock(&session->mutex);
    if (session->active_operations > 0) session->active_operations--;
    if (session->active_operations == 0) pthread_cond_broadcast(&session->idle);
    pthread_mutex_unlock(&session->mutex);
}

static uint64_t session_register(int master_fd, pid_t child_pid) {
    PtySession *session = calloc(1, sizeof(*session));
    if (session == NULL) return 0;
    session->master_fd = master_fd;
    session->child_pid = child_pid;
    session->cancel_fd = eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK);
    if (session->cancel_fd < 0) { free(session); return 0; }
    if (pthread_mutex_init(&session->mutex, NULL) != 0) {
        close(session->cancel_fd); free(session); return 0;
    }
    if (pthread_mutex_init(&session->wait_mutex, NULL) != 0) {
        pthread_mutex_destroy(&session->mutex);
        close(session->cancel_fd); free(session); return 0;
    }
    if (pthread_cond_init(&session->idle, NULL) != 0) {
        pthread_mutex_destroy(&session->wait_mutex);
        pthread_mutex_destroy(&session->mutex);
        close(session->cancel_fd); free(session); return 0;
    }
    pthread_mutex_lock(&registry_mutex);
    session->id = next_session_id++;
    if (session->id == 0) session->id = next_session_id++;
    session->next = sessions;
    sessions = session;
    pthread_mutex_unlock(&registry_mutex);
    return session->id;
}

static int session_poll(PtySession *session, short events) {
    struct pollfd fds[2] = {
        { .fd = session->master_fd, .events = events },
        { .fd = session->cancel_fd, .events = POLLIN }
    };
    int result;
    do { result = poll(fds, 2, -1); } while (result < 0 && errno == EINTR);
    if (result < 0) return -errno;
    if (fds[1].revents & (POLLIN | POLLERR | POLLHUP)) return -ECANCELED;
    if (fds[0].revents & (POLLERR | POLLNVAL)) return -EIO;
    if (fds[0].revents & (events | POLLHUP)) return 1;
    return -EIO;
}

static void throw_state(JNIEnv *env, const char *message) {
    jclass cls = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (cls != NULL) (*env)->ThrowNew(env, cls, message);
}

static char **copy_string_array(JNIEnv *env, jobjectArray input) {
    if (input == NULL) return NULL;
    jsize count = (*env)->GetArrayLength(env, input);
    char **values = calloc((size_t)count + 1, sizeof(char *));
    if (values == NULL) return NULL;
    for (jsize i = 0; i < count; i++) {
        jstring item = (jstring)(*env)->GetObjectArrayElement(env, input, i);
        if (item == NULL) goto fail;
        const char *utf = (*env)->GetStringUTFChars(env, item, NULL);
        if (utf == NULL) {
            (*env)->DeleteLocalRef(env, item);
            goto fail;
        }
        values[i] = strdup(utf);
        (*env)->ReleaseStringUTFChars(env, item, utf);
        (*env)->DeleteLocalRef(env, item);
        if (values[i] == NULL) goto fail;
    }
    return values;
fail:
    for (jsize i = 0; i < count; i++) free(values[i]);
    free(values);
    return NULL;
}

static void free_string_array(char **values) {
    if (values == NULL) return;
    for (size_t i = 0; values[i] != NULL; i++) free(values[i]);
    free(values);
}

/*
 * Starts argv[0] in a new session with a controlling PTY. All JNI/string work
 * and allocations happen before fork. The child performs only process setup
 * and execve; it never calls back into the JVM.
 *
 * Returns an opaque positive session ID. Zero is reserved for failure
 * (an exception is also raised).
 */
JNIEXPORT jlong JNICALL
Java_com_vscodemobile_runtime_PtyNative_startNative(
        JNIEnv *env, jobject thiz, jobjectArray argv_array, jobjectArray env_array,
        jstring working_directory, jint columns, jint rows) {
    (void) thiz;
    if (argv_array == NULL || env_array == NULL ||
        (*env)->GetArrayLength(env, argv_array) == 0 ||
        working_directory == NULL || columns < 1 || rows < 1) {
        throw_state(env, "Invalid PTY process arguments");
        return 0;
    }

    char **argv = copy_string_array(env, argv_array);
    char **envp = copy_string_array(env, env_array);
    if (argv == NULL || envp == NULL || argv[0] == NULL) {
        free_string_array(argv);
        free_string_array(envp);
        throw_state(env, "Unable to copy PTY process arguments");
        return 0;
    }

    const char *cwd_utf = (*env)->GetStringUTFChars(env, working_directory, NULL);
    if (cwd_utf == NULL) {
        free_string_array(argv);
        free_string_array(envp);
        return 0;
    }
    char *cwd = strdup(cwd_utf);
    (*env)->ReleaseStringUTFChars(env, working_directory, cwd_utf);
    if (cwd == NULL) {
        free_string_array(argv);
        free_string_array(envp);
        throw_state(env, "Unable to copy PTY working directory");
        return 0;
    }

    int master = posix_openpt(O_RDWR | O_NOCTTY | O_CLOEXEC);
    if (master < 0 || grantpt(master) != 0 || unlockpt(master) != 0) {
        int saved = errno;
        if (master >= 0) close(master);
        free(cwd); free_string_array(argv); free_string_array(envp);
        char message[160];
        snprintf(message, sizeof(message), "PTY allocation failed: errno=%d (%s)", saved, strerror(saved));
        throw_state(env, message);
        return 0;
    }

    char slave_name[128];
    int name_result = ptsname_r(master, slave_name, sizeof(slave_name));
    if (name_result != 0) {
        close(master); free(cwd); free_string_array(argv); free_string_array(envp);
        char message[160];
        snprintf(message, sizeof(message), "PTY slave lookup failed: errno=%d (%s)", name_result, strerror(name_result));
        throw_state(env, message);
        return 0;
    }

    struct winsize size = { .ws_row = (unsigned short)rows, .ws_col = (unsigned short)columns };
    if (ioctl(master, TIOCSWINSZ, &size) != 0) {
        int saved = errno;
        close(master); free(cwd); free_string_array(argv); free_string_array(envp);
        char message[160];
        snprintf(message, sizeof(message), "PTY resize failed: errno=%d (%s)", saved, strerror(saved));
        throw_state(env, message);
        return 0;
    }

    int exec_pipe[2];
    if (pipe2(exec_pipe, O_CLOEXEC) != 0) {
        int saved = errno;
        close(master); free(cwd); free_string_array(argv); free_string_array(envp);
        char message[160];
        snprintf(message, sizeof(message), "exec status pipe failed: errno=%d (%s)", saved, strerror(saved));
        throw_state(env, message);
        return 0;
    }

    pid_t child = fork();
    if (child < 0) {
        int saved = errno;
        close(exec_pipe[0]); close(exec_pipe[1]); close(master);
        free(cwd); free_string_array(argv); free_string_array(envp);
        char message[160];
        snprintf(message, sizeof(message), "fork failed: errno=%d (%s)", saved, strerror(saved));
        throw_state(env, message);
        return 0;
    }

    if (child == 0) {
        close(exec_pipe[0]);
        close(master);
        if (setsid() < 0) child_report_error(exec_pipe[1], CHILD_STAGE_SETSID, errno);
        int slave = open(slave_name, O_RDWR);
        if (slave < 0) child_report_error(exec_pipe[1], CHILD_STAGE_OPEN_SLAVE, errno);
        if (ioctl(slave, TIOCSCTTY, 0) != 0)
            child_report_error(exec_pipe[1], CHILD_STAGE_CTTY, errno);
        if (dup2(slave, STDIN_FILENO) < 0)
            child_report_error(exec_pipe[1], CHILD_STAGE_DUP_STDIN, errno);
        if (dup2(slave, STDOUT_FILENO) < 0)
            child_report_error(exec_pipe[1], CHILD_STAGE_DUP_STDOUT, errno);
        if (dup2(slave, STDERR_FILENO) < 0)
            child_report_error(exec_pipe[1], CHILD_STAGE_DUP_STDERR, errno);
        if (slave > STDERR_FILENO) close(slave);
        if (chdir(cwd) != 0) child_report_error(exec_pipe[1], CHILD_STAGE_CHDIR, errno);
        execve(argv[0], argv, envp);
        child_report_error(exec_pipe[1], CHILD_STAGE_EXECVE, errno);
    }

    close(exec_pipe[1]);
    exec_error_record child_error;
    char *error_cursor = (char *)&child_error;
    size_t error_remaining = sizeof(child_error);
    int pipe_failed = 0;
    while (error_remaining > 0) {
        ssize_t count = read(exec_pipe[0], error_cursor, error_remaining);
        if (count > 0) {
            error_cursor += count;
            error_remaining -= (size_t)count;
        } else if (count == 0) {
            break; /* CLOEXEC closed the pipe: execve succeeded. */
        } else if (errno == EINTR) {
            continue;
        } else {
            pipe_failed = errno;
            break;
        }
    }
    close(exec_pipe[0]);
    free(cwd);
    free_string_array(argv);
    free_string_array(envp);

    if (pipe_failed != 0) {
        int status;
        (void)waitpid(child, &status, 0);
        close(master);
        char message[192];
        snprintf(message, sizeof(message), "Unable to confirm child exec: errno=%d", pipe_failed);
        throw_state(env, message);
        return 0;
    }
    if (error_remaining != 0) {
        int status;
        (void)waitpid(child, &status, 0);
        close(master);
        throw_state(env, "Child returned an incomplete exec error record");
        return 0;
    }
    if (child_error.stage != 0) {
        int status;
        (void)waitpid(child, &status, 0);
        close(master);
        char message[192];
        snprintf(message, sizeof(message),
                 "PTY child setup failed: stage=%d errno=%d",
                 child_error.stage, child_error.error_number);
        throw_state(env, message);
        return 0;
    }

    uint64_t session_id = session_register(master, child);
    if (session_id == 0) {
        (void)kill(-child, SIGTERM);
        int status;
        (void)waitpid(child, &status, 0);
        close(master);
        throw_state(env, "Unable to register native PTY session");
        return 0;
    }
    return (jlong)session_id;
}


JNIEXPORT jint JNICALL
Java_com_vscodemobile_runtime_PtyNative_readNative(JNIEnv *env, jobject thiz, jlong id, jbyteArray target) {
    (void)thiz;
    if (target == NULL || id <= 0) return -EINVAL;
    PtySession *session = session_acquire((uint64_t)id);
    if (session == NULL) return -EBADF;
    jsize length = (*env)->GetArrayLength(env, target);
    if (length == 0) { session_release(session); return 0; }
    jbyte *bytes = (*env)->GetByteArrayElements(env, target, NULL);
    if (bytes == NULL) { session_release(session); return -ENOMEM; }
    int ready = session_poll(session, POLLIN);
    ssize_t count = -1;
    if (ready > 0) {
        do { count = read(session->master_fd, bytes, (size_t)length); }
        while (count < 0 && errno == EINTR);
    }
    int saved = ready < 0 ? -ready : (count < 0 ? errno : 0);
    (*env)->ReleaseByteArrayElements(env, target, bytes, count > 0 ? 0 : JNI_ABORT);
    session_release(session);
    if (ready < 0) return ready;
    if (count < 0 && saved == EIO) return 0;
    return count < 0 ? -saved : (jint)count;
}

JNIEXPORT jint JNICALL
Java_com_vscodemobile_runtime_PtyNative_writeNative(JNIEnv *env, jobject thiz, jlong id, jbyteArray source) {
    (void)thiz;
    if (source == NULL || id <= 0) return -EINVAL;
    PtySession *session = session_acquire((uint64_t)id);
    if (session == NULL) return -EBADF;
    jsize length = (*env)->GetArrayLength(env, source);
    if (length == 0) { session_release(session); return 0; }
    jbyte *bytes = (*env)->GetByteArrayElements(env, source, NULL);
    if (bytes == NULL) { session_release(session); return -ENOMEM; }
    int ready = session_poll(session, POLLOUT);
    ssize_t count = -1;
    if (ready > 0) {
        do { count = write(session->master_fd, bytes, (size_t)length); }
        while (count < 0 && errno == EINTR);
    }
    int saved = ready < 0 ? -ready : (count < 0 ? errno : 0);
    (*env)->ReleaseByteArrayElements(env, source, bytes, JNI_ABORT);
    session_release(session);
    return ready < 0 ? ready : (count < 0 ? -saved : (jint)count);
}

JNIEXPORT jboolean JNICALL
Java_com_vscodemobile_runtime_PtyNative_resizeNative(JNIEnv *env, jobject thiz, jlong id, jint columns, jint rows) {
    (void)env; (void)thiz;
    if (id <= 0 || columns < 1 || columns > 500 || rows < 1 || rows > 300) return JNI_FALSE;
    PtySession *session = session_acquire((uint64_t)id);
    if (session == NULL) return JNI_FALSE;
    struct winsize size = { .ws_row = (unsigned short)rows, .ws_col = (unsigned short)columns };
    int result = ioctl(session->master_fd, TIOCSWINSZ, &size);
    session_release(session);
    return result == 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_vscodemobile_runtime_PtyNative_signalNative(JNIEnv *env, jobject thiz, jlong id, jint signal_number) {
    (void)env; (void)thiz;
    if (id <= 0 || signal_number <= 0) return JNI_FALSE;
    PtySession *session = session_acquire((uint64_t)id);
    if (session == NULL) return JNI_FALSE;
    int result = kill(-session->child_pid, signal_number);
    session_release(session);
    return result == 0 ? JNI_TRUE : JNI_FALSE;
}

/* Returns exit code, -1 timeout, -2 wait failure, -3 invalid args. */
JNIEXPORT jint JNICALL
Java_com_vscodemobile_runtime_PtyNative_waitNative(JNIEnv *env, jobject thiz, jlong id, jlong timeout_ms) {
    (void)env; (void)thiz;
    if (id <= 0 || timeout_ms < 0) return -3;
    PtySession *session = session_acquire((uint64_t)id);
    if (session == NULL) return -2;

    /* Only one waiter may call waitpid() for this child at a time. */
    pthread_mutex_lock(&session->wait_mutex);
    struct timespec started, now, pause = { .tv_sec = 0, .tv_nsec = 10 * 1000 * 1000 };
    if (clock_gettime(CLOCK_MONOTONIC, &started) != 0) {
        pthread_mutex_unlock(&session->wait_mutex);
        session_release(session);
        return -2;
    }
    for (;;) {
        int status = 0;
        pid_t result = waitpid(session->child_pid, &status, WNOHANG);
        if (result == session->child_pid) {
            int exit_code = WIFEXITED(status) ? WEXITSTATUS(status) :
                            (WIFSIGNALED(status) ? 128 + WTERMSIG(status) : 255);
            pthread_mutex_unlock(&session->wait_mutex);
            session_release(session);
            return exit_code;
        }
        if (result < 0 && errno != EINTR) {
            pthread_mutex_unlock(&session->wait_mutex);
            session_release(session);
            return -2;
        }
        if (clock_gettime(CLOCK_MONOTONIC, &now) != 0) {
            pthread_mutex_unlock(&session->wait_mutex);
            session_release(session);
            return -2;
        }
        jlong elapsed = (jlong)(now.tv_sec - started.tv_sec) * 1000 +
                        (jlong)(now.tv_nsec - started.tv_nsec) / 1000000;
        if (elapsed >= timeout_ms) {
            pthread_mutex_unlock(&session->wait_mutex);
            session_release(session);
            return -1;
        }
        while (nanosleep(&pause, &pause) != 0 && errno == EINTR) {}
        pause.tv_sec = 0;
        pause.tv_nsec = 10 * 1000 * 1000;
    }
}

JNIEXPORT void JNICALL
Java_com_vscodemobile_runtime_PtyNative_closeNative(JNIEnv *env, jobject thiz, jlong id) {
    (void)env; (void)thiz;
    if (id <= 0) return;
    pthread_mutex_lock(&registry_mutex);
    PtySession **cursor = &sessions;
    while (*cursor != NULL && (*cursor)->id != (uint64_t)id) cursor = &(*cursor)->next;
    PtySession *session = *cursor;
    if (session == NULL) { pthread_mutex_unlock(&registry_mutex); return; }
    pthread_mutex_lock(&session->mutex);
    session->closing = 1;
    *cursor = session->next;
    uint64_t wake = 1;
    (void)write(session->cancel_fd, &wake, sizeof(wake));
    pthread_mutex_unlock(&registry_mutex);
    while (session->active_operations != 0)
        pthread_cond_wait(&session->idle, &session->mutex);
    pthread_mutex_unlock(&session->mutex);

    /*
     * Reap the direct child and terminate the process group independently.
     * waitNative() may already have reaped the leader while descendants remain.
     */
    (void)kill(-session->child_pid, SIGTERM);
    struct timespec pause = { .tv_sec = 0, .tv_nsec = 10 * 1000 * 1000 };
    int status = 0;
    int child_reaped = 0;
    int group_gone = 0;
    for (int attempt = 0; attempt < 50; attempt++) {
        if (!child_reaped) {
            pid_t result = waitpid(session->child_pid, &status, WNOHANG);
            if (result == session->child_pid || (result < 0 && errno == ECHILD)) {
                child_reaped = 1;
            } else if (result < 0 && errno != EINTR) {
                child_reaped = 1;
            }
        }

        if (kill(-session->child_pid, 0) != 0 && errno == ESRCH) {
            group_gone = 1;
        } else {
            group_gone = 0;
        }
        if (child_reaped && group_gone) break;

        while (nanosleep(&pause, &pause) != 0 && errno == EINTR) {}
        pause.tv_sec = 0;
        pause.tv_nsec = 10 * 1000 * 1000;
    }

    if (!group_gone) (void)kill(-session->child_pid, SIGKILL);
    if (!child_reaped) {
        while (waitpid(session->child_pid, &status, 0) < 0 && errno == EINTR) {}
    }

    close(session->master_fd);
    close(session->cancel_fd);
    pthread_cond_destroy(&session->idle);
    pthread_mutex_destroy(&session->wait_mutex);
    pthread_mutex_destroy(&session->mutex);
    free(session);
}

