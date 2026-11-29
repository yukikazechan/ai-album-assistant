package com.example.albumassistant.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * 2026 现代圆角系统
 */
val Shapes = Shapes(
    // 超小圆角 - 用于小型组件如 Chip
    extraSmall = RoundedCornerShape(8.dp),
    
    // 小圆角 - 用于按钮、文本输入框
    small = RoundedCornerShape(12.dp),
    
    // 中等圆角 - 用于卡片
    medium = RoundedCornerShape(18.dp),
    
    // 大圆角 - 用于模态框、对话框
    large = RoundedCornerShape(24.dp),
    
    // 超大圆角 - 用于 FAB、底部导航栏
    extraLarge = RoundedCornerShape(28.dp)
)
