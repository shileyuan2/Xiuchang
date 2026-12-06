package com.tvbox.app

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.tvbox.app.data.DefaultAppUpdateRepository
import com.tvbox.app.data.DefaultDoubanHotRepository
import com.tvbox.app.data.DefaultMovieRepository
import android.content.pm.ActivityInfo
import com.tvbox.app.data.SharedAppSettingsRepository
import com.tvbox.app.domain.DeviceMode
import com.tvbox.app.ui.detectDeviceMode
import com.tvbox.app.data.InMemoryDoubanHotCache
import com.tvbox.app.data.SharedHistoryRepository
import com.tvbox.app.data.SharedPlaybackHealthRepository
import com.tvbox.app.data.videoSourceCatalogRepository
import com.tvbox.app.ui.TvBoxApp
import com.tvbox.app.ui.TvBoxViewModel
import com.tvbox.app.ui.TvScreen
import com.tvbox.app.ui.theme.TVBoxTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** 首页连按两次返回才退出，第一次只提示。 */
    private var lastBackPressedAt = 0L

    private val viewModel: TvBoxViewModel by viewModels {
        TvBoxViewModelFactory(this)
    }

    private var pendingInstallPermissionAction: InstallPermissionAction? = null
    private var permissionSettingsOpen = false
    private var pendingExportApkPath: String? = null

    /** 最后一次遥控器按键时间，用于 5 分钟无操作回伪装页。 */
    private var lastInteractionAt = SystemClock.elapsedRealtime()

    private val importConfluxFileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.consumeConfluxImportRequest()
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val text = runCatching {
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }
            }.getOrNull()
            if (text.isNullOrBlank()) {
                Toast.makeText(this@MainActivity, "文件读不到内容", Toast.LENGTH_LONG).show()
                return@launch
            }
            viewModel.installConfluxFromText(text)
        }
    }

    private val importApiFileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.consumeVideoApiImportRequest()
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val text = runCatching {
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }
            }.getOrNull()
            if (text.isNullOrBlank()) {
                Toast.makeText(this@MainActivity, "文件读不到内容", Toast.LENGTH_LONG).show()
                return@launch
            }
            val error = viewModel.importVideoApisFromText(text)
            Toast.makeText(
                this@MainActivity,
                error ?: "已导入接口，可在「首页数据源」里选择",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private val saveApkLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument(APK_MIME_TYPE)) { uri ->
        val path = pendingExportApkPath ?: return@registerForActivityResult
        pendingExportApkPath = null
        if (uri != null) viewModel.saveUpdateApk(path, uri) else viewModel.cancelUpdateApkExport()
    }
    private val exportStoragePermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val path = pendingExportApkPath ?: return@registerForActivityResult
        pendingExportApkPath = null
        if (granted) viewModel.saveUpdateApk(path, null)
        else viewModel.cancelUpdateApkExport("未获得存储权限，无法保存到下载目录；安装包仍保留，可重试")
    }
    private val installPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        permissionSettingsOpen = false
        val action = pendingInstallPermissionAction ?: return@registerForActivityResult
        pendingInstallPermissionAction = null
        handleInstallPermissionResult(action)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 手机/平板以竖屏进入，电视保持横屏；播放器再按视频比例自动切。
        if (detectDeviceMode() == com.tvbox.app.domain.DeviceMode.Mobile) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        pendingExportApkPath = savedInstanceState?.getString("pendingExportApk")
        pendingInstallPermissionAction = savedInstanceState?.getString("pendingUpdateApk")
            ?.let { InstallPermissionAction.InstallDownloadedApk(it) }
        startIdleGuard()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                // 部分电视系统的设置页返回时不会回调 ActivityResult。
                permissionSettingsOpen = false
                viewModel.state.map {
                    it.updateAutoInstallPath to it.updateDownloadedApkPath.takeIf { _ -> it.updateAwaitingInstallPermission }
                }.distinctUntilChanged().collect { (automatic, awaitingPermission) ->
                    if (automatic != null) installUpdateApk(automatic)
                    else if (awaitingPermission != null && canInstallUnknownApps()) installUpdateApk(awaitingPermission)
                }
            }
        }
        setContent {
            val state = viewModel.state.collectAsStateWithLifecycle().value
            TVBoxTheme(
                theme = state.appSettings.theme,
                fontScale = state.appSettings.fontScale,
            ) {
                BackHandler {
                    if (state.screen != TvScreen.Home) {
                        viewModel.goBack()
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPressedAt < 2000L) {
                            finish()
                        } else {
                            lastBackPressedAt = now
                            Toast.makeText(
                                this@MainActivity,
                                "再按一次返回退出 HGTV",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
                TvBoxApp(
                    state = state,
                    actions = viewModel,
                    onStartUpdateDownload = ::startBackgroundUpdateDownload,
                    onInstallUpdate = ::installUpdateApk,
                    onOpenUpdateSettings = ::openUpdateSystemSettings,
                    onSaveUpdateApk = ::saveUpdateApk,
                )
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) lastInteractionAt = SystemClock.elapsedRealtime()
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        if (viewModel.state.value.confluxImportRequested) {
            viewModel.consumeConfluxImportRequest()
            importConfluxFileLauncher.launch(arrayOf("application/json", "text/plain", "text/*", "application/octet-stream"))
        }
        if (viewModel.state.value.videoApiImportRequested) {
            viewModel.consumeVideoApiImportRequest()
            importApiFileLauncher.launch(arrayOf("text/plain", "text/*", "application/octet-stream"))
        }
        lastInteractionAt = SystemClock.elapsedRealtime()
        viewModel.syncVideoSources()
    }

    /** 5 分钟没有任何按键就退回伪装页；正在播放时不打断，避免自己看电影被踢。 */
    private fun startIdleGuard() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                lastInteractionAt = SystemClock.elapsedRealtime()
                while (true) {
                    delay(15_000)
                    val idle = SystemClock.elapsedRealtime() - lastInteractionAt
                    if (idle >= IDLE_LOCK_MS && viewModel.state.value.screen != TvScreen.Player) {
                        returnToGate()
                        break
                    }
                }
            }
        }
    }

    private fun returnToGate() {
        startActivity(Intent(this, GateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun saveUpdateApk(apkPath: String) {
        if (!viewModel.beginUpdateApkExport(apkPath)) return
        pendingInstallPermissionAction = null
        pendingExportApkPath = apkPath
        val version = viewModel.state.value.availableUpdate?.versionName.orEmpty()
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        try {
            saveApkLauncher.launch("HGTV-v$version.apk")
        } catch (error: Exception) {
            Log.w("HgtvUpdate", "No document picker; exporting to public Downloads", error)
            Toast.makeText(this, "系统没有可用的文件选择器，将保存到下载目录的 HGTV 文件夹", Toast.LENGTH_LONG).show()
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                try {
                    exportStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } catch (permissionError: Exception) {
                    Log.w("HgtvUpdate", "Cannot request legacy export storage permission", permissionError)
                    pendingExportApkPath = null
                    viewModel.cancelUpdateApkExport("无法申请保存所需的存储权限，安装包仍保留")
                }
            } else {
                pendingExportApkPath = null
                viewModel.saveUpdateApk(apkPath, null)
            }
        }
    }

    private fun startBackgroundUpdateDownload() {
        viewModel.startUpdateDownload()
    }

    private fun installUpdateApk(apkPath: String) {
        if (permissionSettingsOpen && !canInstallUnknownApps()) return
        if (!viewModel.beginUpdateInstallAttempt(apkPath)) return
        val apkFile = File(apkPath)
        if (!apkFile.isFile || apkFile.length() == 0L) {
            pendingInstallPermissionAction = null
            viewModel.reportUpdateInstallFailure(apkPath, "安装包不存在，请重新下载", fileMissing = true)
            return
        }
        if (!canInstallUnknownApps()) {
            requestInstallPermission(
                action = InstallPermissionAction.InstallDownloadedApk(apkPath),
                message = "请允许 HGTV 安装未知应用，允许后将继续安装更新。",
            )
            return
        }
        pendingInstallPermissionAction = null
        permissionSettingsOpen = false
        openSystemInstaller(apkFile)
    }

    private fun openUpdateSystemSettings() {
        val apkPath = viewModel.state.value.updateDownloadedApkPath ?: return
        if (permissionSettingsOpen) return
        requestInstallPermission(
            InstallPermissionAction.InstallDownloadedApk(apkPath),
            "请在系统设置中允许 HGTV 安装未知应用，授权后返回即可继续安装",
            generalSettingsOnly = true,
        )
    }

    private fun openSystemInstaller(apkFile: File) {
        val apkUri = try {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
        } catch (error: Exception) {
            Log.e("HgtvUpdate", "Unable to share update APK", error)
            viewModel.reportUpdateInstallFailure(apkFile.absolutePath, "无法读取安装包，请重新下载", fileMissing = true)
            return
        }
        for (action in listOf(Intent.ACTION_VIEW, Intent.ACTION_INSTALL_PACKAGE)) {
            val intent = Intent(action).apply {
                setDataAndType(apkUri, APK_MIME_TYPE)
                clipData = ClipData.newRawUri("HGTV update", apkUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                startActivity(intent)
                viewModel.markUpdateInstallPrompted(apkFile.absolutePath)
                return
            } catch (error: Exception) {
                Log.w("HgtvUpdate", "Unable to open installer: $action", error)
            }
        }
        val message = "无法打开系统安装器，安装包已保留，可重试安装"
        viewModel.reportUpdateInstallFailure(apkFile.absolutePath, message)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun requestInstallPermission(
        action: InstallPermissionAction,
        message: String,
        generalSettingsOnly: Boolean = false,
    ) {
        val apkPath = (action as InstallPermissionAction.InstallDownloadedApk).apkPath
        viewModel.awaitUpdateInstallPermission(apkPath)
        pendingInstallPermissionAction = action
        if (canInstallUnknownApps()) {
            viewModel.resumeUpdateInstallAfterPermission(apkPath)
            return
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        val packageUri = Uri.parse("package:$packageName")
        val candidates = if (generalSettingsOnly) listOf(
            Intent(Settings.ACTION_SETTINGS),
            Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
        ) else listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri),
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
            Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            try {
                permissionSettingsOpen = true
                installPermissionLauncher.launch(intent)
                Log.i("HgtvUpdate", "Opened install permission settings: ${intent.action}")
                return
            } catch (error: Exception) {
                permissionSettingsOpen = false
                Log.w("HgtvUpdate", "Unable to open permission settings: ${intent.action}", error)
            }
        }
        val failureMessage = "无法打开安装权限设置。安装包已保留，请在系统设置中允许 HGTV 安装未知应用"
        viewModel.awaitUpdateInstallPermission(apkPath, failureMessage)
        Toast.makeText(this, failureMessage, Toast.LENGTH_LONG).show()
    }

    private fun handleInstallPermissionResult(action: InstallPermissionAction) {
        val apkPath = (action as InstallPermissionAction.InstallDownloadedApk).apkPath
        val state = viewModel.state.value
        if (state.updateDownloadedApkPath != apkPath || !state.updateAwaitingInstallPermission) return
        if (canInstallUnknownApps()) {
            viewModel.resumeUpdateInstallAfterPermission(apkPath)
            return
        }
        val message = "尚未获得安装授权，安装包已保留。授权后返回应用即可继续安装"
        viewModel.awaitUpdateInstallPermission(apkPath, message)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun canInstallUnknownApps(): Boolean {
        return try {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()
        } catch (error: Exception) {
            Log.w("HgtvUpdate", "Unable to check unknown-app installation permission", error)
            false
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingExportApk", pendingExportApkPath)
        val action = pendingInstallPermissionAction as? InstallPermissionAction.InstallDownloadedApk
        outState.putString("pendingUpdateApk", action?.apkPath)
        super.onSaveInstanceState(outState)
    }
}

private sealed class InstallPermissionAction {
    data class InstallDownloadedApk(val apkPath: String) : InstallPermissionAction()
}

private class TvBoxViewModelFactory(
    private val activity: ComponentActivity,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val confluxStore = com.tvbox.app.conflux.ConfluxStore(activity.applicationContext)
        val confluxEngine = com.tvbox.app.conflux.ConfluxEngine(activity.applicationContext)
        val confluxSource = com.tvbox.app.conflux.ConfluxSource(confluxStore, confluxEngine)
        return TvBoxViewModel(
            initialDeviceMode = activity.detectDeviceMode(),
            repository = DefaultMovieRepository(conflux = confluxSource),
            confluxSource = confluxSource,
            doubanHotRepository = DefaultDoubanHotRepository(
                cache = InMemoryDoubanHotCache(),
            ),
            appUpdateRepository = DefaultAppUpdateRepository(activity.applicationContext),
            videoSourceCatalogRepository = videoSourceCatalogRepository(activity.applicationContext),
            appSettingsRepository = SharedAppSettingsRepository(activity.applicationContext),
            playbackHealthRepository = SharedPlaybackHealthRepository(activity.applicationContext),
            // 手机端保留观看历史，电视端仍然只放内存。
            historyRepository = SharedHistoryRepository(
                activity.applicationContext,
                persistOnDisk = activity.detectDeviceMode() == DeviceMode.Mobile,
            ),
        ) as T
    }
}

private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

private const val IDLE_LOCK_MS = 5 * 60 * 1000L
