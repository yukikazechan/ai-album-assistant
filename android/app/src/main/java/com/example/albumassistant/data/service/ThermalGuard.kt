package com.example.albumassistant.data.service

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicInteger

/**
 * 端侧温控保护器（M4 稳定性保障）：
 * 监听 Android 10+ PowerManager.OnThermalStatusChangedListener，在设备过热时自动为后台
 * 批量图片转码 / 本地 AI 推理注入退避延时或短暂停顿散热，避免触发系统温控强杀或整机烫手卡顿。
 */
class ThermalGuard(context: Context) {

    companion object {
        private const val TAG = "ThermalGuard"
        private const val THERMAL_MODERATE = 2  // PowerManager.THERMAL_STATUS_MODERATE
        private const val THERMAL_SEVERE = 3    // PowerManager.THERMAL_STATUS_SEVERE
        private const val MAX_COOLDOWN_WAIT_MS = 45_000L

        /**
         * 纯函数映射：根据系统温控等级计算建议单步退避时长（毫秒），便于 JVM 单元测试验证。
         * - NONE (0) / LIGHT (1): 0ms 全速运行
         * - MODERATE (2): 350ms 温和降频
         * - SEVERE+ (>=3): 2500ms 暂停散热
         */
        internal fun throttleDelayForThermalStatus(status: Int): Long = when {
            status >= THERMAL_SEVERE -> 2500L
            status >= THERMAL_MODERATE -> 350L
            else -> 0L
        }

        internal fun isOverheatedStatus(status: Int): Boolean = status >= THERMAL_SEVERE
    }

    private val currentStatus = AtomicInteger(0)
    private val powerManager: PowerManager? = runCatching {
        context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    }.getOrNull()

    init {
        val pm = powerManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
            runCatching {
                currentStatus.set(pm.currentThermalStatus)
                pm.addThermalStatusListener { status ->
                    val prev = currentStatus.getAndSet(status)
                    if (prev != status && status >= THERMAL_MODERATE) {
                        Log.i(TAG, "Device thermal status changed: $prev -> $status")
                    }
                }
            }
        }
    }

    fun getThermalStatus(): Int {
        val pm = powerManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
            runCatching { currentStatus.set(pm.currentThermalStatus) }
        }
        return currentStatus.get()
    }

    /** 达到 SEVERE 及以上时建议暂停高负载后台转码/推理 */
    fun shouldPauseHeavyWork(): Boolean = isOverheatedStatus(getThermalStatus())

    /**
     * 在批次之间调用：若设备处于中度升温则轻微让步，若严重发热则循环降温等待（上限 45s，随时响应停止）。
     */
    suspend fun awaitCoolDownIfNeeded(
        shouldStop: () -> Boolean = { false }
    ) {
        val status = getThermalStatus()
        val initialDelay = throttleDelayForThermalStatus(status)
        if (initialDelay <= 0L) return

        if (!isOverheatedStatus(status)) {
            delay(initialDelay)
            return
        }

        Log.w(TAG, "Device thermal status=$status (SEVERE+), throttling background task to cool down")
        var waitedMs = 0L
        while (waitedMs < MAX_COOLDOWN_WAIT_MS && !shouldStop()) {
            val step = 2500L
            delay(step)
            waitedMs += step
            if (!shouldPauseHeavyWork()) {
                Log.i(TAG, "Device cooled down after ${waitedMs}ms, resuming background task")
                break
            }
        }
    }
}
