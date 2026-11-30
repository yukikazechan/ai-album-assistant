package com.example.albumassistant

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.albumassistant.ui.navigation.AlbumAssistantNavHost
import com.example.albumassistant.ui.theme.AIAlbumAssistantTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map


/**
 * Main Activity - 应用入口
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @javax.inject.Inject
    lateinit var configRepository: com.example.albumassistant.data.repository.ConfigRepository

    private val pendingOpenTabFlow = MutableStateFlow<String?>(null)

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions.entries.all { it.value }
        if (granted) {
            // Permission granted, proceed
        }
    }
    
    // 用于 Android 11+ 跳转设置页面的结果回调
    private val manageStorageLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                // Permission granted
            }
        }
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 显式允许全屏沉浸态延伸至挖孔/刘海区，避免 hide(systemBars()) 瞬间窗口被系统下推 140px 出现黑条与跳动
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        handleLaunchIntent(intent)
        
        val initialConfig = runBlocking(Dispatchers.IO) {
            configRepository.loadConfig()
        }
        val initialThemeMode = initialConfig.viewerBackground
        val initialPalette = initialConfig.themePalette
        val initialLanguage = initialConfig.appLanguage

        setContent {
            val themeMode by configRepository.configFlow
                .map { it.viewerBackground }
                .collectAsState(initial = initialThemeMode)
            val themePalette by configRepository.configFlow
                .map { it.themePalette }
                .collectAsState(initial = initialPalette)
            val appLanguage by configRepository.configFlow
                .map { it.appLanguage }
                .collectAsState(initial = initialLanguage)

            var currentHour by remember {
                mutableStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
            }
            LaunchedEffect(themeMode) {
                if (themeMode.equals(com.example.albumassistant.ui.theme.ThemeModeHelper.MODE_SCHEDULE, ignoreCase = true)) {
                    while (true) {
                        currentHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                        kotlinx.coroutines.delay(60_000L)
                    }
                }
            }

            val isSystemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val resolvedDarkTheme = com.example.albumassistant.ui.theme.ThemeModeHelper.resolveIsDark(
                mode = themeMode,
                isSystemDark = isSystemDark,
                hourOfDay = currentHour
            )
            val appStrings = remember(appLanguage) {
                com.example.albumassistant.ui.i18n.AppLanguage.forConfig(appLanguage)
            }

            androidx.compose.runtime.CompositionLocalProvider(
                com.example.albumassistant.ui.i18n.LocalAppStrings provides appStrings,
                com.example.albumassistant.ui.theme.LocalIsDarkCanvas provides resolvedDarkTheme
            ) {
                AIAlbumAssistantTheme(
                    darkTheme = resolvedDarkTheme,
                    themePaletteKey = themePalette,
                    dynamicColor = false
                ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    var hasPermission by remember { mutableStateOf(checkPermissions()) }
                    
                    // Version Check (one-shot at startup)
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    var showUsageGuide by remember { mutableStateOf(false) }
                    var guideConfigSnapshot by remember {
                        mutableStateOf<com.example.albumassistant.ui.screens.settings.AppConfig?>(null)
                    }
                    var pendingGuideAction by remember {
                        mutableStateOf<com.example.albumassistant.ui.components.GuideAction?>(null)
                    }
                    
                    LaunchedEffect(Unit) {
                        withContext(Dispatchers.IO) {
                            val config = configRepository.loadConfig()
                            guideConfigSnapshot = config
                            if (config.lastRunVersionCode == 0) {
                                showUsageGuide = true
                            }
                        }
                    }

                    if (showUsageGuide) {
                        val cfg = guideConfigSnapshot
                        val aiReady = cfg != null && (
                            cfg.apiKey.isNotBlank() ||
                                !cfg.activeOnnxPackageId.isNullOrBlank() ||
                                !cfg.activeMnnPackageId.isNullOrBlank()
                            )
                        com.example.albumassistant.ui.components.UsageGuideDialog(
                            status = com.example.albumassistant.ui.components.GuideStatusSnapshot(
                                hasStoragePermission = hasPermission,
                                alistConfigured = cfg?.alistUrl?.isNotBlank() == true,
                                aiReady = aiReady,
                                aiStatusSummary = if (aiReady) "AI 模型已配置就绪" else "尚未配置云端 Key 或离线模型"
                            ),
                            onAction = { action ->
                                pendingGuideAction = action
                            },
                            onDismiss = {
                                showUsageGuide = false
                                scope.launch(Dispatchers.IO) {
                                    val current = configRepository.loadConfig()
                                    configRepository.saveConfig(
                                        current.copy(lastRunVersionCode = BuildConfig.VERSION_CODE)
                                    )
                                }
                            }
                        )
                    }

                    // 监听从设置返回
                    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
                    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                                hasPermission = checkPermissions()
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose {
                            lifecycleOwner.lifecycle.removeObserver(observer)
                        }
                    }

                    // Request notification permission if missing (Android 13+)
                    LaunchedEffect(Unit) {
                        if (Build.VERSION.SDK_INT >= 33 && !checkNotificationPermission()) {
                            requestPermissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        }
                    }
                    val pendingTab by pendingOpenTabFlow.collectAsState()
                    AlbumAssistantNavHost(
                        hasStoragePermission = hasPermission,
                        onRequestStoragePermission = { requestPermissions() },
                        pendingOpenTab = pendingTab,
                        onPendingOpenTabConsumed = { pendingOpenTabFlow.value = null },
                        pendingGuideAction = pendingGuideAction,
                        onPendingGuideActionConsumed = { pendingGuideAction = null }
                    )
                }
            }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        val tab = intent?.getStringExtra(com.example.albumassistant.service.ClassificationService.EXTRA_OPEN_TAB)
        if (!tab.isNullOrBlank()) {
            pendingOpenTabFlow.value = tab
        }
    }
    
    private fun checkPermissions(): Boolean {
        val storageGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        
        val notificationGranted = if (Build.VERSION.SDK_INT >= 33) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        
        return storageGranted // Only block on storage, but we will request notification if missing
    }
    
    // Check if we need to request notifications specifically
    private fun checkNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
    
    private fun requestPermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
             // Request Notification + Storage (if needed/possible via intent)
             // Note: MANAGE_EXTERNAL_STORAGE is handled via Intent, not RequestMultiplePermissions
             
             if (!checkNotificationPermission()) {
                 requestPermissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
             }
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                    intent.addCategory("android.intent.category.DEFAULT")
                    intent.data = Uri.parse(String.format("package:%s", applicationContext.packageName))
                    manageStorageLauncher.launch(intent)
                } catch (e: Exception) {
                    val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    manageStorageLauncher.launch(intent)
                }
            }
        } else {
            requestPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }
}

@Composable
fun PermissionRequestScreen(onRequest: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                "需要文件访问权限",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "用于浏览和管理本地相册图片",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onRequest) {
                Text("授予文件访问权限")
            }
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = { onRequest() }) {
                Text("我已授予 (重试)")
            }
        }
    }
}
