package com.example.albumassistant.ui.screens.vault

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.example.albumassistant.data.service.FastScreenLogEntry
import com.example.albumassistant.data.service.OnnxDownloadProgress
import com.example.albumassistant.data.service.OnnxModelPackage
import com.example.albumassistant.data.service.PhantomTankHidePolicy
import com.example.albumassistant.data.service.PrivacyShieldConfig
import com.example.albumassistant.data.service.PrivacyVaultService
import com.example.albumassistant.data.service.VaultEntry
import com.example.albumassistant.data.service.VaultIsolationMode
import com.example.albumassistant.domain.model.ImageLabel
import com.example.albumassistant.domain.model.resolvePosterPresentation
import com.example.albumassistant.domain.model.userVisibleTags
import com.example.albumassistant.ui.screens.gallery.GalleryTimelineView
import com.example.albumassistant.ui.screens.gallery.GalleryWaterfallView
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private enum class VaultAlbumMode { TIMELINE, WATERFALL }

private val TEMP_RELEASE_PRESET_SECS = listOf(15, 30, 60, 180, 300, 600)

/**
 * 隐私空间主界面：
 * - 解锁后直接呈现与首页一致的原生「时间轴 / 瀑布流」私密相册（支持月份折叠、双指捏合列数、长按批量与内置全屏看图器）；
 * - 全部拦截策略、隔离方式、阈值联动、临时显示时长细分与幻影坦克策略收纳于独立「隐私工作台」底部面板中。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyVaultScreen(
    onBack: () -> Unit,
    viewModel: PrivacyVaultViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val snackbarHostState = remember { SnackbarHostState() }

    var isUnlocked by remember { mutableStateOf(false) }
    var authHint by remember { mutableStateOf<String?>(null) }

    var albumMode by rememberSaveable { mutableStateOf(VaultAlbumMode.TIMELINE) }
    var columnCount by rememberSaveable { mutableIntStateOf(3) }
    var collapsedMonths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showWorkbenchSheet by remember { mutableStateOf(false) }
    var tempDurationPickerTargetIds by remember { mutableStateOf<List<String>?>(null) }
    var confirmDeleteIds by remember { mutableStateOf<List<String>?>(null) }
    var viewerStartEntryId by remember { mutableStateOf<String?>(null) }

    val gridState = rememberLazyGridState()
    val staggeredState = rememberLazyStaggeredGridState()

    // 防截屏保护（解锁后按工作台开关生效，退出/锁定时自动释放）
    DisposableEffect(isUnlocked, uiState.config.preventScreenshots) {
        val window = (context as? Activity)?.window
        val secureOn = isUnlocked && uiState.config.preventScreenshots
        if (secureOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // 1 秒心跳刷新临时显示倒计时
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(uiState.entries) {
        val hasTemp = uiState.entries.any { it.tempUnfrozenUntilMs > 0L }
        while (hasTemp) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    com.example.albumassistant.ui.components.TransientSnackbarEffect(
        message = uiState.message,
        onConsumed = { viewModel.clearMessage() },
        hostState = snackbarHostState
    )

    val credentialLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            isUnlocked = true
            authHint = null
            viewModel.refresh()
        } else {
            authHint = if (isEn) "Authentication cancelled" else "身份验证已取消"
        }
    }

    fun requestUnlock() {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isDeviceSecure = km?.isDeviceSecure == true
        if (!isDeviceSecure) {
            isUnlocked = true
            viewModel.refresh()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val prompt = BiometricPrompt.Builder(context)
                    .setTitle(if (isEn) "Privacy Vault" else "隐私空间")
                    .setSubtitle(if (isEn) "Verify identity to unlock" else "验证身份以解锁")
                    .setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                            BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                    .build()
                prompt.authenticate(
                    CancellationSignal(),
                    ContextCompat.getMainExecutor(context),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                            isUnlocked = true
                            authHint = null
                            viewModel.refresh()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                            authHint = errString?.toString()
                        }
                    }
                )
            }.onFailure {
                @Suppress("DEPRECATION")
                val intent = km?.createConfirmDeviceCredentialIntent(
                    if (isEn) "Privacy Vault" else "隐私空间",
                    if (isEn) "Verify identity to unlock" else "验证身份以解锁"
                )
                if (intent != null) credentialLauncher.launch(intent) else isUnlocked = true
            }
        } else {
            @Suppress("DEPRECATION")
            val intent = km?.createConfirmDeviceCredentialIntent(
                if (isEn) "Privacy Vault" else "隐私空间",
                if (isEn) "Verify identity to unlock" else "验证身份以解锁"
            )
            if (intent != null) credentialLauncher.launch(intent) else isUnlocked = true
        }
    }

    LaunchedEffect(Unit) {
        if (!isUnlocked) requestUnlock()
    }

    // 多选态按返回键优先退出多选
    BackHandler(enabled = selectedIds.isNotEmpty() && viewerStartEntryId == null) {
        selectedIds = emptySet()
    }

    val entryById = remember(uiState.entries) { uiState.entries.associateBy { it.id } }
    val albumAssets = remember(uiState.entries, uiState.labelsByEntryId) {
        viewModel.toAlbumAssets(uiState.entries, uiState.labelsByEntryId)
    }
    val activeTempEntries = remember(uiState.entries, nowMs) {
        uiState.entries.filter { it.isTemporarilyUnfrozen(nowMs) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        if (selectedIds.isNotEmpty()) {
                            Text(
                                text = if (isEn) "${selectedIds.size} Selected" else "已选 ${selectedIds.size} 项",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (isEn) "Privacy Vault" else "隐私空间",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isUnlocked && uiState.entries.isNotEmpty()) {
                                    Text(
                                        text = "${uiState.entries.size}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        if (selectedIds.isNotEmpty()) {
                            IconButton(onClick = { selectedIds = emptySet() }) {
                                Icon(Icons.Default.Close, contentDescription = "取消")
                            }
                        } else {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                            }
                        }
                    },
                    actions = {
                        if (!isUnlocked) return@TopAppBar
                        if (selectedIds.isNotEmpty()) {
                            IconButton(onClick = {
                                selectedIds = if (selectedIds.size == uiState.entries.size) emptySet()
                                else uiState.entries.map { it.id }.toSet()
                            }) {
                                Icon(Icons.Default.SelectAll, contentDescription = if (isEn) "Select All" else "全选")
                            }
                        } else {
                            IconButton(onClick = {
                                albumMode = if (albumMode == VaultAlbumMode.TIMELINE) VaultAlbumMode.WATERFALL else VaultAlbumMode.TIMELINE
                            }) {
                                Icon(
                                    imageVector = if (albumMode == VaultAlbumMode.TIMELINE) Icons.Default.DateRange else Icons.Default.Dashboard,
                                    contentDescription = if (albumMode == VaultAlbumMode.TIMELINE) "时间轴" else "瀑布流"
                                )
                            }
                            IconButton(onClick = { showWorkbenchSheet = true }) {
                                Icon(Icons.Default.Tune, contentDescription = if (isEn) "Workbench" else "隐私工作台")
                            }
                            IconButton(onClick = {
                                selectedIds = emptySet()
                                viewerStartEntryId = null
                                isUnlocked = false
                            }) {
                                Icon(Icons.Default.Lock, contentDescription = if (isEn) "Lock" else "锁定")
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (isUnlocked && selectedIds.isNotEmpty()) {
                    Surface(
                        tonalElevation = 4.dp,
                        shadowElevation = 6.dp,
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { tempDurationPickerTargetIds = selectedIds.toList() },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Default.Timer, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isEn) "Temp Show" else "临时显示", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.restorePermanently(selectedIds.toList())
                                    selectedIds = emptySet()
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                            ) {
                                Text(if (isEn) "Unhide" else "移出", maxLines = 1, softWrap = false)
                            }
                            TextButton(
                                onClick = { confirmDeleteIds = selectedIds.toList() },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    if (isEn) "Delete" else "删除",
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            },
            snackbarHost = {
                com.example.albumassistant.ui.components.CompactToastSnackbarHost(
                    hostState = snackbarHostState,
                    bottomPadding = 16.dp
                )
            }
        ) { padding ->
            if (!isUnlocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Security,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                            Text(
                                text = if (isEn) "Privacy Vault Locked" else "隐私空间已锁定",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isEn) {
                                    "Hidden photos live in private storage and won't appear in system or third-party pickers."
                                } else {
                                    "移入的照片仅存于应用私有目录，不会出现在系统相册及三方应用中。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            authHint?.let { hint ->
                                Text(text = hint, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                            }
                            Button(
                                onClick = { requestUnlock() },
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                Icon(Icons.Default.LockOpen, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (isEn) "Unlock" else "验证解锁")
                            }
                        }
                    }
                }
                return@Scaffold
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                // 仅当存在「临时显示中」条目时展示轻量倒计时条，平时完全不占版面
                if (activeTempEntries.isNotEmpty()) {
                    val minLeft = activeTempEntries.minOf { it.remainingUnfrozenSeconds(nowMs) }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.82f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Default.Timer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (isEn) {
                                        "${activeTempEntries.size} temporarily visible (${minLeft}s)"
                                    } else {
                                        "${activeTempEntries.size} 项临时显示中 · 剩余 ${PrivacyVaultService.formatDurationZh(minLeft)}"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = if (isEn) "Hide All" else "立即收回",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { viewModel.relockAllTemporary() }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (albumAssets.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = if (isEn) "No hidden photos" else "暂无隐藏照片",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isEn) {
                                    "Select photos in Gallery to hide, or scan automatically in Workbench."
                                } else {
                                    "可在相册中长按照片点「隐藏」，或在右上角工作台一键扫描移入。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                FilledTonalButton(
                                    onClick = { viewModel.quarantineAllDetectedNow() },
                                    enabled = !uiState.isBusy
                                ) {
                                    if (uiState.isBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isEn) "Scan & Hide" else "扫描敏感图")
                                }
                                OutlinedButton(onClick = { showWorkbenchSheet = true }) {
                                    Icon(Icons.Default.Tune, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isEn) "Workbench" else "工作台")
                                }
                            }
                        }
                    }
                } else {
                    val overlayBadgeFor: (com.example.albumassistant.domain.model.ImageAsset) -> String? = { asset ->
                        val entry = entryById[asset.id]
                        if (entry != null && entry.isTemporarilyUnfrozen(nowMs)) {
                            val sec = entry.remainingUnfrozenSeconds(nowMs)
                            val mm = sec / 60
                            val ss = sec % 60
                            if (mm > 0) String.format("%d:%02d", mm, ss) else "${ss}s"
                        } else null
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        if (albumMode == VaultAlbumMode.TIMELINE) {
                            GalleryTimelineView(
                                folders = emptyList(),
                                images = albumAssets,
                                columns = columnCount,
                                selectedIds = selectedIds,
                                selectedFolderPaths = emptySet(),
                                favoriteFolders = emptySet(),
                                favoriteImages = emptySet(),
                                blurNsfw = false,
                                nsfwThreshold = 1f,
                                showAnalysis = true,
                                viewerBackground = "black",
                                alistUrl = "",
                                alistToken = "",
                                isLoadingMore = false,
                                gridState = gridState,
                                onFolderClick = {},
                                onFolderSelect = {},
                                onImageClick = { asset ->
                                    if (selectedIds.isNotEmpty()) {
                                        selectedIds = if (asset.id in selectedIds) selectedIds - asset.id else selectedIds + asset.id
                                    } else {
                                        viewerStartEntryId = asset.id
                                    }
                                },
                                onImageSelect = { asset ->
                                    selectedIds = if (asset.id in selectedIds) selectedIds - asset.id else selectedIds + asset.id
                                },
                                onColumnsChange = { columnCount = it.coerceIn(2, 5) },
                                collapsedMonths = collapsedMonths,
                                onToggleMonthCollapse = { mk ->
                                    collapsedMonths = if (mk in collapsedMonths) collapsedMonths - mk else collapsedMonths + mk
                                },
                                onToggleCollapseAll = { keys ->
                                    collapsedMonths = if (keys.isNotEmpty() && keys.all { it in collapsedMonths }) emptySet() else keys.toSet()
                                },
                                itemOverlayBadge = overlayBadgeFor
                            )
                        } else {
                            GalleryWaterfallView(
                                folders = emptyList(),
                                images = albumAssets,
                                columns = columnCount.coerceIn(2, 4),
                                selectedIds = selectedIds,
                                selectedFolderPaths = emptySet(),
                                favoriteFolders = emptySet(),
                                favoriteImages = emptySet(),
                                blurNsfw = false,
                                nsfwThreshold = 1f,
                                showAnalysis = true,
                                viewerBackground = "black",
                                alistUrl = "",
                                alistToken = "",
                                hasMore = false,
                                isLoadingMore = false,
                                staggeredState = staggeredState,
                                onLoadMore = {},
                                onFolderClick = {},
                                onFolderSelect = {},
                                onImageClick = { asset ->
                                    if (selectedIds.isNotEmpty()) {
                                        selectedIds = if (asset.id in selectedIds) selectedIds - asset.id else selectedIds + asset.id
                                    } else {
                                        viewerStartEntryId = asset.id
                                    }
                                },
                                onImageSelect = { asset ->
                                    selectedIds = if (asset.id in selectedIds) selectedIds - asset.id else selectedIds + asset.id
                                },
                                onColumnsChange = { columnCount = it.coerceIn(2, 4) },
                                itemOverlayBadge = overlayBadgeFor
                            )
                        }
                    }
                }
            }
        }

        // 内置私密全屏看图器（左右滑切、双指缩放、黑白底切换查幻影坦克、完整标签与 AI 描述查看/编辑）
        val startId = viewerStartEntryId
        if (isUnlocked && startId != null && uiState.entries.isNotEmpty()) {
            val initialIndex = uiState.entries.indexOfFirst { it.id == startId }.coerceAtLeast(0)
            VaultFullscreenViewer(
                entries = uiState.entries,
                labelsByEntryId = uiState.labelsByEntryId,
                initialIndex = initialIndex,
                nowMs = nowMs,
                defaultTempSec = uiState.config.defaultTempReleaseSec,
                getVaultFile = viewModel::getVaultFile,
                onDismiss = { viewerStartEntryId = null },
                onTempShow = { entry, sec -> viewModel.temporarilyRelease(listOf(entry.id), sec) },
                onRelockNow = { entry -> viewModel.relockNow(entry.id) },
                onRestore = { entry ->
                    viewModel.restorePermanently(listOf(entry.id))
                    if (uiState.entries.size <= 1) viewerStartEntryId = null
                },
                onRequestDelete = { entry -> confirmDeleteIds = listOf(entry.id) },
                onSaveMetadata = { entry, cat, sub, tags, nsfw, desc ->
                    viewModel.updateEntryMetadata(entry, cat, sub, tags, nsfw, desc)
                }
            )
        }
    }

    // 隐私工作台底部面板（收纳所有策略、首筛模型状态、最近首筛日志与开关）
    if (showWorkbenchSheet) {
        PrivacyWorkbenchBottomSheet(
            config = uiState.config,
            effectiveThreshold = uiState.effectiveThreshold,
            isBusy = uiState.isBusy,
            activeTempCount = activeTempEntries.size,
            installedOnnxPackages = uiState.installedOnnxPackages,
            activeScreenerPackage = uiState.activeScreenerPackage,
            hasDedicatedFastNsfwModel = uiState.hasDedicatedFastNsfwModel,
            onnxDownloadProgress = uiState.onnxDownloadProgress,
            recentScreenLogs = uiState.recentScreenLogs,
            onDismiss = { showWorkbenchSheet = false },
            onToggleEnabled = { viewModel.setShieldEnabled(it) },
            onToggleWatchNew = { viewModel.setWatchNewMedia(it) },
            onTogglePreventScreenshots = { viewModel.setPreventScreenshots(it) },
            onToggleFollowGalleryThreshold = { viewModel.setFollowGalleryThreshold(it) },
            onChangeThreshold = { viewModel.setThreshold(it) },
            onSelectIsolationMode = { viewModel.setIsolationMode(it) },
            onSelectDefaultTempSec = { viewModel.setDefaultTempReleaseSec(it) },
            onSelectPhantomPolicy = { viewModel.setPhantomTankPolicy(it) },
            onSelectScreenerPkg = { viewModel.setPreferredScreenerPackage(it) },
            onDownloadFastNsfw = { viewModel.downloadFastNsfwScreener(useMirror = true) },
            onPauseFastNsfwDownload = { viewModel.pauseFastNsfwDownload() },
            onScanAndHideNow = { viewModel.quarantineAllDetectedNow() },
            onRelockAllTemp = { viewModel.relockAllTemporary() }
        )
    }

    // 批量/按需临时显示时长细分选择弹窗
    tempDurationPickerTargetIds?.let { targetIds ->
        var chosenSec by remember(targetIds) { mutableIntStateOf(uiState.config.defaultTempReleaseSec) }
        AlertDialog(
            onDismissRequest = { tempDurationPickerTargetIds = null },
            title = { Text(if (isEn) "Temporary Display Duration" else "选择临时显示时长") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = if (isEn) {
                            "Temporarily visible in system gallery for ${chosenSec}s, then hidden again automatically."
                        } else {
                            "临时恢复到原相册目录 ${PrivacyVaultService.formatDurationZh(chosenSec)} 便于发送，到期自动重新隐藏。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TempDurationPresetGrid(
                        selectedSec = chosenSec,
                        onSelectSec = { chosenSec = it }
                    )
                    Slider(
                        value = chosenSec.toFloat(),
                        onValueChange = { chosenSec = ((it / 15f).roundToInt() * 15).coerceIn(15, 900) },
                        valueRange = 15f..900f
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.temporarilyRelease(targetIds, chosenSec)
                    tempDurationPickerTargetIds = null
                    selectedIds = emptySet()
                }) {
                    Text(if (isEn) "Show (${chosenSec}s)" else "显示 ${PrivacyVaultService.formatDurationZh(chosenSec)}")
                }
            },
            dismissButton = {
                TextButton(onClick = { tempDurationPickerTargetIds = null }) {
                    Text(if (isEn) "Cancel" else "取消")
                }
            }
        )
    }

    // 永久删除确认弹窗
    confirmDeleteIds?.let { ids ->
        AlertDialog(
            onDismissRequest = { confirmDeleteIds = null },
            title = { Text(if (isEn) "Delete Permanently?" else "彻底删除？") },
            text = {
                Text(
                    if (isEn) "Permanently delete ${ids.size} hidden item(s)? This cannot be undone."
                    else "确认彻底删除选中的 ${ids.size} 项隐藏照片？删除后无法恢复。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deletePermanently(ids)
                    confirmDeleteIds = null
                    selectedIds = selectedIds - ids.toSet()
                    if (viewerStartEntryId in ids) viewerStartEntryId = null
                }) {
                    Text(if (isEn) "Delete" else "删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteIds = null }) {
                    Text(if (isEn) "Cancel" else "取消")
                }
            }
        )
    }
}

@Composable
private fun TempDurationPresetGrid(
    selectedSec: Int,
    onSelectSec: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TEMP_RELEASE_PRESET_SECS.chunked(3).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowItems.forEach { sec ->
                    val active = selectedSec == sec
                    Surface(
                        onClick = { onSelectSec(sec) },
                        modifier = Modifier.weight(1f),
                        shape = CircleShape,
                        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        )
                    ) {
                        Text(
                            text = PrivacyVaultService.formatDurationZh(sec),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PrivacyWorkbenchBottomSheet(
    config: PrivacyShieldConfig,
    effectiveThreshold: Float,
    isBusy: Boolean,
    activeTempCount: Int,
    installedOnnxPackages: List<OnnxModelPackage>,
    activeScreenerPackage: OnnxModelPackage?,
    hasDedicatedFastNsfwModel: Boolean,
    onnxDownloadProgress: OnnxDownloadProgress?,
    recentScreenLogs: List<FastScreenLogEntry>,
    onDismiss: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleWatchNew: (Boolean) -> Unit,
    onTogglePreventScreenshots: (Boolean) -> Unit,
    onToggleFollowGalleryThreshold: (Boolean) -> Unit,
    onChangeThreshold: (Float) -> Unit,
    onSelectIsolationMode: (VaultIsolationMode) -> Unit,
    onSelectDefaultTempSec: (Int) -> Unit,
    onSelectPhantomPolicy: (PhantomTankHidePolicy) -> Unit,
    onSelectScreenerPkg: (String?) -> Unit,
    onDownloadFastNsfw: () -> Unit,
    onPauseFastNsfwDownload: () -> Unit,
    onScanAndHideNow: () -> Unit,
    onRelockAllTemp: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    var showScreenLogs by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = if (isEn) "Privacy Workbench" else "隐私工作台",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            // 1. 自动隔离 & 监听 & 防截屏
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    WorkbenchSwitchRow(
                        title = if (isEn) "Auto-Hide Sensitive Photos" else "自动隔离敏感图片",
                        subtitle = if (isEn) "Move above threshold automatically" else "打标超阈值或新图落地自动移入",
                        checked = config.enabled,
                        onCheckedChange = onToggleEnabled
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                    WorkbenchSwitchRow(
                        title = if (isEn) "Watch New Photos" else "监听新图落地",
                        subtitle = if (isEn) "Quick check new shots/downloads via ONNX" else "拍照/保存后第一时间快速首筛",
                        checked = config.watchNewMedia,
                        onCheckedChange = onToggleWatchNew
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                    WorkbenchSwitchRow(
                        title = if (isEn) "Block Screenshots in Vault" else "隐私空间防截屏",
                        subtitle = if (isEn) "Prevent screenshots and recent-apps preview" else "禁止截屏与后台任务卡片预览",
                        checked = config.preventScreenshots,
                        onCheckedChange = onTogglePreventScreenshots
                    )
                }
            }

            // 1B. 新图快速首筛引擎状态、模型选择、专职模型一键下载与最近首筛日志
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (activeScreenerPackage == null && config.watchNewMedia) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.42f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    0.8.dp,
                    if (activeScreenerPackage == null && config.watchNewMedia) {
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    }
                )
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (activeScreenerPackage == null) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = if (isEn) "Fast New-Photo Screener" else "新图快速首筛模型",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = activeScreenerPackage?.name ?: (if (isEn) "Not installed" else "未就绪"),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (activeScreenerPackage != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = when {
                            activeScreenerPackage == null ->
                                if (isEn) "No local ONNX model installed. New-photo auto-screening is currently skipped (only Phantom Tank HIDE_ALL & existing DB labels run)."
                                else "尚未安装任何本地 ONNX 模型，拍照/存图实时首筛当前未生效（仅已有分析记录与幻影坦克全部隐藏生效）。建议下载下方专职轻量 NSFW 模型。"
                            activeScreenerPackage.isNsfwFast ->
                                if (isEn) "Dedicated ViT-224 NSFW screener active (~40-80ms/photo, works on both real photos & anime)."
                                else "当前使用专职轻量 ViT-224 NSFW 模型（约 40~80ms/张，实拍与二次元通用；新图写入完成 IS_PENDING=0 后立即首筛）。"
                            else ->
                                if (isEn) "Reusing local ONNX model (${activeScreenerPackage.name}). For faster real-photo screening, download the dedicated NSFW model."
                                else "当前复用已安装本地 ONNX（${activeScreenerPackage.name}）首筛；如需对实拍照片更快更准，可下载专职轻量 NSFW 模型。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (installedOnnxPackages.size >= 2) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val autoActive = config.preferredScreenerPkgId.isNullOrBlank()
                            Surface(
                                onClick = { onSelectScreenerPkg(null) },
                                shape = CircleShape,
                                color = if (autoActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    0.8.dp,
                                    if (autoActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            ) {
                                Text(
                                    text = if (isEn) "Auto Best" else "自动优选",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (autoActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            installedOnnxPackages.forEach { pkg ->
                                val selected = config.preferredScreenerPkgId == pkg.id
                                Surface(
                                    onClick = { onSelectScreenerPkg(pkg.id) },
                                    shape = CircleShape,
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(
                                        0.8.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                ) {
                                    Text(
                                        text = pkg.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    val isDownloadingFast = onnxDownloadProgress?.presetId == com.example.albumassistant.data.service.LocalOnnxClassifierService.PRESET_ID_NSFW_FAST
                    if (isDownloadingFast && onnxDownloadProgress != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${onnxDownloadProgress.stageText} (${onnxDownloadProgress.sizeSummary})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TextButton(
                                    onClick = onPauseFastNsfwDownload,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Icon(Icons.Default.Pause, null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text(if (isEn) "Pause" else "暂停", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            val frac = onnxDownloadProgress.fraction
                            if (frac != null) {
                                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    } else if (!hasDedicatedFastNsfwModel) {
                        FilledTonalButton(
                            onClick = onDownloadFastNsfw,
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isEn) "Download Dedicated NSFW Screener (~83 MB)" else "一键下载专职 NSFW 极速首筛模型 (~83 MB)",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 最近首筛记录折叠区
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showScreenLogs = !showScreenLogs }
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Recent Screening Logs (${recentScreenLogs.size})" else "最近首筛记录（${recentScreenLogs.size} 条）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (showScreenLogs) (if (isEn) "Hide" else "收起") else (if (isEn) "Expand" else "展开"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (showScreenLogs) {
                        if (recentScreenLogs.isEmpty()) {
                            Text(
                                text = if (isEn) "No new-photo screening records in this session yet." else "本次运行暂无新图首筛记录；拍一张新照或保存图片后可在此查看耗时、模型与判分。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            val fmt = remember { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US) }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                recentScreenLogs.take(8).forEach { log ->
                                    val scoreTxt = log.score?.let { " · ${(it * 100).roundToInt()}%" } ?: ""
                                    Text(
                                        text = "${fmt.format(java.util.Date(log.timestampMs))} ${log.fileName} — ${log.outcome} (${log.modelName}, ${log.elapsedMs}ms$scoreTxt)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. 隔离方式（切换即刻同步迁移已隐藏条目）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isEn) "Isolation Mode (Applies Immediately)" else "隔离方式（切换后对已隐藏照片即刻生效）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        VaultIsolationMode.SEAMLESS_ISOLATION to (if (isEn) "Full Hide" else "彻底隐藏"),
                        VaultIsolationMode.DYNAMIC_CAMOUFLAGE to (if (isEn) "Placeholder" else "占位替换")
                    ).forEach { (mode, title) ->
                        val active = config.isolationMode == mode
                        Surface(
                            onClick = { if (!active && !isBusy) onSelectIsolationMode(mode) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 10.dp)
                            )
                        }
                    }
                }
                Text(
                    text = if (config.isolationMode == VaultIsolationMode.SEAMLESS_ISOLATION) {
                        if (isEn) "Deletes public copy & thumbnails so third-party pickers see nothing."
                        else "彻底隐藏：物理删公有文件并清空缩略图缓存，系统相册和微信完全查无此图。"
                    } else {
                        if (isEn) "Keeps a harmless placeholder at original path (Phantom Tanks keep safe cover layer only)."
                        else "占位替换：原路径保留无害占位图防三方缓存报错；幻影坦克自动压平仅留安全白底表图。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 3. 敏感度阈值（默认与首页模糊阈值一致）
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WorkbenchSwitchRow(
                        title = if (isEn) "Sync with Gallery Blur Threshold" else "与首页敏感模糊阈值一致",
                        subtitle = if (isEn) "Single unified sensitivity across Gallery & Vault" else "改动滑块将同步更新首页 NSFW 模糊阈值",
                        checked = config.followGalleryThreshold,
                        onCheckedChange = onToggleFollowGalleryThreshold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Sensitivity Threshold" else "敏感度阈值",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${(effectiveThreshold * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = effectiveThreshold,
                        onValueChange = onChangeThreshold,
                        valueRange = 0.15f..0.95f
                    )
                }
            }

            // 4. 幻影坦克隐藏策略
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isEn) "Phantom Tank Hiding Policy" else "幻影坦克隐藏策略",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val policyItems = listOf(
                    PhantomTankHidePolicy.ANY_LAYER_NSFW to (if (isEn) "Any Layer" else "任一层敏感"),
                    PhantomTankHidePolicy.HIDE_ALL to (if (isEn) "Hide All" else "全部隐藏"),
                    PhantomTankHidePolicy.COVER_ONLY to (if (isEn) "Cover Only" else "仅表图"),
                    PhantomTankHidePolicy.IGNORE to (if (isEn) "Ignore" else "不隐藏")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    policyItems.forEach { (policy, label) ->
                        val active = config.phantomTankPolicy == policy
                        Surface(
                            onClick = { onSelectPhantomPolicy(policy) },
                            modifier = Modifier.weight(1f),
                            shape = CircleShape,
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = when (config.phantomTankPolicy) {
                        PhantomTankHidePolicy.ANY_LAYER_NSFW ->
                            if (isEn) "Recommended: hides whenever dark inner layer OR light cover layer exceeds threshold."
                            else "推荐：黑底里图或白底表图任意一层超阈值即隐藏，防点开大图或深色模式显露里图。"
                        PhantomTankHidePolicy.HIDE_ALL ->
                            if (isEn) "Hides all detected Phantom Tank images regardless of score."
                            else "只要识别为幻影坦克，无论评分高低一律移入隐私空间。"
                        PhantomTankHidePolicy.COVER_ONLY ->
                            if (isEn) "Hides only when the visible light-background cover layer exceeds threshold."
                            else "仅白底表图超阈值时隐藏；若表图正常则保留在公有相册方便直接发图。"
                        PhantomTankHidePolicy.IGNORE ->
                            if (isEn) "Never auto-hides Phantom Tank images."
                            else "幻影坦克不参与自动隐藏，仅由手动操作管理。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 5. 临时显示默认时长细分
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEn) "Default Temp Display" else "临时显示默认时长",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = PrivacyVaultService.formatDurationZh(config.defaultTempReleaseSec),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                TempDurationPresetGrid(
                    selectedSec = config.defaultTempReleaseSec,
                    onSelectSec = onSelectDefaultTempSec
                )
                Slider(
                    value = config.defaultTempReleaseSec.toFloat(),
                    onValueChange = {
                        val snapped = ((it / 15f).roundToInt() * 15).coerceIn(15, 900)
                        onSelectDefaultTempSec(snapped)
                    },
                    valueRange = 15f..900f
                )
            }

            // 6. 工作台快捷操作
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onScanAndHideNow,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(if (isEn) "Scan & Hide Now" else "扫描并隐藏敏感图", maxLines = 1, softWrap = false)
                }
                if (activeTempCount > 0) {
                    OutlinedButton(onClick = onRelockAllTemp) {
                        Text(if (isEn) "Hide Temp ($activeTempCount)" else "收回临时($activeTempCount)", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkbenchSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun VaultFullscreenViewer(
    entries: List<VaultEntry>,
    labelsByEntryId: Map<String, ImageLabel>,
    initialIndex: Int,
    nowMs: Long,
    defaultTempSec: Int,
    getVaultFile: (VaultEntry) -> java.io.File,
    onDismiss: () -> Unit,
    onTempShow: (VaultEntry, Int) -> Unit,
    onRelockNow: (VaultEntry) -> Unit,
    onRestore: (VaultEntry) -> Unit,
    onRequestDelete: (VaultEntry) -> Unit,
    onSaveMetadata: (VaultEntry, String, String, List<String>, Float, String) -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, (entries.size - 1).coerceAtLeast(0)),
        pageCount = { entries.size }
    )
    var darkCanvas by remember { mutableStateOf(true) }
    var showDurationStrip by remember { mutableStateOf(false) }
    var showMetadataSheet by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onDismiss)

    val currentEntry = entries.getOrNull(pagerState.currentPage) ?: return
    val currentLabel = labelsByEntryId[currentEntry.id]
    val activeBgKey = if (darkCanvas) "black" else "white"
    val previewAsset = remember(currentEntry, currentLabel) {
        com.example.albumassistant.domain.model.ImageAsset(
            id = currentEntry.id,
            path = currentEntry.originalPath,
            name = currentEntry.displayName,
            size = currentEntry.originalSize,
            format = currentEntry.displayName.substringAfterLast('.', "").uppercase(),
            modified = currentEntry.effectiveOriginalTimestampMs().toString(),
            status = if (currentLabel != null) com.example.albumassistant.domain.model.ImageStatus.LABELED else com.example.albumassistant.domain.model.ImageStatus.NEW,
            label = currentLabel
        )
    }
    val posterPresentation = remember(previewAsset, activeBgKey) {
        resolvePosterPresentation(previewAsset, activeBgKey)
    }
    val visibleTags = remember(currentLabel, posterPresentation) {
        posterPresentation.visibleTags.ifEmpty { userVisibleTags(currentLabel?.safeTags.orEmpty()) }
    }
    val effectiveDesc = remember(currentLabel, posterPresentation) {
        if (posterPresentation.isPhantomTank && posterPresentation.headlineText.isNotBlank() &&
            posterPresentation.headlineText != currentEntry.displayName.substringBeforeLast('.')
        ) {
            posterPresentation.headlineText
        } else {
            currentLabel?.description?.takeIf { it.isNotBlank() }
        }
    }
    val isTemp = currentEntry.isTemporarilyUnfrozen(nowMs)
    val leftSec = currentEntry.remainingUnfrozenSeconds(nowMs)
    val bgColor = if (darkCanvas) Color.Black else Color.White
    val fgColor = if (darkCanvas) Color.White else Color.Black

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val entry = entries[page]
            val file = remember(entry.id) { getVaultFile(entry) }
            var scale by remember(entry.id) { mutableFloatStateOf(1f) }
            var offsetX by remember(entry.id) { mutableFloatStateOf(0f) }
            var offsetY by remember(entry.id) { mutableFloatStateOf(0f) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(entry.id) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = nextScale
                            if (nextScale > 1.02f) {
                                offsetX += pan.x
                                offsetY += pan.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = file,
                    contentDescription = entry.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        }
                )
            }
        }

        // 顶栏（返回 + 文件名 + 标签/描述详情 + 黑白底切换看幻影坦克里表图）
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(bgColor.copy(alpha = 0.72f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = fgColor)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = currentEntry.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = fgColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${pagerState.currentPage + 1}/${entries.size}" +
                        (currentLabel?.category?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") +
                        if (isTemp) " · 临时显示中 (${PrivacyVaultService.formatDurationZh(leftSec)})" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = fgColor.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { showMetadataSheet = true }) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = if (isEn) "Tags & Description" else "标签与描述",
                    tint = fgColor
                )
            }
            IconButton(onClick = { darkCanvas = !darkCanvas }) {
                Icon(
                    imageVector = if (darkCanvas) Icons.Default.LightMode else Icons.Default.DarkMode,
                    contentDescription = if (darkCanvas) "切白底" else "切黑底",
                    tint = fgColor
                )
            }
        }

        // 底栏（轻量标签与描述预览条 + 细分临时显示时长 + 移出 + 删除）
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(bgColor.copy(alpha = 0.80f))
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 标签与 AI 描述精简条（点击弹出完整详情与编辑）
            if (currentLabel != null || !effectiveDesc.isNullOrBlank() || visibleTags.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(fgColor.copy(alpha = 0.08f))
                        .clickable { showMetadataSheet = true }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val catHeader = buildString {
                            append(posterPresentation.categoryTitle ?: currentLabel?.category ?: "未分类")
                            currentLabel?.subcategory?.takeIf { it.isNotBlank() }?.let { append(" / $it") }
                        }
                        Text(
                            text = catHeader,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = fgColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        val nsfwPct = ((currentLabel?.nsfw ?: currentEntry.nsfwScore).coerceIn(0f, 1f) * 100).roundToInt()
                        Text(
                            text = "NSFW $nsfwPct%",
                            style = MaterialTheme.typography.labelSmall,
                            color = fgColor.copy(alpha = 0.72f),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (!effectiveDesc.isNullOrBlank()) {
                        Text(
                            text = effectiveDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = fgColor.copy(alpha = 0.84f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (visibleTags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            visibleTags.take(6).forEach { tag ->
                                Surface(
                                    shape = CircleShape,
                                    color = fgColor.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = "#$tag",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = fgColor.copy(alpha = 0.92f),
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (visibleTags.size > 6) {
                                Text(
                                    text = "+${visibleTags.size - 6}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = fgColor.copy(alpha = 0.65f),
                                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (showDurationStrip && !isTemp) {
                TempDurationPresetGrid(
                    selectedSec = defaultTempSec,
                    onSelectSec = { sec ->
                        showDurationStrip = false
                        onTempShow(currentEntry, sec)
                    }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isTemp) {
                    FilledTonalButton(
                        onClick = { onRelockNow(currentEntry) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Lock, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isEn) "Hide Now" else "立即收回", maxLines = 1, softWrap = false)
                    }
                } else {
                    FilledTonalButton(
                        onClick = { showDurationStrip = !showDurationStrip },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Timer, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (showDurationStrip) (if (isEn) "Pick Duration" else "选时长")
                            else (if (isEn) "Temp Show" else "临时显示"),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                OutlinedButton(
                    onClick = { onRestore(currentEntry) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isEn) "Unhide" else "移出隐藏", maxLines = 1, softWrap = false)
                }
                IconButton(onClick = { onRequestDelete(currentEntry) }) {
                    Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                }
            }
        }

        // 完整标签与 AI 描述详情面板
        if (showMetadataSheet) {
            val detailSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showMetadataSheet = false },
                sheetState = detailSheetState
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp)
                        .padding(bottom = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Tags & AI Description" else "标签与 AI 描述",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        FilledTonalButton(
                            onClick = {
                                showMetadataSheet = false
                                showEditDialog = true
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Edit, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isEn) "Edit" else "编辑", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    val nsfwPct = ((currentLabel?.nsfw ?: currentEntry.nsfwScore).coerceIn(0f, 1f) * 100).roundToInt()
                    val catDisplay = buildString {
                        append(currentLabel?.category?.takeIf { it.isNotBlank() } ?: (if (isEn) "Uncategorized" else "未分类"))
                        currentLabel?.subcategory?.takeIf { it.isNotBlank() }?.let { append(" / $it") }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${if (isEn) "Category" else "分类"}：$catDisplay   ·   NSFW $nsfwPct%",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${if (isEn) "Original Path" else "原始路径"}：${currentEntry.originalPath}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val dateFmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US) }
                            val origTs = currentEntry.effectiveOriginalTimestampMs()
                            if (origTs > 0L) {
                                Text(
                                    text = "${if (isEn) "Created" else "原始时间"}：${dateFmt.format(java.util.Date(origTs))}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (isEn) "AI Description" else "AI 描述",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = effectiveDesc ?: (if (isEn) "No description yet. Tap Edit to add one." else "暂无 AI 描述，点击右上角「编辑」可手动补充。"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (effectiveDesc != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (isEn) "Tags (${visibleTags.size})" else "标签（${visibleTags.size}）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (visibleTags.isEmpty()) {
                            Text(
                                text = if (isEn) "No tags recorded." else "暂无标签记录。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                visibleTags.forEach { tag ->
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
                                    ) {
                                        Text(
                                            text = "#$tag",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 编辑隐藏照片标签与描述对话框
        if (showEditDialog) {
            var catInput by remember(currentEntry.id, currentLabel) { mutableStateOf(currentLabel?.category ?: "") }
            var subInput by remember(currentEntry.id, currentLabel) { mutableStateOf(currentLabel?.subcategory ?: "") }
            var tagsInput by remember(currentEntry.id, currentLabel) { mutableStateOf(visibleTags.joinToString(", ")) }
            var descInput by remember(currentEntry.id, currentLabel) { mutableStateOf(currentLabel?.description ?: "") }
            val currentNsfw = currentLabel?.nsfw ?: currentEntry.nsfwScore

            AlertDialog(
                onDismissRequest = { showEditDialog = false },
                title = { Text(if (isEn) "Edit Metadata" else "编辑标签与描述") },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = catInput,
                            onValueChange = { catInput = it },
                            label = { Text(if (isEn) "Category" else "主分类") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = subInput,
                            onValueChange = { subInput = it },
                            label = { Text(if (isEn) "Subcategory" else "子分类（可选）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = tagsInput,
                            onValueChange = { tagsInput = it },
                            label = { Text(if (isEn) "Tags (comma-separated)" else "标签（逗号分隔）") },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = descInput,
                            onValueChange = { descInput = it },
                            label = { Text(if (isEn) "Description" else "AI 描述") },
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val parsedTags = tagsInput.split(',', '，', '\n').map { it.trim() }.filter { it.isNotEmpty() }
                        onSaveMetadata(currentEntry, catInput, subInput, parsedTags, currentNsfw, descInput)
                        showEditDialog = false
                    }) {
                        Text(if (isEn) "Save" else "保存")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEditDialog = false }) {
                        Text(if (isEn) "Cancel" else "取消")
                    }
                }
            )
        }
    }
}
