package io.github.kryxion.accdeck.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.kryxion.accdeck.BuildConfig
import io.github.kryxion.accdeck.R
import io.github.kryxion.accdeck.data.acc.ConfigBackupEntry
import io.github.kryxion.accdeck.data.local.CustomPaletteColors
import io.github.kryxion.accdeck.ui.AccDeckUiState
import io.github.kryxion.accdeck.ui.BackupTagKind
import io.github.kryxion.accdeck.ui.ConfigDraftMapper
import io.github.kryxion.accdeck.ui.RestoreDialogState
import io.github.kryxion.accdeck.ui.components.ChevronDownIcon
import io.github.kryxion.accdeck.ui.components.ExternalLinkArrowIcon
import io.github.kryxion.accdeck.ui.components.SoftHairline
import io.github.kryxion.accdeck.ui.components.SoftPillButton
import io.github.kryxion.accdeck.ui.components.SoftPillStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckMonoStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckRoundedStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckStatusColors
import io.github.kryxion.accdeck.ui.theme.AccDeckThemeRegistry
import io.github.kryxion.accdeck.ui.theme.LocalAccDeckColors
import io.github.kryxion.accdeck.ui.theme.rememberDynamicSeedColor
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class CustomColorRole { BG, SURFACE, ACCENT, TEXT }

/**
 * 设置页（严格对齐原型 Items 8, 9, 10 + 3B 优化项 #2 轻量备份还原列表）：
 * 主题配色（3 内置 + 动态取色 + 自定义色板）→ 分割线 → 「备份」「还原」两按钮（无标题）
 * → 分割线 → 「简体中文 / English」分段切换（无标题）→ 分割线 → 可折叠「关于 AccDeck + 版本号」
 */
@Composable
fun SettingsScreen(
    state: AccDeckUiState,
    currentLangTag: String,
    onSelectTheme: (String) -> Unit,
    onUpdateCustomPalette: (CustomPaletteColors) -> Unit,
    onManualBackup: () -> Unit,
    onOpenRestoreList: () -> Unit,
    onRestoreBackup: (ConfigBackupEntry) -> Unit,
    onDeleteBackup: (ConfigBackupEntry) -> Unit,
    onCloseRestoreList: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    scrollState: ScrollState? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    val dynamicSeed = rememberDynamicSeedColor()
    val selectedThemeId = state.preferences.selectedThemeId
    val customPalette = state.preferences.customPalette

    var aboutExpanded by remember { mutableStateOf(false) }
    var editingRole by remember { mutableStateOf<CustomColorRole?>(null) }

    LaunchedEffect(aboutExpanded) {
        if (aboutExpanded && scrollState != null) {
            delay(250L)
            scrollState.animateScrollTo(
                value = scrollState.maxValue,
                animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
            )
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // 1. 主题配色
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 15.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = stringResource(R.string.settings_theme_title),
                    style = AccDeckRoundedStyle.copy(fontSize = 15.5.sp),
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.settings_theme_sync_note),
                    fontSize = 11.5.sp,
                    color = colors.textMuted,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val themeItems = listOf(
                    Triple(
                        AccDeckThemeRegistry.THEME_PEACH,
                        stringResource(R.string.theme_peach_name),
                        stringResource(R.string.theme_peach_roles),
                    ),
                    Triple(
                        AccDeckThemeRegistry.THEME_SAKURA,
                        stringResource(R.string.theme_sakura_name),
                        stringResource(R.string.theme_sakura_roles),
                    ),
                    Triple(
                        AccDeckThemeRegistry.THEME_CARAMEL,
                        stringResource(R.string.theme_caramel_name),
                        stringResource(R.string.theme_caramel_roles),
                    ),
                    Triple(
                        AccDeckThemeRegistry.THEME_DYNAMIC,
                        stringResource(R.string.theme_dynamic_name),
                        stringResource(
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                R.string.theme_dynamic_roles
                            } else {
                                R.string.theme_dynamic_roles_fallback
                            },
                        ),
                    ),
                    Triple(
                        AccDeckThemeRegistry.THEME_CUSTOM,
                        stringResource(R.string.theme_custom_name),
                        stringResource(R.string.theme_custom_roles),
                    ),
                )

                themeItems.forEach { (id, name, roles) ->
                    val spec = AccDeckThemeRegistry.resolve(id, dynamicSeed, customPalette)
                    val active = selectedThemeId == id
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(
                                elevation = 3.dp,
                                shape = RoundedCornerShape(18.dp),
                                ambientColor = colors.shadowSoft,
                                spotColor = colors.shadowSoft,
                            )
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.bgSurfaceSoft)
                            .border(
                                width = 1.5.dp,
                                color = if (active) colors.accentPrimary else Color.Transparent,
                                shape = RoundedCornerShape(18.dp),
                            )
                            .clickable { onSelectTheme(id) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = name,
                                style = AccDeckRoundedStyle.copy(fontSize = 13.5.sp),
                                color = colors.textPrimary,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                spec.swatches.forEach { swatch ->
                                    Box(
                                        modifier = Modifier
                                            .size(15.dp)
                                            .clip(CircleShape)
                                            .background(swatch)
                                            .border(1.dp, Color(0x14000000), CircleShape),
                                    )
                                }
                            }
                        }
                        Text(
                            text = roles,
                            fontSize = 10.6.sp,
                            lineHeight = 15.sp,
                            color = colors.textSecondary,
                        )
                    }
                }
            }

            // 选中自定义色板时展开 4 色编辑框
            AnimatedVisibility(visible = selectedThemeId == AccDeckThemeRegistry.THEME_CUSTOM) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.bgSurface)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    CustomSwatchPickerItem(
                        label = stringResource(R.string.theme_custom_bg),
                        hex = customPalette.bgHex,
                        onClick = { editingRole = CustomColorRole.BG },
                    )
                    CustomSwatchPickerItem(
                        label = stringResource(R.string.theme_custom_surface),
                        hex = customPalette.surfaceHex,
                        onClick = { editingRole = CustomColorRole.SURFACE },
                    )
                    CustomSwatchPickerItem(
                        label = stringResource(R.string.theme_custom_accent),
                        hex = customPalette.accentHex,
                        onClick = { editingRole = CustomColorRole.ACCENT },
                    )
                    CustomSwatchPickerItem(
                        label = stringResource(R.string.theme_custom_text),
                        hex = customPalette.textHex,
                        onClick = { editingRole = CustomColorRole.TEXT },
                    )
                }
            }
        }

        SoftHairline()

        // 2. 备份 / 还原（严格仅两按钮，无标题文字）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 15.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SoftPillButton(
                onClick = onManualBackup,
                style = SoftPillStyle.TONAL,
                small = true,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 10.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_backup),
                    style = AccDeckRoundedStyle.copy(fontSize = 13.sp),
                    color = colors.textPrimary,
                )
            }
            SoftPillButton(
                onClick = onOpenRestoreList,
                style = SoftPillStyle.SURFACE,
                small = true,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 10.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_restore),
                    style = AccDeckRoundedStyle.copy(fontSize = 13.sp),
                    color = colors.textPrimary,
                )
            }
        }

        SoftHairline()

        // 3. 语言切换（严格仅分段按钮，无标题与副标题）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 15.dp),
        ) {
            val isZh = currentLangTag.startsWith("zh", ignoreCase = true)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.bgSurface)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LangSegItem(
                    label = "简体中文",
                    active = isZh,
                    onClick = { onSelectLanguage("zh-CN") },
                    modifier = Modifier.weight(1f),
                )
                LangSegItem(
                    label = "English",
                    active = !isZh,
                    onClick = { onSelectLanguage("en") },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        SoftHairline()

        // 4. 可折叠关于 AccDeck（点击展开/收起，间距内聚进 AnimatedVisibility 杜绝收起二段跳动）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 15.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            val chevRot by animateFloatAsState(
                targetValue = if (aboutExpanded) 180f else 0f,
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                label = "aboutChev",
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { aboutExpanded = !aboutExpanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_about_title),
                    style = AccDeckRoundedStyle.copy(fontSize = 15.5.sp),
                    color = colors.textPrimary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.bgSurface)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = AccDeckMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary,
                        )
                    }
                    ChevronDownIcon(
                        tint = colors.textSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .rotate(chevRot),
                    )
                }
            }

            AnimatedVisibility(
                visible = aboutExpanded,
                enter = expandVertically(tween(240, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(150)),
            ) {
                Column(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val line1 = buildAnnotatedString {
                        append(stringResource(R.string.about_line1_part1))
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.textPrimary)) {
                            append("MatteCarra/AccA")
                        }
                        append(stringResource(R.string.about_line1_part2))
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.textPrimary)) {
                            append("VR-25/acc")
                        }
                        append(stringResource(R.string.about_line1_part3))
                    }
                    Text(
                        text = line1,
                        fontSize = 12.5.sp,
                        lineHeight = 20.sp,
                        color = colors.textSecondary,
                    )
                    Text(
                        text = stringResource(R.string.about_line2),
                        fontSize = 11.5.sp,
                        lineHeight = 18.sp,
                        color = colors.textSecondary,
                    )

                    Column {
                        AboutLinkRow(
                            title = stringResource(R.string.about_link_accdeck),
                            sub = "GitHub",
                            onClick = { onOpenExternalUrl("https://github.com/Kryxion/AccDeck") },
                        )
                        AboutLinkRow(
                            title = stringResource(R.string.about_link_acca),
                            sub = "GitHub",
                            onClick = { onOpenExternalUrl("https://github.com/MatteCarra/AccA") },
                        )
                        AboutLinkRow(
                            title = stringResource(R.string.about_link_acc),
                            sub = "GitHub",
                            onClick = { onOpenExternalUrl("https://github.com/VR-25/acc") },
                        )
                        AboutLinkRow(
                            title = stringResource(R.string.about_link_license),
                            sub = "GPL-3.0",
                            onClick = { onOpenExternalUrl("https://www.gnu.org/licenses/gpl-3.0.html") },
                        )
                    }
                }
            }
        }
    }

    // 轻量还原备份列表底部弹窗（3B 落地优化建议 #2）
    if (state.restoreDialog.visible) {
        RestoreBackupSheet(
            dialogState = state.restoreDialog,
            onRestore = onRestoreBackup,
            onDelete = onDeleteBackup,
            onDismiss = onCloseRestoreList,
        )
    }

    // 自定义四色编辑弹窗
    val activeRole = editingRole
    if (activeRole != null) {
        CustomColorEditDialog(
            role = activeRole,
            currentHex = when (activeRole) {
                CustomColorRole.BG -> customPalette.bgHex
                CustomColorRole.SURFACE -> customPalette.surfaceHex
                CustomColorRole.ACCENT -> customPalette.accentHex
                CustomColorRole.TEXT -> customPalette.textHex
            },
            onApply = { newHex ->
                val updated = when (activeRole) {
                    CustomColorRole.BG -> customPalette.copy(bgHex = newHex)
                    CustomColorRole.SURFACE -> customPalette.copy(surfaceHex = newHex)
                    CustomColorRole.ACCENT -> customPalette.copy(accentHex = newHex)
                    CustomColorRole.TEXT -> customPalette.copy(textHex = newHex)
                }
                onUpdateCustomPalette(updated)
                editingRole = null
            },
            onDismiss = { editingRole = null },
        )
    }
}

@Composable
private fun CustomSwatchPickerItem(
    label: String,
    hex: String,
    onClick: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    val parsed = AccDeckThemeRegistry.parseHexColor(hex, colors.accentPrimary)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .shadow(3.dp, RoundedCornerShape(14.dp), ambientColor = colors.shadowSoft)
                .clip(RoundedCornerShape(14.dp))
                .background(parsed)
                .border(2.dp, Color.White, RoundedCornerShape(14.dp)),
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textSecondary,
        )
    }
}

@Composable
private fun LangSegItem(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    Box(
        modifier = modifier
            .then(
                if (active) {
                    Modifier.shadow(2.dp, RoundedCornerShape(12.dp), ambientColor = colors.shadowSoft)
                } else {
                    Modifier
                },
            )
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) colors.bgSurfaceSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = AccDeckRoundedStyle.copy(fontSize = 13.sp),
            color = if (active) colors.textPrimary else colors.textSecondary,
        )
    }
}

@Composable
private fun AboutLinkRow(
    title: String,
    sub: String,
    onClick: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    SoftHairline()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = sub,
                style = AccDeckMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = colors.textMuted,
            )
            ExternalLinkArrowIcon(tint = colors.textMuted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RestoreBackupSheet(
    dialogState: RestoreDialogState,
    onRestore: (ConfigBackupEntry) -> Unit,
    onDelete: (ConfigBackupEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedForConfirm by remember { mutableStateOf<ConfigBackupEntry?>(null) }

    // 若当前选中项已被删除，自动重置选中态
    if (selectedForConfirm != null && dialogState.entries.none { it.fileName == selectedForConfirm?.fileName }) {
        selectedForConfirm = null
    }

    val timeFmt = remember {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
            .withZone(ZoneId.systemDefault())
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.bgCanvas,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_restore_sheet_desc),
                fontSize = 12.sp,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )

            when {
                dialogState.loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = colors.accentStroke,
                        )
                    }
                }

                dialogState.entries.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.settings_restore_empty),
                        fontSize = 12.5.sp,
                        color = colors.textMuted,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(dialogState.entries, key = { it.fileName }) { entry ->
                            val isSelected = selectedForConfirm?.fileName == entry.fileName
                            val isBusyRow = dialogState.restoringFileName != null ||
                                dialogState.deletingFileName == entry.fileName
                            val tsText = if (entry.createdAtEpochMs > 0L) {
                                timeFmt.format(Instant.ofEpochMilli(entry.createdAtEpochMs))
                            } else {
                                entry.fileName
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (isSelected) colors.bgSurface else colors.bgSurfaceSoft)
                                    .border(
                                        1.5.dp,
                                        if (isSelected) colors.accentPrimary else Color.Transparent,
                                        RoundedCornerShape(16.dp),
                                    )
                                    .clickable(enabled = !isBusyRow) {
                                        selectedForConfirm = entry
                                    }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = tsText,
                                            style = AccDeckMonoStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                        )
                                        val tagLabel = when (ConfigDraftMapper.parseBackupTagKind(entry.fileName)) {
                                            BackupTagKind.MANUAL -> stringResource(R.string.backup_tag_manual)
                                            BackupTagKind.APPLY -> stringResource(R.string.backup_tag_apply)
                                            BackupTagKind.PRE_SWITCH_TEST -> stringResource(R.string.backup_tag_pre_switch_test)
                                            BackupTagKind.PRE_RESTORE -> stringResource(R.string.backup_tag_pre_restore)
                                            BackupTagKind.AUTO -> stringResource(R.string.backup_tag_auto)
                                            BackupTagKind.OTHER -> stringResource(R.string.backup_tag_other)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(colors.bgSurface)
                                                .padding(horizontal = 7.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = tagLabel,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.textSecondary,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    Text(
                                        text = entry.fileName,
                                        style = AccDeckMonoStyle.copy(fontSize = 10.5.sp),
                                        color = colors.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(AccDeckStatusColors.Anomaly.bg)
                                        .clickable(enabled = !isBusyRow) { onDelete(entry) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.action_delete),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AccDeckStatusColors.Anomaly.fg,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SoftPillButton(
                    onClick = onDismiss,
                    style = SoftPillStyle.SURFACE,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                }
                SoftPillButton(
                    onClick = {
                        val target = selectedForConfirm ?: dialogState.entries.firstOrNull()
                        if (target != null) onRestore(target)
                    },
                    style = SoftPillStyle.PRIMARY,
                    enabled = dialogState.entries.isNotEmpty() && dialogState.restoringFileName == null,
                    modifier = Modifier.weight(1.4f),
                ) {
                    Text(
                        text = stringResource(
                            if (dialogState.restoringFileName != null) {
                                R.string.settings_restoring
                            } else {
                                R.string.settings_restore_confirm
                            },
                        ),
                        style = AccDeckRoundedStyle.copy(fontSize = 13.sp),
                        color = colors.onAccent,
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomColorEditDialog(
    role: CustomColorRole,
    currentHex: String,
    onApply: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    var hexInput by remember(currentHex) { mutableStateOf(currentHex.uppercase()) }
    val validHex = Regex("""^#[0-9A-F]{6}$""").matches(hexInput.trim())

    val presets = when (role) {
        CustomColorRole.BG -> listOf("#F7F4FA", "#FFF5E4", "#F4FAF7", "#F2F7FB", "#FDF6F0", "#FAF7F2")
        CustomColorRole.SURFACE -> listOf("#ECE4F5", "#FFE3E1", "#E3F2EA", "#E1EEF7", "#F6E6D8", "#EFE0C4")
        CustomColorRole.ACCENT -> listOf("#BFA5DC", "#FF9494", "#8EC9A8", "#84B8D6", "#E5B48A", "#CEAB93")
        CustomColorRole.TEXT -> listOf("#4C3E5C", "#5C3D3E", "#355444", "#365063", "#5D4332", "#47434B")
    }

    val titleRes = when (role) {
        CustomColorRole.BG -> R.string.theme_custom_bg
        CustomColorRole.SURFACE -> R.string.theme_custom_surface
        CustomColorRole.ACCENT -> R.string.theme_custom_accent
        CustomColorRole.TEXT -> R.string.theme_custom_text
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(colors.bgCanvas)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.theme_custom_pick_title_fmt, stringResource(titleRes)),
                style = AccDeckRoundedStyle.copy(fontSize = 16.sp),
                color = colors.textPrimary,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                presets.forEach { preset ->
                    val swatch = AccDeckThemeRegistry.parseHexColor(preset, colors.accentPrimary)
                    val selected = hexInput.equals(preset, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(
                                width = if (selected) 2.5.dp else 1.5.dp,
                                color = if (selected) colors.textPrimary else Color.White,
                                shape = CircleShape,
                            )
                            .clickable { hexInput = preset },
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.bgSurfaceSoft)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val previewColor = AccDeckThemeRegistry.parseHexColor(hexInput, colors.accentPrimary)
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(previewColor)
                        .border(1.dp, colors.divider, CircleShape),
                )
                BasicTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        val cleaned = raw.uppercase().filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }
                        hexInput = if (cleaned.startsWith("#")) cleaned.take(7) else "#${cleaned.take(6)}"
                    },
                    singleLine = true,
                    textStyle = AccDeckMonoStyle.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    ),
                    cursorBrush = SolidColor(colors.accentStroke),
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SoftPillButton(
                    onClick = onDismiss,
                    style = SoftPillStyle.SURFACE,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.action_cancel), fontSize = 13.sp, color = colors.textPrimary)
                }
                SoftPillButton(
                    onClick = { onApply(hexInput) },
                    style = SoftPillStyle.PRIMARY,
                    enabled = validHex,
                    modifier = Modifier.weight(1.2f),
                ) {
                    Text(
                        stringResource(R.string.action_confirm),
                        style = AccDeckRoundedStyle.copy(fontSize = 13.sp),
                        color = colors.onAccent,
                    )
                }
            }
        }
    }
}
