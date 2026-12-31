package ru.urbelyx.staff

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import android.content.pm.Signature
import androidx.core.content.FileProvider
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.core.view.WindowCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.Button
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.urbelyx.staff.network.SessionVault
import ru.urbelyx.staff.network.WorkerApi
import ru.urbelyx.staff.network.StaffAppUpdate
import ru.urbelyx.staff.network.StaffApkIntegrity
import ru.urbelyx.staff.offline.OfflineDatabase
import ru.urbelyx.staff.offline.WorkerOfflineRepository
import ru.urbelyx.staff.work.CameraCaptureJournal
import ru.urbelyx.staff.work.WorkApp
import ru.urbelyx.staff.design.R as DesignR
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class MainActivity : FragmentActivity() {
    private lateinit var vault: SessionVault
    private var localLockEnabled by androidx.compose.runtime.mutableStateOf(false)
    private var appLocked by androidx.compose.runtime.mutableStateOf(false)
    private var readinessRefreshKey by androidx.compose.runtime.mutableIntStateOf(0)
    private var installAfterPermission: StaffAppUpdate? = null
    private var waitingForInstallPermission = false
    private val notificationPermission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        readinessRefreshKey += 1
    }

    /** Пояснение перед системным запросом (Android 13+): показывается один раз после первого входа. */
    private var askNotifications by androidx.compose.runtime.mutableStateOf(false)
    /** Нажатое уведомление (core:push): что открыть, когда вход готов. */
    private var pushOpen by androidx.compose.runtime.mutableStateOf<ru.urbelyx.staff.push.StaffPushOpen?>(null)

    /** Ask once, after the first sign-in, so new-work notifications can be shown (Android 13+). */
    private fun requestNotificationsOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("urbelyx-staff-ui", MODE_PRIVATE)
        if (prefs.getBoolean("notifications_asked", false)) return
        prefs.edit().putBoolean("notifications_asked", true).apply()
        askNotifications = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ru.urbelyx.staff.push.StaffPushOpen.from(intent)?.let { pushOpen = it; ru.urbelyx.staff.push.StaffPushOpen.clear(intent) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Номер сборки уходит в каждом запросе: ядро по нему требует обновиться (426).
        ru.urbelyx.staff.network.CoreClient.appBuild = BuildConfig.VERSION_CODE
        // Номер установки и название телефона уходят при входе: по ним ядро узнаёт доверенный телефон
        // (подтверждение входа в панель «Это вы?»). Номер — случайный, один на установку, в резервную копию не попадает.
        ru.urbelyx.staff.network.CoreClient.device = installId() to
            listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL).filter(String::isNotBlank).distinct().joinToString(" ").ifBlank { "Android" }.take(100)
        // Тёмная тема телефона — светлые значки строки состояния и навигации; под бирюзовой шапкой их делает светлыми TopBar.
        val darkTheme = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
        vault = SessionVault(this)
        // Запуск по нажатию на уведомление; после поворота экрана намерение не обрабатывается повторно.
        if (savedInstanceState == null) ru.urbelyx.staff.push.StaffPushOpen.from(intent)?.let { pushOpen = it; ru.urbelyx.staff.push.StaffPushOpen.clear(intent) }
        localLockEnabled = vault.isLocalLockEnabled()
        appLocked = localLockEnabled && vault.read() != null
        protectRecentAppsSnapshot(localLockEnabled)
        setContent { StartupStorageScreen("Открываем защищённое хранилище…") }
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    OfflineDatabase.prepare(this@MainActivity)
                    WorkerOfflineRepository(this@MainActivity).recoverPreparedAttachments()
                }
            }.onSuccess {
                val repository = WorkerOfflineRepository(this@MainActivity)
                setContent {
                    // Пока открыта блокировка, значки строки состояния задаёт только она.
                    androidx.compose.runtime.CompositionLocalProvider(ru.urbelyx.staff.design.ui.LocalStatusBarIconsEnabled provides !appLocked) {
                        WorkApp(
                            serverUrl = BuildConfig.STAFF_SERVER_URL,
                            apiFactory = { baseUrl -> WorkerApi(baseUrl, appVersionName = BuildConfig.VERSION_NAME) },
                            vault = vault,
                            offlineRepository = repository,
                            appVersionName = BuildConfig.VERSION_NAME,
                            readUri = { uri -> contentResolver.openInputStream(uri)?.use { input ->
                                val output = java.io.ByteArrayOutputStream()
                                val buffer = ByteArray(16 * 1024)
                                var total = 0
                                // Большой снимок уменьшит PhotoPrep, здесь предел только для памяти телефона.
                                val limit = ru.urbelyx.staff.offline.PhotoPrep.MAX_SOURCE_BYTES
                                while (total <= limit) {
                                    val read = input.read(buffer, 0, minOf(buffer.size, limit + 1 - total))
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    total += read
                                }
                                output.toByteArray()
                            } },
                            createCameraCaptureUri = { createCameraCaptureUri(it) },
                            cleanupCameraCapture = { cleanupCameraCapture(it) },
                            takePendingCameraCapture = { takePendingCameraCapture(it) },
                            localLockEnabled = localLockEnabled,
                            onChangeLocalLock = { enabled -> changeLocalLock(enabled) },
                            prototypeEnabled = BuildConfig.DEBUG,
                            readinessRefreshKey = readinessRefreshKey,
                            onOpenReadinessSetting = { kind -> openReadinessSetting(kind) },
                            onInstallUpdate = { update -> installUpdate(update) },
                            onSessionStarted = { requestNotificationsOnce() },
                            pushOpen = pushOpen,
                            onPushOpenHandled = { pushOpen = null },
                            appLocked = appLocked,
                            onOpenPrototype = {
                                if (BuildConfig.DEBUG) startActivity(Intent().setClassName(packageName, "ru.urbelyx.staff.DebugDemoActivity"))
                            },
                        )
                    }
                    if (askNotifications && !appLocked) ru.urbelyx.staff.work.NotificationPermissionDialog(
                        onAllow = { askNotifications = false; notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) },
                        onLater = { askNotifications = false },
                    )
                    if (appLocked) LocalLockScreen(onUnlock = { authenticateDevice { appLocked = false } })
                }
            }.onFailure {
                setContent { StartupStorageScreen(getString(DesignR.string.staff_error_local_storage)) }
            }
        }
    }

    private fun installId(): String {
        val prefs = getSharedPreferences("staff_device", MODE_PRIVATE)
        prefs.getString("install_id", null)?.let { return it }
        val id = java.util.UUID.randomUUID().toString()
        prefs.edit().putString("install_id", id).apply()
        return id
    }

    override fun onStop() {
        if (!isFinishing && localLockEnabled && runCatching { vault.read() != null }.getOrDefault(false)) {
            appLocked = true
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        readinessRefreshKey += 1
        if (waitingForInstallPermission && (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls())) {
            waitingForInstallPermission = false
            installAfterPermission?.also { installAfterPermission = null; installUpdate(it) }
        } else if (waitingForInstallPermission) {
            Toast.makeText(this, "Разрешите установку приложений для ${ru.urbelyx.staff.brand.Brand.IN_TEXT} и вернитесь сюда — установка продолжится.", Toast.LENGTH_LONG).show()
        }
    }

    private fun openReadinessSetting(kind: String) {
        val intent = if (kind == "install" && Build.VERSION.SDK_INT >= 26) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        }
        runCatching { startActivity(intent) }.onFailure { Toast.makeText(this, "Не удалось открыть настройки приложения", Toast.LENGTH_LONG).show() }
    }

    private fun installUpdate(update: StaffAppUpdate) {
        updateInstallScope.launch {
            try {
                if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
                    installAfterPermission = update
                    waitingForInstallPermission = true
                    openReadinessSetting("install")
                    return@launch
                }
                val apk = withContext(Dispatchers.IO) { downloadAndVerifyUpdate(update) }
                if (isFinishing || isDestroyed) return@launch
                verifyUpdateSigner(apk, update)
                val contentUri = FileProvider.getUriForFile(this@MainActivity, "$packageName.camera-files", apk)
                val installIntent = Intent(Intent.ACTION_VIEW).setDataAndType(contentUri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(installIntent)
            } catch (failure: Exception) {
                if (!isFinishing && !isDestroyed) Toast.makeText(this@MainActivity, "Обновление не установлено: ${failure.message ?: "ошибка проверки"}", Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        // Downloads can outlive Activity recreation; a verified APK is kept in
        // filesDir and a later tap can safely restart verification/download.
        private val updateInstallScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    private fun downloadAndVerifyUpdate(update: StaffAppUpdate): File {
        require(update.downloadUrl.startsWith("https://")) { "Ссылка на APK должна использовать HTTPS" }
        require(update.sizeBytes in 1..250_000_000) { "Некорректный размер APK" }
        val connection = URL(update.downloadUrl).openConnection() as HttpURLConnection
        var temporary: File? = null
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            require(connection.responseCode == 200) { "Сервер не выдал APK (${connection.responseCode})" }
            val directory = File(filesDir, "staff-updates").apply { mkdirs() }
            directory.listFiles()?.filter { it.extension == "apk" || it.extension == "part" }?.forEach(File::delete)
            val partialFile = File(directory, "urbelyx-staff-${update.version}.apk.part")
            temporary = partialFile
            val target = File(directory, "urbelyx-staff-${update.version}.apk")
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            connection.inputStream.use { input -> partialFile.outputStream().use { output ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= update.sizeBytes) { "Размер APK превышает ожидаемый" }
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            } }
            require(total == update.sizeBytes) { "Размер APK не совпал" }
            val actualSha256 = digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
            require(StaffApkIntegrity.matches(actualSha256, total, update.sha256, update.sizeBytes)) { "SHA-256 APK не совпал" }
            if (target.exists()) target.delete()
            check(partialFile.renameTo(target)) { "Не удалось сохранить проверенный APK" }
            return target
        } finally { temporary?.delete(); connection.disconnect() }
    }

    @Suppress("DEPRECATION")
    private fun verifyUpdateSigner(apk: File, update: StaffAppUpdate) {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val candidate = packageManager.getPackageArchiveInfo(apk.absolutePath, flags) ?: error("Файл APK повреждён")
        require(candidate.packageName == packageName) { "APK предназначен для другого приложения" }
        val installed = packageManager.getPackageInfo(packageName, flags)
        // Внутри файла должна быть ровно объявленная ядром сборка и новее установленной.
        val candidateBuild = if (Build.VERSION.SDK_INT >= 28) candidate.longVersionCode else candidate.versionCode.toLong()
        val installedBuild = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else installed.versionCode.toLong()
        if (update.build > 0) require(candidateBuild == update.build.toLong()) { "Сборка в APK не совпадает с объявленной" }
        require(candidateBuild > installedBuild) { "Этот APK не новее установленной версии" }
        val installedSignatures: Array<out Signature> = if (Build.VERSION.SDK_INT >= 28) installed.signingInfo?.apkContentsSigners.orEmpty() else installed.signatures.orEmpty()
        val candidateSignatures: Array<out Signature> = if (Build.VERSION.SDK_INT >= 28) candidate.signingInfo?.apkContentsSigners.orEmpty() else candidate.signatures.orEmpty()
        require(installedSignatures.isNotEmpty() && candidateSignatures.isNotEmpty()
            && installedSignatures.map { it.toCharsString() }.toSet() == candidateSignatures.map { it.toCharsString() }.toSet()) {
            "Подпись APK не совпадает с установленной версией"
        }
    }

    private fun changeLocalLock(enabled: Boolean) {
        authenticateDevice {
            vault.setLocalLockEnabled(enabled)
            localLockEnabled = enabled
            protectRecentAppsSnapshot(enabled)
            appLocked = false
        }
    }

    private fun protectRecentAppsSnapshot(enabled: Boolean) {
        if (enabled) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun authenticateDevice(onSuccess: () -> Unit) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            android.widget.Toast.makeText(this, getString(DesignR.string.staff_local_lock_not_ready), android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED && errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                        android.widget.Toast.makeText(this@MainActivity, getString(DesignR.string.staff_local_lock_failed), android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            },
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(DesignR.string.staff_local_lock_prompt_title))
            .setSubtitle(getString(DesignR.string.staff_local_lock_prompt_subtitle))
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(promptInfo)
    }

    private val cameraCaptureDirectory get() = File(cacheDir, "camera-capture")

    private fun createCameraCaptureUri(applicationId: Long): Uri? = runCatching {
        val directory = cameraCaptureDirectory.apply { mkdirs() }
        val file = File.createTempFile("staff-photo-", ".jpg", directory)
        // Записка переживает выгрузку приложения: экран заявки заберёт снимок, даже если ответ камеры потеряется.
        CameraCaptureJournal(directory).remember(applicationId, file.name)
        FileProvider.getUriForFile(this, "$packageName.camera-files", file)
    }.getOrNull()

    private fun takePendingCameraCapture(applicationId: Long): Uri? = runCatching {
        val directory = cameraCaptureDirectory
        CameraCaptureJournal(directory).take(applicationId)?.let { FileProvider.getUriForFile(this, "$packageName.camera-files", File(directory, it)) }
    }.getOrNull()

    private fun cleanupCameraCapture(uri: Uri) {
        if (uri.authority != "$packageName.camera-files") return
        runCatching {
            val name = uri.lastPathSegment ?: return
            val directory = File(cacheDir, "camera-capture")
            val file = File(directory, name)
            if (file.canonicalFile.parentFile == directory.canonicalFile) file.delete()
        }
    }
}

@Composable
private fun LocalLockScreen(onUnlock: () -> Unit) = ru.urbelyx.staff.design.ui.StaffUiTheme(dark = androidx.compose.foundation.isSystemInDarkTheme()) {
    // Цвета из палитры: в тёмной теме экран ПИН тоже тёмный, а не белый. Он лежит поверх шапки очереди,
    // поэтому значки строки состояния задаёт сам: иначе остаются светлыми и на светлом фоне не видны.
    val palette = ru.urbelyx.staff.design.ui.staffPalette
    ru.urbelyx.staff.design.ui.StatusBarIcons(lightIcons = androidx.compose.foundation.isSystemInDarkTheme())
    Surface(Modifier.fillMaxSize(), color = palette.canvas) {
        Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
            Text(stringResource(DesignR.string.staff_local_lock_title), color = palette.ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(DesignR.string.staff_local_lock_prompt_subtitle), color = palette.muted)
            Spacer(Modifier.height(20.dp))
            Button(onClick = onUnlock) { Text(stringResource(DesignR.string.staff_local_lock_unlock)) }
        }
    }
}

@Composable
private fun StartupStorageScreen(message: String) = ru.urbelyx.staff.design.ui.StaffUiTheme(dark = androidx.compose.foundation.isSystemInDarkTheme()) {
    val palette = ru.urbelyx.staff.design.ui.staffPalette
    ru.urbelyx.staff.design.ui.StatusBarIcons(lightIcons = androidx.compose.foundation.isSystemInDarkTheme())
    Surface(Modifier.fillMaxSize(), color = palette.canvas) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(message, color = palette.ink)
        }
    }
}
