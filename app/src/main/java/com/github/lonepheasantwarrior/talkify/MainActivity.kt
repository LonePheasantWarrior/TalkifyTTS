package com.github.lonepheasantwarrior.talkify

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProviderRegistry
import com.github.lonepheasantwarrior.talkify.infrastructure.app.repo.SharedPreferencesAppConfigRepository
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.ScreenTracker
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.recorder.UmamiRecorder
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import com.github.lonepheasantwarrior.talkify.ui.components.TelemetryCaptureHost
import com.github.lonepheasantwarrior.talkify.ui.feedback.LocalAppMessenger
import com.github.lonepheasantwarrior.talkify.ui.feedback.rememberAppMessenger
import com.github.lonepheasantwarrior.talkify.ui.screens.AboutScreen
import com.github.lonepheasantwarrior.talkify.ui.screens.MainScreen
import com.github.lonepheasantwarrior.talkify.ui.screens.ImmersiveReadingScreen
import com.github.lonepheasantwarrior.talkify.ui.theme.ProvideWindowLayout
import com.github.lonepheasantwarrior.talkify.ui.theme.TalkifyTheme
import com.github.lonepheasantwarrior.talkify.ui.theme.isPhoneFormFactor
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "TalkifyMain"

        private const val ROUTE_MAIN = "main"
        private const val ROUTE_ABOUT = "about"
        private const val ROUTE_IMMERSIVE_READING = "immersive_reading"
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TtsLogger.i(TAG) { "MainActivity.onCreate: 应用启动" }

        setVolumeControlStream(AudioManager.STREAM_MUSIC)
        applyPhonePortraitLock()

        enableEdgeToEdge()
        setContent {
            TalkifyTheme {
                ProvideWindowLayout {
                    val versionName = remember {
                        // PackageInfoFlags 重载仅 API 33+ 存在，低版本走旧 int 重载
                        @Suppress("DEPRECATION")
                        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
                        } else {
                            packageManager.getPackageInfo(packageName, 0)
                        }
                        info.versionName ?: "1.0.0"
                    }
                    val navController = rememberNavController()
                    // Activity 级 ViewModel：从沉浸式朗读页返回后可直接打开供应商设置抽屉
                    val mainViewModel: MainViewModel = viewModel()
                    val messenger = rememberAppMessenger()
                    val configProviderId by mainViewModel.configProviderId.collectAsStateWithLifecycle()
                    // 从沉浸式朗读页「去供应商设置」打开配置抽屉：关闭后自动回到沉浸式页，
                    // 让修复配置 → 重新启用的流程闭环，不必再从首页重新进入
                    var resumeImmersiveAfterConfig by rememberSaveable { mutableStateOf(false) }

                    LaunchedEffect(configProviderId) {
                        if (resumeImmersiveAfterConfig && configProviderId == null &&
                            navController.currentDestination?.route == ROUTE_MAIN
                        ) {
                            resumeImmersiveAfterConfig = false
                            navController.navigate(ROUTE_IMMERSIVE_READING) { launchSingleTop = true }
                        }
                    }

                    ObserveRouteForTelemetry(navController)

                    CompositionLocalProvider(LocalAppMessenger provides messenger) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background
                        ) {
                            TelemetryCaptureHost(modifier = Modifier.fillMaxSize()) {
                                SharedTransitionLayout {
                                    NavHost(
                                        navController = navController,
                                        startDestination = ROUTE_MAIN,
                                        enterTransition = {
                                            slideInHorizontally(animationSpec = tween(250)) { it / 4 } +
                                                    fadeIn(animationSpec = tween(250))
                                        },
                                        exitTransition = { fadeOut(animationSpec = tween(200)) },
                                        popEnterTransition = { fadeIn(animationSpec = tween(250)) },
                                        popExitTransition = {
                                            slideOutHorizontally(animationSpec = tween(250)) { it / 4 } +
                                                    // fade 与 slide 同长：此前 200ms 先消失，尾段 50ms
                                                    // 位移在不可见中进行，收尾读起来像被截断
                                                    fadeOut(animationSpec = tween(250))
                                        },
                                        // 返回手势期间 NavHost 会用 SeekableTransitionState 按手指进度
                                        // 搓动这套预测转场；不传则走默认的 scaleOut(0.7)（整页向中心
                                        // 缩放）。与 popExit/popEnter 保持同一规格，松手提交后续播无跳变
                                        predictivePopEnterTransition = {
                                            fadeIn(animationSpec = tween(250))
                                        },
                                        predictivePopExitTransition = { _ ->
                                            slideOutHorizontally(animationSpec = tween(250)) { it / 4 } +
                                                    fadeOut(animationSpec = tween(250))
                                        }
                                    ) {
                                        composable(ROUTE_MAIN) {
                                            MainScreen(
                                                modifier = Modifier.fillMaxSize(),
                                                viewModel = mainViewModel,
                                                sharedTransitionScope = this@SharedTransitionLayout,
                                                animatedVisibilityScope = this,
                                                onAboutClick = {
                                                    // 离开首页进入关于页时停止试听，避免音频在无控制入口的页面继续播放
                                                    mainViewModel.stopPreview()
                                                    // 经领域仓储持久化"关于页已打开"，键名收敛在仓储实现内
                                                    SharedPreferencesAppConfigRepository(this@MainActivity)
                                                        .setAboutPageOpened(true)
                                                    navController.navigate(ROUTE_ABOUT) { launchSingleTop = true } // 快速连点防堆叠（P3-16）
                                                },
                                                onImmersiveReadingClick = {
                                                    // 进入沉浸式朗读页前停止首页单音色试听，避免两个播放器叠加
                                                    mainViewModel.stopPreview()
                                                    navController.navigate(ROUTE_IMMERSIVE_READING) {
                                                        launchSingleTop = true
                                                    }
                                                }
                                            )
                                        }
                                        composable(ROUTE_IMMERSIVE_READING) {
                                            ImmersiveReadingScreen(
                                                onBack = { navController.popBackStack() },
                                                onOpenProviderSettings = { profileProviderId ->
                                                    navController.popBackStack(ROUTE_MAIN, inclusive = false)
                                                    resumeImmersiveAfterConfig = true
                                                    val id = profileProviderId ?: SharedPreferencesAppConfigRepository(this@MainActivity)
                                                        .getSelectedProviderId()
                                                    mainViewModel.openConfigSheet(TtsProviderRegistry.getProviderOrDefault(id).id)
                                                },
                                            )
                                        }
                                        composable(ROUTE_ABOUT) {
                                            AboutScreen(
                                                onBackClick = { navController.popBackStack() },
                                                versionName = versionName,
                                                sharedTransitionScope = this@SharedTransitionLayout,
                                                animatedVisibilityScope = this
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

    /**
     * 手机形态（sw600dp 以下）固定竖屏：手机横屏对单列内容没有收益，
     * 反而压缩纵向可视区域。平板（sw600dp 及以上）保持系统默认方向，横竖屏均由
     * [ProvideWindowLayout] 的居中内容列适配。按系统最小宽度限定符
     * [android.content.res.Configuration.smallestScreenWidthDp] 判定，与资源限定一致，
     * 不受窗口分屏/小窗尺寸影响，避免平板分屏时被误判为手机。
     */
    @SuppressLint("SourceLockedOrientationActivity")
    private fun applyPhonePortraitLock() {
        if (isPhoneFormFactor(resources.configuration.smallestScreenWidthDp) &&
            requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        ) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    /**
     * 把 NavController 的真实路由同步给 [ScreenTracker]（pageview 的唯一责任方）
     * 与录制子系统。页面计数去重由 ScreenTracker 统一处理：
     * 旋转/重组不重复，温启动恢复关于页时上报关于页而非主页。
     */
    @Composable
    private fun ObserveRouteForTelemetry(navController: NavController) {
        DisposableEffect(navController) {
            val current = telemetryRouteOf(navController.currentDestination?.route)
            current?.let {
                ScreenTracker.onScreenChanged(it.first, it.second)
                UmamiRecorder.onUrlChanged(it.first, it.second)
            }
            val listener = NavController.OnDestinationChangedListener { _, destination, _ ->
                val target = telemetryRouteOf(destination.route) ?: return@OnDestinationChangedListener
                ScreenTracker.onScreenChanged(target.first, target.second)
                UmamiRecorder.onUrlChanged(target.first, target.second)
            }
            navController.addOnDestinationChangedListener(listener)
            onDispose { navController.removeOnDestinationChangedListener(listener) }
        }
    }

    private fun telemetryRouteOf(route: String?): Pair<String, String?>? = when (route) {
        ROUTE_MAIN -> Pair("/", "Main")
        ROUTE_ABOUT -> Pair("/about", "About")
        ROUTE_IMMERSIVE_READING -> Pair(ScreenTracker.PATH_IMMERSIVE_READING, "ImmersiveReading")
        else -> null
    }
}
