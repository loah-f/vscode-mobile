#define _GNU_SOURCE
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>
#include <sys/ioctl.h>
#include <termios.h>
#include <unistd.h>

/*
 * Capability-only probe: allocate a PTY master/slave pair, set a terminal
 * size, and close both descriptors. It does not spawn a child process.
 */
JNIEXPORT jstring JNICALL
Java_com_vscodemobile_runtime_PtyCapabilityProbe_runNative(JNIEnv *env, jobject thiz) {
    (void) thiz;

    int master = posix_openpt(O_RDWR | O_NOCTTY | O_CLOEXEC);
    if (master < 0) {
        char message[256];
        snprintf(message, sizeof(message), "posix_openpt failed: errno=%d (%s)", errno, strerror(errno));
        return (*env)->NewStringUTF(env, message);
    }

    if (grantpt(master) != 0) {
        int saved = errno;
        close(master);
        char message[256];
        snprintf(message, sizeof(message), "grantpt failed: errno=%d (%s)", saved, strerror(saved));
        return (*env)->NewStringUTF(env, message);
    }

    if (unlockpt(master) != 0) {
        int saved = errno;
        close(master);
        char message[256];
        snprintf(message, sizeof(message), "unlockpt failed: errno=%d (%s)", saved, strerror(saved));
        return (*env)->NewStringUTF(env, message);
    }

    char slave_name[128];
    int name_result = ptsname_r(master, slave_name, sizeof(slave_name));
    if (name_result != 0) {
        close(master);
        char message[256];
        snprintf(message, sizeof(message), "ptsname_r failed: errno=%d (%s)", name_result, strerror(name_result));
        return (*env)->NewStringUTF(env, message);
    }

    int slave = open(slave_name, O_RDWR | O_NOCTTY | O_CLOEXEC);
    if (slave < 0) {
        int saved = errno;
        close(master);
        char message[256];
        snprintf(message, sizeof(message), "open(%s) failed: errno=%d (%s)", slave_name, saved, strerror(saved));
        return (*env)->NewStringUTF(env, message);
    }

    struct winsize size = { .ws_row = 24, .ws_col = 80, .ws_xpixel = 0, .ws_ypixel = 0 };
    if (ioctl(slave, TIOCSWINSZ, &size) != 0) {
        int saved = errno;
        close(slave);
        close(master);
        char message[256];
        snprintf(message, sizeof(message), "TIOCSWINSZ failed: errno=%d (%s)", saved, strerror(saved));
        return (*env)->NewStringUTF(env, message);
    }

    struct winsize observed = {0};
    if (ioctl(slave, TIOCGWINSZ, &observed) != 0) {
        int saved = errno;
        close(slave);
        close(master);
        char message[256];
        snprintf(message, sizeof(message), "TIOCGWINSZ failed: errno=%d (%s)", saved, strerror(saved));
        return (*env)->NewStringUTF(env, message);
    }

    close(slave);
    close(master);

    char message[256];
    snprintf(message, sizeof(message),
             "PTY allocation SUCCESS\nslave=%s\nsize=%ux%u\nmaster and slave descriptors closed",
             slave_name, observed.ws_col, observed.ws_row);
    return (*env)->NewStringUTF(env, message);
}
