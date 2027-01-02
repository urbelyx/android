package ru.urbelyx.staff.push

import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import ru.urbelyx.staff.brand.Brand
import ru.urbelyx.staff.brand.R as BrandR

/** Показывает push. На заблокированном экране — только название приложения и нейтральная строка, без номера и темы. */
internal object StaffPushNotifier {
    fun show(context: Context, message: StaffPushMessage) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        StaffPushChannel.ensureAll(context)
        val icon = BrandR.drawable.ic_stat_brand
        val colour = context.getColor(BrandR.color.staff_brand_notification)
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
            StaffPushOpen.put(this, message)
        }
        val id = message.notificationKey.hashCode()
        val open = launch?.let { PendingIntent.getActivity(context, id, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val public = NotificationCompat.Builder(context, message.channel.id).setSmallIcon(icon).setColor(colour)
            .setContentTitle(Brand.NAME).setContentText(message.lockText).build()
        val notification = NotificationCompat.Builder(context, message.channel.id)
            .setSmallIcon(icon)
            .setColor(colour)
            .setContentTitle(message.title)
            .apply { if (message.body.isNotBlank()) setContentText(message.body).setStyle(NotificationCompat.BigTextStyle().bigText(message.body)) }
            .setPriority(if (message.channel.urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (message.type == "resident_handoff" || message.type == "resident_reply") NotificationCompat.CATEGORY_MESSAGE else NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setAutoCancel(true)
            .also { ru.urbelyx.staff.offline.WorkNotices.markSignal(it, message.signalId, message.channel == StaffPushChannel.INCIDENT) }
            .apply { if (open != null) setContentIntent(open) }
            .build()
        try { NotificationManagerCompat.from(context).notify(id, notification) } catch (_: SecurityException) { }
    }
}
