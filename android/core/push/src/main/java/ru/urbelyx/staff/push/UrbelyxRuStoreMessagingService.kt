package ru.urbelyx.staff.push

import ru.rustore.sdk.pushclient.messaging.model.RemoteMessage
import ru.rustore.sdk.pushclient.messaging.service.RuStoreMessagingService

/** RuStore Push: тот же обработчик, что у FCM. Колбэки SDK приходят в фоне и должны завершиться за 20 секунд. */
class UrbelyxRuStoreMessagingService : RuStoreMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) { StaffPush.handle(this, message.data) }
    override fun onNewToken(token: String) { StaffPush.onNewToken(this) }
}
