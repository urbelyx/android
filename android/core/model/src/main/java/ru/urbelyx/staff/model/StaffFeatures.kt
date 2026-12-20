package ru.urbelyx.staff.model

/**
 * Role-flexible interface (android/docs/ui-direction.md): the look is shared, but what each
 * employee sees is assembled from feature modules. Each module decides by capabilities, never by
 * role name, whether it is visible, which bottom-bar tab it adds and which actions it puts on the
 * shared request card.
 */
interface StaffFeature {
    val id: String
    fun isAvailable(session: StaffSession): Boolean
    fun bottomBarItem(session: StaffSession): BottomBarItem? = null
    fun cardActions(session: StaffSession): Set<CardAction> = emptySet()
}

/** Bottom-bar destinations. The UI maps each to its label and icon. */
enum class Destination { MY_TASKS, QUEUE, REVIEW, WORKERS, MESSAGES, MORE }

data class BottomBarItem(val destination: Destination, val order: Int)

/** Action slots on the one request card shared by all roles. */
enum class CardAction { START_WORK, PROGRESS_NOTE, COMPLETE_WITH_REPORT, ASSIGN, ACCEPT_REPORT, RETURN_REPORT }

object TasksFeature : StaffFeature {
    override val id = "tasks"
    override fun isAvailable(session: StaffSession) = session.kind == AccountKind.WORKER
    override fun bottomBarItem(session: StaffSession) = BottomBarItem(Destination.MY_TASKS, order = 10)
    override fun cardActions(session: StaffSession) = setOf(CardAction.START_WORK, CardAction.PROGRESS_NOTE, CardAction.COMPLETE_WITH_REPORT)
}

/** Department queue: read-only for the ADS operator and the director, a work list for the head of a ЖЭУ. */
object QueueFeature : StaffFeature {
    override val id = "queue"
    override fun isAvailable(session: StaffSession) = session.has(Capability.QUEUE_READ)
    override fun bottomBarItem(session: StaffSession) = BottomBarItem(Destination.QUEUE, order = 20)
}

object AssignFeature : StaffFeature {
    override val id = "assign"
    override fun isAvailable(session: StaffSession) = session.has(Capability.QUEUE_READ) && session.has(Capability.ASSIGN)
    override fun cardActions(session: StaffSession) = setOf(CardAction.ASSIGN)
}

object ReviewFeature : StaffFeature {
    override val id = "review"
    override fun isAvailable(session: StaffSession) = session.has(Capability.COMPLETION_REVIEW)
    override fun bottomBarItem(session: StaffSession) = BottomBarItem(Destination.REVIEW, order = 30)
    override fun cardActions(session: StaffSession) = setOf(CardAction.ACCEPT_REPORT, CardAction.RETURN_REPORT)
}

/** «Исполнители»: виден, если Core прислал раздел `workers` (права workers.read / workers.manage решает сервер). */
object WorkersFeature : StaffFeature {
    override val id = "workers"
    override fun isAvailable(session: StaffSession) = session.hasModule("workers")
    override fun bottomBarItem(session: StaffSession) = BottomBarItem(Destination.WORKERS, order = 40)
}

/** Profile, sign-out, version, local lock: every signed-in account. */
object ProfileFeature : StaffFeature {
    override val id = "profile"
    override fun isAvailable(session: StaffSession) = true
    override fun bottomBarItem(session: StaffSession) = BottomBarItem(Destination.MORE, order = 100)
}

class FeatureRegistry(private val features: List<StaffFeature>) {
    init { require(features.map { it.id }.toSet().size == features.size) { "Feature ids must be unique" } }

    fun available(session: StaffSession): List<StaffFeature> = features.filter { it.isAvailable(session) }

    fun bottomBar(session: StaffSession): List<Destination> =
        available(session).mapNotNull { it.bottomBarItem(session) }.sortedBy { it.order }.map { it.destination }.distinct()

    fun cardActions(session: StaffSession): Set<CardAction> = available(session).flatMapTo(mutableSetOf()) { it.cardActions(session) }

    companion object {
        val Default = FeatureRegistry(listOf(TasksFeature, QueueFeature, AssignFeature, ReviewFeature, WorkersFeature, ProfileFeature))
    }
}
