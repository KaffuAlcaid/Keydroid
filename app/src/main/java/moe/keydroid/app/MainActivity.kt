// SPDX-License-Identifier: MIT
package moe.keydroid.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LOG_TAG = "KeydroidProbe"

private data class ProbeSnapshot(
    val targetPath: String,
    val selectedNls: String?,
    val dirExists: Boolean,
    val entryCount: Int,
    val probeResult: Result<GameProbeResult>,
    val scanResult: Result<List<GameProbeResult>>,
    val coverBitmap: ImageBitmap?,
)

private val KeyDarkColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF062033),
    secondary = Color(0xFF7DD3FC),
    background = Color(0xFF0A101D),
    surface = Color(0xFF111827),
    surfaceVariant = Color(0xFF1B2436),
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF2B384F),
)

private val KeyLightColors = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color.White,
    secondary = Color(0xFF0369A1),
    background = Color(0xFFF4F7FB),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE9F0F8),
    onBackground = Color(0xFF0F172A),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val externalBase = getExternalFilesDir(null)
        val defaultSample = externalBase?.also(::ensurePhase1Dirs)?.let { File(it, "probe_sample") }
        val coverCache = File(cacheDir, "probe_covers").apply { mkdirs() }
        val pageSizeBytes = Os.sysconf(OsConstants._SC_PAGESIZE)
        val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val linkCaps = probeLinkCapabilities(filesDir, externalBase)

        Log.i(
            LOG_TAG,
            "Phase0 init: abi=$primaryAbi devicePageSize=$pageSizeBytes sdk=${Build.VERSION.SDK_INT} externalBase=${externalBase?.absolutePath} $linkCaps"
        )

        setContent {
            val colors = if (isSystemInDarkTheme()) KeyDarkColors else KeyLightColors
            MaterialTheme(colorScheme = colors) {
                Phase0DiagnosticScreen(
                    externalBase = externalBase,
                    defaultTargetPath = defaultSample?.absolutePath ?: "",
                    coverCacheDir = coverCache,
                    primaryAbi = primaryAbi,
                    pageSizeBytes = pageSizeBytes,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Phase0DiagnosticScreen(
    externalBase: File?,
    defaultTargetPath: String,
    coverCacheDir: File,
    primaryAbi: String,
    pageSizeBytes: Long,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHost = remember { SnackbarHostState() }

    var pathInput by remember { mutableStateOf("probe_sample") }
    var fontInput by remember { mutableStateOf("") }
    var selectedNls by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var discoveredFonts by remember { mutableStateOf<List<File>>(emptyList()) }
    var snapshot by remember { mutableStateOf<ProbeSnapshot?>(null) }

    fun resolvePosixPath(raw: String): File {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return File(defaultTargetPath)
        val candidate = File(trimmed)
        return if (candidate.isAbsolute || externalBase == null) candidate else File(externalBase, trimmed)
    }

    val resolvedFont = remember(fontInput, externalBase) {
        val trimmed = fontInput.trim()
        if (trimmed.isEmpty()) null else resolvePosixPath(trimmed)
    }

    fun executeProbe(rawPath: String, nls: String?) {
        if (loading) return
        scope.launch {
            loading = true
            try {
                val targetDir = resolvePosixPath(rawPath)
                val (snap, fonts) = withContext(Dispatchers.IO) {
                    val exists = targetDir.isDirectory
                    val entries = if (exists) runCatching { targetDir.listFiles()?.size ?: 0 }.getOrDefault(0) else 0
                    val probe = NativeProbe.probe(targetDir, nls, coverCacheDir)
                    val scan = NativeProbe.scan(targetDir, depth = 2, coverCacheDir = coverCacheDir)

                    probe.onSuccess {
                        Log.i(
                            LOG_TAG,
                            "probe ok: root=${it.root} engine=${it.engine} supported=${it.supported} title=${it.title} nls=${it.nls} evidence=${it.evidence}"
                        )
                    }.onFailure { err ->
                        Log.e(LOG_TAG, "probe failed: target=${targetDir.absolutePath} reason=${err.message}", err)
                    }
                    scan.onSuccess { list ->
                        Log.i(LOG_TAG, "scan ok: target=${targetDir.absolutePath} count=${list.size} items=$list")
                    }.onFailure { err ->
                        Log.e(LOG_TAG, "scan failed: target=${targetDir.absolutePath} reason=${err.message}", err)
                    }

                    val coverBmp = probe.getOrNull()?.cover
                        ?.let(::File)
                        ?.takeIf(File::isFile)
                        ?.let { decodeThumbnail(it, maxPx = 288) }

                    val fontCandidates = listOfNotNull(
                        externalBase?.let { File(it, "fonts") },
                        File(targetDir, "font"),
                        File(targetDir, "fonts"),
                        File(targetDir, "dat"),
                    )
                        .filter(File::isDirectory)
                        .flatMap { dir ->
                            runCatching {
                                dir.listFiles().orEmpty().filter {
                                    it.isFile && it.extension.lowercase() in setOf("ttf", "otf", "ttc")
                                }
                            }.getOrDefault(emptyList())
                        }
                        .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
                        .sortedBy { it.name.lowercase() }
                        .take(8)

                    ProbeSnapshot(
                        targetPath = targetDir.absolutePath,
                        selectedNls = nls,
                        dirExists = exists,
                        entryCount = entries,
                        probeResult = probe,
                        scanResult = scan,
                        coverBitmap = coverBmp,
                    ) to fontCandidates
                }
                discoveredFonts = fonts
                snapshot = snap
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        executeProbe(pathInput, selectedNls)
    }

    val nlsOptions = listOf(
        null to "Auto",
        "sjis" to "SJIS",
        "gbk" to "GBK",
        "big5" to "Big5",
        "utf8" to "UTF-8",
    )
    val quickPaths = listOf("probe_sample", "probe_sample/siglus", "probe_sample/reallive", "games")

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHost) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header + Device Telemetry
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Keydroid",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    StatusPill(
                        text = "Phase 1 · Dual-Engine Player",
                        container = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        content = MaterialTheme.colorScheme.primary,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusPill("ABI $primaryAbi")
                    StatusPill(
                        text = "Page Size ${pageSizeBytes} B",
                        container = if (pageSizeBytes == 16384L) {
                            Color(0xFF10B981).copy(alpha = 0.16f)
                        } else {
                            Color(0xFFF59E0B).copy(alpha = 0.16f)
                        },
                        content = if (pageSizeBytes == 16384L) Color(0xFF34D399) else Color(0xFFFBBF24),
                    )
                    StatusPill("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                }
            }

            // Target Control Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "探测路径（应用私有 POSIX 目录）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedTextField(
                        value = pathInput,
                        onValueChange = { pathInput = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("相对 files/ 路径或绝对路径") },
                        supportingText = {
                            Text(
                                text = resolvePosixPath(pathInput).absolutePath,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = FontFamily.Monospace,
                            )
                        },
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        quickPaths.forEach { preset ->
                            FilterChip(
                                selected = pathInput == preset,
                                onClick = {
                                    pathInput = preset
                                    executeProbe(preset, selectedNls)
                                },
                                label = { Text(preset, style = MaterialTheme.typography.labelMedium) },
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

                    Text(
                        text = "字符编码提示 (NLS)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        nlsOptions.forEach { (id, label) ->
                            FilterChip(
                                selected = selectedNls == id,
                                onClick = {
                                    selectedNls = id
                                    executeProbe(pathInput, id)
                                },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

                    Text(
                        text = "外挂中文字体（可选 .ttf / .otf / .ttc）",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = fontInput,
                        onValueChange = { fontInput = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("留空则使用默认回退，或输入 fonts/xxx.otf") },
                        supportingText = {
                            val resolved = resolvedFont
                            Text(
                                text = when {
                                    resolved == null -> "默认（未指定外挂字体）"
                                    resolved.isFile -> "已就绪: ${resolved.absolutePath}"
                                    else -> "文件不存在: ${resolved.absolutePath}"
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = FontFamily.Monospace,
                            )
                        },
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = fontInput.isBlank(),
                            onClick = { fontInput = "" },
                            label = { Text("默认") },
                        )
                        discoveredFonts.forEach { file ->
                            val selected = resolvedFont?.let {
                                runCatching { it.canonicalPath == file.canonicalPath }.getOrDefault(false)
                            } == true
                            FilterChip(
                                selected = selected,
                                onClick = { fontInput = file.absolutePath },
                                label = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { executeProbe(pathInput, selectedNls) },
                            enabled = !loading,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            if (loading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (loading) "探测中..." else "运行 Probe & Scan")
                        }
                        OutlinedButton(
                            onClick = {
                                val target = resolvePosixPath(pathInput).absolutePath
                                val cmd = "adb push \"<游戏目录>\" \"$target\""
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                cm?.setPrimaryClip(ClipData.newPlainText("adb push", cmd))
                                scope.launch { snackbarHost.showSnackbar("已复制 adb push 目标路径命令") }
                            },
                        ) {
                            Text("复制 adb 命令")
                        }
                    }
                }
            }

            // Probe Result Card
            snapshot?.let { snap ->
                ProbeResultCard(snap, resolvedFont)
                ScanResultCard(snap, resolvedFont)
            }
        }
    }
}

private fun isPlayableEngine(info: GameProbeResult): Boolean =
    info.supported && info.engine in setOf("siglus", "reallive")

private fun launchPlayer(context: Context, info: GameProbeResult, fontFile: File?) {
    val player = if (info.engine == "siglus") SiglusPlayerActivity::class.java else RealLivePlayerActivity::class.java
    val intent = Intent(context, player)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra("extra_game_dir", info.root)
        .putExtra("extra_engine", info.engine)
    info.nls?.let { intent.putExtra("extra_nls", it) }
    fontFile?.takeIf(File::isFile)?.let { intent.putExtra("extra_font_path", it.absolutePath) }
    context.startActivity(intent)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProbeResultCard(snap: ProbeSnapshot, selectedFont: File?) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "game_probe_json 识别结果",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                StatusPill(
                    text = if (snap.dirExists) "目录存在 · ${snap.entryCount} 项" else "目录不存在",
                    container = MaterialTheme.colorScheme.surfaceVariant,
                    content = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            snap.probeResult.onSuccess { info ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (snap.coverBitmap != null) {
                        Image(
                            bitmap = snap.coverBitmap,
                            contentDescription = info.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = info.title.ifBlank { "(未命名目录)" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StatusPill(
                                text = "${info.engineName} (${info.engine})",
                                container = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                content = MaterialTheme.colorScheme.primary,
                            )
                            StatusPill(
                                text = if (info.supported) "Supported" else "Unsupported",
                                container = if (info.supported) {
                                    Color(0xFF10B981).copy(alpha = 0.16f)
                                } else {
                                    Color(0xFFF59E0B).copy(alpha = 0.16f)
                                },
                                content = if (info.supported) Color(0xFF34D399) else Color(0xFFFBBF24),
                            )
                            info.nls?.let { StatusPill("NLS: $it") }
                        }
                    }
                }

                info.unsupportedReason?.let { reason ->
                    Surface(
                        color = Color(0xFFF59E0B).copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = reason,
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFBBF24),
                        )
                    }
                }

                KeyValueLine("ID", info.id)
                KeyValueLine("POSIX Root", info.root)
                if (info.evidence.isNotEmpty()) {
                    KeyValueLine("判定依据", info.evidence.joinToString(" · "))
                }
                if (info.nlsOptions.isNotEmpty()) {
                    KeyValueLine("可选编码", info.nlsOptions.joinToString(", ") { "${it.id}(${it.label})" })
                }
                if (isPlayableEngine(info)) {
                    Button(
                        onClick = { launchPlayer(context, info, selectedFont) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        val fontHint = selectedFont?.takeIf(File::isFile)?.let { " · ${it.name}" } ?: ""
                        Text("启动游戏 (${info.engineName}$fontHint)")
                    }
                }
            }.onFailure { err ->
                Surface(
                    color = Color(0xFFEF4444).copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "JNI / IO 错误",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF87171),
                        )
                        Text(
                            text = err.message ?: err.javaClass.simpleName,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFFCA5A5),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanResultCard(snap: ProbeSnapshot, selectedFont: File?) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "game_scan_json 子目录扫描 (depth=2)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            snap.scanResult.onSuccess { items ->
                if (items.isEmpty()) {
                    Text(
                        text = "未发现嵌套游戏目录（可将游戏目录 push 至 ${snap.targetPath} 后重测）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    items.forEachIndexed { idx, item ->
                        if (idx > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    "${item.engineName} · ${item.root}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isPlayableEngine(item)) {
                                FilledTonalButton(
                                    onClick = { launchPlayer(context, item, selectedFont) },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                ) {
                                    Text("启动", style = MaterialTheme.typography.labelMedium)
                                }
                            } else {
                                StatusPill(item.engineName)
                            }
                        }
                    }
                }
            }.onFailure { err ->
                Text(
                    text = "scan 异常: ${err.message ?: err.javaClass.simpleName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFF87171),
                )
            }
        }
    }
}

private fun ensurePhase1Dirs(base: File) {
    // Pre-create app-owned subdirectories so adb push preserves app UID under Android 17 FUSE.
    val tree = listOf(
        "fonts",
        "probe_sample/siglus",
        "probe_sample/reallive",
        "games/stella/bgm", "games/stella/dat", "games/stella/font", "games/stella/g00",
        "games/stella/gan", "games/stella/koe", "games/stella/manual", "games/stella/mov",
        "games/stella/savedata", "games/stella/save_chs", "games/stella/wav",
        "games/kud/BGM", "games/kud/DAT", "games/kud/G00", "games/kud/GAN",
        "games/kud/KOE", "games/kud/MANUAL/image", "games/kud/MOV", "games/kud/SAVEDATA",
        "games/kud/SYS/img", "games/kud/WAV",
    )
    for (rel in tree) File(base, rel).mkdirs()
}

private fun probeLinkCapabilities(internalDir: File, externalDir: File?): String {
    fun testDir(label: String, base: File?): String {
        if (base == null) return "$label=unavailable"
        val dir = File(base, ".link_probe")
        dir.mkdirs()
        val src = File(dir, "src.tmp")
        val hard = File(dir, "hard.tmp")
        val sym = File(dir, "sym.tmp")
        return try {
            src.writeText("ok")
            val hardRes = runCatching { Os.link(src.absolutePath, hard.absolutePath) }
                .fold(onSuccess = { "ok" }, onFailure = { it.message ?: it.javaClass.simpleName })
            val symRes = runCatching { Os.symlink(src.absolutePath, sym.absolutePath) }
                .fold(onSuccess = { "ok" }, onFailure = { it.message ?: it.javaClass.simpleName })
            "$label(hard=$hardRes,sym=$symRes)"
        } catch (t: Throwable) {
            "$label(err=${t.message ?: t.javaClass.simpleName})"
        } finally {
            dir.deleteRecursively()
        }
    }
    return "${testDir("intLink", internalDir)} ${testDir("extLink", externalDir)}"
}

private fun decodeThumbnail(file: File, maxPx: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > maxPx * 2 || bounds.outHeight / sample > maxPx * 2) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
}.getOrNull()

@Composable
private fun KeyValueLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun StatusPill(
    text: String,
    container: Color = MaterialTheme.colorScheme.surfaceVariant,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(container)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = content,
        )
    }
}
