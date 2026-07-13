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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Surface
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import com.aiassist.wechat.ai.DisplaySettings
import com.aiassist.wechat.ai.MbtiType
import com.aiassist.wechat.ai.Profile
import com.aiassist.wechat.ai.ProfileStore
import com.aiassist.wechat.ai.PursuitStage
import com.aiassist.wechat.ai.UserStyle
import com.aiassist.wechat.overlay.FloatingWindowService
import com.aiassist.wechat.ui.theme.WechatAIAssistTheme
import android.content.ClipboardManager
import android.content.ClipData
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // 如果是从相册分享进来的图片，转发给 ImagePickerActivity 处理
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            val uri = intent.getParcelableExtra<android.os.Parcelable>(Intent.EXTRA_STREAM) as? Uri
            if (uri != null) {
                startFloatingServiceIfNeeded()
                val pick = Intent(this, ImagePickerActivity::class.java).apply {
                    action = Intent.ACTION_SEND
                    putExtra(Intent.EXTRA_STREAM, uri)
                }
                startActivity(pick)
                finish()
                return
            }
        }

        val showActivation = intent?.getBooleanExtra("show_activation", false) == true
        val showWechat = intent?.getBooleanExtra("show_wechat", false) == true

        setContent {
            WechatAIAssistTheme {
                var showDeveloper by remember { mutableStateOf(false) }

                if (showDeveloper) {
                    DeveloperScreen(onBack = { showDeveloper = false })
                } else {
                    MainScreen(
                        scrollToActivation = showActivation,
                        initialShowWechat = showWechat,
                        onDevAccess = { showDeveloper = true },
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
    }

    private fun startFloatingServiceIfNeeded() {
        if (FloatingWindowService.instance == null) {
            startService(Intent(this, FloatingWindowService::class.java))
        }
    }
}

// ── 设计常量 ──────────────────────────────────────────────────────────
private val cInk     = Color(0xFF111827)
private val cMuted   = Color(0xFF6B7280)
private val cHair    = Color(0xFFE5E7EB)
private val cSurface = Color(0xFFF8FAFC)
private val cBrand   = Color(0xFF2563EB)
private val cCard    = Color.White
private val cSuccess = Color(0xFF059669)
private val cWarn    = Color(0xFFD97706)
private val cSoftBlue = Color(0xFFEFF6FF)
private val cSoftGreen = Color(0xFFECFDF5)
private val cSoftRed = Color(0xFFFEF2F2)

@Composable
fun MainScreen(
    onRequestOverlay: () -> Unit,
    onStartFloating: () -> Unit,
    onStopFloating: () -> Unit,
    scrollToActivation: Boolean = false,
    initialShowWechat: Boolean = false,
    onDevAccess: () -> Unit = {}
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
    var autoCount by remember { mutableStateOf(UserStyle.getAutoList(context).size) }
    var activationCode by remember { mutableStateOf("") }
    var activationMsg by remember { mutableStateOf("") }
    var activationInFlight by remember { mutableStateOf(false) }
    val activationScope = rememberCoroutineScope()
    var showActivationInput by remember { mutableStateOf(scrollToActivation) }
    var subRefreshKey by remember { mutableStateOf(0) }
    var showWechatDialog by remember { mutableStateOf(initialShowWechat) }
    var showChatProfile by remember { mutableStateOf(DisplaySettings.get(context, DisplaySettings.CHAT_PROFILE)) }

    var versionTapCount by remember { mutableStateOf(0) }
    var lastTapMs by remember { mutableStateOf(0L) }
    var showPassDialog by remember { mutableStateOf(false) }
    var passInput by remember { mutableStateOf("") }
    var passError by remember { mutableStateOf(false) }

    val px = 20.dp

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = cSurface
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            BrandHeader(px = px)

            Spacer(Modifier.height(12.dp))

            SubscriptionStrip(
                context = context, refreshKey = subRefreshKey,
                showActivationInput = showActivationInput,
                activationCode = activationCode, activationMsg = activationMsg,
                activationInFlight = activationInFlight,
                onSubscribe = { showWechatDialog = true },
                onToggleActivation = { showActivationInput = !showActivationInput; activationMsg = "" },
                onCodeChange = { activationCode = it },
                onActivate = {
                    if (!activationInFlight) {
                        activationInFlight = true
                        activationMsg = "正在兑换..."
                        activationScope.launch {
                            val result = SubscriptionManager.activateCode(context, activationCode)
                            activationMsg = result.message
                            if (result == SubscriptionManager.ActivationResult.SUCCESS) {
                                activationCode = ""; showActivationInput = false; subRefreshKey++
                            }
                            activationInFlight = false
                        }
                    }
                }, px = px
            )

            Spacer(Modifier.height(8.dp))

            FloatingControlCard(
                px = px,
                overlayGranted = overlayGranted.value,
                floatingRunning = floatingRunning.value,
                onRequestOverlay = onRequestOverlay,
                onStartFloating = onStartFloating,
                onStopFloating = onStopFloating
            )

            Spacer(Modifier.height(8.dp))

            ValuePreviewCard(px = px)

            Spacer(Modifier.height(8.dp))

            DisplaySettingsCard(
                px = px,
                onSettingChanged = { key, value ->
                    if (key == DisplaySettings.CHAT_PROFILE) showChatProfile = value
                }
            )

            if (showChatProfile) {
                Spacer(Modifier.height(8.dp))

                // ── 聊天对象卡 ───────────────────────────────────────────
                ProfileSectionMinimal(px = px)
            }

            Spacer(Modifier.height(8.dp))

            VoiceStyleCard(
                px = px,
                styleText = styleText,
                styleSaved = styleSaved,
                autoCount = autoCount,
                onTextChange = { styleText = it; styleSaved = false },
                onClearAuto = { UserStyle.clearAuto(context); autoCount = 0 },
                onSave = { UserStyle.set(context, styleText); styleSaved = true }
            )

            Spacer(Modifier.height(20.dp))

            // 版本号
            Text(
                text = "聊天军师 v${BuildConfig.VERSION_NAME}",
                fontSize = 10.sp, color = Color(0xFFBBBBCC),
                textAlign = TextAlign.Center, letterSpacing = 1.sp,
                modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp).clickable {
                    val now = System.currentTimeMillis()
                    if (now - lastTapMs > 2500) versionTapCount = 0
                    versionTapCount++; lastTapMs = now
                    if (versionTapCount >= 5) { versionTapCount = 0; showPassDialog = true }
                }
            )
        }
    }

    // 微信联系弹窗
    if (showWechatDialog) {
        data class Plan(val label: String, val price: String, val hint: String)
        val plans = listOf(
            Plan("月付", "¥28", "我要订聊天军师月付 ¥28"),
            Plan("季度", "¥58", "我要订聊天军师季度 ¥58"),
            Plan("半年", "¥98", "我要订聊天军师半年 ¥98"),
        )
        var selectedPlan by remember { mutableStateOf<Plan?>(null) }
        var wechatCopied by remember { mutableStateOf(false) }
        var hintCopied by remember { mutableStateOf(false) }
        val cm = context.getSystemService(ClipboardManager::class.java)

        AlertDialog(
            onDismissRequest = { showWechatDialog = false },
            containerColor = Color.White,
            title = {
                Column {
                    Text("订阅聊天军师", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = cInk)
                    Spacer(Modifier.height(4.dp))
                    Text("开通后即可使用悬浮分析和 AI 回复建议", fontSize = 12.sp, color = cMuted)
                }
            },
            text = {
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        plans.forEach { plan ->
                            val sel = selectedPlan == plan
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) cInk else cSurface)
                                    .border(1.dp, if (sel) cInk else cHair, RoundedCornerShape(8.dp))
                                    .clickable { selectedPlan = plan; hintCopied = false }
                                    .padding(vertical = 13.dp, horizontal = 4.dp)
                            ) {
                                Text(plan.label, fontSize = 10.sp,
                                    color = if (sel) Color(0xAAFFFFFF) else cMuted)
                                Spacer(Modifier.height(4.dp))
                                Text(plan.price, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                                    color = if (sel) Color.White else cInk)
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // 微信号
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .background(cSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, cHair, RoundedCornerShape(8.dp))
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(SubscriptionManager.WECHAT_ID, fontSize = 16.sp,
                            fontWeight = FontWeight.Bold, color = cInk,
                            modifier = Modifier.weight(1f), letterSpacing = 1.sp)
                        TextButton(onClick = {
                            cm.setPrimaryClip(ClipData.newPlainText("wechat", SubscriptionManager.WECHAT_ID))
                            wechatCopied = true
                        }) {
                            Text(if (wechatCopied) "已复制 ✓" else "复制微信号", fontSize = 12.sp,
                                color = if (wechatCopied) cSuccess else cBrand)
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // 发送提示语
                    if (selectedPlan != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .background(cSoftBlue, RoundedCornerShape(8.dp))
                                .border(1.dp, Color(0xFFD8E7FF), RoundedCornerShape(8.dp))
                                .clickable {
                                    cm.setPrimaryClip(ClipData.newPlainText("hint", selectedPlan!!.hint))
                                    hintCopied = true
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text(selectedPlan!!.hint, fontSize = 13.sp, color = cBrand,
                                modifier = Modifier.weight(1f))
                            Text(if (hintCopied) "✓" else "复制", fontSize = 12.sp,
                                color = if (hintCopied) cSuccess else cMuted)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("添加微信后，把上面这句话发给我", fontSize = 11.sp, color = cMuted)
                    } else {
                        Text("选择套餐后，发给我一句话就搞定", fontSize = 11.sp, color = cMuted)
                    }

                    Spacer(Modifier.height(6.dp))
                    Text("收款后当天发送激活码", fontSize = 11.sp, color = cMuted)
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showWechatDialog = false }) {
                    Text("关闭", color = cMuted)
                }
            }
        )
    }

    // 开发者密码弹窗
    if (showPassDialog) {
        AlertDialog(
            onDismissRequest = { showPassDialog = false; passInput = ""; passError = false },
            containerColor = Color.White,
            title = { Text("开发者入口", fontSize = 16.sp, fontWeight = FontWeight.Medium) },
            text = {
                Column {
                    OutlinedTextField(
                        value = passInput,
                        onValueChange = { passInput = it; passError = false },
                        label = { Text("密码") }, singleLine = true, isError = passError,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (passError) Text("密码错误", fontSize = 12.sp, color = Color(0xFFDC2626),
                        modifier = Modifier.padding(top = 4.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (passInput == "7youling") { showPassDialog = false; passInput = ""; onDevAccess() }
                    else passError = true
                }) { Text("进入", color = cInk) }
            },
            dismissButton = {
                TextButton(onClick = { showPassDialog = false; passInput = "" }) {
                    Text("取消", color = cMuted)
                }
            }
        )
    }
}

@Composable
fun BrandHeader(px: androidx.compose.ui.unit.Dp) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = px, end = px, top = 34.dp, bottom = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "聊天军师",
                fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold,
                color = cInk
            )
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = cSoftBlue,
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFD8E7FF))
            ) {
                Text(
                    "AI 回复助手",
                    fontSize = 11.sp,
                    color = cBrand,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "截图微信聊天，5 秒拿到分析和三句可直接发送的回复。",
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = cMuted
        )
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
            Column(Modifier.weight(1f)) {
                Text("悬浮助手", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cInk)
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        !overlayGranted -> "授权后可在微信上方唤起分析面板"
                        floatingRunning -> "已就绪，截图后点悬浮按钮开始分析"
                        else -> "启动后会显示一个极简悬浮按钮"
                    },
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = cMuted
                )
            }
            Spacer(Modifier.width(14.dp))
            when {
                !overlayGranted -> PrimarySmallButton("授权", onRequestOverlay)
                floatingRunning -> Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = cSoftGreen,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFCDEBDD)),
                    modifier = Modifier.clickable { onStopFloating() }
                ) {
                    Text(
                        "运行中",
                        fontSize = 12.sp,
                        color = cSuccess,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
                else -> PrimarySmallButton("启动", onStartFloating)
            }
        }
    }
}

@Composable
fun PrimarySmallButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = cInk),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ValuePreviewCard(px: androidx.compose.ui.unit.Dp) {
    AppCard(px = px) {
        Text("一次截图，三种输出", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cInk)
        Spacer(Modifier.height(10.dp))
        listOf(
            "01" to "判断对方情绪和当前关系节奏",
            "02" to "指出这轮对话的机会和风险",
            "03" to "生成三句短、自然、可复制的回复"
        ).forEachIndexed { index, item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = if (index < 2) 9.dp else 0.dp)
            ) {
                Text(
                    item.first,
                    fontSize = 11.sp,
                    color = cBrand,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(30.dp)
                )
                Text(item.second, fontSize = 13.sp, color = cInk, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(cSurface, RoundedCornerShape(8.dp))
                .border(1.dp, cHair, RoundedCornerShape(8.dp))
                .padding(12.dp)
        ) {
            Column {
                Text("示例回复", fontSize = 11.sp, color = cMuted)
                Spacer(Modifier.height(4.dp))
                Text("先别急着解释。问她一句：那你当时怎么想的？", fontSize = 13.sp, color = cInk)
            }
        }
    }
}

@Composable
fun VoiceStyleCard(
    px: androidx.compose.ui.unit.Dp,
    styleText: String,
    styleSaved: Boolean,
    autoCount: Int,
    onTextChange: (String) -> Unit,
    onClearAuto: () -> Unit,
    onSave: () -> Unit
) {
    AppCard(px = px) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("说话风格", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cInk)
                Text("让建议更像你本人会发的话", fontSize = 12.sp, color = cMuted)
            }
            if (autoCount > 0) {
                Surface(shape = RoundedCornerShape(8.dp), color = cSoftBlue) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                    ) {
                        Text("$autoCount 条", fontSize = 11.sp, color = cBrand)
                        Spacer(Modifier.width(6.dp))
                        Text("清空", fontSize = 11.sp, color = cMuted, modifier = Modifier.clickable { onClearAuto() })
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = styleText,
            onValueChange = onTextChange,
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 4,
            placeholder = {
                Text("比如：哈哈确实\n今天吃啥\n行，晚点说", color = Color(0xFF9CA3AF), fontSize = 13.sp)
            },
            shape = RoundedCornerShape(8.dp)
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (styleSaved) {
                Text("已保存", fontSize = 12.sp, color = cSuccess, modifier = Modifier.padding(end = 12.dp))
            }
            Button(
                onClick = onSave,
                colors = ButtonDefaults.buttonColors(containerColor = cInk),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp)
            ) {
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
        Item("情绪",        DisplaySettings.EMOTION),
        Item("时间线",      DisplaySettings.TIMELINE),
        Item("注意",        DisplaySettings.WARNING),
        Item("分析",        DisplaySettings.ANALYSIS),
        Item("草稿评审",    DisplaySettings.DRAFT),
        Item("聊天对象",    DisplaySettings.CHAT_PROFILE),
    )

    val states = remember {
        items.map { mutableStateOf(DisplaySettings.get(context, it.key)) }
    }

    AppCard(px = px) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
            Text("输出设置", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = cInk, modifier = Modifier.weight(1f))
            Text("回复始终显示", fontSize = 11.sp, color = cMuted)
        }

        @OptIn(ExperimentalMaterial3Api::class)
        items.forEachIndexed { i, item ->
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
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
                            checkedTrackColor = cInk,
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
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = px),
        colors = CardDefaults.cardColors(containerColor = cCard),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, cHair),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp), content = content)
    }
}

@Composable
fun SubscriptionStrip(
    context: android.content.Context,
    refreshKey: Int,
    showActivationInput: Boolean,
    activationCode: String,
    activationMsg: String,
        activationInFlight: Boolean,
    onSubscribe: () -> Unit,
    onToggleActivation: () -> Unit,
    onCodeChange: (String) -> Unit,
    onActivate: () -> Unit,
    px: androidx.compose.ui.unit.Dp = 28.dp
) {
    val isSubActive= remember(refreshKey) { SubscriptionManager.isSubscriptionActive(context) }
    val subDays    = remember(refreshKey) { SubscriptionManager.subscriptionDaysLeft(context) }

    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = px),
        colors = CardDefaults.cardColors(containerColor = if (isSubActive) cSoftGreen else cCard),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (isSubActive) Color(0xFFCDEBDD) else cHair),
        elevation = CardDefaults.cardElevation(0.dp),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            isSubActive -> "订阅有效"
                            else        -> "需要订阅"
                        },
                        fontSize = 13.sp,
                        color = if (isSubActive) cSuccess else cInk,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            isSubActive -> "剩余 $subDays 天"
                            else        -> SubscriptionManager.PRICE_LABEL
                        },
                        fontSize = 13.sp,
                        color = cMuted
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    PrimarySmallButton(if (isSubActive) "续费" else "订阅", onSubscribe)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (showActivationInput) "取消" else "有激活码",
                        fontSize = 11.sp, color = cMuted,
                        modifier = Modifier.clickable { onToggleActivation() }
                    )
                }
            }

            if (showActivationInput) {
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = activationCode, onValueChange = onCodeChange,
                    placeholder = { Text("XXXX-XXXX", color = Color(0xFF9CA3AF)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedTextColor = cInk,
                        unfocusedTextColor = cInk,
                        focusedBorderColor = cInk,
                        unfocusedBorderColor = cHair
                    ),
                    shape = RoundedCornerShape(8.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(
                        fontSize = 16.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Medium
                    )
                )
                if (activationMsg.isNotBlank()) {
                    Text(activationMsg, fontSize = 12.sp,
                        color = if (activationMsg.contains("成功")) cSuccess else Color(0xFFDC2626),
                        modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onActivate, enabled = !activationInFlight, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = cInk),
                    shape = RoundedCornerShape(8.dp)
                ) { Text(if (activationInFlight) "兑换中..." else "激活", fontSize = 14.sp, color = Color.White) }
            }
        }
    }
}

@Composable
fun ProfileSectionMinimal(
    px: androidx.compose.ui.unit.Dp = 16.dp
) {
    val context = LocalContext.current
    var profiles by remember { mutableStateOf(ProfileStore.getAll(context)) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showAdd by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newMbti by remember { mutableStateOf(MbtiType.ENFP) }
    var newStage by remember { mutableStateOf(PursuitStage.WARMING) }
    var mbtiExpanded by remember { mutableStateOf(false) }
    var stageExpanded by remember { mutableStateOf(false) }
    val currentId = ProfileStore.getCurrentId(context)
    var isEditing by remember { mutableStateOf(false) }  // 编辑模式
    var editingProfileId by remember { mutableStateOf<String?>(null) }  // 正在编辑哪个
    var editName by remember { mutableStateOf("") }
    var editMbti by remember { mutableStateOf(MbtiType.ENFP) }
    var editStage by remember { mutableStateOf(PursuitStage.WARMING) }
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
                Text("点击下方添加第一个聊天对象", fontSize = 12.sp, color = cMuted)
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
                        Text(profile.mbti.label, fontSize = 10.sp, color = cBrand,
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
                                Text(editMbti.label, fontSize = 13.sp)
                            }
                            DropdownMenu(editMbtiExpanded, { editMbtiExpanded = false }) {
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
                            Text(newMbti.label, fontSize = 13.sp)
                        }
                        DropdownMenu(expanded = mbtiExpanded, onDismissRequest = { mbtiExpanded = false }) {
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


@Composable
fun DeveloperScreen(onBack: () -> Unit) {
    val context = LocalContext.current

    data class CodeItem(val label: String, val code: String)

    fun freshCodes() = buildList {
        repeat(5) { add(CodeItem("30天", SubscriptionManager.generateCode(30))) }
        add(CodeItem("90天",  SubscriptionManager.generateCode(90)))
        add(CodeItem("180天", SubscriptionManager.generateCode(180)))
    }

    var codes by remember { mutableStateOf(freshCodes()) }
    var copiedIdx by remember { mutableStateOf(-1) }

    fun copyText(text: String, idx: Int) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("code", text))
        copiedIdx = idx
    }

    Scaffold(
        topBar = {
            @OptIn(ExperimentalMaterial3Api::class)
            TopAppBar(
                title = { Text("开发者工具") },
                navigationIcon = { TextButton(onClick = onBack) { Text("← 返回") } }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(8.dp))
            Text("激活码列表", fontSize = 13.sp, color = Color.Gray)
            Text("每次进入此页面或点【重新生成】，码都会刷新。用完一个码就打勾记录，不要重复发。",
                fontSize = 11.sp, color = Color.Gray, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))

            codes.forEachIndexed { idx, item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .background(Color(0xFFF7F7F8), RoundedCornerShape(10.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    // 时长标签
                    Text(
                        item.label,
                        fontSize = 11.sp,
                        color = Color.White,
                        modifier = Modifier
                            .background(
                                if (item.label == "30天") Color(0xFF2563EB)
                                else if (item.label == "90天") Color(0xFF7C3AED)
                                else Color(0xFF059669),
                                RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    // 激活码
                    Text(
                        item.code,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF111111),
                        modifier = Modifier.weight(1f),
                        letterSpacing = 1.sp
                    )
                    // 复制按钮
                    TextButton(onClick = { copyText(item.code, idx) }) {
                        Text(
                            if (copiedIdx == idx) "已复制 ✓" else "复制",
                            fontSize = 12.sp,
                            color = if (copiedIdx == idx) Color(0xFF059669) else Color(0xFF2563EB)
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Button(
                onClick = { codes = freshCodes(); copiedIdx = -1 },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111111))
            ) {
                Text("重新生成全部激活码")
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "⚠️ 每个激活码只能激活一台设备，请妥善保管，不要截图外传",
                fontSize = 11.sp, color = Color(0xFFD97706),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
            )
        }
    }
}

// StepCard 已内嵌入 MainScreen，此处保留空函数兼容旧引用
@Composable
fun StepCard() {}



