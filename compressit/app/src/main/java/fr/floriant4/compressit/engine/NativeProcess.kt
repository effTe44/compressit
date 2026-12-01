package fr.floriant4.compressit.engine

import java.io.IOException

/** Liaison JNI vers `process_spawn.c` : lancement d'un exécutable avec descripteurs hérités. */
internal object NativeProcess {
    init {
        System.loadLibrary("compressit")
    }

    /**
     * Lance [exe] avec [args]. Les descripteurs [inheritFds] sont visibles dans l'enfant
     * aux numéros 3, 4, ... (dans l'ordre).
     *
     * @return `[pid, stdoutFd, stderrFd]` ; les deux descripteurs appartiennent à l'appelant.
     */
    @JvmStatic
    @Throws(IOException::class)
    external fun spawn(exe: String, args: Array<String>, inheritFds: IntArray): IntArray

    /** Attend la fin du processus (bloquant). Code de sortie, ou 128 + signal. */
    @JvmStatic
    external fun waitFor(pid: Int): Int

    /** Envoie un signal ; 0 si succès, sinon errno. */
    @JvmStatic
    external fun signal(pid: Int, sig: Int): Int

    const val FIRST_CHILD_FD = 3
    const val SIGKILL = 9
    const val SIGTERM = 15
}
