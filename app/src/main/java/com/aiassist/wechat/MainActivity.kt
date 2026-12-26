package com.aiassist.wechat

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Surface
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import com.aiassist.wechat.ai.DisplaySettings
import com.aiassist.wechat.ai.MbtiType
import com.aiassist.wechat.ai.Profile
import com.aiassist.wechat.ai.ProfileStore
import com.aiassist.wechat.ai.PursuitStage
import com.aiassist.wechat.ai.UserStyle
import com.aiassist.wechat.overlay.FloatingWindowService
import com.aiassist.wechat.ui.theme.WechatAIAssistTheme
import kotlinx.coroutines.launch
import androidx.core.view.WindowCompat

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.aiassist.wechat.ai.AIReplyEngine.appContext = applicationContext
        val interfaceStyle = AppearancePreferences.style(this)
        val auroraStyle = interfaceStyle == AppearancePreferences.STYLE_AURORA
        applyMainPalette(interfaceStyle)
        applyNativePalette(interfaceStyle)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !auroraStyle
            isAppearanceLightNavigationBars = !auroraStyle
        }

        setContent {
            WechatAIAssistTheme(
                darkTheme = auroraStyle,
                soft3dTheme = interfaceStyle == AppearancePreferences.STYLE_ISOMETRIC
            ) {
                MainScreen(
                    onRequestOverlay = {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    },
                    onStartFloating = { startFloatingServiceIfNeeded() },
                    onStopFloating = { stopService(Intent(this, FloatingWindowService::class.java)) }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        FloatingWindowService.setMainScreenVisible(true)
    }

    override fun onStop() {
        FloatingWindowService.setMainScreenVisible(false)
        super.onStop()
    }

    private fun startFloatingServiceIfNeeded() {
        if (FloatingWindowService.instance == null && Settings.canDrawOverlays(this)) {
            startForegroundService(Intent(this, FloatingWindowService::class.java))
        }
    }
}

// ── 设计常量 ──────────────────────────────────────────────────────────
private var cInk     = Color(0xFF111827)
private var cMuted   = Color(0xFF6B7280)
private var cHair    = Color(0xFFE5E7EB)
private var cSurface = Color(0xFFF8FAFC)
private var cBrand   = Color(0xFF2563EB)
private var cCard    = Color.White
private var cSuccess = Color(0xFF059669)
private var cWarn    = Color(0xFFD97706)
private var cSoftBlue = Color(0xFFEFF6FF)
private var cSoftGreen = Color(0xFFECFDF5)
private var cSoftRed = Color(0xFFFEF2F2)
private var appBackdrop = Brush.verticalGradient(listOf(Color.White, Color(0xFFF8FAFC)))
private var glassBrush = Brush.linearGradient(listOf(Color.White, Color(0xFFF8FAFC)))
private var activeInterfaceStyle = AppearancePreferences.STYLE_CLASSIC

private fun applyMainPalette(style: Int) {
    activeInterfaceStyle = style
    if (style == AppearancePreferences.STYLE_AURORA) {
        cInk = Color(0xFFF7F5FF); cMuted = Color(0xFFA8A4BB); cHair = Color(0xFF34304A)
        cSurface = Color(0xFF171426); cBrand = Color(0xFF8C7CFF); cCard = Color(0xCC1A1730)
        cSuccess = Color(0xFF68E0B0); cWarn = Color(0xFFFFBF69)
        cSoftBlue = Color(0x332D6BFF); cSoftGreen = Color(0x3327C78D); cSoftRed = Color(0x33EF5B78)
        appBackdrop = Brush.verticalGradient(listOf(Color(0xFF07070C), Color(0xFF100C20), Color(0xFF090A12)))
        glassBrush = Brush.linearGradient(listOf(Color(0xD9272148), Color(0xB9131935), Color(0xC51A1430)))
    } else if (style == AppearancePreferences.STYLE_ISOMETRIC) {
        cInk = Color(0xFF252039); cMuted = Color(0xFF726C84); cHair = Color(0xFFD7CFF0)
        cSurface = Color(0xFFF1ECFF); cBrand = Color(0xFF7659D6); cCard = Color(0xFFF8F5FF)
        cSuccess = Color(0xFF2F9C78); cWarn = Color(0xFFD3823D)
        cSoftBlue = Color(0xFFE8E1FF); cSoftGreen = Color(0xFFDDF6EA); cSoftRed = Color(0xFFFFE5EC)
        appBackdrop = Brush.verticalGradient(listOf(Color(0xFFF2ECFF), Color(0xFFE8F4F2), Color(0xFFF7F4FF)))
        glassBrush = Brush.linearGradient(listOf(Color(0xFFFFFBFF), Color(0xFFECE5FF), Color(0xFFE2F5EE)))
    } else {
        cInk = Color(0xFF111827); cMuted = Color(0xFF6B7280); cHair = Color(0xFFE5E7EB)
        cSurface = Color(0xFFF8FAFC); cBrand = Color(0xFF2563EB); cCard = Color.White
        cSuccess = Color(0xFF059669); cWarn = Color(0xFFD97706)
        cSoftBlue = Color(0xFFEFF6FF); cSoftGreen = Color(0xFFECFDF5); cSoftRed = Color(0xFFFEF2F2)
        appBackdrop = Brush.verticalGradient(listOf(Color.White, Color(0xFFF8FAFC)))
        glassBrush = Brush.linearGradient(listOf(Color.White, Color(0xFFF8FAFC)))
    }
}

@Composable
fun MainScreen(
    onRequestOverlay: () -> Unit,
    onStartFloating: () -> Unit,
    onStopFloating: () -> Unit,
) {
    val context = LocalContext.current
    val overlayGranted = remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    val floatingRunning = remember { mutableStateOf(FloatingWindowService.instance != null) }

    // 轮询状态（每秒检查一次）
    LaunchedEffect(Unit) {
        while (true) {
            overlayGranted.value = Settings.canDrawOverlays(context)
            floatingRunning.value = FloatingWindowService.instance != null
            kotlinx.coroutines.delay(1000)
        }
    }

    var styleText by remember { mutableStateOf(UserStyle.get(context)) }
    var styleSaved by remember { mutableStateOf(styleText.isNotBlank()) }
    val scope = rememberCoroutineScope()
    var model by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        model = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            ArkSettings.read(context)?.model
        }
    }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var selectingImage by remember { mutableStateOf(false) }

    val px = 20.dp
    val homeScroll = rememberScrollState()
    val settingsScroll = rememberScrollState()
    val mainScroll = if (selectedTab == 0) homeScroll else settingsScroll

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        bottomBar = { NativeTabs(selectedTab) { selectedTab = it } }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(appBackdrop)
                .padding(padding)
                .verticalScroll(mainScroll)
        ) {
            fun openSettings() {
                selectedTab = 1
                scope.launch { settingsScroll.scrollTo(0) }
            }
            if (selectedTab == 0) {
                BrandHeader(px)
                if (model == null) AppCard(px) {
                    NativeRow("配置火山方舟", "未配置", R.drawable.ic_lucide_settings_2, divider = false) { openSettings() }
                }
                ScreenshotSection(checkReady = {
                    when {
                        model == null -> { openSettings(); false }
                        !overlayGranted.value -> { onRequestOverlay(); false }
                        selectingImage || ImagePickerActivity.isProcessing || com.aiassist.wechat.ai.AIReplyEngine.isRequesting -> {
                            android.widget.Toast.makeText(context, "正在处理中，请稍候", android.widget.Toast.LENGTH_SHORT).show(); false
                        }
                        else -> true
                    }
                }, onSelected = { uri ->
                    selectingImage = true
                    scope.launch {
                        try {
                            onStartFloating()
                            repeat(30) {
                                if (FloatingWindowService.instance == null) kotlinx.coroutines.delay(100)
                            }
                            if (FloatingWindowService.instance != null) {
                                (context as ComponentActivity).startActivityForResult(Intent(context, ImagePickerActivity::class.java).apply {
                                    data = uri; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }, 1002)
                            } else android.widget.Toast.makeText(context, "悬浮助手未启动，请重试", android.widget.Toast.LENGTH_LONG).show()
                        } finally { selectingImage = false }
                    }
                })

            FloatingControlCard(
                    px = px,
                    overlayGranted = overlayGranted.value,
                    floatingRunning = floatingRunning.value,
                    onRequestOverlay = onRequestOverlay,
                    onStartFloating = { if (model == null) openSettings() else onStartFloating() },
                    onStopFloating = onStopFloating
                )

            Spacer(Modifier.height(8.dp))

            HomeReplyPreferences()

            Spacer(Modifier.height(8.dp))

            VoiceStyleCard(
                    px = px,
                    styleText = styleText,
                    styleSaved = styleSaved,
                    onTextChange = { styleText = it; styleSaved = false },
                    onSave = { UserStyle.set(context, styleText); styleSaved = true }
                )
            } else {
                Text("设置", fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = px, vertical = 16.dp))
                ApiSettingsCard(model, scope) { saved ->
                    model = saved
                    com.aiassist.wechat.ai.AIReplyEngine.clearImageContext()
                    if (saved == null) onStopFloating()
                }
                DisplaySettingsCard(px = px) { _, _ ->
                    FloatingWindowService.instance?.reloadDisplaySettings()
                }
                AppearanceSection()
                LocalTools()
                Text("聊天军师开源版 v${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = cMuted,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp))
            }
        }
    }
}

@Composable
fun BrandHeader(px: androidx.compose.ui.unit.Dp) {
    Column(Modifier.fillMaxWidth().padding(horizontal = px, vertical = 20.dp)) {
        Text("聊天军师开源版", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = cInk)
        Text("火山方舟 · 使用自己的 API Key", fontSize = 13.sp, color = cMuted, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
fun FloatingControlCard(
    px: androidx.compose.ui.unit.Dp,
    overlayGranted: Boolean,
    floatingRunning: Boolean,
    onRequestOverlay: () -> Unit,
    onStartFloating: () -> Unit,
    onStopFloating: () -> Unit
) {
    AppCard(px = px) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("悬浮助手", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = cInk)
            Text(if (floatingRunning) "运行中" else if (overlayGranted) "已关闭" else "未授权", fontSize = 12.sp,
                color = if (floatingRunning) cSuccess else cMuted)
            Spacer(Modifier.width(8.dp))
            Switch(checked = floatingRunning, onCheckedChange = { enabled ->
                if (!overlayGranted) onRequestOverlay() else if (enabled) onStartFloating() else onStopFloating()
            }, colors = SwitchDefaults.colors(checkedTrackColor = cSuccess, checkedThumbColor = Color.White))
        }
    }
}

@Composable
fun PrimarySmallButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = cBrand),
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun VoiceStyleCard(
    px: androidx.compose.ui.unit.Dp,
    styleText: String,
    styleSaved: Boolean,
    onTextChange: (String) -> Unit,
    onSave: () -> Unit
) {
    AppCard(px = px) {
        Text("说话风格", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cInk)
        Text("贴几句你平时真实发过的话，回复会更像你", fontSize = 12.sp, color = cMuted,
            modifier = Modifier.padding(top = 3.dp))
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = styleText,
            onValueChange = onTextChange,
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 4,
            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
            placeholder = {
                Text("比如：哈哈确实\n行，晚点说", color = Color(0xFF9CA3AF), fontSize = 13.sp)
            },
            shape = RoundedCornerShape(8.dp)
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (styleSaved) {
                Text("已保存", fontSize = 12.sp, color = cSuccess, modifier = Modifier.padding(end = 12.dp))
            }
            TextButton(
                onClick = onSave,
                colors = ButtonDefaults.textButtonColors(contentColor = NativeBlue),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp)
            ) {
                NativeIcon(R.drawable.ic_lucide_save)
                Spacer(Modifier.width(6.dp))
                Text("保存", fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun DisplaySettingsCard(
    px: androidx.compose.ui.unit.Dp,
    onSettingChanged: (String, Boolean) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current

    data class Item(val label: String, val key: String)
    val items = listOf(
        Item("分析",        DisplaySettings.ANALYSIS),
        Item("情绪",        DisplaySettings.EMOTION),
        Item("时间线",      DisplaySettings.TIMELINE),
        Item("注意事项",    DisplaySettings.WARNING),
        Item("草稿评审",    DisplaySettings.DRAFT),
        Item("聊天对象",    DisplaySettings.CHAT_PROFILE),
        Item("回复反馈",    DisplaySettings.FEEDBACK),
    )

    val states = remember {
        items.map { mutableStateOf(DisplaySettings.get(context, it.key)) }
    }

    AppCard(px = px) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
            Text("输出内容", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = cInk, modifier = Modifier.weight(1f))
            Text("回复始终显示", fontSize = 11.sp, color = cMuted)
        }

        @OptIn(ExperimentalMaterial3Api::class)
        items.forEachIndexed { i, item ->
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(item.label, fontSize = 13.sp, color = cInk, modifier = Modifier.weight(1f))
                    Switch(
                        checked = states[i].value,
                        onCheckedChange = { v ->
                            states[i].value = v
                            DisplaySettings.set(context, item.key, v)
                            onSettingChanged(item.key, v)
                        },
                        modifier = Modifier.scale(0.8f),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = NativeBlue,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = cHair
                        )
                    )
                }
            }
            if (i < items.size - 1)
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(cHair))
        }
    }
}

@Composable
fun AppCard(
    px: androidx.compose.ui.unit.Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val depth = if (activeInterfaceStyle == AppearancePreferences.STYLE_ISOMETRIC) 8.dp else 0.dp
    Column(Modifier.fillMaxWidth().padding(horizontal = px, vertical = 7.dp)
        .shadow(depth, RoundedCornerShape(16.dp), ambientColor = Color(0x337659D6), spotColor = Color(0x337659D6))
        .background(glassBrush, RoundedCornerShape(16.dp))
        .border(1.dp, cHair, RoundedCornerShape(16.dp))
        .padding(horizontal = 16.dp, vertical = 14.dp)) {
        content()
    }
}

@Composable
fun ProfileSectionMinimal(
    px: androidx.compose.ui.unit.Dp = 16.dp,
    context: android.content.Context = LocalContext.current
) {
    var profiles by remember { mutableStateOf(ProfileStore.getAll(context)) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showAdd by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newMbti by remember { mutableStateOf<MbtiType?>(null) }
    var newStage by remember { mutableStateOf(PursuitStage.UNSPECIFIED) }
    var mbtiExpanded by remember { mutableStateOf(false) }
    var stageExpanded by remember { mutableStateOf(false) }
    val currentId = ProfileStore.getCurrentId(context)
    var isEditing by remember { mutableStateOf(false) }  // 编辑模式
    var editingProfileId by remember { mutableStateOf<String?>(null) }  // 正在编辑哪个
    var editName by remember { mutableStateOf("") }
    var editMbti by remember { mutableStateOf<MbtiType?>(null) }
    var editStage by remember { mutableStateOf(PursuitStage.UNSPECIFIED) }
    var editMbtiExpanded by remember { mutableStateOf(false) }
    var editStageExpanded by remember { mutableStateOf(false) }
    val isSelecting = isEditing && selectedIds.isNotEmpty()

    // 阶段对应颜色
    fun stageColor(stage: PursuitStage) = when (stage) {
        PursuitStage.INITIAL  -> Color(0xFFE3F2FD) to Color(0xFF1565C0)
        PursuitStage.WARMING  -> Color(0xFFFFF3E0) to Color(0xFFE65100)
        PursuitStage.FLIRTING -> Color(0xFFFCE4EC) to Color(0xFFC2185B)
        PursuitStage.DATING   -> Color(0xFFFFEBEE) to Color(0xFFB71C1C)
        PursuitStage.STABLE   -> Color(0xFFE8F5E9) to Color(0xFF2E7D32)
        PursuitStage.UNSPECIFIED -> cHair to cMuted
    }

    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = px),
        colors = CardDefaults.cardColors(containerColor = cCard),
        elevation = CardDefaults.cardElevation(0.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, cHair),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {

            // 标题栏
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("聊天对象", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    color = cInk, modifier = Modifier.weight(1f))
                if (isEditing) {
                    if (selectedIds.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                selectedIds.forEach { id -> ProfileStore.delete(context, id) }
                                if (currentId in selectedIds) ProfileStore.clearCurrentId(context)
                                profiles = ProfileStore.getAll(context)
                                selectedIds = emptySet()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFDC2626))
                        ) { Text("删除(${selectedIds.size})", fontSize = 12.sp) }
                    }
                    TextButton(
                        onClick = { isEditing = false; selectedIds = emptySet(); editingProfileId = null },
                        colors = ButtonDefaults.textButtonColors(contentColor = cBrand)
                    ) { Text("完成", fontSize = 12.sp) }
                } else {
                    TextButton(
                        onClick = { isEditing = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = cMuted)
                    ) { Text("编辑", fontSize = 12.sp) }
                }
            }

            if (profiles.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("暂无已保存对象", fontSize = 12.sp, color = cMuted)
            }

            profiles.forEachIndexed { idx, profile ->
                val isCurrent = profile.id == currentId
                val isSelected = profile.id in selectedIds
                val (stageBg, stageText) = stageColor(profile.stage)

                if (idx > 0) HorizontalDivider(color = cHair, modifier = Modifier.padding(vertical = 3.dp))
                else Spacer(Modifier.height(3.dp))

                // 单行布局
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) cSoftBlue else Color.Transparent)
                        .then(if (isEditing) Modifier.clickable {
                            selectedIds = if (isSelected) selectedIds - profile.id
                            else selectedIds + profile.id
                        } else Modifier)
                        .padding(vertical = 4.dp, horizontal = if (isSelected) 6.dp else 0.dp)
                ) {
                    // 选择圆圈（仅编辑模式）
                    if (isEditing) {
                        Box(
                            Modifier.size(20.dp)
                                .background(if (isSelected) cBrand else cHair, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) { if (isSelected) Text("✓", fontSize = 11.sp, color = Color.White) }
                        Spacer(Modifier.width(8.dp))
                    }

                    // 名字
                    Text(profile.name, fontSize = 14.sp,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        color = cInk, maxLines = 1, modifier = Modifier.weight(1f))

                    // MBTI chip
                    Surface(shape = RoundedCornerShape(6.dp), color = cSoftBlue) {
                        Text(profile.mbti?.label ?: "不设置", fontSize = 10.sp, color = cBrand,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.width(4.dp))

                    // 阶段 chip
                    Surface(shape = RoundedCornerShape(6.dp), color = stageBg) {
                        Text(profile.stage.label, fontSize = 10.sp, color = stageText,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            fontWeight = FontWeight.Medium)
                    }

                    if (isEditing) {
                        // 编辑模式：编辑单个按钮
                        TextButton(
                            onClick = {
                                editingProfileId = if (editingProfileId == profile.id) null else profile.id
                                editName = profile.name; editMbti = profile.mbti; editStage = profile.stage
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = cMuted),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) { Text(if (editingProfileId == profile.id) "取消" else "修改", fontSize = 11.sp) }
                    }
                }

                // 内联编辑表单（编辑模式下展开）
                if (isEditing && editingProfileId == profile.id) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editName, onValueChange = { editName = it },
                        placeholder = { Text("昵称", color = Color(0xFFCCCCCC)) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) {
                            OutlinedButton(onClick = { editMbtiExpanded = true }, Modifier.fillMaxWidth()) {
                                Text(editMbti?.label ?: "MBTI（可选）", fontSize = 13.sp)
                            }
                            DropdownMenu(editMbtiExpanded, { editMbtiExpanded = false }) {
                                DropdownMenuItem(text = { Text("不设置") }, onClick = { editMbti = null; editMbtiExpanded = false })
                                MbtiType.values().forEach { m ->
                                    DropdownMenuItem(text = { Text(m.label) }, onClick = { editMbti = m; editMbtiExpanded = false })
                                }
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            OutlinedButton(onClick = { editStageExpanded = true }, Modifier.fillMaxWidth()) {
                                Text(editStage.label, fontSize = 13.sp)
                            }
                            DropdownMenu(editStageExpanded, { editStageExpanded = false }) {
                                PursuitStage.values().forEach { s ->
                                    DropdownMenuItem(text = { Text(s.label) }, onClick = { editStage = s; editStageExpanded = false })
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = {
                            if (editName.isNotBlank()) {
                                ProfileStore.save(context, profile.copy(name = editName.trim(), mbti = editMbti, stage = editStage))
                                profiles = ProfileStore.getAll(context)
                                editingProfileId = null
                            }
                        }, colors = ButtonDefaults.buttonColors(containerColor = cInk),
                            shape = RoundedCornerShape(8.dp)) { Text("保存") }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }

            // 添加表单
            if (showAdd) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = cHair)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it },
                    placeholder = { Text("对象昵称", color = Color(0xFFCCCCCC)) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(onClick = { mbtiExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(newMbti?.label ?: "MBTI（可选）", fontSize = 13.sp)
                        }
                        DropdownMenu(expanded = mbtiExpanded, onDismissRequest = { mbtiExpanded = false }) {
                            DropdownMenuItem(text = { Text("不设置") }, onClick = { newMbti = null; mbtiExpanded = false })
                            MbtiType.values().forEach { m ->
                                DropdownMenuItem(text = { Text(m.label) }, onClick = { newMbti = m; mbtiExpanded = false })
                            }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(onClick = { stageExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(newStage.label, fontSize = 13.sp)
                        }
                        DropdownMenu(expanded = stageExpanded, onDismissRequest = { stageExpanded = false }) {
                            PursuitStage.values().forEach { s ->
                                DropdownMenuItem(text = { Text(s.label) }, onClick = { newStage = s; stageExpanded = false })
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { showAdd = false; newName = "" },
                        colors = ButtonDefaults.textButtonColors(contentColor = cMuted)) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        if (newName.isNotBlank()) {
                            ProfileStore.save(context, Profile(ProfileStore.newId(), newName.trim(), newMbti, newStage))
                            profiles = ProfileStore.getAll(context); showAdd = false; newName = ""
                            newMbti = null; newStage = PursuitStage.UNSPECIFIED
                        }
                    }, colors = ButtonDefaults.buttonColors(containerColor = cInk),
                        shape = RoundedCornerShape(8.dp)) { Text("保存") }
                }
            } else if (!isSelecting) {
                Spacer(Modifier.height(if (profiles.isEmpty()) 2.dp else 6.dp))
                HorizontalDivider(color = cHair)
                Spacer(Modifier.height(1.dp))
                TextButton(
                    onClick = { showAdd = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(contentColor = cMuted)
                ) { Text("＋  添加聊天对象", fontSize = 13.sp) }
            }
        }
    }
}
