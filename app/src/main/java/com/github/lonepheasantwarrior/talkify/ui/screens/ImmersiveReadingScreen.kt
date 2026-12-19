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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.github.lonepheasantwarrior.talkify.ui.components.CatalogVoicePicker
import com.github.lonepheasantwarrior.talkify.ui.components.EqualizerBars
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
    onOpenProviderSettings: (String?) -> Unit,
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
        } else onOpenProviderSettings(state.editingProfile?.providerId)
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
            text = { Text(stringResource(R.string.studio_discard_message)) },
            confirmButton = {
                TextButton(onClick = { confirmLeave = false; if (leaveForSettings) onOpenProviderSettings(state.editingProfile?.providerId) else onBack() }) {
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
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            EqualizerBars(
                                barCount = 5,
                                color = MaterialTheme.colorScheme.primary,
                                barWidth = 5.dp,
                                minHeight = 10.dp,
                                maxHeight = 36.dp
                            )
                            Text(
                                text = stringResource(R.string.immersive_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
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
                                    onCopy = { copyTarget = active },
                                    onRename = { renameTarget = active },
                                    onDelete = { deleteTarget = active },
                                    onOpenProviderSettings = openSettings,
                                )
                            }
                            if (active != null) {
                                item {
                                    VoiceSettingsCard(
                                        state = state,
                                        profile = active,
                                        onChangeNarrator = { pickVoice(ReadingLayer.NARRATOR) },
                                        onChangeDefaultRole = { pickVoice(ReadingLayer.DIALOGUE) },
                                        onChangeResponse = { pickVoice(ReadingLayer.RESPONSE) },
                                    )
                                }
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
                                    FilledTonalButton(
                                        onClick = viewModel::newDraft,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp),
                                        shape = MaterialTheme.shapes.large,
                                    ) {
                                        Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            stringResource(R.string.immersive_create_profile),
                                            style = MaterialTheme.typography.titleSmall,
                                        )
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
                val colors = MaterialTheme.colorScheme
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    state.settings.profiles.forEachIndexed { index, profile ->
                        val selected = profile.id == state.settings.activeProfileId
                        SegmentedListItem(
                            selected = selected,
                            onClick = { onSelect(profile.id) },
                            shapes = ListItemDefaults.segmentedShapes(index, state.settings.profiles.size),
                            colors = ListItemDefaults.segmentedColors(
                                containerColor = colors.surfaceContainerLowest,
                                selectedContainerColor = colors.primaryContainer,
                                selectedContentColor = colors.onPrimaryContainer,
                                selectedSupportingContentColor = colors.onPrimaryContainer,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            leadingContent = {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .background(
                                            if (selected) colors.primary else colors.secondaryContainer,
                                            CircleShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = profile.name.take(1).ifBlank { "?" },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (selected) colors.onPrimary else colors.onSecondaryContainer,
                                    )
                                }
                            },
                            supportingContent = { Text(profileSummary(profile)) },
                            trailingContent = if (!selected) null else ({
                                Icon(Icons.Rounded.Check, stringResource(R.string.immersive_current_tag))
                            }),
                        ) {
                            Text(profile.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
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
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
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
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = aliasesText,
                    onValueChange = { aliasesText = it; error = null },
                    label = { Text(stringResource(R.string.immersive_role_aliases_label)) },
                    supportingText = { Text(stringResource(R.string.immersive_role_aliases_hint)) },
                    minLines = 3,
                    shape = MaterialTheme.shapes.medium,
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
    val colors = MaterialTheme.colorScheme
    val value = voiceId?.let { voiceDisplayName(voiceState, it) }
        ?: if (voiceState?.loading == true) {
            stringResource(R.string.immersive_voice_loading)
        } else {
            stringResource(R.string.immersive_select_voice)
        }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant,
        )
        Surface(
            onClick = onClick,
            enabled = voiceState?.loading != true,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = colors.surfaceContainerLowest,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(colors.secondaryContainer, MaterialTheme.shapes.small),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = colors.onSecondaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = value,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun ProviderSelectorField(
    providerId: String,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.immersive_provider_label),
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant,
        )
        Box {
            Surface(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = colors.surfaceContainerLowest,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(colors.secondaryContainer, MaterialTheme.shapes.small),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = colors.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = providerName(providerId),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurface,
                    )
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = colors.onSurfaceVariant)
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                TtsProviderRegistry.availableProviders.forEach { provider ->
                    DropdownMenuItem(
                        text = { Text(provider.name) },
                        leadingIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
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
    LaunchedEffect(target.providerId) { onLoadVoices(target.providerId) }
    val catalog = state.voices[target.providerId]
    CatalogVoicePicker(
        title = stringResource(target.titleRes),
        subtitle = providerName(target.providerId),
        voices = catalog?.voices.orEmpty(),
        selectedId = target.currentVoiceId,
        loading = catalog == null || catalog.loading,
        onRetry = if (catalog?.failed == true) ({ onLoadVoices(target.providerId) }) else null,
        playingId = state.voicePreviewPlayingId,
        onPreview = { onTogglePreview(target.providerId, it.voiceId) },
        onSelect = { onSelect(it.voiceId) },
        onDismiss = onDismiss,
    )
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
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val colors = MaterialTheme.colorScheme
                    pairs.forEachIndexed { index, pair ->
                        val preset = ImmersiveReadingDelimiterPresets.matches(pair)
                        SegmentedListItem(
                            checked = pair.enabled,
                            onCheckedChange = { enabled ->
                                pairs = pairs.toMutableList().also {
                                    it[index] = pair.copy(enabled = enabled)
                                }
                                error = null
                            },
                            shapes = ListItemDefaults.segmentedShapes(index, pairs.size),
                            colors = ListItemDefaults.segmentedColors(
                                containerColor = colors.surfaceContainerLowest,
                                selectedContainerColor = colors.primaryContainer,
                                selectedContentColor = colors.onPrimaryContainer,
                                selectedSupportingContentColor = colors.onPrimaryContainer,
                            ),
                            leadingContent = {
                                Checkbox(checked = pair.enabled, onCheckedChange = null)
                            },
                            trailingContent = if (preset == null) ({
                                TextButton(onClick = {
                                    pairs = pairs.toMutableList().also { it.removeAt(index) }
                                    error = null
                                }) {
                                    Text(stringResource(R.string.immersive_delimiter_remove))
                                }
                            }) else null,
                        ) {
                            Text(preset?.label ?: delimiterLabel(pair))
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
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = customClose,
                        onValueChange = { customClose = it.takeCodePoints(1); error = null },
                        label = { Text(stringResource(R.string.immersive_delimiter_custom_close)) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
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
internal fun profileSummary(profile: ReadingProfile) = stringResource(
    R.string.immersive_profile_meta,
    providerName(profile.providerId),
    stringResource(if (profile.mode == ReadingMode.NOVEL) R.string.studio_novel else R.string.studio_script),
)

internal fun providerName(providerId: String): String =
    TtsProviderRegistry.getProvider(providerId)?.name ?: providerId

internal fun voiceDisplayName(load: VoiceLoadState?, voiceId: String): String {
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
internal fun String.takeCodePoints(max: Int): String {
    if (isEmpty() || max <= 0) return ""
    val count = codePointCount(0, length)
    if (count <= max) return this
    return substring(0, offsetByCodePoints(0, max))
}

internal fun issueText(context: Context, issue: ImmersiveReadingIssue): String {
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
