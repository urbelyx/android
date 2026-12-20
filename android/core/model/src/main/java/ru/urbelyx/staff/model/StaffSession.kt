package ru.urbelyx.staff.model

/**
 * The only place where capability strings from Urbelyx Core become types.
 * Unknown strings are dropped: a capability the app does not know grants nothing.
 */
enum class Capability(val serverKey: String) {
    QUEUE_READ("queue.read"),
    APPLICATION_READ("application.read"),
    ASSIGN("application.update"),
    COMPLETION_REVIEW("application.completion_review"),
    HISTORY_READ("application.history.read");

    companion object {
        private val byKey = entries.associateBy { it.serverKey }
        fun fromServer(keys: Collection<String>): Set<Capability> = keys.mapNotNullTo(mutableSetOf()) { byKey[it.trim()] }
    }
}

/** Worker accounts use the worker contour; staff accounts get capabilities from the server. */
enum class AccountKind { WORKER, STAFF }

data class StaffSession(
    val login: String,
    val displayName: String,
    val kind: AccountKind,
    val capabilities: Set<Capability> = emptySet(),
    val userId: Long? = null,
    val departmentIds: List<Long> = emptyList(),
    /** Разделы модулей Core из GET /me (`workers`, `ai`, `debts`, …): раздел виден, только если сервер его прислал. */
    val modules: Set<String> = emptySet(),
) {
    fun has(capability: Capability): Boolean = kind == AccountKind.STAFF && capability in capabilities
    fun hasModule(id: String): Boolean = kind == AccountKind.STAFF && id in modules

    companion object {
        fun worker(login: String, displayName: String) = StaffSession(login, displayName, AccountKind.WORKER)

        fun staff(login: String, displayName: String, serverCapabilities: Collection<String>, userId: Long? = null, departmentIds: List<Long> = emptyList(), modules: Collection<String> = emptyList()) =
            StaffSession(login, displayName, AccountKind.STAFF, Capability.fromServer(serverCapabilities), userId, departmentIds, modules.toSet())
    }
}
