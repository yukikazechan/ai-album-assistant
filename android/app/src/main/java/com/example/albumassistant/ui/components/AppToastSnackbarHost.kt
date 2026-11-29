package com.example.albumassistant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 防切页重弹、防长时间滞留的一次性轻提示副作用：
 * 1. 收到 [message] 后在展示**之前**立即触发 [onConsumed] 清空 ViewModel 状态，
 *    即使随后切走 Tab，切回时绝不会再次重弹旧提示；
 * 2. 通过绑定页面生命周期的 [rememberCoroutineScope] 托管展示任务，避免 `message` 置空时取消本 `LaunchedEffect` 导致提示闪退；
 * 3. 默认 1.8 秒干脆自动消退（较长错误提示自动延长 1 秒）；
 * 4. 离开当前页面/Tab 时通过 DisposableEffect 瞬间取消并 dismiss，绝不跨页滞留。
 */
@Composable
fun TransientSnackbarEffect(
    message: String?,
    onConsumed: () -> Unit,
    hostState: SnackbarHostState,
    durationMs: Long = 1800L
) {
    val scope = rememberCoroutineScope()
    var activeJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(hostState) {
        onDispose {
            activeJob?.cancel()
            activeJob = null
            hostState.currentSnackbarData?.dismiss()
        }
    }

    LaunchedEffect(message) {
        val text = message?.trim().orEmpty()
        if (text.isEmpty()) return@LaunchedEffect
        // 先消费 ViewModel 状态，再由页面级 scope 展示，彻底解决切 Tab 重弹与置空闪退
        onConsumed()
        activeJob?.cancel()
        hostState.currentSnackbarData?.dismiss()
        val effectiveDuration = if (text.length > 26) (durationMs + 1000L) else durationMs
        activeJob = scope.launch {
            val showJob = launch {
                hostState.showSnackbar(
                    message = text,
                    duration = SnackbarDuration.Indefinite
                )
            }
            try {
                delay(effectiveDuration)
            } finally {
                hostState.currentSnackbarData?.dismiss()
                showJob.cancel()
            }
        }
    }
}

/**
 * 精致紧凑的悬浮胶囊提示条：
 * - 支持点击任意位置立即关闭
 * - 视觉克制不占满屏宽，不遮挡照片列表核心区
 */
@Composable
fun CompactToastSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    topPadding: Dp = 6.dp,
    bottomPadding: Dp = 0.dp
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier.padding(top = topPadding, bottom = bottomPadding, start = 20.dp, end = 20.dp)
    ) { data ->
        Surface(
            modifier = Modifier
                .widthIn(min = 100.dp, max = 300.dp)
                .clickable { data.dismiss() },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f),
            shadowElevation = 4.dp,
            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = data.visuals.message,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
