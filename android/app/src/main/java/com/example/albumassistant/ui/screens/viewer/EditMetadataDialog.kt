package com.example.albumassistant.ui.screens.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.albumassistant.domain.model.ImageLabel
import com.example.albumassistant.domain.model.userVisibleTags

/**
 * 元数据编辑数据
 */
data class MetadataEditData(
    val category: String,
    val subcategory: String,
    val tags: String, // 逗号分隔
    val nsfw: Float,
    val description: String
)

/**
 * 元数据编辑对话框
 * 
 * 功能：
 * - 编辑分类
 * - 编辑子分类
 * - 编辑标签（逗号分隔）
 * - 编辑NSFW分数（滑块0-1）
 * - 编辑描述
 */
@Composable
fun EditMetadataDialog(
    currentLabel: ImageLabel?,
    onDismiss: () -> Unit,
    onSave: (MetadataEditData) -> Unit
) {
    val isEn = com.example.albumassistant.ui.i18n.LocalAppStrings.current.isEnglish
    var category by remember { mutableStateOf(currentLabel?.category ?: "") }
    var subcategory by remember { mutableStateOf(currentLabel?.subcategory ?: "") }
    var tags by remember { mutableStateOf(userVisibleTags(currentLabel?.safeTags.orEmpty()).joinToString(", ")) }
    var nsfw by remember { mutableFloatStateOf(currentLabel?.nsfw ?: 0f) }
    var description by remember { mutableStateOf(currentLabel?.description ?: "") }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEn) "Edit Media Metadata" else "编辑图片信息") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 分类
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text(if (isEn) "Category" else "分类") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                
                // 子分类
                OutlinedTextField(
                    value = subcategory,
                    onValueChange = { subcategory = it },
                    label = { Text(if (isEn) "Subcategory" else "子分类") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                
                // 标签
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text(if (isEn) "Tags (comma-separated)" else "标签（逗号分隔）") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(if (isEn) "e.g. Anime, Portrait, Outdoor" else "例如: 动漫, 可爱, 女孩") }
                )
                
                // NSFW 滑块
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (isEn) "NSFW Score" else "NSFW 分数", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = "${(nsfw * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Slider(
                        value = nsfw,
                        onValueChange = { nsfw = it },
                        valueRange = 0f..1f,
                        steps = 99,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                
                // 描述
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(if (isEn) "Description" else "描述") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(MetadataEditData(
                        category = category.trim(),
                        subcategory = subcategory.trim(),
                        tags = tags,
                        nsfw = nsfw,
                        description = description.trim()
                    ))
                }
            ) {
                Text(if (isEn) "Save" else "保存")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(if (isEn) "Cancel" else "取消")
            }
        }
    )
}
