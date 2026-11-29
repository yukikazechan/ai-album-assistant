package com.example.albumassistant.ui.screens.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.albumassistant.data.repository.ConfigRepository
import com.example.albumassistant.data.repository.FileRepository
import com.example.albumassistant.data.service.PhantomTankHidePolicy
import com.example.albumassistant.data.service.PrivacyShieldConfig
import com.example.albumassistant.data.service.PrivacyVaultService
import com.example.albumassistant.data.service.VaultEntry
import com.example.albumassistant.data.service.VaultIsolationMode
import com.example.albumassistant.domain.model.ImageAsset
import com.example.albumassistant.domain.model.ImageStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class PrivacyVaultUiState(
    val config: PrivacyShieldConfig = PrivacyShieldConfig(),
    val galleryNsfwThreshold: Float = 0.75f,
    val entries: List<VaultEntry> = emptyList(),
    val isBusy: Boolean = false,
    val message: String? = null
) {
    val effectiveThreshold: Float
        get() = if (config.followGalleryThreshold) galleryNsfwThreshold else config.nsfwThreshold
}

@HiltViewModel
class PrivacyVaultViewModel @Inject constructor(
    private val privacyVaultService: PrivacyVaultService,
    private val fileRepository: FileRepository,
    private val configRepository: ConfigRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PrivacyVaultUiState(
            config = privacyVaultService.currentConfig(),
            entries = privacyVaultService.entriesFlow.value
        )
    )
    val uiState: StateFlow<PrivacyVaultUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val appCfg = runCatching { configRepository.loadConfig() }.getOrNull()
            if (appCfg != null) {
                _uiState.update { it.copy(galleryNsfwThreshold = appCfg.nsfwThreshold.coerceIn(0.10f, 0.98f)) }
            }
        }
        viewModelScope.launch {
            privacyVaultService.configFlow.collect { cfg ->
                _uiState.update { it.copy(config = cfg) }
            }
        }
        viewModelScope.launch {
            privacyVaultService.entriesFlow.collect { list ->
                _uiState.update { it.copy(entries = list) }
            }
        }
        refresh()
    }

    fun getVaultFile(entry: VaultEntry): File = privacyVaultService.getVaultFile(entry)

    fun toAlbumAssets(entries: List<VaultEntry>): List<ImageAsset> {
        return entries.map { entry ->
            val vf = privacyVaultService.getVaultFile(entry)
            val ts = entry.originalModifiedMs.takeIf { it > 0L } ?: entry.quarantinedAtMs
            ImageAsset(
                id = entry.id,
                path = vf.absolutePath,
                name = entry.displayName,
                size = entry.originalSize.takeIf { it > 0L } ?: vf.length(),
                format = entry.displayName.substringAfterLast('.', "").uppercase(),
                modified = ts.toString(),
                status = ImageStatus.NEW
            )
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val appCfg = runCatching { configRepository.loadConfig() }.getOrNull()
            if (appCfg != null) {
                _uiState.update { it.copy(galleryNsfwThreshold = appCfg.nsfwThreshold.coerceIn(0.10f, 0.98f)) }
            }
            privacyVaultService.refreshVaultList()
        }
    }

    fun setShieldEnabled(enabled: Boolean) {
        privacyVaultService.updateConfig(enabled = enabled)
        _uiState.update {
            it.copy(message = if (enabled) "已开启自动隔离" else "已关闭自动隔离")
        }
    }

    fun setIsolationMode(mode: VaultIsolationMode) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, message = null) }
            val migrated = runCatching {
                privacyVaultService.applyIsolationModeToExistingEntries(mode)
            }.getOrDefault(0)
            if (migrated > 0) fileRepository.notifyBatchChanged()
            val modeName = if (mode == VaultIsolationMode.SEAMLESS_ISOLATION) "彻底隐藏" else "占位替换"
            _uiState.update {
                it.copy(
                    isBusy = false,
                    message = if (migrated > 0) "已切换为$modeName，同步更新 $migrated 项" else "已切换为$modeName"
                )
            }
        }
    }

    fun setFollowGalleryThreshold(follow: Boolean) {
        privacyVaultService.updateConfig(followGalleryThreshold = follow)
        if (follow) {
            viewModelScope.launch {
                val appCfg = runCatching { configRepository.loadConfig() }.getOrNull()
                if (appCfg != null) {
                    _uiState.update { it.copy(galleryNsfwThreshold = appCfg.nsfwThreshold.coerceIn(0.10f, 0.98f)) }
                }
            }
        }
    }

    fun setThreshold(threshold: Float) {
        val clamped = threshold.coerceIn(0.10f, 0.98f)
        if (_uiState.value.config.followGalleryThreshold) {
            _uiState.update { it.copy(galleryNsfwThreshold = clamped) }
            privacyVaultService.updateConfig(nsfwThreshold = clamped)
            viewModelScope.launch {
                runCatching {
                    val current = configRepository.loadConfig()
                    configRepository.saveConfig(current.copy(nsfwThreshold = clamped))
                }
            }
        } else {
            privacyVaultService.updateConfig(nsfwThreshold = clamped)
        }
    }

    fun setWatchNewMedia(watch: Boolean) {
        privacyVaultService.updateConfig(watchNewMedia = watch)
    }

    fun setDefaultTempReleaseSec(seconds: Int) {
        privacyVaultService.updateConfig(defaultTempReleaseSec = seconds)
    }

    fun setPhantomTankPolicy(policy: PhantomTankHidePolicy) {
        privacyVaultService.updateConfig(phantomTankPolicy = policy)
    }

    fun setPreventScreenshots(prevent: Boolean) {
        privacyVaultService.updateConfig(preventScreenshots = prevent)
    }

    fun quarantineAllDetectedNow() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, message = null) }
            val count = runCatching { privacyVaultService.quarantineAllDetectedNsfw() }.getOrDefault(0)
            if (count > 0) fileRepository.notifyBatchChanged()
            _uiState.update {
                it.copy(
                    isBusy = false,
                    message = if (count > 0) "已移入 $count 张图片" else "未发现符合条件的敏感图片"
                )
            }
        }
    }

    fun temporarilyRelease(entryIds: List<String>, durationSec: Int = _uiState.value.config.defaultTempReleaseSec) {
        if (entryIds.isEmpty()) return
        val clampedSec = durationSec.coerceIn(
            PrivacyVaultService.MIN_TEMP_RELEASE_SEC,
            PrivacyVaultService.MAX_TEMP_RELEASE_SEC
        )
        viewModelScope.launch {
            var okCount = 0
            for (id in entryIds) {
                if (privacyVaultService.temporarilyReleaseImage(id, clampedSec * 1000L).isSuccess) {
                    okCount++
                }
            }
            if (okCount > 0) fileRepository.notifyBatchChanged()
            val durLabel = PrivacyVaultService.formatDurationZh(clampedSec)
            _uiState.update {
                it.copy(
                    message = if (okCount > 0) "已临时显示 $okCount 项（$durLabel 后自动隐藏）" else "临时显示失败"
                )
            }
        }
    }

    fun relockNow(entryId: String) {
        viewModelScope.launch {
            privacyVaultService.relockTemporaryRelease(entryId)
                .onSuccess {
                    fileRepository.notifyBatchChanged()
                    _uiState.update { it.copy(message = "已重新隐藏") }
                }
        }
    }

    fun relockAllTemporary() {
        viewModelScope.launch {
            val count = runCatching { privacyVaultService.relockAllTemporaryReleases() }.getOrDefault(0)
            if (count > 0) fileRepository.notifyBatchChanged()
            _uiState.update {
                it.copy(message = if (count > 0) "已收回 $count 项临时显示" else "当前无临时显示项")
            }
        }
    }

    fun restorePermanently(entryIds: List<String>) {
        if (entryIds.isEmpty()) return
        viewModelScope.launch {
            var okCount = 0
            for (id in entryIds) {
                if (privacyVaultService.restoreImage(id).isSuccess) okCount++
            }
            if (okCount > 0) fileRepository.notifyBatchChanged()
            _uiState.update {
                it.copy(message = if (okCount > 0) "已移出 $okCount 项至原相册" else "移出失败")
            }
        }
    }

    fun deletePermanently(entryIds: List<String>) {
        if (entryIds.isEmpty()) return
        viewModelScope.launch {
            var okCount = 0
            for (id in entryIds) {
                if (privacyVaultService.deleteFromVaultPermanently(id).isSuccess) okCount++
            }
            if (okCount > 0) fileRepository.notifyBatchChanged()
            _uiState.update {
                it.copy(message = if (okCount > 0) "已彻底删除 $okCount 项" else "删除失败")
            }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }
}
