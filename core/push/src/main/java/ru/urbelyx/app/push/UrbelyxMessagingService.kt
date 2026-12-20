package ru.urbelyx.app.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** FCM: разбор и показ — в [Push]. */
class UrbelyxMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) { Push.handle(this, message.data) }
    override fun onNewToken(token: String) { Push.onNewToken(this, token) }
}
