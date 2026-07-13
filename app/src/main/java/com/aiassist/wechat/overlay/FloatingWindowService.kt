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
import com.aiassist.wechat.SubscriptionManager
import com.aiassist.wechat.ai.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class FloatingWindowService : Service() {

    // ── 设计系统 ──────────────────────────────────────────────────────────
    private val cDark    get() = Color.parseColor("#111111")
    private val cBg      get() = Color.WHITE
    private val cSurface get() = Color.parseColor("#F7F7F8")
    private val cBorder  get() = Color.parseColor("#EBEBEB")
    private val cText1   get() = Color.parseColor("#111111")
    private val cText2   get() = Color.parseColor("#9B9B9B")
    private val cBlue    get() = Color.parseColor("#2563EB")
    private val cAmber   get() = Color.parseColor("#D97706")
    private val cAmberBg get() = Color.parseColor("#FFFBEB")
    private val cRed     get() = Color.parseColor("#DC2626")
    private val cRedBg   get() = Color.parseColor("#FEF2F2")
    private val cGreen   get() = Color.parseColor("#059669")
    private val cGreenBg get() = Color.parseColor("#ECFDF5")
    private val cOrange  get() = Color.parseColor("#EA580C")
    private val cOrangeBg get() = Color.parseColor("#FFF7ED")

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun dpf(v: Int) = v * resources.displayMetrics.density
    private fun pill(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = 999f }
    private fun rect(color: Int, r: Int = 10) = GradientDrawable().apply { setColor(color); cornerRadius = dpf(r) }
    private fun rectStroke(color: Int, strokeColor: Int, r: Int = 10) = GradientDrawable().apply {
        setColor(color); cornerRadius = dpf(r); setStroke(1, strokeColor)
    }

    // ── 成员变量 ──────────────────────────────────────────────────────────
    private lateinit var windowManager: WindowManager
    private var suggestView: LinearLayout? = null
    private var contentLayout: LinearLayout? = null
    private var fabContainer: View? = null

    private var stageChip: TextView? = null
    private var mbtiChip: TextView? = null
    private var profileChip: TextView? = null
    private var fabStageLabel: TextView? = null
    private var fabMbtiLabel: TextView? = null
    private var fabProfileLabel: TextView? = null

    private var lastAnalysis: String = ""

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val prefs by lazy { getSharedPreferences("ai_settings", Context.MODE_PRIVATE) }
    private val idleHandler = Handler(Looper.getMainLooper())
    private val idleRunnable = Runnable {
        fabContainer?.animate()?.alpha(0.3f)?.setDuration(800)?.start()
    }

    companion object {
        private const val NOTIF_ID = 1001
        private const val CHANNEL_ID = "ai_floating"
        var instance: FloatingWindowService? = null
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
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        idleHandler.removeCallbacks(idleRunnable)
        suggestView?.let { runCatching { windowManager.removeView(it) } }
        fabContainer?.let { runCatching { windowManager.removeView(it) } }
    }

    override fun onBind(intent: Intent?): IBinder? = null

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
        // 外层：深色圆角顶部
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(cDark)
                cornerRadii = floatArrayOf(dpf(20), dpf(20), dpf(20), dpf(20), 0f, 0f, 0f, 0f)
            }
        }

        // 顶部 chip 区（深色背景天然继承）
        val chipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        profileChip = chipText(currentProfileName(), solid = true) { showProfileSelection() }
        stageChip   = chipText(AIReplyEngine.currentStage.label) { showStageSelection() }
        mbtiChip    = chipText(AIReplyEngine.currentMbti?.label ?: "默认")  { showMbtiSelection() }

        val lp1 = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .also { it.marginEnd = dp(6) }
        chipsRow.addView(profileChip, lp1)
        chipsRow.addView(stageChip, lp1)
        chipsRow.addView(mbtiChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        layout.addView(chipsRow, mp())

        // 白色内容区
        val contentWrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
        }
        val sv = BoundedScrollView(this)
        val cl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sv.addView(cl, mp())
        contentWrapper.addView(sv, mp())
        layout.addView(contentWrapper, mp())
        contentLayout = cl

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

    private fun chipText(text: String, solid: Boolean = false, onClick: () -> Unit = {}) =
        TextView(this).apply {
            this.text = text; textSize = 11f; gravity = Gravity.CENTER
            setTextColor(if (solid) cDark else Color.WHITE)
            background = pill(if (solid) Color.WHITE else Color.parseColor("#2AFFFFFF"))
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener { onClick() }
        }

    private inner class BoundedScrollView(ctx: Context) : ScrollView(ctx) {
        private val maxH = (resources.displayMetrics.heightPixels * 0.55).toInt()
        override fun onMeasure(w: Int, h: Int) =
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
    }

    private fun clearContent() = contentLayout?.removeAllViews()

    fun updateSuggestions(result: ReplyResult) {
        val layout = suggestView ?: return
        clearContent()
        val cl = contentLayout ?: return
        updateChatProfileVisibility()
        if (result.analysis.isNotBlank()) lastAnalysis = result.analysis

        val px = dp(20); val py = dp(12)
        val ds = com.aiassist.wechat.ai.DisplaySettings

        // 情绪行
        if (result.emotion.isNotBlank() && ds.get(this, ds.EMOTION)) {
            cl.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(px, dp(10), px, dp(10))
                addView(TextView(this@FloatingWindowService).apply {
                    text = "情绪"; textSize = 10f; setTextColor(cText2)
                    setPadding(0, 0, dp(8), 0)
                })
                addView(TextView(this@FloatingWindowService).apply {
                    text = result.emotion; textSize = 11f; setTextColor(cText1)
                })
            }, mp())
            divider(cl)
        }

        // 时机
        if (result.timeline.isNotBlank() && ds.get(this, ds.TIMELINE)) {
            cl.addView(sectionCard(cGreenBg, cGreen, "时机", result.timeline, px), mp(t = dp(10), b = 0))
        }

        // Naval 点评（含危险信号，必显示）
        if (result.warning.isNotBlank() && ds.get(this, ds.WARNING)) {
            cl.addView(sectionCard(cAmberBg, cAmber, "⚠ 注意", result.warning, px), mp(t = dp(10), b = 0))
        }

        // Naval 分析
        if (result.analysis.isNotBlank() && ds.get(this, ds.ANALYSIS)) {
            cl.addView(sectionCard(cSurface, cBlue, "分析", result.analysis, px), mp(t = dp(10), b = 0))
        }



        // 草稿评审
        if (result.draftEvaluation.isNotBlank() && ds.get(this, ds.DRAFT)) {
            val draftContent = buildString {
                append(result.draftEvaluation)
                if (result.draftOptimized.isNotBlank() && result.draftOptimized != "这条已经很好") {
                    append("\n\n→ ${result.draftOptimized}")
                }
            }
            val card = sectionCard(cOrangeBg, cOrange, "草稿", draftContent, px)
            if (result.draftOptimized.isNotBlank() && result.draftOptimized != "这条已经很好") {
                (card.getChildAt(1) as? LinearLayout)?.addView(
                    TextView(this).apply {
                        text = "复制优化版本"; textSize = 10f; setTextColor(cOrange)
                        setPadding(0, dp(6), 0, 0)
                        setOnClickListener { copyToClipboard(result.draftOptimized); toast("已复制") }
                    }, mp(t = dp(4))
                )
            }
            cl.addView(card, mp(t = dp(10), b = 0))
        }

        // 回复建议
        divider(cl, dp(12))
        cl.addView(TextView(this).apply {
            text = "回复建议"; textSize = 10f; setTextColor(cText2)
            setPadding(px, dp(10), px, dp(6)); letterSpacing = 0.08f
        }, mp())

        result.replies.forEachIndexed { idx, suggestion ->
            if (idx > 0) divider(cl)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(px, dp(14), dp(12), dp(14))
            }
            row.addView(TextView(this).apply {
                text = suggestion; textSize = 14f; setTextColor(cText1)
                setTypeface(null, Typeface.NORMAL)
                setOnClickListener { copyToClipboard(suggestion); hideWindow(); toast("已复制") }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = "♡"; textSize = 15f; setTextColor(cText2); gravity = Gravity.CENTER
                setPadding(dp(12), 0, 0, 0)
                setOnClickListener {
                    AIReplyEngine.currentMbti?.let { mbti ->
                        FeedbackStore.save(this@FloatingWindowService, suggestion,
                            AIReplyEngine.currentStage, mbti)
                    }
                    UserStyle.autoLearn(this@FloatingWindowService, suggestion)
                    copyToClipboard(suggestion); hideWindow()
                    toast("已收藏 ✓")
                }
            })
            cl.addView(row, mp())
        }

        // 底部操作
        divider(cl, dp(4))
        cl.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, 0, dp(8), dp(8))
            listOf("＋截图" to { addScreenshot() }, "换一批" to { regenerate() }, "新话题" to { changeTopic() }, "关闭" to { hideWindow() })
                .forEach { (txt, action) ->
                    addView(TextView(this@FloatingWindowService).apply {
                        text = txt; textSize = 11f; gravity = Gravity.CENTER
                        setTextColor(if (txt == "关闭") cText2 else cBlue)
                        setPadding(dp(10), dp(10), dp(10), dp(10))
                        setOnClickListener { action() }
                    })
                }
        }, mp())

        layout.visibility = View.VISIBLE
    }

    // 带左边框的内容卡片
    private fun sectionCard(bg: Int, accent: Int, title: String, body: String, px: Int): LinearLayout {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rect(bg, 10)
            setPadding(px, 0, 0, 0)
        }
        val bar = View(this).apply { setBackgroundColor(accent) }
        outer.addView(bar, LinearLayout.LayoutParams(dp(3), LinearLayout.LayoutParams.MATCH_PARENT))

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        inner.addView(TextView(this).apply {
            text = title; textSize = 10f; setTextColor(accent)
            letterSpacing = 0.06f; setPadding(0, 0, 0, dp(4))
        })
        inner.addView(TextView(this).apply {
            text = body; textSize = 12f; setTextColor(cText1)
            setLineSpacing(dpf(3), 1f)
        })
        outer.addView(inner, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return outer
    }

    private fun divider(parent: LinearLayout, topMargin: Int = 0) {
        parent.addView(View(this).apply { setBackgroundColor(cBorder) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                .also { it.setMargins(0, topMargin, 0, 0) })
    }

    private fun regenerate() {
        if (!AIReplyEngine.canRequest()) { toast("请稍候再试"); return }
        val cached = AIReplyEngine.lastBase64Image ?: return
        scope.launch {
            setLoading(true)
            val (result, error) = AIReplyEngine.generateRepliesFromImage(cached)
            if (result != null) updateSuggestions(result) else updateError(error ?: "生成失败")
        }
    }

    private fun changeTopic() {
        if (!AIReplyEngine.canRequest()) { toast("请稍候再试"); return }
        scope.launch {
            setLoading(true)
            val (replies, error) = AIReplyEngine.generateTopicStarters(lastAnalysis)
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

    fun setLoading(loading: Boolean) {
        val layout = suggestView ?: return; clearContent()
        val cl = contentLayout ?: return
        if (loading) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(20), dp(20), dp(20))
            }
            row.addView(ProgressBar(this).apply { layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)) })
            row.addView(TextView(this).apply {
                text = "  聊天军师分析中..."; textSize = 13f; setTextColor(cText2)
            })
            cl.addView(row)
            layout.visibility = View.VISIBLE
        } else {
            layout.visibility = View.GONE
        }
    }

    fun updateError(msg: String) {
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
        layout.visibility = View.VISIBLE
    }

    fun hideWindow() { suggestView?.visibility = View.GONE }

    // ── 选择弹出层 ────────────────────────────────────────────────────────

    private fun showProfileSelection() {
        val layout = suggestView ?: return; clearContent()
        val cl = contentLayout ?: return
        selHeader(cl, "聊天对象")
        val profiles = ProfileStore.getAll(this)
        val curId = ProfileStore.getCurrentId(this)

        selRow(cl, "默认", null, curId == null) {
            ProfileStore.clearCurrentId(this)
            profileChip?.text = "默认"; fabProfileLabel?.text = "默认"; hideWindow()
        }
        profiles.forEach { p ->
            selRow(cl, p.name, "${p.mbti.label} · ${p.stage.label}", p.id == curId) {
                applyProfile(p); hideWindow()
            }
        }
        if (profiles.isEmpty()) cl.addView(subText("暂无对象，请在 App 内添加"), mp(t = dp(8)))
        selCancel(cl); layout.visibility = View.VISIBLE
    }

    private fun applyProfile(profile: Profile) {
        ProfileStore.setCurrentId(this, profile.id)
        AIReplyEngine.currentMbti = profile.mbti; AIReplyEngine.currentStage = profile.stage
        profileChip?.text = profile.name; stageChip?.text = profile.stage.label; mbtiChip?.text = profile.mbti.label
        fabProfileLabel?.text = profile.name; fabStageLabel?.text = profile.stage.label; fabMbtiLabel?.text = profile.mbti.label
        savePrefs()
    }

    private fun showStageSelection() {
        val layout = suggestView ?: return; clearContent()
        val cl = contentLayout ?: return
        selHeader(cl, "追求阶段")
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
        val layout = suggestView ?: return; clearContent()
        val cl = contentLayout ?: return
        selHeader(cl, "对方 MBTI")
        val isDefault = AIReplyEngine.currentMbti == null
        cl.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), 0, dp(16), 0)
            addView(TextView(this@FloatingWindowService).apply {
                text = "默认（不明确）"; textSize = 12f; gravity = Gravity.CENTER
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
            letterSpacing = 0.06f; setPadding(dp(20), dp(14), dp(20), dp(6))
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

        // 主按钮：深色圆角矩形
        val fab = TextView(this).apply {
            text = "答"; textSize = 18f; setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            background = rect(cDark, 16)
        }
        container.addView(fab, LinearLayout.LayoutParams(dp(52), dp(52)))

        // 三个小标签（极简）
        val chipW = LinearLayout.LayoutParams(dp(52), LinearLayout.LayoutParams.WRAP_CONTENT)
            .also { it.setMargins(0, dp(3), 0, 0) }

        val profileLabel = fabLabel(currentProfileName()) { showProfileSelection() }
        val mbtiLabel    = fabLabel(AIReplyEngine.currentMbti?.label ?: "默认") { showMbtiSelection() }
        val stageLabel   = fabLabel(AIReplyEngine.currentStage.label) { showStageSelection() }
        container.addView(profileLabel, chipW)
        container.addView(mbtiLabel, chipW)
        container.addView(stageLabel, chipW)

        fabProfileLabel = profileLabel; fabMbtiLabel = mbtiLabel; fabStageLabel = stageLabel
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
                    if (!isDrag) onFabClicked() else snapToEdge(container, params)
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
        if (!SubscriptionManager.isAccessAllowed(this)) { showPaywall(); return }
        if (!AIReplyEngine.canRequest()) { toast("请稍候"); return }
        startActivity(Intent(this, ImagePickerActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    private fun showPaywall() {
        val layout = suggestView ?: return; clearContent()
        val cl = contentLayout ?: return
        val px = dp(24)

        // 状态标题
        cl.addView(TextView(this).apply {
            text = "需要订阅"
            textSize = 13f; setTextColor(cRed)
            setTypeface(null, Typeface.BOLD)
            setPadding(px, dp(20), px, dp(4))
        }, mp())
        cl.addView(TextView(this).apply {
            text = "开通订阅解锁聊天军师全部功能"
            textSize = 11f; setTextColor(cText2); setPadding(px, 0, px, dp(20))
        }, mp())

        // 价格 + 订阅按钮
        cl.addView(TextView(this).apply {
            text = "${SubscriptionManager.PRICE_LABEL}  联系订阅"
            textSize = 15f; setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = rect(cDark, 14); gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(16))
            setOnClickListener {
                startActivity(Intent(this@FloatingWindowService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("show_wechat", true)
                })
                hideWindow()
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).also { it.setMargins(px, 0, px, dp(10)) })

        // 激活码入口
        cl.addView(TextView(this).apply {
            text = "已有激活码，点此输入"
            textSize = 12f; setTextColor(cBlue); gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener {
                startActivity(Intent(this@FloatingWindowService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("show_activation", true)
                })
                hideWindow()
            }
        }, mp())

        divider(cl, dp(8))
        cl.addView(TextView(this).apply {
            text = "关闭"; textSize = 11f; setTextColor(cText2); gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            setOnClickListener { hideWindow() }
        }, mp())

        layout.visibility = View.VISIBLE
    }

    // ── 工具 ──────────────────────────────────────────────────────────────

    private fun currentProfileName() = ProfileStore.getCurrent(this)?.name ?: "默认"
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
        AIReplyEngine.currentStage = PursuitStage.values()[prefs.getInt("stage", PursuitStage.WARMING.ordinal)]
        AIReplyEngine.currentMbti  = if (prefs.getBoolean("mbti_selected", false))
            MbtiType.values()[prefs.getInt("mbti", 0)] else null
        ProfileStore.getCurrent(this)?.let { AIReplyEngine.currentStage = it.stage; AIReplyEngine.currentMbti = it.mbti }
    }
    private fun savePrefs() {
        val mbti = AIReplyEngine.currentMbti
        prefs.edit()
            .putInt("stage", AIReplyEngine.currentStage.ordinal)
            .putBoolean("mbti_selected", mbti != null)
            .also { if (mbti != null) it.putInt("mbti", mbti.ordinal) }
            .apply()
    }
}
