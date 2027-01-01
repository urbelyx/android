package ru.urbelyx.staff.work

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel

/**
 * Телефон снова в сети. Сигнал — повод спросить ядро раньше срока, а не доказательство связи: сеть бывает и без интернета,
 * поэтому второй раз говорим, когда Android интернет проверил. Не вышло подписаться — остаются обычные паузы.
 */
@Composable
internal fun rememberNetworkBack(): ReceiveChannel<Unit> {
    val context = LocalContext.current.applicationContext
    val back = remember { Channel<Unit>(Channel.CONFLATED) }
    DisposableEffect(context) {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var checked = false
            override fun onAvailable(network: Network) { checked = false; back.trySend(Unit) }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val now = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (now && !checked) back.trySend(Unit)
                checked = now
            }
        }
        val listening = runCatching { manager!!.registerDefaultNetworkCallback(callback) }.isSuccess
        onDispose { if (listening) runCatching { manager!!.unregisterNetworkCallback(callback) } }
    }
    return back
}
