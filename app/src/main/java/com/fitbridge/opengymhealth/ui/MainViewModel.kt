package com.fitbridge.opengymhealth.ui

import android.app.Application
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fitbridge.opengymhealth.BuildConfig
import com.fitbridge.opengymhealth.androiddata.AppUpdateManager
import com.fitbridge.opengymhealth.androiddata.CloudSyncClient
import com.fitbridge.opengymhealth.androiddata.GeminiClient
import com.fitbridge.opengymhealth.androiddata.HealthConnectAvailability
import com.fitbridge.opengymhealth.androiddata.HealthConnectRepository
import com.fitbridge.opengymhealth.androiddata.OpenGymStorageRepository
import com.fitbridge.opengymhealth.androiddata.SettingsStore
import com.fitbridge.opengymhealth.data.AppReleaseInfo
import com.fitbridge.opengymhealth.data.DemoDataFactory
import com.fitbridge.opengymhealth.data.ExerciseCatalog
import com.fitbridge.opengymhealth.data.FusionEngine
import com.fitbridge.opengymhealth.data.PromptBuilder
import com.fitbridge.opengymhealth.model.AnalysisPreset
import com.fitbridge.opengymhealth.model.AppSettings
import com.fitbridge.opengymhealth.model.FusionReport
import com.fitbridge.opengymhealth.model.HealthConnectSnapshot
import com.fitbridge.opengymhealth.model.OpenGymDataset
import com.fitbridge.opengymhealth.model.SavedAiReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.roundToInt

data class MainUiState(
    val settings: AppSettings = AppSettings(),
    val rangeDays: Int = 14,
    val hcAvailability: HealthConnectAvailability = HealthConnectAvailability.UNAVAILABLE,
    val grantedPermissions: Set<String> = emptySet(),
    val requestedPermissions: Set<String> = HealthConnectRepository.CORE_PERMISSIONS,
    val isLoadingHc: Boolean = false,
    val isLoadingOpenGym: Boolean = false,
    val openGymDataset: OpenGymDataset = OpenGymDataset(),
    val hcSnapshot: HealthConnectSnapshot = HealthConnectSnapshot(),
    val fusionReport: FusionReport? = null,
    val selectedPreset: AnalysisPreset = AnalysisPreset.PERIOD_OVERVIEW,
    val customQuestion: String = "",
    val builtPromptPreview: PromptBuilder.BuiltPrompt? = null,
    val isAnalyzingGemini: Boolean = false,
    val activeReportMarkdown: String = "",
    val savedReports: List<SavedAiReport> = emptyList(),
    val availableModels: List<String> = listOf(
        "gemini-4-hydrogen",
        "gemini-4-neon",
        "gemini-4-carbon",
        "gemini-3.5-flash-lite",
        "gemini-2.5-flash"
    ),
    val isFetchingModels: Boolean = false,
    val isSyncingCloud: Boolean = false,
    val lastSyncSummary: String = "",
    val isRunningDiagnostic: Boolean = false,
    val diagnosticDumpText: String = "",
    val availableUpdate: AppReleaseInfo? = null,
    val showUpdateDialog: Boolean = false,
    val isCheckingUpdate: Boolean = false,
    val updateStatusText: String = "",
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadProgress: Float = 0f,
    val updateDownloadedBytes: Long = 0L,
    val updateTotalBytes: Long = 0L,
    val downloadedApkPath: String? = null,
    val needsInstallPermission: Boolean = false,
    val statusBanner: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsStore = SettingsStore(application)
    private val hcRepo = HealthConnectRepository(application)
    private val geminiClient = GeminiClient()
    private val cloudSyncClient = CloudSyncClient()
    private val updateManager = AppUpdateManager(application)
    private lateinit var ogRepo: OpenGymStorageRepository
    private var lastAutoSyncAtMs: Long = 0L
    private var updateDownloadJob: Job? = null

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val catalog = withContext(Dispatchers.IO) {
                runCatching {
                    application.assets.open("opengym_exercises.json").use { ExerciseCatalog.fromStream(it) }
                }.getOrElse { ExerciseCatalog.empty() }
            }
            ogRepo = OpenGymStorageRepository(application, catalog)

            val savedSettings = settingsStore.loadSettings()
            val savedReports = withContext(Dispatchers.IO) { settingsStore.loadReports() }
            val availability = hcRepo.checkAvailability()
            val requestedPerms = if (availability == HealthConnectAvailability.AVAILABLE) {
                runCatching {
                    hcRepo.buildRequestedPermissions(HealthConnectClient.getOrCreate(application))
                }.getOrDefault(HealthConnectRepository.CORE_PERMISSIONS)
            } else {
                HealthConnectRepository.CORE_PERMISSIONS
            }
            val granted = hcRepo.getGrantedPermissions()

            _uiState.update {
                it.copy(
                    settings = savedSettings,
                    hcAvailability = availability,
                    requestedPermissions = requestedPerms,
                    grantedPermissions = granted,
                    savedReports = savedReports,
                    activeReportMarkdown = savedReports.firstOrNull()?.markdownContent.orEmpty()
                )
            }

            if (savedSettings.demoMode) {
                applyDemoData()
            } else {
                if (savedSettings.openGymFolderUri.isNotBlank()) {
                    reloadOpenGymFolder(silent = true)
                } else {
                    val cached = ogRepo.loadCachedDataset()
                    if (cached != null) {
                        _uiState.update { it.copy(openGymDataset = cached) }
                    }
                }
                if (availability == HealthConnectAvailability.AVAILABLE && granted.isNotEmpty()) {
                    refreshHealthConnect()
                } else {
                    recomputeFusion()
                }
            }

            if (savedSettings.autoCheckUpdates &&
                System.currentTimeMillis() - settingsStore.getLastUpdateCheckMs() >= 6 * 3_600_000L
            ) {
                checkForUpdates(manual = false)
            }
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun setRangeDays(days: Int) {
        _uiState.update { it.copy(rangeDays = days) }
        if (_uiState.value.settings.demoMode) {
            recomputeFusion()
        } else {
            refreshHealthConnect()
        }
    }

    fun setDemoMode(enabled: Boolean) {
        val updated = _uiState.value.settings.copy(demoMode = enabled)
        settingsStore.saveSettings(updated)
        _uiState.update { it.copy(settings = updated) }
        if (enabled) {
            applyDemoData()
        } else {
            viewModelScope.launch {
                val cached = if (::ogRepo.isInitialized) ogRepo.loadCachedDataset() else null
                _uiState.update {
                    it.copy(
                        openGymDataset = cached ?: OpenGymDataset(),
                        hcSnapshot = HealthConnectSnapshot()
                    )
                }
                if (updated.openGymFolderUri.isNotBlank()) reloadOpenGymFolder(silent = true)
                refreshHealthConnect()
            }
        }
    }

    private fun applyDemoData() {
        val (og, hc) = DemoDataFactory.createDemoPair()
        _uiState.update {
            it.copy(
                openGymDataset = og,
                hcSnapshot = hc,
                statusBanner = "已加载 14 天模拟数据（含 OPPO Watch S 心率/睡眠 + openGym 推拉腿）"
            )
        }
        recomputeFusion()
    }

    fun onPermissionsResult(granted: Set<String>) {
        _uiState.update {
            it.copy(
                grantedPermissions = granted,
                statusBanner = if (granted.isEmpty()) "未授予 Health Connect 权限，请在系统设置中勾选" else "已授予 ${granted.size} 项 Health Connect 权限，正在同步..."
            )
        }
        if (granted.isNotEmpty()) {
            if (_uiState.value.settings.demoMode) setDemoMode(false)
            refreshHealthConnect()
        }
    }

    fun refreshHealthConnect() {
        _uiState.update { it.copy(isLoadingHc = true) }
        viewModelScope.launch {
            val availability = hcRepo.checkAvailability()
            val granted = hcRepo.getGrantedPermissions()
            _uiState.update {
                it.copy(
                    hcAvailability = availability,
                    grantedPermissions = granted
                )
            }
            if (availability != HealthConnectAvailability.AVAILABLE) {
                _uiState.update {
                    it.copy(
                        isLoadingHc = false,
                        statusBanner = "Health Connect 当前不可用，请确认系统版本或更新 Health Connect"
                    )
                }
                recomputeFusion()
                return@launch
            }
            val snapshot = hcRepo.fetchSnapshot(_uiState.value.rangeDays)
            _uiState.update {
                it.copy(
                    isLoadingHc = false,
                    hcSnapshot = snapshot,
                    grantedPermissions = snapshot.grantedPermissionNames
                )
            }
            recomputeFusion()
            maybeAutoSyncToCloud()
        }
    }

    fun onOpenGymFolderPicked(uri: Uri) {
        viewModelScope.launch {
            val label = ogRepo.persistTreePermission(uri)
            val updated = _uiState.value.settings.copy(
                openGymFolderUri = uri.toString(),
                openGymFolderLabel = label,
                demoMode = false
            )
            settingsStore.saveSettings(updated)
            _uiState.update { it.copy(settings = updated) }
            reloadOpenGymFolder(silent = false)
        }
    }

    fun reloadOpenGymFolder(silent: Boolean = false) {
        val folderUri = _uiState.value.settings.openGymFolderUri
        if (folderUri.isBlank()) {
            if (!silent) _uiState.update { it.copy(statusBanner = "尚未绑定 openGym 自动备份文件夹") }
            return
        }
        _uiState.update { it.copy(isLoadingOpenGym = true) }
        viewModelScope.launch {
            val res = ogRepo.loadFromFolder(folderUri)
            res.onSuccess { ds ->
                _uiState.update {
                    it.copy(
                        isLoadingOpenGym = false,
                        openGymDataset = ds,
                        statusBanner = if (silent) null else "已读取 ${ds.sourceLabel}（共 ${ds.workouts.size} 次训练）"
                    )
                }
                recomputeFusion()
                maybeAutoSyncToCloud()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingOpenGym = false,
                        statusBanner = "读取 openGym 文件夹失败：${err.message}"
                    )
                }
            }
        }
    }

    fun onOpenGymFilePicked(uri: Uri) {
        viewModelScope.launch {
            val label = ogRepo.persistFilePermission(uri)
            _uiState.update { it.copy(isLoadingOpenGym = true) }
            val res = ogRepo.loadFromFile(uri)
            res.onSuccess { ds ->
                val updated = _uiState.value.settings.copy(
                    openGymFileUri = uri.toString(),
                    openGymFileLabel = label,
                    demoMode = false
                )
                settingsStore.saveSettings(updated)
                _uiState.update {
                    it.copy(
                        settings = updated,
                        isLoadingOpenGym = false,
                        openGymDataset = ds,
                        statusBanner = "已导入 $label（共 ${ds.workouts.size} 次训练）"
                    )
                }
                recomputeFusion()
                maybeAutoSyncToCloud()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoadingOpenGym = false,
                        statusBanner = "导入文件失败：${err.message}"
                    )
                }
            }
        }
    }

    fun refreshAll() {
        if (_uiState.value.settings.demoMode) {
            applyDemoData()
            return
        }
        if (_uiState.value.settings.openGymFolderUri.isNotBlank()) {
            reloadOpenGymFolder(silent = true)
        }
        refreshHealthConnect()
    }

    fun selectPreset(preset: AnalysisPreset) {
        _uiState.update { it.copy(selectedPreset = preset) }
        rebuildPromptPreview()
    }

    fun updateCustomQuestion(q: String) {
        _uiState.update { it.copy(customQuestion = q) }
        rebuildPromptPreview()
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val next = transform(_uiState.value.settings)
        settingsStore.saveSettings(next)
        _uiState.update { it.copy(settings = next) }
        recomputeFusion()
    }

    fun testAndFetchModels() {
        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingModels = true) }
            val res = geminiClient.listAvailableModels(_uiState.value.settings)
            res.onSuccess { models ->
                val merged = (models + listOf("gemini-4-hydrogen", "gemini-4-neon", "gemini-4-carbon")).distinct()
                _uiState.update {
                    it.copy(
                        isFetchingModels = false,
                        availableModels = merged,
                        statusBanner = "连接成功，已获取 ${models.size} 个可用 Gemini 模型"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isFetchingModels = false,
                        statusBanner = "拉取模型失败：${err.message}"
                    )
                }
            }
        }
    }

    fun runGeminiAnalysis() {
        val state = _uiState.value
        val prompt = state.builtPromptPreview ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzingGemini = true) }
            val res = geminiClient.generateAnalysis(
                settings = state.settings,
                systemInstruction = prompt.systemInstruction,
                userPrompt = prompt.userPrompt
            )
            res.onSuccess { markdown ->
                val saved = SavedAiReport(
                    id = UUID.randomUUID().toString(),
                    createdAtMs = System.currentTimeMillis(),
                    presetTitle = state.selectedPreset.title,
                    rangeDays = state.rangeDays,
                    model = state.settings.model,
                    customQuestion = state.customQuestion,
                    markdownContent = markdown
                )
                val nextReports = (listOf(saved) + state.savedReports).take(30)
                withContext(Dispatchers.IO) { settingsStore.saveReports(nextReports) }
                _uiState.update {
                    it.copy(
                        isAnalyzingGemini = false,
                        activeReportMarkdown = markdown,
                        savedReports = nextReports,
                        statusBanner = "Gemini 分析报告已生成"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isAnalyzingGemini = false,
                        statusBanner = err.message ?: "Gemini 调用失败"
                    )
                }
            }
        }
    }

    fun loadSavedReport(report: SavedAiReport) {
        _uiState.update { it.copy(activeReportMarkdown = report.markdownContent) }
    }

    fun buildFullPromptForCopy(): String {
        val built = _uiState.value.builtPromptPreview ?: return ""
        return "${built.systemInstruction}\n\n---\n\n${built.userPrompt}"
    }

    fun runDiagnosticDump() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningDiagnostic = true) }
            val dump = hcRepo.runDiagnosticDump(days = 7, recentWorkouts = _uiState.value.openGymDataset.workouts)
            _uiState.update {
                it.copy(
                    isRunningDiagnostic = false,
                    diagnosticDumpText = dump,
                    statusBanner = "7天真机原始数据自检完成"
                )
            }
            val s = _uiState.value.settings
            if (!s.demoMode && s.syncToken.isNotBlank() && s.syncUrl.isNotBlank()) {
                syncToCloud(includeDiagnostic = true, silent = true)
            }
        }
    }

    fun testCloudSync() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingCloud = true) }
            val res = cloudSyncClient.testConnection(_uiState.value.settings)
            res.onSuccess { msg ->
                _uiState.update { it.copy(isSyncingCloud = false, lastSyncSummary = msg, statusBanner = msg) }
            }.onFailure { err ->
                _uiState.update { it.copy(isSyncingCloud = false, statusBanner = "云端连接失败：${err.message}") }
            }
        }
    }

    fun syncToCloud(includeDiagnostic: Boolean = true, silent: Boolean = false) {
        val s = _uiState.value
        if (s.settings.demoMode) {
            if (!silent) _uiState.update { it.copy(statusBanner = "演示模式下不上传云端，请先关闭演示模式") }
            return
        }
        if (s.settings.syncToken.isBlank() || s.settings.syncUrl.isBlank()) {
            if (!silent) _uiState.update { it.copy(statusBanner = "请先在「设置 → 云端自动同步」填入云同步密钥 Token") }
            return
        }
        if (s.isSyncingCloud) return
        _uiState.update { it.copy(isSyncingCloud = true) }
        viewModelScope.launch {
            try {
                val diagText = if (includeDiagnostic) {
                    _uiState.value.diagnosticDumpText.ifBlank {
                        hcRepo.runDiagnosticDump(days = 7, recentWorkouts = _uiState.value.openGymDataset.workouts)
                            .also { text -> _uiState.update { it.copy(diagnosticDumpText = text) } }
                    }
                } else {
                    _uiState.value.diagnosticDumpText
                }
                val payloadJson = buildCloudSyncPayload(_uiState.value, diagText)
                val res = cloudSyncClient.uploadSnapshot(_uiState.value.settings, payloadJson)
                res.onSuccess { r ->
                    val timeStr = Instant.now().atZone(ZoneId.systemDefault()).toLocalTime()
                        .format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                    val summary = "已同步至云端 · $timeStr (${r.bytes / 1024} KB)"
                    lastAutoSyncAtMs = System.currentTimeMillis()
                    _uiState.update {
                        it.copy(
                            isSyncingCloud = false,
                            lastSyncSummary = summary,
                            statusBanner = if (silent) null else summary
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isSyncingCloud = false,
                            lastSyncSummary = "同步失败：${err.message}",
                            statusBanner = if (silent) null else "云同步失败：${err.message}"
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isSyncingCloud = false,
                        lastSyncSummary = "同步异常：${t.message}",
                        statusBanner = if (silent) null else "云同步异常：${t.message}"
                    )
                }
            }
        }
    }

    private fun maybeAutoSyncToCloud() {
        val state = _uiState.value
        val s = state.settings
        if (s.demoMode || !s.autoSyncOnRefresh || s.syncToken.isBlank() || s.syncUrl.isBlank()) return
        if (state.isLoadingHc || state.isLoadingOpenGym || state.isSyncingCloud) return
        if (state.hcAvailability == HealthConnectAvailability.AVAILABLE &&
            state.grantedPermissions.isNotEmpty() &&
            state.hcSnapshot.fetchedAtMs == 0L
        ) return
        val now = System.currentTimeMillis()
        if (now - lastAutoSyncAtMs < 5_000L) return
        lastAutoSyncAtMs = now
        syncToCloud(includeDiagnostic = true, silent = true)
    }

    private fun buildCloudSyncPayload(state: MainUiState, diagnosticDump: String): String {
        val report = state.fusionReport
        val prompt = state.builtPromptPreview?.let { "${it.systemInstruction}\n\n---\n\n${it.userPrompt}" }.orEmpty()
        val root = JSONObject().apply {
            put("appVersion", BuildConfig.VERSION_NAME)
            put("syncedAtMs", System.currentTimeMillis())
            put("rangeDays", state.rangeDays)
            put("totalWorkouts", report?.totalWorkouts ?: 0)
            put("totalWorkingSets", report?.totalWorkingSets ?: 0)
            put("totalTonnageKg", report?.totalTonnageKg?.roundToInt() ?: 0)
            put("avgSleepMinutes", report?.avgSleepMinutes ?: JSONObject.NULL)
            put("avgRestingHr", report?.avgRestingHr ?: JSONObject.NULL)
            put("avgEstimatedSleepHr", report?.avgEstimatedSleepHr ?: JSONObject.NULL)
            put("avgHrvMs", report?.avgHrvMs ?: JSONObject.NULL)
            put("avgRespiratoryRateRpm", report?.avgRespiratoryRateRpm ?: JSONObject.NULL)
            put("avgSteps", report?.avgSteps ?: JSONObject.NULL)
            put("latestWeightKg", report?.latestWeightKg ?: JSONObject.NULL)
            put("openGymSource", state.openGymDataset.sourceLabel)
            put("hcOrigins", JSONObject(state.hcSnapshot.originCounts))
            put("hcWarnings", JSONArray(state.hcSnapshot.warnings))
            put("promptMarkdown", prompt)
            put("diagnosticDump", diagnosticDump)
            val workoutsArr = JSONArray()
            var timelineAttachedCount = 0
            report?.alignedWorkouts?.take(20)?.forEach { aw ->
                workoutsArr.put(
                    JSONObject().apply {
                        put("date", aw.workout.dateIso)
                        put("name", aw.workout.name)
                        put("durationMin", aw.durationMinutes)
                        put("workingSets", aw.workout.workingSets)
                        put("volumeKg", aw.workout.totalVolumeKg.roundToInt())
                        put("avgHr", aw.avgHr ?: JSONObject.NULL)
                        put("maxHr", aw.maxHr ?: JSONObject.NULL)
                        put("calories", aw.watchActiveCalories ?: JSONObject.NULL)
                        put("caloriesSource", aw.watchCaloriesSource)
                        put("preSleepMin", aw.preWorkoutSleep?.totalMinutes ?: JSONObject.NULL)
                        put("preSleepDeepMin", aw.preWorkoutSleep?.deepMinutes ?: JSONObject.NULL)
                        put("preSleepRemMin", aw.preWorkoutSleep?.remMinutes ?: JSONObject.NULL)
                        put("avgRpe", aw.workout.avgRpe ?: JSONObject.NULL)
                        put("avgRir", aw.workout.avgRir ?: JSONObject.NULL)
                        val timedSetCount = aw.workout.entries.sumOf { e -> e.sets.count { it.completedAtMs != null } }
                        put("setHrAlignedCount", aw.setHrAlignedCount)
                        put("timedSetCount", timedSetCount)
                        if (timelineAttachedCount < 5 && aw.setTelemetries.isNotEmpty()) {
                            timelineAttachedCount++
                            val tlArr = JSONArray()
                            aw.setTelemetries.forEach { tel ->
                                val exName = aw.workout.entries.getOrNull(tel.entryIndex)
                                    ?.let { it.zhName.ifBlank { it.name } }
                                    .orEmpty()
                                tlArr.put(
                                    JSONObject().apply {
                                        put("ex", exName)
                                        put("set", tel.setIndex + 1)
                                        put("at", tel.completedAtMs ?: JSONObject.NULL)
                                        put("avgHr", tel.avgHr ?: JSONObject.NULL)
                                        put("maxHr", tel.maxHr ?: JSONObject.NULL)
                                        put("restSec", tel.restSeconds ?: JSONObject.NULL)
                                        put("restMinHr", tel.restMinHr ?: JSONObject.NULL)
                                        put("hrDrop", tel.hrDropBpm ?: JSONObject.NULL)
                                    }
                                )
                            }
                            put("setTimeline", tlArr)
                        }
                    }
                )
            }
            put("alignedWorkouts", workoutsArr)
        }
        return root.toString()
    }

    private fun recomputeFusion() {
        val s = _uiState.value
        val report = FusionEngine.fuse(
            openGym = s.openGymDataset,
            healthConnect = s.hcSnapshot,
            rangeDays = s.rangeDays,
            maxHr = s.settings.maxHr
        )
        _uiState.update { it.copy(fusionReport = report) }
        rebuildPromptPreview()
    }

    private fun rebuildPromptPreview() {
        val s = _uiState.value
        val report = s.fusionReport ?: return
        val built = PromptBuilder.build(
            report = report,
            preset = s.selectedPreset,
            maxHr = s.settings.maxHr,
            customQuestion = s.customQuestion
        )
        _uiState.update { it.copy(builtPromptPreview = built) }
    }

    fun checkForUpdates(manual: Boolean = true) {
        if (_uiState.value.isCheckingUpdate) return
        _uiState.update { it.copy(isCheckingUpdate = true) }
        viewModelScope.launch {
            val res = updateManager.checkForUpdate(BuildConfig.VERSION_NAME)
            settingsStore.setLastUpdateCheckMs(System.currentTimeMillis())
            res.onSuccess { release ->
                if (release != null) {
                    val prevTag = _uiState.value.availableUpdate?.tagName
                    val shouldShow = manual || release.tagName != _uiState.value.settings.ignoredUpdateTag
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            availableUpdate = release,
                            downloadedApkPath = if (prevTag == release.tagName) it.downloadedApkPath else null,
                            updateStatusText = "发现新版本 ${release.tagName}",
                            showUpdateDialog = shouldShow || it.showUpdateDialog,
                            statusBanner = if (manual) "发现新版本 ${release.tagName}" else null
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            availableUpdate = null,
                            downloadedApkPath = null,
                            updateStatusText = "当前已是最新版本 v${BuildConfig.VERSION_NAME}",
                            statusBanner = if (manual) "当前已是最新版本 v${BuildConfig.VERSION_NAME}" else null
                        )
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCheckingUpdate = false,
                        updateStatusText = "检查更新失败：${err.message}",
                        statusBanner = if (manual) "检查更新失败：${err.message}" else null
                    )
                }
            }
        }
    }

    fun openUpdateDialog() {
        if (_uiState.value.availableUpdate != null) {
            _uiState.update { it.copy(showUpdateDialog = true) }
        }
    }

    fun dismissUpdateDialog() {
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun ignoreAvailableUpdate() {
        val tag = _uiState.value.availableUpdate?.tagName ?: return
        updateSettings { it.copy(ignoredUpdateTag = tag) }
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun startDownloadUpdate() {
        val release = _uiState.value.availableUpdate ?: return
        updateDownloadJob?.cancel()
        _uiState.update {
            it.copy(
                isDownloadingUpdate = true,
                updateDownloadProgress = 0f,
                updateDownloadedBytes = 0L,
                updateTotalBytes = release.assetSizeBytes,
                downloadedApkPath = null,
                needsInstallPermission = false,
                updateStatusText = "正在下载 ${release.tagName}..."
            )
        }
        updateDownloadJob = viewModelScope.launch {
            try {
                val res = updateManager.downloadApk(
                    release = release,
                    mirrorPrefix = _uiState.value.settings.updateMirrorPrefix
                ) { downloaded, total ->
                    val effectiveTotal = if (total > 0L) total else release.assetSizeBytes
                    val pct = if (effectiveTotal > 0L) (downloaded.toFloat() / effectiveTotal.toFloat()).coerceIn(0f, 1f) else 0f
                    _uiState.update {
                        it.copy(
                            updateDownloadedBytes = downloaded,
                            updateTotalBytes = effectiveTotal,
                            updateDownloadProgress = pct
                        )
                    }
                }
                res.onSuccess { file ->
                    _uiState.update {
                        it.copy(
                            isDownloadingUpdate = false,
                            updateDownloadProgress = 1f,
                            downloadedApkPath = file.absolutePath,
                            updateStatusText = "下载完成，准备安装..."
                        )
                    }
                    installDownloadedApk()
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isDownloadingUpdate = false,
                            updateStatusText = "下载失败：${err.message}",
                            statusBanner = "下载更新失败：${err.message}"
                        )
                    }
                }
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(
                        isDownloadingUpdate = false,
                        updateStatusText = "已取消下载"
                    )
                }
                throw e
            }
        }
    }

    fun cancelDownloadUpdate() {
        updateDownloadJob?.cancel()
    }

    fun installDownloadedApk() {
        val path = _uiState.value.downloadedApkPath ?: return
        val file = File(path)
        if (!file.exists()) {
            _uiState.update {
                it.copy(
                    downloadedApkPath = null,
                    statusBanner = "安装包缓存已过期，请重新下载"
                )
            }
            return
        }
        if (!updateManager.canInstallPackages()) {
            _uiState.update {
                it.copy(
                    needsInstallPermission = true,
                    statusBanner = "请开启「允许来自此来源的应用」，返回后点击「立即安装」"
                )
            }
            runCatching {
                getApplication<Application>().startActivity(updateManager.createUnknownSourcesSettingsIntent())
            }
            return
        }
        _uiState.update { it.copy(needsInstallPermission = false) }
        runCatching {
            getApplication<Application>().startActivity(updateManager.createInstallApkIntent(file))
        }.onFailure { err ->
            _uiState.update { it.copy(statusBanner = "拉起安装器失败：${err.message}") }
        }
    }
}
