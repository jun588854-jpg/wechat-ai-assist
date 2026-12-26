package com.aiassist.wechat

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiassist.wechat.ai.AIReplyEngine
import com.aiassist.wechat.ai.FeedbackStore
import com.aiassist.wechat.ai.ReplyPreferences
import kotlinx.coroutines.*

@Composable
internal fun ApiSettingsCard(saved: String?, scope: CoroutineScope, onChanged: (String?) -> Unit) {
    val context = LocalContext.current
    var secret by remember { mutableStateOf("") }
    var model by remember(saved) { mutableStateOf(saved.orEmpty()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val full = Modifier.fillMaxWidth().padding(top = 8.dp)

    fun submit(test: Boolean) {
        if (busy) return
        val entered = secret.trim()
        val modelId = model.trim()
        busy = true
        message = if (test) "正在测试连接…" else "正在保存…"
        scope.launch {
            try {
                val config = withContext(Dispatchers.IO) {
                    val key = entered.ifEmpty { if (saved != null) ArkSettings.read(context)?.key.orEmpty() else "" }
                    runCatching { ArkConfig(key, modelId) }.getOrNull()
                }
                if (config == null) {
                    message = "请检查 API Key 和视觉模型 ID，不能填网址或带空格。"
                } else if (test) {
                    message = AIReplyEngine.testConnection(config) ?: "连接成功，文本请求正常。"
                } else {
                    withContext(Dispatchers.IO) { ArkSettings.save(context, config) }
                    secret = ""
                    model = modelId
                    onChanged(modelId)
                    message = "配置已保存到本机。"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "无法保存，请检查本机安全存储。"
            } finally {
                busy = false
            }
        }
    }

    AppCard(px = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("火山方舟", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(if (saved == null) "未配置" else "已配置", fontSize = 13.sp, color = muted)
        }
        OutlinedTextField(secret, { secret = it; message = "" }, full, enabled = !busy,
            label = { Text("API Key") }, placeholder = { Text(if (saved != null) "留空沿用已保存的密钥" else "粘贴你的 API Key") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(), singleLine = true)
        OutlinedTextField(model, { model = it; message = "" }, full, enabled = !busy,
            label = { Text("视觉模型 ID 或接入点 ID") }, placeholder = { Text("模型 ID 或 ep-…") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), singleLine = true)
        Text("密钥仅加密保存在本机。测试会向火山方舟发送一次简短文本，可能产生少量费用。",
            modifier = full, fontSize = 12.sp, lineHeight = 18.sp, color = muted)
        if (message.isNotEmpty()) Text(message, modifier = full, fontSize = 13.sp)
        Row(full, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { submit(true) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("测试连接") }
            Button(onClick = { submit(false) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("保存配置") }
        }
        if (saved != null || ArkSettings.hasSaved(context)) TextButton(
            onClick = { confirmClear = true }, enabled = !busy, modifier = Modifier.align(Alignment.End)
        ) { Text("清除配置", color = MaterialTheme.colorScheme.error) }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
        title = { Text("清除 API 配置？") },
        text = { Text("清除后将停止悬浮助手，重新填写密钥和模型 ID 后才能分析。") },
        confirmButton = { TextButton(onClick = {
            confirmClear = false
            busy = true
            scope.launch {
                try {
                    AIReplyEngine.cancelRequest()
                    withContext(Dispatchers.IO) { ArkSettings.clear(context) }
                    secret = ""; model = ""; message = "配置已清除"
                    onChanged(null)
                } catch (_: Exception) { message = "清除失败，请重试。" }
                finally { busy = false }
            }
        }) { Text("确认清除") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } })
}

@Composable
internal fun LocalTools() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var panel by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    AppCard(px = 20.dp) {
        NativeRow("收藏的回复") { panel = "收藏的回复" }
        NativeRow("反馈统计", divider = false) { panel = "反馈统计" }
    }
    if (panel.isEmpty()) return
    val favorites = panel == "收藏的回复"
    AlertDialog(onDismissRequest = { panel = "" }, title = { Text(panel) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            if (favorites) {
                val list = FeedbackStore.all(context)
                if (list.isEmpty()) Text("还没有收藏的回复")
                list.forEach { reply ->
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(reply))
                        Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                    }) { Text(reply) }
                }
            } else Text(ReplyPreferences.summary(context))
        } }, confirmButton = { TextButton(onClick = { panel = "" }) { Text("关闭") } },
        dismissButton = { TextButton(onClick = { confirm = true }) { Text("清空") } })
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("清空$panel？") },
        confirmButton = { TextButton(onClick = {
            if (favorites) FeedbackStore.clear(context) else ReplyPreferences.clearFeedback(context)
            panel = ""; confirm = false
        }) { Text("确认清空") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}
