package com.aiassist.wechat

import android.content.Context
import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aiassist.wechat.ai.*
import com.aiassist.wechat.overlay.FloatingWindowService
import kotlin.math.roundToInt

var NativeBlue = Color(0xFF007AFF)
    private set
private var NativeMuted = Color(0xFF686B73)
private var NativeHair = Color(0xFFE9EAED)
private var NativeText = Color(0xFF17181C)
private var NativeGlass = Color.White

fun applyNativePalette(style: Int) {
    when (style) {
        AppearancePreferences.STYLE_AURORA -> {
            NativeBlue = Color(0xFF917FFF); NativeMuted = Color(0xFFA7A2B8)
            NativeHair = Color(0xFF373149); NativeText = Color(0xFFF7F5FF); NativeGlass = Color(0xCC1A1730)
        }
        AppearancePreferences.STYLE_ISOMETRIC -> {
            NativeBlue = Color(0xFF7659D6); NativeMuted = Color(0xFF726C84)
            NativeHair = Color(0xFFD7CFF0); NativeText = Color(0xFF252039); NativeGlass = Color(0xFFF8F5FF)
        }
        else -> {
            NativeBlue = Color(0xFF007AFF); NativeMuted = Color(0xFF686B73)
            NativeHair = Color(0xFFE9EAED); NativeText = Color(0xFF17181C); NativeGlass = Color.White
        }
    }
}

@Composable fun NativeIcon(id: Int, description: String? = null, modifier: Modifier = Modifier, tint: Color = NativeBlue) {
    Icon(painterResource(id), description, modifier.size(22.dp), tint = tint)
}

@Composable fun NativeTabs(selected: Int, onSelect: (Int) -> Unit) {
    val style = AppearancePreferences.style(LocalContext.current)
    val background = when (style) {
        AppearancePreferences.STYLE_AURORA -> Color(0xF20C0B14)
        AppearancePreferences.STYLE_ISOMETRIC -> Color(0xFFF0EBFB)
        else -> Color(0xFFF9FAFC)
    }
    Column(Modifier.background(background)) {
        HorizontalDivider(color = NativeHair)
        Row(Modifier.fillMaxWidth().navigationBarsPadding()) {
            listOf("首页" to R.drawable.ic_lucide_house, "设置" to R.drawable.ic_lucide_settings_2).forEachIndexed { index, (label, icon) ->
                TextButton(onClick = { onSelect(index) }, modifier = Modifier.weight(1f).height(60.dp).semantics {
                    this.selected = selected == index
                    role = Role.Tab
                }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        NativeIcon(icon, tint = if (selected == index) NativeBlue else NativeMuted)
                        Text(label, fontSize = 11.sp, color = if (selected == index) NativeBlue else NativeMuted)
                    }
                }
            }
        }
    }
}

@Composable fun NativeRow(label: String, value: String = "", icon: Int? = null, enabled: Boolean = true,
                          divider: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { NativeIcon(icon); Spacer(Modifier.width(12.dp)) }
        Text(label, Modifier.weight(1f), fontSize = 13.sp, color = if (enabled) NativeText else NativeMuted)
        if (value.isNotEmpty()) Text(value, Modifier.widthIn(max = 110.dp), fontSize = 12.sp, color = NativeMuted,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(6.dp))
        NativeIcon(R.drawable.ic_lucide_chevron_right, tint = NativeMuted, modifier = Modifier.size(16.dp))
    }
    if (divider) HorizontalDivider(color = NativeHair, thickness = 0.5.dp)
}

@Composable fun ScreenshotSection(checkReady: () -> Boolean, onSelected: (Uri) -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onSelected(uri)
    }
    fun choose() { if (checkReady()) launcher.launch(arrayOf("image/*")) }
    val context = LocalContext.current
    val replyCount = if (ReplyPreferences.isFeelingExpressionEnabled(context)) "四" else "三"
    AppCard(px = 20.dp) {
        Text("截图分析", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = NativeText)
        Text("选择截图后，直接生成${replyCount}种回复", fontSize = 12.sp, color = NativeMuted, modifier = Modifier.padding(top = 3.dp))
        Spacer(Modifier.height(12.dp))
        Button(onClick = { choose() }, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp), shape = RoundedCornerShape(13.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NativeBlue)) {
            NativeIcon(R.drawable.ic_lucide_image_plus, tint = Color.White)
            Spacer(Modifier.width(8.dp)); Text("选择聊天截图", fontSize = 14.sp)
        }
    }
}

@Composable fun HomeReplyPreferences() {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    AppCard(px = 20.dp) {
        NativeRow("回复偏好", "可选", R.drawable.ic_lucide_settings_2, divider = false) { open = true }
    }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text("回复偏好") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { ReplyPreferencesContent(context) } },
        confirmButton = { TextButton(onClick = { open = false }) { Text("完成") } })
}

@Composable private fun ReplyPreferencesContent(context: Context) {
    var revision by remember { mutableIntStateOf(0) }
    var profilesOpen by remember { mutableStateOf(false) }
    var stageOpen by remember { mutableStateOf(false) }
    var mbtiOpen by remember { mutableStateOf(false) }
    var manageOpen by remember { mutableStateOf(false) }
    val profile = remember(revision) { ProfileStore.getCurrent(context) }
    val settings = remember { context.getSharedPreferences("ai_settings", Context.MODE_PRIVATE) }
    DisposableEffect(context) {
        val stores = listOf("profile_store", "ai_settings", "reply_preferences").map { context.getSharedPreferences(it, Context.MODE_PRIVATE) }
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        stores.forEach { it.registerOnSharedPreferenceChangeListener(listener) }
        onDispose { stores.forEach { it.unregisterOnSharedPreferenceChangeListener(listener) } }
    }
    val stage = remember(revision) { profile?.stage ?: PursuitStage.entries.getOrElse(settings.getInt("stage", PursuitStage.UNSPECIFIED.ordinal)) { PursuitStage.UNSPECIFIED } }
    val mbti = remember(revision) { if (profile != null) profile.mbti else if (settings.getBoolean("mbti_selected", false)) MbtiType.entries.getOrNull(settings.getInt("mbti", -1)) else null }
    var requirement by remember(profile?.id) { mutableStateOf(ReplyPreferences.getRequirement(context)) }
    var feelingExpression by remember(profile?.id) { mutableStateOf(ReplyPreferences.isFeelingExpressionEnabled(context)) }
    LaunchedEffect(revision) {
        requirement = ReplyPreferences.getRequirement(context)
        feelingExpression = ReplyPreferences.isFeelingExpressionEnabled(context)
    }
    fun sync() { AIReplyEngine.clearImageContext(); FloatingWindowService.instance?.reloadPreferences(); revision++ }
    fun canChangeContext(): Boolean {
        if (!AIReplyEngine.isRequesting && !ImagePickerActivity.isProcessing) return true
        android.widget.Toast.makeText(context, "请先完成或取消当前分析", android.widget.Toast.LENGTH_SHORT).show()
        return false
    }
    Column {
        NativeRow("聊天对象", profile?.name ?: "不指定") { if (canChangeContext()) profilesOpen = true }
        NativeRow("关系参考（可选）", stage.label) { if (canChangeContext()) stageOpen = true }
        NativeRow("MBTI（可选）", mbti?.label ?: "不设置") { if (canChangeContext()) mbtiOpen = true }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(FeelingExpressionMode.LABEL, fontSize = 13.sp, color = NativeText)
                Text("自然表达个人感受与互动体验", fontSize = 11.sp, color = NativeMuted)
            }
            Switch(checked = feelingExpression, onCheckedChange = { enabled ->
                if (canChangeContext()) {
                    feelingExpression = enabled
                    ReplyPreferences.setFeelingExpressionEnabled(context, enabled)
                }
            })
        }
        HorizontalDivider(color = NativeHair, thickness = 0.5.dp)
        OutlinedTextField(value = requirement, onValueChange = {
            requirement = it.take(ReplyContract.MAX_REQUIREMENT); ReplyPreferences.setRequirement(context, requirement)
        }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), label = { Text("补充需求", fontSize = 12.sp) },
            placeholder = { Text("自然一点，别太主动", fontSize = 12.sp) }, maxLines = 2,
            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp), shape = RoundedCornerShape(8.dp))
    }
    if (profilesOpen) AlertDialog(onDismissRequest = { profilesOpen = false }, title = { Text("聊天对象") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            NativeRow("不指定对象") { if (canChangeContext()) { ProfileStore.clearCurrentId(context); sync(); profilesOpen = false } }
            ProfileStore.getAll(context).forEach { item ->
                NativeRow(item.name, item.stage.label) { if (canChangeContext()) { ProfileStore.setCurrentId(context, item.id); sync(); profilesOpen = false } }
            }
        }
    }, confirmButton = { TextButton(onClick = { if (canChangeContext()) { profilesOpen = false; manageOpen = true } }) { Text("管理对象") } },
        dismissButton = { TextButton(onClick = { profilesOpen = false }) { Text("关闭") } })
    if (manageOpen) AlertDialog(onDismissRequest = { manageOpen = false; sync() }, title = { Text("管理对象") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) { ProfileSectionMinimal(px = 0.dp, context = context) }
    }, confirmButton = { TextButton(onClick = { manageOpen = false; sync() }) { Text("完成") } })
    if (stageOpen) AlertDialog(onDismissRequest = { stageOpen = false }, title = { Text("关系阶段") }, text = {
        Column { PursuitStage.entries.forEach { item -> NativeRow(item.label, if (item == stage) "当前" else "") {
            if (canChangeContext()) {
            if (profile != null) ProfileStore.save(context, profile.copy(stage = item))
            else settings.edit().putInt("stage", item.ordinal).apply()
            AIReplyEngine.currentStage = item; sync(); stageOpen = false
            }
        } } }
    }, confirmButton = { TextButton(onClick = { stageOpen = false }) { Text("关闭") } })
    if (mbtiOpen) AlertDialog(onDismissRequest = { mbtiOpen = false }, title = { Text("对方性格") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            NativeRow("不设置") {
                if (canChangeContext()) {
                if (profile != null) ProfileStore.save(context, profile.copy(mbti = null))
                else settings.edit().putBoolean("mbti_selected", false).apply()
                AIReplyEngine.currentMbti = null; sync(); mbtiOpen = false
                }
            }
            MbtiType.entries.forEach { item -> NativeRow(item.label) {
                if (canChangeContext()) {
                if (profile != null) ProfileStore.save(context, profile.copy(mbti = item))
                else settings.edit().putInt("mbti", item.ordinal).putBoolean("mbti_selected", true).apply()
                AIReplyEngine.currentMbti = item; sync(); mbtiOpen = false
                }
            } }
        }
    }, confirmButton = { TextButton(onClick = { mbtiOpen = false }) { Text("关闭") } })
}

@Composable fun AppearanceSection() {
    val context = LocalContext.current
    var size by remember { mutableFloatStateOf(AppearancePreferences.textSize(context)) }
    var height by remember { mutableIntStateOf(AppearancePreferences.height(context)) }
    var chooseHeight by remember { mutableStateOf(false) }
    var chooseStyle by remember { mutableStateOf(false) }
    var style by remember { mutableIntStateOf(AppearancePreferences.style(context)) }
    val heights = listOf("紧凑", "适中", "展开")
    val styles = listOf("简洁浅色", "幻彩玻璃", "柔彩 2.5D")
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text("显示", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("文字大小", Modifier.weight(1f), fontSize = 13.sp)
            Text("${size.roundToInt()}", color = NativeMuted, fontSize = 12.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("A", fontSize = 12.sp)
            Slider(size, onValueChange = { size = it.roundToInt().toFloat(); AppearancePreferences.setTextSize(context, size) },
                colors = SliderDefaults.colors(thumbColor = NativeBlue, activeTrackColor = NativeBlue,
                    inactiveTrackColor = NativeHair, activeTickColor = Color.White, inactiveTickColor = NativeMuted),
                valueRange = 12f..16f, steps = 3, modifier = Modifier.weight(1f).padding(horizontal = 10.dp).semantics { contentDescription = "结果文字大小" })
            Text("A", fontSize = 20.sp)
        }
        Text("今天聊得挺开心哈哈", color = NativeText, fontSize = size.sp,
            modifier = Modifier.fillMaxWidth().background(NativeGlass, RoundedCornerShape(10.dp)).padding(12.dp))
        NativeRow("界面风格", styles[style]) { chooseStyle = true }
        NativeRow("面板默认高度", heights[height]) { chooseHeight = true }
    }
    if (chooseStyle) AlertDialog(onDismissRequest = { chooseStyle = false }, title = { Text("界面风格") }, text = {
        Column {
            styles.forEachIndexed { index, label ->
                NativeRow(label, if (index == style) "当前" else "") {
                    if (index != style) {
                        style = index
                        AppearancePreferences.setStyle(context, index)
                        FloatingWindowService.instance?.reloadAppearance()
                        (context as? Activity)?.recreate()
                    }
                    chooseStyle = false
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { chooseStyle = false }) { Text("关闭") } })
    if (chooseHeight) AlertDialog(onDismissRequest = { chooseHeight = false }, title = { Text("面板默认高度") }, text = {
        Column { heights.forEachIndexed { index, label -> NativeRow(label, if (index == height) "当前" else "") {
            height = index; AppearancePreferences.setHeight(context, index); chooseHeight = false
        } } }
    }, confirmButton = { TextButton(onClick = { chooseHeight = false }) { Text("关闭") } })
}
