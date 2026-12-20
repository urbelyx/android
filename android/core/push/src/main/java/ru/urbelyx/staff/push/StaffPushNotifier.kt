package ru.urbelyx.staff.push

import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/** Показывает push. На заблокированном экране — только «Urbelyx Про» и нейтральная строка, без номера и темы. */
internal object StaffPushNotifier {
    fun show(context: Context, message: StaffPushMessage) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        StaffPushChannel.ensureAll(context)
        val icon = ru.urbelyx.staff.offline.R.drawable.ic_stat_urbelyx
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
            StaffPushOpen.put(this, message)
        }
        val id = message.notificationKey.hashCode()
        val open = launch?.let { PendingIntent.getActivity(context, id, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val public = NotificationCompat.Builder(context, message.channel.id).setSmallIcon(icon)
            .setContentTitle("Urbelyx Про").setContentText(message.lockText).build()
        val notification = NotificationCompat.Builder(context, message.channel.id)
            .setSmallIcon(icon)
            .setContentTitle(message.title)
            .apply { if (message.body.isNotBlank()) setContentText(message.body).setStyle(NotificationCompat.BigTextStyle().bigText(message.body)) }
            .setPriority(if (message.channel.urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (message.type == "resident_handoff" || message.type == "resident_reply") NotificationCompat.CATEGORY_MESSAGE else NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setAutoCancel(true)
            .apply { if (open != null) setContentIntent(open) }
            .build()
        try { NotificationManagerCompat.from(context).notify(id, notification) } catch (_: SecurityException) { }
    }
}
