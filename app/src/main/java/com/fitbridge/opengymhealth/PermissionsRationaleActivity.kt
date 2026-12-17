package com.fitbridge.opengymhealth

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fitbridge.opengymhealth.ui.theme.OpenGymHealthTheme

class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OpenGymHealthTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "练表联动 · Health Connect 隐私说明",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "1. 本应用仅申请 Health Connect 只读权限，用于读取 OPPO Watch S 通过 OPPO 健康同步的心率、睡眠、HRV、血氧、步数、热量、体重与运动记录。\n\n" +
                                "2. 所有健康数据与 openGym 力量训练日志均在您的手机本地完成时间轴对齐与可视化汇总。\n\n" +
                                "3. 仅当您在「AI 分析」页主动点击调用 Gemini API 或主动复制/分享分析数据包时，脱敏摘要文本才会发送给您指定的 Gemini 模型接口。本应用不包含任何第三方广告或后台上传追踪。",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(24.dp))
                        Button(
                            onClick = { finish() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("我已了解")
                        }
                    }
                }
            }
        }
    }
}
