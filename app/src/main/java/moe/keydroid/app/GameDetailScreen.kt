// SPDX-License-Identifier: MIT
package moe.keydroid.app

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GameDetailScreen(
    entry: GameEntry,
    globalFontName: String?,
    selectedNls: String?,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onLaunchGame: () -> Unit,
    onRestoreOriginal: () -> Unit,
    onTogglePatch: (PatchEntry, Boolean) -> Unit,
    onSelectNls: (String?) -> Unit,
    onExportSaves: () -> Unit,
    onImportSaves: () -> Unit,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    val hasConflicts = entry.conflicts.isNotEmpty()
    val hasActivePatches = entry.patches.any { it.enabled && it.supported }
    val launchAllowed = isPlayableEngine(entry.probe) && !hasConflicts
    var conflictDetailExpanded by remember(entry.probe.id, entry.conflicts) { mutableStateOf(false) }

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
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            KeyIcon(
                                resId = R.drawable.ic_lucide_arrow_left,
                                contentDescription = stringResource(R.string.nav_back),
                                tint = colors.textPrimary,
                            )
                        }
                        Text(
                            text = stringResource(R.string.detail_title),
                            style = type.pageTitle,
                            color = colors.textPrimary,
                        )
                    }
                    KeyHorizontalHairline()
                }
            }
        },
        bottomBar = {
            Surface(
                color = colors.bgSurface,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                ) {
                    KeyHorizontalHairline()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onExportSaves,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, colors.borderSubtle),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.bgElevated,
                                contentColor = colors.textPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            KeyIcon(
                                resId = R.drawable.ic_lucide_upload,
                                contentDescription = null,
                                tint = colors.textPrimary,
                                size = 18.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_export_saves),
                                style = type.cardTitle,
                            )
                        }
                        OutlinedButton(
                            onClick = onImportSaves,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, colors.borderSubtle),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.bgElevated,
                                contentColor = colors.textPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            KeyIcon(
                                resId = R.drawable.ic_lucide_download,
                                contentDescription = null,
                                tint = colors.textPrimary,
                                size = 18.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_import_saves),
                                style = type.cardTitle,
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Game Header Card
            KeySurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GameCoverThumb(
                            coverFile = entry.coverFile,
                            title = entry.probe.title,
                            size = 64.dp,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = entry.probe.title.ifBlank { File(entry.probe.root).name },
                                style = type.pageTitle,
                                color = colors.textPrimary,
                                maxLines = 2,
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
                                Text(
                                    text = formatByteSize(entry.sizeBytes),
                                    style = type.metaMono,
                                    color = colors.textSecondary,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                                Text(
                                    text = stringResource(R.string.detail_saves_count, entry.saveCount),
                                    style = type.metaMono,
                                    color = colors.textSecondary,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onLaunchGame,
                            enabled = launchAllowed,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentPrimary,
                                contentColor = Color.White,
                                disabledContainerColor = colors.bgElevated,
                                disabledContentColor = colors.textMuted,
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            KeyIcon(
                                resId = R.drawable.ic_lucide_play,
                                contentDescription = null,
                                tint = if (launchAllowed) Color.White else colors.textMuted,
                                size = 18.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_launch_game),
                                style = type.cardTitle,
                            )
                        }

                        if (hasActivePatches) {
                            OutlinedButton(
                                onClick = onRestoreOriginal,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, colors.borderSubtle),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = colors.bgElevated,
                                    contentColor = colors.textPrimary,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                KeyIcon(
                                    resId = R.drawable.ic_lucide_rotate_ccw,
                                    contentDescription = null,
                                    tint = colors.textPrimary,
                                    size = 16.dp,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.action_restore_original),
                                    style = type.cardTitle,
                                )
                            }
                        }
                    }
                }
            }

            // Conflict Interception Banner (strictly blocks Launch Game above)
            if (hasConflicts) {
                val primary = entry.conflicts.first()
                val conflictDetails = entry.conflicts.joinToString("\n") { c ->
                    c.overlappingFiles.joinToString("\n") { file ->
                        "${c.patchAName} ↔ ${c.patchBName}: $file"
                    }
                }
                KeyStatusBanner(
                    semanticColor = colors.statusError,
                    iconRes = R.drawable.ic_lucide_alert_triangle,
                    title = stringResource(R.string.conflict_banner_title),
                    subtitle = stringResource(R.string.conflict_banner_body, primary.patchAName, primary.patchBName),
                    detailText = conflictDetails,
                    detailExpanded = conflictDetailExpanded,
                    onToggleDetail = { conflictDetailExpanded = !conflictDetailExpanded },
                )
            }

            // Patch Workbench Section
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KeyIcon(
                    resId = R.drawable.ic_lucide_layers,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    size = 18.dp,
                )
                KeySectionHeader(title = stringResource(R.string.detail_patches_title))
            }

            if (entry.patches.isEmpty()) {
                KeySurfaceCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.detail_patches_empty),
                            style = type.body,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = stringResource(R.string.detail_patches_benefit),
                            style = type.body,
                            color = colors.textSecondary,
                        )
                    }
                }
            } else {
                entry.patches.forEach { patch ->
                    PatchItemCard(
                        patch = patch,
                        onToggle = { enabled -> onTogglePatch(patch, enabled) },
                    )
                }
            }

            // Runtime Configuration Card
            KeySectionHeader(title = stringResource(R.string.detail_runtime_title))
            KeySurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.detail_font_label),
                            style = type.body,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = stringResource(
                                R.string.detail_font_follow_global,
                                globalFontName ?: stringResource(R.string.settings_font_default),
                            ),
                            style = type.metaMono,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (entry.probe.engine.equals("reallive", ignoreCase = true) || entry.probe.nlsOptions.isNotEmpty()) {
                        KeyHorizontalHairline()
                        Text(
                            text = stringResource(R.string.detail_encoding_label),
                            style = type.body,
                            color = colors.textPrimary,
                        )
                        val encodingItems = listOf(
                            null to stringResource(R.string.encoding_auto),
                            "sjis" to stringResource(R.string.encoding_sjis),
                            "gbk" to stringResource(R.string.encoding_gbk),
                            "big5" to stringResource(R.string.encoding_big5),
                            "utf8" to stringResource(R.string.encoding_utf8),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            encodingItems.forEach { (id, label) ->
                                val active = selectedNls == id
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable { onSelectNls(id) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (active) colors.accentPrimary.copy(alpha = 0.14f) else colors.bgElevated,
                                        border = BorderStroke(
                                            1.dp,
                                            if (active) colors.accentPrimary else colors.borderSubtle,
                                        ),
                                        shadowElevation = 0.dp,
                                        tonalElevation = 0.dp,
                                    ) {
                                        Text(
                                            text = label,
                                            style = type.badge,
                                            color = if (active) colors.accentPrimary else colors.textSecondary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PatchItemCard(
    patch: PatchEntry,
    onToggle: (Boolean) -> Unit,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    var reasonExpanded by remember(patch.id) { mutableStateOf(false) }
    val kindLabel = when (patch.kind) {
        PatchKind.TRANSLATION -> stringResource(R.string.patch_kind_translation)
        PatchKind.UNCENSOR -> stringResource(R.string.patch_kind_uncensor)
        PatchKind.FIX -> stringResource(R.string.patch_kind_fix)
    }

    KeySurfaceCard(
        onClick = if (!patch.supported) {
            { reasonExpanded = !reasonExpanded }
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth(),
        containerColor = if (patch.supported) colors.bgSurface else colors.bgElevated,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = patch.name,
                            style = type.cardTitle,
                            color = if (patch.supported) colors.textPrimary else colors.textMuted,
                        )
                        KeyBadge(
                            text = kindLabel,
                            containerColor = colors.bgElevated,
                            contentColor = if (patch.supported) colors.textSecondary else colors.textMuted,
                            borderColor = colors.borderSubtle,
                        )
                        when {
                            !patch.supported -> KeyBadge(
                                text = stringResource(R.string.patch_state_unsupported),
                                containerColor = colors.bgElevated,
                                contentColor = colors.textMuted,
                            )
                            patch.enabled -> KeyBadge(
                                text = stringResource(R.string.patch_state_active),
                                containerColor = colors.statusSuccess.copy(alpha = 0.12f),
                                contentColor = colors.statusSuccess,
                                borderColor = colors.statusSuccess.copy(alpha = 0.35f),
                            )
                        }
                    }
                    if (patch.summary.isNotBlank()) {
                        Text(
                            text = patch.summary,
                            style = type.body,
                            color = if (patch.supported) colors.textSecondary else colors.textMuted,
                        )
                    }
                }
                Box(
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Switch(
                        checked = patch.enabled && patch.supported,
                        onCheckedChange = onToggle,
                        enabled = patch.supported,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.accentPrimary,
                            uncheckedThumbColor = colors.textSecondary,
                            uncheckedTrackColor = colors.bgElevated,
                            uncheckedBorderColor = colors.borderSubtle,
                            disabledCheckedThumbColor = colors.textMuted,
                            disabledCheckedTrackColor = colors.borderSubtle,
                            disabledUncheckedThumbColor = colors.textMuted,
                            disabledUncheckedTrackColor = colors.bgElevated,
                        ),
                    )
                }
            }

            if (patch.supported && patch.enabled && !patch.warningDetail.isNullOrBlank()) {
                KeyStatusBanner(
                    semanticColor = colors.statusWarning,
                    iconRes = R.drawable.ic_lucide_alert_triangle,
                    title = patch.warningDetail,
                )
            }

            if (!patch.supported && reasonExpanded) {
                val reason = patch.unsupportedReason?.takeIf(String::isNotBlank)
                    ?: stringResource(R.string.patch_unsupported_pc_only)
                KeyStatusBanner(
                    semanticColor = colors.statusWarning,
                    iconRes = R.drawable.ic_lucide_ban,
                    title = reason,
                )
            }
        }
    }
}
