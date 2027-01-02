# Карта кода приложения

Открывайте первой: по ней ищут файл, чтобы не читать весь репозиторий. Изменили, добавили или убрали файл, поправьте его строку в том же PR.
Составлена 31.12.2026 по объявлениям и шапкам файлов, а не по полному чтению каждого. Расходится с кодом, верен код.

Пути ниже даны от `android/<модуль>/src/main/java/ru/urbelyx/staff/`. Правила вида: `android/docs/ui-rules.md`, образец `android/docs/staff-app-design-19-11.md`.

## Как идут данные

Экран (`feature/work`) → состояние `…State` → источник `Core…` (`core/network`) → ядро, договор `urbelyx/api`.
Действия без связи: `StaffMobileApi` и `WorkerApi` → очередь на телефоне (`core/offline`) → отправка при появлении связи.
Права считает ядро. `CoreSessions` переводит их в возможности, экран по ним только показывает или прячет кнопку.

## `app`

| Файл | За что отвечает |
|---|---|
| `MainActivity.kt` | вход в приложение, сборка зависимостей, открытие по уведомлению |
| `StaffApplication.kt` | номер сборки для всех запросов, запуск уведомлений с ключами из сборки |

## `core/design`, `core/model`

| Файл | За что отвечает |
|---|---|
| `design/StaffDesignSystem.kt` | цвета, отступы, плашки и сообщения (`StaffColors`, `StaffStatusTag`, `StaffMessage`) |
| `design/ui/StaffUi.kt` | общие части экранов: `StatusPill`, `PrimaryButton`, `SecondaryButton`, `StaffTextField`, `EmptyState`, `NetworkChip` |
| `design/StaffLanguage.kt` | слова для кодов состояний |
| `design/StaffNavigation.kt` | нижняя панель `StaffBottomNavigation` |
| `model/StaffFeatures.kt` | какие разделы есть у роли (`FeatureRegistry`) |
| `model/StaffSession.kt` | возможности и вид учётной записи (`Capability`) |

## `core/network`: запросы к ядру

| Файл | За что отвечает | Адреса ядра |
|---|---|---|
| `CoreHttp.kt` | одно подключение, перевод ошибок в `WorkerApiException`; `CoreClient` собирает источники | `/app/version` |
| `CoreSessions.kt` | кто я, права → возможности, список разделов (`screen = "panel"`) | `/me` |
| `CoreIds.kt` | числа экранов ↔ UUID ядра; общий на всё приложение и все тесты | |
| `StaffMobileApi.kt` | модели очереди (`ForemanApplication`, `StaffMobileSession`) и запросы и действия мастера и начальника (`StaffMobileApi`) | через `Core…` |
| `WorkerApi.kt` | то же для исполнителя (`WorkerApplication`), номера операций | через `Core…` |
| `CoreTasks.kt` | список, карточка и действия заявки, ожидание, выбор вида работ | `/tasks`, `/tasks/{id}/…` |
| `CoreNewTask.kt` | новая заявка: дома, службы, виды работ | `/houses`, `/services`, `/work-types`, `/tasks` |
| `CorePeople.kt` | сотрудники, доступность, занятость (отказ ядра ≠ «свободен»), отсутствия, передача заявок человека | `/people…`, `/absences`, `/tasks/workload` |
| `StaffWorkers.kt` | модели сотрудника (`StaffWorkerCard`, `WorkerAbsence`) | |
| `CoreAway.kt` | заявки отсутствующих и раздача | `/absences`, `/people`, `/tasks/workload` |
| `CoreStandIns.kt` | замещения, порядок заместителей, полномочия | `/responsible`, `/stand-ins`, `/deputy-order`, `/delegations` |
| `CoreHandovers.kt` | передача заявки между службами | `/handovers`, `/tasks/{id}/handovers` |
| `CoreOffers.kt` | предложенные заявки: взять, отказаться | `/me/offers`, `/tasks/{id}/offer/decline` |
| `CoreReports.kt`, `TaskReportsApi.kt` | отчёты, фото, приёмка | `/task-reports`, `/tasks/{id}/reports` |
| `SignalsApi.kt` | сигналы и сводка директору | `/signals`, `/signals/digest` |
| `CoreDangers.kt` | снятие опасности | `/tasks/{id}/…` |
| `CoreOutages.kt` | отключения | `/outages`, `/tasks/{id}/outage-repair` |
| `CoreAccounts.kt` | счета жителей, карточка дома, привязки из бота | `/accounts`, `/houses/{id}/card`, `/account-links` |
| `CoreHouseNow.kt` | «По этому адресу» | `/houses/{id}/now` |
| `CoreHouseInfo.kt` | записи СТЭК и чат дома | `/houses/{id}/standing`, `/houses/{id}/chats` |
| `CoreResidentTalk.kt` | переписка с жителем по заявке | `/tasks/{id}/…` |
| `CoreJournal.kt` | журнал | `/journal` |
| `CoreDebts.kt`, `CoreArchive.kt` | «Должники» и «Архив» для универсального раздела | `/debts/premises`, `/tasks` |
| `StaffAppLoginApi.kt`, `WorkerLoginCode.kt`, `SessionVault.kt` | вход, код из QR, хранение ключа входа | `/auth/…` |
| `StaffAppUpdate.kt`, `StaffApkIntegrity.kt` | новая версия и проверка файла установки | |
| `TaskWait.kt`, `StaffPriority.kt`, `TaskGist.kt`, `FieldWork.kt` | причины ожидания, срочность, суть заявки одной строкой, задания электромонтёру | |

## `core/offline`: телефон без связи

| Файл | За что отвечает | Таблицы |
|---|---|---|
| `OfflineDatabase.kt` | шифрованная база телефона, `OfflineDao`, переходы между версиями | все `…Entity` |
| `WorkerOfflineRepository.kt` | чтение и запись очереди, черновиков, фото | `WorkerDraft`, `WorkerAttachment`, `WorkerOutbox`, `PendingStaff…` |
| `WorkerOutboxSync.kt` | отправка действий исполнителя | `WorkerOutbox`, `WorkerOutboxDependency` |
| `StaffCommandSync.kt` | отправка действий мастера и начальника | `PendingStaffCommand`, `PendingStaffAssignment`, `PendingCompletionReview` |
| `QueuedWait.kt` | «Отложить» и «Продолжить», ждущие связи | |
| `StaffListCache.kt`, `StaffCardJson.kt` | сохранённые списки и карточки | `StaffListCache` |
| `PendingSummary.kt` | экран «Неотправленное» | |
| `ResidentPrivacy.kt` | убирает данные жителя, когда заявка больше не у работника | |
| `NewWorkNotifications.kt` | проверка нового и местные уведомления (`NewWorkCheckWorker`); один вызов — один звонок (`SignalCalls`) | |
| `WorkNotices.kt` | что открыть по нажатию (`NoticeOpen`), убрать уведомления при выходе и о принятых сигналах | |
| `PendingSignOut.kt` | выход без связи: хранит ключ входа зашифрованным и досылает (`SignOutWorker`) | |
| `CompletionPayload.kt`, `PhotoPrep.kt`, `EncryptedAttachmentStore.kt` | состав отчёта, сжатие снимка, шифрованные фото | |
| `OfflineDatabaseKeyVault.kt`, `ManualSync.kt` | ключ базы; когда ставить отправку: после действия, по кнопке, за идущей (`enqueueSync`); случайная пауза перед повтором (`firstRetryPauseMs`) | |

## `core/push`

`StaffPush.kt`: настройка и приём. `StaffPushMessage.kt`: разбор. `StaffPushNotifier.kt`, `StaffPushChannel.kt`: показ. `StaffPushOpen.kt`: что открыть по нажатию. `Urbelyx…MessagingService.kt`: приём от FCM и RuStore. `PushRegisterWorker.kt`: повтор привязки телефона после сбоя. `EmergencyAlerts.kt`: услышит ли человек аварию при настройках Android (плашка — `feature/work`, `EmergencyAlertsNote.kt`).

## `feature/work`: экраны

`WorkApp.kt` (2,5 тысячи строк) держит переходы, загрузку, меню и профиль. Сначала ищите нужное в файлах ниже, в нём только место вызова.

| Раздел | Файлы |
|---|---|
| Вход | `LoginScreen.kt`, `LoginConfirmDialog.kt`, `LoginQrScanner.kt`, `WorkerLoginCodeDialog.kt` |
| Заявки исполнителя | `WorkerTasksScreen.kt`, `TaskListScreen.kt`, `ApplicationDetailScreen.kt`, `WorkerOffers.kt`, `FieldWorkSection.kt` |
| Очередь мастера и начальника | `ForemanScreens.kt`, `HomeScreen.kt` (что главное у роли), `UrgencyOrder.kt`, `AdsScreens.kt` (приёмка) |
| Действия над заявкой | `ApplicationExtraActions.kt` (отменить, закрыть без выезда), `WaitActions.kt`, `OwnWorkActions.kt`, `PerformedAt.kt`, `Classify.kt` (вид работ), `DangerEndNote.kt`, `AiSuggestions.kt` |
| Передача между службами | `HandoverCards.kt`, `HandoverDialogs.kt` |
| Новая заявка | `NewTaskScreen.kt`, `NewTaskState.kt` |
| Сотрудники | `WorkersScreens.kt`, `AbsenceList.kt` (продлить, закончить, убрать отсутствие) |
| Заявки отсутствующих | `AwayScreens.kt`, `AwayState.kt` |
| Сигналы | `SignalScreens.kt`, `SignalsState.kt`, `SignalTexts.kt`, `SignalWorks.kt` и `SignalCrews.kt` («Кто делает») |
| Отчёты | `ReportScreens.kt`, `ReportsState.kt` (отчёт по заявке, которую забрали, берётся по номеру из очереди телефона), `ReportTexts.kt`, `PhotoPicker.kt`, `CameraCaptureJournal.kt` |
| Разделы панели | `PanelScreen.kt`, `PanelState.kt` (`askServer`, `Loaded`): общая рамка, новый раздел добавлять через неё |
| Жители и дома | `ResidentsScreens.kt`, `ResidentsState.kt`, `HouseNowBlock.kt`, `HouseNowTexts.kt`, `ResidentTalkCard.kt` |
| Отключения | `OutagesScreens.kt`, `OutageForms.kt`, `OutagesState.kt`, `OutageTexts.kt` |
| Замещения | `StandInsScreens.kt`, `StandInsState.kt` |
| Журнал | `JournalScreen.kt`, `JournalState.kt`, `JournalTexts.kt` |
| Раздел по описанию сервера | `ServerSection.kt` |
| Связь и обновление | `WithoutConnection.kt`, `StateTopBar.kt`, `QuietRefresh.kt`, `MissedUpdates.kt`, `NetworkBack.kt` (сеть вернулась), `KeepInView.kt` (поле над клавиатурой) |
| Мелкие общие части | `StatusComponents.kt`, `ShortWords.kt`, `SettledTaps.kt`, `BackNavigation.kt`, `NotificationPermissionDialog.kt`, `WorkTheme.kt` |

`next/NextDesign.kt` и модуль `feature/demo` содержат образцы на выдуманных данных, в работе не участвуют.

## Проверки

- `core/network/src/test`: запросы и ответы на подменном ядре `CoreStub.kt`.
- `feature/work/src/test`: логика и снимки экранов (`ScreenshotCompare.kt`, образцы в `screenshots/`). Каждому новому экрану нужны светлый, тёмный, шрифт 1,3 и 2,0.
- `core/offline/src/androidTest`, `app/src/androidTest`: только на эмуляторе.
