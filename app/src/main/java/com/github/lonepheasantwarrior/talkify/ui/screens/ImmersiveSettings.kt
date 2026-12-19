@file:Suppress("LocalContextGetResourceValueCall", "LocalContextResourcesRead")

package com.github.lonepheasantwarrior.talkify.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingIssue
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingLimits
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingMode
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.Role
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.immersive.ImmersiveReadingState

/**
 * 沉浸式朗读「进阶设置」页签的卡片与列表区块。
 *
 * 与 [ReadingStudio] 一并承载页面视觉区块，主屏只负责状态编排与弹窗调度。
 * 所有卡片沿用 M3 大圆角色调容器（surfaceContainer）承载，内部可点按项使用
 * surfaceContainerLowest 形成层级；图标统一放在 40dp 色调方块内，保持与选声列表一致。
 */

@Composable
private fun TonalTile(
    icon: ImageVector,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    shape: Shape = MaterialTheme.shapes.medium,
    iconSize: Dp = 20.dp,
) {
    Box(
        modifier = modifier.size(size).background(container, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun SectionHeader(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
        )
        trailing?.invoke()
    }
}

@Composable
private fun InfoNote(text: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            Icons.Rounded.Info,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(16.dp).padding(top = 1.dp),
        )
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
internal fun SystemReadingSwitch(
    state: ImmersiveReadingState,
    onEnabledChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val enabled = !state.busy && (state.settings.enabled ||
        (state.editingProfile?.narratorVoice != null && state.editingProfile?.defaultRoleVoice != null))
    val on = state.settings.enabled
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (on) colors.primaryContainer else colors.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = on,
                    enabled = enabled,
                    role = SemanticsRole.Switch,
                    onValueChange = onEnabledChange,
                )
                .heightIn(min = 76.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TonalTile(
                icon = Icons.Rounded.RecordVoiceOver,
                container = if (on) colors.primary else colors.secondaryContainer,
                content = if (on) colors.onPrimary else colors.onSecondaryContainer,
                size = 44.dp,
                iconSize = 22.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.immersive_switch_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (on) colors.onPrimaryContainer else colors.onSurface,
                    )
                    if (on && state.dirty) {
                        Surface(shape = CircleShape, color = colors.tertiaryContainer) {
                            Text(
                                text = stringResource(R.string.studio_unsaved),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onTertiaryContainer,
                            )
                        }
                    }
                }
                Text(
                    text = stringResource(
                        if (on) R.string.immersive_enabled_message else R.string.immersive_switch_off_hint
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (on) colors.onPrimaryContainer else colors.onSurfaceVariant,
                )
            }
            Switch(checked = on, onCheckedChange = null, enabled = enabled)
        }
    }
}

@Composable
internal fun CurrentProfileCard(
    state: ImmersiveReadingState,
    onSwitchProfile: () -> Unit,
    onName: (String) -> Unit,
    onProvider: (String) -> Unit,
    onCopy: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onOpenProviderSettings: () -> Unit,
) {
    val active = state.editingProfile
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    val isDraft = state.draft != null
    // 没有方案时切到“空列表”没有意义；有未保存修改时禁止切换/管理已保存方案，
    // 避免仓库写入导致草稿被状态流静默丢弃。
    val canSwitch = !state.dirty &&
        (state.settings.profiles.size > 1 || (active == null && state.settings.profiles.isNotEmpty()))

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TonalTile(
                    icon = Icons.Rounded.RecordVoiceOver,
                    container = if (isDraft) colors.tertiaryContainer else colors.primaryContainer,
                    content = if (isDraft) colors.onTertiaryContainer else colors.onPrimaryContainer,
                    size = 44.dp,
                    iconSize = 22.dp,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (isDraft) R.string.studio_draft else R.string.immersive_current_profile
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isDraft) colors.tertiary else colors.primary,
                    )
                    when {
                        active == null -> Text(
                            text = stringResource(
                                if (state.settings.profiles.isEmpty()) R.string.immersive_no_profile
                                else R.string.immersive_no_active_profile
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurface,
                        )
                        !state.creating -> {
                            Text(
                                text = active.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = profileSummary(active),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (active != null && state.draft == null && !state.dirty) {
                    Box {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.cd_immersive_more_actions),
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.immersive_copy_profile)) },
                                leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                                onClick = { menuOpen = false; onCopy() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.immersive_rename_profile)) },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = { menuOpen = false; onRename() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.immersive_delete_profile)) },
                                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                onClick = { menuOpen = false; onDelete() },
                            )
                        }
                    }
                }
            }

            if (active != null && state.creating) {
                OutlinedTextField(
                    value = active.name,
                    onValueChange = { onName(it.takeCodePoints(ImmersiveReadingLimits.MAX_NAME_CODE_POINTS)) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.immersive_profile_name_label)) },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
                ProviderSelectorField(active.providerId, onProvider)
                if (active.roles.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.studio_provider_change),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            } else if (active != null) {
                InfoNote(stringResource(R.string.immersive_provider_locked))
            }

            if (active != null) {
                HorizontalDivider(color = colors.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (canSwitch) {
                        FilledTonalButton(
                            onClick = onSwitchProfile,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.immersive_switch_profile), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    FilledTonalButton(
                        onClick = onOpenProviderSettings,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.immersive_open_provider_settings),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else if (canSwitch) {
                FilledTonalButton(onClick = onSwitchProfile, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.immersive_switch_profile))
                }
            }
        }
    }
}

@Composable
internal fun VoiceSettingsCard(
    state: ImmersiveReadingState,
    profile: ReadingProfile,
    onChangeNarrator: () -> Unit,
    onChangeDefaultRole: () -> Unit,
    onChangeResponse: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionHeader(
                icon = Icons.Rounded.GraphicEq,
                title = stringResource(R.string.immersive_voice_section_title),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VoiceSettingRow(
                    label = stringResource(R.string.immersive_narrator_voice),
                    voiceId = profile.narratorVoice?.voiceId,
                    providerId = profile.providerId,
                    state = state,
                    onClick = onChangeNarrator,
                )
                VoiceSettingRow(
                    label = stringResource(R.string.immersive_default_role_voice),
                    voiceId = profile.defaultRoleVoice?.voiceId,
                    providerId = profile.providerId,
                    state = state,
                    onClick = onChangeDefaultRole,
                )
                if (profile.mode == ReadingMode.NOVEL) {
                    VoiceSettingRow(
                        label = stringResource(R.string.studio_response_voice),
                        voiceId = profile.effectiveResponse?.voiceId,
                        providerId = profile.providerId,
                        state = state,
                        onClick = onChangeResponse,
                    )
                }
            }
            InfoNote(stringResource(R.string.immersive_default_role_hint))
        }
    }
}

@Composable
private fun VoiceSettingRow(
    label: String,
    voiceId: String?,
    providerId: String,
    state: ImmersiveReadingState,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val load = state.voices[providerId]
    val unset = voiceId == null
    val name = when {
        load?.loading == true -> stringResource(R.string.immersive_voice_loading)
        voiceId != null -> voiceDisplayName(load, voiceId)
        else -> stringResource(R.string.immersive_voice_unset)
    }
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLowest,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TonalTile(
                icon = Icons.Rounded.GraphicEq,
                container = colors.secondaryContainer,
                content = colors.onSecondaryContainer,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                )
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (unset) colors.tertiary else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun RepairCard(
    issues: List<ImmersiveReadingIssue>,
    onOpenProviderSettings: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.errorContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TonalTile(
                    icon = Icons.Rounded.WarningAmber,
                    container = colors.error,
                    content = colors.onError,
                    size = 44.dp,
                    iconSize = 22.dp,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.immersive_repair_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onErrorContainer,
                    )
                    Text(
                        text = stringResource(R.string.immersive_repair_message),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onErrorContainer,
                    )
                }
            }
            issues.take(6).forEach { issue ->
                Text(
                    text = "• " + issueText(context, issue),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onErrorContainer,
                )
            }
            Button(
                onClick = onOpenProviderSettings,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.error,
                    contentColor = colors.onError,
                ),
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.immersive_open_provider_settings))
            }
        }
    }
}

@Composable
internal fun RolesSection(
    profile: ReadingProfile,
    state: ImmersiveReadingState,
    onAddRole: () -> Unit,
    onEditRole: (Role) -> Unit,
    onDeleteRole: (Role) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val canAdd = profile.roles.size < ImmersiveReadingLimits.MAX_ROLES_PER_PROFILE
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionHeader(
                icon = Icons.Rounded.Person,
                title = stringResource(R.string.immersive_roles),
                trailing = if (profile.roles.isNotEmpty()) ({
                    FilledTonalButton(
                        onClick = onAddRole,
                        enabled = canAdd,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.immersive_add_role))
                    }
                }) else null,
            )
            if (profile.roles.isEmpty()) {
                Surface(
                    onClick = onAddRole,
                    enabled = canAdd,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = colors.surfaceContainerLowest,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(colors.tertiaryContainer, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.PersonAdd,
                                contentDescription = null,
                                tint = colors.onTertiaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Text(
                            text = stringResource(R.string.immersive_roles_empty),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.immersive_add_role),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.primary,
                        )
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    profile.roles.forEach { role ->
                        RoleRow(
                            role = role,
                            state = state,
                            providerId = profile.providerId,
                            onClick = { onEditRole(role) },
                            onDelete = { onDeleteRole(role) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoleRow(
    role: Role,
    state: ImmersiveReadingState,
    providerId: String,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    val load = state.voices[providerId]
    val loading = load?.loading == true
    val hasVoice = role.voice?.voiceId != null && !loading
    val voiceLabel = when {
        loading -> stringResource(R.string.immersive_voice_loading)
        role.voice?.voiceId != null -> voiceDisplayName(load, role.voice.voiceId)
        else -> stringResource(R.string.immersive_voice_unset)
    }

    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLowest,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(40.dp).background(colors.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (role.name.isEmpty()) {
                        "?"
                    } else {
                        String(Character.toChars(role.name.codePointAt(0)))
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSecondaryContainer,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = role.name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (role.aliases.isEmpty()) {
                        stringResource(R.string.immersive_role_no_alias)
                    } else {
                        stringResource(R.string.immersive_role_aliases, role.aliases.joinToString("、"))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (hasVoice) colors.tertiaryContainer else colors.surfaceContainerHigh,
            ) {
                Text(
                    text = voiceLabel,
                    modifier = Modifier
                        .widthIn(max = 104.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasVoice) colors.onTertiaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.cd_immersive_role_more),
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.immersive_edit_role_title)) },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = { menuOpen = false; onClick() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.immersive_delete)) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                        onClick = { menuOpen = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsRow(
    icon: ImageVector,
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TonalTile(
                icon = icon,
                container = colors.primaryContainer,
                content = colors.onPrimaryContainer,
                size = 40.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                )
                if (summary.isNotBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun StorageFailureCard(
    onReset: () -> Unit,
    onOpenProviderSettings: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.errorContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TonalTile(
                    icon = Icons.Rounded.WarningAmber,
                    container = colors.error,
                    content = colors.onError,
                    size = 44.dp,
                    iconSize = 22.dp,
                )
                Text(
                    text = stringResource(R.string.immersive_storage_corrupt_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onErrorContainer,
                )
            }
            Text(
                text = stringResource(R.string.immersive_storage_corrupt_message),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onErrorContainer,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onReset,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.error,
                        contentColor = colors.onError,
                    ),
                ) {
                    Text(stringResource(R.string.immersive_reset))
                }
                TextButton(onClick = onOpenProviderSettings) {
                    Text(stringResource(R.string.immersive_open_provider_settings))
                }
            }
        }
    }
}
