package com.labteto.dshmobile.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.labteto.dshmobile.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import com.labteto.dshmobile.connection.AppSettings
import java.time.LocalTime

/** Local session notifications only. */
@Singleton
class DshNotifications @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun ensureChannels() {
        val manager = context.getSystemService(NotificationManager::class.java)
        // Remove channels created by the retired remote-control client (also clears their notifications).
        listOf("completions", "needs_action", "connection").forEach(manager::deleteNotificationChannel)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_LOCAL_JOBS, context.getString(R.string.notif_channel_local_jobs), NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun canPost(): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED)

    /** The manifest launcher is the single activity routing authority, even after UI changes. */
    private val launcherComponent by lazy {
        requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)?.component) {
            "通知无法打开应用：AndroidManifest 未声明主启动界面"
        }
    }

    /** Build an explicit local-only intent without making Notification infrastructure own the UI. */
    internal fun localSessionOpenIntent(
        sessionId: String?, notificationKey: String, reviewReference: String? = null,
    ): Intent =
        Intent().apply {
            component = launcherComponent
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = android.net.Uri.Builder()
                .scheme("dshmobile")
                .authority("host")
                .appendPath("local-notification")
                .appendPath(notificationKey)
                // PendingIntent identity ignores extras; an older tap must not acquire a new target.
                .appendPath(sessionId.orEmpty())
                .apply { if (reviewReference != null) appendPath(reviewReference) }
                .build()
            sessionId?.takeIf(String::isNotBlank)?.let {
                putExtra(EXTRA_LOCAL_SESSION_ID, it)
                if (reviewReference != null) putExtra(EXTRA_REVIEW_REFERENCE, reviewReference)
            }
        }

    @android.annotation.SuppressLint("MissingPermission")
    fun postLocalSession(
        id: Int,
        title: String,
        text: String,
        sessionId: String?,
        notificationKey: String = sessionId?.takeIf(String::isNotBlank)?.let { "session:$it" } ?: "id:$id",
        kind: LocalNotificationKind = LocalNotificationKind.RESULT,
        settings: AppSettings,
        reviewReference: String? = null,
    ) {
        if (!canPost()) return
        val now = LocalTime.now()
        if (!shouldDeliverLocalNotification(settings, kind, now.hour * 60 + now.minute)) return
        val open = localSessionOpenIntent(sessionId, notificationKey, reviewReference)
        val pending = PendingIntent.getActivity(
            context,
            id,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        NotificationManagerCompat.from(context).notify(
            "local:$notificationKey",
            id,
            NotificationCompat.Builder(context, CHANNEL_LOCAL_JOBS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setOnlyAlertOnce(true)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build(),
        )
    }

    companion object {
        const val CHANNEL_LOCAL_JOBS = "local-jobs"
        const val EXTRA_LOCAL_SESSION_ID = "dsh_local_session_id"
        const val EXTRA_REVIEW_REFERENCE = "dsh_automation_review"
    }
}
