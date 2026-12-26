package ru.urbelyx.staff.work

import androidx.compose.runtime.Composable
import ru.urbelyx.staff.design.ui.NetworkChip
import ru.urbelyx.staff.design.ui.TopBar
import ru.urbelyx.staff.design.ui.networkText

internal data class HeaderNetwork(val offline: Boolean, val stale: Boolean, val pending: Int, val failed: Int)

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
    TopBar(title, listOfNotNull(words, subtitle?.ifBlank { null }).joinToString(" · ").ifEmpty { null }, onBack = onBack, backTag = backTag, onMenu = onMenu) {
        NetworkChip(offline = network.offline, stale = network.stale, pending = network.pending, failed = network.failed, compact = true, onClick = onNetwork)
        buttons()
    }
}
