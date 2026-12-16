@file:Suppress("LocalContextGetResourceValueCall", "LocalContextResourcesRead")

package com.github.lonepheasantwarrior.talkify.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingMode
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProviderRegistry
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.DelimiterPair
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingDelimiterPresets
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingIssue
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingIssueCode
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingLimits
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingValidator
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.Role
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.RoleId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.VoiceRef
import com.github.lonepheasantwarrior.talkify.domain.immersive.ReadingLayer
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.AppActionTracker
import com.github.lonepheasantwarrior.talkify.ui.components.MarkdownText
import com.github.lonepheasantwarrior.talkify.ui.feedback.AppSnackbarHost
import com.github.lonepheasantwarrior.talkify.ui.feedback.LocalAppMessenger
import com.github.lonepheasantwarrior.talkify.ui.theme.LocalWindowLayout
import com.github.lonepheasantwarrior.talkify.ui.theme.horizontalSafeArea
import com.github.lonepheasantwarrior.talkify.ui.theme.fillContentWidth
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.immersive.ImmersiveReadingState
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.immersive.ImmersiveReadingViewModel
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.immersive.VoiceLoadState

/**
 * 沉浸式朗读工作台。试读和配音共享一份编辑草稿，系统朗读仅读取已保存方案。
 *
 * 页面只负责编辑与展示：解析/试听/持久化全部经 ViewModel 与领域层完成。
 * 保存失败或目标方案未通过校验时保留已生效配置，并就地列出可修复项。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImmersiveReadingScreen(
    onBack: () -> Unit,
    onOpenProviderSettings: () -> Unit,
    viewModel: ImmersiveReadingViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val windowLayout = LocalWindowLayout.current
    var managing by rememberSaveable { mutableStateOf(false) }
    // 听感 / 进阶设置标签切换：仅记录真实发生的切换，缺音色提示跳转也复用
    val selectTab: (Boolean) -> Unit = { cast ->
        if (managing != cast) {
            managing = cast
            AppActionTracker.immersiveReadingAction(
                AppActionTracker.IMMERSIVE_ACTION_TAB_CHANGED,
                tab = if (cast) AppActionTracker.IMMERSIVE_TAB_CAST else AppActionTracker.IMMERSIVE_TAB_READ,
            )
        }
    }
    var confirmLeave by remember { mutableStateOf(false) }
    var leaveForSettings by remember { mutableStateOf(false) }
    val openSettings: () -> Unit = {
        if (state.dirty) {
            leaveForSettings = true
            confirmLeave = true
        } else onOpenProviderSettings()
    }
    val leave: () -> Unit = {
        leaveForSettings = false
        if (state.dirty) confirmLeave = true else onBack()
    }
    BackHandler(enabled = state.dirty, onBack = leave)
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.studio_discard)) },
            confirmButton = {
                TextButton(onClick = { confirmLeave = false; if (leaveForSettings) onOpenProviderSettings() else onBack() }) {
                    Text(stringResource(R.string.studio_leave))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.immersive_dialog_cancel)) }
            },
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshRuntimeCheck()
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) viewModel.refreshRuntimeCheck()
        onDispose {
            lifecycle.removeObserver(observer)
            viewModel.stopPreview()
            viewModel.stopVoicePreview()
        }
    }
    val messenger = LocalAppMessenger.current

    var showSwitch by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ReadingProfile?>(null) }
    var copyTarget by remember { mutableStateOf<ReadingProfile?>(null) }
    var deleteTarget by remember { mutableStateOf<ReadingProfile?>(null) }
    var roleEditor by remember { mutableStateOf<RoleEditorState?>(null) }
    var deleteRoleTarget by remember { mutableStateOf<Pair<ReadingProfile, Role>?>(null) }
    var voiceTarget by remember { mutableStateOf<VoiceTarget?>(null) }
    var showDelimiters by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }

    val settingsScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val readingScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val profile = state.editingProfile
    // 音色列表加载中（尚未拿到任何音色）才视为加载态；刷新已有列表不闪烁占位文案。
    // 统一用于顶部细进度条与占位文案，避免在列表流里增删条目把下方卡片顶来顶去。
    val voiceState = profile?.providerId?.let { state.voices[it] }
    val voicesLoading = !state.loading && !state.failureAvailable && profile != null && !managing &&
        (voiceState == null || (voiceState.loading && voiceState.voices.isEmpty()))
    // 已播放过入场动画的解析卡片起点；按方案与解析批次隔离，滚动回看不重复渐显，
    // 新文本/新解析结果（含点击“完成”触发的解析）必定重新播放完整入场动画。
    val revealedStarts = remember(profile?.id, state.analysisRevision) { mutableSetOf<Int>() }
    LaunchedEffect(profile?.id) {
        if (profile == null) return@LaunchedEffect
        // 首帧已在顶部时不发起无意义滚动，避免入场转场期间触发额外测量
        if (settingsScroll.firstVisibleItemIndex != 0 || settingsScroll.firstVisibleItemScrollOffset != 0) {
            settingsScroll.scrollToItem(0)
        }
        if (readingScroll.firstVisibleItemIndex != 0 || readingScroll.firstVisibleItemScrollOffset != 0) {
            readingScroll.scrollToItem(0)
        }
    }

    // 音色列表延迟到页面生命周期 RESUMED（转场动画结束）后再触发，
    // 避免加载结果在页面切换动画进行中回写导致整页重组掉帧。
    LaunchedEffect(state.editingProfile?.id, state.editingProfile?.providerId, lifecycleOwner) {
        val providerId = state.editingProfile?.providerId ?: return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.loadVoices(providerId)
        }
    }

    LaunchedEffect(state.feedback) {
        val feedback = state.feedback
        if (feedback != null) {
            // 先消费再展示：离开页面时不会把已展示过的消息留在状态里，返回后重复弹出
            viewModel.consumeFeedback()
            messenger.show(feedback)
        }
    }

    Scaffold(
        topBar = {
            Column {
                // 顶栏内容与居中内容列同宽，宽屏下返回键/标题/帮助按钮不会贴屏幕两侧
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .windowInsetsPadding(WindowInsets.horizontalSafeArea),
                    contentAlignment = Alignment.TopCenter
                ) {
                    TopAppBar(
                        modifier = Modifier.fillContentWidth(windowLayout),
                        title = { Text(stringResource(R.string.immersive_title)) },
                        navigationIcon = {
                            IconButton(onClick = leave) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.cd_immersive_back)
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = { showHelp = true }) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.HelpOutline,
                                    contentDescription = stringResource(R.string.immersive_help_title)
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    )
                }
                if (profile != null) {
                    // 标签栏与内容列同宽居中，宽屏下指示器不会横跨整屏
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .windowInsetsPadding(WindowInsets.horizontalSafeArea),
                        contentAlignment = Alignment.Center
                    ) {
                        PrimaryTabRow(
                            selectedTabIndex = if (managing) 1 else 0,
                            modifier = Modifier.fillContentWidth(windowLayout)
                        ) {
                            Tab(
                                selected = !managing,
                                onClick = { selectTab(false) },
                                text = { Text(stringResource(R.string.studio_read)) },
                            )
                            Tab(
                                selected = managing,
                                onClick = { selectTab(true) },
                                text = { Text(stringResource(R.string.studio_cast)) },
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (profile != null && !state.failureAvailable) {
                StudioActions(state, { viewModel.playPreview() }, viewModel::stopPreview,
                    viewModel::saveDraft, managing, viewModel::discardChanges)
            }
        },
        snackbarHost = { AppSnackbarHost(messenger) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                state.loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.immersive_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                state.failureAvailable -> {
                    Column(
                        modifier = Modifier
                            .fillContentWidth(windowLayout)
                            .fillMaxHeight()
                            .align(Alignment.TopCenter)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        StorageFailureCard(
                            state = state,
                            onReset = { showResetConfirm = true },
                            onOpenProviderSettings = openSettings
                        )
                    }
                }
                else -> {
                    val active = profile
                    val voiceNames = remember(state.voices, active?.providerId) {
                        state.voices[active?.providerId]?.voices.orEmpty().associate { it.voiceId to it.displayName }
                    }
                    fun pickVoice(layer: ReadingLayer) {
                        if (active == null) return
                        val (title, voice) = when (layer) {
                            ReadingLayer.NARRATOR -> R.string.immersive_narrator_voice to active.narratorVoice
                            ReadingLayer.DIALOGUE -> R.string.immersive_default_role_voice to active.defaultRoleVoice
                            ReadingLayer.RESPONSE -> R.string.studio_response_voice to active.effectiveResponse
                            ReadingLayer.CHARACTER -> return
                        }
                        voiceTarget = VoiceTarget(title, active.providerId, voice?.voiceId) { id ->
                            when (layer) {
                                ReadingLayer.NARRATOR -> viewModel.updateNarratorVoice(active.id, id)
                                ReadingLayer.DIALOGUE -> viewModel.updateDefaultRoleVoice(active.id, id)
                                ReadingLayer.RESPONSE -> viewModel.updateResponseVoice(active.id, id)
                                ReadingLayer.CHARACTER -> Unit
                            }
                        }
                    }
                    LazyColumn(
                        state = if (managing) settingsScroll else readingScroll,
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillContentWidth(windowLayout)
                            .align(Alignment.TopCenter),
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (active != null && !managing) {
                            item { SystemReadingSwitch(state, viewModel::setEnabled) }
                            item { SoundPalette(active, voiceNames, voicesLoading, ::pickVoice) }
                            item {
                                ScriptEditor(
                                    active,
                                    state.previewText,
                                    state.previewEditing,
                                    viewModel::setPreviewEditing,
                                    viewModel::setPreviewText,
                                    viewModel::setMode,
                                )
                            }
                            // 新建草稿等待自动配音期间不显示临时状态条目：
                            // 否则它会在“缺音色按钮 → 加载条 → 消失”间切换高度，顶动下方卡片。
                            val seedingDraft = state.creating && voicesLoading
                            if (!seedingDraft) {
                                if (active.narratorVoice == null || active.defaultRoleVoice == null) {
                                    item {
                                        TextButton(onClick = { selectTab(true) }) {
                                            Text(stringResource(R.string.immersive_voice_empty))
                                        }
                                    }
                                } else if (active.narratorVoice == active.defaultRoleVoice) {
                                    item {
                                        Text(
                                            stringResource(R.string.studio_same_voice),
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }
                            }
                            state.analysis?.plan?.let { plan ->
                                readingResults(
                                    active, plan, voiceNames, voicesLoading, state.previewSegmentStart,
                                    revealedStarts,
                                    viewModel::assignSpeakers,
                                    onListen = {
                                        if (state.previewSegmentStart == it.start) viewModel.stopPreview()
                                        else viewModel.playPreview(it)
                                    },
                                ) { segment ->
                                    val role = active.roles.firstOrNull { it.id == segment.roleId }
                                    val name = segment.speakerLabel
                                    when {
                                        role != null -> voiceTarget = VoiceTarget(
                                            R.string.immersive_role_voice_label, active.providerId, role.voice?.voiceId
                                        ) { viewModel.upsertRole(active.id, role.copy(voice = VoiceRef(it))) }
                                        name != null -> roleEditor = RoleEditorState(
                                            active.id, ImmersiveReadingValidator.newRoleId(), "", name, "",
                                            segment.voiceId
                                        )
                                        else -> pickVoice(segment.layer)
                                    }
                                }
                            }
                        } else {
                            item { SystemReadingSwitch(state, viewModel::setEnabled) }
                            item {
                                CurrentProfileCard(
                                    state = state,
                                    onSwitchProfile = { showSwitch = true },
                                    onName = viewModel::setDraftName,
                                    onProvider = viewModel::setDraftProvider,
                                    onChangeNarrator = { pickVoice(ReadingLayer.NARRATOR) },
                                    onChangeDefaultRole = { pickVoice(ReadingLayer.DIALOGUE) },
                                    onChangeResponse = { pickVoice(ReadingLayer.RESPONSE) },
                                    onCopy = { copyTarget = active },
                                    onRename = { renameTarget = active },
                                    onDelete = { deleteTarget = active },
                                    onOpenProviderSettings = openSettings,
                                )
                            }
                            if (state.draft == null && state.runtimeProfileId == active?.id &&
                                state.runtimeCheck?.ok == false
                            ) {
                                item {
                                    RepairCard(
                                        issues = state.runtimeCheck?.issues.orEmpty(),
                                        onOpenProviderSettings = openSettings
                                    )
                                }
                            }
                            if (active != null) item {
                                RolesSection(
                                    profile = active,
                                    state = state,
                                    onAddRole = {
                                        roleEditor = RoleEditorState(
                                            profileId = active.id,
                                            roleId = ImmersiveReadingValidator.newRoleId(),
                                            originalName = "",
                                            name = "",
                                            aliasesText = "",
                                            voiceId = null,
                                        )
                                    },
                                    onEditRole = { role ->
                                        roleEditor = RoleEditorState(
                                            profileId = active.id,
                                            roleId = role.id,
                                            originalName = role.name,
                                            name = role.name,
                                            aliasesText = role.aliases.joinToString("\n"),
                                            voiceId = role.voice?.voiceId,
                                        )
                                    },
                                    onDeleteRole = { role ->
                                        deleteRoleTarget = active to role
                                    },
                                )
                            }
                            if (active?.mode == ReadingMode.NOVEL) {
                                item {
                                    SettingsRow(
                                        icon = Icons.Rounded.Tune,
                                        title = stringResource(R.string.immersive_delimiters),
                                        summary = delimiterSummary(active.delimiters),
                                        onClick = { showDelimiters = true },
                                    )
                                }
                            }
                            if (state.draft == null) {
                                item {
                                    OutlinedButton(onClick = viewModel::newDraft, modifier = Modifier.fillMaxWidth()) {
                                        Icon(Icons.Rounded.Add, null)
                                        Text(stringResource(R.string.immersive_create_profile))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.busy || voicesLoading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillContentWidth(windowLayout)
                        .align(Alignment.TopCenter)
                )
            }
        }
    }

    if (state.validationIssues.isNotEmpty()) {
        IssueDialog(
            issues = state.validationIssues,
            onDismiss = viewModel::clearValidation,
        )
    }

    if (showSwitch) {
        SwitchProfileDialog(
            state = state,
            onDismiss = { showSwitch = false },
            onSelect = { profileId ->
                viewModel.setActiveProfile(profileId)
                showSwitch = false
            },
        )
    }

    renameTarget?.let { profile ->
        RenameProfileDialog(
            profile = profile,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                viewModel.renameProfile(profile.id, name)
                renameTarget = null
            },
        )
    }

    copyTarget?.let { profile ->
        CopyProfileDialog(
            profile = profile,
            state = state,
            onDismiss = { copyTarget = null },
            onConfirm = { name, providerId ->
                viewModel.copyProfile(profile, name, providerId)
                copyTarget = null
            },
        )
    }

    deleteTarget?.let { profile ->
        DeleteProfileDialog(
            profile = profile,
            isActive = state.settings.activeProfileId == profile.id,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                viewModel.deleteProfile(profile.id)
                deleteTarget = null
            },
        )
    }

    roleEditor?.let { editor ->
        RoleEditorDialog(
            state = state,
            editor = editor,
            onDismiss = { roleEditor = null },
            onUpdateVoice = { voiceId -> roleEditor = editor.copy(voiceId = voiceId) },
            onPickVoice = { target -> voiceTarget = target },
            onSave = { role ->
                viewModel.upsertRole(editor.profileId, role)
                roleEditor = null
            },
        )
    }

    deleteRoleTarget?.let { (profile, role) ->
        AlertDialog(
            onDismissRequest = { deleteRoleTarget = null },
            title = { Text(stringResource(R.string.immersive_delete_role_title, role.name)) },
            text = { Text(stringResource(R.string.immersive_delete_role_message)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteRole(profile.id, role.id)
                    deleteRoleTarget = null
                }) { Text(stringResource(R.string.immersive_dialog_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteRoleTarget = null }) {
                    Text(stringResource(R.string.immersive_dialog_cancel))
                }
            },
        )
    }

    voiceTarget?.let { target ->
        VoicePickerDialog(
            target = target,
            state = state,
            onDismiss = {
                viewModel.stopVoicePreview()
                voiceTarget = null
            },
            onLoadVoices = viewModel::loadVoices,
            onSelect = { voiceId ->
                viewModel.stopVoicePreview()
                target.onSelected(voiceId)
                voiceTarget = null
            },
            onTogglePreview = viewModel::toggleVoicePreview,
        )
    }

    val activeProfile = state.editingProfile
    if (showDelimiters && activeProfile != null) {
        DelimiterEditorDialog(
            profile = activeProfile,
            onDismiss = { showDelimiters = false },
            onSave = { delimiters ->
                viewModel.updateDelimiters(activeProfile.id, delimiters)
                showDelimiters = false
            },
        )
    }

    if (showHelp) {
        HelpDialog(onDismiss = { showHelp = false })
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(stringResource(R.string.immersive_reset_confirm_title)) },
            text = { Text(stringResource(R.string.immersive_reset_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showResetConfirm = false
                    viewModel.resetCorruptedSettings()
                }) { Text(stringResource(R.string.immersive_reset)) }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(stringResource(R.string.immersive_dialog_cancel))
                }
            },
        )
    }
}

// ==================== 页面区块 ====================

@Composable
private fun SystemReadingSwitch(
    state: ImmersiveReadingState,
    onEnabledChange: (Boolean) -> Unit,
) {
    val enabled = !state.busy && (state.settings.enabled ||
        (state.editingProfile?.narratorVoice != null && state.editingProfile?.defaultRoleVoice != null))
    Row(
        modifier = Modifier.fillMaxWidth()
            .toggleable(
                value = state.settings.enabled,
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Switch,
                onValueChange = onEnabledChange,
            )
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.immersive_switch_title),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
        )
        if (state.settings.enabled && state.dirty) {
            Text(
                stringResource(R.string.studio_unsaved),
                modifier = Modifier.padding(end = 12.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
        Switch(checked = state.settings.enabled, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun CurrentProfileCard(
    state: ImmersiveReadingState,
    onSwitchProfile: () -> Unit,
    onName: (String) -> Unit,
    onProvider: (String) -> Unit,
    onChangeNarrator: () -> Unit,
    onChangeDefaultRole: () -> Unit,
    onChangeResponse: () -> Unit,
    onCopy: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onOpenProviderSettings: () -> Unit,
) {
    val active = state.editingProfile
    var menuOpen by remember { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(if (state.draft == null) R.string.immersive_current_profile else R.string.studio_draft),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (!state.dirty && (state.settings.profiles.size > 1 || active == null)) {
                    TextButton(onClick = onSwitchProfile) {
                        Text(stringResource(R.string.immersive_switch_profile))
                    }
                }
                if (active != null && state.draft == null) {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.cd_immersive_more_actions)
                            )
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false }
                        ) {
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
            if (active == null) {
                Text(
                    text = stringResource(
                        if (state.settings.profiles.isEmpty()) R.string.immersive_no_profile
                        else R.string.immersive_no_active_profile
                    ),
                    style = MaterialTheme.typography.titleMedium
                )
            } else {
                if (state.creating) {
                    OutlinedTextField(
                        value = active.name,
                        onValueChange = { onName(it.takeCodePoints(ImmersiveReadingLimits.MAX_NAME_CODE_POINTS)) },
                        singleLine = true,
                        label = { Text(stringResource(R.string.immersive_profile_name_label)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ProviderSelectorField(active.providerId, onProvider)
                    if (active.roles.isNotEmpty()) {
                        Text(stringResource(R.string.studio_provider_change), style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    Text(active.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        profileSummary(active),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider()
                VoiceRow(
                    label = stringResource(R.string.immersive_narrator_voice),
                    voiceId = active.narratorVoice?.voiceId,
                    providerId = active.providerId,
                    state = state,
                    onClick = onChangeNarrator,
                )
                VoiceRow(
                    label = stringResource(R.string.immersive_default_role_voice),
                    voiceId = active.defaultRoleVoice?.voiceId,
                    providerId = active.providerId,
                    state = state,
                    onClick = onChangeDefaultRole,
                )
                if (active.mode == ReadingMode.NOVEL) VoiceRow(
                    label = stringResource(R.string.studio_response_voice),
                    voiceId = active.effectiveResponse?.voiceId,
                    providerId = active.providerId, state = state, onClick = onChangeResponse,
                )
                Text(
                    text = stringResource(R.string.immersive_default_role_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!state.creating) Text(
                    text = stringResource(R.string.immersive_provider_locked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onOpenProviderSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.immersive_open_provider_settings))
                }
            }
            if (active != null && state.settings.enabled && state.draft == null) {
                Text(
                    text = stringResource(R.string.immersive_enabled_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun VoiceRow(
    label: String,
    voiceId: String?,
    providerId: String,
    state: ImmersiveReadingState,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = if (state.voices[providerId]?.loading == true) {
                    stringResource(R.string.immersive_voice_loading)
                } else {
                    voiceId?.let { voiceDisplayName(state.voices[providerId], it) }
                        ?: stringResource(R.string.immersive_voice_unset)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TextButton(onClick = onClick) {
            Text(stringResource(R.string.immersive_change_voice))
        }
    }
}

@Composable
private fun RepairCard(
    issues: List<ImmersiveReadingIssue>,
    onOpenProviderSettings: () -> Unit,
) {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.immersive_repair_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                text = stringResource(R.string.immersive_repair_message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            issues.take(6).forEach { issue ->
                Text(
                    text = "• " + issueText(context, issue),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            TextButton(onClick = onOpenProviderSettings) {
                Text(stringResource(R.string.immersive_open_provider_settings))
            }
        }
    }
}

@Composable
private fun RolesSection(
    profile: ReadingProfile,
    state: ImmersiveReadingState,
    onAddRole: () -> Unit,
    onEditRole: (Role) -> Unit,
    onDeleteRole: (Role) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.immersive_roles),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onAddRole,
                    enabled = profile.roles.size < ImmersiveReadingLimits.MAX_ROLES_PER_PROFILE,
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.immersive_add_role))
                }
            }
            if (profile.roles.isEmpty()) {
                Text(
                    text = stringResource(R.string.immersive_roles_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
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

@Composable
private fun RoleRow(
    role: Role,
    state: ImmersiveReadingState,
    providerId: String,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            modifier = Modifier.size(36.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = if (role.name.isEmpty()) {
                        "?"
                    } else {
                        String(Character.toChars(role.name.codePointAt(0)))
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = role.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (role.aliases.isEmpty()) {
                    stringResource(R.string.immersive_role_no_alias)
                } else {
                    stringResource(
                        R.string.immersive_role_aliases,
                        role.aliases.joinToString("、")
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = when {
                state.voices[providerId]?.loading == true -> stringResource(R.string.immersive_voice_loading)
                else -> role.voice?.voiceId?.let { voiceDisplayName(state.voices[providerId], it) }
                    ?: stringResource(R.string.immersive_voice_unset)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 120.dp)
        )
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.cd_immersive_role_more)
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

@Composable
private fun SettingsRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StorageFailureCard(
    state: ImmersiveReadingState,
    onReset: () -> Unit,
    onOpenProviderSettings: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.immersive_storage_corrupt_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                text = stringResource(R.string.immersive_storage_corrupt_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            TextButton(onClick = onReset) {
                Text(stringResource(R.string.immersive_reset))
            }
            TextButton(onClick = onOpenProviderSettings) {
                Text(stringResource(R.string.immersive_open_provider_settings))
            }
        }
    }
}

// ==================== 对话框 ====================

private data class RoleEditorState(
    val profileId: ProfileId,
    val roleId: RoleId,
    val originalName: String,
    val name: String,
    val aliasesText: String,
    val voiceId: String?,
)

private data class VoiceTarget(
    val titleRes: Int,
    val providerId: String,
    val currentVoiceId: String?,
    val onSelected: (String) -> Unit,
)

@Composable
private fun SwitchProfileDialog(
    state: ImmersiveReadingState,
    onDismiss: () -> Unit,
    onSelect: (ProfileId) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.immersive_select_profile_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (state.settings.enabled) {
                    Text(
                        text = stringResource(R.string.immersive_select_profile_disabled_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                state.settings.profiles.forEach { profile ->
                    val selected = profile.id == state.settings.activeProfileId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(profile.id) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected, onClick = { onSelect(profile.id) })
                        Column(modifier = Modifier.weight(1f)) {
                            Text(profile.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = profileSummary(profile),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selected) {
                            Text(
                                text = stringResource(R.string.immersive_current_tag),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.immersive_close))
            }
        },
    )
}

@Composable
private fun RenameProfileDialog(
    profile: ReadingProfile,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(profile.id) { mutableStateOf(profile.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.immersive_rename_profile)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.takeCodePoints(ImmersiveReadingLimits.MAX_NAME_CODE_POINTS) },
                label = { Text(stringResource(R.string.immersive_profile_name_label)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name.trim()) },
            ) {
                Text(stringResource(R.string.immersive_dialog_rename))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.immersive_dialog_cancel))
            }
        },
    )
}

@Composable
private fun CopyProfileDialog(
    profile: ReadingProfile,
    state: ImmersiveReadingState,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    val defaultName = stringResource(R.string.immersive_copy_default_name, profile.name)
    var name by remember(profile.id) { mutableStateOf(ImmersiveReadingValidator.uniqueProfileName(defaultName, state.settings.profiles)) }
    var providerId by remember(profile.id) { mutableStateOf(profile.providerId) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.immersive_copy_profile)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.takeCodePoints(ImmersiveReadingLimits.MAX_NAME_CODE_POINTS) },
                    label = { Text(stringResource(R.string.immersive_profile_name_label)) },
                    singleLine = true,
                )
                ProviderSelectorField(
                    providerId = providerId,
                    onSelect = { providerId = it },
                )
                if (providerId != profile.providerId) {
                    Text(
                        text = stringResource(R.string.immersive_copy_provider_changed_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && ImmersiveReadingValidator.codepointCount(name.trim()) <= ImmersiveReadingLimits.MAX_NAME_CODE_POINTS,
                onClick = { onConfirm(name.trim(), providerId) },
            ) {
                Text(stringResource(R.string.immersive_dialog_copy))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.immersive_dialog_cancel))
            }
        },
    )
}

@Composable
private fun DeleteProfileDialog(
    profile: ReadingProfile,
    isActive: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.immersive_delete_profile_title, profile.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.immersive_delete_profile_message))
                if (isActive) {
                    Text(
                        text = stringResource(R.string.immersive_delete_active_profile_note),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.immersive_dialog_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.immersive_dialog_cancel))
            }
        },
    )
}

@Composable
private fun RoleEditorDialog(
    state: ImmersiveReadingState,
    editor: RoleEditorState,
    onDismiss: () -> Unit,
    onUpdateVoice: (String) -> Unit,
    onPickVoice: (VoiceTarget) -> Unit,
    onSave: (Role) -> Unit,
) {
    val context = LocalContext.current
    var name by remember(editor.roleId) { mutableStateOf(editor.name) }
    var aliasesText by remember(editor.roleId) { mutableStateOf(editor.aliasesText) }
    var voiceId by remember(editor.roleId) { mutableStateOf(editor.voiceId) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(editor.voiceId) { voiceId = editor.voiceId }
    val genericError = stringResource(R.string.immersive_issue_generic)
    val profile = state.editingProfile?.takeIf { it.id == editor.profileId }
    val voiceState = state.voices[profile?.providerId]

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (editor.originalName.isBlank()) R.string.immersive_add_role_title
                    else R.string.immersive_edit_role_title
                )
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.takeCodePoints(ImmersiveReadingLimits.MAX_NAME_CODE_POINTS); error = null },
                    label = { Text(stringResource(R.string.immersive_role_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = aliasesText,
                    onValueChange = { aliasesText = it; error = null },
                    label = { Text(stringResource(R.string.immersive_role_aliases_label)) },
                    supportingText = { Text(stringResource(R.string.immersive_role_aliases_hint)) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                VoiceSelectionButton(
                    label = stringResource(R.string.immersive_role_voice_label),
                    voiceId = voiceId,
                    voiceState = voiceState,
                    onClick = {
                        onPickVoice(
                            VoiceTarget(
                                titleRes = R.string.immersive_role_voice_label,
                                providerId = profile?.providerId.orEmpty(),
                                currentVoiceId = voiceId,
                                onSelected = { onUpdateVoice(it) },
                            )
                        )
                    },
                )
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val aliases = aliasesText.split('\n')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    val role = Role(
                        id = editor.roleId,
                        name = name.trim(),
                        aliases = aliases,
                        voice = voiceId?.takeIf { it.isNotBlank() }?.let { VoiceRef(it) },
                    )
                    if (profile == null) {
                        error = genericError
                        return@TextButton
                    }
                    val exists = profile.roles.any { it.id == role.id }
                    val candidate = profile.copy(
                        roles = if (exists) {
                            profile.roles.map { if (it.id == role.id) role else it }
                        } else {
                            profile.roles + role
                        }
                    )
                    val activeAndEnabled = state.settings.enabled &&
                        state.settings.activeProfileId == profile.id
                    val issues = ImmersiveReadingValidator.validateProfile(
                        candidate, state.settings.profiles
                    ).filter {
                        // 非生效方案允许保存缺少音色的草稿；启用/生效方案必须完整
                        activeAndEnabled || it.code != ImmersiveReadingIssueCode.VOICE_MISSING
                    }
                    if (issues.isNotEmpty()) {
                        error = issueText(context, issues.first())
                    } else {
                        onSave(role)
                    }
                }
            ) { Text(stringResource(R.string.immersive_dialog_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.immersive_dialog_cancel))
            }
        },
    )
}

@Composable
private fun VoiceSelectionButton(
    label: String,
    voiceId: String?,
    voiceState: VoiceLoadState?,
    onClick: () -> Unit,
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            enabled = voiceState?.loading != true,
        ) {
            Text(
                text = voiceId?.let { voiceDisplayName(voiceState, it) }
                    ?: if (voiceState?.loading == true) {
                        stringResource(R.string.immersive_voice_loading)
                    } else {
                        stringResource(R.string.immersive_select_voice)
                    },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Start,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
    }
}

@Composable
private fun ProviderSelectorField(
    providerId: String,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(
            text = stringResource(R.string.immersive_provider_label),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = providerName(providerId),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Start,
                )
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                TtsProviderRegistry.availableProviders.forEach { provider ->
                    DropdownMenuItem(
                        text = { Text(provider.name) },
                        trailingIcon = {
                            if (provider.id == providerId) {
                                Icon(Icons.Filled.Check, contentDescription = null)
                            }
                        },
                        onClick = {
                            expanded = false
                            onSelect(provider.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun VoicePickerDialog(
    target: VoiceTarget,
    state: ImmersiveReadingState,
    onDismiss: () -> Unit,
    onLoadVoices: (String) -> Unit,
    onSelect: (String) -> Unit,
    onTogglePreview: (String, String) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    LaunchedEffect(target.providerId) { onLoadVoices(target.providerId) }
    val voiceState = state.voices[target.providerId]
    val filtered = remember(voiceState?.voices, search) {
        val all = voiceState?.voices.orEmpty()
        if (search.isBlank()) all else all.filter {
            it.displayName.contains(search, ignoreCase = true) ||
                it.voiceId.contains(search, ignoreCase = true)
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.widthIn(max = 560.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(target.titleRes),
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = providerName(target.providerId),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    placeholder = { Text(stringResource(R.string.immersive_voice_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                when {
                    voiceState == null || voiceState.loading -> {
                        Text(stringResource(R.string.immersive_voice_loading))
                    }
                    voiceState.failed -> {
                        Text(
                            text = stringResource(R.string.immersive_voice_failed),
                            color = MaterialTheme.colorScheme.error
                        )
                        TextButton(onClick = { onLoadVoices(target.providerId) }) {
                            Text(stringResource(R.string.immersive_retry))
                        }
                    }
                    filtered.isEmpty() -> {
                        Text(stringResource(R.string.immersive_voice_empty))
                    }
                    else -> {
                        LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                            items(filtered, key = { it.voiceId }) { voice ->
                                VoicePickerRow(
                                    voice = voice,
                                    selected = voice.voiceId == target.currentVoiceId,
                                    previewPlaying = state.voicePreviewPlayingId == voice.voiceId,
                                    onClick = { onSelect(voice.voiceId) },
                                    onPreview = {
                                        onTogglePreview(target.providerId, voice.voiceId)
                                    },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.immersive_voice_format_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.immersive_close))
                    }
                }
            }
        }
    }
}

@Composable
private fun VoicePickerRow(
    voice: VoiceInfo,
    selected: Boolean,
    previewPlaying: Boolean,
    onClick: () -> Unit,
    onPreview: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = voice.displayName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            voice.group?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        IconButton(onClick = onPreview) {
            Icon(
                if (previewPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                contentDescription = stringResource(
                    if (previewPlaying) R.string.immersive_voice_preview_stop
                    else R.string.immersive_voice_preview
                )
            )
        }
    }
}

@Composable
private fun DelimiterEditorDialog(
    profile: ReadingProfile,
    onDismiss: () -> Unit,
    onSave: (List<DelimiterPair>) -> Unit,
) {
    val context = LocalContext.current
    var pairs by remember(profile.id) {
        mutableStateOf(
            (profile.delimiters + ImmersiveReadingDelimiterPresets.ALL.map {
                DelimiterPair(it.open, it.close, enabled = false)
            }).distinctBy { it.open to it.close }
        )
    }
    var customOpen by remember { mutableStateOf("") }
    var customClose by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val invalidDelimiterError = stringResource(R.string.immersive_issue_delimiter_invalid)
    val duplicateDelimiterError = stringResource(R.string.immersive_issue_delimiter_duplicate)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.immersive_delimiter_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.immersive_delimiter_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.immersive_delimiter_system_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.immersive_delimiter_presets),
                    style = MaterialTheme.typography.titleSmall
                )
                pairs.forEachIndexed { index, pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = pair.enabled,
                            onCheckedChange = { enabled ->
                                pairs = pairs.toMutableList().also {
                                    it[index] = pair.copy(enabled = enabled)
                                }
                                error = null
                            }
                        )
                        val preset = ImmersiveReadingDelimiterPresets.matches(pair)
                        Text(
                            text = preset?.label ?: delimiterLabel(pair),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (preset == null) {
                            TextButton(onClick = {
                                pairs = pairs.toMutableList().also { it.removeAt(index) }
                                error = null
                            }) {
                                Text(stringResource(R.string.immersive_delimiter_remove))
                            }
                        }
                    }
                }
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.immersive_delimiter_custom),
                    style = MaterialTheme.typography.titleSmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customOpen,
                        onValueChange = { customOpen = it.takeCodePoints(1); error = null },
                        label = { Text(stringResource(R.string.immersive_delimiter_custom_open)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = customClose,
                        onValueChange = { customClose = it.takeCodePoints(1); error = null },
                        label = { Text(stringResource(R.string.immersive_delimiter_custom_close)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = stringResource(R.string.immersive_delimiter_custom_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = {
                    val open = singleCodePoint(customOpen)
                    val close = singleCodePoint(customClose)
                    if (open == null || close == null ||
                        !ImmersiveReadingValidator.isValidDelimiterCodePoint(open) ||
                        !ImmersiveReadingValidator.isValidDelimiterCodePoint(close)
                    ) {
                        error = invalidDelimiterError
                    } else if (pairs.any { it.open == open && it.close == close }) {
                        error = duplicateDelimiterError
                    } else {
                        pairs = pairs + DelimiterPair(open, close, enabled = true)
                        customOpen = ""
                        customClose = ""
                        error = null
                    }
                }) {
                    Text(stringResource(R.string.immersive_delimiter_add_custom))
                }
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val issues = ImmersiveReadingValidator.validateDelimiters(pairs, profile.id)
                if (issues.isNotEmpty()) {
                    error = issueText(context, issues.first())
                } else {
                    onSave(pairs)
                }
            }) { Text(stringResource(R.string.immersive_dialog_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.immersive_dialog_cancel))
            }
        },
    )
}

@Composable
private fun HelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.immersive_help_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                MarkdownText(content = stringResource(R.string.immersive_help_content))
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.immersive_help_session),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.immersive_close))
            }
        },
    )
}

@Composable
private fun IssueDialog(
    issues: List<ImmersiveReadingIssue>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.immersive_repair_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                issues.distinctBy { it.code to it.field }.take(10).forEach { issue ->
                    Text(
                        text = "• " + issueText(context, issue),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.immersive_close))
            }
        },
    )
}

// ==================== 文案/展示辅助 ====================

@Composable
private fun profileSummary(profile: ReadingProfile) = stringResource(
    R.string.immersive_profile_meta,
    providerName(profile.providerId),
    stringResource(if (profile.mode == ReadingMode.NOVEL) R.string.studio_novel else R.string.studio_script),
)

internal fun providerName(providerId: String): String =
    TtsProviderRegistry.getProvider(providerId)?.name ?: providerId

private fun voiceDisplayName(load: VoiceLoadState?, voiceId: String): String {
    return load?.voices?.firstOrNull { it.voiceId == voiceId }?.displayName ?: voiceId
}

private fun delimiterLabel(pair: DelimiterPair): String {
    val open = runCatching { String(Character.toChars(pair.open)) }.getOrDefault("?")
    val close = runCatching { String(Character.toChars(pair.close)) }.getOrDefault("?")
    return "$open$close"
}

private fun delimiterSummary(delimiters: List<DelimiterPair>): String {
    val enabled = delimiters.filter { it.enabled }
    if (enabled.isEmpty()) return ""
    return enabled.joinToString("  ") { delimiterLabel(it) }
}

private fun singleCodePoint(text: String): Int? {
    if (text.isEmpty()) return null
    val first = text.codePointAt(0)
    val width = Character.charCount(first)
    if (width != text.length) return null
    return first
}

/** 按 Unicode 码点截断输入，避免 `take(80)` 切断代理对或让 40 码点上限无法输入。 */
private fun String.takeCodePoints(max: Int): String {
    if (isEmpty() || max <= 0) return ""
    val count = codePointCount(0, length)
    if (count <= max) return this
    return substring(0, offsetByCodePoints(0, max))
}

private fun issueText(context: Context, issue: ImmersiveReadingIssue): String {
    val resId = when (issue.code) {
        ImmersiveReadingIssueCode.PROFILE_COUNT_LIMIT -> R.string.immersive_issue_profile_count
        ImmersiveReadingIssueCode.PROFILE_NAME_EMPTY -> R.string.immersive_issue_profile_name_empty
        ImmersiveReadingIssueCode.PROFILE_NAME_DUPLICATE -> R.string.immersive_issue_profile_name_duplicate
        ImmersiveReadingIssueCode.PROFILE_NAME_TOO_LONG -> R.string.immersive_issue_profile_name_too_long
        ImmersiveReadingIssueCode.ACTIVE_PROFILE_MISSING -> R.string.immersive_issue_active_profile_missing
        ImmersiveReadingIssueCode.PROFILE_NOT_FOUND -> R.string.immersive_issue_profile_not_found
        ImmersiveReadingIssueCode.ROLE_COUNT_LIMIT -> R.string.immersive_issue_role_count
        ImmersiveReadingIssueCode.ROLE_NAME_EMPTY -> R.string.immersive_issue_role_name_empty
        ImmersiveReadingIssueCode.ROLE_NAME_TOO_LONG -> R.string.immersive_issue_role_name_too_long
        ImmersiveReadingIssueCode.ROLE_ALIAS_COUNT_LIMIT -> R.string.immersive_issue_alias_count
        ImmersiveReadingIssueCode.ROLE_ALIAS_EMPTY -> R.string.immersive_issue_alias_empty
        ImmersiveReadingIssueCode.ROLE_ALIAS_TOO_LONG -> R.string.immersive_issue_alias_too_long
        ImmersiveReadingIssueCode.NAME_DUPLICATE -> R.string.immersive_issue_name_duplicate
        ImmersiveReadingIssueCode.NAME_RESERVED -> R.string.immersive_issue_name_reserved
        ImmersiveReadingIssueCode.VOICE_MISSING -> R.string.immersive_issue_voice_missing
        ImmersiveReadingIssueCode.DELIMITER_NONE_ENABLED -> R.string.immersive_issue_delimiter_none
        ImmersiveReadingIssueCode.DELIMITER_TOO_MANY -> R.string.immersive_issue_delimiter_too_many
        ImmersiveReadingIssueCode.DELIMITER_INVALID_CODE_POINT -> R.string.immersive_issue_delimiter_invalid
        ImmersiveReadingIssueCode.DELIMITER_DUPLICATE -> R.string.immersive_issue_delimiter_duplicate
        ImmersiveReadingIssueCode.DELIMITER_CONFLICT -> R.string.immersive_issue_delimiter_conflict
        ImmersiveReadingIssueCode.PROVIDER_UNKNOWN -> R.string.immersive_issue_provider_unknown
        ImmersiveReadingIssueCode.PROVIDER_NOT_CONFIGURED -> R.string.immersive_issue_provider_not_configured
        ImmersiveReadingIssueCode.VOICE_UNAVAILABLE -> R.string.immersive_issue_voice_unavailable
        ImmersiveReadingIssueCode.OUTPUT_FORMAT_UNKNOWN -> R.string.immersive_issue_output_format_unknown
        ImmersiveReadingIssueCode.OUTPUT_FORMAT_MISMATCH -> R.string.immersive_issue_output_format_mismatch
        ImmersiveReadingIssueCode.MODEL_NOT_READY -> R.string.immersive_issue_model_not_ready
        ImmersiveReadingIssueCode.ENABLED_REQUIRES_VALID_PROFILE -> R.string.immersive_issue_enabled_requires_valid
    }
    return context.getString(resId)
}
