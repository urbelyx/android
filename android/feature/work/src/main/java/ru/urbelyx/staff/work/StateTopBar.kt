package ru.urbelyx.staff.work

import androidx.compose.runtime.Composable
import ru.urbelyx.staff.design.ui.NetworkChip
import ru.urbelyx.staff.design.ui.TopBar
import ru.urbelyx.staff.design.ui.networkText

/** [dataAt] — когда загружены данные на экране: без связи человек видит, на какой они час. */
internal data class HeaderNetwork(val offline: Boolean, val stale: Boolean, val pending: Int, val failed: Int, val dataAt: Long? = null)

/**
 * Шапка, где кнопок или слов много: значок связи без подписи, а «данные старые» стоит первым во второй строке.
 * С подписью в значке на узком телефоне от «Очередь» оставалось две буквы.
 */
@Composable
internal fun StateTopBar(
    title: String, subtitle: String?, network: HeaderNetwork, onNetwork: () -> Unit, onBack: (() -> Unit)? = null, backTag: String = "detail_back",
    onMenu: (() -> Unit)? = null, buttons: @Composable () -> Unit = {},
) {
    val words = networkText(network.offline, network.pending, network.failed, network.stale)?.replaceFirstChar { it.uppercase() }
    val age = network.dataAt?.takeIf { network.offline || network.stale }?.let { "данные на ${dataTime(it)}" }
    TopBar(title, listOfNotNull(words, age, subtitle?.ifBlank { null }).joinToString(" · ").ifEmpty { null }, onBack = onBack, backTag = backTag, onMenu = onMenu) {
        NetworkChip(offline = network.offline, stale = network.stale, pending = network.pending, failed = network.failed, compact = true, onClick = onNetwork)
        buttons()
    }
}
