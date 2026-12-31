# Urbelyx Staff (Android)

Android-приложение сотрудников Urbelyx: исполнители видят назначенные им заявки, начинают работу, отправляют фото и отчёт, работают без сети. Сотрудники ЖЭУ и АДС получают в том же приложении свои функции. Набор функций определяет сервер (Urbelyx Core) по правам учётной записи.

Репозиторий выделен из `LoliCatis/irkc-dispatch-bot` с сохранением истории файлов приложения (ветка-источник `codex/staff-android-updates-20261113`, PR #266 там).

## Что где

| Путь | Что |
|---|---|
| `android/` | Проект Android (Kotlin, Jetpack Compose, Gradle) |
| `android/core/brand/` | Наборы «название и рисунки»: `urbelyx` и `yadro` |
| `scripts/release-staff-apk.sh` | Сборка и подпись выпуска APK на Mac |
| `scripts/staff-release-version-code.mjs` | Проверка, что номер версии растёт |
| `scripts/changes-from-changelog.py` | Описание версии для сайта из `CHANGELOG.md` |
| `CHANGELOG.md` | Что нового в каждой версии; раздел «Готовится к выпуску» пополняет каждый PR |
| `scripts/run-android-staff-e2e.sh` | Сквозные тесты приложения против тестового сервера |
| `docs/` | Документы приложения: язык, навигация, выпуск, чек-лист проверки на телефоне |
| `docs/code-map.md` | Карта кода: какой файл за что отвечает. Открывать первой, менять вместе с файлами |
| `.github/workflows/android-staff.yml` | CI: сборка и юнит-тесты на каждый PR, сквозные тесты вручную |

## Ветки

- `main` — выпуски приложения.
- `develop` — предрелизная ветка для проверки перед выпуском. Новые PR открываются в `develop`; в `main` переносится по команде владельца.
- Номера версий, метки `staff-vX.Y.Z`, вехи будущих версий и порядок выпуска — [docs/RELEASING.md](docs/RELEASING.md).

## Связь с сервером

Серверная часть (мобильный API, вход, права, заявки) остаётся в Urbelyx Core (`irkc-dispatch-bot`), потому что работает с той же базой и правами, что и панель. Источник правды по контракту API — `docs/android-staff-mobile-api.md` в Urbelyx; копия здесь — снимок для удобства.

Сквозные тесты CI забирают Urbelyx Core отдельной копией (нужен секрет `URBELYX_CORE_READ_TOKEN` с правом только на чтение). Мобильный API уже в `main` Core (выпущен 16.11, PR #309). Workflow `android-staff.yml` по умолчанию всё ещё берёт старую ветку `codex/staff-mobile-integrated-candidate`; другую ветку или метку Core можно указать в параметре `core_ref` при ручном запуске. Переключение значения по умолчанию на `main` — после зелёного прогона сквозных тестов на `main` Core.

## Название и рисунки

Проект называется Urbelyx, а люди в организации могут видеть другое имя. Набор выбирается при сборке: `./gradlew :app:assembleRelease -PstaffBrand=yadro` — «Ядро» для ИРКЦ, без параметра — «Urbelyx Про». Приложение то же самое: тот же пакет, подпись и данные, ставится поверх.

Новый набор — папка `android/core/brand/src/<имя>` с тем же составом, что у `yadro`: значок, значок уведомления, логотип для светлой и тёмной темы, `res/values/brand.xml` и `Brand.kt`. Полноту проверяет `:core:brand:testDebugUnitTest`, вид — `BrandScreensTest` (картинки в `feature/work/build/outputs/brand`). Панель и ядро получают название отдельно, из `.env` сервера (`urbelyx/infra`, `deploy/README.md`).

## Подпись

Хранилище ключа и пароли не хранятся в репозитории. `release-staff-apk.sh` берёт их из переменных окружения на Mac (`ANDROID_RELEASE_KEYSTORE_PATH`, `ANDROID_RELEASE_KEY_ALIAS`, `ANDROID_RELEASE_STORE_PASSWORD`, `ANDROID_RELEASE_KEY_PASSWORD`).

## Раздача APK

Планируется на сервере Байрама отдельным контейнером с туннелем и страницей установки на поддомене стаффа, без изменений в проекте Байрама.

## Сайт установки и сервер

Staff — отдельный проект. Здесь же лежат:
- `ops/staff-site/` — сайт установки (страница, QR, `latest.json`) и изолированный стек для сервера с автообновлением из ветки `staff-site` этого репозитория (только подписанные коммиты);
- `scripts/release-staff-apk.sh` — сборка, подпись и выкладка APK с Mac; APK последней версии хранится в томе стека `urbelyx-staff-releases`;
- `docs/staff-vps-deploy.md` — установка на сервер и откат.

Проверка стека на Mac (Docker `desktop-linux`): `scripts/test-staff-site.sh`.
Серверная часть туннеля на стороне Urbelyx Core (`Caddyfile.staff-edge`, `ops/staff-edge/`) остаётся в репозитории Core.
