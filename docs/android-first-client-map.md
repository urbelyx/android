# Android Staff — первый рабочий сценарий

Историческая карта исполнителя (2026-11-02) дополнена 2026-11-04 реальным Staff Mobile контрактом мастера. Текущая работа stacked поверх #165; последовательность веток описана в [`android-staff-mobile-api.md`](android-staff-mobile-api.md).

## Карта экранов и серверных контрактов

| Экран / действие | API и DTO | Серверная граница | Разрешение и scope | Проверка |
| --- | --- | --- | --- | --- |
| Вход | `POST /api/staff-app/v1/auth/login`; сервер возвращает `accountType` и токен подходящей мобильной сессии | `src/staff-app-login-api.js`; далее worker API или staff-mobile API | Сотрудник вводит только адрес, логин и пароль. Тип учётной записи определяет Core после единственной проверки, без пробного входа в две системы и без выбора роли в UI. Для staff-сессии применяются Roles API, текущий подразделенческий scope и TOTP, если он включён. | `test/staff-app-login-api.test.js`; worker/staff session tests |
| Восстановление профиля | `GET /api/worker/v1/me` | worker-session middleware в `src/worker-mobile-api.js` | Валидная, активная и неотозванная мобильная сессия; сервер повторно проверяет её на запросе. | `test/worker-mobile-api.test.js`, `test/worker-mobile-sessions.test.js` |
| Мои заявки | `GET /api/worker/v1/applications?status=open`; DTO `applications[]` | `listWorkerApplications` в `src/db.js` | Только текущие назначения и подразделенческая принадлежность данного работника; клиент не передаёт user id и не выбирает чужой scope. | `test/worker-mobile-api.test.js`, `test/worker-mobile-postgres16.e2e.test.js` |
| Карточка | `GET /api/worker/v1/applications/:id`; DTO `application`, `attachments[]` | `getWorkerApplication`, `listApplicationAttachments` | Повторная проверка доступности конкретной заявки для сессии; чужой/снятый объект закрыт сервером. | `test/worker-mobile-api.test.js`, `test/worker-mobile-postgres16.e2e.test.js` |
| Начать работу | `POST /api/worker/v1/applications/:id/start`, `Idempotency-Key: UUID` | `applyWorkerApplicationOperation` → общий переход заявки и аудит | Текущая назначенная заявка и допустимое серверное состояние; переход атомарный и идемпотентный. | `test/worker-mobile-api.test.js`, `test/worker-mobile-postgres16.e2e.test.js` |
| Промежуточное сообщение / препятствие | `POST /api/worker/v1/applications/:id/progress`, JSON `reportText`, `Idempotency-Key: UUID` | `applyWorkerApplicationOperation` + общий журнал/уведомление | Текущая назначенная заявка; отдельное событие прогресса, не завершение и не принятие результата. | `test/worker-mobile-api.test.js`, `test/worker-mobile-postgres16.e2e.test.js`; Android `WorkerApiTest` |
| Фотоотчёт | `POST /api/worker/v1/applications/:id/photos`, raw image, `Idempotency-Key: UUID` | нормализация/хранилище фото + attachment repository | Текущая незакрытая заявка работника; разрешённые типы и лимит 8 MB проверяются сервером. | `test/worker-mobile-api.test.js`, `test/worker-mobile-postgres16.e2e.test.js` |
| Результат на проверку | `POST /api/worker/v1/applications/:id/complete`, JSON `completionResult`, `Idempotency-Key: UUID` | `applyWorkerApplicationOperation` + уведомление/outbox callback | Серверная текущая assignment/state проверка; результат переводится в ожидание проверки и сам не закрывает обращение. | `test/worker-mobile-api.test.js`, `test/worker-mobile-postgres16.e2e.test.js` |
| Выход | `POST /api/worker/v1/auth/logout` | `revokeWorkerMobileSession` | Отзывает текущий токен. | `test/worker-mobile-sessions.test.js` |
| Очередь/карточка мастера | `GET /departments`, `/queue?departmentId=…`, `/applications/:id` | `listWorkQueue` / `getApplication`, staff DTO в `src/staff-mobile-api.js` | Capability на запросе; department id проверяется по live `getApplicationAclContext`; карточка вне scope возвращает 404 | PG16 staff mobile integration test |
| Подбор/назначение исполнителя | `GET /departments/:id/assignees`, `POST /applications/:id/assignment` с UUID `Idempotency-Key` | `listApplicationAclAssignees` → Core `updateApplication`; assignment history + штатный `notifyAssignedWorker` callback | `application.update`, заявка не archived/closed/awaiting_review, worker должен входить в department scope; Core проверяет actor membership под row lock | `test/staff-mobile-api.test.js`, `test/staff-mobile-postgres16.integration.test.js`; Android `StaffMobileApiTest` |

## Состояние и ограничения

- Это **реальный HTTP-адаптер** к действующему контракту, без встроенных фейковых заявок. В клиенте принимается только base URL `https://…`; фактический разрешённый адрес владельцем ещё не задан и production не подключался.
- PR #78 по состоянию GitHub остаётся open и основан на старом `main` SHA. Но в свежем `origin/main` проверены маршруты, `src/worker-mobile-api.js`, тесты и действующие migration/e2e сценарии. Поэтому приложение использует контракт из текущего `main`, а не утверждает, что открытый PR слит или что весь код Android-ветки сам по себе разворачивает API.
- Worker API использует модель **назначенных заявок**. Он не предоставляет отдельный work-order объект с несколькими подработами на обращение.
- Master JEU queue/assignment теперь работает через отдельный Staff Mobile bearer; этот контур не выдан Worker API. Операторская очередь сигналов, review/return отчётов, смены/графики и управленческая аналитика ещё не подключены. Промежуточное сообщение исполнителя через `/progress` не является диспетчерским решением.
- В первом slice локально хранится зашифрованный токен. Не реализованы PIN/биометрия, зашифрованные офлайн-черновики и WorkManager. На сетевом конфликте серверного назначения UI показывает ошибку и сохраняет текст/выбранную фотографию только пока экран приложения открыт; это не offline-ready.
- В UI файл выбирается из галереи. Просмотр полученных изображений, camera capture, полная история событий и отчёт с несколькими фотографиями не реализованы.

## Изучение «Бурмистр.УК»

Расширенная карта APK, публичных сценариев, UNKNOWN и предложения по Urbelyx ведётся в [`burmistr-reference-map.md`](burmistr-reference-map.md). Декомпилированные файлы в репозиторий не входят.

По публичным материалам «Бурмистр» действительно выпускает отдельное приложение для сотрудников УК/ТСЖ. CRM-страница описывает единый кабинет с более чем 20 модулями; для диспетчерской упомянуты контроль заявки/исполнения, наряд-задания и фотофиксация, а мобильное приложение предназначено как для сотрудников, так и для собственников. Это шире нашего Staff-клиента, поэтому функции жителя и весь настольный CRM не переносим.

Карточка сотруднического приложения в [официальном каталоге RuStore](https://www.rustore.ru/catalog/app/ru.burmistr.app.employee) подтверждает отдельный пакет `ru.burmistr.app.employee`, минимум Android 8 и модули «Экономика», «Чат сотрудников», «Диспетчерская», «Обращения» и «Задачи». В описании заявлены осмотры общего имущества, конструктивные элементы, выполненные работы, графики и дефекты. Актуальная карточка RuStore на 02.11.2026 указывает v6.0.45 (versionCode 745), обновление 27.10.2026 и минимальный Android 8. Эти значения подтверждены также манифестом исследуемой сборки; выводы о внутренней реализации документируются отдельно от кода проекта.

В объявлении об обновлении от 27.10.2026 перечислены офлайн-доступ к заявкам/задачам/уведомлениям, заранее скачиваемые дома, отдельный режим «только офлайн», очередь отправки с повторами/удалением, управление локальным хранилищем, камера, фильтры и отметка «прочитать все». Отдельная инструкция подтверждает, что назначенный работник видит в приложении назначенную руководителем/диспетчером заявку и может прикрепить фото к результату работы. Это опубликованные описания поставщика, а не независимая проверка приложения или его внутренних ACL/архитектуры.

Практические ориентиры для последующих этапов Urbelyx Staff:

- показывать офлайн-состояние и очередь синхронизации явно, давать безопасно повторять неуспешные элементы;
- держать полевые формы и список назначенных работ быстрыми, поддержать фото и работу в плохой сети;
- заранее выбирать небольшой разрешённый scope данных для offline cache, объяснять размер/возраст данных и не кэшировать всё приложение;
- фиксировать события «отправлено», «повторяется», «конфликт», «принято» раздельно; не обещать, что наличие очереди означает успешное серверное действие.

Источники поставщика:

- [Каталог сервисов](https://burmistr.ru/services/) и [описание CRM](https://burmistr.ru/services/crm-sistema-dlya-uk-i-tszh/).
- [Сотрудническое приложение «Бурмистр УК» в RuStore](https://www.rustore.ru/catalog/app/ru.burmistr.app.employee), официальный пакет `ru.burmistr.app.employee`.
- [Обновление приложения для сотрудников от 27 октября 2026](https://www.burmistr.ru/news/news_company/my-obnovili-nashe-prilozhenie-burmistr-uk-dlya-sotrudnikov-uk-i-tszh/).
- [FAQ: работа с заявкой](https://burmistr.ru/faq/11001) и [вход сотрудника в мобильное приложение](https://burmistr.ru/faq/11017).
- [Презентация CRM](https://www.burmistr.ru/services/crm-sistema-dlya-uk-i-tszh/prezentation.pdf?v2=).

## Проверка

`WorkerApiTest` покрывает HTTPS-only base URL, маршруты worker v1, bearer/идемпотентные заголовки, raw upload фото и ответ «на проверке». Android workflow запускает `clean testDebugUnitTest assembleDebug` на Ubuntu, JDK 17 и Android SDK 35 и сохраняет APK артефактом. Локально успешно выполнены `clean testDebugUnitTest assembleDebug` на JDK 17 и Android SDK 35; CI Android Staff также завершился успешно и загрузил debug APK artifact. PostgreSQL/worker API integration tests относятся к backend и перечислены выше; Android UI не подключается к production и не использует настоящие данные.
