package ru.urbelyx.staff.work

/**
 * Пока ядро не отвечало, список на экране мог устареть, даже если человек ничего не нажимал.
 * Помнит об этом до первой удачной загрузки и знает, какое сообщение о сбое после неё уже неверно.
 */
internal class MissedUpdates(private val onChange: (Boolean) -> Unit = {}) {
    var pending = false; private set
    private var outageMessage: String? = null

    fun missed(message: String? = null) { pending = true; onChange(true); if (message != null) outageMessage = message }
    fun loaded() { pending = false; onChange(false) }

    /** Сообщение о сбое после загрузки убираем. Любое другое человек ещё не прочитал. */
    fun messageAfterLoading(shown: String?, wasOffline: Boolean): String? =
        shown.takeUnless { wasOffline || it == outageMessage }.also { outageMessage = null }
}
