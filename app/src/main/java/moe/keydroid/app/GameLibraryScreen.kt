// SPDX-License-Identifier: MIT
package moe.keydroid.app

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class EngineFilter(val key: String?) {
    ALL(null),
    SIGLUS("siglus"),
    REALLIVE("reallive"),
}

data class LaunchErrorState(
    val title: String,
    val detail: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameLibraryScreen(
    games: List<GameEntry>,
    filter: EngineFilter,
    isScanning: Boolean,
    importTask: ImportTaskState?,
    showImportSheet: Boolean,
    launchError: LaunchErrorState?,
    snackbarHostState: SnackbarHostState,
    onSelectFilter: (EngineFilter) -> Unit,
    onOpenGame: (GameEntry) -> Unit,
    onLaunchGame: (GameEntry) -> Unit,
    onDismissLaunchError: () -> Unit,
    onOpenImportSheet: () -> Unit,
    onDismissImportSheet: () -> Unit,
    onPickArchive: () -> Unit,
    onPickFolder: () -> Unit,
    onCancelImport: () -> Unit,
    onClearFinishedImport: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    val filteredGames = remember(games, filter) {
        val target = filter.key
        if (target == null) games else games.filter { it.probe.engine.equals(target, ignoreCase = true) }
    }
    var errorDetailExpanded by remember(launchError) { mutableStateOf(false) }

    Scaffold(
        containerColor = colors.bgCanvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
            )
        },
        topBar = {
            Surface(
                color = colors.bgCanvas,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = type.pageTitle,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = onOpenImportSheet,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            KeyIcon(
                                resId = R.drawable.ic_lucide_plus,
                                contentDescription = stringResource(R.string.nav_import),
                                tint = colors.textPrimary,
                            )
                        }
                        Box(contentAlignment = Alignment.Center) {
                            IconButton(
                                onClick = onOpenImportSheet,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                KeyIcon(
                                    resId = R.drawable.ic_lucide_archive,
                                    contentDescription = stringResource(R.string.nav_import_tasks),
                                    tint = colors.textPrimary,
                                )
                            }
                            if (importTask != null && importTask.stage in setOf(
                                    ImportStage.PREPARING,
                                    ImportStage.EXTRACTING,
                                    ImportStage.PROBING,
                                )
                            ) {
                                val pct = (importTask.progress * 100).toInt().coerceIn(0, 99)
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = colors.accentPrimary,
                                    shadowElevation = 0.dp,
                                    tonalElevation = 0.dp,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 6.dp, end = 4.dp),
                                ) {
                                    Text(
                                        text = "$pct%",
                                        style = type.badge,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                    )
                                }
                            } else if (importTask?.stage == ImportStage.FAILED) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 10.dp, end = 10.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(colors.statusError),
                                )
                            }
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            KeyIcon(
                                resId = R.drawable.ic_lucide_settings,
                                contentDescription = stringResource(R.string.nav_settings),
                                tint = colors.textPrimary,
                            )
                        }
                    }
                    KeyHorizontalHairline()
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            EngineFilterBar(
                selected = filter,
                onSelect = onSelectFilter,
            )

            if (launchError != null) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    KeyStatusBanner(
                        semanticColor = colors.statusError,
                        iconRes = R.drawable.ic_lucide_alert_triangle,
                        title = launchError.title,
                        subtitle = stringResource(R.string.launch_error_missing_files),
                        detailText = launchError.detail,
                        detailExpanded = errorDetailExpanded,
                        onToggleDetail = { errorDetailExpanded = !errorDetailExpanded },
                        trailing = {
                            IconButton(
                                onClick = onDismissLaunchError,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                KeyIcon(
                                    resId = R.drawable.ic_lucide_x,
                                    contentDescription = stringResource(R.string.nav_back),
                                    tint = colors.statusError,
                                    size = 18.dp,
                                )
                            }
                        },
                    )
                }
            }

            if (games.isEmpty() && !isScanning) {
                EmptyLibraryState(
                    onImportClick = onOpenImportSheet,
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
                )
            } else if (filteredGames.isEmpty() && !isScanning) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.library_filter_empty),
                        style = type.body,
                        color = colors.textSecondary,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filteredGames, key = { it.probe.id }) { entry ->
                        GameLibraryCard(
                            entry = entry,
                            onCardClick = { onOpenGame(entry) },
                            onLaunchClick = { onLaunchGame(entry) },
                        )
                    }
                    item {
                        Spacer(
                            modifier = Modifier.windowInsetsPadding(
                                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom),
                            ),
                        )
                    }
                }
            }
        }
    }

    if (showImportSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissImportSheet,
            sheetState = sheetState,
            containerColor = colors.bgSurface,
            contentColor = colors.textPrimary,
            tonalElevation = 0.dp,
            scrimColor = Color.Black.copy(alpha = 0.55f),
            shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
            dragHandle = null,
        ) {
            ImportSheetContent(
                task = importTask,
                onPickArchive = onPickArchive,
                onPickFolder = onPickFolder,
                onCancelImport = onCancelImport,
                onClearFinished = onClearFinishedImport,
                onClose = onDismissImportSheet,
            )
        }
    }
}

@Composable
private fun EngineFilterBar(
    selected: EngineFilter,
    onSelect: (EngineFilter) -> Unit,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    val items = listOf(
        EngineFilter.ALL to stringResource(R.string.filter_all),
        EngineFilter.SIGLUS to stringResource(R.string.filter_siglus),
        EngineFilter.REALLIVE to stringResource(R.string.filter_reallive),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (option, label) ->
            val isSelected = selected == option
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable { onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (isSelected) colors.accentPrimary.copy(alpha = 0.14f) else colors.bgElevated,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isSelected) colors.accentPrimary else colors.borderSubtle,
                    ),
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                ) {
                    Text(
                        text = label,
                        style = type.badge,
                        color = if (isSelected) colors.accentPrimary else colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameLibraryCard(
    entry: GameEntry,
    onCardClick: () -> Unit,
    onLaunchClick: () -> Unit,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    val activePatches = entry.patches.count { it.enabled && it.supported }
    val hasConflict = entry.conflicts.isNotEmpty()
    val canLaunch = isPlayableEngine(entry.probe) && !hasConflict

    KeySurfaceCard(
        onClick = onCardClick,
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 8.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GameCoverThumb(
                coverFile = entry.coverFile,
                title = entry.probe.title,
                size = 56.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = entry.probe.title.ifBlank { File(entry.probe.root).name },
                    style = type.cardTitle,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KeyBadge(
                        text = engineShortName(entry.probe.engine, entry.probe.engineName),
                        containerColor = colors.bgElevated,
                        contentColor = colors.textPrimary,
                        borderColor = colors.borderSubtle,
                    )
                    when {
                        hasConflict -> KeyBadge(
                            text = stringResource(R.string.status_conflict),
                            containerColor = colors.statusError.copy(alpha = 0.12f),
                            contentColor = colors.statusError,
                            borderColor = colors.statusError.copy(alpha = 0.35f),
                        )
                        activePatches > 0 -> KeyBadge(
                            text = stringResource(R.string.status_patched_count, activePatches),
                            containerColor = colors.statusSuccess.copy(alpha = 0.12f),
                            contentColor = colors.statusSuccess,
                            borderColor = colors.statusSuccess.copy(alpha = 0.35f),
                        )
                        else -> KeyBadge(
                            text = stringResource(R.string.status_original),
                            containerColor = colors.bgElevated,
                            contentColor = colors.textSecondary,
                        )
                    }
                    Text(
                        text = formatByteSize(entry.sizeBytes),
                        style = type.metaMono,
                        color = colors.textSecondary,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
            }
            Button(
                onClick = onLaunchClick,
                enabled = canLaunch,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentPrimary,
                    contentColor = Color.White,
                    disabledContainerColor = colors.bgElevated,
                    disabledContentColor = colors.textMuted,
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                KeyIcon(
                    resId = R.drawable.ic_lucide_play,
                    contentDescription = null,
                    tint = if (canLaunch) Color.White else colors.textMuted,
                    size = 16.dp,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_launch_short),
                    style = type.cardTitle,
                )
            }
        }
    }
}

@Composable
private fun EmptyLibraryState(
    onImportClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = colors.bgSurface,
            border = BorderStroke(1.dp, colors.borderSubtle),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier.size(64.dp),
                contentAlignment = Alignment.Center,
            ) {
                KeyIcon(
                    resId = R.drawable.ic_lucide_gamepad_2,
                    contentDescription = null,
                    tint = colors.textMuted,
                    size = 28.dp,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.library_empty_title),
            style = type.cardTitle,
            color = colors.textPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.library_empty_subtitle),
            style = type.body,
            color = colors.textSecondary,
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onImportClick,
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accentPrimary,
                contentColor = Color.White,
            ),
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
        ) {
            KeyIcon(
                resId = R.drawable.ic_lucide_plus,
                contentDescription = null,
                tint = Color.White,
                size = 18.dp,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.action_import_game),
                style = type.cardTitle,
            )
        }
    }
}

@Composable
private fun ImportSheetContent(
    task: ImportTaskState?,
    onPickArchive: () -> Unit,
    onPickFolder: () -> Unit,
    onCancelImport: () -> Unit,
    onClearFinished: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    val isRunning = task != null && task.stage in setOf(
        ImportStage.PREPARING,
        ImportStage.EXTRACTING,
        ImportStage.PROBING,
    )
    var detailExpanded by remember(task?.id, task?.stage) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.import_sheet_title),
                style = type.pageTitle,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                KeyIcon(
                    resId = R.drawable.ic_lucide_x,
                    contentDescription = stringResource(R.string.nav_back),
                    tint = colors.textSecondary,
                )
            }
        }

        if (task != null) {
            when (task.stage) {
                ImportStage.PREPARING, ImportStage.EXTRACTING, ImportStage.PROBING -> {
                    val stageLabel = when (task.stage) {
                        ImportStage.PREPARING -> stringResource(R.string.import_stage_preparing)
                        ImportStage.EXTRACTING -> stringResource(R.string.import_stage_extracting)
                        ImportStage.PROBING -> stringResource(R.string.import_stage_probing)
                        ImportStage.DONE, ImportStage.FAILED, ImportStage.CANCELLED -> ""
                    }
                    KeySurfaceCard(
                        containerColor = colors.bgElevated,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = task.fileName.ifBlank { stringResource(R.string.nav_import_tasks) },
                                        style = type.cardTitle,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stageLabel,
                                        style = type.body,
                                        color = colors.textSecondary,
                                    )
                                }
                                IconButton(
                                    onClick = onCancelImport,
                                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                                ) {
                                    KeyIcon(
                                        resId = R.drawable.ic_lucide_x,
                                        contentDescription = stringResource(R.string.action_cancel_task),
                                        tint = colors.textPrimary,
                                        size = 18.dp,
                                    )
                                }
                            }
                            if (task.totalBytes > 0 && task.stage == ImportStage.EXTRACTING) {
                                LinearProgressIndicator(
                                    progress = { task.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(6.dp)),
                                    color = colors.accentPrimary,
                                    trackColor = colors.borderSubtle,
                                    strokeCap = StrokeCap.Round,
                                    drawStopIndicator = {},
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "${formatByteSize(task.processedBytes)} / ${formatByteSize(task.totalBytes)}",
                                        style = type.metaMono,
                                        color = colors.textSecondary,
                                    )
                                    Text(
                                        text = "${(task.progress * 100).toInt().coerceIn(0, 100)}%",
                                        style = type.metaMono,
                                        color = colors.textPrimary,
                                    )
                                }
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(6.dp)),
                                    color = colors.accentPrimary,
                                    trackColor = colors.borderSubtle,
                                    strokeCap = StrokeCap.Round,
                                )
                            }
                        }
                    }
                }
                ImportStage.DONE -> {
                    KeyStatusBanner(
                        semanticColor = colors.statusSuccess,
                        iconRes = R.drawable.ic_lucide_check_circle_2,
                        title = stringResource(R.string.import_stage_done),
                        subtitle = task.fileName,
                        trailing = {
                            IconButton(
                                onClick = onClearFinished,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                KeyIcon(
                                    resId = R.drawable.ic_lucide_x,
                                    contentDescription = stringResource(R.string.nav_back),
                                    tint = colors.statusSuccess,
                                    size = 18.dp,
                                )
                            }
                        },
                    )
                }
                ImportStage.FAILED -> {
                    KeyStatusBanner(
                        semanticColor = colors.statusError,
                        iconRes = R.drawable.ic_lucide_alert_triangle,
                        title = stringResource(R.string.import_stage_failed),
                        subtitle = task.message ?: stringResource(R.string.import_error_unrecognized_game),
                        detailText = task.technicalDetail,
                        detailExpanded = detailExpanded,
                        onToggleDetail = if (task.technicalDetail.isNullOrBlank()) null else {
                            { detailExpanded = !detailExpanded }
                        },
                        trailing = {
                            IconButton(
                                onClick = onClearFinished,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                KeyIcon(
                                    resId = R.drawable.ic_lucide_x,
                                    contentDescription = stringResource(R.string.nav_back),
                                    tint = colors.statusError,
                                    size = 18.dp,
                                )
                            }
                        },
                    )
                }
                ImportStage.CANCELLED -> {
                    KeyStatusBanner(
                        semanticColor = colors.statusWarning,
                        iconRes = R.drawable.ic_lucide_alert_triangle,
                        title = stringResource(R.string.import_stage_cancelled),
                        subtitle = task.fileName,
                        trailing = {
                            IconButton(
                                onClick = onClearFinished,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                KeyIcon(
                                    resId = R.drawable.ic_lucide_x,
                                    contentDescription = stringResource(R.string.nav_back),
                                    tint = colors.statusWarning,
                                    size = 18.dp,
                                )
                            }
                        },
                    )
                }
            }
        } else {
            Text(
                text = stringResource(R.string.import_tasks_empty),
                style = type.body,
                color = colors.textMuted,
            )
        }

        ImportEntryRow(
            iconRes = R.drawable.ic_lucide_archive,
            title = stringResource(R.string.import_entry_archive),
            subtitle = stringResource(R.string.import_entry_archive_desc),
            enabled = !isRunning,
            onClick = onPickArchive,
        )
        ImportEntryRow(
            iconRes = R.drawable.ic_lucide_folder_plus,
            title = stringResource(R.string.import_entry_folder),
            subtitle = stringResource(R.string.import_entry_folder_desc),
            enabled = !isRunning,
            onClick = onPickFolder,
        )
    }
}

@Composable
private fun ImportEntryRow(
    iconRes: Int,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    KeySurfaceCard(
        onClick = if (enabled) onClick else null,
        containerColor = colors.bgElevated,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KeyIcon(
                resId = iconRes,
                contentDescription = null,
                tint = if (enabled) colors.accentPrimary else colors.textMuted,
                size = 20.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = type.cardTitle,
                    color = if (enabled) colors.textPrimary else colors.textMuted,
                )
                Text(
                    text = subtitle,
                    style = type.body,
                    color = if (enabled) colors.textSecondary else colors.textMuted,
                )
            }
            KeyIcon(
                resId = R.drawable.ic_lucide_chevron_right,
                contentDescription = null,
                tint = colors.textMuted,
                size = 18.dp,
            )
        }
    }
}

@Composable
fun GameCoverThumb(
    coverFile: File?,
    title: String,
    size: Dp,
) {
    val colors = KeyTheme.colors
    val bitmap by produceState<ImageBitmap?>(initialValue = null, coverFile?.absolutePath) {
        value = withContext(Dispatchers.IO) {
            coverFile?.takeIf(File::isFile)?.let { decodeCoverThumbnail(it, maxPx = 256) }
        }
    }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = Modifier.size(size),
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                KeyIcon(
                    resId = R.drawable.ic_lucide_gamepad_2,
                    contentDescription = null,
                    tint = colors.textMuted,
                    size = 24.dp,
                )
            }
        }
    }
}

fun engineShortName(engine: String, fallback: String): String = when (engine.lowercase()) {
    "siglus" -> "Siglus"
    "reallive" -> "RealLive"
    else -> fallback
}

private fun decodeCoverThumbnail(file: File, maxPx: Int): ImageBitmap? = runCatching {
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
