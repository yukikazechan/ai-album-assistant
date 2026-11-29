package com.example.albumassistant.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.example.albumassistant.data.service.PrivacyVaultService
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Android 通知栏下拉快捷磁贴（Quick Settings Tile）：
 * - 一键开关隐私空间自动隔离；
 * - 开启后在后台将已识别的高敏感度（NSFW）照片移出公有 MediaStore 并隔离至私有目录。
 */
@AndroidEntryPoint
class PrivacyShieldTileService : TileService() {

    @Inject
    lateinit var privacyVaultService: PrivacyVaultService

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        syncTileUi()
    }

    override fun onClick() {
        super.onClick()
        val current = privacyVaultService.currentConfig()
        val nextEnabled = !current.enabled
        privacyVaultService.updateConfig(enabled = nextEnabled)
        syncTileUi()

        if (nextEnabled) {
            tileScope.launch {
                val moved = runCatching { privacyVaultService.quarantineAllDetectedNsfw() }.getOrDefault(0)
                withContext(Dispatchers.Main) {
                    syncTileUi()
                    val msg = if (moved > 0) {
                        "已开启隐私保护，移入 $moved 张"
                    } else {
                        "已开启隐私保护"
                    }
                    Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            Toast.makeText(
                applicationContext,
                "已关闭自动隔离",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun syncTileUi() {
        val tile = qsTile ?: return
        val enabled = privacyVaultService.currentConfig().enabled
        val count = privacyVaultService.entriesFlow.value.size
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "隐私空间"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (enabled) "已开启 · $count 项" else "已关闭 · $count 项"
        }
        tile.updateTile()
    }

    override fun onDestroy() {
        super.onDestroy()
        tileScope.cancel()
    }
}
