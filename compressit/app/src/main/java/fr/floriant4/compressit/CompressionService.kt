package fr.floriant4.compressit

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import fr.floriant4.compressit.engine.JobState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Service de premier plan pendant une compression : garde le processus prioritaire et le CPU
 * éveillé (wake lock partiel) écran éteint, et affiche l'avancement dans une notification.
 * Le travail lui-même est fait par [fr.floriant4.compressit.engine.CompressionManager].
 */
class CompressionService : Service() {

    private val manager get() = (application as CompressItApp).compression
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observer: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotifyAt = 0L
    private var lastPercent = -1
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            manager.cancel()
            return START_NOT_STICKY
        }
        lastStartId = startId
        createChannels(this)
        val type = if (Build.VERSION.SDK_INT >= 35) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        // API plateforme (29+) plutôt que ServiceCompat : celui-ci transmettait un type « none »
        // sur Android 17 (InvalidForegroundServiceTypeException constatée sur S23).
        startForeground(PROGRESS_ID, progressNotification(manager.state.value), type)

        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CompressIt:compression")
                .apply { acquire(MAX_DURATION_MS) }
        }
        if (observer == null) {
            observer = scope.launch { manager.state.collect(::onState) }
        }
        return START_NOT_STICKY
    }

    private fun onState(state: JobState) {
        val nm = getSystemService(NotificationManager::class.java)
        when (state) {
            is JobState.Running -> {
                // Limite les mises à jour (le système ignore les notifications trop fréquentes).
                val percent = state.fraction?.let { (it * 100).toInt() } ?: -1
                val now = SystemClock.elapsedRealtime()
                if (percent != lastPercent && now - lastNotifyAt >= 1000) {
                    lastPercent = percent
                    lastNotifyAt = now
                    nm.notify(PROGRESS_ID, progressNotification(state))
                }
            }
            is JobState.Saving -> nm.notify(PROGRESS_ID, progressNotification(state))
            is JobState.Done, is JobState.Failed, JobState.Idle -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                resultNotification(state)?.let { nm.notify(RESULT_ID, it) }
                // stopSelf(startId) : ne s'arrête pas si une nouvelle compression vient d'être demandée.
                stopSelf(lastStartId)
            }
        }
    }

    /** Android 15+ : durée maximale atteinte pour ce type de service ; on arrête proprement. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        manager.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    private fun progressNotification(state: JobState): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_compress)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent())
            .addAction(0, getString(R.string.action_cancel), cancelIntent())
        when (state) {
            is JobState.Running -> {
                builder.setContentTitle(getString(R.string.notif_running_title, state.sourceName))
                val percent = state.fraction?.let { (it * 100).toInt() }
                builder.setProgress(100, percent ?: 0, percent == null)
                builder.setContentText(
                    listOfNotNull(
                        percent?.let { "$it %" },
                        state.speed?.let { String.format(Locale.FRANCE, "%.1f×", it) },
                        state.remainingMs?.let { getString(R.string.remaining, formatDuration(it)) },
                    ).joinToString(" · "),
                )
            }
            is JobState.Saving -> builder.setContentTitle(getString(R.string.saving)).setProgress(0, 0, true)
            else -> builder.setContentTitle(getString(R.string.notif_starting)).setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun resultNotification(state: JobState): Notification? {
        val builder = NotificationCompat.Builder(this, CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_stat_compress)
            .setAutoCancel(true)
        when (state) {
            is JobState.Done -> {
                val view = Intent(Intent.ACTION_VIEW).setDataAndType(state.outputUri, "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                builder.setContentTitle(getString(R.string.notif_done_title))
                    .setContentText(
                        "${Formatter.formatFileSize(this, state.sourceBytes)} → " +
                            "${Formatter.formatFileSize(this, state.outputBytes)} " +
                            String.format(Locale.FRANCE, "(%+.0f %%)", -state.gainPercent),
                    )
                    .setContentIntent(
                        PendingIntent.getActivity(this, 1, view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                    )
            }
            is JobState.Failed -> builder.setContentTitle(getString(R.string.notif_failed_title))
                .setContentText(state.message)
                .setContentIntent(openAppIntent())
            else -> return null  // annulation : pas de notification
        }
        return builder.build()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun cancelIntent(): PendingIntent = PendingIntent.getService(
        this, 0,
        Intent(this, CompressionService::class.java).setAction(ACTION_CANCEL),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val ACTION_CANCEL = "fr.floriant4.compressit.action.CANCEL"
        private const val CHANNEL_PROGRESS = "compression"
        private const val CHANNEL_RESULT = "results"
        private const val PROGRESS_ID = 1
        private const val RESULT_ID = 2
        private const val MAX_DURATION_MS = 6 * 60 * 60 * 1000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, CompressionService::class.java))
        }

        private fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_PROGRESS, context.getString(R.string.channel_progress), NotificationManager.IMPORTANCE_LOW,
                ),
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_RESULT, context.getString(R.string.channel_result), NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }
}

internal fun formatDuration(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.ROOT, "%d:%02d", m, s)
}
