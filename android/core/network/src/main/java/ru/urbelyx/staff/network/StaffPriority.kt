package ru.urbelyx.staff.network

/**
 * Срочность заявки одним словом: в нём же она хранится на телефоне, поэтому авария видна и без сети.
 * «Возможная авария» и подтверждённая — разные слова, но место в списке у них одно, как в панели.
 */
object StaffPriority {
    const val EMERGENCY = "emergency"
    const val EMERGENCY_CONFIRMED = "emergency_confirmed"
    const val URGENT = "urgent"
    const val NORMAL = "normal"

    fun isEmergency(priority: String): Boolean = priority == EMERGENCY || priority == EMERGENCY_CONFIRMED

    /** Срочная, в том числе аварийная. */
    fun isUrgent(priority: String): Boolean = isEmergency(priority) || priority == URGENT || priority == "high"
}
