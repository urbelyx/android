package ru.urbelyx.app.network

import org.json.JSONArray
import org.json.JSONObject
import ru.urbelyx.app.model.DutyShift
import ru.urbelyx.app.model.Grant
import ru.urbelyx.app.model.HouseNotice
import ru.urbelyx.app.model.House
import ru.urbelyx.app.model.Me
import ru.urbelyx.app.model.Membership
import ru.urbelyx.app.model.Person
import ru.urbelyx.app.model.Scope
import ru.urbelyx.app.model.Service
import ru.urbelyx.app.model.Session
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskAddress
import ru.urbelyx.app.model.TaskCounts
import ru.urbelyx.app.model.TaskEvent
import ru.urbelyx.app.model.TaskPage
import ru.urbelyx.app.model.TaskStatus
import ru.urbelyx.app.model.TaskPhoto
import ru.urbelyx.app.model.AppVersion
import ru.urbelyx.app.model.WorkType
import ru.urbelyx.app.model.Workload

// Разбор ответов ядра по схемам договора. Поле null в JSON → null в Kotlin (а не строка "null").

internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

internal fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).ifBlank { null } }

internal fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).ifBlank { null }

internal fun JSONObject.toSession() = Session(getString("token"), getString("expiresAt"), optBoolean("mustChangePassword", false),
    optBoolean("mustSetUpSecondFactor", false), optString("deviceApproval", "not_required"))

internal fun JSONObject.toMe() = Me(
    userId = getString("userId"),
    orgId = getString("orgId"),
    name = optString("name"),
    roles = optJSONArray("roles").strings(),
    grants = optJSONArray("grants").objects().mapNotNull { g ->
        Scope.from(g.optString("scope"))?.let { Grant(g.optString("permission"), it) }
    },
    memberships = optJSONArray("memberships").objects().map { Membership(it.optString("serviceId"), it.optString("serviceName"), it.text("position")) },
)

internal fun JSONObject.toTask(): Task {
    val address = optJSONObject("address") ?: JSONObject()
    return Task(
        id = getString("id"),
        number = optInt("number", 0),
        photoCount = optInt("photoCount", 0),
        version = optInt("version", 1),
        workTypeTitle = text("workTypeTitle"),
        serviceName = text("serviceName"),
        assigneeName = text("assigneeName"),
        workTypeId = text("workTypeId"),
        title = optString("title"),
        description = text("description"),
        address = TaskAddress(address.text("houseId"), address.optString("text"), address.text("premise"), address.text("entrance")),
        applicantPhone = text("applicantPhone"),
        serviceId = optString("serviceId"),
        status = TaskStatus.from(optString("status")),
        sourceKind = optJSONObject("source")?.optString("kind").orEmpty().ifBlank { "manual" },
        assigneeId = text("assigneeId"),
        needsAttention = optBoolean("needsAttention", false),
        attentionReason = text("attentionReason"),
        escalationLevel = optInt("escalationLevel", 0),
        startedAt = text("startedAt"),
        dueAt = optString("dueAt"),
        receivedAt = optString("receivedAt"),
        emergencyGroup = text("emergencyGroup"),
        externalState = text("externalState"),
        resultNote = text("resultNote"),
        resolution = text("resolution"),
        cancelReason = text("cancelReason"),
        returnReason = text("returnReason"),
        transferReason = text("transferReason"),
        createdAt = optString("createdAt"),
        closedAt = text("closedAt"),
    )
}

internal fun JSONObject.toTaskPage() =
    TaskPage(optJSONArray("items").objects().map { it.toTask() }, text("nextCursor"), if (has("total") && !isNull("total")) optInt("total") else null)

internal fun JSONObject.toCounts() = TaskCounts(
    optInt("open"), optInt("needsAttention"), optInt("unassigned"), optInt("overdue"),
    optInt("inProgress"), optInt("awaitingConfirm"), optInt("emergency"), optInt("mine"),
)

internal fun JSONObject.toEvent() = TaskEvent(
    at = optString("at"), action = optString("action"), actorName = text("actorName"),
    toStatus = text("toStatus")?.let { TaskStatus.from(it) }, assigneeName = text("assigneeName"),
    serviceName = text("serviceName"), level = if (isNull("level") || !has("level")) null else optInt("level"),
)

internal fun JSONObject.toWorkload() =
    Workload(getString("personId"), optString("name"), optBoolean("onDuty", false), optInt("open"), optInt("inProgress"))

internal fun JSONObject.toPerson() = Person(
    id = getString("id"),
    name = optString("name"),
    phone = text("phone"),
    roles = optJSONArray("roles").strings(),
    serviceIds = optJSONArray("memberships").objects().map { it.optString("serviceId") },
    active = optBoolean("active", true),
)

internal fun JSONObject.toService() = Service(getString("id"), optString("title"))

internal fun JSONObject.toWorkType() = WorkType(getString("id"), optString("title"), text("serviceId"), optBoolean("notification", false))

internal class HouseRow(val house: House, val active: Boolean)

internal fun JSONObject.toHouse() = HouseRow(House(getString("id"), optString("addressText"), text("serviceId")), optBoolean("active", true))

internal fun JSONObject.toDutyShift() = DutyShift(getString("id"), optString("serviceId"), optString("personId"), optString("startsAt"), optString("endsAt"))

internal fun JSONObject.toNotice() = HouseNotice(getString("id"), optString("addressText"), optString("title"), text("text"), optString("receivedAt"), text("untilAt"))

internal fun JSONObject.toPhoto() = TaskPhoto(getString("id"), optString("authorId"), text("authorName"), optString("contentType"), optString("createdAt"))

internal fun JSONObject.toAppVersion() = AppVersion(
    latestBuild = optInt("latestBuild", 0), latestVersion = text("latestVersion"), minBuild = optInt("minBuild", 0),
    downloadUrl = text("downloadUrl")?.takeIf { it.startsWith("https://") }, sha256 = text("sha256"), notes = text("notes"),
)
