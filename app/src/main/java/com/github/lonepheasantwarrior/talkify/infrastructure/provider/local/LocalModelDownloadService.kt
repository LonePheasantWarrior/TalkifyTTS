package com.github.lonepheasantwarrior.talkify.infrastructure.provider.local

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.SystemClock
import com.github.lonepheasantwarrior.talkify.BuildConfig
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.LocalModelRegistry
import com.github.lonepheasantwarrior.talkify.infrastructure.app.notification.NotificationIds
import com.github.lonepheasantwarrior.talkify.infrastructure.app.notification.TalkifyNotifications
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.AppActionTracker
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.local.LocalModelDownloadService.Companion.DISK_SPACE_HEADROOM_BYTES
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.sink
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 本地模型下载前台服务
 *
 * 在前台 Service 中执行模型文件下载，展示实时进度通知。
 * 支持取消操作；下载完成后进行完整性校验（逐文件存在性 + Content-Length 比对，
 * MD5 校验在注册表提供真实哈希后启用）；默认源失败时自动切换备用下载源。
 *
 * 启动方式：
 * ```kotlin
 * val intent = Intent(context, LocalModelDownloadService::class.java).apply {
 *     putExtra(EXTRA_MODEL_ID, "zipvoice_distill")
 * }
 * context.startForegroundService(intent)
 * ```
 */
class LocalModelDownloadService : Service() {

    // ==================== 常量 ====================

    companion object {
        const val TAG = "LocalModelDownload"

        /** Intent Extra: 要下载的模型 ID */
        const val EXTRA_MODEL_ID = "model_id"

        /** Intent Extra: 失败原因（随 ACTION_DOWNLOAD_FAILED 广播携带） */
        const val EXTRA_ERROR = "error"

        /** Intent Extra: 下载进度百分比（随 ACTION_DOWNLOAD_PROGRESS 广播携带） */
        const val EXTRA_PROGRESS = "progress"

        /** 下载进度广播 Action（进程内可见，供应用内进度条实时更新） */
        const val ACTION_DOWNLOAD_PROGRESS = "com.github.lonepheasantwarrior.talkify.DOWNLOAD_PROGRESS"

        /** 取消下载的广播 Action */
        const val ACTION_CANCEL = "com.github.lonepheasantwarrior.talkify.CANCEL_DOWNLOAD"

        /** 下载完成广播 Action */
        const val ACTION_DOWNLOAD_COMPLETED = "com.github.lonepheasantwarrior.talkify.DOWNLOAD_COMPLETED"

        /** 下载失败广播 Action */
        const val ACTION_DOWNLOAD_FAILED = "com.github.lonepheasantwarrior.talkify.DOWNLOAD_FAILED"

        /** 磁盘空间预检的安全余量（128MB），防写满用户分区（P2-I2） */
        private const val DISK_SPACE_HEADROOM_BYTES = 128L * 1024 * 1024

        /** OkHttp 超时配置 */
        private const val CONNECT_TIMEOUT = 30L
        private const val READ_TIMEOUT = 120L
        private const val WRITE_TIMEOUT = 30L

        /** 下载请求 User-Agent（N11：收敛常量，替代内联全限定 BuildConfig 引用） */
        private val DOWNLOAD_USER_AGENT = "TalkifyTTS/${BuildConfig.VERSION_NAME}"

        /**
         * 下载服务运行标志（onCreate 置位 / onDestroy 清零）
         *
         * 进程被杀后新进程内为 false，语义与活性校验需求一致，
         * 替代已废弃且仅返回本应用服务的 getRunningServices
         */
        @Volatile
        var isServiceRunning = false
            private set
    }

    // ==================== 内部状态 ====================

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    private val isCancelled = AtomicBoolean(false)

    /** 最近一次通知展示的下载进度（终态上报"取消/失败时刻的进度"用） */
    @Volatile
    private var lastProgress = 0

    /** 当前在飞下载的模型 ID（进度广播随附，供界面按下载项展示） */
    @Volatile
    private var activeModelId: String? = null

    /** 终态只允许提交一次（超时/取消与下载线程收尾可能并发到达） */
    private val terminalHandled = AtomicBoolean(false)

    /** 本次下载任务开始时刻（耗时统计） */
    @Volatile
    private var downloadStartUptimeMs = 0L

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    // ==================== Service 生命周期 ====================

    override fun onCreate() {
        super.onCreate()
        isServiceRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 通知栏"取消"动作经 PendingIntent.getForegroundService 显式直达此处。
        // 不再使用广播：通知上的 PendingIntent 由系统进程代为发送，部分 ROM 会
        // 丢弃发往 RECEIVER_NOT_EXPORTED 接收器的自定义广播，导致取消按钮失效。
        if (intent?.action == ACTION_CANCEL) {
            TtsLogger.i("Download cancelled by user", tag = TAG)
            // getForegroundService 语义等同 startForegroundService：targetSdk 31+ 要求
            // 服务启动后必须调用 startForeground，否则抛 ForegroundServiceDidNotStartInTimeException。
            // 进程被杀后残留的取消 PendingIntent 重建服务实例时，此分支可能是唯一入口
            try {
                startForeground(
                    NotificationIds.DOWNLOAD_PROGRESS,
                    TalkifyNotifications.downloadIdleForegroundNotification(this)
                )
            } catch (e: Exception) {
                TtsLogger.w("startForeground on cancel failed: ${e.message}", tag = TAG)
            }
            isCancelled.set(true)
            // 无在飞下载时取消分支不会有循环命中（下载循环才消费取消标志）：
            // 进程重建后的残留取消 PendingIntent 直达此处，必须自行清理前台状态，
            // 否则前台服务与通知永久滞留（P2-I1）
            if (downloadJob?.isActive != true) {
                activeModelId = null
                LocalModelManager.setDownloadingModelId(null)
                try {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } catch (e: Exception) {
                    TtsLogger.w("stopForeground on cancel failed: ${e.message}", tag = TAG)
                }
                stopSelf()
            }
            // 有在飞下载时不在此处 stopSelf：让下载循环命中取消分支，统一走
            // onDownloadCancelled（清理文件/移除通知/停止服务）
            return START_NOT_STICKY
        }

        val modelId = intent?.getStringExtra(EXTRA_MODEL_ID)
        if (modelId.isNullOrBlank()) {
            stopOnInvalidStart("No model ID provided, stopping service")
            return START_NOT_STICKY
        }

        val modelInfo = LocalModelRegistry.getModel(modelId)
        if (modelInfo == null) {
            stopOnInvalidStart("Unknown model ID: $modelId")
            return START_NOT_STICKY
        }

        // 防重入：已有下载进行中时忽略新的启动请求（避免并发写同一目录/临时归档）
        if (downloadJob?.isActive == true) {
            TtsLogger.w("Download already in progress, ignoring start request: $modelId", tag = TAG)
            // 通知沿用运行中任务的信息：本次请求的 modelId 与在飞任务可能不同，
            // 用新请求渲染会产出"新模型名 + 旧进度"的错配通知（P3-26）
            val runningId = LocalModelManager.getDownloadingModelId()
            val runningName = runningId?.let { LocalModelRegistry.getModel(it)?.displayName }
                ?: modelInfo.displayName
            try {
                startForeground(
                    NotificationIds.DOWNLOAD_PROGRESS,
                    TalkifyNotifications.downloadProgressNotification(
                        this, runningName, lastProgress, buildCancelPendingIntent()
                    )
                )
            } catch (e: Exception) {
                TtsLogger.w("startForeground on duplicate start failed: ${e.message}", tag = TAG)
            }
            return START_NOT_STICKY
        }

        // 设为前台服务；同时清理上一次下载遗留的结果通知
        TalkifyNotifications.cancelDownloadResult(this)
        val notification = TalkifyNotifications.downloadProgressNotification(
            this, modelInfo.displayName, 0, buildCancelPendingIntent()
        )
        startForeground(NotificationIds.DOWNLOAD_PROGRESS, notification)

        // 标记下载状态
        activeModelId = modelId
        LocalModelManager.setDownloadingModelId(modelId)
        isCancelled.set(false)
        terminalHandled.set(false)
        downloadStartUptimeMs = SystemClock.elapsedRealtime()
        lastProgress = 0

        AppActionTracker.modelDownloadStart(
            modelId,
            modelInfo.downloadFileInfo.size,
            (modelInfo.downloadSizeBytes / (1024L * 1024L)).toInt()
        )

        // 启动下载任务
        downloadJob = scope.launch {
            downloadModel(modelInfo)
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * 无效启动请求的合规收尾：经 startForegroundService 启动的分支必须先进入前台，
     * 再移除占位通知并停止，避免系统按"未及时 startForeground"抛异常杀进程
     */
    private fun stopOnInvalidStart(reason: String) {
        TtsLogger.e(reason, tag = TAG)
        try {
            startForeground(
                NotificationIds.DOWNLOAD_PROGRESS,
                TalkifyNotifications.downloadIdleForegroundNotification(this)
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (e: Exception) {
            TtsLogger.w("Invalid start foreground cleanup failed: ${e.message}", tag = TAG)
        }
        stopSelf()
    }

    /**
     * dataSync 型前台服务运行限额超时（N19-a，Android 15+）
     *
     * Android 15 起 dataSync 型前台服务有 6 小时/24 小时运行限额，超时后未在系统
     * 给定的短暂窗口内自行停止将抛 ForegroundServiceDidNotStopInTimeException 崩溃。
     * 弱网重试下 200MB 级模型下载可达小时级，可能触达限额：此处置位取消标志、
     * 停止下载任务并清理半成品，按失败终态投递结果通知与广播后立即停止服务
     * （窗口内同步收尾），确保应用内进度与错误提示闭环；断点续传属 R-G 立项范围
     *
     * 框架分派随系统版本而异：API 35 设备回调单参 [onTimeout]，API 36+ 回调双参
     * 版本，两个默认实现均为空——必须同时覆写，缺一即在该版本系统上崩溃
     */
    override fun onTimeout(startId: Int) = handleForegroundTimeout(fgsType = -1)

    override fun onTimeout(startId: Int, fgsType: Int) = handleForegroundTimeout(fgsType)

    private fun handleForegroundTimeout(fgsType: Int) {
        TtsLogger.w("FGS dataSync timeout (fgsType=$fgsType), stopping download gracefully", tag = TAG)
        isCancelled.set(true)
        downloadJob?.cancel()
        val modelInfo = activeModelId?.let { LocalModelRegistry.getModel(it) }
        if (modelInfo != null) {
            // 超时属于失败终态：清理半成品并向界面/通知栏交付失败结果，避免应用内进度条悬置
            LocalModelManager.getModelDownloadedDir(modelInfo.id)?.let(::cleanupPartialFiles)
            onDownloadFailed(
                modelInfo,
                getString(R.string.model_download_error_timeout),
                "timeout",
            )
        }
        // 无论终态是否已由其他路径提交，都在系统给定窗口内确保前台状态移除并停止服务
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (e: Exception) {
            TtsLogger.w("stopForeground on timeout failed: ${e.message}", tag = TAG)
        }
        stopSelf()
    }

    override fun onDestroy() {
        isServiceRunning = false
        activeModelId = null
        isCancelled.set(true)
        downloadJob?.cancel()
        scope.cancel()
        // 清除下载状态标记，防止进程被杀后残留僵尸状态
        LocalModelManager.setDownloadingModelId(null)
        super.onDestroy()
    }

    // ==================== 下载逻辑 ====================

    /**
     * 下载模型全部文件
     *
     * 下载策略：
     * 1. 为每个 URL 生成候选源链（见 [buildCandidateUrls]），依次尝试直到成功
     * 2. 全部候选失败才判定该文件下载失败
     */
    private suspend fun downloadModel(modelInfo: com.github.lonepheasantwarrior.talkify.domain.model.LocalModelInfo) {
        val modelDir = LocalModelManager.getModelDownloadedDir(modelInfo.id)
        if (modelDir == null) {
            onDownloadFailed(modelInfo, getString(R.string.model_download_error_dir_unavailable), "dir_create")
            return
        }
        if (!modelDir.exists() && !modelDir.mkdirs()) {
            onDownloadFailed(modelInfo, getString(R.string.model_download_error_dir_create), "dir_create")
            return
        }

        // 磁盘空间预检：下载体积超出可用空间时提前失败，避免写满用户磁盘（P2-I2）
        if (!hasEnoughDiskSpace(modelDir, modelInfo.downloadSizeBytes)) {
            onDownloadFailed(modelInfo, getString(R.string.model_download_error_disk_space), "disk_space")
            cleanupPartialFiles(modelDir)
            return
        }

        // 清理旧文件：deleteRecursively 可处理非空子目录（listFiles+delete 对含
        // 子文件的目录静默失败，残留旧文件会污染解压布局与完整性校验，P2-I2）
        if (modelDir.exists()) {
            modelDir.deleteRecursively()
        }
        if (!modelDir.exists() && !modelDir.mkdirs()) {
            onDownloadFailed(modelInfo, getString(R.string.model_download_error_dir_create), "dir_create")
            return
        }

        val urlEntries = modelInfo.downloadFileInfo.entries.toList()
        val totalFiles = urlEntries.size
        var totalDownloaded = 0L
        val totalSize = modelInfo.downloadSizeBytes

        TtsLogger.i("Starting download: ${modelInfo.id}, $totalFiles files, ~${modelInfo.downloadSizeDisplay}", tag = TAG)

        updateProgressNotification(modelInfo.displayName, 0)

        for ((index, entry) in urlEntries.withIndex()) {
            if (isCancelled.get()) {
                onDownloadCancelled(modelInfo, modelDir)
                return
            }

            val url = entry.key
            val fileName = entry.value
            val targetFile = File(modelDir, fileName)

            TtsLogger.d("Downloading file ${index + 1}/$totalFiles: $fileName", tag = TAG)

            val success = tryDownloadWithCandidates(url, targetFile, modelInfo.displayName, totalDownloaded, totalSize)

            if (!success) {
                if (isCancelled.get()) {
                    onDownloadCancelled(modelInfo, modelDir)
                } else {
                    onDownloadFailed(modelInfo, getString(R.string.model_download_error_file, fileName), "file_download")
                    cleanupPartialFiles(modelDir)
                }
                return
            }

            totalDownloaded += targetFile.length()
        }

        // ========== 阶段切换：下载归档资源（espeak-ng-data 等） ==========
        if (modelInfo.archiveAssets.isNotEmpty()) {
            TtsLogger.i("Starting archive download phase: ${modelInfo.archiveAssets.size} archives", tag = TAG)
            for ((archiveUrl, subDir) in modelInfo.archiveAssets) {
                if (isCancelled.get()) {
                    onDownloadCancelled(modelInfo, modelDir)
                    return
                }

                val archiveFile = File(modelDir, "temp_archive.tar.bz2")
                try {
                    TtsLogger.i("Downloading archive: $archiveUrl", tag = TAG)
                    if (!tryDownloadWithCandidates(archiveUrl, archiveFile, modelInfo.displayName, totalDownloaded, totalSize)) {
                        if (isCancelled.get()) {
                            onDownloadCancelled(modelInfo, modelDir)
                        } else {
                            onDownloadFailed(modelInfo, getString(R.string.model_download_error_archive), "archive_download")
                            cleanupPartialFiles(modelDir)
                        }
                        return
                    }

                    totalDownloaded += archiveFile.length()

                    TtsLogger.i("Extracting archive to: $subDir", tag = TAG)
                    val targetDir = if (subDir.isEmpty()) modelDir else File(modelDir, subDir)
                    if (!extractTarBz2(archiveFile, targetDir)) {
                        if (isCancelled.get()) {
                            onDownloadCancelled(modelInfo, modelDir)
                        } else {
                            onDownloadFailed(modelInfo, getString(R.string.model_download_error_extract, subDir), "archive_extract")
                            cleanupPartialFiles(modelDir)
                        }
                        return
                    }
                } finally {
                    // 始终清理临时归档文件
                    archiveFile.delete()
                }
            }
        }

        // ========== 阶段切换：归档布局归一化 ==========
        if (modelInfo.archiveAssets.isNotEmpty()) {
            if (!normalizeArchiveLayout(modelDir, modelInfo)) {
                onDownloadFailed(modelInfo, getString(R.string.model_download_error_layout), "archive_layout")
                cleanupPartialFiles(modelDir)
                return
            }
        }

        // P1-11：官方 tarball 自带的 test_wavs 测试音频为未经授权的真人声纹样本，
        // 解压后立即删除，不作为可用音色随模型分发
        File(modelDir, "test_wavs").deleteRecursively()

        // ========== 阶段切换：下载完成 → 完整性校验 ==========
        TtsLogger.i("All files downloaded for ${modelInfo.id}, starting integrity verification", tag = TAG)
        updateVerifyingNotification(modelInfo.displayName)

        // 验证所有文件完整性（downloadFileInfo + archiveAssets 解压产物）
        if (!verifyDownloadedFiles(modelDir, urlEntries, modelInfo.requiredLocalFiles)) {
            onDownloadFailed(modelInfo, getString(R.string.model_download_error_verify), "file_verify")
            cleanupPartialFiles(modelDir)
            return
        }

        // MD5 校验（占位，后续补充真实 MD5 值后启用）
        if (modelInfo.md5.isNotBlank()) {
            if (!verifyModelIntegrity(modelDir, modelInfo)) {
                onDownloadFailed(modelInfo, getString(R.string.model_download_error_md5), "md5_mismatch")
                cleanupPartialFiles(modelDir)
                return
            }
        }

        // 完整性校验通过
        onDownloadCompleted(modelInfo)
    }

    /**
     * 依次尝试 URL 候选源链，直到某个源下载成功
     *
     * @return true 任一候选源下载成功，false 全部失败
     */
    private fun tryDownloadWithCandidates(
        url: String,
        targetFile: File,
        displayName: String,
        baseDownloaded: Long,
        totalSize: Long
    ): Boolean {
        val candidates = buildCandidateUrls(url)
        candidates.forEachIndexed { index, candidate ->
            if (index > 0) {
                TtsLogger.w("Candidate ${index + 1}/${candidates.size}: $candidate", tag = TAG)
            }
            if (tryDownloadFile(candidate, targetFile, displayName, baseDownloaded, totalSize)) {
                return true
            }
            if (isCancelled.get()) return false
        }
        return false
    }

    /**
     * 为下载 URL 生成候选源链
     *
     * 国内直连 GitHub Releases 大概率连接重置或仅有百 KB 级速率，
     * 因此 GitHub 资源优先走公共加速代理（community 加速服务，可用性会随时间波动），
     * 失败后逐级回退；HF 资源保持「hf-mirror 镜像 → HF 原始源」的原有策略。
     */
    private fun buildCandidateUrls(url: String): List<String> {
        return when {
            url.startsWith("https://github.com/") -> listOf(
                "https://ghfast.top/$url",
                "https://gh-proxy.com/$url",
                url
            )
            url.startsWith(LocalModelRegistry.DEFAULT_HF_MIRROR) -> listOf(
                url,
                url.replace(
                    LocalModelRegistry.DEFAULT_HF_MIRROR,
                    LocalModelRegistry.FALLBACK_HF_ORIGIN
                )
            )
            else -> listOf(url)
        }
    }

    /**
     * 尝试下载单个文件
     *
     * @return true 下载成功，false 失败
     */
    private fun tryDownloadFile(
        url: String,
        targetFile: File,
        displayName: String,
        baseDownloaded: Long,
        totalSize: Long
    ): Boolean {
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", DOWNLOAD_USER_AGENT)
                .build()

            // response 经 use 关闭：写盘过程中抛出 IOException 也不泄漏底层连接
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    TtsLogger.e("HTTP ${response.code} for: $url", tag = TAG)
                    return false
                }

                val contentLength = response.body?.contentLength() ?: -1L
                var downloaded = 0L
                response.body?.source()?.use { source ->
                    targetFile.sink().buffer().use { sink ->
                        // 通知节流：系统对通知更新有约 5 次/秒的限流，逐块回调会被整批丢弃并刷爆日志
                        var lastNotifyAt = 0L

                        while (!source.exhausted() && !isCancelled.get()) {
                            val bytesRead = source.read(sink.buffer, 8192)
                            if (bytesRead == -1L) break
                            sink.emit()
                            downloaded += bytesRead

                            // 更新进度（最多约 1 秒一次）
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastNotifyAt >= 1000) {
                                lastNotifyAt = now
                                val currentTotal = baseDownloaded + downloaded
                                val progress = if (totalSize > 0) {
                                    ((currentTotal * 100) / totalSize).toInt().coerceIn(0, 100)
                                } else {
                                    0
                                }
                                updateProgressNotification(displayName, progress)
                            }
                        }

                        sink.flush()
                    }
                }

                // 取消时半截文件不能算成功，否则取消会被误判为下载完成
                if (isCancelled.get()) {
                    TtsLogger.i("Download interrupted by user cancel", tag = TAG)
                    return false
                }
                // 完整性第一道防线：服务端声明的 Content-Length 与落盘字节数必须一致。
                // 不可信代理返回 200 + 截断 body 时按失败换源重试，不能只判"文件存在"（P1-9①/P1-10）
                if (contentLength > 0 && downloaded != contentLength) {
                    TtsLogger.e("Content length mismatch: expected $contentLength, got $downloaded for: $url", tag = TAG)
                    return false
                }
                return targetFile.exists() && targetFile.length() > 0
            }
        } catch (e: IOException) {
            TtsLogger.e("Download error: ${e.message}", tag = TAG)
            return false
        }
    }

    /**
     * 磁盘可用空间预检（P2-I2）
     *
     * 预留 [DISK_SPACE_HEADROOM_BYTES] 余量；StatFs 不可用（路径无效等）时
     * 不阻断下载，交由写盘失败兜底
     */
    private fun hasEnoughDiskSpace(modelDir: File, requiredBytes: Long): Boolean {
        return try {
            val stat = android.os.StatFs(modelDir.absolutePath)
            stat.availableBytes > requiredBytes + DISK_SPACE_HEADROOM_BYTES
        } catch (e: Exception) {
            TtsLogger.w("StatFs precheck failed: ${e.message}", tag = TAG)
            true
        }
    }

    /**
     * 归一化归档解压布局
     *
     * 部分官方 tarball（如 sherpa-onnx-zipvoice-distill-*）内含一层与压缩包同名的
     * 顶层目录，解压后必需文件位于该 wrapper 目录而非模型根目录，直接校验必然失败。
     * 检测逻辑：若必需文件不在根目录，但恰好都位于唯一的顶层目录内，则将该目录
     * 内容整体上移一层。必需文件本就在根目录的归档（如 espeak-ng-data.tar.bz2）不受影响。
     *
     * @return true 归一化后必需文件全部就位，false 布局无法修复
     */
    private fun normalizeArchiveLayout(
        modelDir: File,
        modelInfo: com.github.lonepheasantwarrior.talkify.domain.model.LocalModelInfo
    ): Boolean {
        val required = modelInfo.requiredLocalFiles
        if (required.isEmpty()) return true

        fun allPresentAt(base: File): Boolean = required.all {
            val f = File(base, it)
            f.exists() && f.length() > 0
        }

        if (allPresentAt(modelDir)) return true

        val topDirs = modelDir.listFiles()?.filter { it.isDirectory } ?: return false
        if (topDirs.size != 1 || !allPresentAt(topDirs[0])) {
            TtsLogger.e(
                "Archive layout unexpected: root missing required files, top dirs=${topDirs.map { it.name }}",
                tag = TAG
            )
            return false
        }

        val wrapper = topDirs[0]
        var allMoved = true
        wrapper.listFiles()?.forEach { child ->
            if (!child.renameTo(File(modelDir, child.name))) {
                TtsLogger.e("Failed to move ${child.name} out of wrapper dir", tag = TAG)
                allMoved = false
            }
        }
        if (allMoved) {
            wrapper.delete()
            TtsLogger.i("Flattened archive wrapper dir: ${wrapper.name}", tag = TAG)
        }
        return allMoved && allPresentAt(modelDir)
    }

    /**
     * 解压 tar.bz2 归档文件到目标目录
     *
     * @param archiveFile tar.bz2 归档文件
     * @param targetDir 解压目标目录
     * @return true 解压成功，false 失败
     */
    private fun extractTarBz2(archiveFile: File, targetDir: File): Boolean {
        try {
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                TtsLogger.e("Failed to create target directory: ${targetDir.absolutePath}", tag = TAG)
                return false
            }

            // N19-d：单层 use 嵌套——BZip2CompressorInputStream 在构造阶段（读 magic
            // 头）即可抛异常，此前的"先构造后 use"会让构造失败时底层 FileInputStream
            // 泄漏；嵌套 use 保证任一层构造成功即受闭包保护
            archiveFile.inputStream().buffered().use { fileStream ->
                BZip2CompressorInputStream(fileStream).use { bz2Stream ->
                    TarArchiveInputStream(bz2Stream).use { tar ->
                        var currentEntry = tar.nextEntry
                        while (currentEntry != null) {
                            if (isCancelled.get()) return false

                            val entry = currentEntry  // 局部 val 供 smart cast
                            val outputFile = File(targetDir, entry.name)

                            // 防止 Zip Slip 攻击：确保解压路径在目标目录内
                            if (!outputFile.canonicalPath.startsWith(targetDir.canonicalPath + File.separator) &&
                                outputFile.canonicalPath != targetDir.canonicalPath
                            ) {
                                TtsLogger.w("Skipping entry with unsafe path: ${entry.name}", tag = TAG)
                                currentEntry = tar.nextEntry
                                continue
                            }

                            if (entry.isDirectory) {
                                outputFile.mkdirs()
                            } else {
                                outputFile.parentFile?.mkdirs()
                                outputFile.outputStream().buffered().use { output ->
                                    val buffer = ByteArray(8192)
                                    var bytesRead: Int
                                    while (tar.read(buffer).also { bytesRead = it } != -1) {
                                        output.write(buffer, 0, bytesRead)
                                    }
                                }
                            }

                            currentEntry = tar.nextEntry
                        }
                    }
                }
            }
            return true
        } catch (e: Exception) {
            TtsLogger.e("Archive extraction error: ${e.message}", throwable = e, tag = TAG)
            return false
        }
    }

    /**
     * 校验模型完整性（MD5）
     */
    private fun verifyModelIntegrity(
        modelDir: File,
        modelInfo: com.github.lonepheasantwarrior.talkify.domain.model.LocalModelInfo
    ): Boolean {
        try {
            TtsLogger.d("Verifying MD5 for model: ${modelInfo.id}", tag = TAG)
            val digest = MessageDigest.getInstance("MD5")

            modelInfo.downloadFileInfo.values.forEach { fileName ->
                val file = File(modelDir, fileName)
                if (!file.exists()) return false

                file.inputStream().use { input ->
                    val buffer = ByteArray(8192)
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        digest.update(buffer, 0, bytesRead)
                    }
                }
            }

            val computed = digest.digest().joinToString("") { "%02x".format(it) }
            val expected = modelInfo.md5.lowercase()

            TtsLogger.d("MD5: expected=$expected, computed=$computed", tag = TAG)
            return computed == expected
        } catch (e: Exception) {
            TtsLogger.e("MD5 verification error", throwable = e, tag = TAG)
            return false
        }
    }

    /**
     * 快速校验已下载文件：所有文件必须存在且非空
     *
     * @param entries downloadFileInfo 的 URL→文件名映射项
     * @param requiredLocalFiles 解压产物等不在 downloadFileInfo 中的必需文件（相对路径）
     */
    private fun verifyDownloadedFiles(
        modelDir: File,
        entries: List<Map.Entry<String, String>>,
        requiredLocalFiles: List<String> = emptyList()
    ): Boolean {
        for ((_, fileName) in entries) {
            val file = File(modelDir, fileName)
            if (!file.exists() || file.length() <= 0) {
                TtsLogger.e("File verification failed: $fileName (exists=${file.exists()}, size=${file.length()})", tag = TAG)
                return false
            }
        }
        for (fileName in requiredLocalFiles) {
            val file = File(modelDir, fileName)
            if (!file.exists() || file.length() <= 0) {
                TtsLogger.e("Required file verification failed: $fileName (exists=${file.exists()}, size=${file.length()})", tag = TAG)
                return false
            }
        }
        return true
    }

    // ==================== 通知投递 ====================

    /** 通知栏"取消"动作：直达本服务的 ACTION_CANCEL 前台服务入口 */
    private fun buildCancelPendingIntent(): PendingIntent {
        val intent = Intent(this, LocalModelDownloadService::class.java).setAction(ACTION_CANCEL)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, 0, intent, flags)
        } else {
            PendingIntent.getService(this, 0, intent, flags)
        }
    }

    private fun updateProgressNotification(displayName: String, progress: Int) {
        lastProgress = progress
        val notification = TalkifyNotifications.downloadProgressNotification(
            this, displayName, progress, buildCancelPendingIntent()
        )
        TalkifyNotifications.postDownloadProgressNotification(this, notification)
        activeModelId?.let { modelId ->
            sendBroadcast(Intent(ACTION_DOWNLOAD_PROGRESS).apply {
                putExtra(EXTRA_MODEL_ID, modelId)
                putExtra(EXTRA_PROGRESS, progress)
                setPackage(packageName)
            })
        }
    }

    private fun updateVerifyingNotification(displayName: String) {
        val notification = TalkifyNotifications.downloadVerifyingNotification(this, displayName)
        TalkifyNotifications.postDownloadProgressNotification(this, notification)
    }

    // ==================== 结果处理 ====================

    private fun onDownloadCompleted(modelInfo: com.github.lonepheasantwarrior.talkify.domain.model.LocalModelInfo) {
        TtsLogger.i("Download completed: ${modelInfo.id}", tag = TAG)
        if (!terminalHandled.compareAndSet(false, true)) return
        activeModelId = null
        LocalModelManager.setDownloadingModelId(null)
        AppActionTracker.modelDownloadResult(
            modelInfo.id,
            AppActionTracker.STATUS_COMPLETED,
            (SystemClock.elapsedRealtime() - downloadStartUptimeMs).toInt(),
            progress = 100
        )

        // 先结束前台状态并移除进度通知，再投递到独立的一次性结果槽位：
        // 系统会按 FGS 通知 ID 执行取消，结果通知若复用同一槽位会被一并移除
        // （真机验证），独立槽位可保证展示且保留 AUTO_CANCEL。
        stopForeground(STOP_FOREGROUND_REMOVE)
        TalkifyNotifications.postDownloadResultNotification(
            this,
            TalkifyNotifications.downloadCompletedNotification(this, modelInfo.displayName)
        )

        // 发送完成广播
        sendBroadcast(Intent(ACTION_DOWNLOAD_COMPLETED).apply {
            putExtra(EXTRA_MODEL_ID, modelInfo.id)
            setPackage(packageName)
        })
        // 延迟停止 Service，确保通知已渲染到系统
        scope.launch {
            kotlinx.coroutines.delay(500)
            stopSelf()
        }
    }

    private fun onDownloadFailed(
        modelInfo: com.github.lonepheasantwarrior.talkify.domain.model.LocalModelInfo,
        reason: String,
        failureCode: String
    ) {
        TtsLogger.e("Download failed: ${modelInfo.id}, reason: $reason", tag = TAG)
        if (!terminalHandled.compareAndSet(false, true)) return
        activeModelId = null
        LocalModelManager.setDownloadingModelId(null)
        AppActionTracker.modelDownloadResult(
            modelInfo.id,
            AppActionTracker.STATUS_FAILED,
            (SystemClock.elapsedRealtime() - downloadStartUptimeMs).toInt(),
            lastProgress,
            failureCode = failureCode
        )

        stopForeground(STOP_FOREGROUND_REMOVE)
        TalkifyNotifications.postDownloadResultNotification(
            this,
            TalkifyNotifications.downloadFailedNotification(this, modelInfo.displayName, reason)
        )

        sendBroadcast(Intent(ACTION_DOWNLOAD_FAILED).apply {
            putExtra(EXTRA_MODEL_ID, modelInfo.id)
            putExtra(EXTRA_ERROR, reason)
            setPackage(packageName)
        })

        stopSelf()
    }

    private fun onDownloadCancelled(
        modelInfo: com.github.lonepheasantwarrior.talkify.domain.model.LocalModelInfo,
        modelDir: File
    ) {
        TtsLogger.i("Download cancelled: ${modelInfo.id}", tag = TAG)
        if (!terminalHandled.compareAndSet(false, true)) return
        activeModelId = null
        LocalModelManager.setDownloadingModelId(null)
        AppActionTracker.modelDownloadResult(
            modelInfo.id,
            AppActionTracker.STATUS_CANCELLED,
            (SystemClock.elapsedRealtime() - downloadStartUptimeMs).toInt(),
            lastProgress
        )
        cleanupPartialFiles(modelDir)

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupPartialFiles(dir: File) {
        try {
            // deleteRecursively：归档解压产物含子目录（espeak-ng-data 等），
            // 单层 listFiles+delete 会残留整个子树，与整包重下的磁盘占用预期不符（N11）
            dir.deleteRecursively()
        } catch (_: Exception) {}
    }
}
