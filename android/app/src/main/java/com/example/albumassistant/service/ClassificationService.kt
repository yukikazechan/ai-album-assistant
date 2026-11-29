package com.example.albumassistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.albumassistant.MainActivity
import com.example.albumassistant.R

/**
 * 前台保活服务 - 保障本地 AI 模型（MNN / ONNX）、云端分类与 2 亿像素分块转码在切到后台与息屏后持续稳定运行：
 * - 使用 API 34+ 显式 `FOREGROUND_SERVICE_TYPE_DATA_SYNC` 与 `PARTIAL_WAKE_LOCK` 防止系统冻结算力与 CPU 休眠；
 * - 进度刷新与停止完全采用进程内直刷通知 / `context.stopService()`，彻底杜绝 Android 12~16 切后台调用
 *   `context.startService()` 触发 `BackgroundServiceStartNotAllowedException` 导致任务中断的致命问题！
 */
class ClassificationService : Service() {

    companion object {
        private const val TAG = "ClassificationService"
        // 使用 IMPORTANCE_DEFAULT + 静音无震动的新进度渠道，防止国产 ROM（OriginOS/HyperOS/ColorOS）折叠低优先级前台通知后触发 fast_freezer
        private const val CHANNEL_ID = "classification_progress_v2"
        private const val DONE_CHANNEL_ID = "classification_done_channel"
        private const val NOTIFICATION_ID = 1001
        private const val COMPLETION_NOTIFICATION_ID = 1002
        private const val WAKELOCK_TAG = "AlbumAssistant::ClassificationWakeLock"

        const val EXTRA_OPEN_TAB = "open_tab"
        const val EXTRA_TASK_ID = "task_id"
        const val TAB_TASKS = "tasks"

        private const val ACTION_START = "com.example.albumassistant.action.START_CLASSIFICATION"

        fun isIgnoringBatteryOptimizations(context: Context): Boolean {
            return runCatching {
                val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.isIgnoringBatteryOptimizations(context.packageName) == true
            }.getOrDefault(false)
        }

        fun launchIgnoreBatteryOptimizations(context: Context) {
            val pkg = context.packageName
            val intents = listOf(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$pkg")
                },
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$pkg")
                }
            )
            for (intent in intents) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val started = runCatching { context.startActivity(intent); true }.getOrDefault(false)
                if (started) return
            }
        }

        @Volatile
        private var activeInstance: ClassificationService? = null

        @Volatile
        private var latestProgressText: String = "正在运行后台任务..."

        @Volatile
        private var latestProcessed: Int = 0

        @Volatile
        private var latestTotal: Int = 0

        fun startService(context: Context) {
            val appCtx = context.applicationContext
            // 若前台服务已在运行中，只需刷新唤醒锁与通知，无需重复拉起 startForegroundService
            activeInstance?.let { svc ->
                svc.ensureWakeLockHeld()
                svc.updateNotificationSafe(latestProgressText, latestProcessed, latestTotal)
                return
            }
            val intent = Intent(appCtx, ClassificationService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            }.onFailure { err ->
                // 即使在极端后台时机受系统限制无法新建前台服务，也绝不抛异常中断已运行的本地模型推理任务
                Log.w(TAG, "拉起前台保活服务受限（任务继续运行）: ${err.message}")
            }
        }

        fun stopService(context: Context) {
            val appCtx = context.applicationContext
            activeInstance?.let { svc ->
                runCatching {
                    svc.releaseWakeLock()
                    ServiceCompat.stopForeground(svc, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    svc.stopSelf()
                }
                return
            }
            // 使用系统标准 stopService（后台调用完全合法，绝不再调用 startService！）
            runCatching {
                appCtx.stopService(Intent(appCtx, ClassificationService::class.java))
            }
        }

        /**
         * 进程内直刷进度通知，绝不触发 `context.startService()`，100% 免疫 Android 12~16 后台服务启动异常！
         */
        fun updateProgress(
            context: Context,
            progressText: String,
            processed: Int = 0,
            total: Int = 0
        ) {
            latestProgressText = progressText
            latestProcessed = processed
            latestTotal = total
            val svc = activeInstance
            if (svc != null) {
                svc.ensureWakeLockHeld()
                svc.updateNotificationSafe(progressText, processed, total)
                return
            }
            // 兜底直接通过 NotificationManager 更新常驻进度条（不调用 startService）
            runCatching {
                val appCtx = context.applicationContext
                ensureChannels(appCtx)
                val manager = appCtx.getSystemService(NotificationManager::class.java) ?: return
                manager.notify(NOTIFICATION_ID, buildNotificationStatic(appCtx, progressText, processed, total))
            }
        }

        /**
         * 发送任务完成/异常通知（独立通知 ID，前台服务停止后依然保留，点击直达「任务」页）
         */
        fun notifyTaskFinished(
            context: Context,
            taskId: String,
            total: Int,
            successful: Int,
            failed: Int,
            modelSummary: String = "",
            durationText: String = "",
            error: String? = null
        ) {
            try {
                val appCtx = context.applicationContext
                val manager = appCtx.getSystemService(NotificationManager::class.java) ?: return
                ensureChannels(appCtx)

                val openIntent = Intent(appCtx, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_TAB, TAB_TASKS)
                    putExtra(EXTRA_TASK_ID, taskId)
                }
                val pendingIntent = PendingIntent.getActivity(
                    appCtx,
                    taskId.hashCode(),
                    openIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )

                val isError = !error.isNullOrBlank() && successful == 0
                val title = when {
                    isError -> "分类任务出错"
                    failed > 0 -> "分类任务已完成（含 $failed 项失败）"
                    else -> "分类任务已完成"
                }
                val summaryLine = buildString {
                    if (isError) {
                        append(error?.take(120))
                    } else {
                        append("共 $total 张 · 成功 $successful 张")
                        if (failed > 0) append(" · 失败 $failed 张")
                        if (durationText.isNotBlank()) append(" · 耗时 $durationText")
                        if (modelSummary.isNotBlank()) append("\n模型：$modelSummary")
                    }
                    append("\n点击查看任务详情")
                }

                val notification = NotificationCompat.Builder(appCtx, DONE_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_launcher)
                    .setContentTitle(title)
                    .setContentText(summaryLine.lineSequence().firstOrNull().orEmpty())
                    .setStyle(NotificationCompat.BigTextStyle().bigText(summaryLine))
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()

                manager.notify(COMPLETION_NOTIFICATION_ID, notification)
            } catch (e: Exception) {
                Log.w(TAG, "发送完成通知失败: ${e.message}")
            }
        }

        private fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                val progressChannel = NotificationChannel(
                    CHANNEL_ID,
                    "后台处理任务",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "AI 识别、本地模型推理与格式转码实时进度通知（静音常驻，防止系统后台冻结）"
                    setSound(null, null)
                    enableVibration(false)
                    enableLights(false)
                    setShowBadge(false)
                }
                val doneChannel = NotificationChannel(
                    DONE_CHANNEL_ID,
                    "任务完成提醒",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "AI 图片分类任务完成或出错提醒，点击查看详情"
                }
                manager.createNotificationChannel(progressChannel)
                manager.createNotificationChannel(doneChannel)
            }
        }

        private fun buildNotificationStatic(
            context: Context,
            contentText: String,
            processed: Int = 0,
            total: Int = 0
        ): Notification {
            val pendingIntent = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_TAB, TAB_TASKS)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setContentTitle("AI 相册助手")
                .setContentText(contentText)
                .setSmallIcon(R.drawable.ic_launcher)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setContentIntent(pendingIntent)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            if (total > 0) {
                builder.setProgress(total, processed.coerceIn(0, total), false)
            } else {
                builder.setProgress(0, 0, true)
            }
            return builder.build()
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
        activeInstance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activeInstance = this
        Log.d(TAG, "启动前台保活服务")
        val notification = buildNotificationStatic(this, latestProgressText, latestProcessed, latestTotal)
        val fgType = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            else -> 0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
        }.onFailure { err ->
            Log.w(TAG, "startForeground fallback: ${err.message}")
            runCatching { startForeground(NOTIFICATION_ID, notification) }
        }
        ensureWakeLockHeld()
        return START_STICKY
    }

    override fun onTimeout(startId: Int) {
        // Android 14+ 前台服务超时保护回调，避免系统强杀崩溃
        Log.w(TAG, "Foreground service timeout reached, releasing gracefully")
        releaseWakeLock()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH) }
        stopSelf(startId)
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        releaseWakeLock()
        super.onDestroy()
    }

    private fun ensureWakeLockHeld() {
        synchronized(this) {
            try {
                val existing = wakeLock
                if (existing != null && existing.isHeld) return
                val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = powerManager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    WAKELOCK_TAG
                ).apply {
                    setReferenceCounted(false)
                    // 持有 6 小时 CPU 唤醒锁，保障大批量本地 MNN / ONNX 模型与 200MP 转码后台持续运行
                    acquire(6 * 60 * 60 * 1000L)
                }
                Log.d(TAG, "WakeLock 已获取")
            } catch (e: Exception) {
                Log.w(TAG, "获取 WakeLock 失败: ${e.message}")
            }
        }
    }

    private fun releaseWakeLock() {
        synchronized(this) {
            wakeLock?.let {
                runCatching {
                    if (it.isHeld) {
                        it.release()
                        Log.d(TAG, "WakeLock 已释放")
                    }
                }
            }
            wakeLock = null
        }
    }

    private fun updateNotificationSafe(contentText: String, processed: Int, total: Int) {
        runCatching {
            val notification = buildNotificationStatic(this, contentText, processed, total)
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, notification)
        }
    }
}
