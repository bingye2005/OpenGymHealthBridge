package com.fitbridge.opengymhealth.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fitbridge.opengymhealth.model.AnalysisPreset
import com.fitbridge.opengymhealth.model.SavedAiReport
import com.fitbridge.opengymhealth.ui.MainUiState
import com.fitbridge.opengymhealth.ui.components.SimpleMarkdownView
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val REPORT_TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GeminiScreen(
    state: MainUiState,
    onSelectPreset: (AnalysisPreset) -> Unit,
    onCustomQuestionChange: (String) -> Unit,
    onRunGemini: () -> Unit,
    onBuildCopyPayload: () -> String,
    onLoadSavedReport: (SavedAiReport) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var showPromptPreview by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Gemini 深度分析台",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "支持 API 一键出报告，也支持免 Key 一键复制结构化数据包粘贴给 Gemini App/网页版",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Preset selection
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1. 选择分析维度", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AnalysisPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = state.selectedPreset == preset,
                                onClick = { onSelectPreset(preset) },
                                label = { Text(preset.title) }
                            )
                        }
                    }
                    Text(
                        text = state.selectedPreset.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = state.customQuestion,
                        onValueChange = onCustomQuestionChange,
                        label = { Text("补充提问（可选，如：帮我判断卧推平台期原因）") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3
                    )

                    val chars = state.builtPromptPreview?.estimatedChars ?: 0
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "对齐数据包约 $chars 字 · 当前模型：${state.settings.model}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (showPromptPreview) "收起数据包" else "预览数据包",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { showPromptPreview = !showPromptPreview }
                        )
                    }

                    if (showPromptPreview) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = state.builtPromptPreview?.userPrompt.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // Action Buttons (Both API & Zero-Key modes)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRunGemini,
                    enabled = !state.isAnalyzingGemini,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (state.isAnalyzingGemini) {
                        CircularProgressIndicator(modifier = Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在请求 Gemini 生成分析报告...")
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("API 一键生成 Gemini 报告", fontWeight = FontWeight.Bold)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val payload = onBuildCopyPayload()
                            copyToClipboard(context, "OpenGymHealthPrompt", payload)
                            onShowMessage("已复制完整训练+手表数据包，可直接粘贴到 Gemini！")
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("免 Key 复制提示词")
                    }

                    OutlinedButton(
                        onClick = {
                            val payload = onBuildCopyPayload()
                            shareText(context, "分享训练数据包给 Gemini", payload)
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("系统分享")
                    }
                }
            }
        }

        // Active AI Report Markdown Display
        if (state.activeReportMarkdown.isNotBlank()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("分析报告", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Row {
                                IconButton(onClick = {
                                    copyToClipboard(context, "GeminiReport", state.activeReportMarkdown)
                                    onShowMessage("已复制分析报告")
                                }) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "复制报告")
                                }
                                IconButton(onClick = {
                                    shareText(context, "运动恢复分析报告", state.activeReportMarkdown)
                                }) {
                                    Icon(Icons.Rounded.Share, contentDescription = "分享报告")
                                }
                            }
                        }
                        SimpleMarkdownView(markdown = state.activeReportMarkdown)
                    }
                }
            }
        }

        // History list
        if (state.savedReports.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.History, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("历史报告 (${state.savedReports.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        state.savedReports.take(8).forEach { r ->
                            val ts = Instant.ofEpochMilli(r.createdAtMs).atZone(ZoneId.systemDefault()).toLocalDateTime().format(REPORT_TIME_FMT)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onLoadSavedReport(r) }
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${r.presetTitle}（近${r.rangeDays}天）", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Text("$ts · ${r.model}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun shareText(context: Context, subject: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, subject))
}
