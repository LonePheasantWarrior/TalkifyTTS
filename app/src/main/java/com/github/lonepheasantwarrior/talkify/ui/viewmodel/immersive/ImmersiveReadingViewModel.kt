package com.github.lonepheasantwarrior.talkify.ui.viewmodel.immersive

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.github.lonepheasantwarrior.talkify.ui.feedback.FeedbackMessage
import com.github.lonepheasantwarrior.talkify.ui.feedback.FeedbackTone
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.OpenAIConfig
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProviderRegistry
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.DelimiterPair
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingIssue
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingIssueCode
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingLimits
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingSettings
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingStorageState
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingValidator
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.Role
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.RoleId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.VoiceRef
import com.github.lonepheasantwarrior.talkify.domain.immersive.ImmersiveReadingParser
import com.github.lonepheasantwarrior.talkify.domain.immersive.ParsedReading
import com.github.lonepheasantwarrior.talkify.domain.repository.ImmersiveReadingRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.ImmersiveReadingUpdateResult
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.model.modelId
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.ImmersiveReadingRepositoryProvider
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.SharedPreferencesAppConfigRepository
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.AppActionTracker
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import com.github.lonepheasantwarrior.talkify.service.TtsPreviewPlayer
import com.github.lonepheasantwarrior.talkify.service.immersive.ImmersiveReadingPreviewPlayer
import com.github.lonepheasantwarrior.talkify.service.immersive.ImmersiveReadingRuntimeValidator
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsProviderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import com.github.lonepheasantwarrior.talkify.domain.immersive.AnalyzedSegment
import com.github.lonepheasantwarrior.talkify.domain.immersive.SpeechPlanBuilder
import com.github.lonepheasantwarrior.talkify.domain.immersive.Casting
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

data class VoiceLoadState(
    val loading: Boolean = false,
    val voices: List<VoiceInfo> = emptyList(),
    val failed: Boolean = false,
)

/** 自动配音完成时用于同帧替换分析结果的种子快照。 */
private data class SeededDraft(
    val draft: ReadingProfile,
    val seeded: ReadingProfile,
    val text: String,
    val analysis: ParsedReading?,
)

data class ImmersiveReadingState(
    val loading: Boolean = true,
    val storage: ImmersiveReadingStorageState = ImmersiveReadingStorageState(),
    val voices: Map<String, VoiceLoadState> = emptyMap(),
    val runtimeProfileId: ProfileId? = null,
    val runtimeCheck: ImmersiveReadingRuntimeValidator.Result? = null,
    val validationIssues: List<ImmersiveReadingIssue> = emptyList(),
    val busy: Boolean = false,
    val draft: ReadingProfile? = null,
    val initialDraft: ReadingProfile? = null,
    val analysis: ParsedReading? = null,
    /** 每次产生新的解析结果递增，用于重置卡片入场动画的可见范围。 */
    val analysisRevision: Long = 0,
    /** 试听原文只保存在 ViewModel 内存中，不写入 SavedStateHandle/持久存储。 */
    val previewText: String = "",
    /** 文本编辑中：暂不解析，待点击“完成”后再统一解析并播放卡片入场动画。 */
    val previewEditing: Boolean = false,
    val previewPlaying: Boolean = false,
    val previewSegmentStart: Int? = null,
    val voicePreviewPlayingId: String? = null,
    val feedback: FeedbackMessage? = null,
) {
    val settings: ImmersiveReadingSettings get() = storage.settings
    val editingProfile: ReadingProfile? get() = draft ?: settings.activeProfile()
    val dirty: Boolean get() = draft != null && draft != (settings.activeProfile() ?: initialDraft)
    val creating: Boolean get() = draft != null && draft.id != settings.activeProfileId
    internal val pendingReading: Pair<ReadingProfile, String>?
        get() = if (previewEditing || analysis != null || previewText.isBlank()) null
        else editingProfile?.let { it to previewText }
    val failureAvailable: Boolean get() = storage.failure != null
}

/**
 * 沉浸式朗读页状态与操作。
 *
 * 所有持久化都经 [ImmersiveReadingRepository] 原子事务；请求/试听读取不可变快照或
 * 编辑中的不可变计划；只有显式保存才会写入角色和音色。试听原文只保存在本 ViewModel 内存中，不写入
 * SavedStateHandle 或任何持久存储。
 */
class ImmersiveReadingViewModel(application: Application) : AndroidViewModel(application) {

    private val logTag = "ImmersiveReadingViewModel"
    private val app = application
    private val repository: ImmersiveReadingRepository = ImmersiveReadingRepositoryProvider.get(application)
    private val appConfigRepository = SharedPreferencesAppConfigRepository(application)
    private var selectedProviderId: String = TtsProviderRegistry.defaultProvider.id

    private val primedInitialState: ImmersiveReadingState = buildInitialState()
    private val primedFromCache: Boolean = !primedInitialState.loading
    private val _uiState = MutableStateFlow(primedInitialState)
    val uiState: StateFlow<ImmersiveReadingState> = _uiState.asStateFlow()

    private val runtimeGeneration = AtomicLong(0)
    private var runtimeJob: Job? = null
    private var previewPreparation: Job? = null
    private var voicePreparation: Job? = null
    private var previewPlayer: ImmersiveReadingPreviewPlayer? = null
    private var voicePreviewPlayer: TtsPreviewPlayer? = null

    init {
        viewModelScope.launch { observeReading() }
        viewModelScope.launch {
            val main = withContext(Dispatchers.IO) {
                appConfigRepository.getSelectedProviderId() ?: TtsProviderRegistry.defaultProvider.id
            }
            selectedProviderId = main
            var firstEmission = true
            repository.state.collect { storage ->
                val previous = _uiState.value
                val empty = storage.usable && storage.settings.profiles.isEmpty()
                val draft = when {
                    !storage.usable -> null
                    empty -> previous.draft ?: ReadingProfile(
                        ImmersiveReadingValidator.newProfileId(), app.getString(R.string.studio_default_name), main
                    )
                    previous.settings.activeProfile() == storage.settings.activeProfile() -> previous.draft
                    else -> null
                }
                val next = draft ?: storage.settings.activeProfile()
                val changeSample = previous.previewText == sampleFor(previous.editingProfile) &&
                    previous.editingProfile?.mode != next?.mode
                if (previous.editingProfile != next || changeSample) {
                    stopPreview()
                }
                val profileChanged = previous.editingProfile != next || changeSample
                _uiState.update { it.copy(
                    loading = false, storage = storage, draft = draft,
                    analysis = it.analysis.takeIf { _ -> !profileChanged },
                    initialDraft = if (empty) previous.initialDraft ?: draft else null,
                    previewText = if (it.loading || changeSample) sampleFor(next) else it.previewText,
                    previewEditing = if (profileChanged) false else it.previewEditing,
                ) }
                // 缓存预热路径已经按该快照组合过首帧；运行期校验留到页面转场结束、
                // 生命周期 RESUMED 后由 refreshRuntimeCheck 触发，避免在切换动画中重组。
                val skipInitialCheck = firstEmission && primedFromCache && previous.storage == storage
                firstEmission = false
                if (!skipInitialCheck) scheduleRuntimeCheck(storage)
            }
        }
    }

    /**
     * 页面首帧预热：复用仓储最近一次已展示的状态，并在构造期同步完成示例文本解析。
     * 这样进入页面时只需一次完整组合，不再经历「加载占位 → 整页 → 卡片 → 音色」
     * 的多轮状态替换，避免页面切换动画期间连续掉帧。
     */
    private fun buildInitialState(): ImmersiveReadingState {
        val cached = repository.cachedState()
            ?.takeIf { it.usable && it.settings.profiles.isNotEmpty() }
            ?: return ImmersiveReadingState()
        val profile = cached.settings.activeProfile()
        val sample = sampleFor(profile)
        val parsed = profile?.let { active ->
            try {
                ImmersiveReadingParser.parse(sample, active)
            } catch (e: Exception) {
                TtsLogger.e("Failed to prime reading analysis", e, logTag)
                null
            }
        }
        return ImmersiveReadingState(
            loading = false,
            storage = cached,
            analysis = parsed,
            analysisRevision = if (parsed != null) 1 else 0,
            previewText = sample,
        )
    }

    private fun sampleFor(profile: ReadingProfile?): String = app.getString(
        if (profile?.mode == ReadingMode.SCRIPT) R.string.studio_script_sample else R.string.studio_novel_sample
    )

    // ==================== 读取/加载 ====================

    fun loadVoices(providerId: String) {
        val current = _uiState.value.voices[providerId]
        if (current?.loading == true) return
        val draft = _uiState.value.draft
        val needsDefaults = _uiState.value.creating && draft?.providerId == providerId &&
            (draft.narratorVoice == null || draft.defaultRoleVoice == null)
        if (current != null && !current.failed && !needsDefaults) return
        viewModelScope.launch(Dispatchers.IO) { loadVoicesBlocking(providerId) }
    }

    private suspend fun loadVoicesBlocking(providerId: String) {
        _uiState.update {
            val current = it.voices[providerId] ?: VoiceLoadState()
            if (current.loading) return
            // 已有音色列表时静默刷新：不切换 loading，结果相同则不触发整页重组。
            if (current.voices.isNotEmpty()) return@update it
            it.copy(voices = it.voices + (providerId to current.copy(loading = true)))
        }
        val provider = TtsProviderRegistry.getProvider(providerId)
        val providerConfig = try {
            TtsProviderFactory.createConfigRepository(providerId, app)?.getConfig(providerId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TtsLogger.e("Failed to load voice preferences for $providerId", e, logTag)
            null
        }
        val voices = try {
            val repository = TtsProviderFactory.createVoiceRepository(providerId, app)
            if (provider == null || repository == null) mutableListOf()
            else repository.voicesFor(provider, providerConfig?.modelId.orEmpty())
                .filterTo(mutableListOf()) { it.voiceId.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TtsLogger.e("Failed to load voices for $providerId", e, logTag)
            mutableListOf<VoiceInfo>()
        }
        if (providerConfig is OpenAIConfig) {
            val custom = providerConfig.customVoiceId.trim()
            if (custom.isNotBlank() && voices.none { it.voiceId == custom }) {
                voices.add(
                    0,
                    VoiceInfo(
                        voiceId = custom,
                        displayName = app.getString(R.string.immersive_voice_custom_current),
                        group = provider?.name,
                    )
                )
            }
        }
        // 自动配音只改音色绑定：趁等待音色列表的间隙先按新音色重算同一份文本，
        // 以便在同一帧内替换分析结果，避免卡片先消失再出现造成视觉跳变。
        val seeded = _uiState.value.let { state ->
            val draft = state.draft ?: return@let null
            if (!state.creating || draft.providerId != providerId ||
                (draft.narratorVoice != null && draft.defaultRoleVoice != null)
            ) return@let null
            val next = Casting.seed(draft, voices, providerConfig?.voiceId)
            val text = state.previewText
            val parsed = if (next != draft && text.isNotBlank()) {
                try {
                    ImmersiveReadingParser.parse(text, next)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TtsLogger.e("Failed to parse seeded draft", e, logTag)
                    null
                }
            } else null
            SeededDraft(draft, next, text, parsed)
        }
        _uiState.update {
            val draft = it.draft
            val seed = draft != null && it.creating && draft.providerId == providerId &&
                (draft.narratorVoice == null || draft.defaultRoleVoice == null)
            val next = draft?.let { current ->
                if (seed) Casting.seed(current, voices, providerConfig?.voiceId) else current
            }
            // 首次运行初始草稿同样完成自动配音；用户加载期间的编辑不应让“还原”回到缺音色状态。
            val seededInitial = it.initialDraft?.let { base ->
                val needsSeed = it.creating && base.id == draft?.id && base.providerId == providerId &&
                    (base.narratorVoice == null || base.defaultRoleVoice == null)
                if (needsSeed) Casting.seed(base, voices, providerConfig?.voiceId) else base
            }
            val analysis = if (next == draft) {
                it.analysis
            } else if (seeded != null && seeded.draft == draft && seeded.seeded == next &&
                seeded.text == it.previewText
            ) {
                seeded.analysis
            } else {
                null
            }
            val analysisChanged = analysis != null && analysis !== it.analysis
            it.copy(
                analysis = analysis,
                analysisRevision = if (analysisChanged) it.analysisRevision + 1 else it.analysisRevision,
                initialDraft = seededInitial,
                draft = next,
                voices = it.voices + (providerId to VoiceLoadState(
                    loading = false,
                    voices = voices,
                    failed = voices.isEmpty(),
                ))
            )
        }
    }

    suspend fun validateProfile(profile: ReadingProfile): ImmersiveReadingRuntimeValidator.Result =
        withContext(Dispatchers.IO) { ImmersiveReadingRuntimeValidator.validateProfile(app, profile) }

    /** 从系统设置/其他页面返回时重新校验外部可能变化的供应商配置与音色。 */
    fun refreshRuntimeCheck() {
        scheduleRuntimeCheck(_uiState.value.storage)
        _uiState.value.editingProfile?.let { profile ->
            viewModelScope.launch(Dispatchers.IO) { loadVoicesBlocking(profile.providerId) }
        }
    }

    fun clearValidation() {
        _uiState.update { it.copy(validationIssues = emptyList()) }
    }

    fun consumeFeedback() {
        _uiState.update { it.copy(feedback = null) }
    }

    fun setPreviewText(text: String) {
        if (text != _uiState.value.previewText) {
            stopPreview()
        }
        _uiState.update {
            it.copy(
                previewText = text,
                // 文本变化后旧分析结果失效，避免把上一段文本的角色标签误当成本段结果
                analysis = if (text == it.previewText) it.analysis else null,
            )
        }
    }

    /**
     * 进入/结束试听原文编辑。编辑期间不解析，点击“完成”后再统一解析；
     * 新解析结果会递增 [ImmersiveReadingState.analysisRevision]，卡片据此重新播放入场动画。
     */
    fun setPreviewEditing(editing: Boolean) {
        if (_uiState.value.previewEditing == editing) return
        if (editing) stopPreview()
        _uiState.update { it.copy(previewEditing = editing) }
        AppActionTracker.immersiveReadingAction(
            if (editing) AppActionTracker.IMMERSIVE_ACTION_EDIT_TEXT_START
            else AppActionTracker.IMMERSIVE_ACTION_EDIT_TEXT_DONE,
        )
    }

    // ==================== 方案操作 ====================

    fun newDraft() {
        val state = _uiState.value
        if (state.busy || state.draft != null) return
        if (state.settings.profiles.size >= ImmersiveReadingLimits.MAX_PROFILES) {
            setValidation(listOf(ImmersiveReadingIssue(ImmersiveReadingIssueCode.PROFILE_COUNT_LIMIT)))
            AppActionTracker.immersiveReadingAction(
                AppActionTracker.IMMERSIVE_ACTION_NEW_PROFILE,
                AppActionTracker.RESULT_FAILED,
            )
            return
        }
        stopPreview()
        val draft = ReadingProfile(
            ImmersiveReadingValidator.newProfileId(),
            ImmersiveReadingValidator.uniqueProfileName(app.getString(R.string.studio_default_name), state.settings.profiles),
            selectedProviderId,
        )
        _uiState.update {
            it.copy(draft = draft, initialDraft = null, analysis = null, previewEditing = false,
                previewText = if (it.previewText == sampleFor(it.editingProfile)) sampleFor(draft) else it.previewText)
        }
        AppActionTracker.immersiveReadingAction(
            AppActionTracker.IMMERSIVE_ACTION_NEW_PROFILE,
            mode = modeKey(draft.mode),
        )
    }

    fun setDraftName(name: String) {
        val draft = _uiState.value.draft ?: return
        if (_uiState.value.creating) updateProfilePart(draft.id) { it.copy(name = name) }
    }

    fun setDraftProvider(providerId: String) {
        val state = _uiState.value
        val draft = state.draft ?: return
        if (!state.creating || providerId == draft.providerId) return
        stopVoicePreview()
        updateProfilePart(draft.id) {
            it.copy(
                providerId = providerId, narratorVoice = null, defaultRoleVoice = null, responseVoice = null,
                roles = it.roles.map { role -> role.copy(voice = null) },
            )
        }
    }

    /** 首次开启同时保存与启用；校验失败时两个操作都不生效。关闭不丢弃草稿。 */
    fun setEnabled(enabled: Boolean) {
        if (enabled) {
            persistProfile(enable = true, action = AppActionTracker.IMMERSIVE_ACTION_ENABLE)
        } else launchMutation {
            val result = repository.update { it.copy(enabled = false) }
            val success = handleUpdateResult(result)
            if (success) stopPreview()
            AppActionTracker.immersiveReadingAction(
                AppActionTracker.IMMERSIVE_ACTION_DISABLE,
                if (success) AppActionTracker.RESULT_SUCCESS else AppActionTracker.RESULT_FAILED,
            )
        }
    }

    fun setActiveProfile(profileId: ProfileId) {
        launchMutation {
            fun failSwitch(issues: List<ImmersiveReadingIssue>) {
                setValidation(issues)
                AppActionTracker.immersiveReadingAction(
                    AppActionTracker.IMMERSIVE_ACTION_SWITCH_PROFILE,
                    AppActionTracker.RESULT_FAILED,
                )
            }
            val current = _uiState.value.settings
            val target = current.profiles.firstOrNull { it.id == profileId }
                ?: return@launchMutation
            if (current.enabled) {
                val static = ImmersiveReadingValidator.validateProfile(target, current.profiles)
                if (static.isNotEmpty()) {
                    failSwitch(static)
                    return@launchMutation
                }
                val runtime = validateProfile(target)
                if (!runtime.ok) {
                    failSwitch(runtime.issues)
                    return@launchMutation
                }
            }
            val result = repository.update { it.copy(activeProfileId = profileId) }
            val success = handleUpdateResult(result)
            AppActionTracker.immersiveReadingAction(
                AppActionTracker.IMMERSIVE_ACTION_SWITCH_PROFILE,
                if (success) AppActionTracker.RESULT_SUCCESS else AppActionTracker.RESULT_FAILED,
            )
        }
    }

    fun saveDraft() = persistProfile(enable = false, action = AppActionTracker.IMMERSIVE_ACTION_SAVE_PROFILE)

    private fun persistProfile(enable: Boolean, action: String) {
        launchMutation {
            val state = _uiState.value
            val draft = state.editingProfile?.let { it.copy(name = it.name.trim()) } ?: return@launchMutation
            val mode = modeKey(draft.mode)
            val enabled = enable || state.settings.enabled
            val original = state.settings.activeProfile()
            val profiles = state.settings.profiles.filterNot { it.id == draft.id } + draft
            val issues = ImmersiveReadingValidator.validateProfile(draft, profiles)
            if (issues.isNotEmpty()) {
                setValidation(issues)
                AppActionTracker.immersiveReadingAction(action, AppActionTracker.RESULT_FAILED, mode = mode)
                return@launchMutation
            }
            if (enabled) {
                val runtime = validateProfile(draft)
                if (!runtime.ok) {
                    setValidation(runtime.issues)
                    AppActionTracker.immersiveReadingAction(action, AppActionTracker.RESULT_FAILED, mode = mode)
                    return@launchMutation
                }
            }
            val result = repository.update { current ->
                check(current.activeProfile() == original && current.enabled == state.settings.enabled)
                if (state.creating) {
                    check(current.profiles == state.settings.profiles)
                    current.copy(enabled = enabled, activeProfileId = draft.id, profiles = current.profiles + draft)
                } else {
                    current.copy(enabled = enabled, profiles = current.profiles.map { if (it.id == draft.id) draft else it })
                }
            }
            val success = handleUpdateResult(result)
            if (result is ImmersiveReadingUpdateResult.Success) {
                _uiState.update { it.copy(storage = ImmersiveReadingStorageState(result.settings), draft = null, initialDraft = null) }
                showMessage(app.getString(if (enable) R.string.immersive_enabled_message else R.string.studio_saved), false)
            }
            AppActionTracker.immersiveReadingAction(
                action,
                if (success) AppActionTracker.RESULT_SUCCESS else AppActionTracker.RESULT_FAILED,
                mode = mode,
            )
        }
    }

    fun discardChanges() {
        stopPreview()
        _uiState.update {
            val sample = it.previewText == sampleFor(it.editingProfile)
            // 首次运行尚无已保存方案时，“还原”回到自动生成的初始草稿，而不是让页面失去编辑对象。
            val restored = if (it.settings.activeProfile() == null) it.initialDraft ?: it.draft else null
            it.copy(
                draft = restored,
                initialDraft = it.initialDraft,
                analysis = null,
                previewEditing = false,
                previewText = if (sample) sampleFor(restored ?: it.settings.activeProfile()) else it.previewText,
            )
        }
        AppActionTracker.immersiveReadingAction(AppActionTracker.IMMERSIVE_ACTION_DISCARD_CHANGES)
    }

    fun setMode(mode: ReadingMode) {
        val profile = _uiState.value.editingProfile ?: return
        if (profile.mode == mode) return
        val usingSample = _uiState.value.previewText == sampleFor(profile)
        val applied = updateProfilePart(profile.id) { it.copy(mode = mode) }
        if (applied) {
            AppActionTracker.immersiveReadingAction(
                AppActionTracker.IMMERSIVE_ACTION_CHANGE_MODE,
                mode = modeKey(mode),
            )
        }
        if (usingSample) setPreviewText(sampleFor(_uiState.value.editingProfile))
    }

    fun assignSpeakers(names: List<String>) {
        val state = _uiState.value
        val profile = state.editingProfile ?: return
        val catalog = state.voices[profile.providerId]?.voices.orEmpty()
        val applied = updateProfilePart(profile.id) { Casting.assign(it, names, Casting.voicePool(it, catalog)) }
        if (applied) {
            AppActionTracker.immersiveReadingAction(AppActionTracker.IMMERSIVE_ACTION_ASSIGN_SPEAKERS)
        }
    }

    fun renameProfile(profileId: ProfileId, newName: String) {
        launchMutation {
            fun failRename(issues: List<ImmersiveReadingIssue>) {
                setValidation(issues)
                AppActionTracker.immersiveReadingAction(
                    AppActionTracker.IMMERSIVE_ACTION_RENAME_PROFILE,
                    AppActionTracker.RESULT_FAILED,
                )
            }
            val current = _uiState.value.settings
            val normalized = ImmersiveReadingValidator.normalizeForMatch(newName)
            if (normalized.isBlank()) {
                failRename(listOf(ImmersiveReadingIssue(ImmersiveReadingIssueCode.PROFILE_NAME_EMPTY, profileId)))
                return@launchMutation
            }
            if (ImmersiveReadingValidator.codepointCount(newName.trim()) > ImmersiveReadingLimits.MAX_NAME_CODE_POINTS) {
                failRename(listOf(ImmersiveReadingIssue(ImmersiveReadingIssueCode.PROFILE_NAME_TOO_LONG, profileId)))
                return@launchMutation
            }
            if (current.profiles.any {
                    it.id != profileId &&
                        ImmersiveReadingValidator.normalizeForMatch(it.name) == normalized
                }
            ) {
                failRename(listOf(ImmersiveReadingIssue(ImmersiveReadingIssueCode.PROFILE_NAME_DUPLICATE, profileId)))
                return@launchMutation
            }
            val result = repository.update { settings ->
                settings.copy(profiles = settings.profiles.map {
                    if (it.id == profileId) it.copy(name = newName.trim()) else it
                })
            }
            val success = handleUpdateResult(result)
            AppActionTracker.immersiveReadingAction(
                AppActionTracker.IMMERSIVE_ACTION_RENAME_PROFILE,
                if (success) AppActionTracker.RESULT_SUCCESS else AppActionTracker.RESULT_FAILED,
            )
        }
    }

    fun copyProfile(source: ReadingProfile, newName: String, newProviderId: String) {
        launchMutation {
            val current = _uiState.value.settings
            if (current.profiles.size >= ImmersiveReadingLimits.MAX_PROFILES) {
                setValidation(listOf(ImmersiveReadingIssue(ImmersiveReadingIssueCode.PROFILE_COUNT_LIMIT)))
                AppActionTracker.immersiveReadingAction(
                    AppActionTracker.IMMERSIVE_ACTION_COPY_PROFILE,
                    AppActionTracker.RESULT_FAILED,
                    mode = modeKey(source.mode),
                )
                return@launchMutation
            }
            val providerChanged = source.providerId != newProviderId
            val name = ImmersiveReadingValidator.uniqueProfileName(
                newName.ifBlank { app.getString(R.string.immersive_copy_default_name, source.name) },
                current.profiles,
            )
            val copy = source.copy(
                id = ImmersiveReadingValidator.newProfileId(),
                name = name,
                providerId = newProviderId,
                narratorVoice = if (providerChanged) null else source.narratorVoice,
                responseVoice = if (providerChanged) null else source.responseVoice,
                defaultRoleVoice = if (providerChanged) null else source.defaultRoleVoice,
                roles = source.roles.map {
                    it.copy(
                        id = ImmersiveReadingValidator.newRoleId(),
                        voice = if (providerChanged) null else it.voice,
                    )
                },
            )
            if (providerChanged) {
                // 旧供应商的音色无法复用。先在新建草稿中完成配音，避免保存无法启用的半成品。
                stopPreview()
                stopVoicePreview()
                _uiState.update { it.copy(draft = copy, initialDraft = null, analysis = null, previewEditing = false) }
                AppActionTracker.immersiveReadingAction(
                    AppActionTracker.IMMERSIVE_ACTION_COPY_PROFILE,
                    mode = modeKey(copy.mode),
                )
                return@launchMutation
            }
            val result = repository.update {
                it.copy(profiles = it.profiles + copy)
            }
            val success = handleUpdateResult(result)
            if (success) {
                showMessage(app.getString(R.string.immersive_profile_copied), error = false)
            }
            AppActionTracker.immersiveReadingAction(
                AppActionTracker.IMMERSIVE_ACTION_COPY_PROFILE,
                if (success) AppActionTracker.RESULT_SUCCESS else AppActionTracker.RESULT_FAILED,
                mode = modeKey(copy.mode),
            )
        }
    }

    fun deleteProfile(profileId: ProfileId) {
        launchMutation {
            val result = repository.update { settings ->
                val isActive = settings.activeProfileId == profileId
                settings.copy(
                    profiles = settings.profiles.filterNot { it.id == profileId },
                    activeProfileId = if (isActive) null else settings.activeProfileId,
                    enabled = if (isActive) false else settings.enabled,
                )
            }
            val success = handleUpdateResult(result)
            if (success) {
                stopPreview()
                showMessage(app.getString(R.string.immersive_profile_deleted), error = false)
            }
            AppActionTracker.immersiveReadingAction(
                AppActionTracker.IMMERSIVE_ACTION_DELETE_PROFILE,
                if (success) AppActionTracker.RESULT_SUCCESS else AppActionTracker.RESULT_FAILED,
            )
        }
    }

    fun updateNarratorVoice(profileId: ProfileId, voiceId: String) {
        val applied = updateProfilePart(profileId) { it.copy(narratorVoice = VoiceRef(voiceId)) }
        if (applied) {
            AppActionTracker.immersiveReadingAction(
                AppActionTracker.IMMERSIVE_ACTION_CHANGE_VOICE,
                layer = AppActionTracker.IMMERSIVE_LAYER_NARRATOR,
            )
        }
    }

    fun updateResponseVoice(profileId: ProfileId, voiceId: String) {
        val applied = updateProfilePart(profileId) { it.copy(responseVoice = VoiceRef(voiceId)) }
        if (applied) {
            AppActionTracker.immersiveReadingAction(
                AppActionTracker.IMMERSIVE_ACTION_CHANGE_VOICE,
                layer = AppActionTracker.IMMERSIVE_LAYER_RESPONSE,
            )
        }
    }

    fun updateDefaultRoleVoice(profileId: ProfileId, voiceId: String) {
        val applied = updateProfilePart(profileId) { it.copy(defaultRoleVoice = VoiceRef(voiceId)) }
        if (applied) {
            AppActionTracker.immersiveReadingAction(
                AppActionTracker.IMMERSIVE_ACTION_CHANGE_VOICE,
                layer = AppActionTracker.IMMERSIVE_LAYER_DIALOGUE,
            )
        }
    }

    fun upsertRole(profileId: ProfileId, role: Role) {
        val applied = updateProfilePart(profileId) { profile ->
            val exists = profile.roles.any { it.id == role.id }
            profile.copy(
                roles = if (exists) {
                    profile.roles.map { if (it.id == role.id) role else it }
                } else {
                    profile.roles + role
                }
            )
        }
        if (applied) {
            AppActionTracker.immersiveReadingAction(AppActionTracker.IMMERSIVE_ACTION_SAVE_ROLE)
        }
    }

    fun deleteRole(profileId: ProfileId, roleId: RoleId) {
        val applied = updateProfilePart(profileId) { profile ->
            profile.copy(roles = profile.roles.filterNot { it.id == roleId })
        }
        if (applied) {
            AppActionTracker.immersiveReadingAction(AppActionTracker.IMMERSIVE_ACTION_DELETE_ROLE)
        }
    }

    fun updateDelimiters(profileId: ProfileId, delimiters: List<DelimiterPair>) {
        val applied = updateProfilePart(profileId) { it.copy(delimiters = delimiters) }
        if (applied) {
            AppActionTracker.immersiveReadingAction(AppActionTracker.IMMERSIVE_ACTION_UPDATE_DELIMITERS)
        }
    }

    private fun updateProfilePart(
        profileId: ProfileId,
        transform: (ReadingProfile) -> ReadingProfile,
    ): Boolean {
        val state = _uiState.value
        val profile = state.editingProfile ?: return false
        if (state.busy || profile.id != profileId) return false
        val candidate = transform(profile)
        if (candidate == profile) return false
        stopPreview()
        val changed = candidate != state.settings.activeProfile()
        _uiState.update { it.copy(draft = candidate.takeIf { changed }, analysis = null) }
        return true
    }

    fun resetCorruptedSettings() {
        launchMutation {
            when (val result = repository.reset()) {
                is ImmersiveReadingUpdateResult.Success -> {
                    stopPreview()
                    showMessage(app.getString(R.string.immersive_reset_done), error = false)
                    AppActionTracker.immersiveReadingAction(AppActionTracker.IMMERSIVE_ACTION_RESET_STORAGE)
                }
                is ImmersiveReadingUpdateResult.Failure -> {
                    showMessage(app.getString(R.string.immersive_save_failed), error = true)
                    AppActionTracker.immersiveReadingAction(
                        AppActionTracker.IMMERSIVE_ACTION_RESET_STORAGE,
                        AppActionTracker.RESULT_FAILED,
                    )
                }
            }
        }
    }

    // ==================== 分析/试听 ====================

    private suspend fun observeReading() {
        uiState.map { it.pendingReading }
            .distinctUntilChanged()
            .collectLatest { pending ->
                val (profile, text) = pending ?: return@collectLatest
                try {
                    // 解析只在非编辑态发起：进入页面时示例立即解析；编辑中等待“完成”，
                    // 避免边输入边重组卡片，也确保完成时必定以新内容重播入场动画。
                    val parsed = withContext(Dispatchers.Default) {
                        ImmersiveReadingParser.parse(text, profile)
                    }
                    _uiState.update {
                        if (it.previewText == text && it.editingProfile == profile &&
                            !it.previewEditing && it.analysis == null
                        ) {
                            it.copy(analysis = parsed, analysisRevision = it.analysisRevision + 1)
                        } else it
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TtsLogger.e("ImmersiveReading analysis failed: ${e.javaClass.simpleName}", e, logTag)
                    showMessage(app.getString(R.string.studio_analysis_failed), error = true)
                }
            }
    }

    fun playPreview(segment: AnalyzedSegment? = null) {
        stopVoicePreview()
        val state = _uiState.value
        val profile = state.editingProfile
        val kind = if (segment == null) AppActionTracker.IMMERSIVE_PREVIEW_FULL else AppActionTracker.IMMERSIVE_PREVIEW_SEGMENT
        if (profile == null) {
            AppActionTracker.immersiveReadingPreviewClick(kind, null, AppActionTracker.IMMERSIVE_OUTCOME_BLOCKED)
            showMessage(app.getString(R.string.immersive_preview_need_profile), error = true)
            return
        }
        val reading = state.analysis?.takeIf { it.profileId == profile.id }
        if (reading == null || (segment != null && segment !in reading.plan.analysis)) {
            AppActionTracker.immersiveReadingPreviewClick(
                kind, profile.providerId, AppActionTracker.IMMERSIVE_OUTCOME_BLOCKED,
            )
            return
        }
        val plan = if (segment == null) reading.plan else SpeechPlanBuilder.excerpt(reading.plan, segment)
        stopPreview()
        _uiState.update { it.copy(previewPlaying = true, previewSegmentStart = segment?.start) }
        AppActionTracker.immersiveReadingPreviewClick(
            kind, profile.providerId, AppActionTracker.OUTCOME_STARTED,
        )
        previewPreparation = viewModelScope.launch {
            val config = loadPreviewConfig(profile.providerId)
            if (config == null) {
                stopPreview()
                return@launch
            }
            // loadPreviewConfig 返回与建播放器之间取消可能刚到达：协作式取消须显式检查，
            // 否则 stopPreview 已执行却仍会创建播放器并开始合成
            ensureActive()
            val player = previewPlayer ?: ImmersiveReadingPreviewPlayer().also { created ->
                created.setStateListener { stateCode, message ->
                    _uiState.update {
                        it.copy(
                            previewPlaying = stateCode == ImmersiveReadingPreviewPlayer.STATE_PLAYING,
                            previewSegmentStart = it.previewSegmentStart.takeIf { stateCode == ImmersiveReadingPreviewPlayer.STATE_PLAYING },
                            feedback = message?.let { FeedbackMessage(it, FeedbackTone.ERROR) } ?: it.feedback,
                        )
                    }
                }
                previewPlayer = created
            }
            player.speak(profile, config, plan, onInvalidProfile = ::setValidation)
        }
    }

    private suspend fun loadPreviewConfig(providerId: String): BaseProviderConfig? {
        val config = try {
            withContext(Dispatchers.IO) {
                TtsProviderFactory.createConfigRepository(providerId, app)?.getConfig(providerId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TtsLogger.e("Preview config unavailable", e, logTag)
            null
        }
        if (config == null) {
            showMessage(app.getString(R.string.immersive_preview_provider_unavailable), error = true)
        }
        return config
    }

    fun stopPreview() {
        previewPreparation?.cancel()
        previewPlayer?.stop()
        _uiState.update { it.copy(previewPlaying = false, previewSegmentStart = null) }
    }

    fun stopVoicePreview() {
        voicePreparation?.cancel()
        val previous = voicePreviewPlayer
        voicePreviewPlayer = null
        previous?.release()
        _uiState.update { it.copy(voicePreviewPlayingId = null) }
    }

    fun toggleVoicePreview(providerId: String, voiceId: String) {
        stopPreview()
        val toggleOff = _uiState.value.voicePreviewPlayingId == voiceId
        stopVoicePreview()
        if (toggleOff) return
        val sample = app.resources.getStringArray(R.array.demo_texts).firstOrNull()
        if (sample == null) {
            AppActionTracker.immersiveReadingPreviewClick(
                AppActionTracker.IMMERSIVE_PREVIEW_VOICE,
                providerId,
                AppActionTracker.IMMERSIVE_OUTCOME_BLOCKED,
            )
            return
        }
        _uiState.update { it.copy(voicePreviewPlayingId = voiceId) }
        AppActionTracker.immersiveReadingPreviewClick(
            AppActionTracker.IMMERSIVE_PREVIEW_VOICE,
            providerId,
            AppActionTracker.OUTCOME_STARTED,
        )
        voicePreparation = viewModelScope.launch {
            val config = loadPreviewConfig(providerId)
            if (config == null) {
                stopVoicePreview()
                return@launch
            }
            ensureActive()
            val player = TtsPreviewPlayer(providerId)
            voicePreviewPlayer = player
            player.setStateListener { state, _ ->
                viewModelScope.launch notify@{
                    if (voicePreviewPlayer !== player) return@notify
                    _uiState.update {
                        it.copy(voicePreviewPlayingId = if (state == TtsPreviewPlayer.STATE_PLAYING) voiceId else null)
                    }
                    if (state == TtsPreviewPlayer.STATE_ERROR) {
                        showMessage(app.getString(R.string.immersive_voice_preview_failed), error = true)
                    }
                }
            }
            player.speak(sample, config, SynthesisParams(language = "Auto", voiceOverride = voiceId))
        }
    }

    // ==================== 内部 ====================

    private fun launchMutation(block: suspend () -> Unit) {
        viewModelScope.launch {
            if (_uiState.value.busy) return@launch
            _uiState.update { it.copy(busy = true) }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TtsLogger.e("ImmersiveReading mutation failed: ${e.javaClass.simpleName}", e, logTag)
                showMessage(app.getString(R.string.immersive_save_failed), error = true)
            } finally {
                _uiState.update { it.copy(busy = false) }
            }
        }
    }

    private fun scheduleRuntimeCheck(storage: ImmersiveReadingStorageState) {
        val active = storage.settings.activeProfile()
        val generation = runtimeGeneration.incrementAndGet()
        runtimeJob?.cancel()
        if (active == null || storage.failure != null) {
            _uiState.update { it.copy(runtimeProfileId = null, runtimeCheck = null) }
            return
        }
        runtimeJob = viewModelScope.launch(Dispatchers.IO) {
            val result = ImmersiveReadingRuntimeValidator.validateProfile(app, active)
            if (generation == runtimeGeneration.get()) {
                _uiState.update {
                    it.copy(runtimeProfileId = active.id, runtimeCheck = result)
                }
            }
        }
    }

    private fun handleUpdateResult(result: ImmersiveReadingUpdateResult): Boolean =
        when (result) {
            is ImmersiveReadingUpdateResult.Success -> {
                // 保存后的运行期校验由仓库流触发，避免重复创建供应商实例。
                _uiState.update { it.copy(validationIssues = emptyList()) }
                true
            }
            is ImmersiveReadingUpdateResult.Failure -> {
                showMessage(app.getString(R.string.immersive_save_failed), error = true)
                false
            }
        }

    private fun modeKey(mode: ReadingMode): String =
        if (mode == ReadingMode.SCRIPT) AppActionTracker.IMMERSIVE_MODE_SCRIPT
        else AppActionTracker.IMMERSIVE_MODE_NOVEL

    private fun setValidation(issues: List<ImmersiveReadingIssue>) {
        _uiState.update { it.copy(validationIssues = issues) }
    }

    private fun showMessage(message: String, error: Boolean) {
        _uiState.update {
            it.copy(feedback = FeedbackMessage(message, if (error) FeedbackTone.ERROR else FeedbackTone.NEUTRAL))
        }
    }

    override fun onCleared() {
        runtimeJob?.cancel()
        previewPlayer?.release()
        previewPlayer = null
        voicePreviewPlayer?.release()
        voicePreviewPlayer = null
    }
}
