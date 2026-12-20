package ru.urbelyx.staff.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** FCM: сообщения только data, разбор и показ — общий [StaffPush.handle]. */
class UrbelyxFirebaseMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) { StaffPush.handle(this, message.data) }
    override fun onNewToken(token: String) { StaffPush.onNewToken(this) }
}
