// Lancement d'un exécutable (FFmpeg) dans un processus enfant, avec transmission de
// descripteurs de fichiers. Java (ProcessBuilder) ferme tous les descripteurs > 2 dans
// l'enfant ; or on veut que FFmpeg lise directement la vidéo ouverte via ContentResolver
// (URI content://), sans copie, grâce au protocole « fd: » de FFmpeg.
//
// L'enfant reçoit :
//   0 : /dev/null
//   1 : tube vers le parent (stdout : progression « -progress pipe:1 »)
//   2 : tube vers le parent (stderr : journal FFmpeg)
//   3, 4, ... : les descripteurs passés dans inheritFds, dans l'ordre

#define _GNU_SOURCE  // pipe2
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <signal.h>
#include <spawn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>

extern char **environ;

#define FIRST_CHILD_FD 3
#define TEMP_FD_MIN 100

static void throw_io(JNIEnv *env, const char *what, int err) {
    char msg[256];
    snprintf(msg, sizeof msg, "%s: %s", what, strerror(err));
    jclass cls = (*env)->FindClass(env, "java/io/IOException");
    if (cls) (*env)->ThrowNew(env, cls, msg);
}

static void close_if_open(int *fd) {
    if (*fd >= 0) { close(*fd); *fd = -1; }
}

// int[] spawn(String exe, String[] args, int[] inheritFds) -> {pid, stdoutFd, stderrFd}
JNIEXPORT jintArray JNICALL
Java_fr_floriant4_compressit_engine_NativeProcess_spawn(JNIEnv *env, jclass clazz, jstring jexe,
                                                        jobjectArray jargs, jintArray jfds) {
    (void) clazz;
    jintArray result = NULL;
    int out_pipe[2] = {-1, -1}, err_pipe[2] = {-1, -1};
    jsize nargs = (*env)->GetArrayLength(env, jargs);
    jsize nfds = jfds ? (*env)->GetArrayLength(env, jfds) : 0;
    char **argv = calloc((size_t) nargs + 2, sizeof(char *));
    int *tmp_fds = calloc((size_t) nfds + 1, sizeof(int));
    const char *exe = (*env)->GetStringUTFChars(env, jexe, NULL);
    posix_spawn_file_actions_t actions;
    posix_spawnattr_t attr;
    int actions_ok = 0, attr_ok = 0;

    if (!argv || !tmp_fds || !exe) { throw_io(env, "allocation", ENOMEM); goto done; }
    for (jsize i = 0; i < nfds; i++) tmp_fds[i] = -1;

    argv[0] = strdup(exe);
    for (jsize i = 0; i < nargs; i++) {
        jstring s = (jstring) (*env)->GetObjectArrayElement(env, jargs, i);
        const char *c = (*env)->GetStringUTFChars(env, s, NULL);
        argv[i + 1] = strdup(c);
        (*env)->ReleaseStringUTFChars(env, s, c);
        (*env)->DeleteLocalRef(env, s);
    }

    if (pipe2(out_pipe, O_CLOEXEC) != 0 || pipe2(err_pipe, O_CLOEXEC) != 0) {
        throw_io(env, "pipe2", errno); goto done;
    }

    posix_spawn_file_actions_init(&actions); actions_ok = 1;
    posix_spawnattr_init(&attr); attr_ok = 1;

    posix_spawn_file_actions_addopen(&actions, 0, "/dev/null", O_RDONLY, 0);
    posix_spawn_file_actions_adddup2(&actions, out_pipe[1], 1);
    posix_spawn_file_actions_adddup2(&actions, err_pipe[1], 2);

    if (nfds > 0) {
        jint *fds = (*env)->GetIntArrayElements(env, jfds, NULL);
        for (jsize i = 0; i < nfds; i++) {
            // Copie temporaire à un numéro élevé : évite qu'une source soit déjà à son
            // numéro cible (dup2(n, n) ne retirerait pas FD_CLOEXEC).
            tmp_fds[i] = fcntl(fds[i], F_DUPFD_CLOEXEC, TEMP_FD_MIN);
            if (tmp_fds[i] < 0) {
                int e = errno;
                (*env)->ReleaseIntArrayElements(env, jfds, fds, JNI_ABORT);
                throw_io(env, "fcntl(F_DUPFD)", e); goto done;
            }
            posix_spawn_file_actions_adddup2(&actions, tmp_fds[i], FIRST_CHILD_FD + (int) i);
        }
        (*env)->ReleaseIntArrayElements(env, jfds, fds, JNI_ABORT);
    }

    // Masque de signaux vide et gestionnaires par défaut (le runtime Java en bloque certains),
    // et nouveau groupe de processus.
    // Attention : bionic termine l'enfant (code 127) si un sigaction() échoue ; on exclut donc
    // SIGKILL/SIGSTOP (non modifiables) et les signaux temps réel réservés à libc.
    sigset_t empty, defaults;
    sigemptyset(&empty);
    sigemptyset(&defaults);
    for (int s = 1; s < 32; s++) {
        if (s != SIGKILL && s != SIGSTOP) sigaddset(&defaults, s);
    }
    posix_spawnattr_setsigmask(&attr, &empty);
    posix_spawnattr_setsigdefault(&attr, &defaults);
    posix_spawnattr_setpgroup(&attr, 0);
    posix_spawnattr_setflags(&attr, POSIX_SPAWN_SETSIGMASK | POSIX_SPAWN_SETSIGDEF |
                                    POSIX_SPAWN_SETPGROUP);

    pid_t pid;
    int rc = posix_spawn(&pid, exe, &actions, &attr, argv, environ);
    if (rc != 0) { throw_io(env, "posix_spawn", rc); goto done; }

    jint out[3] = {(jint) pid, out_pipe[0], err_pipe[0]};
    out_pipe[0] = err_pipe[0] = -1;  // transférés à l'appelant
    result = (*env)->NewIntArray(env, 3);
    if (result) (*env)->SetIntArrayRegion(env, result, 0, 3, out);

done:
    if (actions_ok) posix_spawn_file_actions_destroy(&actions);
    if (attr_ok) posix_spawnattr_destroy(&attr);
    close_if_open(&out_pipe[0]); close_if_open(&out_pipe[1]);
    close_if_open(&err_pipe[0]); close_if_open(&err_pipe[1]);
    if (tmp_fds) { for (jsize i = 0; i < nfds; i++) close_if_open(&tmp_fds[i]); free(tmp_fds); }
    if (argv) { for (jsize i = 0; i <= nargs; i++) free(argv[i]); free(argv); }
    if (exe) (*env)->ReleaseStringUTFChars(env, jexe, exe);
    return result;
}

// int waitFor(int pid) : bloquant. Code de sortie, ou 128 + numéro du signal.
JNIEXPORT jint JNICALL
Java_fr_floriant4_compressit_engine_NativeProcess_waitFor(JNIEnv *env, jclass clazz, jint pid) {
    (void) env; (void) clazz;
    int status;
    while (waitpid((pid_t) pid, &status, 0) < 0) {
        if (errno != EINTR) return -1;
    }
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return -1;
}

// int signal(int pid, int sig) : 0 si envoyé, sinon errno.
JNIEXPORT jint JNICALL
Java_fr_floriant4_compressit_engine_NativeProcess_signal(JNIEnv *env, jclass clazz, jint pid,
                                                         jint sig) {
    (void) env; (void) clazz;
    return kill((pid_t) pid, sig) == 0 ? 0 : errno;
}
