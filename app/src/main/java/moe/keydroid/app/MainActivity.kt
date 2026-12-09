// SPDX-License-Identifier: MIT
package moe.keydroid.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AppScreen {
    LIBRARY,
    DETAIL,
    SETTINGS,
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = GameRepository(applicationContext)
        setContent {
            KeyDroidApp(
                activity = this,
                repository = repository,
            )
        }
    }
}

@Composable
private fun KeyDroidApp(
    activity: ComponentActivity,
    repository: GameRepository,
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val systemDark = isSystemInDarkTheme()

    var themeMode by remember { mutableStateOf(repository.themeMode) }
    val darkTheme = when (themeMode) {
        ThemeMode.FOLLOW_SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    LaunchedEffect(darkTheme) {
        val barStyle = if (darkTheme) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        }
        activity.enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
    }

    var screen by remember { mutableStateOf(AppScreen.LIBRARY) }
    var filter by remember { mutableStateOf(EngineFilter.ALL) }
    var selectedGameId by remember { mutableStateOf<String?>(null) }

    var games by remember { mutableStateOf<List<GameEntry>>(emptyList()) }
    var isScanning by remember { mutableStateOf(true) }
    var fonts by remember { mutableStateOf<List<File>>(emptyList()) }
    var selectedFontPath by remember { mutableStateOf(repository.defaultFontPath) }
    var diagnostics by remember { mutableStateOf(repository.diagnosticsReport()) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    var showImportSheet by remember { mutableStateOf(false) }
    var importTask by remember { mutableStateOf<ImportTaskState?>(null) }
    var importJob by remember { mutableStateOf<Job?>(null) }
    var launchError by remember { mutableStateOf<LaunchErrorState?>(null) }

    var pendingSaveGameRoot by remember { mutableStateOf<File?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTrigger++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(refreshTrigger) {
        isScanning = true
        val (loadedGames, loadedFonts, report) = withContext(Dispatchers.IO) {
            Triple(
                repository.scanGames(),
                repository.listFonts(),
                repository.diagnosticsReport(),
            )
        }
        games = loadedGames
        fonts = loadedFonts
        diagnostics = report
        selectedFontPath = repository.defaultFontPath
        isScanning = false
    }

    fun startImport(treeUri: Uri?, archiveUri: Uri?) {
        if (importJob?.isActive == true) return
        importJob = scope.launch {
            try {
                val imported = if (treeUri != null) {
                    repository.importFolder(treeUri) { importTask = it }
                } else {
                    repository.importArchive(archiveUri!!) { importTask = it }
                }
                refreshTrigger++
                val title = imported.title.ifBlank { File(imported.root).name }
                snackbarHostState.showSnackbar(activity.getString(R.string.import_success_toast, title))
            } catch (_: CancellationException) {
                refreshTrigger++
            } catch (_: Exception) {
                refreshTrigger++
            }
        }
    }

    val pickArchiveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            showImportSheet = true
            startImport(treeUri = null, archiveUri = uri)
        }
    }

    val pickFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            showImportSheet = true
            startImport(treeUri = uri, archiveUri = null)
        }
    }

    val pickFontLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.importFont(uri) } }
                .onSuccess { imported ->
                    repository.defaultFontPath = imported.absolutePath
                    selectedFontPath = imported.absolutePath
                    refreshTrigger++
                    snackbarHostState.showSnackbar(
                        activity.getString(R.string.settings_font_imported, imported.name),
                    )
                }
                .onFailure { err ->
                    snackbarHostState.showSnackbar(
                        (err as? ImportException)?.userMessage
                            ?: err.message
                            ?: activity.getString(R.string.import_stage_failed),
                    )
                }
        }
    }

    val exportSavesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val gameRoot = pendingSaveGameRoot ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.exportSaves(gameRoot, uri) } }
                .onSuccess { count ->
                    refreshTrigger++
                    snackbarHostState.showSnackbar(activity.getString(R.string.save_export_success, count))
                }
                .onFailure { err ->
                    val msg = err.message ?: activity.getString(R.string.save_io_failed)
                    repository.recordLog("导出存档失败: $msg")
                    snackbarHostState.showSnackbar(msg)
                }
        }
    }

    val importSavesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val gameRoot = pendingSaveGameRoot ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.importSaves(gameRoot, uri) } }
                .onSuccess { count ->
                    refreshTrigger++
                    snackbarHostState.showSnackbar(activity.getString(R.string.save_import_success, count))
                }
                .onFailure { err ->
                    val msg = err.message ?: activity.getString(R.string.save_io_failed)
                    repository.recordLog("导入存档失败: $msg")
                    snackbarHostState.showSnackbar(msg)
                }
        }
    }

    fun launchGameEntry(entry: GameEntry) {
        if (!isPlayableEngine(entry.probe) || entry.conflicts.isNotEmpty()) return
        val root = File(entry.probe.root)
        if (!root.isDirectory) {
            val detail = "Missing directory: ${root.absolutePath}"
            repository.recordLog(detail)
            launchError = LaunchErrorState(
                title = activity.getString(R.string.launch_error_title),
                detail = detail,
            )
            return
        }
        val player = if (entry.probe.engine.equals("siglus", ignoreCase = true)) {
            SiglusPlayerActivity::class.java
        } else {
            RealLivePlayerActivity::class.java
        }
        val fontFile = selectedFontPath?.takeIf(String::isNotBlank)?.let(::File)?.takeIf(File::isFile)
        val nls = repository.getNlsOverride(entry.probe.id) ?: entry.probe.nls
        val intent = Intent(activity, player)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("extra_game_dir", entry.probe.root)
            .putExtra("extra_engine", entry.probe.engine)
            .apply {
                nls?.let { putExtra("extra_nls", it) }
                fontFile?.let { putExtra("extra_font_path", it.absolutePath) }
            }
        runCatching {
            activity.startActivity(intent)
            repository.markPlayed(entry.probe.id)
            repository.recordLog("启动游戏：${entry.probe.engine} (${entry.probe.root})")
            launchError = null
        }.onFailure { err ->
            val detail = err.stackTraceToString().take(800)
            repository.recordLog("启动失败：${err.message}")
            launchError = LaunchErrorState(
                title = activity.getString(R.string.launch_error_title),
                detail = detail,
            )
        }
    }

    BackHandler(enabled = screen != AppScreen.LIBRARY) {
        screen = AppScreen.LIBRARY
    }

    KeyDroidTheme(darkTheme = darkTheme) {
        when (screen) {
            AppScreen.LIBRARY -> {
                GameLibraryScreen(
                    games = games,
                    filter = filter,
                    isScanning = isScanning,
                    importTask = importTask,
                    showImportSheet = showImportSheet,
                    launchError = launchError,
                    snackbarHostState = snackbarHostState,
                    onSelectFilter = { filter = it },
                    onOpenGame = { entry ->
                        selectedGameId = entry.probe.id
                        screen = AppScreen.DETAIL
                    },
                    onLaunchGame = ::launchGameEntry,
                    onDismissLaunchError = { launchError = null },
                    onOpenImportSheet = { showImportSheet = true },
                    onDismissImportSheet = { showImportSheet = false },
                    onPickArchive = { pickArchiveLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/x-7z-compressed", "*/*")) },
                    onPickFolder = { pickFolderLauncher.launch(null) },
                    onCancelImport = { importJob?.cancel() },
                    onClearFinishedImport = { importTask = null },
                    onOpenSettings = { screen = AppScreen.SETTINGS },
                )
            }
            AppScreen.DETAIL -> {
                val entry = games.firstOrNull { it.probe.id == selectedGameId }
                if (entry == null) {
                    LaunchedEffect(Unit) { screen = AppScreen.LIBRARY }
                } else {
                    val gameRoot = File(entry.probe.root)
                    val globalFontName = selectedFontPath?.takeIf(String::isNotBlank)?.let { File(it).name }
                    val nlsOverride = repository.getNlsOverride(entry.probe.id) ?: entry.probe.nls
                    GameDetailScreen(
                        entry = entry,
                        globalFontName = globalFontName,
                        selectedNls = nlsOverride,
                        snackbarHostState = snackbarHostState,
                        onBack = { screen = AppScreen.LIBRARY },
                        onLaunchGame = { launchGameEntry(entry) },
                        onRestoreOriginal = {
                            scope.launch {
                                runCatching { withContext(Dispatchers.IO) { repository.restoreOriginal(gameRoot) } }
                                    .onSuccess {
                                        refreshTrigger++
                                        snackbarHostState.showSnackbar(
                                            activity.getString(R.string.patch_restore_success),
                                        )
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: activity.getString(R.string.save_io_failed))
                                    }
                            }
                        },
                        onTogglePatch = { patch, enabled ->
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        repository.togglePatch(gameRoot, patch.id, enabled)
                                    }
                                }.onSuccess {
                                    refreshTrigger++
                                }.onFailure { err ->
                                    snackbarHostState.showSnackbar(
                                        err.message ?: activity.getString(R.string.patch_verify_failed),
                                    )
                                }
                            }
                        },
                        onSelectNls = { nls ->
                            repository.setNlsOverride(entry.probe.id, nls)
                            refreshTrigger++
                        },
                        onExportSaves = {
                            if (entry.saveCount == 0) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        activity.getString(R.string.save_export_empty),
                                    )
                                }
                            } else {
                                pendingSaveGameRoot = gameRoot
                                val slug = entry.probe.title.ifBlank { gameRoot.name }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                exportSavesLauncher.launch("$slug-saves.zip")
                            }
                        },
                        onImportSaves = {
                            pendingSaveGameRoot = gameRoot
                            importSavesLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
                        },
                    )
                }
            }
            AppScreen.SETTINGS -> {
                SettingsScreen(
                    themeMode = themeMode,
                    fonts = fonts,
                    selectedFontPath = selectedFontPath,
                    diagnostics = diagnostics,
                    snackbarHostState = snackbarHostState,
                    onBack = { screen = AppScreen.LIBRARY },
                    onSelectTheme = { mode ->
                        themeMode = mode
                        repository.themeMode = mode
                    },
                    onSelectFont = { path ->
                        selectedFontPath = path
                        repository.defaultFontPath = path
                    },
                    onImportFont = { pickFontLauncher.launch(arrayOf("font/*", "application/octet-stream", "*/*")) },
                    onOpenUrl = { url ->
                        runCatching {
                            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    },
                    onCopyDiagnostics = { text ->
                        val cm = activity.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(ClipData.newPlainText("KeyDroid Diagnostics", text))
                        scope.launch {
                            snackbarHostState.showSnackbar(activity.getString(R.string.diagnostics_copied))
                        }
                    },
                )
            }
        }
    }
}
