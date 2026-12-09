// SPDX-License-Identifier: MIT
package moe.keydroid.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File

@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    fonts: List<File>,
    selectedFontPath: String?,
    diagnostics: DiagnosticsReport,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectFont: (String?) -> Unit,
    onImportFont: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyDiagnostics: (String) -> Unit,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    var diagnosticsExpanded by remember { mutableStateOf(false) }

    val formattedDiagnostics = remember(diagnostics) {
        buildString {
            appendLine("KeyDroid ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("ABI: ${diagnostics.abi}")
            appendLine("Android: ${diagnostics.androidVersion} (API ${diagnostics.sdkInt})")
            appendLine("PageSize: ${diagnostics.pageSizeBytes} B")
            appendLine("Commit: keydroid=${diagnostics.keydroidCommit}, siglus_rs=${diagnostics.siglusCommit}")
            appendLine("Storage: ${diagnostics.storagePath} (${formatByteSize(diagnostics.storageBytes)})")
            if (diagnostics.logs.isNotBlank()) {
                appendLine("--- Logs ---")
                appendLine(diagnostics.logs)
            }
        }.trimEnd()
    }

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
                            text = stringResource(R.string.settings_title),
                            style = type.pageTitle,
                            color = colors.textPrimary,
                        )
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
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Section 1: Appearance & Runtime
            KeySectionHeader(title = stringResource(R.string.settings_appearance_section))
            KeySurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_theme_label),
                        style = type.body,
                        color = colors.textPrimary,
                    )
                    val themes = listOf(
                        ThemeMode.FOLLOW_SYSTEM to stringResource(R.string.settings_theme_system),
                        ThemeMode.DARK to stringResource(R.string.settings_theme_dark),
                        ThemeMode.LIGHT to stringResource(R.string.settings_theme_light),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        themes.forEach { (mode, label) ->
                            val selected = themeMode == mode
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable { onSelectTheme(mode) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (selected) colors.accentPrimary.copy(alpha = 0.14f) else colors.bgElevated,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) colors.accentPrimary else colors.borderSubtle,
                                    ),
                                    shadowElevation = 0.dp,
                                    tonalElevation = 0.dp,
                                ) {
                                    Text(
                                        text = label,
                                        style = type.badge,
                                        color = if (selected) colors.accentPrimary else colors.textSecondary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }

                    KeyHorizontalHairline()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_font_label),
                            style = type.body,
                            color = colors.textPrimary,
                        )
                        OutlinedButton(
                            onClick = onImportFont,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, colors.borderSubtle),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.bgElevated,
                                contentColor = colors.textPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            KeyIcon(
                                resId = R.drawable.ic_lucide_plus,
                                contentDescription = null,
                                tint = colors.accentPrimary,
                                size = 16.dp,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.settings_font_import),
                                style = type.badge,
                                color = colors.textPrimary,
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FontOptionRow(
                            label = stringResource(R.string.settings_font_default),
                            selected = selectedFontPath.isNullOrBlank(),
                            onClick = { onSelectFont(null) },
                        )
                        fonts.forEach { fontFile ->
                            val isSelected = selectedFontPath == fontFile.absolutePath
                            FontOptionRow(
                                label = fontFile.name,
                                selected = isSelected,
                                mono = true,
                                onClick = { onSelectFont(fontFile.absolutePath) },
                            )
                        }
                    }
                }
            }

            // Section 2: Storage Note (NO raw POSIX paths in primary UI!)
            KeySectionHeader(title = stringResource(R.string.settings_storage_section))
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
                            text = stringResource(R.string.settings_storage_title),
                            style = type.cardTitle,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = stringResource(
                                R.string.settings_storage_usage,
                                formatByteSize(diagnostics.storageBytes),
                            ),
                            style = type.metaMono,
                            color = colors.textSecondary,
                        )
                    }
                    KeyStatusBanner(
                        semanticColor = colors.statusWarning,
                        iconRes = R.drawable.ic_lucide_alert_triangle,
                        title = stringResource(R.string.settings_storage_warning),
                    )
                }
            }

            // Section 3: About, Open Source Licenses & Collapsed Diagnostics
            KeySectionHeader(title = stringResource(R.string.settings_about_section))
            KeySurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Column {
                    LicenseLinkRow(
                        name = stringResource(R.string.license_keydroid_name),
                        meta = stringResource(R.string.license_keydroid_meta),
                        onClick = { onOpenUrl("https://github.com/KaffuAlcaid/Keydroid") },
                    )
                    KeyHorizontalHairline()
                    LicenseLinkRow(
                        name = stringResource(R.string.license_siglus_name),
                        meta = stringResource(R.string.license_siglus_meta),
                        onClick = { onOpenUrl("https://github.com/xmoezzz/siglus_rs") },
                    )
                }
            }

            KeySurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clickable { diagnosticsExpanded = !diagnosticsExpanded }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        KeyIcon(
                            resId = R.drawable.ic_lucide_info,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            size = 18.dp,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_diagnostics_title),
                                style = type.cardTitle,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = stringResource(R.string.settings_diagnostics_subtitle),
                                style = type.body,
                                color = colors.textSecondary,
                            )
                        }
                        KeyIcon(
                            resId = if (diagnosticsExpanded) R.drawable.ic_lucide_chevron_up else R.drawable.ic_lucide_chevron_down,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            size = 18.dp,
                        )
                    }

                    if (diagnosticsExpanded) {
                        KeyHorizontalHairline()
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            DiagnosticRow(stringResource(R.string.diagnostics_abi), diagnostics.abi)
                            DiagnosticRow(
                                stringResource(R.string.diagnostics_android),
                                "Android ${diagnostics.androidVersion} (API ${diagnostics.sdkInt})",
                            )
                            DiagnosticRow(
                                stringResource(R.string.diagnostics_pagesize),
                                "${diagnostics.pageSizeBytes} B",
                            )
                            DiagnosticRow(
                                stringResource(R.string.diagnostics_commit),
                                "${diagnostics.keydroidCommit} / siglus_rs:${diagnostics.siglusCommit}",
                            )
                            DiagnosticRow(
                                stringResource(R.string.diagnostics_storage_path),
                                diagnostics.storagePath,
                            )
                            if (diagnostics.logs.isNotBlank()) {
                                DiagnosticRow(
                                    stringResource(R.string.diagnostics_logs),
                                    diagnostics.logs,
                                )
                            }
                            OutlinedButton(
                                onClick = { onCopyDiagnostics(formattedDiagnostics) },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, colors.borderSubtle),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = colors.bgElevated,
                                    contentColor = colors.textPrimary,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                KeyIcon(
                                    resId = R.drawable.ic_lucide_copy,
                                    contentDescription = null,
                                    tint = colors.textPrimary,
                                    size = 16.dp,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.action_copy_diagnostics),
                                    style = type.cardTitle,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(
                modifier = Modifier.windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom),
                ),
            )
        }
    }
}

@Composable
private fun FontOptionRow(
    label: String,
    selected: Boolean,
    mono: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (selected) colors.accentPrimary.copy(alpha = 0.12f) else colors.bgElevated,
        border = BorderStroke(1.dp, if (selected) colors.accentPrimary.copy(alpha = 0.35f) else colors.borderSubtle),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = label,
                style = if (mono) type.metaMono else type.body,
                color = if (selected) colors.accentPrimary else colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                KeyIcon(
                    resId = R.drawable.ic_lucide_check_circle_2,
                    contentDescription = null,
                    tint = colors.accentPrimary,
                    size = 18.dp,
                )
            }
        }
    }
}

@Composable
private fun LicenseLinkRow(
    name: String,
    meta: String,
    onClick: () -> Unit,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = name,
                style = type.cardTitle,
                color = colors.textPrimary,
            )
            Text(
                text = meta,
                style = type.body,
                color = colors.textSecondary,
            )
        }
        KeyIcon(
            resId = R.drawable.ic_lucide_external_link,
            contentDescription = null,
            tint = colors.textSecondary,
            size = 18.dp,
        )
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
) {
    val colors = KeyTheme.colors
    val type = KeyTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = type.badge,
            color = colors.textSecondary,
        )
        Text(
            text = value,
            style = type.metaMono,
            color = colors.textPrimary,
        )
    }
}
