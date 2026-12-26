package com.aiassist.wechat.overlay

import android.animation.ValueAnimator
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.core.app.NotificationCompat
import com.aiassist.wechat.ImagePickerActivity
import com.aiassist.wechat.MainActivity
import com.aiassist.wechat.R
import com.aiassist.wechat.ReplyOptionsDialog
import com.aiassist.wechat.ArkSettings
import com.aiassist.wechat.AppearancePreferences
import com.aiassist.wechat.ai.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class FloatingWindowService : Service() {

    // ── 设计系统 ──────────────────────────────────────────────────────────
    private val aurora get() = AppearancePreferences.isAurora(this)
    private val isometric get() = AppearancePreferences.isIsometric(this)
    private fun theme(classic: String, glow: String, soft3d: String) =
        Color.parseColor(if (aurora) glow else if (isometric) soft3d else classic)
    private val cDark    get() = theme("#111111", "#090811", "#252039")
    private val cBg      get() = theme("#FFFFFF", "#F20B0A13", "#FFF8FBFF")
    private val cSurface get() = theme("#F7F7F8", "#E61A1730", "#F1ECFF")
    private val cBorder  get() = theme("#EBEBEB", "#4D756A9A", "#D7CFF0")
    private val cText1   get() = theme("#111111", "#F7F5FF", "#252039")
    private val cText2   get() = theme("#62666D", "#AAA5BD", "#726C84")
    private val cBlue    get() = theme("#007AFF", "#9B8CFF", "#7659D6")
    private val cAmber   get() = theme("#D97706", "#FFC56E", "#C87936")
    private val cAmberBg get() = theme("#FFFBEB", "#D9272033", "#FFF1D9")
    private val cRed     get() = theme("#DC2626", "#FF718A", "#D94C70")
    private val cRedBg   get() = theme("#FEF2F2", "#D92A1724", "#FFE5EC")
    private val cGreen   get() = theme("#059669", "#68E0B0", "#2F9C78")
    private val cGreenBg get() = theme("#ECFDF5", "#D9132828", "#DDF6EA")
    private val cRose    get() = theme("#D6336C", "#FF8FB8", "#C2507A")
    private val cOrange  get() = theme("#EA580C", "#FF9A6C", "#C96D46")
    private val cOrangeBg get() = theme("#FFF7ED", "#D92A1D24", "#FFEADC")

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun dpf(v: Int) = v * resources.displayMetrics.density
    private fun pill(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = 999f }
    private fun rect(color: Int, r: Int = 10) = GradientDrawable().apply { setColor(color); cornerRadius = dpf(r) }
    private fun rectStroke(color: Int, strokeColor: Int, r: Int = 10) = GradientDrawable().apply {
        setColor(color); cornerRadius = dpf(r); setStroke(1, strokeColor)
    }
    private fun glass(r: Int = 14) = when {
        aurora -> GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#F02A2250"), Color.parseColor("#EE101426"), Color.parseColor("#F01A102D")))
            .apply { cornerRadius = dpf(r); setStroke(dp(1), cBorder) }
        isometric -> GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#FFFFFBFF"), Color.parseColor("#FFF0E9FF"), Color.parseColor("#FFE5F6EF")))
            .apply { cornerRadius = dpf(r); setStroke(dp(1), cBorder) }
        else -> rectStroke(cBg, cBorder, r)
    }

    // ── 成员变量 ──────────────────────────────────────────────────────────
    private lateinit var windowManager: WindowManager
    private var suggestView: LinearLayout? = null
    private var contentLayout: LinearLayout? = null
    private var contentScroll: BoundedScrollView? = null
    private var actionBar: LinearLayout? = null
    private var resizeButton: ImageButton? = null
    private var panelExpanded = false
    private var displayedResultId: String? = null
    private var currentResult: ReplyResult? = null
    private var currentResultOwner: String? = null
    private var refreshBackup: ReplyResult? = null
    private var fabContainer: View? = null

    private var stageChip: TextView? = null
    private var mbtiChip: TextView? = null
    private var profileChip: TextView? = null
    private var fabStageLabel: TextView? = null
    private var fabMbtiLabel: TextView? = null
    private var fabProfileLabel: TextView? = null

    private var lastAnalysis: String = ""
    private var lastAnalysisOwner: String? = null
    private var showingTopics = false
    private var optionsDialog: android.app.AlertDialog? = null

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var analysisJob: Job? = null
    private val prefs by lazy { getSharedPreferences("ai_settings", Context.MODE_PRIVATE) }
    private val idleHandler = Handler(Looper.getMainLooper())
    private val idleRunnable = Runnable {
        fabContainer?.animate()?.alpha(0.65f)?.setDuration(800)?.start()
    }

    companion object {
        private const val NOTIF_ID = 1001
        private const val CHANNEL_ID = "ai_floating"
        var instance: FloatingWindowService? = null
        private var mainScreenVisible = false
        fun setMainScreenVisible(visible: Boolean) {
            mainScreenVisible = visible
            instance?.applyHostVisibility()
        }
        fun show(result: ReplyResult) { instance?.updateSuggestions(result) }
        fun showLoading() { instance?.setLoading(true) }
        fun hide() { instance?.hideWindow() }
        fun showError(msg: String) { instance?.updateError(msg) }
    }

    // ── 生命周期 ──────────────────────────────────────────────────────────

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIF_ID, buildNotification())
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        AIReplyEngine.appContext = applicationContext
        loadPrefs()
        createSuggestView()
        createFab()
        instance = this
        applyHostVisibility()
    }

    override fun onDestroy() {
        optionsDialog?.dismiss()
        ImagePickerActivity.cancelAnalysis()
        AIReplyEngine.cancelRequest()
        AIReplyEngine.clearImageContext()
        scope.cancel()
        super.onDestroy()
        instance = null
        idleHandler.removeCallbacks(idleRunnable)
        suggestView?.let { runCatching { windowManager.removeView(it) } }
        fabContainer?.let { runCatching { windowManager.removeView(it) } }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun applyHostVisibility() {
        fabContainer?.visibility = if (mainScreenVisible) View.GONE else View.VISIBLE
        if (mainScreenVisible) hideWindow()
    }

    private fun buildNotification() = run {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "聊天军师", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("聊天军师运行中")
            .setContentText("截图后点击按钮获取聊天军师回复建议")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pi).setOngoing(true).build()
    }

    // ── 建议面板 ──────────────────────────────────────────────────────────

    private fun createSuggestView() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass(16)
            clipToOutline = true
            elevation = dpf(8)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(4), 0)
            background = rect(if (aurora) Color.parseColor("#D91C1831") else cSurface, 16)
        }
        header.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_lucide_message_circle)
            imageTintList = android.content.res.ColorStateList.valueOf(cBlue)
            setPadding(dp(4), dp(12), dp(4), dp(12))
            contentDescription = "聊天军师"
        }, LinearLayout.LayoutParams(dp(30), dp(48)))
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chips.addView(iconButton(R.drawable.ic_lucide_settings_2, "回复偏好") { showPreferenceSelection() },
            LinearLayout.LayoutParams(dp(48), dp(48)))
        header.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        resizeButton = iconButton(R.drawable.ic_lucide_chevron_up, "展开面板") {
            panelExpanded = !panelExpanded
            updatePanelSize()
        }
        header.addView(resizeButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        header.addView(iconButton(R.drawable.ic_lucide_x, "关闭建议") {
            hideWindow()
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        layout.addView(header, mp())
        divider(layout)

        val scroll = BoundedScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, mp())
        layout.addView(scroll, mp())
        contentScroll = scroll
        contentLayout = content

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(cSurface)
            setPadding(dp(5), dp(7), dp(5), dp(9))
            visibility = View.GONE
        }
        fun action(label: String, icon: Int, colorIndex: Int, onClick: (View) -> Unit) {
            val button = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                contentDescription = label
                tooltipText = label
                // Flat toolbar: the reply cards are the focus, not the buttons.
                background = rect(Color.TRANSPARENT, 12)
                applyPressMotion(this)
                setOnClickListener { onClick(it) }
            }
            button.addView(ImageView(this).apply {
                setImageResource(icon)
                imageTintList = android.content.res.ColorStateList.valueOf(actionIconColor(colorIndex))
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(1), dp(1), dp(1), dp(1))
            }, LinearLayout.LayoutParams(dp(22), dp(22)))
            button.addView(TextView(this).apply {
                text = label
                textSize = 10.5f
                maxLines = 1
                gravity = Gravity.CENTER
                includeFontPadding = false
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(if (aurora) cText1 else cText2)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(17)).apply {
                topMargin = dp(4)
            })
            toolbar.addView(button, LinearLayout.LayoutParams(0, dp(50), 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        }
        action("加截图", R.drawable.ic_lucide_image_plus, 0) { addScreenshot() }
        action("换一批", R.drawable.ic_lucide_refresh_cw, 1) { regenerate() }
        action("补充需求", R.drawable.ic_lucide_pencil, 2) {
            if (!AIReplyEngine.canRequest() || ImagePickerActivity.isProcessing) {
                toast("请先完成当前分析")
            } else {
                optionsDialog?.dismiss()
                optionsDialog = ReplyOptionsDialog.show(this, overlay = true) { regenerate() }
            }
        }
        action("更多", R.drawable.ic_lucide_grid_2x2, 3) { anchor ->
            PopupMenu(this, anchor).apply {
                menu.add("新话题").setOnMenuItemClickListener { changeTopic(); true }
                show()
            }
        }
        layout.addView(toolbar, mp())
        actionBar = toolbar

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.BOTTOM }
        suggestView = layout
        windowManager.addView(layout, params)
        layout.visibility = View.GONE
    }

    private fun iconButton(icon: Int, label: String, action: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon)
        imageTintList = android.content.res.ColorStateList.valueOf(cText2)
        setBackgroundColor(Color.TRANSPARENT)
        contentDescription = label
        tooltipText = label
        setPadding(dp(15), dp(15), dp(15), dp(15))
        setOnClickListener { action() }
    }

    private fun optionButtonBackground(selected: Boolean): GradientDrawable {
        val colors = when {
            isometric && selected -> intArrayOf(Color.parseColor("#FFE2D9FF"), Color.parseColor("#FFD7F2E7"))
            isometric -> intArrayOf(Color.parseColor("#FFFFFFFF"), Color.parseColor("#FFECE5FF"))
            aurora && selected -> intArrayOf(Color.parseColor("#FF4B3A88"), Color.parseColor("#FF272454"))
            aurora -> intArrayOf(Color.parseColor("#FF2A244B"), Color.parseColor("#FF17182C"))
            selected -> intArrayOf(Color.parseColor("#FFEAF4FF"), Color.parseColor("#FFF3F8FF"))
            else -> intArrayOf(Color.WHITE, Color.parseColor("#FFF7F7F8"))
        }
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors).apply {
            cornerRadius = dpf(12)
            setStroke(dp(1), if (selected) cBlue else cBorder)
        }
    }

    private fun actionIconColor(index: Int): Int {
        val colors = when {
            aurora -> intArrayOf(0xFFB7AAFF.toInt(), 0xFF82BFFF.toInt(), 0xFF72E8C6.toInt(), 0xFFFFAE83.toInt())
            isometric -> intArrayOf(0xFF7659D6.toInt(), 0xFF557ED3.toInt(), 0xFF319B7B.toInt(), 0xFFB96B78.toInt())
            else -> intArrayOf(0xFF1677E8.toInt(), 0xFF6554D9.toInt(), 0xFF168A73.toInt(), 0xFF657080.toInt())
        }
        return colors[index.coerceIn(0, 3)]
    }

    private fun applyPressMotion(view: View) {
        val restingElevation = if (isometric) dpf(5) else dpf(1)
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate()
                    .scaleX(0.96f).scaleY(0.96f).translationY(dpf(2))
                    .setDuration(80).withStartAction { view.elevation = dpf(1) }.start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate()
                    .scaleX(1f).scaleY(1f).translationY(0f)
                    .setDuration(150).withEndAction { view.elevation = restingElevation }.start()
            }
            false
        }
    }

    private fun chipText(text: String, solid: Boolean = false, onClick: () -> Unit = {}) =
        TextView(this).apply {
            this.text = text; textSize = 11f; gravity = Gravity.CENTER
            maxLines = 1; maxWidth = dp(100); minHeight = dp(48)
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(if (solid) cBlue else cText1)
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener { onClick() }
        }

    private fun updatePanelSize() {
        resizeButton?.setImageResource(if (panelExpanded) R.drawable.ic_lucide_chevron_down else R.drawable.ic_lucide_chevron_up)
        val label = if (panelExpanded) "收起面板" else "展开面板"
        resizeButton?.contentDescription = label
        resizeButton?.tooltipText = label
        contentScroll?.requestLayout()
    }

    private inner class BoundedScrollView(ctx: Context) : ScrollView(ctx) {
        override fun onMeasure(w: Int, h: Int) {
            val available = resources.displayMetrics.heightPixels
            val maxHeight = (available * (if (panelExpanded) 0.88 else AppearancePreferences.heightFraction(this@FloatingWindowService)) - dp(108))
                .toInt().coerceAtLeast(dp(72))
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST))
        }
    }

    private fun clearContent() {
        contentLayout?.removeAllViews()
        actionBar?.visibility = View.GONE
        contentScroll?.scrollTo(0, 0)
    }

    fun updateSuggestions(result: ReplyResult) {
        val layout = suggestView ?: return
        currentResult = result
        currentResultOwner = ProfileStore.getCurrentId(this)
        refreshBackup = null
        clearContent()
        val cl = contentLayout ?: return
        if (displayedResultId != result.feedbackId) {
            panelExpanded = false
            displayedResultId = result.feedbackId
            updatePanelSize()
        }
        updateChatProfileVisibility()
        val bodySize = AppearancePreferences.textSize(this)
        showingTopics = result.replies.isNotEmpty() && result.replyLabels.isEmpty()
        if (result.inputStatus != "清晰") {
            lastAnalysis = ""
            lastAnalysisOwner = null
        }
        if (result.analysis.isNotBlank()) {
            lastAnalysis = result.analysis
            lastAnalysisOwner = ProfileStore.getCurrentId(this)
        }
        val px = dp(16)
        val ds = com.aiassist.wechat.ai.DisplaySettings
        if (result.inputNotice.isNotBlank()) {
            val continuation = result.inputStatus == "清晰" && result.lastSpeaker == "用户"
            cl.addView(sectionCard(if (continuation) cSurface else cAmberBg, if (continuation) cBlue else cAmber,
                if (continuation) "接续参考" else result.inputStatus.takeIf { it != "清晰" } ?: "信息提示",
                result.inputNotice, px), mp())
        }
        if (result.warning.isNotBlank() && ds.get(this, ds.WARNING)) {
            cl.addView(sectionCard(cAmberBg, cAmber, "注意", result.warning, px), mp())
        }

        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            tag = "analysis-details"
        }
        fun detail(enabled: Boolean, title: String, value: String) {
            if (enabled && value.isNotBlank()) details.addView(sectionCard(cSurface, if (title == "分析") cBlue else cText2, title, value, px), mp())
        }
        detail(ds.get(this, ds.ANALYSIS), "分析", result.analysis)
        detail(ds.get(this, ds.EMOTION), "情绪", result.emotion)
        detail(ds.get(this, ds.TIMELINE), "时机", result.timeline)
        if (result.draftEvaluation.isNotBlank() && ds.get(this, ds.DRAFT)) {
            detail(true, "草稿", result.draftEvaluation)
            if (result.draftOptimized.isNotBlank() && result.draftOptimized != "这条已经很好") {
                detail(true, "优化版本", result.draftOptimized)
                details.addView(TextView(this).apply {
                    text = "复制优化版本"; textSize = 12f; setTextColor(cBlue)
                    minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL
                    setPadding(px, 0, px, 0)
                    setOnClickListener { copyToClipboard(result.draftOptimized); toast("已复制") }
                }, mp())
            }
        }
        if (details.childCount > 0) {
            cl.addView(details, mp())
        }

        // Each reply is a chat-bubble card so the sendable text stands apart from the analysis.
        val accents = listOf(cBlue, cGreen, cAmber, cRose)
        if (result.replies.isNotEmpty()) cl.addView(TextView(this).apply {
            text = "点卡片复制 · 长按收藏"
            textSize = 11f; setTextColor(cText2)
            setPadding(dp(16), dp(10), dp(16), 0)
        }, mp())
        result.replies.forEachIndexed { idx, suggestion ->
            val accent = accents[idx % accents.size]
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(12))
                background = GradientDrawable().apply {
                    setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(accent, if (aurora) 0x26 else 0x14))
                    setStroke(dp(1), androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 0x40))
                    val r = dpf(14); val tail = dpf(4)
                    cornerRadii = floatArrayOf(r, r, r, r, r, r, tail, tail)
                }
            }
            // No per-card buttons: tap copies, long-press favorites, so four cards stay calm.
            val labelText = result.replyLabels.getOrNull(idx) ?: "话题 ${idx + 1}"
            val label = TextView(this).apply {
                text = labelText
                textSize = 11f
                setTextColor(accent)
                setTypeface(null, Typeface.BOLD)
                setPadding(0, 0, 0, dp(4))
            }
            item.addView(label, mp())
            item.addView(TextView(this).apply {
                text = suggestion; textSize = bodySize + 1; setTextColor(cText1)
                setLineSpacing(dpf(2), 1f)
            }, mp())
            item.setOnClickListener {
                copyToClipboard(suggestion)
                hideWindow()
                toast("已复制")
            }
            var favorited = false
            item.setOnLongClickListener {
                if (!favorited) {
                    favorited = true
                    FeedbackStore.save(this, suggestion)
                    label.text = "$labelText ★"
                    toast("已收藏")
                }
                true
            }
            item.contentDescription = "回复${idx + 1}：$suggestion。点按复制，长按收藏"
            cl.addView(item, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(12), if (idx == 0) dp(10) else dp(4), dp(12), dp(4))
            })
        }

        if (DisplaySettings.get(this, DisplaySettings.FEEDBACK)) {
            divider(cl)
            val feedback = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(8), 0, dp(8), 0)
            }
            fun markFeedback(selected: String?) {
                for (i in 0 until feedback.childCount) (feedback.getChildAt(i) as TextView).apply {
                    val label = ReplyPreferences.ratings[i]
                    text = if (selected == label) "$label · 已记" else label
                    setTextColor(if (selected == label) cGreen else cText2)
                    isSelected = selected == label
                    background = optionButtonBackground(selected == label)
                    elevation = if (isometric) dpf(if (selected == label) 2 else 4) else dpf(1)
                }
            }
            ReplyPreferences.ratings.forEach { label ->
                feedback.addView(TextView(this).apply {
                    textSize = 11f; gravity = Gravity.CENTER; minHeight = dp(48)
                    setPadding(dp(4), dp(8), dp(4), dp(8)); applyPressMotion(this)
                    setOnClickListener {
                        ReplyPreferences.rate(this@FloatingWindowService, result.feedbackId, label)
                        markFeedback(label)
                        toast("评价已保存在本机，不保存聊天内容")
                    }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(4), dp(6), dp(4), dp(8))
                })
            }
            markFeedback(ReplyPreferences.rating(this, result.feedbackId))
            cl.addView(feedback, mp())
        }
        actionBar?.visibility = View.VISIBLE
        layout.visibility = View.VISIBLE
    }

    // Flat analysis band; notices retain their semantic accent color.
    private fun sectionCard(bg: Int, accent: Int, title: String, body: String, px: Int): LinearLayout {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(px, dp(8), px, dp(8))
        }
        outer.addView(TextView(this).apply {
            text = title; textSize = 12f; setTextColor(accent)
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0f; setPadding(0, 0, 0, dp(4))
        })
        outer.addView(TextView(this).apply {
            text = body; textSize = AppearancePreferences.textSize(this@FloatingWindowService); setTextColor(cText1)
            setLineSpacing(dpf(1), 1f)
        })
        return outer
    }

    private fun divider(parent: LinearLayout, topMargin: Int = 0) {
        parent.addView(View(this).apply { setBackgroundColor(cBorder) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                .also { it.setMargins(0, topMargin, 0, 0) })
    }

    private fun regenerate() {
        if (showingTopics) { changeTopic(); return }
        if (analysisJob?.isActive == true || !AIReplyEngine.canRequest() || ImagePickerActivity.isProcessing) { toast("请稍候再试"); return }
        analysisJob = scope.launch {
            setLoading(true, preserveReplies = true)
            val (result, error) = AIReplyEngine.regenerateReplies()
            if (result != null) updateSuggestions(result) else updateError(error ?: "生成失败")
        }
    }

    private fun changeTopic() {
        if (analysisJob?.isActive == true || !AIReplyEngine.canRequest() || ImagePickerActivity.isProcessing) { toast("请稍候再试"); return }
        analysisJob = scope.launch {
            setLoading(true, preserveReplies = true)
            val context = if (lastAnalysisOwner == ProfileStore.getCurrentId(this@FloatingWindowService)) lastAnalysis else ""
            val (replies, error) = AIReplyEngine.generateTopicStarters(context)
            if (replies.isNotEmpty()) updateSuggestions(ReplyResult(analysis = "", replies = replies))
            else updateError(error ?: "生成失败")
        }
    }

    private fun addScreenshot() {
        hideWindow()
        startActivity(Intent(this, ImagePickerActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(ImagePickerActivity.EXTRA_ADD_CONTEXT, true)
        })
    }

    fun setLoading(loading: Boolean, preserveReplies: Boolean = false) {
        refreshBackup = currentResult?.takeIf {
            loading && preserveReplies && it.replies.isNotEmpty() && currentResultOwner == ProfileStore.getCurrentId(this)
        }
        if (refreshBackup == null) {
            currentResult = null
            if (!preserveReplies) showingTopics = false
        }
        val layout = suggestView ?: return; clearContent()
        val cl = contentLayout ?: return
        if (loading) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(20), dp(20), dp(20))
            }
            row.addView(ProgressBar(this).apply { layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)) })
            row.addView(TextView(this).apply {
                text = if (refreshBackup != null) "  正在换一批回复..." else "  聊天军师分析中..."
                textSize = 13f; setTextColor(cText2)
            })
            cl.addView(row)
            cl.addView(TextView(this).apply {
                text = "取消分析"; textSize = 13f; setTextColor(cBlue)
                gravity = Gravity.END
                setPadding(dp(20), dp(12), dp(20), dp(16))
                setOnClickListener {
                    ImagePickerActivity.cancelAnalysis()
                    analysisJob?.cancel()
                    AIReplyEngine.cancelRequest()
                    if (!restorePreviousResult("已取消刷新，上一批回复仍可使用。")) hideWindow()
                }
            })
            layout.visibility = View.VISIBLE
        } else {
            layout.visibility = View.GONE
        }
    }

    fun updateError(msg: String) {
        if (restorePreviousResult("$msg\n已保留上一批回复，可继续复制或再次刷新。")) return
        currentResult = null
        val layout = suggestView ?: return; clearContent()
        val cl = contentLayout ?: return
        cl.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(12))
            addView(TextView(this@FloatingWindowService).apply {
                text = msg; textSize = 12f; setTextColor(cRed)
            }, mp(b = dp(8)))
            addView(TextView(this@FloatingWindowService).apply {
                text = "关闭"; textSize = 12f; setTextColor(cText2)
                gravity = Gravity.END
                setOnClickListener { hideWindow() }
            }, mp())
        }, mp())
        actionBar?.visibility = if (AIReplyEngine.hasImageContext()) View.VISIBLE else View.GONE
        layout.visibility = View.VISIBLE
    }

    private fun restorePreviousResult(message: String): Boolean {
        val previous = refreshBackup ?: return false
        refreshBackup = null
        if (currentResultOwner != ProfileStore.getCurrentId(this)) return false
        updateSuggestions(previous)
        contentLayout?.addView(sectionCard(cAmberBg, cAmber, "本次未更新", message, dp(16)).apply {
            tag = "refresh-notice"
        }, 0, mp())
        return true
    }

    private fun clearResultMemory() {
        currentResult = null
        currentResultOwner = null
        refreshBackup = null
    }

    fun hideWindow() { suggestView?.visibility = View.GONE }

    // ── 选择弹出层 ────────────────────────────────────────────────────────

    private fun showPreferenceSelection() {
        if (AIReplyEngine.isRequesting || ImagePickerActivity.isProcessing) { toast("请先完成或取消当前分析"); return }
        val feelingExpression = ReplyPreferences.isFeelingExpressionEnabled(this)
        optionsDialog?.dismiss()
        optionsDialog = android.app.AlertDialog.Builder(this)
            .setTitle("回复偏好")
            .setItems(arrayOf("聊天对象 · ${currentProfileName()}",
                "关系参考（可选） · ${AIReplyEngine.currentStage.label}",
                "MBTI（可选） · ${AIReplyEngine.currentMbti?.label ?: "不设置"}",
                "${FeelingExpressionMode.LABEL} · ${if (feelingExpression) "已开启" else "已关闭"}")) { _, which ->
                when (which) {
                    0 -> showProfileSelection()
                    1 -> showStageSelection()
                    2 -> showMbtiSelection()
                    3 -> {
                        ReplyPreferences.setFeelingExpressionEnabled(this, !feelingExpression)
                        toast(if (feelingExpression) "已关闭感受表达" else "已开启感受表达")
                    }
                }
            }.setNegativeButton("关闭", null).create().apply {
                window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                show()
            }
    }

    private fun showProfileSelection() {
        if (AIReplyEngine.isRequesting || ImagePickerActivity.isProcessing) { toast("请先完成或取消当前分析"); return }
        val layout = suggestView ?: return; clearContent()
        val cl = contentLayout ?: return
        selHeader(cl, "聊天对象")
        val profiles = ProfileStore.getAll(this)
        val curId = ProfileStore.getCurrentId(this)

        selRow(cl, "不指定对象", null, curId == null) {
            AIReplyEngine.clearImageContext()
            clearResultMemory()
            lastAnalysis = ""
            ProfileStore.clearCurrentId(this)
            reloadPreferences(); hideWindow()
        }
        profiles.forEach { p ->
            selRow(cl, p.name, "${p.mbti?.label ?: "不设置"} · ${p.stage.label}", p.id == curId) {
                applyProfile(p); hideWindow()
            }
        }
        if (profiles.isEmpty()) cl.addView(subText("暂无对象，请在 App 内添加"), mp(t = dp(8)))
        selCancel(cl); layout.visibility = View.VISIBLE
    }

    private fun applyProfile(profile: Profile) {
        AIReplyEngine.clearImageContext()
        clearResultMemory()
        lastAnalysis = ""
        ProfileStore.setCurrentId(this, profile.id)
        AIReplyEngine.currentMbti = profile.mbti; AIReplyEngine.currentStage = profile.stage
        reloadPreferences()
    }

    private fun showStageSelection() {
        if (AIReplyEngine.isRequesting || ImagePickerActivity.isProcessing) { toast("请先完成或取消当前分析"); return }
        val layout = suggestView ?: return; clearContent()
        val cl = contentLayout ?: return
        selHeader(cl, "关系参考（可选）")
        PursuitStage.values().forEach { stage ->
            val sel = stage == AIReplyEngine.currentStage
            selRow(cl, stage.label, null, sel) {
                AIReplyEngine.currentStage = stage
                stageChip?.text = stage.label; fabStageLabel?.text = stage.label
                savePrefs(); hideWindow()
            }
        }
        selCancel(cl); layout.visibility = View.VISIBLE
    }

    private fun showMbtiSelection() {
        if (AIReplyEngine.isRequesting || ImagePickerActivity.isProcessing) { toast("请先完成或取消当前分析"); return }
        val layout = suggestView ?: return; clearContent()
        val cl = contentLayout ?: return
        selHeader(cl, "MBTI（可选）")
        val isDefault = AIReplyEngine.currentMbti == null
        cl.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), 0, dp(16), 0)
            addView(TextView(this@FloatingWindowService).apply {
                text = "不设置"; textSize = 12f; gravity = Gravity.CENTER
                setTextColor(if (isDefault) Color.WHITE else cText1)
                background = if (isDefault) pill(cDark) else pill(cSurface)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                setOnClickListener {
                    AIReplyEngine.currentMbti = null
                    mbtiChip?.text = "默认"; fabMbtiLabel?.text = "默认"
                    savePrefs(); hideWindow()
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }, mp(t = dp(6)))
        val types = MbtiType.values()
        for (r in 0..3) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(16), 0, dp(16), 0)
            }
            for (c in 0..3) {
                val mbti = types[r * 4 + c]; val sel = mbti == AIReplyEngine.currentMbti
                row.addView(TextView(this).apply {
                    text = mbti.label; textSize = 12f; gravity = Gravity.CENTER
                    setTextColor(if (sel) Color.WHITE else cText1)
                    background = if (sel) pill(cDark) else pill(cSurface)
                    setPadding(0, dp(10), 0, dp(10))
                    setOnClickListener {
                        AIReplyEngine.currentMbti = mbti
                        mbtiChip?.text = mbti.label; fabMbtiLabel?.text = mbti.label
                        savePrefs(); hideWindow()
                    }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .also { it.setMargins(dp(2), 0, dp(2), 0) })
            }
            cl.addView(row, mp(t = dp(6)))
        }
        selCancel(cl); layout.visibility = View.VISIBLE
    }

    // 选择列表辅助
    private fun selHeader(cl: LinearLayout, title: String) {
        cl.addView(TextView(this).apply {
            text = title; textSize = 10f; setTextColor(cText2)
            letterSpacing = 0f; setPadding(dp(20), dp(14), dp(20), dp(6))
        }, mp())
        divider(cl)
    }

    private fun selRow(cl: LinearLayout, name: String, sub: String?, selected: Boolean, onClick: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = if (selected) rect(cSurface) else null
            setPadding(dp(20), dp(14), dp(20), dp(14))
            setOnClickListener { onClick() }
        }
        row.addView(TextView(this).apply {
            text = name; textSize = 14f
            setTextColor(if (selected) cDark else cText1)
            if (selected) setTypeface(null, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (sub != null) row.addView(TextView(this).apply {
            text = sub; textSize = 10f; setTextColor(cText2)
        })
        if (selected) row.addView(TextView(this).apply {
            text = "✓"; textSize = 12f; setTextColor(cBlue); setPadding(dp(8), 0, 0, 0)
        })
        cl.addView(row, mp())
        divider(cl)
    }

    private fun selCancel(cl: LinearLayout) {
        cl.addView(TextView(this).apply {
            text = "取消"; textSize = 12f; setTextColor(cText2); gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(14))
            setOnClickListener { hideWindow() }
        }, mp())
    }

    // ── FAB ──────────────────────────────────────────────────────────────

    private fun createFab() {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val fab = ImageButton(this).apply {
            setImageResource(R.drawable.ic_lucide_message_circle)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            contentDescription = "选择聊天截图"
            background = pill(cBlue)
            setOnClickListener { onFabClicked() }
        }
        container.addView(fab, LinearLayout.LayoutParams(dp(52), dp(52)))
        updateChatProfileVisibility()

        val px = prefs.getInt("fab_x", dp(16)); val py = prefs.getInt("fab_y", dp(120))
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = px; y = py }

        var initX = 0; var initY = 0; var touchX = 0f; var touchY = 0f; var isDrag = false
        fab.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    isDrag = false; initX = params.x; initY = params.y
                    touchX = event.rawX; touchY = event.rawY
                    idleHandler.removeCallbacks(idleRunnable)
                    container.animate().alpha(1f).setDuration(150).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt(); val dy = (event.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > 5 || kotlin.math.abs(dy) > 5) isDrag = true
                    params.x = initX - dx; params.y = initY + dy
                    runCatching { windowManager.updateViewLayout(container, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDrag) fab.performClick() else snapToEdge(container, params)
                    idleHandler.postDelayed(idleRunnable, 3000)
                    true
                }
                else -> false
            }
        }

        fabContainer = container
        windowManager.addView(container, params)
        idleHandler.postDelayed(idleRunnable, 3000)
    }

    private fun fabLabel(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 9f; setTextColor(Color.WHITE)
        background = rect(Color.parseColor("#1E1E1E"), 6)
        gravity = Gravity.CENTER; setPadding(0, dp(3), 0, dp(3))
        setOnClickListener { onClick() }
    }

    private fun updateChatProfileVisibility() {
        val visibility = if (DisplaySettings.get(this, DisplaySettings.CHAT_PROFILE)) View.VISIBLE else View.GONE
        profileChip?.visibility = visibility
        fabProfileLabel?.visibility = visibility
    }

    private fun snapToEdge(container: View, params: WindowManager.LayoutParams) {
        val sw = resources.displayMetrics.widthPixels; val fw = dp(52)
        val fromLeft = sw - params.x - fw
        val targetX = if (fromLeft < sw / 2) sw - fw - dp(16) else dp(16)
        ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 200
            addUpdateListener { params.x = it.animatedValue as Int; runCatching { windowManager.updateViewLayout(container, params) } }
        }.start()
        prefs.edit().putInt("fab_x", targetX).putInt("fab_y", params.y).apply()
    }

    private fun onFabClicked() {
        if (suggestView?.visibility == View.VISIBLE) { hideWindow(); return }
        if (!ArkSettings.hasSaved(this)) {
            toast("请先在设置中配置火山方舟")
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (!AIReplyEngine.canRequest()) { toast("请稍候"); return }
        startActivity(Intent(this, ImagePickerActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    // ── 工具 ──────────────────────────────────────────────────────────────

    private fun currentProfileName() = ProfileStore.getCurrent(this)?.name ?: "不指定"
    private fun subText(text: String) = TextView(this).apply {
        this.text = text; textSize = 12f; setTextColor(cText2); setPadding(dp(20), 0, dp(20), 0)
    }
    private fun mp(t: Int = 0, b: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).also { it.setMargins(0, t, 0, b) }
    private fun copyToClipboard(text: String) {
        val cb = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cb.setPrimaryClip(android.content.ClipData.newPlainText("reply", text))
    }
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    private fun loadPrefs() {
        AIReplyEngine.currentStage = PursuitStage.entries.getOrElse(prefs.getInt("stage", PursuitStage.UNSPECIFIED.ordinal)) { PursuitStage.UNSPECIFIED }
        AIReplyEngine.currentMbti  = if (prefs.getBoolean("mbti_selected", false))
            MbtiType.entries.getOrNull(prefs.getInt("mbti", 0)) else null
        ProfileStore.getCurrent(this)?.let { AIReplyEngine.currentStage = it.stage; AIReplyEngine.currentMbti = it.mbti }
    }
    fun reloadPreferences() {
        AIReplyEngine.clearImageContext()
        clearResultMemory()
        lastAnalysis = ""
        lastAnalysisOwner = null
        loadPrefs()
        stageChip?.text = AIReplyEngine.currentStage.label
        mbtiChip?.text = AIReplyEngine.currentMbti?.label ?: "默认"
        profileChip?.text = currentProfileName()
        updateChatProfileVisibility()
    }
    fun reloadAppearance() {
        val visibleResult = currentResult
        suggestView?.let { runCatching { windowManager.removeView(it) } }
        fabContainer?.let { runCatching { windowManager.removeView(it) } }
        suggestView = null; contentLayout = null; contentScroll = null; actionBar = null
        resizeButton = null; fabContainer = null
        createSuggestView()
        createFab()
        applyHostVisibility()
        visibleResult?.let { updateSuggestions(it) }
    }
    fun reloadDisplaySettings() {
        currentResult?.let { updateSuggestions(it) }
    }
    private fun savePrefs() {
        val mbti = AIReplyEngine.currentMbti
        val profile = ProfileStore.getCurrent(this)
        if (profile != null) {
            ProfileStore.save(this, profile.copy(stage = AIReplyEngine.currentStage, mbti = mbti))
            return
        }
        prefs.edit()
            .putInt("stage", AIReplyEngine.currentStage.ordinal)
            .putBoolean("mbti_selected", mbti != null)
            .also { if (mbti != null) it.putInt("mbti", mbti.ordinal) }
            .apply()
    }
}
