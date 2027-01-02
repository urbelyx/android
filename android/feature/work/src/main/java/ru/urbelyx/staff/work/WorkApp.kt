package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import java.io.IOException
import ru.urbelyx.staff.brand.Brand
import ru.urbelyx.staff.design.StaffArea
import ru.urbelyx.staff.design.StaffBottomNavigation
import ru.urbelyx.staff.design.StaffColors
import ru.urbelyx.staff.design.StaffInfoBlock
import ru.urbelyx.staff.design.StaffMessage
import ru.urbelyx.staff.design.StaffSectionHeader
import ru.urbelyx.staff.design.StatusTone
import ru.urbelyx.staff.network.StaffAppLoginResult
import ru.urbelyx.staff.network.StaffAppUpdate
import ru.urbelyx.staff.network.shouldShowStaffAppUpdate
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.SessionVault
import ru.urbelyx.staff.network.WorkerApi
import ru.urbelyx.staff.network.WorkerApiException
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.network.WorkerSession
import ru.urbelyx.staff.network.StaffMobileApi
import ru.urbelyx.staff.network.StaffMobileSession
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.toOwnWork
import ru.urbelyx.staff.network.StaffAppLoginApi
import ru.urbelyx.staff.network.StaffAppLoginException
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.StaffAssignee
import ru.urbelyx.staff.network.StaffCompletionReport
import ru.urbelyx.staff.network.StaffHistoryEvent
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.offline.StaffCard
import ru.urbelyx.staff.offline.WorkerOfflineRepository
import ru.urbelyx.staff.offline.WorkerOutboxSyncWorker
import ru.urbelyx.staff.offline.WorkerOutboxEntity
import ru.urbelyx.staff.offline.WorkerDraftEntity
import ru.urbelyx.staff.offline.PendingCompletionReviewEntity
import ru.urbelyx.staff.offline.toApplication

/** Как часто открытое приложение перечитывает сигналы. */
private const val SIGNALS_REFRESH_MS = 20_000L
/** Очередь службы перечитывается не чаще: у начальника это сотни заявок. */
private const val QUEUE_REFRESH_MS = 55_000L
/** Без связи и при ошибках ядро спрашиваем реже, но не реже раза в минуту: иначе возвращение связи заметили бы слишком поздно. */
private const val SIGNALS_REFRESH_LONGEST_MS = 60_000L
private const val SIGNALS_SECTION = "signals"
/** Сколько раз и как часто перечитывать открытую заявку, пока её пометка аварии не сойдётся с сигналами. */
private const val CARD_REREADS = 3
private const val CARD_REREAD_MS = 10_000L
/** Ядро проходит по сигналам раз в пять секунд: трёх запросов хватает с запасом. */
private const val SIGNAL_CATCH_UPS = 3
private const val SIGNAL_CATCH_UP_MS = 2_500L

private fun traceRoomUiCollector(context: Context, source: String) {
    if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
    val onMainThread = Looper.myLooper() === Looper.getMainLooper()
    Log.d("StaffFlowThread", "$source: thread=${Thread.currentThread().name}, onMainThread=$onMainThread")
    check(onMainThread) { "Room UI collector '$source' must update Compose state on the main thread" }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun WorkApp(
    serverUrl: String,
    apiFactory: (String) -> WorkerApi,
    vault: SessionVault,
    offlineRepository: WorkerOfflineRepository,
    appVersionName: String = "—",
    readUri: (Uri) -> ByteArray?,
    createCameraCaptureUri: (Long) -> Uri?,
    cleanupCameraCapture: (Uri) -> Unit,
    takePendingCameraCapture: (Long) -> Uri? = { null },
    localLockEnabled: Boolean,
    onChangeLocalLock: (Boolean) -> Unit,
    prototypeEnabled: Boolean = false,
    onOpenPrototype: () -> Unit = {},
    readinessRefreshKey: Int = 0,
    onOpenReadinessSetting: (String) -> Unit = {},
    onInstallUpdate: (StaffAppUpdate) -> Unit = {},
    onSessionStarted: () -> Unit = {},
    /** Нажатое уведомление: что открыть после входа (core:push). */
    pushOpen: ru.urbelyx.staff.push.StaffPushOpen? = null,
    onPushOpenHandled: () -> Unit = {},
    /** Открыт экран блокировки приложения (ПИН/отпечаток): подтверждение входа в панель до разблокировки не показываем. */
    appLocked: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext
    val draftWriter = remember { Dispatchers.IO.limitedParallelism(1) }
    // The server address is built into the app: employees never type it.
    val baseUrl = remember(serverUrl) { serverUrl.trim().trimEnd('/') }
    var pendingAppUpdate by remember { mutableStateOf<StaffAppUpdate?>(null) }
    var dismissedAppUpdateVersion by remember { mutableStateOf<String?>(null) }
    val handleAppUpdate: (StaffAppUpdate) -> Unit = { candidate -> scope.launch(Dispatchers.Main.immediate) {
        if (shouldShowStaffAppUpdate(candidate.version, candidate.mandatory, dismissedAppUpdateVersion)) pendingAppUpdate = candidate
    } }
    val api = remember(baseUrl, appVersionName) { runCatching { apiFactory(baseUrl).also { it.onAppUpdate = handleAppUpdate } }.getOrNull() }
    val staffApi = remember(baseUrl, appVersionName) { runCatching { StaffMobileApi(baseUrl, appVersionName = appVersionName, onAppUpdate = handleAppUpdate) }.getOrNull() }
    val appLoginApi = remember(baseUrl, appVersionName) { runCatching { StaffAppLoginApi(baseUrl, appVersionName = appVersionName, onAppUpdate = handleAppUpdate) }.getOrNull() }
    // Вход через мессенджер (Core docs/messenger-login.md): какие мессенджеры включены на сервере, ожидание ответа в боте.
    var messengerChannels by remember { mutableStateOf<List<ru.urbelyx.staff.network.MessengerChannel>>(emptyList()) }
    var messengerWait by remember { mutableStateOf<MessengerWait?>(null) }
    var messengerJob by remember { mutableStateOf<Job?>(null) }
    var session by remember { mutableStateOf<WorkerSession?>(null) }
    // Список мессенджеров спрашиваем, пока открыт экран входа: при плохой сети — повтор каждые 5 секунд, пока не ответит сервер.
    LaunchedEffect(appLoginApi, session == null) {
        val api = appLoginApi ?: return@LaunchedEffect
        while (session == null) {
            val loaded = withContext(Dispatchers.IO) { runCatching { api.messengerChannels() }.getOrNull() }
            if (loaded != null) { messengerChannels = loaded; break }
            delay(5_000)
        }
    }
    var staffSession by remember { mutableStateOf<StaffMobileSession?>(null) }
    var token by remember { mutableStateOf<String?>(null) }
    var applications by remember { mutableStateOf<List<WorkerApplication>>(emptyList()) }
    var staleApplications by remember { mutableStateOf<List<WorkerApplication>>(emptyList()) }
    // Сняты или закрыты, но с неотправленным на телефоне. Остальные снятые работнику не показываем: делать с ними нечего.
    var goneApplications by remember { mutableStateOf<List<WorkerApplication>>(emptyList()) }
    val offers = remember { WorkerOffersState() }
    var selected by remember { mutableStateOf<ApplicationDetails?>(null) }
    var foremanSelected by remember { mutableStateOf<ForemanApplication?>(null) }
    // «Новая заявка»: форма и черновик переживают «Назад», поворот и обрыв связи (NewTaskState.kt).
    val newTask = androidx.compose.runtime.saveable.rememberSaveable(saver = NewTaskState.Saver) { NewTaskState() }
    // Разделы панели «Жители» и следующие (PanelState.kt): место помнит, личные данные на телефон не пишет.
    val panel = androidx.compose.runtime.saveable.rememberSaveable(saver = PanelState.Saver) { PanelState() }
    // Передачи между службами, которые ждут решения этого человека (HandoverCards.kt).
    var handoverInbox by remember { mutableStateOf<List<ru.urbelyx.staff.network.StaffHandover>>(emptyList()) }
    var handoverNotice by remember { mutableStateOf<String?>(null) }
    var foremanAssigneePickerOpen by remember { mutableStateOf(false) }
    var foremanDepartments by remember { mutableStateOf<List<StaffDepartment>>(emptyList()) }
    /** null — ещё не выбирали; ALL_SERVICES — все службы сразу. */
    var foremanDepartmentId by remember { mutableStateOf<Long?>(null) }
    var foremanApplications by remember { mutableStateOf<List<ForemanApplication>>(emptyList()) }
    var foremanCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var foremanCountsJob by remember { mutableStateOf<Job?>(null) }
    // «Вход в панель. Это вы?»: ждущий ответа вход и повод перепроверить (push, возвращение в приложение).
    var loginRequest by remember { mutableStateOf<ru.urbelyx.staff.network.PanelLoginRequest?>(null) }
    var loginRequestCheck by remember { mutableStateOf(0) }
    var loginRequestBusy by remember { mutableStateOf(false) }
    var foremanAssignees by remember { mutableStateOf<List<StaffAssignee>>(emptyList()) }
    var queueFilter by remember { mutableStateOf("active") }
    // Живёт дольше экрана очереди: после карточки список остаётся на том же месте, с начала — только другая вкладка или другой человек.
    // Службу выбирают прямо в списке, под сигналами: экран остаётся на этой строке.
    // Список исполнителя: место и вкладка остаются после «Назад» из заявки, у следующего вошедшего всё с начала.
    val workerListState = androidx.compose.runtime.key(session?.login) { androidx.compose.foundation.lazy.rememberLazyListState() }
    val workerFilter = androidx.compose.runtime.saveable.rememberSaveable(session?.login) { androidx.compose.runtime.mutableIntStateOf(WorkerFilter.ALL.ordinal) }
    val queueListState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(staffSession?.id, queueFilter) { queueListState.scrollToItem(0) }
    var reviewReports by remember { mutableStateOf<List<StaffCompletionReport>>(emptyList()) }
    var reviewHistory by remember { mutableStateOf<List<StaffHistoryEvent>>(emptyList()) }
    var reviewPhotos by remember { mutableStateOf<Map<Long, ByteArray>>(emptyMap()) }
    var pendingReview by remember { mutableStateOf<PendingCompletionReviewEntity?>(null) }
    var pendingReviewOperations by remember { mutableStateOf<List<PendingCompletionReviewEntity>>(emptyList()) }
    var staffProfileKey by remember { mutableStateOf<String?>(null) }
    /** Очередь своей работы вошедшего сотрудника: мастер сам чинит и сдаёт отчёт так же, как работник. */
    var ownWorkKey by remember { mutableStateOf<String?>(null) }
    // Открытая карточка: на какое время показана и знает ли телефон её отчёты и историю.
    var cardAt by remember { mutableStateOf(0L) }
    var cardWhole by remember { mutableStateOf(true) }
    // Отклонённый отчёт этой заявки мастер исправляет сейчас.
    var correctingOwn by remember { mutableStateOf<Long?>(null) }
    val staffPendingSummary by remember(staffProfileKey, ownWorkKey) {
        staffProfileKey?.let { offlineRepository.observePendingSummary(it, ownWorkKey) } ?: kotlinx.coroutines.flow.flowOf(ru.urbelyx.staff.offline.PendingSummary.Empty)
    }.collectAsState(ru.urbelyx.staff.offline.PendingSummary.Empty)
    // Подсказки ИИ-инженера (модуль `ai` в /me): список по подразделениям и подсказки открытой заявки.
    var aiSuggestions by remember { mutableStateOf<List<ru.urbelyx.staff.network.AiSuggestion>>(emptyList()) }
    var cardAiSuggestions by remember { mutableStateOf<List<ru.urbelyx.staff.network.AiSuggestion>>(emptyList()) }
    val pendingAiDecisions by remember(staffProfileKey) {
        staffProfileKey?.let { offlineRepository.observePendingAiDecisions(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(emptyList())
    // «Исполнители» (модуль `workers` в /me): список, карточка, справочник специальностей и команды в офлайн-очереди.
    var workersOpen by remember { mutableStateOf(false) }
    // Разделы, которые описал сервер (`screen: "view"`): «Должники» и будущие простые разделы, без новой версии приложения.
    val sectionState = remember { ServerSectionState() }
    var workersList by remember { mutableStateOf<List<ru.urbelyx.staff.network.StaffWorker>>(emptyList()) }
    var workersDepartmentId by remember { mutableStateOf<Long?>(null) }
    var workerCard by remember { mutableStateOf<ru.urbelyx.staff.network.StaffWorkerCard?>(null) }
    // Код входа, который мастер показывает исполнителю: (id исполнителя, код). Не сохраняется — живёт, пока открыт экран.
    var workerLoginCode by remember { mutableStateOf<Pair<Long, ru.urbelyx.staff.network.StaffWorkerLoginCode>?>(null) }
    var workerSpecialties by remember { mutableStateOf<List<ru.urbelyx.staff.network.StaffSpecialty>>(emptyList()) }
    val pendingStaffCommands by remember(staffProfileKey) {
        staffProfileKey?.let { offlineRepository.observePendingStaffCommands(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(emptyList())
    var showReadiness by remember { mutableStateOf(false) }
    var pendingAssignmentId by remember { mutableStateOf<String?>(null) }
    var pendingAssignmentApplicationId by remember { mutableStateOf<Long?>(null) }
    var pendingAssigneeId by remember { mutableStateOf<Long?>(null) }
    /** Кого выбрали без связи: в карточке видно и до отправки. */
    var pendingAssigneeName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingAssigneeId, pendingAssignmentApplicationId, foremanSelected?.id) {
        val id = pendingAssigneeId; val card = foremanSelected
        pendingAssigneeName = if (id == null || card == null || pendingAssignmentApplicationId != card.id) null else foremanAssignees.firstOrNull { it.id == id }?.name
            ?: staffProfileKey?.let { key -> card.departmentId?.let { service -> withContext(Dispatchers.IO) { offlineRepository.staffLists.assignees(key, service) } } }?.firstOrNull { it.id == id }?.name
    }
    var selectedAssignmentState by remember { mutableStateOf("ACTIVE") }
    var area by remember { mutableStateOf(StaffArea.HOME) }
    var syncSheetOpen by remember { mutableStateOf(false) }
    var signOutAsked by remember { mutableStateOf(false) }
    // Какая очередь сейчас на экране (подразделение:фильтр): сохранённую подставляем только при смене.
    // Сколько заявок в очереди всего, если на телефон пришли не все.
    var foremanCutFrom by remember { mutableStateOf<Int?>(null) }
    var foremanListScope by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loginTotpRequired by remember { mutableStateOf(false) }
    var loginTotpChallenge by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeOperationId by remember { mutableStateOf<String?>(null) }
    var profileKey by remember { mutableStateOf(vault.readProfileKey()) }
    var offlineMode by remember { mutableStateOf(false) }
    // Ядро не отвечает: на экране прежние данные, и человек должен это видеть, даже когда интернет есть.
    var listStale by remember { mutableStateOf(false) }
    /** Когда загружены заявки на экране; null — их ещё нет. */
    var dataAt by remember { mutableStateOf<Long?>(null) }
    /** Ядро ответило, но работать не даёт: вход не подтверждён. Это его слова, а не «сервер не отвечает». */
    var signInProblem by remember { mutableStateOf<String?>(null) }
    val missedUpdates = remember { MissedUpdates { listStale = it; if (!it) signInProblem = null } }
    /** Отказ во входе значит, что ядро отвечает: «Нет сети» снимаем, а список перечитаем, когда вход подтвердят. */
    fun noteSignIn(problem: String?) { signInProblem = problem; if (problem != null) { offlineMode = false; missedUpdates.missed() } }
    fun noteRefusal(failure: Exception) = noteSignIn(signInClosedText(failure))
    val quietRefresh = remember { QuietRefresh() }
    var newAlarms by remember { mutableStateOf<List<WorkerApplication>>(emptyList()) }
    /** Номер открытой заявки, по которой авария началась уже при открытой карточке. */
    var alarmInOpenCard by remember { mutableStateOf<Long?>(null) }
    // Everything not yet confirmed by Core for this worker profile: the network chip and per-card «не отправлено».
    val pendingSummary by remember(profileKey) {
        profileKey?.let { offlineRepository.observePendingSummary(it) } ?: kotlinx.coroutines.flow.flowOf(ru.urbelyx.staff.offline.PendingSummary.Empty)
    }.collectAsState(ru.urbelyx.staff.offline.PendingSummary.Empty)
    var cachedDraft by remember { mutableStateOf<WorkerDraftEntity?>(null) }
    var queuedOperations by remember { mutableStateOf<List<WorkerOutboxEntity>>(emptyList()) }
    // Сколько раз действия работника дошли до ядра, пока приложение открыто: повод обновить список.
    var deliveredInBackground by remember { mutableStateOf(0) }
    var attachmentCount by remember { mutableStateOf(0) }
    var failedPhotos by remember { mutableStateOf(0) }
    /** Снимки, которые уйдут со следующим отчётом. */
    var readyPhotos by remember { mutableStateOf(0) }
    var photoProblem by remember { mutableStateOf<String?>(null) }
    var storingPhotos by remember { mutableStateOf(false) }
    // Отчёты с телефона, которые сервер сохранил и ждёт по ним подтверждения или решения (договор 0.38.0).
    val reports = remember(baseUrl, appVersionName) { ReportsState(runCatching { ru.urbelyx.staff.network.TaskReportsApi(baseUrl, appVersionName, handleAppUpdate) }.getOrNull()).apply {
        sentReport = { number -> queuedOperations.filter { it.applicationId == number && it.kind == "COMPLETE" && it.state == "ACKED" }.maxByOrNull { it.createdAt }
            ?.let { ru.urbelyx.staff.offline.QueuedReport.decode(it.payload)?.id } }
    } }
    // Сигналы ядра (договор 0.37.0): кому сообщили, кто принял. Правила и сроки — в ядре.
    val signals = remember(baseUrl, appVersionName) { SignalsState(runCatching { ru.urbelyx.staff.network.SignalsApi(baseUrl, appVersionName, handleAppUpdate) }.getOrNull()) }
    suspend fun restoreCachedAssignments(key: String) {
        val cached = withContext(Dispatchers.IO) { offlineRepository.cachedApplications(key) }
        val freshCutoff = System.currentTimeMillis() - WorkerOfflineRepository.CACHE_ACTIVE_TTL_MILLIS
        val active = cached.filter { it.assignmentState == "ACTIVE" && it.cachedAt >= freshCutoff }
        val (stale, gone) = (cached - active.toSet()).partition { it.assignmentState == "ACTIVE" }
        val unsent = if (gone.isEmpty()) emptySet() else withContext(Dispatchers.IO) { offlineRepository.unsentWork(key) }
        applications = active.map { offlineRepository.withWait(it) }
        dataAt = active.minOfOrNull { it.cachedAt }
        staleApplications = stale.map { it.toApplication() }
        goneApplications = gone.filter { it.applicationId in unsent }.map { it.toApplication() }
    }
    /** Открытая карточка исполнителя целиком: названные опасности стоят не в самой заявке, одной её мало. Набранный отчёт остаётся. */
    suspend fun rereadWorkerCard(id: Long) {
        val activeApi = api ?: return
        val activeToken = token ?: return
        val whole = try { withContext(Dispatchers.IO) { activeApi.application(activeToken, id) } }
            catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { return }
        if (token != activeToken) return
        profileKey?.let { key -> withContext(Dispatchers.IO) { offlineRepository.saveApplication(key, whole.application) }; restoreCachedAssignments(key) }
        if (selected?.application?.id == id) { selected = whole; cardAt = System.currentTimeMillis() }
    }
    suspend fun refreshList() {
        val activeApi = api ?: throw IllegalArgumentException(appContext.getString(R.string.staff_no_server_profile))
        val activeToken = token ?: throw IllegalStateException(appContext.getString(R.string.staff_error_session))
        quietRefresh.outdated()
        val fresh = withContext(Dispatchers.IO) { activeApi.applications(activeToken) }
        applications = fresh; dataAt = System.currentTimeMillis()
        offers.refresh(activeApi, activeToken)
        profileKey?.let { key ->
            withContext(Dispatchers.IO) { offlineRepository.saveApplications(key, fresh) }
            restoreCachedAssignments(key)
        }
        offlineMode = false
        missedUpdates.loaded()
        reports.refresh(activeToken, staff = false)
        val key = profileKey
        val login = session?.login
        if (key != null && login != null && withContext(Dispatchers.IO) { offlineRepository.syncableCount(key) } > 0) {
            // Список только что пришёл с сервера — связь есть. Очередь, ждущая паузу после прошлых неудач
            // (подвал, завершённая сессия до повторного входа), уходит сразу, а не через минуты.
            withContext(Dispatchers.IO) { runCatching { WorkerOutboxSyncWorker.sendNow(appContext, key, login) } }
        }
    }
    /** Только предложения: пришло уведомление или ответ на предложение не прошёл. */
    suspend fun refreshOffers() {
        quietRefresh.outdated()
        if (session != null && staffSession == null) offers.refresh(api ?: return, token ?: return)
    }
    suspend fun refreshWorkers() {
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        workersList = withContext(Dispatchers.IO) { activeApi.workers(activeToken, workersDepartmentId) }
        if (workerSpecialties.isEmpty()) workerSpecialties = runCatching { withContext(Dispatchers.IO) { activeApi.workerSpecialties(activeToken) } }.getOrDefault(emptyList())
        error = null
    }
    /** Связь есть: отчёты мастера о своей работе уходят сразу, не дожидаясь паузы после прошлых неудач. */
    suspend fun sendOwnWork() {
        val key = ownWorkKey ?: return
        val login = staffSession?.login ?: return
        withContext(Dispatchers.IO) { runCatching { if (offlineRepository.syncableCount(key) > 0) WorkerOutboxSyncWorker.sendNow(appContext, key, login) } }
    }
    /** Главный экран сотрудника: очередь заявок, а у кого заявок по правам нет — «Исполнители». */
    suspend fun refreshForemanList() {
        val activeApi = staffApi ?: throw IllegalArgumentException(appContext.getString(R.string.staff_no_server_profile))
        val activeToken = token ?: throw IllegalStateException(appContext.getString(R.string.staff_error_session))
        if (workersAreHome(staffSession)) {
            foremanApplications = emptyList(); foremanCounts = emptyMap(); handoverInbox = emptyList()
            foremanDepartments = withContext(Dispatchers.IO) { activeApi.departments(activeToken) }
            refreshWorkers()
            offlineMode = false
            missedUpdates.loaded()
            return
        }
        val cacheKey = staffProfileKey
        // Сначала — сохранённое на телефоне: экран сразу с данными, свежие подтягиваются следом (тонкая полоска под шапкой).
        if (cacheKey != null) {
            val cachedDepartments = if (foremanDepartments.isEmpty()) withContext(Dispatchers.IO) { offlineRepository.staffLists.departments(cacheKey) }.orEmpty() else foremanDepartments
            if (foremanDepartments.isEmpty() && cachedDepartments.isNotEmpty()) foremanDepartments = cachedDepartments
            val cachedDepartmentId = foremanDepartmentId ?: queueDepartment(null, staffSession, cachedDepartments)
            // Только когда на экране пусто или открыта другая очередь: свежий список сохранённым не перебиваем.
            val wantedScope = "$cachedDepartmentId:$queueFilter"
            if (cachedDepartmentId != null && (foremanApplications.isEmpty() || foremanListScope != wantedScope)) {
                withContext(Dispatchers.IO) { offlineRepository.staffLists.queue(cacheKey, cachedDepartmentId, queueFilter) }?.let { cached ->
                    if (foremanDepartmentId == null) foremanDepartmentId = cachedDepartmentId
                    foremanApplications = cached.items; foremanListScope = wantedScope; foremanCutFrom = cached.cutFrom
                    dataAt = withContext(Dispatchers.IO) { offlineRepository.staffLists.queueSavedAt(cacheKey, cachedDepartmentId, queueFilter) }
                } ?: run {
                    // Эту вкладку или службу раньше не открывали. Прежние заявки под новой подписью читались бы как её собственные.
                    foremanApplications = emptyList(); foremanListScope = null; foremanCutFrom = null
                }
            }
        }
        staffSession = withContext(Dispatchers.IO) { activeApi.me(activeToken) }
        val fetched = withContext(Dispatchers.IO) { activeApi.departments(activeToken) }
        foremanDepartments = fetched
        val departmentId = queueDepartment(foremanDepartmentId, staffSession, fetched)
            ?: throw IllegalStateException(appContext.getString(R.string.staff_no_department_access))
        foremanDepartmentId = departmentId
        val filter = queueFilter
        val queue = withContext(Dispatchers.IO) { activeApi.wholeQueue(activeToken, departmentId, filter) }
        // Пока грузили, выбрали другую службу или вкладку: её загрузка уже идёт, этот ответ под её подписью показывать нельзя.
        if (token != activeToken || foremanDepartmentId != departmentId || queueFilter != filter) return
        foremanApplications = queue.items; foremanCutFrom = queue.cutFrom; dataAt = System.currentTimeMillis()
        foremanListScope = "$departmentId:$filter"
        // Числа всех вкладок — отдельно от списка и все 4 запроса разом: обновление списка и открытие карточки их не ждут,
        // сбой чисел очередь не ломает. Пришли для другого участка или после выхода — не показываем.
        if (staffSession?.capabilities?.contains("queue.read") == true) {
            foremanCountsJob?.cancel()
            foremanCountsJob = scope.launch {
                // Одним запросом /tasks/counts; ядро старее 0.27.0 — по запросу на вкладку, все разом.
                val counts = runCatching {
                    withContext(Dispatchers.IO) { activeApi.queueCountsAtOnce(activeToken, departmentId) } ?: coroutineScope {
                        activeApi.queueFilters.map { f -> async(Dispatchers.IO) { f to activeApi.queueCount(activeToken, departmentId, f) } }.awaitAll()
                            .mapNotNull { (f, n) -> n?.let { f to it } }.toMap()
                    }
                }.getOrNull() ?: return@launch
                if (token == activeToken && foremanDepartmentId == departmentId) foremanCounts = counts
            }
        }
        cacheKey?.let { key -> runCatching { withContext(Dispatchers.IO) {
            offlineRepository.staffLists.saveDepartments(key, fetched)
            offlineRepository.staffLists.saveQueue(key, departmentId, filter, queue)
            offlineRepository.staffLists.saveOwnCards(key, queue.items.filter { canWorkOn(it, staffSession) })
        } } }
        sendOwnWork()
        // Список людей нужен начальнику и без связи, даже если он сегодня никого не назначал. Раз в час, экран его не ждёт.
        if (departmentId != ru.urbelyx.staff.network.ALL_SERVICES && staffSession?.capabilitiesIn(departmentId)?.contains("application.update") == true) cacheKey?.let { key -> scope.launch {
            withContext(Dispatchers.IO) { runCatching {
                if (offlineRepository.staffLists.assigneesOutdated(key, departmentId)) offlineRepository.staffLists.saveAssignees(key, departmentId, activeApi.assignees(activeToken, departmentId))
            } }
        } }
        // Справочники форм «Новая заявка» и «Передать другой службе» — тоже заранее: без связи их уже не загрузить.
        cacheKey?.let { key -> val rights = staffSession?.capabilities.orEmpty(); scope.launch { withContext(Dispatchers.IO) {
            val lists = offlineRepository.staffLists
            runCatching { if (CREATE_CAPABILITY in rights && lists.newTaskOptionsOutdated(key)) lists.saveNewTaskOptions(key, activeApi.newTaskOptions(activeToken)) }
            runCatching { if ("application.handover" in rights && lists.servicesOutdated(key, "handover")) lists.saveServices(key, "handover", activeApi.handoverServices(activeToken)) }
        } } }
        staffProfileKey?.let { key -> pendingReviewOperations = withContext(Dispatchers.IO) { offlineRepository.pendingCompletionReviews(key) } }
        // Подсказки — дополнение к очереди: их сбой очередь не ломает.
        aiSuggestions = if (staffSession?.hasModule("ai") == true) runCatching { withContext(Dispatchers.IO) { activeApi.aiSuggestions(activeToken) } }.getOrDefault(aiSuggestions) else emptyList()
        reports.refresh(activeToken, staff = true)
        // Передачи между службами — тоже дополнение: их сбой оставляет прежний список.
        handoverInbox = if (staffSession?.capabilities?.contains("queue.read") == true) runCatching { withContext(Dispatchers.IO) { activeApi.openHandovers(activeToken).filter { it.forMe } } }.getOrDefault(handoverInbox) else emptyList()
        error = null
        offlineMode = false
        missedUpdates.loaded()
    }
    /** Вход закончился: на телефоне не остаётся ни карточек, ни телефонов жителей. Неотправленное ждёт следующего входа этого человека. */
    suspend fun forgetSignedOut() {
        ru.urbelyx.staff.offline.WorkNotices.clear(appContext)
        ownWorkKey = null; dataAt = null; correctingOwn = null
        withContext(Dispatchers.IO) { runCatching { offlineRepository.forgetSignedOut() } }
    }
    fun applyUnauthorized(failure: Exception) {
        // Работу прервали (экран сменился, начали новый запрос): это не отказ, показывать человеку нечего.
        if (failure is CancellationException) throw failure
        if (failure is WorkerApiException && failure.status == 401) {
            scope.launch { forgetSignedOut() }
            vault.clear(); token = null; session = null; staffSession = null; applications = emptyList(); foremanApplications = emptyList(); foremanCounts = emptyMap(); handoverInbox = emptyList(); handoverNotice = null;
            foremanSelected = null; selected = null; area = StaffArea.HOME; sectionState.close(); panel.clear()
            notice = null; error = appContext.getString(R.string.staff_error_session)
        } else {
            // Не ответ ядра и не связь, значит, сбой в самом приложении: в журнал телефона идёт место, без текста и данных.
            if (failure !is WorkerApiException && failure !is IOException)
                android.util.Log.w("StaffAction", failure.javaClass.name + failure.stackTrace.take(12).joinToString("") { "\n  at $it" })
            // Телефон ещё не подтверждён или нужен код: «нет права» сбило бы с толку, у ядра готовое объяснение.
            noteRefusal(failure)
            error = signInProblem
                ?: StaffLanguage.error(appContext, (failure as? WorkerApiException)?.status, failure)
            // Сотруднику нет связи видно и на значке; вернётся — экран обновится сам, как у работника (catchUp).
            if (lostConnection(failure, staff = staffSession != null)) offlineMode = true
            if (coreUnavailable(failure)) missedUpdates.missed(error)
        }
    }
    /** Что по этой заявке ещё ждёт отправки: назначение и решение по отчёту. */
    suspend fun loadPendingOf(profileKey: String, applicationId: Long) {
        pendingReview = withContext(Dispatchers.IO) { offlineRepository.pendingCompletionReview(profileKey, applicationId) }
        val pendingAssignment = withContext(Dispatchers.IO) { offlineRepository.pendingStaffAssignment(profileKey, applicationId) }
            ?.takeUnless { ru.urbelyx.staff.offline.PendingSummary.isRemovable(it.error) }
        pendingAssignmentId = pendingAssignment?.operationId
        pendingAssignmentApplicationId = pendingAssignment?.applicationId
        pendingAssigneeId = pendingAssignment?.assigneeUserId
    }
    /** Карточка с сервера; сразу сохраняется на телефон. [quiet] — обновление само по себе: закрытую за это время карточку не открываем. */
    suspend fun loadStaffApplication(applicationId: Long, quiet: Boolean = false) {
        val activeApi = staffApi ?: throw IllegalStateException(appContext.getString(R.string.staff_no_server_profile))
        val activeToken = token ?: throw IllegalStateException(appContext.getString(R.string.staff_error_session))
        fun left() = quiet && foremanSelected?.id != applicationId || token != activeToken
        val profile = withContext(Dispatchers.IO) { activeApi.me(activeToken) }
        val fresh = withContext(Dispatchers.IO) { activeApi.application(activeToken, applicationId) }
        if (left()) return
        staffSession = profile
        val another = foremanSelected?.id != applicationId
        foremanSelected = fresh; cardAt = System.currentTimeMillis()
        if (another) { reviewHistory = emptyList(); reviewReports = emptyList(); reviewPhotos = emptyMap(); cardAiSuggestions = emptyList(); cardWhole = false }
        val suggestions = if (profile.hasModule("ai")) runCatching { withContext(Dispatchers.IO) { activeApi.aiApplicationSuggestions(activeToken, applicationId) } }.getOrDefault(emptyList()) else emptyList()
        if (foremanSelected?.id == applicationId) cardAiSuggestions = suggestions
        var history = emptyList<StaffHistoryEvent>()
        var completed = emptyList<StaffCompletionReport>()
        if (profile.capabilities.contains("application.history.read")) {
            history = withContext(Dispatchers.IO) { activeApi.history(activeToken, applicationId) }
            completed = withContext(Dispatchers.IO) { activeApi.completionReports(activeToken, applicationId) }
        }
        if (token != activeToken) return
        val profileKey = staffProfileKey ?: offlineRepository.staffProfileKey(baseUrl, profile.id).also { staffProfileKey = it }
        val mine = fresh.assigneeUserId == profile.id
        withContext(Dispatchers.IO) { runCatching {
            offlineRepository.staffLists.saveCard(profileKey, fresh, completed, history, mine)
            if (!mine) ownWorkKey?.let { offlineRepository.ownWorkGone(it, applicationId) }
        } }
        if (foremanSelected?.id != applicationId) return
        reviewHistory = history; reviewReports = completed; cardWhole = true
        loadPendingOf(profileKey, applicationId)
    }
    /**
     * Без связи — то, что телефон помнит об этой заявке: открытая карточка, сохранённая карточка или строка списка, что новее.
     * Решение уйдёт с версией, которую человек видит: заявку, изменённую за это время, оно не перезапишет. false — показать нечего.
     */
    suspend fun openSavedApplication(applicationId: Long): Boolean {
        val profileKey = staffProfileKey ?: return false
        val saved = withContext(Dispatchers.IO) { offlineRepository.staffLists.card(profileKey, applicationId) }
        val opened = foremanSelected?.takeIf { it.id == applicationId }?.let { StaffCard(it, reviewReports, reviewHistory, cardWhole, cardAt) }
        val row = foremanApplications.firstOrNull { it.id == applicationId }?.let { StaffCard(it, savedAt = dataAt ?: 0) }
        val known = newestCard(opened, saved, row) ?: return false
        if (opened == null) { reviewPhotos = emptyMap(); cardAiSuggestions = emptyList() }
        foremanSelected = known.application; reviewReports = known.reports; reviewHistory = known.history
        cardWhole = known.whole; cardAt = known.savedAt
        loadPendingOf(profileKey, applicationId)
        return true
    }
    suspend fun openStaffApplication(applicationId: Long) {
        // Связи уже нет: сохранённое показываем сразу, а не после долгого ожидания. Вдруг она вернулась — карточка обновится сама.
        if (offlineMode && openSavedApplication(applicationId)) {
            scope.launch { try { loadStaffApplication(applicationId, quiet = true) } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
                if (failure is WorkerApiException && failure.status == 401) applyUnauthorized(failure)
            } }
            return
        }
        try { loadStaffApplication(applicationId) } catch (failure: Exception) {
            if (failure is WorkerApiException && failure.status in setOf(403, 404)) staffProfileKey?.let { key -> withContext(Dispatchers.IO) { offlineRepository.staffLists.dropCard(key, applicationId) } }
            if (!coreUnavailable(failure) || !openSavedApplication(applicationId)) throw failure
            if (lostConnection(failure, staff = true)) offlineMode = true
            missedUpdates.missed()
        }
    }
    /** Связь вернулась или своё отправилось: открытая карточка не должна оставаться прежней. */
    suspend fun refreshOpenCard() {
        val number = foremanSelected?.id ?: return
        try { loadStaffApplication(number, quiet = true) } catch (failure: WorkerApiException) {
            if (failure.status !in setOf(403, 404) || foremanSelected?.id != number) throw failure
            staffProfileKey?.let { key -> withContext(Dispatchers.IO) { offlineRepository.staffLists.dropCard(key, number) } }
            ownWorkKey?.let { key -> withContext(Dispatchers.IO) { offlineRepository.ownWorkGone(key, number) } }
            foremanSelected = null; foremanAssigneePickerOpen = false
            error = "Заявка №$number вам больше не видна: её передали. Набранный отчёт сохранён на телефоне."
        }
    }
    /**
     * Кому можно отдать открытую заявку: людям её собственной службы, а не той, что выбрана в очереди (заявку открывают
     * и из сигнала, и из уведомления). Прежний список сразу убираем, а ответ для уже закрытой заявки не показываем.
     */
    suspend fun loadAssignees() {
        val application = foremanSelected ?: return
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        foremanAssignees = emptyList()
        val departmentId = assigneesDepartment(application, foremanDepartmentId) ?: return
        val people = try {
            withContext(Dispatchers.IO) { activeApi.assignees(activeToken, departmentId).also { fresh -> staffProfileKey?.let { runCatching { offlineRepository.staffLists.saveAssignees(it, departmentId, fresh) } } } }
        } catch (failure: Exception) {
            // Без связи выбирают из последнего списка: может ли человек взять заявку сейчас, при отправке проверит ядро.
            if (!coreUnavailable(failure)) throw failure
            staffProfileKey?.let { withContext(Dispatchers.IO) { offlineRepository.staffLists.assignees(it, departmentId) } } ?: throw failure
        }
        if (foremanSelected?.id == application.id) foremanAssignees = people
    }
    fun reloadAssignees() {
        foremanAssignees = emptyList(); loading = true; error = null
        scope.launch { try { loadAssignees() } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false } }
    }
    /** Offline by default: staff commands left on the phone are sent in the background when the network is back. */
    fun scheduleStaffSync() {
        val profile = staffSession ?: return
        val key = staffProfileKey ?: return
        ru.urbelyx.staff.offline.StaffCommandSyncWorker.enqueue(appContext, key, profile.id, appVersionName)
        scope.launch { sendOwnWork() }
    }
    /** Отправить ждущее сразу, а не после паузы, которую очередь выжидает после неудачных попыток (ManualSync.kt). */
    fun sendWaiting() {
        val staffKey = staffProfileKey; val staffId = staffSession?.id; val workerKey = profileKey; val login = session?.login
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (staffId != null) {
                    staffKey?.let { ru.urbelyx.staff.offline.StaffCommandSyncWorker.sendNow(appContext, it, staffId, appVersionName) }
                    sendOwnWork()
                }
                else if (workerKey != null && login != null) WorkerOutboxSyncWorker.sendNow(appContext, workerKey, login)
            }
        }
    }
    /** «Убрать» в шторке очереди. Открытая карточка тоже забывает отказанное действие, иначе предложила бы повторить его. */
    suspend fun removePending(operationId: String) {
        val staffKey = staffProfileKey?.takeIf { staffSession != null }
        if (staffKey == null) { withContext(Dispatchers.IO) { offlineRepository.removeRefused(operationId) }; return }
        if (!withContext(Dispatchers.IO) { offlineRepository.removeRefusedStaff(staffKey, operationId) }) {
            // Строка из очереди своей работы мастера.
            withContext(Dispatchers.IO) { offlineRepository.removeRefused(operationId) }
            return
        }
        if (pendingAssignmentId == operationId) { pendingAssignmentId = null; pendingAssignmentApplicationId = null; pendingAssigneeId = null }
        if (pendingReview?.operationId == operationId) pendingReview = null
        pendingReviewOperations = pendingReviewOperations.filterNot { it.operationId == operationId }
    }
    /** Новая заявка из шторки очереди: давно набранную отправить, отклонённую вернуть в форму. */
    fun actOnPending(item: ru.urbelyx.staff.offline.PendingItem) {
        val key = staffProfileKey ?: return
        val person = staffSession?.id?.toString() ?: return
        scope.launch {
            if (item.held) { withContext(Dispatchers.IO) { offlineRepository.confirmNewTask(item.operationId) }; scheduleStaffSync(); return@launch }
            syncSheetOpen = false
            if (!newTask.canTakeBack(person)) { handoverNotice = "Сначала отправьте или уберите уже начатую заявку."; return@launch }
            val saved = withContext(Dispatchers.IO) { offlineRepository.takeBackNewTask(key, item.operationId) } ?: return@launch
            workersOpen = false; workerCard = null; foremanSelected = null; sectionState.close(); panel.close(); signals.close(); error = null; notice = null
            newTask.takeBack(person, saved.draft, item.problem, typedAt = saved.typedAt ?: item.createdAt)
        }
    }
    suspend fun executeReview(operation: PendingCompletionReviewEntity) {
        val activeApi = staffApi ?: throw IllegalStateException(appContext.getString(R.string.staff_no_server_profile))
        val activeToken = token ?: throw IllegalStateException(appContext.getString(R.string.staff_error_session))
        busy = true; error = null; notice = null
        pendingReview = operation
        try {
            val updated = withContext(Dispatchers.IO) {
                activeApi.reviewCompletion(activeToken, operation.applicationId, operation.reportId, operation.decision, operation.note, operation.operationId,
                    offlineRepository.seenVersion(operation.operationId))
            }
            foremanSelected = updated.copy(dangerEnds = foremanSelected?.takeIf { it.id == updated.id }?.dangerEnds.orEmpty())
            withContext(Dispatchers.IO) { offlineRepository.confirmCompletionReview(operation) }
            pendingReview = null; pendingReviewOperations = pendingReviewOperations.filterNot { it.operationId == operation.operationId }
            refreshForemanList()
            openStaffApplication(updated.id)
            notice = appContext.getString(if (operation.decision == "accept") R.string.staff_report_accepted_notice else R.string.staff_report_returned_notice)
        } catch (failure: Exception) {
            if (failure is WorkerApiException && failure.status == 401) applyUnauthorized(failure)
            else if (answerUnknown(failure)) {
                // Нет связи или ядро сбоит: решение ждёт в очереди и уходит само с тем же ключом.
                withContext(Dispatchers.IO) { offlineRepository.resetCompletionReviewError(operation) }
                scheduleStaffSync()
                notice = appContext.getString(R.string.staff_saved_offline_will_send)
            }
            else if (failure is WorkerApiException && failure.status == 409) {
                try {
                    // Решение относилось к прежней карточке. Оно не выполнено и повторять его нельзя: человек решает заново по свежим данным.
                    withContext(Dispatchers.IO) { offlineRepository.confirmCompletionReview(operation) }
                    pendingReview = null
                    pendingReviewOperations = pendingReviewOperations.filterNot { it.operationId == operation.operationId }
                    openStaffApplication(operation.applicationId)
                    if (foremanSelected?.status != "awaiting_review") notice = appContext.getString(R.string.staff_application_changed) + heard(failure)
                    else error = appContext.getString(R.string.staff_report_changed) + heard(failure)
                } catch (refreshFailure: Exception) { error = StaffLanguage.error(appContext, (refreshFailure as? WorkerApiException)?.status, refreshFailure) }
            } else if (failure is WorkerApiException && failure.signInClosed) {
                // Закрыт вход, а не это решение: оно ждёт в очереди и уйдёт, когда вход подтвердят.
                scheduleStaffSync()
                error = failure.message
            } else {
                withContext(Dispatchers.IO) {
                    // Ядро ответило отказом: в очереди стоит причина, и строку можно убрать. Без понятного ответа решение уйдёт ещё раз.
                    offlineRepository.failCompletionReview(operation, (failure as? WorkerApiException)?.takeIf { it.status in 400..499 }
                        ?.let { "Не выполнено. ${it.message}" } ?: ru.urbelyx.staff.offline.PendingSummary.REVIEW_FAILED)
                }
                pendingReviewOperations = withContext(Dispatchers.IO) { offlineRepository.pendingCompletionReviews(operation.profileKey) }
                error = if (failure is WorkerApiException && failure.status == 403) appContext.getString(R.string.staff_sync_access_ended)
                    else StaffLanguage.error(appContext, (failure as? WorkerApiException)?.status, failure, resultMayBeUnknown = true)
            }
        } finally { busy = false }
    }
    /**
     * «Да / Нет» по подсказке ИИ. Ответ сначала сохраняется на телефоне (работа без сети), потом отправляется сразу;
     * без связи его отправит фоновая очередь команд. «Устарела» и «уже решено» — нормальные исходы.
     */
    suspend fun decideAiSuggestion(suggestion: ru.urbelyx.staff.network.AiSuggestion, accept: Boolean) {
        if (busy) return
        val profile = staffSession ?: return
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        busy = true; error = null; notice = null
        try {
            val key = staffProfileKey ?: offlineRepository.staffProfileKey(baseUrl, profile.id).also { staffProfileKey = it }
            val queued = withContext(Dispatchers.IO) { offlineRepository.queueAiDecision(key, suggestion.id, suggestion.applicationId, accept) }
            try {
                val status = withContext(Dispatchers.IO) { activeApi.decideAiSuggestion(activeToken, suggestion.id, queued.accept) }
                withContext(Dispatchers.IO) { offlineRepository.clearAiDecision(queued) }
                notice = aiDecisionNotice(status, queued.accept)
            } catch (failure: WorkerApiException) {
                if (failure.status == 401) throw failure
                if (failure.signInClosed) { scheduleStaffSync(); error = failure.message; return }
                if (failure.status == 426 || failure.status >= 500) { scheduleStaffSync(); notice = appContext.getString(R.string.staff_saved_offline_will_send); return }
                withContext(Dispatchers.IO) { offlineRepository.clearAiDecision(queued) }
                notice = if (failure.status == 409) "Подсказку уже решил другой сотрудник." else StaffLanguage.error(appContext, failure.status, failure)
            } catch (_: IOException) {
                scheduleStaffSync(); notice = appContext.getString(R.string.staff_saved_offline_will_send); return
            }
            aiSuggestions = aiSuggestions.filterNot { it.id == suggestion.id }
            cardAiSuggestions = cardAiSuggestions.filterNot { it.id == suggestion.id }
            // «Да» могло поменять тему заявки: показать её такой, какой её теперь видит Core.
            foremanSelected?.takeIf { it.id == suggestion.applicationId }?.let { opened ->
                foremanSelected = runCatching { withContext(Dispatchers.IO) { activeApi.application(activeToken, opened.id) } }.getOrDefault(opened)
            }
        } catch (failure: Exception) { applyUnauthorized(failure) } finally { busy = false }
    }
    /** Справочник для формы: свежий со связью, без неё последний загруженный. */
    suspend fun <T : Any> cachedOffline(load: () -> T, save: suspend T.(String) -> Unit, saved: suspend (String) -> T?): T {
        val key = staffProfileKey
        return try { load().also { if (key != null) runCatching { it.save(key) } } } catch (failure: IOException) { key?.let { saved(it) } ?: throw failure }
    }
    val staffLists = offlineRepository.staffLists
    // Ключи операций «без выезда» / «ответить жителю»: при повторе после обрыва связи уходит тот же ключ,
    // и сервер не выполнит действие второй раз. Ключ живёт в памяти, пока не пришёл точный ответ сервера.
    val cardActionKeys = remember { mutableMapOf<String, String>() }
    /** [saved] — это же действие для очереди телефона: без связи оно уйдёт само с тем же ключом. Без него действие только при связи. */
    fun runCardAction(kind: String, payload: String, saved: SavedCardAction? = null, call: suspend (StaffMobileApi, String, Long, String) -> String) {
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        val application = foremanSelected ?: return
        if (busy) return
        val slot = "$kind:${application.id}:$payload"
        val key = cardActionKeys.getOrPut(slot) { java.util.UUID.randomUUID().toString() }
        scope.launch {
            busy = true; error = null; notice = null
            suspend fun keep(action: SavedCardAction) {
                val profile = staffProfileKey ?: offlineRepository.staffProfileKey(baseUrl, staffSession!!.id).also { staffProfileKey = it }
                withContext(Dispatchers.IO) { offlineRepository.queueStaffCommand(profile, action.method, "/tasks/${application.id}/${action.path}", action.body.toString(), action.label, key) }
                cardActionKeys.remove(slot)
                scheduleStaffSync()
                notice = appContext.getString(R.string.staff_saved_offline_will_send)
            }
            try {
                if (saved != null && offlineMode) { keep(saved); return@launch }
                notice = call(activeApi, activeToken, application.id, key)
                cardActionKeys.remove(slot)
                foremanSelected = runCatching { withContext(Dispatchers.IO) { activeApi.application(activeToken, application.id) } }.getOrDefault(foremanSelected)
                // Слова действия подняли тревогу («Отложить» с опасностью в пояснении): сигнал нужен сразу, а не с очередным обновлением.
                foremanSelected?.takeIf { it.id == application.id && StaffPriority.isEmergency(it.priority) != signals.alarmOfTask }?.let { signals.loadTask(activeToken, it.id) }
                runCatching { refreshForemanList() }
            } catch (failure: WorkerApiException) {
                // Ядро не ответило по существу: действие ждёт в очереди, а не пропадает вместе с экраном.
                if (saved != null && answerUnknown(failure)) { keep(saved); return@launch }
                if (failure.status in 400..499 && failure.status != 401 && failure.status != 429) cardActionKeys.remove(slot)
                // Заявка уже не та, что на экране (например, работу начали): показываем свежую, лишние кнопки уйдут.
                val fresh = if (failure.status == 409) runCatching { withContext(Dispatchers.IO) { activeApi.application(activeToken, application.id) } }.getOrNull() else null
                if (fresh != null) foremanSelected = fresh
                // Слова отказа подняли тревогу: показываем её сразу, не дожидаясь очередного обновления.
                if (failure.dangerHeard && foremanSelected?.id == application.id) signals.loadTask(activeToken, application.id)
                if (failure.status == 401) applyUnauthorized(failure) else error = cardRefusal(failure, reread = fresh != null)
            } catch (_: IOException) {
                if (saved != null) keep(saved) else error = "Нет связи. Повторите, когда появится интернет: действие не выполнится дважды."
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                applyUnauthorized(failure)
            } finally { busy = false }
        }
    }
    /**
     * Ответ на передачу: из списка на главном экране или из карточки. Только при связи — решает ядро, и пока ответ
     * лежал бы на телефоне, срок вышел бы у другой службы. Ключ операции прежний при повторе после обрыва.
     */
    fun runHandover(item: ru.urbelyx.staff.network.StaffHandover, kind: String, payload: String, done: String, call: (StaffMobileApi, String, String) -> Unit) {
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        if (busy) return
        val slot = "handover-$kind:${item.id}:$payload"
        val key = cardActionKeys.getOrPut(slot) { java.util.UUID.randomUUID().toString() }
        val opened = foremanSelected
        scope.launch {
            busy = true; error = null; notice = null; handoverNotice = null
            var problem: String? = null
            try {
                withContext(Dispatchers.IO) { call(activeApi, activeToken, key) }
                cardActionKeys.remove(slot)
                if (opened == null) handoverNotice = done else notice = done
            } catch (failure: WorkerApiException) {
                if (failure.status in 400..499 && failure.status != 401 && failure.status != 429) cardActionKeys.remove(slot)
                if (failure.status == 401) { applyUnauthorized(failure); busy = false; return@launch }
                problem = failure.message
            } catch (_: IOException) {
                problem = "Нет связи. Повторите, когда появится интернет: действие не выполнится дважды."
            } catch (failure: Exception) {
                busy = false
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                applyUnauthorized(failure); return@launch
            }
            // И после отказа: на передачу мог уже ответить другой человек, карточка и список должны это показать.
            try {
                if (opened != null) foremanSelected = runCatching { withContext(Dispatchers.IO) { activeApi.application(activeToken, opened.id) } }.getOrDefault(foremanSelected)
                runCatching { refreshForemanList() }
                if (problem != null) error = problem
            } finally { busy = false }
        }
    }
    val handoverActions = HandoverActions(
        accept = { item -> runHandover(item, "accept", "", "Заявка №${item.number} теперь в вашей службе. Назначьте исполнителя.") { a, t, key -> a.acceptHandover(t, item.id, key) } },
        decline = { item, reason -> runHandover(item, "decline", reason, "Вы отказались от заявки №${item.number}. Решит диспетчер.") { a, t, key -> a.declineHandover(t, item.id, reason, key) } },
        withdraw = { item -> runHandover(item, "withdraw", "", "Просьба отозвана, заявка у вашей службы.") { a, t, key -> a.withdrawHandover(t, item.id, key) } },
        settle = { item, service, reason -> runHandover(item, "settle", "${service.id}:$reason", "Заявку №${item.number} делает ${service.title}.") { a, t, key -> a.settleHandover(t, item.id, service.id, reason, key) } },
        loadServices = { cachedOffline({ staffApi!!.handoverServices(token!!) }, { staffLists.saveServices(it, "handover", this) }) { staffLists.services(it, "handover") } },
    )
    // Сообщение стоит вверху списка: из прокрученного его не видно, и человек набрал бы сохранённую заявку второй раз.
    LaunchedEffect(handoverNotice) { if (handoverNotice != null) { queueListState.scrollToItem(0); delay(8_000); handoverNotice = null } }
    val cardHandover = rememberHandover(foremanSelected?.id, foremanSelected?.handover) { id -> token?.let { staffApi?.handoverOf(it, id) } }
    // Переписка с жителем: загружается вместе с карточкой и заново после ответа или «Прочитано».
    var residentTalkRefresh by remember { mutableStateOf(0) }
    val cardTalk = rememberResidentTalk(foremanSelected?.takeIf { it.residentReachable }?.id, residentTalkRefresh) { id ->
        token?.let { staffApi?.residentTalk(it, id) }
    }
    val openReport: (ru.urbelyx.staff.network.TaskReport) -> Unit = { report ->
        reports.show(report)
        scope.launch { token?.let { reports.load(it, report.id, ::applyUnauthorized) } }
    }
    val reportUser = staffSession?.login ?: session?.login.orEmpty()
    fun reportsSlot(title: String, list: List<ru.urbelyx.staff.network.TaskReport>): (@Composable () -> Unit)? =
        list.takeIf { it.isNotEmpty() }?.let { shown -> { ReportList(title, shown, reportUser, onOpen = openReport) } }
    /** Обновить список без участия человека и без крутилки. Не вышло — остаётся прежний экран, попробуем в следующий раз. */
    suspend fun catchUp() {
        val shown = error
        val wasOffline = offlineMode
        try {
            if (staffSession != null) {
                refreshForemanList()
                // Открытый экран мог не загрузиться из-за того же обрыва: догружаем и его.
                if (workersOpen && !workersAreHome(staffSession)) refreshWorkers()
            } else if (session != null) refreshList()
            // Сообщение о сбое связи больше не верно; любое другое человек ещё не прочитал.
            error = missedUpdates.messageAfterLoading(shown, wasOffline)
            if (staffSession != null) refreshOpenCard()
            if (wasOffline && staffSession != null && foremanAssignees.isEmpty()) loadAssignees()
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: WorkerApiException) { noteRefusal(failure); if (failure.status == 401) applyUnauthorized(failure)
        } catch (failure: Exception) { noteRefusal(failure) }
    }
    /**
     * Новую заявку работник видит, ничего не нажимая: назначенная авария не ждёт «Обновить». Открытую заявку с начатым отчётом
     * не трогаем, список перечитаем, когда её закроют. Очередь отправки здесь не подталкиваем: у неё свои паузы.
     */
    suspend fun refreshListQuietly() {
        val activeApi = api ?: return
        val activeToken = token ?: return
        // Заявка открыта: список под ней не трогаем, но о новой аварии говорим. Не узнали — скажем в следующий раз.
        val opened = selected?.application?.id
        if (session != null && staffSession == null && opened != null && !offlineMode) {
            val fresh = try { withContext(Dispatchers.IO) { activeApi.applications(activeToken) } }
                catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
            if (fresh != null && token == activeToken && selected?.application?.id == opened) {
                newAlarms = alarmsSince(applications, fresh, opened)
                // Авария началась, подтверждена или закончилась по самой открытой заявке.
                if (!busy && alarmChanged(selected?.application, fresh)) {
                    rereadWorkerCard(opened)
                    alarmInOpenCard = selected?.application?.takeIf { it.id == opened && StaffPriority.isEmergency(it.priority) }?.id
                }
            }
            return
        }
        try {
            quietRefresh.run(
                allowed = {
                    session != null && staffSession == null && token == activeToken && selected == null && reports.open == null &&
                        !busy && !loading && offers.busy == null && !offlineMode && !missedUpdates.pending
                },
                load = { withContext(Dispatchers.IO) { activeApi.applications(activeToken) to runCatching { activeApi.offers(activeToken) }.getOrNull() } },
            ) { (fresh, freshOffers) ->
                freshOffers?.let(offers::show)
                dataAt = System.currentTimeMillis()
                val key = profileKey
                if (key == null) applications = fresh
                else {
                    withContext(Dispatchers.IO) { offlineRepository.saveApplications(key, fresh) }
                    restoreCachedAssignments(key)
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            if (token != activeToken) return
            if (failure is WorkerApiException && failure.status == 401) { applyUnauthorized(failure); return }
            missedUpdates.missed(); noteRefusal(failure)
            if (failure is IOException) offlineMode = true
        }
    }
    var queueReadAt by remember(staffSession?.id) { mutableStateOf(0L) }
    /**
     * То же для начальника, мастера и диспетчера: новая заявка и чужое решение видны без «Обновить». Реже, чем у работника:
     * очередь всех служб большая. Кладём ответ только в тот список, который был на экране при запросе.
     */
    suspend fun refreshQueueQuietly() {
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        val departmentId = foremanDepartmentId ?: return
        val filter = queueFilter
        val before = foremanApplications
        if (android.os.SystemClock.elapsedRealtime() - queueReadAt < QUEUE_REFRESH_MS) return
        try {
            quietRefresh.run(
                allowed = {
                    staffSession != null && !workersAreHome(staffSession) && token == activeToken && area in setOf(StaffArea.HOME, StaffArea.WORK) &&
                        foremanSelected == null && !workersOpen && signals.tab == null && !sectionState.isOpen && reports.open == null &&
                        !newTask.shownTo(staffSession?.id?.toString()) && !busy && !loading && !offlineMode && !missedUpdates.pending &&
                        foremanDepartmentId == departmentId && queueFilter == filter && foremanListScope == "$departmentId:$filter" && foremanApplications === before
                },
                load = {
                    withContext(Dispatchers.IO) {
                        val counts = if (staffSession?.capabilities?.contains("queue.read") == true) runCatching { activeApi.queueCountsAtOnce(activeToken, departmentId) }.getOrNull() else null
                        activeApi.wholeQueue(activeToken, departmentId, filter) to counts
                    }
                },
            ) { (queue, counts) ->
                queueReadAt = android.os.SystemClock.elapsedRealtime()
                foremanApplications = queue.items; foremanCutFrom = queue.cutFrom
                counts?.let { foremanCounts = it }
                staffProfileKey?.let { key -> runCatching { withContext(Dispatchers.IO) { offlineRepository.staffLists.saveQueue(key, departmentId, filter, queue) } } }
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            if (token != activeToken) return
            if (failure is WorkerApiException && failure.status == 401) { applyUnauthorized(failure); return }
            missedUpdates.missed(); noteRefusal(failure)
            if (failure is IOException) offlineMode = true
        }
    }
    // Заявку или отчёт закрыли: пока они были открыты, список не обновлялся.
    val workerListShown = selected == null && reports.open == null
    LaunchedEffect(workerListShown) {
        // Человек возвращается на прежнее место, но новая авария важнее: она вверху списка, и список встаёт на неё.
        val toTop = newAlarms.isNotEmpty() || workerListState.firstVisibleItemIndex == 0
        newAlarms = emptyList(); alarmInOpenCard = null; quietRefresh.outdated()
        if (!workerListShown) return@LaunchedEffect
        refreshListQuietly()
        if (toTop && !workerListState.isScrollInProgress) workerListState.scrollToItem(0)
    }
    // Отправленное в фоне дошло до ядра: статусы на экране уже старые. Своё нажатие (busy) обновляет список само.
    // У сотрудника то же самое делает счётчик ждущих ниже.
    LaunchedEffect(deliveredInBackground) { if (deliveredInBackground > 0 && staffSession == null) { delay(500); catchUp() } }
    var staffWaitingBefore by remember(staffProfileKey) { mutableStateOf(0) }
    LaunchedEffect(staffProfileKey, staffPendingSummary.waiting) {
        val fewer = staffPendingSummary.waiting < staffWaitingBefore
        staffWaitingBefore = staffPendingSummary.waiting
        if (!fewer || staffSession == null) return@LaunchedEffect
        // «Отправится само» больше не верно: либо ушло, либо ядро отказало, и причину надо показать сразу.
        val waitingNotice = appContext.getString(R.string.staff_saved_offline_will_send)
        if (!busy) catchUp()
        if (notice == waitingNotice) {
            val refused = staffPendingSummary.items.filter { it.applicationId == foremanSelected?.id && it.problem != null }.maxByOrNull { it.createdAt }
            if (refused != null) { notice = null; error = refused.problem }
            else if (staffPendingSummary.waiting == 0) notice = if (staffPendingSummary.problems == 0) appContext.getString(R.string.staff_action_sent) else null
        }
    }
    // Пока приложение на экране, сигналы и список работника перечитываются сами, сразу при возвращении и дальше по кругу;
    // в фоне о новом сообщают уведомления.
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    val networkBack = rememberNetworkBack()
    LaunchedEffect(token, readinessRefreshKey) {
        val activeToken = token ?: run { signals.clear(); return@LaunchedEffect }
        val pace = RefreshPace(SIGNALS_REFRESH_MS, SIGNALS_REFRESH_LONGEST_MS)
        while (true) {
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                val askedAt = System.currentTimeMillis()
                signals.refresh(activeToken)
                // Аварию принял другой или её сняли: уведомление о ней больше не висит.
                if (!signals.stale && !signals.signedOut && token == activeToken) ru.urbelyx.staff.offline.WorkNotices.keepWaitingSignals(appContext,
                    signals.mine.filter { it.state == "open" }.mapTo(mutableSetOf()) { it.id }, signals.mine.size, askedAt)
                // Вход закрыли: заявки с адресами и телефонами не должны ждать, пока человек сам нажмёт «Обновить».
                if (signals.signedOut && token == activeToken) { applyUnauthorized(WorkerApiException(401, "")); return@LaunchedEffect }
                if (signals.stale) {
                    // Экран никто не трогал, а новых заявок он уже не видит: говорим об этом и запоминаем, что список надо перечитать.
                    missedUpdates.missed()
                    if (signals.unreachable && token == activeToken) offlineMode = true
                    noteSignIn(signals.closed)
                }
                // Ядро снова отвечает: список и отметку обновляем сами.
                else if (offlineMode || missedUpdates.pending) catchUp()
                else { refreshListQuietly(); refreshQueueQuietly() }
            }
            val healthy = !signals.stale && !offlineMode && !missedUpdates.pending
            val pause = pace.next(succeeded = healthy)
            // Сеть вернулась: проверяем сразу, иначе «Нет связи» висело бы до конца паузы.
            if (healthy) delay(pause) else if (kotlinx.coroutines.withTimeoutOrNull(pause) { networkBack.receive() } != null) pace.reset()
        }
    }
    // Ядро снова отвечает: сохранённое уходит сразу. Пауза очереди после каждой неудачи удваивается и тянулась бы ещё минуты.
    LaunchedEffect(session?.login, profileKey, staffProfileKey, ownWorkKey) {
        var silent = false
        snapshotFlow { offlineMode || listStale }.collect { now -> if (silent && !now) sendWaiting(); silent = now }
    }
    fun showSignals(tab: SignalTab) {
        workersOpen = false; workerCard = null; foremanSelected = null; newTask.close(); sectionState.close(); panel.close(); area = StaffArea.WORK; error = null; notice = null
        scope.launch { token?.let { signals.show(it, tab) } }
    }
    /** Просьба другой службы или спор: решают в списке передач на главном экране. Заявку до согласия ядро не покажет. */
    fun showHandovers() {
        workersOpen = false; workerCard = null; foremanSelected = null; newTask.close(); sectionState.close(); panel.close(); signals.close(); area = StaffArea.HOME; error = null; notice = null
        scope.launch {
            loading = true
            try { refreshForemanList() } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false }
        }
    }
    fun openSignalTask(number: Long) {
        scope.launch {
            loading = true
            try { openStaffApplication(number) } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false }
        }
    }
    /** Создать заявку по черновику. Пока ждали ответа, человек мог уйти с формы: тогда чужую карточку поверх его экрана не открываем. */
    fun sendNewTask() {
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        val person = staffSession?.id?.toString() ?: return
        scope.launch {
            var kept = false
            val number = newTask.send({ body, key -> withContext(Dispatchers.IO) { activeApi.createTask(activeToken, body, key) } }, ::applyUnauthorized, offline = offlineMode,
                saidAt = { typed -> activeApi.coreTime(typed ?: System.currentTimeMillis()) }) { saved, key, address ->
                val profile = staffProfileKey ?: offlineRepository.staffProfileKey(baseUrl, staffSession!!.id).also { staffProfileKey = it }
                withContext(Dispatchers.IO) { offlineRepository.queueStaffCommand(profile, "POST", ru.urbelyx.staff.network.NEW_TASK_PATH, saved.encode(), "Новая заявка: $address", key) }
                scheduleStaffSync()
                kept = true
            }
            if (staffSession?.id?.toString() != person) return@launch
            if (kept) {
                handoverNotice = NEW_TASK_KEPT
                if (newTask.shownTo(person)) newTask.close()
                return@launch
            }
            val here = newTask.shownTo(person) && foremanSelected == null && reports.open == null
            if (number == null) { if (!newTask.shownTo(person)) error = newTask.error?.let { "Новая заявка: $it" }; return@launch }
            if (!here) { handoverNotice = "Заявка №$number создана."; runCatching { refreshForemanList() }; return@launch }
            loading = true; error = null
            try {
                openStaffApplication(number)
                newTask.close(); notice = "Заявка №$number создана."
                runCatching { refreshForemanList() }
            } catch (failure: Exception) {
                // Заявка уже есть, не открылась только её карточка.
                if (failure is CancellationException) throw failure
                newTask.close(); handoverNotice = "Заявка №$number создана."
                applyUnauthorized(failure)
            } finally { loading = false }
        }
    }
    val signalActions = SignalActions(
        act = { signal, action, verdict -> scope.launch { token?.let { signals.act(it, signal, action, verdict, ::applyUnauthorized) } } },
        open = { signal ->
            val number = signal.taskNumber
            when {
                signal.kind.startsWith("report_") -> scope.launch { token?.let { reports.load(it, signal.subjectId, ::applyUnauthorized) } }
                signal.kind.startsWith(HANDOVER_SIGNAL) && staffSession != null -> showHandovers()
                number != null && staffSession != null -> openSignalTask(number)
                else -> Unit
            }
        },
    )
    // Очередь действий с заявкой, которую человек делает сам: у работника своя, у мастера — своей работы.
    val outboxKey = if (staffSession != null) ownWorkKey else profileKey
    val ownTask = foremanSelected?.takeIf { canWorkOn(it, staffSession) }
    val workId = selected?.application?.id ?: ownTask?.id
    /** Снимки для отчёта. Один негодный файл не отменяет остальные, а сказано о нём прямо у кнопок фото. */
    fun storePhotos(id: Long, uris: List<Uri>) {
        val key = outboxKey ?: return
        if (uris.isEmpty()) return
        scope.launch {
            storingPhotos = true; photoProblem = null
            var bad = 0
            try {
                uris.take(WorkerOfflineRepository.MAX_PHOTOS_PER_APPLICATION).forEach { uri ->
                    try {
                        val bytes = withContext(Dispatchers.IO) { runCatching { readUri(uri) }.getOrNull() } ?: throw ru.urbelyx.staff.offline.UnreadablePhotoException()
                        withContext(Dispatchers.IO) { offlineRepository.importPhoto(key, id, bytes) }
                        cleanupCameraCapture(uri)
                    } catch (_: ru.urbelyx.staff.offline.UnreadablePhotoException) { bad++ }
                }
                if (bad > 0) photoProblem = "Не открылось фото: $bad. Выберите другое или снимите ещё раз, отчёт уйдёт без него."
                else notice = appContext.getString(R.string.staff_saved_photos_on_phone)
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                photoProblem = StaffLanguage.error(appContext, cause = failure)
            } finally { storingPhotos = false }
        }
    }
    val ownPhotoPicker = ownTask?.let { task -> key(task.id) { rememberPhotoPicker(task.id, createCameraCaptureUri, takePendingCameraCapture, ::storePhotos) } }
    /** Своя работа мастера: сначала на телефон, потом сразу отправка. Со связью это доли секунды, без неё уйдёт само. */
    fun saveOwnWork(save: suspend (String, WorkerApplication) -> WorkerOutboxEntity) {
        val key = ownWorkKey ?: return
        val login = staffSession?.login ?: return
        val task = foremanSelected?.toOwnWork() ?: return
        if (busy) return
        scope.launch {
            busy = true; error = null; notice = null
            try {
                val operation = withContext(Dispatchers.IO) {
                    // Отчёт уходит с тем содержанием заявки, которое человек видит сейчас.
                    offlineRepository.saveApplication(key, task)
                    save(key, task).also { WorkerOutboxSyncWorker.sendNow(appContext, key, login) }
                }
                noticeOperationId = operation.operationId
                notice = appContext.getString(R.string.staff_saved_on_phone)
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                error = failure.message
            } finally { busy = false }
        }
    }
    // «По этому адресу»: дом открытой заявки или выбранный в новой. Кому дом виден, решает ядро, здесь только право смотреть заявки службы.
    val houseNow = remember { HouseNowState() }
    val housePlace = when (val opened = foremanSelected) {
        null -> newTask.draft.house?.takeIf { newTask.shownTo(staffSession?.id?.toString()) && "queue.read" in staffSession?.capabilities.orEmpty() }?.let { HousePlace(houseId = it.id) }
        else -> HousePlace(task = opened.id).takeIf { opened.status !in setOf("closed", "cancelled") && "queue.read" in staffSession?.capabilitiesIn(opened.departmentId).orEmpty() }
    }
    // Без связи остаётся то, что успели узнать; не успели — блока нет, вместо ошибки уже сказано «Нет связи».
    val houseNowShown = !offlineMode || houseNow.load.value != null && houseNow.place == housePlace
    KeepHouseNow(houseNow, housePlace?.takeIf { staffApi != null && token != null && !offlineMode }, { CoreHouseNowSource(staffApi!!, token!!) }, ::applyUnauthorized)
    LaunchedEffect(staffSession?.id, housePlace == null) { if (housePlace == null) houseNow.clear() }
    val cardExtraActions: (@Composable () -> Unit)? = foremanSelected?.takeIf { opened ->
        signals.ofTask.isNotEmpty() || (housePlace?.task == opened.id && houseNowShown) || cardTalk.visible || reports.ofTask.isNotEmpty() || opened.handover != null ||
            opened.residentPhone.isNotBlank() || canWorkOn(opened, staffSession) || canWait(opened, staffSession) ||
            canClassify(opened, staffSession, offlineMode) ||
            staffSession?.capabilitiesIn(opened.departmentId).orEmpty().let { canRequestHandover(opened, it) || canTransfer(opened, it) || canCancel(opened, it) } || staffSession?.let { extraActionsFor(opened, it.capabilitiesIn(opened.departmentId)).let { (close, reply) -> close || reply } } == true
    }?.let { opened -> @Composable { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val profile = staffSession
        // Права в службе этой заявки: в соседней службе тот же человек может быть просто работником.
        val rightsHere = profile?.capabilitiesIn(opened.departmentId).orEmpty()
        SignalBlock("Сигналы по заявке", signals.ofTask, signals, signalActions, inCard = true)
        housePlace?.takeIf { it.task == opened.id && houseNowShown }?.let { HouseNowBlock(houseNow, it, ::openSignalTask) }
        CallResidentButton(opened.residentPhone)
        if (canClassify(opened, profile, offlineMode)) ClassifyAction(opened, enabled = !busy && !loading, canAsk = canRequestHandover(opened, rightsHere),
            load = { staffApi!!.classifyOptions(token!!) },
            onPick = { type, serviceId -> runCardAction("classify", "${opened.version}:${type.id}:${serviceId.orEmpty()}") { activeApi, activeToken, id, key ->
                val fresh = withContext(Dispatchers.IO) { activeApi.classifyTask(activeToken, id, type.id, serviceId, key, opened.version) }
                runCatching { openStaffApplication(id) }
                classifiedNotice(fresh)
            } },
        )
        if (canWorkOn(opened, profile)) OwnWorkActions(opened, enabled = !busy && !loading && !storingPhotos,
            onStart = { saveOwnWork { key, task -> offlineRepository.enqueueStart(key, task) } },
            onComplete = { text, field, performedAt -> correctingOwn = null; saveOwnWork { key, task ->
                offlineRepository.enqueueCompletion(key, task, text, field, performedAt = performedAt ?: System.currentTimeMillis(), keepPhotoIds = reports.photosToKeep(task.id, reportUser))
            } },
            local = OwnWorkLocal(
                draft = cachedDraft?.takeIf { it.profileKey == ownWorkKey && it.applicationId == opened.id }?.completionText.orEmpty(),
                draftRevision = cachedDraft?.takeIf { it.applicationId == opened.id }?.revision ?: 0,
                queued = queuedOperations.filter { it.applicationId == opened.id }, readyPhotos = readyPhotos, failedPhotos = failedPhotos, photoProblem = photoProblem,
                correcting = correctingOwn == opened.id,
            ),
            onDraft = { text -> ownWorkKey?.let { key -> scope.launch(draftWriter) { offlineRepository.saveDraftText(key, opened.id, "", text) } } },
            photos = ownPhotoPicker,
        )
        val waitingDecision = staffPendingSummary.decisionFor(opened.id)?.takeIf { !busy }
        waitingDecision?.takeIf { it.label.isNotBlank() }?.let { DecisionWaiting(it) }
        if (waitingDecision == null || opened.handover != null) ApplicationHandoverBlock(opened, cardHandover, rightsHere, enabled = !busy && !loading, handoverActions,
            onRequest = { service, reason -> runCardAction("handover", "${service.id}:$reason", SavedCardAction("POST", "handovers",
                org.json.JSONObject().put("serviceId", service.id).put("reason", reason).put("expectedVersion", opened.version ?: staffApi?.seenVersion(opened.id)), "Просьба передать ${opened.publicNumber}: ${service.title}")) { activeApi, activeToken, id, key ->
                handoverRequested(withContext(Dispatchers.IO) { activeApi.requestHandover(activeToken, id, service.id, reason, key, opened.version) })
            } },
            onTransfer = { service, reason -> runCardAction("transfer", "${opened.version}:${service.id}:$reason") { activeApi, activeToken, id, key ->
                withContext(Dispatchers.IO) { activeApi.transferTask(activeToken, id, service.id, reason, key, opened.version) }
                runCatching { openStaffApplication(id) }
                "Заявка передана: ${service.title}."
            } },
        )
        if (canWait(opened, profile)) WaitActions(opened.id, opened.wait, enabled = !busy && !loading, days = waitDays(opened, profile), offline = offlineMode, pending = waitingDecision != null,
            onWait = { reason, until, note -> runCardAction("wait", "${opened.version}:${reason.code}:$until:$note", SavedCardAction("POST", "wait",
                org.json.JSONObject().put("reason", reason.code).put("until", until).put("expectedVersion", opened.version ?: staffApi?.seenVersion(opened.id)).apply { if (note.isNotBlank()) put("note", note) },
                waitLabel(opened.publicNumber, until))) { activeApi, activeToken, id, key ->
                val fresh = withContext(Dispatchers.IO) { activeApi.waitTask(activeToken, id, reason, until, note, key, opened.version) }
                runCatching { openStaffApplication(id) }
                waitNotice(fresh.wait)
            } },
            onResume = { runCardAction("resume", "${opened.version}", SavedCardAction("DELETE", "wait",
                org.json.JSONObject().put("expectedVersion", opened.version ?: staffApi?.seenVersion(opened.id)), "Продолжить ${opened.publicNumber}")) { activeApi, activeToken, id, key ->
                withContext(Dispatchers.IO) { activeApi.resumeTask(activeToken, id, key, opened.version) }
                runCatching { openStaffApplication(id) }
                WAIT_ENDED_NOTICE
            } },
        )
        reportsSlot("Отчёты с телефона", reports.ofTask)?.invoke()
        if (cardTalk.visible) ResidentTalkCard(
            state = cardTalk, enabled = !busy && !loading,
            loadPhoto = { photoId, small -> staffApi!!.residentPhoto(token!!, opened.id, photoId, small) },
            onRead = if ("application.update" in rightsHere) ({ runCardAction("read", "") { activeApi, activeToken, id, _ ->
                withContext(Dispatchers.IO) { activeApi.markResidentRead(activeToken, id) }
                residentTalkRefresh++
                "Отмечено прочитанным."
            } }) else null,
        )
        if (profile != null) ApplicationExtraActions(
            application = opened, capabilities = rightsHere, busy = busy || loading,
            onWithoutVisit = { kind, note -> runCardAction("close", "${kind.code}:$note") { activeApi, activeToken, id, key ->
                withContext(Dispatchers.IO) { activeApi.closeWithoutVisit(activeToken, id, kind, note, key, opened.version) }
                "Заявка закрыта без выезда."
            } },
            onResidentReply = { text -> runCardAction("reply", text) { activeApi, activeToken, id, key ->
                withContext(Dispatchers.IO) { activeApi.replyToResident(activeToken, id, text, key) }
                residentTalkRefresh++
                "Ответ поставлен в очередь отправки жителю."
            } },
            onCancel = { reason -> runCardAction("cancel", "${opened.version}:$reason") { activeApi, activeToken, id, key ->
                withContext(Dispatchers.IO) { activeApi.cancelTask(activeToken, id, reason, key, opened.version) }
                runCatching { openStaffApplication(id) }
                "Заявка отменена."
            } },
        )
    } } }
    // Содержимое экрана берёт кнопки карточки отсюда, а не запоминает прежние: иначе карточка могла остаться без них.
    val shownCardActions by rememberUpdatedState(cardExtraActions)
    val workerTalk = rememberResidentTalk(selected?.application?.takeIf { it.residentReachable }?.id, 0) { id -> token?.let { api?.residentTalk(it, id) } }
    val sectionFailure: (Exception) -> String = { failure -> StaffLanguage.error(appContext, (failure as? WorkerApiException)?.status, failure) }
    /** Действие универсального раздела; отозванный вход ведёт на экран входа, как везде. */
    fun runSection(block: suspend (StaffMobileApi, String) -> Unit) {
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        scope.launch { try { block(activeApi, activeToken) } catch (failure: Exception) { if (failure is kotlinx.coroutines.CancellationException) throw failure; applyUnauthorized(failure) } }
    }
    suspend fun openWorker(id: Long) {
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        workerCard = withContext(Dispatchers.IO) { activeApi.worker(activeToken, id) }
    }
    // Вернулись из заявки в карточку человека: заявку могли передать или закрыть, список перечитываем. Без связи остаётся прежний.
    suspend fun refreshOpenWorker() {
        val opened = workerCard?.worker?.id ?: return
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        val fresh = try { withContext(Dispatchers.IO) { activeApi.worker(activeToken, opened) } }
        catch (failure: Exception) { if (failure is CancellationException) throw failure; return }
        if (workerCard?.worker?.id == opened) workerCard = fresh
    }
    LaunchedEffect(foremanSelected == null) { if (foremanSelected == null) refreshOpenWorker() }
    // Сохранённое без связи ушло, пока карточка открыта: показываем, что стало у ядра. Отправленное сразу перечитывает runWorkerCommand.
    LaunchedEffect(workerCard?.worker?.id) {
        val id = workerCard?.worker?.id ?: return@LaunchedEffect
        var before = 0
        snapshotFlow { pendingStaffCommands.count { it.error == null && it.path.startsWith("/workers/$id/") } }.collect { now ->
            if (now < before && !busy) refreshOpenWorker()
            before = now
        }
    }
    /**
     * Команда раздела «Исполнители»: сначала сохраняется на телефоне с ключом повтора, потом отправляется сразу;
     * без связи её отправит фоновая очередь команд, сервер по ключу не выполнит её дважды.
     */
    suspend fun runWorkerCommand(label: String, method: String, path: String, body: org.json.JSONObject?, onDone: (org.json.JSONObject) -> String) {
        if (busy) return
        val profile = staffSession ?: return
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        busy = true; error = null; notice = null
        try {
            val key = staffProfileKey ?: offlineRepository.staffProfileKey(baseUrl, profile.id).also { staffProfileKey = it }
            // Прежние действия с этим человеком ещё не ушли: новое встаёт за ними, вперёд них его отправлять нельзя.
            val behind = withContext(Dispatchers.IO) { offlineRepository.pendingCommands(key).any { it.error == null && it.path.substringBeforeLast('/') == path.substringBeforeLast('/') } }
            val queued = withContext(Dispatchers.IO) { offlineRepository.queueStaffCommand(key, method, path, body?.toString().orEmpty(), label) }
            if (behind) {
                withContext(Dispatchers.IO) { ru.urbelyx.staff.offline.StaffCommandSyncWorker.sendNow(appContext, key, profile.id, appVersionName) }
                notice = appContext.getString(R.string.staff_saved_offline_will_send); return
            }
            try {
                val result = withContext(Dispatchers.IO) { activeApi.command(activeToken, method, path, body, queued.operationId) }
                withContext(Dispatchers.IO) { offlineRepository.dropStaffCommand(queued) }
                notice = onDone(result)
            } catch (failure: WorkerApiException) {
                if (failure.status == 401) throw failure
                if (failure.status == 426 || failure.status == 429 || failure.status >= 500) { scheduleStaffSync(); notice = appContext.getString(R.string.staff_saved_offline_will_send); return }
                withContext(Dispatchers.IO) { offlineRepository.dropStaffCommand(queued) }
                error = failure.message
            } catch (_: IOException) {
                scheduleStaffSync(); notice = appContext.getString(R.string.staff_saved_offline_will_send); return
            }
            workerCard?.let { opened -> workerCard = runCatching { withContext(Dispatchers.IO) { activeApi.worker(activeToken, opened.worker.id) } }.getOrDefault(opened) }
            // Обновление списка стирает сообщения, а отказ ядра человек ещё не видел: без него действие выглядело бы выполненным.
            val refusal = error
            runCatching { refreshWorkers() }
            if (refusal != null) error = refusal
        } catch (failure: Exception) { applyUnauthorized(failure) } finally { busy = false }
    }
    suspend fun executeAssignment(assigneeId: Long) {
        if (busy) return // a second tap while the first assignment is in flight must not start another operation
        val selectedApplication = foremanSelected ?: return
        val profile = staffSession ?: return
        val activeApi = staffApi ?: throw IllegalStateException(appContext.getString(R.string.staff_no_server_profile))
        val activeToken = token ?: throw IllegalStateException(appContext.getString(R.string.staff_error_session))
        // Поверх неотправленного «Отложить» или просьбы о передаче назначение сменило бы версию, и ядро отказало бы в прежнем.
        staffPendingSummary.decisionFor(selectedApplication.id)?.takeIf { it.label.isNotBlank() }?.let { waiting ->
            error = "Сначала уйдёт прежнее действие: ${waiting.label}. Назначьте после отправки."; return
        }
        if (pendingAssignmentId != null && pendingAssignmentApplicationId != selectedApplication.id) {
            error = appContext.getString(R.string.staff_no_other_assignment); return
        }
        if (pendingAssignmentId != null && pendingAssigneeId != assigneeId) {
            error = appContext.getString(R.string.staff_assignment_check_same_worker); return
        }
        if (pendingAssignmentId == null && selectedApplication.assigneeUserId == assigneeId) {
            // Core already shows this worker as the assignee (for example, the background sync delivered the stored
            // assignment). Sending again would record a second, empty assignment in the history.
            foremanAssigneePickerOpen = false; error = null; notice = appContext.getString(R.string.staff_assignment_confirmed)
            return
        }
        busy = true; error = null; notice = null
        var durable: ru.urbelyx.staff.offline.PendingStaffAssignmentEntity? = null
        try {
            val key = staffProfileKey ?: offlineRepository.staffProfileKey(baseUrl, profile.id).also { staffProfileKey = it }
            val knownOperationId = pendingAssignmentId
            durable = withContext(Dispatchers.IO) {
                offlineRepository.resumeStaffAssignment(key, selectedApplication.id, assigneeId, knownOperationId,
                    selectedApplication.version ?: activeApi.seenVersion(selectedApplication.id))
            }
            pendingAssignmentId = durable!!.operationId; pendingAssignmentApplicationId = selectedApplication.id; pendingAssigneeId = assigneeId
            val updated = withContext(Dispatchers.IO) {
                activeApi.assign(activeToken, selectedApplication.id, assigneeId, durable!!.operationId, offlineRepository.staffAssignmentSeenVersion(durable!!.operationId))
            }
            withContext(Dispatchers.IO) { offlineRepository.confirmStaffAssignment(durable!!) }
            pendingAssignmentId = null; pendingAssignmentApplicationId = null; pendingAssigneeId = null
            foremanSelected = updated; notice = appContext.getString(R.string.staff_assignment_confirmed)
            refreshForemanList(); openStaffApplication(updated.id)
        } catch (failure: Exception) {
            if (failure is WorkerApiException && failure.status == 401) applyUnauthorized(failure)
            else if (failure is IOException && durable != null) {
                scheduleStaffSync()
                notice = appContext.getString(R.string.staff_saved_offline_will_send)
            }
            else if (failure is WorkerApiException && failure.signInClosed) {
                // Закрыт вход, а не это назначение: оно ждёт в очереди, пока вход подтвердят.
                scheduleStaffSync()
                error = failure.message
            }
            else {
                if (failure is WorkerApiException && failure.status in 400..499 && failure.status != 401 && failure.status != 426) {
                    durable?.let { withContext(Dispatchers.IO) { offlineRepository.confirmStaffAssignment(it) } }
                    pendingAssignmentId = null; pendingAssignmentApplicationId = null; pendingAssigneeId = null
                }
                // «Начальника исполнителем не назначить»: общее «заявку изменили» здесь сбило бы с толку, у ядра готовое объяснение.
                error = if (failure is WorkerApiException && failure.code in setOf("not_performer", "not_in_service")) failure.message
                    else StaffLanguage.error(appContext, (failure as? WorkerApiException)?.status, failure, resultMayBeUnknown = durable != null)
            }
        } finally { busy = false }
    }
    // While someone is signed in, check for new work in the background and notify (NewWorkNotifications.kt).
    LaunchedEffect(session?.login, staffSession?.id) {
        if (session != null) {
            ru.urbelyx.staff.offline.NewWorkCheckWorker.schedule(appContext, appVersionName)
            onSessionStarted()
            // Мгновенные уведомления: токен устройства — к этой сессии в Core. Сбой не мешает работе: остаётся опрос.
            val activeToken = token
            if (activeToken != null) withContext(Dispatchers.IO) {
                ru.urbelyx.staff.push.StaffPush.register(appContext, baseUrl, activeToken, if (staffSession != null) "staff" else "worker", appVersionName)
            }
        } else ru.urbelyx.staff.offline.NewWorkCheckWorker.cancel(appContext)
    }
    // Вернулись в приложение, а телефон так и не привязан: пробуем сразу, не дожидаясь фонового повтора.
    LaunchedEffect(readinessRefreshKey) {
        val activeToken = token
        if (session != null && activeToken != null && ru.urbelyx.staff.push.StaffPush.needsRegister(appContext)) withContext(Dispatchers.IO) {
            ru.urbelyx.staff.push.StaffPush.register(appContext, baseUrl, activeToken, if (staffSession != null) "staff" else "worker", appVersionName)
        }
    }
    // Вход завершили из панели («Завершить сессию»): push уже очистил сохранённый вход, здесь — сразу экран входа.
    LaunchedEffect(Unit) {
        ru.urbelyx.staff.push.StaffPush.events.collect { event ->
            if (event is ru.urbelyx.staff.push.StaffPushEvent.OffersChanged) refreshOffers()
            if (event is ru.urbelyx.staff.push.StaffPushEvent.SessionRevoked) withContext(Dispatchers.Main.immediate) {
                forgetSignedOut()
                token = null; session = null; staffSession = null; applications = emptyList(); foremanApplications = emptyList(); foremanCounts = emptyMap()
                foremanSelected = null; selected = null; area = StaffArea.HOME; sectionState.close(); panel.clear()
                notice = null; error = appContext.getString(R.string.staff_push_session_revoked)
            }
        }
    }
    // Пока поднимается сохранённый вход, экран входа не показываем: иначе на запуске мелькают пустые поля
    // с крутилкой, будто выкинуло из учётной записи.
    var restoringSession by remember { mutableStateOf(vault.hasSaved()) }
    LaunchedEffect(api, baseUrl) { try {
        val existingToken = vault.read()
        // Вход закрыли, пока приложение было выгружено: сохранённое прежним сотрудником убираем при первом же запуске.
        if (existingToken == null) forgetSignedOut()
        if (existingToken != null && api != null && vault.readBaseUrl() == baseUrl.trim().trimEnd('/')) {
            loading = true
            error = null
            try {
                if (vault.readAccountType() == "staff") {
                    val activeStaffApi = staffApi ?: throw IllegalArgumentException(appContext.getString(R.string.staff_no_server_profile))
                    val profile = try { withContext(Dispatchers.IO) { activeStaffApi.me(existingToken) } } catch (failure: Exception) {
                        // Нет связи или ядро отвечает сбоем: открываем с сохранённым списком, как у работника. Вернётся — экран обновится сам (catchUp).
                        if (!coreUnavailable(failure)) throw failure
                        withContext(Dispatchers.IO) { offlineRepository.staffLists.session(existingToken) } ?: throw failure
                    }
                    token = existingToken
                    staffSession = profile
                    staffProfileKey = offlineRepository.staffProfileKey(baseUrl, profile.id)
                    ownWorkKey = withContext(Dispatchers.IO) { offlineRepository.openOwnWork(baseUrl, profile.login, profile.displayName) }
                    scheduleStaffSync()
                    session = WorkerSession(existingToken, profile.login, profile.displayName)
                    area = if (profile.capabilities.contains("application.completion_review")) StaffArea.WORK else StaffArea.HOME
                    // Подразделения и очередь грузит refreshForemanList: сначала показывает сохранённое, потом свежее.
                    refreshForemanList()
                    return@LaunchedEffect
                }
                val profile = withContext(Dispatchers.IO) { api.me(existingToken) }
                token = existingToken
                session = profile
                val key = withContext(Dispatchers.IO) { offlineRepository.saveProfile(baseUrl, profile.login, profile.displayName) }
                profileKey = key
                vault.writeSession(existingToken, baseUrl, key)
                try {
                    refreshList()
                } catch (failure: Exception) {
                    if (coreUnavailable(failure)) {
                        if (failure is IOException) offlineMode = true else missedUpdates.missed()
                        restoreCachedAssignments(key)
                    } else applyUnauthorized(failure)
                }
            } catch (failure: Exception) {
                val key = vault.readProfileKey()
                if ((failure is IOException || coreUnavailable(failure) && vault.readAccountType() != "staff") && key != null) {
                    val cached = withContext(Dispatchers.IO) { offlineRepository.profile(key) }
                    if (cached != null && cached.baseUrl.equals(baseUrl.trim().trimEnd('/'), ignoreCase = true)) {
                        token = existingToken
                        profileKey = key
                        session = WorkerSession(existingToken, cached.login, cached.displayName)
                        if (failure is IOException) offlineMode = true else missedUpdates.missed()
                        restoreCachedAssignments(key)
                    } else applyUnauthorized(failure)
                } else applyUnauthorized(failure)
            } finally { loading = false }
        } else if (existingToken != null && vault.readBaseUrl() != baseUrl.trim().trimEnd('/')) {
            // A session saved for another server (an older build) cannot be used: sign in again.
            forgetSignedOut()
            vault.clear()
        } else if (existingToken != null && api == null) {
            error = appContext.getString(R.string.staff_session_saved)
        }
    } finally { restoringSession = false } }
    // Права сотрудника меняют в настройках ролей Core: при каждом возвращении в приложение перечитываем GET /me,
    // чтобы новые разделы меню появились (а снятые пропали) без ручного обновления списка и без новой версии APK.
    LaunchedEffect(readinessRefreshKey) {
        val activeApi = staffApi ?: return@LaunchedEffect
        val activeToken = token ?: return@LaunchedEffect
        if (staffSession == null || loading) return@LaunchedEffect
        try {
            val fresh = withContext(Dispatchers.IO) { activeApi.me(activeToken) }
            // Заявки стали видны или, наоборот, больше не видны: главный экран другой, и данные для него нужны сразу.
            val homeChanged = workersAreHome(staffSession) != workersAreHome(fresh)
            staffSession = fresh
            if (homeChanged) { workersOpen = false; workerCard = null; foremanSelected = null; runCatching { refreshForemanList() } }
            if (workersOpen && !fresh.hasModule("workers")) { workersOpen = false; workerCard = null }
            sectionState.keepOnly(fresh.modules); panel.keepOnly(fresh.modules)
            if (queueFilter == "awaiting_review" && !fresh.capabilities.contains("application.completion_review")) {
                queueFilter = "active"
                runCatching { refreshForemanList() }
            }
        } catch (failure: Exception) {
            // Нет сети — работаем с прежними правами; сервер всё равно проверяет каждое действие. Отозванный вход — на экран входа.
            if (failure is WorkerApiException && failure.status == 401) applyUnauthorized(failure)
        }
    }

    LaunchedEffect(staffSession) { staffSession?.let { signedIn -> withContext(Dispatchers.IO) { runCatching { offlineRepository.staffLists.saveSession(signedIn) } } } }
    LaunchedEffect(outboxKey) {
        // Очередь прежнего человека новому не показываем.
        queuedOperations = emptyList()
        val key = outboxKey ?: return@LaunchedEffect
        offlineRepository.observeOutbox(key).collect {
            withContext(Dispatchers.Main.immediate) {
                traceRoomUiCollector(appContext, "outbox")
                if (newlyDelivered(queuedOperations, it)) deliveredInBackground++
                queuedOperations = it
            }
        }
    }
    // Отчёт или последнее фото дошли до сервера: только теперь известно, принят ли он сразу или нужно подтверждение.
    val deliveredReports = queuedOperations.count { it.state == "ACKED" && it.kind in setOf("COMPLETE", "PHOTO") }
    LaunchedEffect(session?.login, staffSession?.id, deliveredReports) {
        val activeToken = token
        if (session == null || activeToken == null) reports.clear()
        else if (staffSession == null) reports.refresh(activeToken, staff = false)
    }
    LaunchedEffect(selected?.application?.id, foremanSelected?.id, foremanSelected?.status) {
        val number = selected?.application?.id ?: foremanSelected?.id
        val activeToken = token
        if (number == null || activeToken == null) reports.leaveTask() else reports.loadTask(activeToken, number)
        val staffNumber = foremanSelected?.id
        if (staffNumber == null || activeToken == null) signals.leaveTask() else signals.loadTask(activeToken, staffNumber)
    }
    /** Исправить отклонённый отчёт — в карточке заявки. Самой заявки у прежнего исполнителя может уже не быть: хватает номера. */
    suspend fun correctReport(report: ru.urbelyx.staff.network.TaskReport) {
        if (staffSession != null) {
            val key = ownWorkKey ?: return
            withContext(Dispatchers.IO) { offlineRepository.saveDraftText(key, report.taskNumber, "", report.text) }
            loading = true
            try {
                openStaffApplication(report.taskNumber)
                if (canWorkOn(foremanSelected ?: return, staffSession)) { correctingOwn = report.taskNumber; reports.close() }
                else { foremanSelected = null; reports.close(); error = "Заявка №${report.taskNumber} уже не на вас, исправить отчёт здесь нельзя. Расскажите о сделанном её исполнителю." }
            } catch (failure: Exception) { reports.close(); applyUnauthorized(failure) } finally { loading = false }
            return
        }
        val key = profileKey ?: return
        val cached = withContext(Dispatchers.IO) { offlineRepository.cachedApplicationEntry(key, report.taskNumber) }
        val known = cached?.toApplication() ?: WorkerApplication(report.taskNumber, "№${report.taskNumber}", report.workTypeTitle.ifBlank { "Заявка" }, "normal", "in_progress", "", "", "", "", "", "", "", "", "",
            seenContent = org.json.JSONObject().put("taskId", report.taskId).toString())
        // Состояние карточки после отправки — «на проверке» или «закрыта»: форма отчёта нужна всё равно.
        val editable = known.copy(status = if (known.status in setOf("new", "in_progress", "needs_clarification")) known.status else "in_progress", completionReportState = "")
        withContext(Dispatchers.IO) {
            offlineRepository.saveDraftText(key, report.taskNumber, offlineRepository.draft(key, report.taskNumber)?.progressText.orEmpty(), report.text)
            if (cached == null || editable != known) offlineRepository.saveApplication(key, editable, cached?.assignmentState ?: "REVOKED")
        }
        reports.close()
        cardAt = cached?.cachedAt ?: System.currentTimeMillis()
        selected = ApplicationDetails(editable, emptyList())
        selectedAssignmentState = cached?.assignmentState ?: "REVOKED"
    }
    fun actOnReport(report: ru.urbelyx.staff.network.TaskReport, action: ReportAction) {
        val activeToken = token ?: return
        val staff = staffSession != null
        scope.launch {
            when (action) {
                ReportAction.Correct -> correctReport(report)
                ReportAction.SameWork -> reports.act(activeToken, "Подтверждено. Отчёт отправлен на проверку.", staff, ::applyUnauthorized) { it.confirm(activeToken, report.id, report.contentStamp) }
                is ReportAction.OtherWork -> reports.act(activeToken, "Отчёт ушёл на разбор начальнику.", staff, ::applyUnauthorized) { it.confirm(activeToken, report.id, report.contentStamp, action.text) }
                ReportAction.TakeOver -> reports.act(activeToken, "Отчёт у вас на разборе.", staff, ::applyUnauthorized) { it.takeOver(activeToken, report.id) }
                is ReportAction.Opinion -> reports.act(activeToken, "Заключение сохранено.", staff, ::applyUnauthorized) { it.opinion(activeToken, report.id, action.text) }
                is ReportAction.Accept -> reports.act(activeToken, "Отчёт принят.", staff, ::applyUnauthorized) { it.accept(activeToken, report.id, action.currentWork) }
                is ReportAction.Reject -> reports.act(activeToken, "Отчёт не принят. Работник увидит причину.", staff, ::applyUnauthorized) { it.reject(activeToken, report.id, action.reason) }
            }
        }
    }
    // Авария началась или закончилась, а карточка открыта: заявку перечитываем, иначе её пометка и порядок отстают от сигналов.
    // Отчёт не трогаем: перед решением приложение само сверяет, тот ли он (reviewCompletion). Набранный текст остаётся.
    LaunchedEffect(foremanSelected?.id, signals.alarmOfTask) {
        val number = foremanSelected?.id ?: return@LaunchedEffect
        repeat(CARD_REREADS) {
            val shown = foremanSelected?.takeIf { it.id == number } ?: return@LaunchedEffect
            if (StaffPriority.isEmergency(shown.priority) == signals.alarmOfTask) return@LaunchedEffect
            val activeApi = staffApi ?: return@LaunchedEffect
            val activeToken = token ?: return@LaunchedEffect
            val fresh = runCatching { withContext(Dispatchers.IO) { activeApi.application(activeToken, number) } }.getOrNull()
            // Пока ждали ответа, карточку могли закрыть или уже обновить действием.
            if (fresh != null && foremanSelected?.id == number && (fresh.version ?: 0) >= (foremanSelected?.version ?: 0)) foremanSelected = fresh
            delay(CARD_REREAD_MS)
        }
    }
    // Сигнал ядро заводит и снимает не в том же запросе, что действие, а в течение нескольких секунд. Спрашиваем чаще, пока не догоним:
    // иначе «Возможная авария» до двадцати секунд стоит без самой опасности, а после решения висят старые сигналы.
    var signalsCaughtUpFor by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(foremanSelected?.id, foremanSelected?.status, StaffPriority.isEmergency(foremanSelected?.priority.orEmpty())) {
        val number = foremanSelected?.id
        val justOpened = signalsCaughtUpFor != number
        signalsCaughtUpFor = number
        if (number == null) return@LaunchedEffect
        repeat(SIGNAL_CATCH_UPS) {
            delay(SIGNAL_CATCH_UP_MS)
            val shown = foremanSelected?.takeIf { it.id == number } ?: return@LaunchedEffect
            if (justOpened && StaffPriority.isEmergency(shown.priority) == signals.alarmOfTask) return@LaunchedEffect
            if (!offlineMode) token?.let { signals.refresh(it) }
        }
    }
    LaunchedEffect(noticeOperationId, queuedOperations) {
        val operationId = noticeOperationId ?: return@LaunchedEffect
        val operation = queuedOperations.firstOrNull { it.operationId == operationId } ?: return@LaunchedEffect
        if (operation.state == "ACKED") {
            notice = appContext.getString(if (staffSession != null && operation.kind == WorkerOfflineRepository.KIND_COMPLETE) R.string.staff_own_work_done else R.string.staff_action_sent)
            noticeOperationId = null
        } else if (operation.state in setOf(WorkerOfflineRepository.STATE_CONFLICT, WorkerOfflineRepository.STATE_RECONCILE, WorkerOfflineRepository.STATE_BLOCKED)) {
            // Ядро отказало: «Отправим, когда появится связь» больше не верно, вместо него закреплена причина.
            notice = null; error = operation.error ?: error
            noticeOperationId = null
        }
    }
    LaunchedEffect(outboxKey, workId, correctingOwn) {
        // Прежний черновик убираем сразу: следующая заявка или другой работник его видеть не должны.
        cachedDraft = null
        val key = outboxKey ?: return@LaunchedEffect
        val id = workId ?: return@LaunchedEffect
        cachedDraft = withContext(Dispatchers.IO) { offlineRepository.draft(key, id) }
        offlineRepository.observeApplication(key, id).collect { cached ->
            withContext(Dispatchers.Main.immediate) {
                traceRoomUiCollector(appContext, "application")
                if (cached != null && selected?.application?.id == id) {
                    val saved = offlineRepository.withPhone(cached)
                    selected = selected?.let { it.copy(application = withShown(saved, it.application, active = cached.assignmentState == "ACTIVE")) }
                    selectedAssignmentState = cached.assignmentState
                }
            }
        }
    }
    LaunchedEffect(outboxKey, workId) {
        attachmentCount = 0; failedPhotos = 0; readyPhotos = 0; photoProblem = null
        val key = outboxKey ?: return@LaunchedEffect
        val id = workId ?: return@LaunchedEffect
        offlineRepository.observeAttachments(key, id).collect {
            withContext(Dispatchers.Main.immediate) {
                traceRoomUiCollector(appContext, "attachments")
                attachmentCount = it.count { photo -> photo.state != "IMPORT_FAILED" }
                failedPhotos = it.count { photo -> photo.state == "IMPORT_FAILED" }
                readyPhotos = it.count { photo -> photo.state !in setOf("IMPORT_FAILED", "PREPARING", "REMOTE_READY") }
            }
        }
    }

    /** Работник откладывает свою заявку или возвращает её в работу. Без связи действие ждёт в очереди телефона; можно ли отложить, решает ядро. */
    fun runWait(payload: String, keep: suspend (profile: String, task: WorkerApplication, key: String) -> Unit, call: (WorkerApi, String, Long, String) -> WorkerApplication) {
        val activeApi = api ?: return
        val activeToken = token ?: return
        val task = selected?.application ?: return
        if (busy) return
        val slot = "${task.id}:${task.wait?.until}:$payload"
        val key = cardActionKeys.getOrPut(slot) { java.util.UUID.randomUUID().toString() }
        /** Свежая заявка: и на экран, и на телефон — иначе сохранённая копия вернула бы прежнюю пометку. */
        suspend fun show(fresh: WorkerApplication) {
            profileKey?.let { profile -> withContext(Dispatchers.IO) { offlineRepository.saveApplication(profile, fresh) }; restoreCachedAssignments(profile) }
            if (selected?.application?.id == fresh.id) selected = selected?.copy(application = fresh)
        }
        scope.launch {
            busy = true; error = null; notice = null
            suspend fun save() {
                val profile = profileKey ?: run { error = "Нет связи. Повторите, когда появится интернет: действие не выполнится дважды."; return }
                withContext(Dispatchers.IO) { keep(profile, task, key) }
                cardActionKeys.remove(slot)
                session?.let { WorkerOutboxSyncWorker.enqueue(appContext, profile, it.login) }
                notice = appContext.getString(R.string.staff_saved_offline_will_send)
            }
            try {
                if (offlineMode) { save(); return@launch }
                val fresh = withContext(Dispatchers.IO) { call(activeApi, activeToken, task.id, key) }
                cardActionKeys.remove(slot)
                show(fresh)
                // «Отложить» приняли, а ожидания нет: в пояснении назвали опасность, и она должна быть в карточке сразу.
                if (payload != "resume" && fresh.wait == null) rereadWorkerCard(task.id)
                notice = if (payload == "resume") WAIT_ENDED_NOTICE else waitNotice(fresh.wait)
            } catch (failure: WorkerApiException) {
                if (answerUnknown(failure)) { save(); return@launch }
                if (failure.status in 400..499 && failure.status != 401 && failure.status != 429) cardActionKeys.remove(slot)
                if (failure.status == 409 || failure.dangerHeard) rereadWorkerCard(task.id)
                if (failure.status == 401) applyUnauthorized(failure) else error = failure.message
            } catch (_: IOException) {
                save()
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                applyUnauthorized(failure)
            } finally { busy = false }
        }
    }

    val openWorkerTask: (WorkerApplication) -> Unit = { task ->
                                scope.launch {
                                    loading = true; error = null
                                    // Ядро недоступно: заявку, которая уже есть на телефоне, открываем из сохранённого.
                                    suspend fun openSaved(failure: Exception) {
                                        val entry = profileKey?.let { withContext(Dispatchers.IO) { offlineRepository.cachedApplicationEntry(it, task.id) } }
                                        if (entry != null) {
                                            selected = ApplicationDetails(offlineRepository.withPhone(entry), emptyList())
                                            selectedAssignmentState = entry.assignmentState; cardAt = entry.cachedAt
                                            if (failure is IOException) offlineMode = true else missedUpdates.missed()
                                        }
                                        else applyUnauthorized(failure)
                                    }
                                    try {
                                        val detail = withContext(Dispatchers.IO) { api!!.application(token!!, task.id) }
                                        selected = detail
                                        selectedAssignmentState = "ACTIVE"; cardAt = System.currentTimeMillis()
                                        profileKey?.let {
                                            withContext(Dispatchers.IO) { offlineRepository.saveApplication(it, detail.application) }
                                            staleApplications = staleApplications.filterNot { stale -> stale.id == task.id }
                                            goneApplications = goneApplications.filterNot { gone -> gone.id == task.id }
                                        }
                                    } catch (failure: IOException) { openSaved(failure)
                                    } catch (failure: WorkerApiException) {
                                        if (failure.status == 404 || failure.status == 403) {
                                            val key = profileKey
                                            if (key != null) {
                                                withContext(Dispatchers.IO) { offlineRepository.markApplicationRevoked(key, task.id) }
                                                restoreCachedAssignments(key)
                                                offlineRepository.cachedApplication(key, task.id)?.let {
                                                    selected = ApplicationDetails(it, emptyList())
                                                    selectedAssignmentState = "REVOKED"
                                                    error = if (failure.isApplicationTransferred) {
                                                        appContext.getString(R.string.staff_application_transferred, failure.message)
                                                    } else appContext.getString(R.string.staff_revoke_draft_preserved)
                                                }
                                            }
                                        } else if (coreUnavailable(failure)) openSaved(failure)
                                        else applyUnauthorized(failure)
                                    } catch (failure: Exception) { applyUnauthorized(failure) }
                                    finally { loading = false }
                                }
}
    val emergencyAlerts = remember(readinessRefreshKey, session?.login) { ru.urbelyx.staff.push.EmergencyAlerts.of(appContext) }
    /** Над списком заявок: сначала сигналы, потом отчёты. Выше всего — что телефон об аварии не скажет. Свой отчёт работник видит в «Отчётах» — второй раз о нём не пишем. */
    fun listSlot(reportsTitle: String, part: ListPart = ListPart.ALL): (@Composable () -> Unit)? {
        // Передача с кнопками уже стоит в списке передач: сигнал о ней рядом был бы повтором.
        val shown = if (staffSession == null) signals.mine.filter { it.kind != "report_confirm" }
            else signals.mine.filterNot { signal -> signal.kind.startsWith(HANDOVER_SIGNAL) && handoverInbox.any { it.id == signal.subjectId } }
                .filter { part == ListPart.ALL || SignalTexts.goingOn(it) == (part == ListPart.FIRST) }
        val reportList = if (part == ListPart.REST) null else reportsSlot(reportsTitle, reports.waiting)
        // Сообщение о сделанном показываем один раз и там, где нажали.
        val messageHere = part == ListPart.ALL || signals.aboutAlarm == (part == ListPart.FIRST)
        val message = messageHere && (signals.notice != null || signals.error != null)
        val deaf = part != ListPart.REST && emergencyAlerts != ru.urbelyx.staff.push.EmergencyAlerts.HEARD
        if (shown.isEmpty() && !message && reportList == null && !deaf) return null
        val actions = SignalActions(signalActions.act) { signal ->
            val known = applications.firstOrNull { staffSession == null && it.id == signal.taskNumber && !signal.kind.startsWith("report_") }
            if (known != null) openWorkerTask(known) else signalActions.open(signal)
        }
        return { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (deaf) EmergencyAlertsNote(emergencyAlerts) { onOpenReadinessSetting(emergencyAlertsSetting(emergencyAlerts)) }
            SignalBlock("Сигналы", shown, signals, actions, onAll = if (staffSession != null) ({ showSignals(SignalTab.MINE) }) else null, messages = messageHere)
            reportList?.invoke()
        } }
    }
    // Нажали на уведомление: открыть заявку (или главный экран). До входа запрос ждёт, после — выполняется один раз.
    LaunchedEffect(pushOpen, session?.login, staffSession?.id) {
        val open = pushOpen ?: return@LaunchedEffect
        if (session == null || token == null) return@LaunchedEffect
        // Сначала забираем уведомление, потом открываем в scope экрана: pushOpen — ключ этого эффекта, и после
        // onPushOpenHandled() эффект перезапускается и отменял бы свою же загрузку (отмена показывалась как ошибка).
        onPushOpenHandled()
        val applicationId = open.applicationId
        scope.launch { when {
            open.screen == "resident_chat" -> { area = StaffArea.HOME; notice = appContext.getString(R.string.staff_push_resident_chat_hint) }
            open.screen == "login_request" -> loginRequestCheck++
            open.screen == "offers" -> { selected = null; area = StaffArea.HOME; refreshOffers() }
            open.screen == "report" && open.requestId.isNotBlank() -> token?.let { reports.load(it, open.requestId, ::applyUnauthorized) }
            open.type.startsWith(HANDOVER_SIGNAL) && staffSession != null -> showHandovers()
            // Сводка и сигнал не о заявке (например, об отключении) открывают раздел «Сигналы».
            open.type == "digest" && staffSession != null -> showSignals(SignalTab.DIGEST)
            open.signalId.isNotBlank() && applicationId == null && staffSession != null -> showSignals(SignalTab.MINE)
            open.screen == "application" && applicationId != null && staffSession != null -> {
                loading = true
                try { openStaffApplication(applicationId) } catch (failure: Exception) {
                    // Сигнал прав не добавляет: заявку другой службы ядро не откроет, но сам сигнал человек увидеть и принять может.
                    if (open.signalId.isNotBlank() && (failure as? WorkerApiException)?.status.let { it == 403 || it == 404 }) showSignals(SignalTab.MINE) else applyUnauthorized(failure)
                } finally { loading = false }
            }
            open.screen == "application" && applicationId != null -> {
                val known = applications.firstOrNull { it.id == applicationId }
                    ?: runCatching { refreshList(); applications.firstOrNull { it.id == applicationId } }.getOrNull()
                if (known != null) openWorkerTask(known) else area = StaffArea.WORK
            }
            else -> area = StaffArea.HOME
        } }
    }
    /** Ответ на предложение. Отказ ядра («уже взял другой») показываем его словами и сразу обновляем список. */
    fun answerOffer(offer: ru.urbelyx.staff.network.WorkerOffer, reason: ru.urbelyx.staff.network.OfferDeclineReason?) {
        val activeApi = api ?: return
        val activeToken = token ?: return
        if (offers.busy != null) return
        scope.launch {
            error = null; notice = null
            quietRefresh.outdated()
            try {
                if (reason == null) {
                    val mine = offers.accept(activeApi, activeToken, offer)
                    applications = applications.filterNot { it.id == mine.id } + mine
                } else offers.decline(activeApi, activeToken, offer, reason)
                ru.urbelyx.staff.offline.NewWorkCheckWorker.dismissOffer(appContext, offer.number)
                notice = appContext.getString(if (reason == null) R.string.staff_offer_accepted else R.string.staff_offer_declined, offer.number)
                // Заявка уже моя: сбой обновления списка этого не отменяет.
                if (reason == null) runCatching { refreshList() }
            } catch (failure: IOException) { error = appContext.getString(R.string.staff_offer_offline) }
            catch (failure: WorkerApiException) {
                if (failure.status == 409 || failure.status == 404) {
                    ru.urbelyx.staff.offline.NewWorkCheckWorker.dismissOffer(appContext, offer.number)
                    refreshOffers(); error = failure.message
                } else applyUnauthorized(failure)
            } catch (failure: Exception) { applyUnauthorized(failure) }
        }
    }
    // При возвращении в приложение предложения приходят вместе со списком (refreshListQuietly).
    LaunchedEffect(session?.login) { if (session == null) offers.clear() else refreshOffers() }
    fun answerLoginRequest(request: ru.urbelyx.staff.network.PanelLoginRequest, number: String?) {
        val activeApi = staffApi ?: return
        val activeToken = token ?: return
        scope.launch {
            loginRequestBusy = true
            try {
                withContext(Dispatchers.IO) { activeApi.decideLogin(activeToken, request.id, number) }
                notice = appContext.getString(if (number != null) R.string.staff_login_confirm_approved else R.string.staff_login_confirm_denied)
            } catch (failure: WorkerApiException) {
                if (failure.status == 409 || failure.status == 404) notice = appContext.getString(R.string.staff_login_confirm_gone)
                else applyUnauthorized(failure)
            } catch (failure: Exception) { applyUnauthorized(failure) }
            finally { loginRequestBusy = false; loginRequest = null; loginRequestCheck++ }
        }
    }
    // Ждущие входы в панель: после входа, по push «Вход в панель» и при каждом возвращении в приложение.
    // Ядро отвечает только доверенному телефону (иначе пусто). Ошибки сети не мешают работе — проверим в следующий раз.
    LaunchedEffect(staffSession?.id, readinessRefreshKey, loginRequestCheck) {
        val activeApi = staffApi ?: return@LaunchedEffect
        val activeToken = token ?: return@LaunchedEffect
        if (staffSession == null) { loginRequest = null; return@LaunchedEffect }
        val pending = runCatching { withContext(Dispatchers.IO) { activeApi.loginRequests(activeToken) } }.getOrNull() ?: return@LaunchedEffect
        loginRequest = pending.firstOrNull()
    }
    // Открытая заявка исполнителя переживает пересоздание экрана: поворот, смену темы и шрифта, выгрузку приложения
    // системой (на недорогих телефонах — пока открыта камера). Раньше после этого открывался список: сотрудник терял
    // место, а снятое фото не прикреплялось — экран заявки, которому камера возвращает снимок, не был открыт.
    var savedTaskId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Long?>(null) }
    var restoringTask by remember { mutableStateOf(savedTaskId != null) }
    LaunchedEffect(applications, restoringTask, session?.login) {
        if (!restoringTask || session == null || selected != null) return@LaunchedEffect
        if (applications.isEmpty()) return@LaunchedEffect
        restoringTask = false
        taskToRestore(savedTaskId, applications)?.let(openWorkerTask)
    }
    LaunchedEffect(selected?.application?.id, restoringTask) {
        if (!restoringTask) savedTaskId = selected?.application?.id
    }
    ru.urbelyx.staff.design.ui.StaffUiTheme(dark = androidx.compose.foundation.isSystemInDarkTheme()) {
    // Новое состояние меню на каждый вход: до входа меню пустое, и Material 3 иначе оставляет его выдвинутым,
    // когда после входа появляется содержимое (ширина меняется с 0 на 300 dp).
    val drawerState = androidx.compose.runtime.key(session?.login, staffSession?.id) { androidx.compose.material3.rememberDrawerState(androidx.compose.material3.DrawerValue.Closed) }
    val (openMenu, closeMenu) = rememberMenuActions(drawerState)
    // Системная «Назад»: шаг вверх по экранам, как стрелка в шапке; с главного списка — свернуть приложение (BackNavigation.kt).
    val workersOnScreen by rememberWorkersShown({ staffSession }, { workersOpen }, { area })
    KeepAway(on = staffSession?.hasModule(AWAY_SECTION) == true && staffApi != null && token != null && !offlineMode && area in setOf(StaffArea.HOME, StaffArea.WORK) && foremanSelected == null &&
        !workersOnScreen && signals.tab == null && !sectionState.isOpen && reports.open == null && !newTask.shownTo(staffSession?.id?.toString()) && !panel.shownTo(staffSession?.id?.toString()),
        state = panel.away, source = { CoreAwaySource(staffApi!!, token!!) }, onSignedOut = ::applyUnauthorized, signInOpen = signInProblem == null)
    val backStep = backStep(
        signedIn = session != null, syncSheetOpen = syncSheetOpen, menuOpen = drawerState.isOpen, showReadiness = showReadiness, area = area,
        staffApplicationOpen = foremanSelected != null, workersOpen = workersOnScreen && !(workersAreHome(staffSession) && workerCard == null), workerCardOpen = workerCard != null,
        workerTaskOpen = selected != null,
        sectionOpen = staffSession != null && sectionState.isOpen, sectionCardOpen = sectionState.card != null, reportOpen = reports.open != null,
        signalsOpen = staffSession != null && signals.tab != null, newTaskOpen = newTask.shownTo(staffSession?.id?.toString()), panelOpen = panel.shownTo(staffSession?.id?.toString()),
    )
    androidx.activity.compose.BackHandler(enabled = backStep != null) {
        when (backStep) {
            BackStep.CLOSE_SYNC_SHEET -> syncSheetOpen = false
            BackStep.CLOSE_MENU -> closeMenu()
            BackStep.CLOSE_READINESS -> showReadiness = false
            BackStep.CLOSE_REPORT -> reports.close()
            BackStep.CLOSE_STAFF_APPLICATION -> {
                foremanSelected = null; foremanAssigneePickerOpen = false; error = null; notice = null
                reviewReports = emptyList(); reviewHistory = emptyList(); reviewPhotos = emptyMap()
            }
            BackStep.CLOSE_NEW_TASK -> { newTask.close(); error = null; notice = null }
            BackStep.CLOSE_SIGNALS -> signals.close()
            BackStep.CLOSE_SECTION_CARD -> sectionState.closeCard()
            BackStep.CLOSE_SECTION -> { sectionState.close(); area = StaffArea.WORK; error = null; notice = null }
            BackStep.CLOSE_PANEL -> { if (!panel.back()) { panel.close(); area = StaffArea.WORK }; error = null; notice = null }
            BackStep.CLOSE_WORKER_CARD -> { workerCard = null; error = null; notice = null }
            BackStep.CLOSE_WORKERS -> { workersOpen = false; area = StaffArea.WORK; error = null; notice = null }
            BackStep.CLOSE_WORKER_TASK -> { selected = null; error = null; notice = null }
            BackStep.TO_MAIN_LIST -> { area = StaffArea.WORK; error = null; notice = null }
            null -> Unit
        }
    }
    androidx.compose.material3.ModalNavigationDrawer(
        drawerState = drawerState,
        // Меню открывается только кнопкой в шапке; свайпом его можно лишь закрыть. Иначе любое горизонтальное
        // движение по списку случайно выдвигало меню, и следующее нажатие уходило в затемнение.
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            if (session != null && staffSession == null) {
                // Пункты меню — из модулей роли, доступных этой сессии (FeatureRegistry).
                ru.urbelyx.staff.design.ui.RoleDrawerSheet(
                    ru.urbelyx.staff.model.StaffSession.worker(session!!.login, session!!.displayName),
                    selected = if (area == StaffArea.MORE) ru.urbelyx.staff.model.Destination.MORE else ru.urbelyx.staff.model.Destination.MY_TASKS,
                    name = session!!.displayName.ifBlank { session!!.login },
                    roleLine = "Исполнитель",
                    onSelect = { closeMenu(); area = if (it == ru.urbelyx.staff.model.Destination.MORE) StaffArea.MORE else StaffArea.WORK },
                    pending = pendingSummary.waiting,
                    onPending = { closeMenu(); syncSheetOpen = true },
                    version = "${Brand.NAME} $appVersionName",
                )
            } else if (session != null && staffSession != null) {
                val staff = staffSession!!
                val roleSession = ru.urbelyx.staff.model.StaffSession.staff(staff.login, staff.displayName, staff.capabilities, staff.id, staff.departmentIds, staff.modules.map { it.id })
                val reviewing = queueFilter == "awaiting_review" && roleSession.has(ru.urbelyx.staff.model.Capability.COMPLETION_REVIEW)
                val reload: () -> Unit = { scope.launch { loading = true; try { refreshForemanList() } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false } } }
                ru.urbelyx.staff.design.ui.RoleDrawerSheet(
                    roleSession,
                    sections = listOf(ru.urbelyx.staff.design.ui.DrawerSection(SIGNALS_SECTION, "Сигналы", "signal")) + staff.modules.filter { it.isServerView || it.isPanel }.sortedBy { it.order }
                        .map { ru.urbelyx.staff.design.ui.DrawerSection(it.id, it.title.orEmpty(), it.icon) },
                    selectedSection = if (signals.tab != null) SIGNALS_SECTION else panel.section ?: sectionState.sectionId,
                    onSection = section@{ id ->
                        closeMenu()
                        if (id == SIGNALS_SECTION) { showSignals(SignalTab.MINE); return@section }
                        signals.close()
                        workersOpen = false; workerCard = null; foremanSelected = null; area = StaffArea.WORK; error = null; notice = null
                        if (staff.modules.any { it.id == id && it.isPanel }) { sectionState.close(); panel.open(staff.id.toString(), id); return@section }
                        panel.close()
                        sectionState.open(id)
                        runSection { activeApi, activeToken -> sectionState.reload(activeApi, activeToken, sectionFailure) }
                    },
                    selected = when {
                        workersOnScreen -> ru.urbelyx.staff.model.Destination.WORKERS
                        area == StaffArea.MORE -> ru.urbelyx.staff.model.Destination.MORE
                        reviewing -> ru.urbelyx.staff.model.Destination.REVIEW
                        else -> ru.urbelyx.staff.model.Destination.QUEUE
                    },
                    name = staff.displayName.ifBlank { staff.login },
                    roleLine = foremanDepartments.filter { it.id in staff.departmentIds }.joinToString(", ") { it.name }.ifBlank { null },
                    onSelect = { destination ->
                        closeMenu()
                        sectionState.close()
                        panel.close()
                        signals.close()
                        workersOpen = destination == ru.urbelyx.staff.model.Destination.WORKERS
                        if (workersOpen) { workerCard = null; area = StaffArea.WORK; scope.launch { loading = true; try { refreshWorkers() } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false } } }
                        else when (destination) {
                            ru.urbelyx.staff.model.Destination.MORE -> area = StaffArea.MORE
                            ru.urbelyx.staff.model.Destination.REVIEW -> { area = StaffArea.WORK; if (queueFilter != "awaiting_review") { queueFilter = "awaiting_review"; reload() } }
                            else -> { area = StaffArea.WORK; if (queueFilter == "awaiting_review") { queueFilter = "active"; reload() } }
                        }
                    },
                    pending = staffPendingSummary.waiting,
                    onPending = { closeMenu(); syncSheetOpen = true },
                    version = "${Brand.NAME} $appVersionName",
                )
            }
            // До входа — пустое меню той же ширины: размер меню не меняется после входа.
            if (session == null) androidx.compose.material3.ModalDrawerSheet(Modifier.width(300.dp)) { }
        },
    ) {
        Box(Modifier.fillMaxSize()) {
        /** Выход. Неотправленное остаётся на телефоне и ждёт этого же человека, поэтому сначала говорим о нём: там могли быть слова об опасности. */
        fun signOut(sure: Boolean = false) {
            if (!sure && (staffPendingSummary.waiting > 0 && staffSession != null || pendingSummary.waiting > 0 && staffSession == null)) { signOutAsked = true; return }
            signOutAsked = false
            val staff = staffSession != null
            val leaving = token ?: return
            scope.launch {
                busy = true
                // Запоминаем выход до запроса: без связи ядро узнает о нём позже само, а не никогда.
                try { withContext(Dispatchers.IO) { val pending = ru.urbelyx.staff.offline.PendingSignOuts(appContext); val kept = pending.add(leaving, baseUrl); ru.urbelyx.staff.offline.SignOutWorker.schedule(appContext); ru.urbelyx.staff.push.StaffPush.unregister(appContext, baseUrl, leaving, if (staff) "staff" else "worker", appVersionName); if (staff) staffApi?.logout(leaving) else api?.logout(leaving); kept?.let(pending::remove) } } catch (_: Exception) { }
                forgetSignedOut()
                vault.clear(); token = null; session = null; staffSession = null; newTask.clear(); panel.clear(); applications = emptyList(); foremanApplications = emptyList(); foremanCounts = emptyMap()
                handoverInbox = emptyList(); handoverNotice = null; selected = null; foremanSelected = null; area = StaffArea.HOME; sectionState.close(); busy = false
                // Следующий вошедший не должен читать сообщения прежнего.
                notice = null; error = null; foremanAssignees = emptyList()
            }
        }
        // Очередь читает само окно. Прочитанная прямо здесь, она мешала содержимому экрана обновиться, и в карточке пропадали кнопки действий.
        SignOutWarning(signOutAsked, waiting = { if (staffSession != null) staffPendingSummary.waiting else pendingSummary.waiting },
            onStay = { signOutAsked = false }, onSignOut = { signOut(sure = true) })
        Scaffold(
            containerColor = ru.urbelyx.staff.design.ui.staffPalette.canvas,
            topBar = {
                val workerView = session != null && staffSession == null && area != StaffArea.MORE
                val report = reports.open
                if (session != null && report != null) {
                    ru.urbelyx.staff.design.ui.TopBar("Отчёт по №${report.taskNumber}", report.workTypeTitle.ifBlank { null }, onBack = { reports.close() }, backTag = "report_back")
                } else if (workerView && selected != null) {
                    ru.urbelyx.staff.design.ui.TopBar(selected!!.application.publicNumber, selected!!.application.topic, onBack = { selected = null; error = null; notice = null }) {
                        ru.urbelyx.staff.design.ui.NetworkChip(offline = offlineMode, stale = listStale, pending = pendingSummary.waiting, failed = pendingSummary.problems, onClick = { syncSheetOpen = true })
                    }
                } else if (workerView) {
                    val age = dataAt?.takeIf { offlineMode || listStale }?.let { "данные на ${dataTime(it)}" }
                    ru.urbelyx.staff.design.ui.TopBar(stringResource(R.string.staff_my_applications), listOfNotNull(age, session!!.displayName.ifBlank { session!!.login }).joinToString(" · "), onMenu = openMenu) {
                        ru.urbelyx.staff.design.ui.NetworkChip(offline = offlineMode, stale = listStale, pending = pendingSummary.waiting, failed = pendingSummary.problems, onClick = { syncSheetOpen = true })
                        IconButton(onClick = {
                            scope.launch {
                                loading = true; error = null
                                try { refreshList() } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false }
                            }
                        }, enabled = !loading, modifier = Modifier.testTag("refresh_work")) { Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.staff_refresh)) }
                    }
                } else if (session != null && staffSession != null && area != StaffArea.MORE && foremanSelected != null) {
                    ru.urbelyx.staff.design.ui.TopBar(foremanSelected!!.publicNumber, foremanSelected!!.topic, onBack = {
                        foremanSelected = null; foremanAssigneePickerOpen = false; error = null; notice = null
                        reviewReports = emptyList(); reviewHistory = emptyList(); reviewPhotos = emptyMap()
                    }) { ru.urbelyx.staff.design.ui.NetworkChip(offline = offlineMode, stale = listStale, pending = staffPendingSummary.waiting, failed = staffPendingSummary.problems, onClick = { syncSheetOpen = true }) }
                } else if (session != null && newTask.shownTo(staffSession?.id?.toString())) {
                    StateTopBar("Новая заявка", null, HeaderNetwork(offlineMode, listStale, staffPendingSummary.waiting, staffPendingSummary.problems, dataAt), onNetwork = { syncSheetOpen = true },
                        onBack = { newTask.close(); error = null; notice = null }, backTag = "new_task_back")
                } else if (session != null && staffSession != null && signals.tab != null) {
                    ru.urbelyx.staff.design.ui.TopBar("Сигналы", session!!.displayName.takeIf { it.isNotBlank() }, onMenu = openMenu) {
                        ru.urbelyx.staff.design.ui.NetworkChip(offline = offlineMode || signals.stale && signals.unreachable, stale = listStale || signals.stale, pending = staffPendingSummary.waiting, failed = staffPendingSummary.problems, onClick = { syncSheetOpen = true })
                        IconButton(onClick = { scope.launch { token?.let { signals.refresh(it) } } }, modifier = Modifier.testTag("refresh_signals")) { Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.staff_refresh)) }
                    }
                } else if (session != null && panel.shownTo(staffSession?.id?.toString())) {
                    PanelTopBar(panel, staffSession!!.modules, session!!.displayName, HeaderNetwork(offlineMode, listStale, staffPendingSummary.waiting, staffPendingSummary.problems),
                        onNetwork = { syncSheetOpen = true }, onMenu = openMenu)
                } else if (session != null && staffSession != null && sectionState.isOpen) {
                    val sectionTitle = staffSession!!.modules.firstOrNull { it.id == sectionState.sectionId }?.title ?: sectionState.page?.title.orEmpty()
                    if (sectionState.card != null) ru.urbelyx.staff.design.ui.TopBar(sectionTitle, null, onBack = { sectionState.closeCard() }, backTag = "section_card_back") {
                        ru.urbelyx.staff.design.ui.NetworkChip(offline = offlineMode, stale = listStale, pending = staffPendingSummary.waiting, failed = staffPendingSummary.problems, onClick = { syncSheetOpen = true })
                    } else ru.urbelyx.staff.design.ui.TopBar(sectionTitle, session!!.displayName.takeIf { it.isNotBlank() }, onMenu = openMenu) {
                        ru.urbelyx.staff.design.ui.NetworkChip(offline = offlineMode, stale = listStale, pending = staffPendingSummary.waiting, failed = staffPendingSummary.problems, onClick = { syncSheetOpen = true })
                        IconButton(onClick = { runSection { activeApi, activeToken -> sectionState.reload(activeApi, activeToken, sectionFailure) } },
                            enabled = !sectionState.loading, modifier = Modifier.testTag("refresh_section")) { Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.staff_refresh)) }
                    }
                } else if (session != null && staffSession != null && workersOnScreen) {
                    val card = workerCard
                    if (card != null) ru.urbelyx.staff.design.ui.TopBar("Исполнитель", card.worker.departments.joinToString(", ") { it.name }.ifBlank { null },
                        onBack = { workerCard = null; error = null; notice = null }, backTag = "worker_card_back") {
                        ru.urbelyx.staff.design.ui.NetworkChip(offline = offlineMode, stale = listStale, pending = staffPendingSummary.waiting, failed = staffPendingSummary.problems, onClick = { syncSheetOpen = true })
                    } else ru.urbelyx.staff.design.ui.TopBar("Исполнители",
                        listOf(foremanDepartments.firstOrNull { it.id == workersDepartmentId }?.name ?: "Все ЖЭУ", session!!.displayName).filter { it.isNotBlank() }.joinToString(" · "), onMenu = openMenu) {
                        ru.urbelyx.staff.design.ui.NetworkChip(offline = offlineMode, stale = listStale, pending = staffPendingSummary.waiting, failed = staffPendingSummary.problems, onClick = { syncSheetOpen = true })
                        IconButton(onClick = {
                            scope.launch {
                                loading = true; error = null
                                try { refreshWorkers() } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false }
                            }
                        }, enabled = !loading, modifier = Modifier.testTag("refresh_workers")) { Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.staff_refresh)) }
                    }
                } else if (session != null && staffSession != null && area != StaffArea.MORE) {
                    val departmentName = if (foremanDepartmentId == ru.urbelyx.staff.network.ALL_SERVICES) ALL_SERVICES_TITLE else foremanDepartments.firstOrNull { it.id == foremanDepartmentId }?.name.orEmpty()
                    StateTopBar(
                        if (queueFilter == "awaiting_review") "На проверке" else "Очередь",
                        listOf(departmentName, session!!.displayName).filter { it.isNotBlank() }.joinToString(" · "),
                        HeaderNetwork(offlineMode, listStale, staffPendingSummary.waiting, staffPendingSummary.problems, dataAt), onNetwork = { syncSheetOpen = true },
                        onMenu = openMenu,
                    ) {
                        if (CREATE_CAPABILITY in staffSession!!.capabilities) IconButton(onClick = { error = null; notice = null; newTask.openFor(staffSession!!.id.toString()) },
                            modifier = Modifier.testTag("new_task")) { Icon(Icons.Default.Add, contentDescription = "Новая заявка") }
                        IconButton(onClick = {
                            scope.launch {
                                loading = true; error = null
                                try { refreshForemanList() } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false }
                            }
                        }, enabled = !loading, modifier = Modifier.testTag("refresh_work")) { Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.staff_refresh)) }
                    }
                } else if (session != null) {
                    // Shared look: the same TopBar as the work screens, with the network chip; tags kept for E2E.
                    val detailOpen = selected != null || foremanSelected != null
                    ru.urbelyx.staff.design.ui.TopBar(
                        foremanSelected?.publicNumber ?: selected?.application?.publicNumber ?: stringResource(area.labelRes),
                        session?.displayName?.takeIf { !detailOpen && it.isNotBlank() },
                        onBack = if (detailOpen) ({ selected = null; foremanSelected = null; error = null; notice = null }) else null,
                        onMenu = if (detailOpen) null else openMenu,
                    ) {
                        ru.urbelyx.staff.design.ui.NetworkChip(offline = offlineMode, stale = listStale, pending = if (staffSession != null) staffPendingSummary.waiting else pendingSummary.waiting, failed = if (staffSession != null) staffPendingSummary.problems else pendingSummary.problems, onClick = { syncSheetOpen = true })
                        if (!detailOpen && area == StaffArea.WORK) IconButton(onClick = {
                            scope.launch {
                                loading = true; error = null
                                try { if (staffSession != null) refreshForemanList() else refreshList() } catch (failure: Exception) { applyUnauthorized(failure) }
                                finally { loading = false }
                            }
                        }, enabled = !loading, modifier = Modifier.testTag("refresh_work")) { Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.staff_refresh)) }
                        if (!detailOpen && area == StaffArea.MORE) TextButton(onClick = {
                            signOut()
                        }, enabled = !busy, modifier = Modifier.testTag("logout")) { Text(stringResource(R.string.staff_sign_out), color = ru.urbelyx.staff.design.ui.staffPalette.onBar, fontWeight = FontWeight.SemiBold) }
                    }
                }
            },
        ) { insets ->
            // Плавная смена экранов: новый экран проявляется за 160 мс (одна копия экрана, без двойной отрисовки).
            val screenKey = listOf(staffSession != null, area, selected?.application?.id, foremanSelected?.id, workersOnScreen, workerCard?.worker?.id, showReadiness,
                sectionState.sectionId, sectionState.card != null, reports.open?.id, signals.tab != null, newTask.shownTo(staffSession?.id?.toString()), panel.section, panel.card)
            // Порядок строк списки сторожат сами. Здесь остальное, что меняется на открытом экране само и двигает кнопки: сигналы, предложения, списки заявок, передачи, отчёты, сообщения.
            val wordsStuck = rememberWordsStuck(if (staffSession != null) staffPendingSummary else pendingSummary, selected?.application?.id ?: foremanSelected?.id, offlineMode)
            val offlineNotice: (@Composable () -> Unit)? = foremanSelected?.takeIf { offlineMode }?.let { opened -> @Composable { SavedCardNotice(cardAt, cardWhole, wordsStuck, opened.departmentPhone) } }
            val alarmNotSent: (@Composable () -> Unit)? = foremanSelected?.takeIf { wordsStuck }?.let { opened -> @Composable { DangerByPhone(stuck = true, departmentPhone = opened.departmentPhone) } }
            // Под открытым разделом очереди не видно: её обновление кнопок здесь не двигает и нажатие отнимать не должно.
            val queueRows = if (panel.shownTo(staffSession?.id?.toString()) && foremanSelected == null) null else applications.rows() to foremanApplications.rows()
            val places = listOf(signals.mine.look(), signals.ofTask.look(), signals.list?.look(), signals.stale, signals.error, signals.notice,
                offers.items.map { it.key }, queueRows, handoverInbox.map { it.id to it.state }, workersList.map { it.id },
                reports.waiting.map { it.id }, reports.ofTask.map { it.id }, selected?.application?.status, foremanSelected?.let { it.status to it.priority },
                error, notice, handoverNotice, offlineMode, wordsStuck, newAlarms.map { it.id }, alarmInOpenCard, panel.look(), houseNow.look())
            // Клавиатура сжимает любой экран, а не закрывает его: поле, в котором печатают, и кнопка под ним остаются на виду.
            Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding().settledTaps(screenKey, places)) {
                androidx.compose.runtime.key(screenKey) { ru.urbelyx.staff.design.ui.FadeIn {
                if (pendingAppUpdate != null) {
                    val update = pendingAppUpdate!!
                    AlertDialog(
                        onDismissRequest = { if (!update.mandatory) { dismissedAppUpdateVersion = update.version; pendingAppUpdate = null } },
                        title = { Text(if (update.mandatory) "Требуется обновление" else "Доступно обновление") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("${Brand.NAME} ${update.version}")
                                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                                    items(update.changelog.size) { index -> Text("• ${update.changelog[index]}") }
                                }
                            }
                        },
                        confirmButton = { Button(onClick = { onInstallUpdate(update) }) { Text("Скачать и установить") } },
                        dismissButton = { if (!update.mandatory) TextButton(onClick = { dismissedAppUpdateVersion = update.version; pendingAppUpdate = null }) { Text("Позже") } },
                    )
                }
                // Один путь входа для логина с паролем и для кода от мастера: одинаковая сессия, офлайн-профиль и ошибки.
                val runSignIn: (Boolean, suspend (StaffAppLoginApi, String?) -> StaffAppLoginResult) -> Job = { byCode, call ->
                            scope.launch {
                                error = null
                                loading = true
                                try {
                                    val activeLoginApi = appLoginApi ?: throw IllegalArgumentException(appContext.getString(R.string.staff_no_server_profile))
                                    val challenge = loginTotpChallenge
                                    val signedIn = withContext(Dispatchers.IO) { call(activeLoginApi, challenge) }
                                    loginTotpRequired = false
                                    loginTotpChallenge = null
                                    if (signedIn.staffSession != null) {
                                        val staff = requireNotNull(signedIn.staffSession)
                                        val activeApi = staffApi ?: throw IllegalArgumentException(appContext.getString(R.string.staff_no_server_profile))
                                        vault.writeMobileSession(staff.token, baseUrl, "staff")
                                        profileKey = null
                                        token = staff.token
                                        staffSession = staff
                                        staffProfileKey = withContext(Dispatchers.IO) { offlineRepository.staffProfileKey(baseUrl, staff.id) }
                                        ownWorkKey = withContext(Dispatchers.IO) { offlineRepository.openOwnWork(baseUrl, staff.login, staff.displayName) }
                                        scheduleStaffSync()
                                        session = WorkerSession(staff.token, staff.login, staff.displayName)
                                        foremanDepartments = withContext(Dispatchers.IO) { activeApi.departments(staff.token) }
                                        foremanDepartmentId = null; foremanListScope = null
                                        // Вкладку выбирал прежний человек.
                                        queueFilter = "active"
                                        foremanApplications = emptyList(); foremanCounts = emptyMap()
                                        workersOpen = false; workerCard = null; workersList = emptyList(); workersDepartmentId = null
                                        area = if (staff.capabilities.contains("application.completion_review")) StaffArea.WORK else StaffArea.HOME
                                        refreshForemanList()
                                    } else if (signedIn.workerSession != null) {
                                        val worker = requireNotNull(signedIn.workerSession)
                                        val activeApi = apiFactory(baseUrl)
                                        val key = withContext(Dispatchers.IO) { offlineRepository.saveProfile(baseUrl, worker.login, worker.displayName) }
                                        withContext(Dispatchers.IO) { offlineRepository.releaseProfileAfterLogin(key) }
                                        vault.writeSession(worker.token, baseUrl, key)
                                        profileKey = key
                                        token = worker.token
                                        staffSession = null
                                        session = worker
                                        offlineMode = false
                                        area = StaffArea.HOME
                                        try {
                                            val fresh = withContext(Dispatchers.IO) { activeApi.applications(worker.token) }
                                            applications = fresh
                                            withContext(Dispatchers.IO) { offlineRepository.saveApplications(key, fresh) }
                                            restoreCachedAssignments(key)
                                            // Действия, остановленные завершённой сессией, выше вернулись в очередь (releaseProfileAfterLogin),
                                            // но отправку никто не запускал: они ждали следующего обновления списка или паузы очереди.
                                            if (withContext(Dispatchers.IO) { offlineRepository.syncableCount(key) } > 0) {
                                                withContext(Dispatchers.IO) { runCatching { WorkerOutboxSyncWorker.sendNow(appContext, key, worker.login) } }
                                            }
                                        } catch (failure: IOException) {
                                            offlineMode = true
                                            restoreCachedAssignments(key)
                                        }
                                    } else throw IllegalStateException("Не удалось определить учётную запись")
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    android.util.Log.w("UrbelyxSignIn", "Sign-in failed: ${failure.javaClass.simpleName}: ${failure.message}")
                                    if (failure is StaffAppLoginException && failure.code == "totp_required") {
                                        loginTotpRequired = true
                                        loginTotpChallenge = failure.challengeToken
                                    } else if (failure is StaffAppLoginException && failure.code == "invalid_totp") {
                                        loginTotpRequired = true
                                        loginTotpChallenge = failure.challengeToken
                                    } else if (failure is StaffAppLoginException && failure.code == "totp_challenge_expired") {
                                        loginTotpRequired = false
                                        loginTotpChallenge = null
                                    } else if (failure is StaffAppLoginException && failure.code in setOf("login_locked", "totp_challenge_reused")) {
                                        loginTotpRequired = false
                                        loginTotpChallenge = null
                                    }
                                    error = if (failure is StaffAppLoginException && failure.code == "totp_required") null
                                        else if (failure is StaffAppLoginException && failure.code == "invalid_totp") appContext.getString(R.string.staff_error_totp)
                                        else if (failure is StaffAppLoginException && failure.status == 410) failure.message
                                        // Вход закрыт после неверных паролей: сервер сам говорит, сколько ждать.
                                        else if (failure is StaffAppLoginException && failure.status == 429 && failure.code in setOf("login_locked", "too_many_requests")) failure.message
                                        else if (byCode && failure is StaffAppLoginException && failure.status in setOf(400, 401)) appContext.getString(R.string.staff_error_code)
                                        else if ((failure is WorkerApiException && failure.status == 401) || (failure is StaffAppLoginException && failure.status == 401)) appContext.getString(R.string.staff_error_credentials)
                                        else signInClosedText(failure) ?: StaffLanguage.error(appContext, (failure as? WorkerApiException)?.status ?: (failure as? StaffAppLoginException)?.status, failure)
                                } finally { loading = false; messengerWait = null }
                                                        }
                }
                loginRequest?.let { request ->
                    // Окно — отдельное окно системы и легло бы поверх экрана блокировки: пока приложение заблокировано, не показываем.
                    if (session != null && staffSession != null && !appLocked) LoginConfirmDialog(request, busy = loginRequestBusy,
                        onPick = { number -> answerLoginRequest(request, number) }, onDeny = { answerLoginRequest(request, null) })
                }
                when {
                    session == null && restoringSession -> Box(Modifier.fillMaxSize().background(ru.urbelyx.staff.design.ui.staffPalette.canvas).testTag("session_restoring"), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.CircularProgressIndicator(color = ru.urbelyx.staff.design.ui.staffPalette.accent)
                    }
                    session == null -> LoginScreen(
                        loading = loading,
                        error = error,
                        totpRequired = loginTotpRequired,
                        prototypeEnabled = prototypeEnabled,
                        onOpenPrototype = onOpenPrototype,
                        onLogin = { login, password, totp ->
                            runSignIn(false) { api, challenge -> if (challenge == null) api.login(login.trim(), password) else api.completeTotp(challenge, totp) }
                        },
                        onCodeLogin = { code -> loginTotpRequired = false; loginTotpChallenge = null; runSignIn(true) { api, _ -> api.loginWithCode(code) } },
                        messengerChannels = messengerChannels,
                        messengerWait = messengerWait,
                        onCancelMessenger = { messengerJob?.cancel(); messengerJob = null; messengerWait = null },
                        onMessengerLogin = { channel ->
                            loginTotpRequired = false; loginTotpChallenge = null
                            val label = messengerChannels.firstOrNull { it.channel == channel }?.label ?: channel
                            messengerJob = runSignIn(false) { api, _ ->
                                val started = api.startMessengerLogin(channel)
                                withContext(Dispatchers.Main) {
                                    messengerWait = MessengerWait(started.matchCode, label)
                                    try { appContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(started.link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                    catch (_: android.content.ActivityNotFoundException) { error = appContext.getString(R.string.staff_messenger_no_app) }
                                }
                                // Ждём ответа в боте: опрос раз в 2 секунды, запрос на сервере живёт 5 минут.
                                val deadline = System.currentTimeMillis() + 5 * 60_000
                                var signedIn: StaffAppLoginResult? = null
                                while (signedIn == null) {
                                    if (System.currentTimeMillis() > deadline) throw StaffAppLoginException(410, "login_expired", "Время на подтверждение вышло. Начните вход заново.")
                                    delay(2_000)
                                    signedIn = api.pollMessengerLogin(started.requestToken)
                                }
                                signedIn
                            }
                        },
                    )
                    reports.open != null -> ReportScreen(
                        report = reports.open!!, userId = reportUser, busy = reports.busy, error = reports.error, notice = reports.notice,
                        loadPhoto = { photoId, small -> reports.photo(token!!, photoId, small) },
                        onAction = { action -> reports.open?.let { actOnReport(it, action) } },
                    )
                    foremanSelected == null && newTask.shownTo(staffSession?.id?.toString()) -> NewTaskScreen(
                        state = newTask, loadOptions = { cachedOffline({ staffApi!!.newTaskOptions(token!!) }, { staffLists.saveNewTaskOptions(it, this) }) { staffLists.newTaskOptions(it) } }, findHouses = { query -> staffApi!!.findHouses(token!!, query) },
                        offline = offlineMode, noAnswer = newTask.draft.sent != null && newTask.error != null,
                        servicePhone = foremanApplications.map { it.departmentPhone }.filter { it.isNotBlank() }.distinct().singleOrNull().orEmpty(), onSend = ::sendNewTask,
                        houseNow = housePlace?.takeIf { it.houseId != null && houseNowShown }?.let { place -> @Composable { HouseNowBlock(houseNow, place, ::openSignalTask, premise = newTask.draft.premise, inForm = true) } },
                    )
                    foremanSelected == null && staffSession != null && signals.tab != null -> SignalsScreen(
                        state = signals, actions = signalActions, onOpenTask = ::openSignalTask,
                        tabs = SignalTab.entries.filter {
                            when (it) { SignalTab.MINE -> true; SignalTab.DIGEST -> "signals.digest" in staffSession!!.capabilities; else -> "queue.read" in staffSession!!.capabilities }
                        },
                        onTab = { tab -> scope.launch { token?.let { signals.show(it, tab) } } },
                    )
                    foremanSelected != null -> if (staffSession?.capabilities?.contains("application.history.read") == true) {
                        AdsReviewScreen(
                            aiSuggestions = cardAiSuggestions, pendingAiIds = pendingAiDecisions.map { it.suggestionId }.toSet(),
                            onAiDecide = { suggestion, accept -> scope.launch { decideAiSuggestion(suggestion, accept) } },
                            application = foremanSelected!!, reports = reviewReports, history = reviewHistory, photos = reviewPhotos,
                            pending = pendingReview,
                            // Свою работу ядро принять не даст (own_work): кнопок «Принять» и «Вернуть» под ней нет.
                            canReview = staffSession?.let { "application.completion_review" in it.capabilitiesIn(foremanSelected?.departmentId) && foremanSelected?.assigneeUserId != it.id } == true,
                            loading = busy || loading, error = error, notice = notice,
                            onOpenPhoto = { attachmentId -> scope.launch {
                                busy = true; error = null
                                try { val bytes = withContext(Dispatchers.IO) { staffApi!!.attachment(token!!, foremanSelected!!.id, attachmentId) }; reviewPhotos = reviewPhotos + (attachmentId to bytes) }
                                catch (failure: Exception) { applyUnauthorized(failure) } finally { busy = false }
                            } },
                            onAccept = { report -> scope.launch { try {
                                val profile = staffSession ?: throw IllegalStateException("Сессия недоступна")
                                val key = staffProfileKey ?: offlineRepository.staffProfileKey(baseUrl, profile.id).also { staffProfileKey = it }
                                val operation = withContext(Dispatchers.IO) { offlineRepository.beginCompletionReview(key, foremanSelected!!.id, report.id, "accept", "", foremanSelected!!.version) }
                                pendingReviewOperations = withContext(Dispatchers.IO) { offlineRepository.pendingCompletionReviews(key) }
                                executeReview(operation)
                            } catch (failure: Exception) { error = StaffLanguage.error(appContext, (failure as? WorkerApiException)?.status, failure) } } },
                            onReturn = { report, reason -> scope.launch { try {
                                val profile = staffSession ?: throw IllegalStateException("Сессия недоступна")
                                val key = staffProfileKey ?: offlineRepository.staffProfileKey(baseUrl, profile.id).also { staffProfileKey = it }
                                val operation = withContext(Dispatchers.IO) { offlineRepository.beginCompletionReview(key, foremanSelected!!.id, report.id, "return", reason, foremanSelected!!.version) }
                                pendingReviewOperations = withContext(Dispatchers.IO) { offlineRepository.pendingCompletionReviews(key) }
                                executeReview(operation)
                            } catch (failure: Exception) { error = StaffLanguage.error(appContext, (failure as? WorkerApiException)?.status, failure) } } },
                            onRetry = { operation -> scope.launch { executeReview(operation) } },
                            extraActions = shownCardActions, alarm = signals.alarmOfTask,
                            offlineNotice = offlineNotice, alarmNotSent = alarmNotSent, reportsKnown = cardWhole, pendingAssignee = pendingAssigneeName.takeUnless { busy },
                            onBack = { foremanSelected = null; foremanAssigneePickerOpen = false; error = null; notice = null; reviewReports = emptyList(); reviewHistory = emptyList(); reviewPhotos = emptyMap() },
                            canAssign = staffSession?.capabilitiesIn(foremanSelected?.departmentId)?.contains("application.update") == true && !canClassify(foremanSelected!!, staffSession, offlineMode),
                            onAssigneePickerOpen = { foremanAssigneePickerOpen = true },
                            onLoadAssignees = { reloadAssignees() },
                        )
                    } else ForemanApplicationScreen(
                        application = foremanSelected!!,
                        extraActions = shownCardActions, offlineNotice = offlineNotice, alarmNotSent = alarmNotSent, pendingAssignee = pendingAssigneeName.takeUnless { busy },
                        aiSuggestions = cardAiSuggestions, pendingAiIds = pendingAiDecisions.map { it.suggestionId }.toSet(),
                        onAiDecide = { suggestion, accept -> scope.launch { decideAiSuggestion(suggestion, accept) } },
                        canAssign = staffSession?.capabilitiesIn(foremanSelected?.departmentId)?.contains("application.update") == true && !canClassify(foremanSelected!!, staffSession, offlineMode),
                        loading = busy || loading, error = error, notice = notice,
                        onAssigneePickerOpen = { foremanAssigneePickerOpen = true },
                        onLoadAssignees = { reloadAssignees() },
                        onBack = { foremanSelected = null; error = null; notice = null },
                    )
                    session != null && panel.shownTo(staffSession?.id?.toString()) -> PanelScreen(
                        panel, staffSession!!.modules, residents = remember(staffApi, token) { CoreResidents(staffApi!!, token!!) },
                        outages = remember(staffApi, token) { CoreOutagesSource(staffApi!!, token!!) }, journal = remember(staffApi, token) { CoreJournalSource(staffApi!!, token!!) }, standIns = remember(staffApi, token) { CoreStandInsSource(staffApi!!, token!!) },
                        away = remember(staffApi, token) { CoreAwaySource(staffApi!!, token!!) }, error = error, onTask = ::openSignalTask, onSignedOut = ::applyUnauthorized,
                    )
                    staffSession != null && session != null && sectionState.isOpen -> {
                        val card = sectionState.card
                        if (card != null) ServerSectionCardScreen(card, sectionState.error)
                        else ServerSectionListScreen(
                            state = sectionState, offline = offlineMode,
                            onSearch = { runSection { activeApi, activeToken -> sectionState.reload(activeApi, activeToken, sectionFailure) } },
                            onFilter = { id -> sectionState.filter = id; runSection { activeApi, activeToken -> sectionState.reload(activeApi, activeToken, sectionFailure) } },
                            onOpen = { row -> runSection { activeApi, activeToken -> sectionState.openItem(activeApi, activeToken, row.id, sectionFailure) } },
                            onMore = { runSection { activeApi, activeToken -> sectionState.loadMore(activeApi, activeToken, sectionFailure) } },
                        )
                    }
                    staffSession != null && session != null && workersOnScreen -> {
                        val card = workerCard
                        val canManage = card != null && staffSession!!.canEverywhere("workers.manage", card.worker.departments.map { it.id })
                        val workerPending = pendingStaffCommands.filter { it.path.startsWith("/workers") }
                        if (card == null) WorkersListScreen(
                            workers = workersList, departments = foremanDepartments, selectedDepartmentId = workersDepartmentId, loading = loading, error = error,
                            pending = workerPending, onlySection = workersAreHome(staffSession),
                            onDepartmentSelected = { id -> workersDepartmentId = id; scope.launch { loading = true; try { refreshWorkers() } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false } } },
                            onSelect = { item -> scope.launch { loading = true; error = null; notice = null; try { openWorker(item.id) } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false } } },
                            onDropPending = { command -> scope.launch { withContext(Dispatchers.IO) { offlineRepository.dropStaffCommand(command) } } },
                        ) else WorkerCardScreen(
                            card = card, canManage = canManage, peers = workersList, specialtiesCatalog = workerSpecialties,
                            pending = workerPending.filter { it.path.startsWith("/workers/${card.worker.id}/") }, busy = busy || loading, error = error, notice = notice,
                            canHandOut = staffSession!!.canAnywhere("application.update", card.worker.departments.map { it.id }),
                            onOpenApplication = { number -> openSignalTask(number) },
                            // «На связи» ядро меняет, когда график ведут во всех службах человека, отсутствие — хватает одной.
                            canReach = staffSession!!.canEverywhere("workers.schedule", card.worker.departments.map { it.id }),
                            canSchedule = staffSession!!.canAnywhere("workers.schedule", card.worker.departments.map { it.id }),
                            onAbsenceEnd = { absence, to -> scope.launch { runWorkerCommand("Срок отсутствия: ${card.worker.name}", "POST", "/workers/${card.worker.id}/absenceend",
                                org.json.JSONObject().put("absenceId", absence.id).put("expectedEndsAt", absence.endsAt).put("to", to)) { "Срок отсутствия изменён." } } },
                            onAbsenceRemove = { absence -> scope.launch { runWorkerCommand("Убрать отсутствие: ${card.worker.name}", "POST", "/workers/${card.worker.id}/absenceremove",
                                org.json.JSONObject().put("absenceId", absence.id)) { "Отметка убрана." } } },
                            onBack = { workerCard = null; error = null; notice = null },
                            onAvailability = { value -> scope.launch { runWorkerCommand("Доступность: ${card.worker.name}", "POST", "/workers/${card.worker.id}/availability",
                                org.json.JSONObject().put("availability", value)) { "Доступность сохранена." } } },
                            onAbsence = { kind, from, to, note -> scope.launch { runWorkerCommand("${if (kind == "sick") "Больничный" else "Отпуск"}: ${card.worker.name}", "POST", "/workers/${card.worker.id}/absence",
                                org.json.JSONObject().put("kind", kind).put("from", from).put("to", to).apply { if (note.isNotBlank()) put("note", note) }) { "Отсутствие записано в календарь." } } },
                            onSpecialties = { codes -> scope.launch { runWorkerCommand("Специальности: ${card.worker.name}", "PUT", "/workers/${card.worker.id}/specialties",
                                org.json.JSONObject().put("specialties", org.json.JSONArray(codes))) { "Специальности сохранены." } } },
                            onTransfer = { targetId, ids -> scope.launch { runWorkerCommand("Передача заявок: ${card.worker.name}", "POST", "/workers/${card.worker.id}/transfer",
                                org.json.JSONObject().put("targetWorkerId", targetId).apply { ids?.let { put("applicationIds", org.json.JSONArray(it)) } }) { result ->
                                    ru.urbelyx.staff.network.StaffTransferResult.from(result).summary() } } },
                            onTestChannel = { kind -> scope.launch {
                                busy = true; error = null; notice = null
                                try { withContext(Dispatchers.IO) { staffApi!!.testWorkerChannel(token!!, card.worker.id, kind) }; notice = "Проверочное сообщение отправлено." }
                                catch (failure: WorkerApiException) { if (failure.status == 401) applyUnauthorized(failure) else error = failure.message }
                                catch (_: IOException) { error = "Нет связи: проверить канал можно только онлайн." }
                                finally { busy = false }
                            } },
                            onUnlinkChannel = { kind -> scope.launch { runWorkerCommand("Отвязка канала: ${card.worker.name}", "DELETE", "/workers/${card.worker.id}/channels/$kind", null) { "Канал отвязан." } } },
                            onDropPending = { command -> scope.launch { withContext(Dispatchers.IO) { offlineRepository.dropStaffCommand(command) } } },
                            loginCode = workerLoginCode?.takeIf { it.first == card.worker.id }?.second,
                            onCloseLoginCode = { workerLoginCode = null },
                            onLoginCode = { scope.launch {
                                busy = true; error = null; notice = null
                                try { workerLoginCode = card.worker.id to withContext(Dispatchers.IO) { staffApi!!.workerLoginCode(token!!, card.worker.id) } }
                                catch (failure: WorkerApiException) { if (failure.status == 401) applyUnauthorized(failure) else error = failure.message }
                                catch (_: IOException) { error = "Нет связи: код входа выдаётся только онлайн." }
                                finally { busy = false }
                            } },
                        )
                    }
                    staffSession != null && session != null -> when (area) {
                        StaffArea.HOME, StaffArea.WORK -> ForemanQueueScreen(
                            applications = foremanApplications,
                            departments = foremanDepartments,
                            selectedDepartmentId = foremanDepartmentId,
                            loading = loading, error = error,
                            onDepartmentSelected = { selectedId -> if (selectedId != foremanDepartmentId) foremanCounts = emptyMap(); foremanDepartmentId = selectedId; scope.launch { loading = true; try { refreshForemanList() } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false } } },
                            filter = queueFilter,
                            showDispatchFilters = staffSession?.capabilities?.contains("queue.read") == true,
                            filterCounts = foremanCounts, cutFrom = foremanCutFrom,
                            listKnown = foremanListScope == "$foremanDepartmentId:$queueFilter", listState = queueListState, offline = offlineMode,
                            allServices = seesAllServices(staffSession, foremanDepartments),
                            pendingReviews = pendingReviewOperations,
                            reports = listSlot("Отчёты ждут"), alarmOpen = signals.mine.any(SignalTexts::goingOn),
                            reviewTop = listSlot("Отчёты ждут", ListPart.FIRST), reviewRest = listSlot("", ListPart.REST),
                            away = if (awayNoteShown(panel.away, offlineMode)) ({ AwayNote(panel.away) { panel.open(staffSession!!.id.toString(), AWAY_SECTION) } }) else null,
                            aiSuggestions = aiSuggestions, pendingAiIds = pendingAiDecisions.map { it.suggestionId }.toSet(), aiEnabled = !busy,
                            onAiDecide = { suggestion, accept -> scope.launch { decideAiSuggestion(suggestion, accept) } },
                            onAiOpen = { suggestion -> scope.launch { loading = true; error = null; try { openStaffApplication(suggestion.applicationId) } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false } } },
                            handovers = if (handoverInbox.isEmpty() && handoverNotice == null) null else ({ HandoverInbox(handoverInbox, !busy && !loading, handoverNotice, handoverActions) }),
                            onOpenPendingReview = { operation -> scope.launch { loading = true; error = null; try { openStaffApplication(operation.applicationId) } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false } } },
                            onFilter = { value -> queueFilter = value; scope.launch { loading = true; try { refreshForemanList() } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false } } },
                            onRefresh = { scope.launch { loading = true; try { refreshForemanList() } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false } } },
                            canAssign = staffSession?.capabilities?.contains("application.update") == true,
                            canReview = staffSession?.capabilities?.contains("application.completion_review") == true,
                            rightsIn = { departmentId -> staffSession?.capabilitiesIn(departmentId).orEmpty() },
                            // «Назначить» из списка: открываем заявку и сразу окно выбора исполнителя.
                            onAssign = { item ->
                                scope.launch {
                                    loading = true; error = null
                                    try {
                                        openStaffApplication(item.id)
                                        loadAssignees()
                                        foremanAssigneePickerOpen = true
                                    } catch (failure: Exception) { applyUnauthorized(failure) } finally { loading = false }
                                }
                            },
                            onSelect = { item ->
                                scope.launch {
                                    loading = true; error = null
                                    try {
                                        openStaffApplication(item.id)
                                    }
                                    catch (failure: Exception) { applyUnauthorized(failure) }
                                    finally { loading = false }
                                }
                            },
                        )
                        StaffArea.OBJECTS -> UnavailableCoreSection(appContext.getString(R.string.staff_nav_houses), appContext.getString(R.string.staff_houses_detail_unavailable))
                        StaffArea.MESSAGES -> UnavailableCoreSection(appContext.getString(R.string.staff_nav_messages), appContext.getString(R.string.staff_messages_detail_unavailable))
                        StaffArea.MORE -> if (showReadiness) AppReadinessScreen(readinessRefreshKey, onBack = { showReadiness = false }, onOpenSetting = onOpenReadinessSetting)
                        else WorkerProfileScreen(session!!, localLockEnabled, appVersionName, onChangeLocalLock, onReadiness = { showReadiness = true }, onLogout = {
                            signOut()
                        })
                    }
                    selected != null -> DetailScreen(
                        details = selected!!,
                        busy = busy || storingPhotos,
                        error = error,
                        notice = notice,
                        draft = cachedDraft?.takeIf { it.profileKey == profileKey },
                        queued = queuedOperations,
                        attachmentCount = attachmentCount,
                        offline = offlineMode,
                        accessRevoked = selectedAssignmentState == "REVOKED",
                        onBack = { selected = null; error = null; notice = null },
                        onStart = { id ->
                            scope.launch {
                                busy = true; error = null; notice = null
                                try {
                                    val key = profileKey ?: error("Профиль не подтверждён")
                                    val op = withContext(Dispatchers.IO) { offlineRepository.enqueueStart(key, selected!!.application) }
                                    WorkerOutboxSyncWorker.enqueue(appContext, key, session!!.login)
                                    noticeOperationId = op.operationId
                                    notice = appContext.getString(R.string.staff_saved_on_phone)
                                } catch (failure: Exception) { applyUnauthorized(failure) }
                                finally { busy = false }
                            }
                        },
                        onProgress = { id, report ->
                            scope.launch {
                                busy = true; error = null; notice = null
                                try {
                                    val key = profileKey ?: error("Профиль не подтверждён")
                                    val op = withContext(Dispatchers.IO) { offlineRepository.enqueueProgress(key, selected!!.application, report) }
                                    cachedDraft = withContext(draftWriter) { offlineRepository.draft(key, id) }
                                    WorkerOutboxSyncWorker.enqueue(appContext, key, session!!.login)
                                    noticeOperationId = op.operationId
                                    notice = appContext.getString(R.string.staff_saved_on_phone)
                                } catch (failure: Exception) { applyUnauthorized(failure) }
                                finally { busy = false }
                            }
                        },
                        onComplete = { id, report, fieldResult, performedAt ->
                            scope.launch {
                                busy = true; error = null; notice = null
                                try {
                                    val key = profileKey ?: error("Профиль не подтверждён")
                                    val op = withContext(Dispatchers.IO) { offlineRepository.enqueueCompletion(key, selected!!.application, report, fieldResult,
                                        performedAt = performedAt ?: System.currentTimeMillis(), keepPhotoIds = reports.photosToKeep(id, reportUser)) }
                                    WorkerOutboxSyncWorker.enqueue(appContext, key, session!!.login)
                                    noticeOperationId = op.operationId
                                    notice = appContext.getString(R.string.staff_saved_on_phone)
                                } catch (failure: Exception) { applyUnauthorized(failure) }
                                finally { busy = false }
                            }
                        },
                        onDraftChanged = { progress, completion ->
                            val key = profileKey
                            val id = selected?.application?.id
                            if (key != null && id != null) scope.launch(draftWriter) { offlineRepository.saveDraftText(key, id, progress, completion) }
                        },
                        onPhotosSelected = ::storePhotos,
                        createCameraCaptureUri = createCameraCaptureUri,
                        cleanupCameraCapture = cleanupCameraCapture,
                        takePendingCameraCapture = takePendingCameraCapture,
                        residentTalk = workerTalk.takeIf { it.visible && selectedAssignmentState == "ACTIVE" }?.let { talk -> @Composable {
                            ResidentTalkCard(talk, enabled = true, loadPhoto = { photoId, small -> api!!.residentPhoto(token!!, selected!!.application.id, photoId, small) }, onRead = null)
                        } },
                        reports = reportsSlot("Отчёты по заявке", reports.ofTask),
                        reported = selectedAssignmentState != "ACTIVE" && reports.ofTask.any { it.authorId == reportUser && it.state in SETTLED_REPORTS },
                        waiting = selected!!.application.takeIf { selectedAssignmentState == "ACTIVE" && canWait(it.status, it.priority) }?.let { task -> @Composable {
                            val waitingDecision = pendingSummary.decisionFor(task.id)?.takeIf { !busy }
                            waitingDecision?.takeIf { it.label.isNotBlank() }?.let { DecisionWaiting(it) }
                            WaitActions(task.id, task.wait, enabled = !busy && !loading, offline = offlineMode, pending = waitingDecision != null,
                                onWait = { reason, until, note -> runWait("wait:${reason.code}:$until:$note", { profile, seen, key -> offlineRepository.enqueueWait(profile, seen, reason, until, note, waitLabel(seen.publicNumber, until), key) }) { activeApi, activeToken, id, key -> activeApi.waitTask(activeToken, id, reason, until, note, key) } },
                                onResume = { runWait("resume", { profile, seen, key -> offlineRepository.enqueueWait(profile, seen, null, "", "", "Продолжить ${seen.publicNumber}", key) }) { activeApi, activeToken, id, key -> activeApi.resumeTask(activeToken, id, key) } })
                        } },
                        failedPhotos = failedPhotos, readyPhotos = readyPhotos, photoProblem = photoProblem,
                        savedAt = cardAt.takeIf { it > 0 }, wordsStuck = wordsStuck, newAlarms = newAlarms, alarmHere = alarmInOpenCard == selected!!.application.id,
                    )
                    else -> when (area) {
                        StaffArea.HOME, StaffArea.WORK -> WorkerTasksScreen(
                            tasks = applications,
                            staleTasks = staleApplications,
                            goneTasks = goneApplications, listState = workerListState, filterState = workerFilter,
                            unsentApplicationIds = pendingSummary.items.mapTo(mutableSetOf()) { it.applicationId },
                            busy = loading,
                            error = error,
                            onSelect = { notice = null; openWorkerTask(it) },
                            offers = offers.items,
                            offerBusy = offers.busy,
                            onAcceptOffer = { answerOffer(it, null) },
                            onDeclineOffer = { offers.declining = it },
                            notice = notice,
                            reports = listSlot("Отчёты"),
                        )
                        StaffArea.OBJECTS -> UnavailableCoreSection(appContext.getString(R.string.staff_nav_houses), appContext.getString(R.string.staff_houses_detail_unavailable))
                        StaffArea.MESSAGES -> UnavailableCoreSection(appContext.getString(R.string.staff_nav_messages), appContext.getString(R.string.staff_messages_detail_unavailable))
                        StaffArea.MORE -> if (showReadiness) AppReadinessScreen(readinessRefreshKey, onBack = { showReadiness = false }, onOpenSetting = onOpenReadinessSetting)
                        else WorkerProfileScreen(session!!, localLockEnabled, appVersionName, onChangeLocalLock, onReadiness = { showReadiness = true }, onLogout = {
                            signOut()
                        })
                    }
                }
                } }
                // Затемнение — только пока идёт действие, которое нельзя прерывать (вход, отправка). Обычная загрузка — полоска под шапкой.
                if (busy) {
                    Box(Modifier.fillMaxSize().background(ru.urbelyx.staff.design.ui.staffPalette.scrim), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = ru.urbelyx.staff.design.ui.staffPalette.onBar)
                    }
                } else if (loading && session != null) {
                    androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp).align(Alignment.TopCenter).testTag("loading_bar"),
                        color = ru.urbelyx.staff.design.ui.staffPalette.accent, trackColor = Color.Transparent)
                }
            }
        }
        if (syncSheetOpen && session != null) {
            val summary = if (staffSession != null) staffPendingSummary else pendingSummary
            val numbers = (applications.map { it.id to it.publicNumber } + foremanApplications.map { it.id to it.publicNumber }).toMap()
            ru.urbelyx.staff.design.ui.SyncSheet(
                offline = offlineMode, stale = listStale, dataTime = dataAt?.let { dataTime(it) }, refusal = signInProblem,
                rows = summary.items.map { item -> syncRow(item, numbers[item.applicationId], onAct = { actOnPending(item) }) { scope.launch { removePending(item.operationId) } } },
                onDismiss = { syncSheetOpen = false },
                onSend = { sendWaiting(); syncSheetOpen = false },
            )
        }
        }
        }
        offers.declining?.let { offer -> OfferDeclineDialog(offer, onPick = { answerOffer(offer, it) }, onBack = { offers.declining = null }) }
        if (foremanAssigneePickerOpen) ForemanAssigneePickerDialog(
            assignees = foremanAssignees,
            selectedAssigneeId = foremanSelected?.assigneeUserId,
            loading = loading,
            error = error,
            onDismiss = { foremanAssigneePickerOpen = false },
            onAssign = { assigneeId -> scope.launch { executeAssignment(assigneeId) } },
        )
    }
}

@Composable
private fun WorkerHomeScreen(
    tasks: List<WorkerApplication>,
    error: String?,
    onOpenWork: () -> Unit,
    onSelect: (ApplicationDetails) -> Unit,
) {
    val active = tasks.count { it.status == "in_progress" }
    val overdue = tasks.count { task -> StaffLanguage.isOverdue(task.dueAt) }
    val latest = tasks.maxByOrNull { it.updatedAt.ifBlank { it.createdAt } }
    LazyColumn(Modifier.fillMaxSize().testTag("worker_home"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            StaffSectionHeader(stringResource(R.string.staff_home_heading), stringResource(R.string.staff_assigned_work_hint))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                RowMetrics(stringResource(R.string.staff_assigned) to tasks.size, stringResource(R.string.staff_status_in_progress) to active)
                RowMetrics(stringResource(R.string.staff_attention) to overdue, stringResource(R.string.staff_awaiting_review_short) to tasks.count { it.completionReportState == "pending" || it.completionReportState == "awaiting_review" })
            }
        }
        if (error != null) item { StaffMessage(error, StatusTone.DANGER) }
        item { StaffSectionHeader(stringResource(R.string.staff_last_update), latest?.let { "${it.publicNumber} · ${it.address}" } ?: stringResource(R.string.staff_no_assigned_work)) }
        if (latest == null) item { StaffMessage(stringResource(R.string.staff_assigned_work_hint), StatusTone.INFO) }
        else item { TaskCard(latest, onClick = onOpenWork) }
        item {
            androidx.compose.material3.Button(onClick = onOpenWork, modifier = Modifier.fillMaxWidth().height(48.dp).testTag("home_open_work"), shape = RoundedCornerShape(12.dp)) {
                Text(stringResource(R.string.staff_open_my_work))
            }
        }
    }
}

@Composable
private fun RowMetrics(first: Pair<String, Int>, second: Pair<String, Int>) {
    val p = ru.urbelyx.staff.design.ui.staffPalette
    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(first, second).forEach { (label, value) ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(value.toString(), color = p.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(label, color = p.muted, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun UnavailableCoreSection(title: String, detail: String) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ru.urbelyx.staff.design.ui.EmptyState(title, stringResource(R.string.staff_section_unavailable))
        StaffMessage(detail, StatusTone.INFO)
    }
}

/** «Ещё»: who is signed in, about the app first (version stays on the first screen), then session settings. */
@Composable
internal fun WorkerProfileScreen(user: WorkerSession, localLockEnabled: Boolean, appVersionName: String, onChangeLocalLock: (Boolean) -> Unit, onReadiness: () -> Unit, onLogout: () -> Unit) {
    val p = ru.urbelyx.staff.design.ui.staffPalette
    val name = user.displayName.ifBlank { user.login }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(16.dp)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ru.urbelyx.staff.design.ui.InitialsAvatar(name, 52.dp)
            androidx.compose.foundation.layout.Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                // Ядро отдаёт вместо логина внутренний номер человека: он никому ничего не говорит.
                if (!INTERNAL_ID.matches(user.login)) Text("${stringResource(R.string.staff_profile_login)}: ${user.login}", color = p.muted, fontSize = 13.sp)
                Text(stringResource(R.string.staff_profile_verified), color = p.muted, fontSize = 13.sp)
            }
        }
        ru.urbelyx.staff.design.ui.SectionTitle(stringResource(R.string.staff_about_title))
        ru.urbelyx.staff.design.ui.Panel {
            ru.urbelyx.staff.design.ui.InfoField(stringResource(R.string.staff_about_version), appVersionName)
            ru.urbelyx.staff.design.ui.SecondaryButton("Готовность приложения", onClick = onReadiness, height = 48.dp)
            androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
        }
        StaffMessage(stringResource(R.string.staff_about_support_note), StatusTone.INFO)
        ru.urbelyx.staff.design.ui.SectionTitle(stringResource(R.string.staff_profile_title))
        StaffMessage(stringResource(R.string.staff_profile_session_note), StatusTone.INFO)
        ru.urbelyx.staff.design.ui.Panel {
            Text(stringResource(R.string.staff_local_lock_enabled), Modifier.padding(top = 10.dp, bottom = 8.dp), color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
            ru.urbelyx.staff.design.ui.SecondaryButton(stringResource(if (localLockEnabled) R.string.staff_local_lock_disable else R.string.staff_local_lock_enable),
                onClick = { onChangeLocalLock(!localLockEnabled) }, height = 48.dp)
            androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
        }
        androidx.compose.material3.OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, p.danger.copy(alpha = .4f))) {
            Text(stringResource(R.string.staff_sign_out_app), color = p.danger, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun AppReadinessScreen(refreshKey: Int, onBack: () -> Unit, onOpenSetting: (String) -> Unit) {
    val context = LocalContext.current
    val device = listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL).filter(String::isNotBlank).distinct().joinToString(" ")
    key(refreshKey) {
        val canInstall = android.os.Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()
        // Не только разрешение: канал аварий выключают отдельно, а «Не беспокоить» глушит и разрешённое.
        val alerts = ru.urbelyx.staff.push.EmergencyAlerts.of(context)
        val allowed = android.os.Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val canNotify = allowed && alerts == ru.urbelyx.staff.push.EmergencyAlerts.HEARD
        val deaf = if (allowed && alerts != ru.urbelyx.staff.push.EmergencyAlerts.ALL_OFF) emergencyAlertsText(alerts) else null
        val hasCamera = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY)
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StaffSectionHeader("Готовность приложения", "Проверьте разрешения на этом устройстве")
            Text("Устройство: ${device.ifBlank { "Android" }}", color = ru.urbelyx.staff.design.ui.staffPalette.muted, fontSize = 13.sp)
            ReadinessRow("Установка обновлений", canInstall, "Установщик Android попросит подтвердить обновление.") { onOpenSetting("install") }
            ReadinessRow("Камера", hasCamera, if (hasCamera) "Приложение использует системную камеру; фото хранятся в закрытой папке приложения." else "На устройстве не обнаружена камера.") { onOpenSetting("camera") }
            ReadinessRow("Уведомления", canNotify, stringResource(deaf ?: R.string.staff_alerts_ready)) { onOpenSetting(if (allowed) emergencyAlertsSetting(alerts) else "notifications") }
            val (pushReady, pushText) = pushReadiness(ru.urbelyx.staff.push.StaffPush.status(context))
            // Кнопка настроек — только когда дело в разрешении Android; остальное (сборка, сервер, RuStore) в настройках не исправить.
            ReadinessRow(stringResource(R.string.staff_push_ready_title), pushReady && canNotify, stringResource(pushText), actionable = pushReady && !canNotify,
                notReadyLabel = if (pushReady) null else stringResource(R.string.staff_push_ready_off)) { onOpenSetting(if (allowed) emergencyAlertsSetting(alerts) else "notifications") }
            ru.urbelyx.staff.design.ui.SecondaryButton("Назад", onClick = onBack, height = 48.dp)
        }
    }
}

@Composable
private fun ReadinessRow(title: String, ready: Boolean, description: String, actionable: Boolean = !ready, notReadyLabel: String? = null, onOpenSettings: () -> Unit) {
    val p = ru.urbelyx.staff.design.ui.staffPalette
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(16.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.weight(1f), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            ru.urbelyx.staff.design.ui.StatusPill(if (ready) "Готово" else notReadyLabel ?: "Нужна настройка", if (ready) ru.urbelyx.staff.design.ui.Tone.DONE else ru.urbelyx.staff.design.ui.Tone.RETURNED)
        }
        Text(description, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        if (actionable) TextButton(onClick = onOpenSettings, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("Открыть настройки", color = p.accent, fontWeight = FontWeight.SemiBold) }
    }
}


/** Действие карточки для очереди телефона: [path] после номера заявки. */
internal class SavedCardAction(val method: String, val path: String, val body: org.json.JSONObject, val label: String)

/** Строка шторки синхронизации по элементу общей очереди; номер заявки — из загруженных списков. */
internal fun syncRow(item: ru.urbelyx.staff.offline.PendingItem, publicNumber: String?, onAct: () -> Unit = {}, onRemove: () -> Unit = {}): ru.urbelyx.staff.design.ui.SyncRow {
    val number = publicNumber?.let { "№${it.removePrefix("№")}" } ?: "заявке ${item.applicationId}"
    val (icon, title) = when (item.kind) {
        ru.urbelyx.staff.offline.PendingItem.Kind.WORKER_START -> Icons.Default.PlayArrow to "Начало работы по $number"
        ru.urbelyx.staff.offline.PendingItem.Kind.WORKER_PROGRESS -> Icons.Default.Edit to "Сообщение по $number"
        ru.urbelyx.staff.offline.PendingItem.Kind.WORKER_PHOTO -> Icons.Default.Add to "Фото к $number"
        ru.urbelyx.staff.offline.PendingItem.Kind.WORKER_COMPLETION -> Icons.Default.Done to "Отчёт по $number"
        ru.urbelyx.staff.offline.PendingItem.Kind.WORKER_OTHER -> Icons.Default.Refresh to "Действие по $number"
        ru.urbelyx.staff.offline.PendingItem.Kind.STAFF_COMMAND -> Icons.Default.Person to item.label
        ru.urbelyx.staff.offline.PendingItem.Kind.TASK_WAIT -> Icons.Default.DateRange to item.label.ifBlank { "Отложить $number" }
        ru.urbelyx.staff.offline.PendingItem.Kind.TASK_RESUME -> Icons.Default.PlayArrow to item.label.ifBlank { "Продолжить $number" }
        ru.urbelyx.staff.offline.PendingItem.Kind.HANDOVER_REQUEST -> Icons.Default.Person to item.label.ifBlank { "Просьба передать $number" }
        ru.urbelyx.staff.offline.PendingItem.Kind.NEW_TASK -> Icons.Default.Add to item.label
        ru.urbelyx.staff.offline.PendingItem.Kind.AI_ANSWER -> Icons.Default.Done to "Ответ на подсказку по $number"
        ru.urbelyx.staff.offline.PendingItem.Kind.ASSIGNMENT -> Icons.Default.Person to "Назначение по $number"
        ru.urbelyx.staff.offline.PendingItem.Kind.REVIEW_ACCEPT -> Icons.Default.Done to "Отчёт по $number принят"
        ru.urbelyx.staff.offline.PendingItem.Kind.REVIEW_RETURN -> Icons.Default.Refresh to "Возврат $number на доработку"
    }
    return ru.urbelyx.staff.design.ui.SyncRow(icon, title, item.problem, item.text, id = item.operationId, onRemove = onRemove.takeIf { item.removable },
        action = (if (item.held) "Отправить" else "Исправить").takeIf { item.kind == ru.urbelyx.staff.offline.PendingItem.Kind.NEW_TASK && item.problem != null }?.let { it to onAct }, held = item.held)
}

/** Не дошли до ядра у вошедшего сотрудника. Ответ ядра с отказом и неудачный вход — не потеря связи. */
internal fun lostConnection(failure: Exception, staff: Boolean): Boolean = staff && failure is IOException

/** Закрыт сам вход (телефон не подтверждён, нужен новый пароль): ядро говорит, что делать. Остальные отказы — null. */
internal fun signInClosedText(failure: Exception): String? = (failure as? WorkerApiException)?.takeIf { it.signInClosed }?.message?.takeIf { it.isNotBlank() }

/** Что из сигналов и отчётов показать над списком: всё, только аварии с отчётами или остальные сигналы. */
private enum class ListPart { ALL, FIRST, REST }

private val INTERNAL_ID = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

/** Ответа по существу не было (нет связи, сбой, перегрузка, пора обновиться): действие ждёт в очереди, повтор с тем же ключом безопасен. */
internal fun answerUnknown(failure: Exception): Boolean = coreUnavailable(failure) || failure is WorkerApiException && failure.status in setOf(408, 426, 429)

/** Ядро не ответило или ответило сбоем: список на экране мог устареть. */
internal fun coreUnavailable(failure: Exception): Boolean = failure is IOException || (failure is WorkerApiException && failure.status >= 500)

/** Что-то, что на этом экране ещё ждало отправки, дошло до ядра. Отправленное раньше, до открытия экрана, не считается. */
internal fun newlyDelivered(before: List<WorkerOutboxEntity>, now: List<WorkerOutboxEntity>): Boolean {
    val waiting = before.filter { it.state != "ACKED" }.mapTo(mutableSetOf()) { it.operationId }
    return now.any { it.state == "ACKED" && it.operationId in waiting }
}

/** Какую заявку открыть снова после пересоздания экрана: только ту, что ещё есть в списке исполнителя. */
internal fun taskToRestore(savedId: Long?, applications: List<WorkerApplication>): WorkerApplication? =
    savedId?.let { id -> applications.firstOrNull { it.id == id } }

/**
 * «Открыть меню» и «закрыть меню». Состояние меню заводится заново при каждом входе (см. выше), а кнопка «Меню» в шапке
 * держала первый обработчик: после восстановления входа при запуске он открывал прежнее, уже не показанное меню, и нажатие
 * ничего не делало. Обработчики берут текущее состояние меню в момент нажатия.
 */
@Composable
internal fun rememberMenuActions(drawerState: androidx.compose.material3.DrawerState): Pair<() -> Unit, () -> Unit> {
    val scope = rememberCoroutineScope()
    val current by androidx.compose.runtime.rememberUpdatedState(drawerState)
    return remember { Pair({ scope.launch { current.open() }; Unit }, { scope.launch { current.close() }; Unit }) }
}
