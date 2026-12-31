package ru.urbelyx.staff.network

/**
 * Строка списка: вид работ и суть обращения — «Течь: стояк», «Сантехника: Капает с потолка». По одному виду работ десять заявок
 * подряд не различить. [description] — заголовок ядра и слова жителя, как их складывает [CoreTasks.description]; та же пара лежит
 * и в сохранённой копии. У заявки, которая больше не у работника, описания нет: остаётся вид работ.
 */
fun taskGist(topic: String, description: String): String {
    val title = description.substringBefore('\n').trim()
    val words = description.substringAfter('\n', "").replace(SPACES, " ").trim()
    val clarified = title.removePrefix("$topic:").trim()
    val gist = listOf(clarified, words).firstOrNull { it.isNotEmpty() && !it.equals(topic.trim(), ignoreCase = true) } ?: return topic
    return if (topic.isBlank()) gist else "$topic: $gist"
}

private val SPACES = Regex("\\s+")

val WorkerApplication.gist: String get() = taskGist(topic, description)
val ForemanApplication.gist: String get() = taskGist(topic, description)
