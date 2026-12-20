package ru.urbelyx.app.push

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/** Показ уведомления. На заблокированном экране — только «Urbelyx» и нейтральная строка, без номера и вида работ. */
internal object PushNotifier {
    fun show(context: Context, message: PushMessage) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        PushChannel.ensureAll(context)
        val id = message.notificationKey.hashCode()
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            message.taskId?.let { putExtra(PushOpen.EXTRA_TASK, it) }
            putExtra(PushOpen.EXTRA_KIND, message.type)
        }
        val open = launch?.let { PendingIntent.getActivity(context, id, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val public = NotificationCompat.Builder(context, message.channel.id).setSmallIcon(R.drawable.ic_stat_urbelyx)
            .setContentTitle("Urbelyx").setContentText(message.lockText).build()
        val notification = NotificationCompat.Builder(context, message.channel.id)
            .setSmallIcon(R.drawable.ic_stat_urbelyx)
            .setContentTitle(message.title)
            .apply { if (message.body.isNotBlank()) setContentText(message.body) }
            .setPriority(if (message.channel.urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setAutoCancel(true)
            .apply { if (open != null) setContentIntent(open) }
            .build()
        try { NotificationManagerCompat.from(context).notify(id, notification) } catch (_: SecurityException) { }
    }
}

/** Какую задачу открыть по нажатию на уведомление. */
object PushOpen {
    const val EXTRA_TASK = "ru.urbelyx.app.push.TASK_ID"
    const val EXTRA_KIND = "ru.urbelyx.app.push.KIND"

    /** Вид уведомления (login_request, device_pending, …) из намерения и очистка. */
    fun takeKind(intent: Intent?): String? {
        val kind = intent?.getStringExtra(EXTRA_KIND) ?: return null
        intent.removeExtra(EXTRA_KIND)
        return kind
    }

    /** id задачи из намерения уведомления и очистка, чтобы поворот экрана не открывал её снова. */
    fun take(intent: Intent?): String? {
        val id = intent?.getStringExtra(EXTRA_TASK) ?: return null
        intent.removeExtra(EXTRA_TASK)
        return id
    }
}
