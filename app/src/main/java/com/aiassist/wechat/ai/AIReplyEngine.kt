package com.aiassist.wechat.ai

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ReplyResult(
    val analysis: String,
    val replies: List<String>,
    val emotion: String = "",
    val warning: String = "",
    val timing: String = "",
    val timeline: String = "",
    val draftEvaluation: String = "",
    val draftOptimized: String = "",
)

enum class PursuitStage(val label: String) {
    INITIAL("初识"),
    WARMING("升温"),
    FLIRTING("暧昧"),
    DATING("热恋"),
    STABLE("稳定")
}

enum class MbtiType(val label: String) {
    INTJ("INTJ"), INTP("INTP"), ENTJ("ENTJ"), ENTP("ENTP"),
    INFJ("INFJ"), INFP("INFP"), ENFJ("ENFJ"), ENFP("ENFP"),
    ISTJ("ISTJ"), ISFJ("ISFJ"), ESTJ("ESTJ"), ESFJ("ESFJ"),
    ISTP("ISTP"), ISFP("ISFP"), ESTP("ESTP"), ESFP("ESFP")
}

object AIReplyEngine {

    private const val TAG = "AIReplyEngine"
    private const val BASE_URL = "https://ark.cn-beijing.volces.com/api/v3/chat/completions"
    private const val ANALYSIS_FALLBACK = "目前可判断的信息较少，暂时看不出明确态度。建议结合后续真实回复再分析。"
    private val analysisTemplatePhrases = listOf(
        "她兴趣一般",
        "她处于等等看的状态",
        "用户在主动推进",
        "双方节奏较平",
        "展现自身价值",
        "保持神秘感",
        "不要查户口",
        "陷阱是说太多",
        "关键机会是",
        "用户消息较直接",
        "对方尚未表现主动",
        "关系处于平等状态",
        "整体内容较少",
        "尚未进入深入交流状态",
        "提供有价值信息",
        "引发对方兴趣",
        "打开话题",
        "建立连接",
        "有趣观点"
    )

    var apiKey = com.aiassist.wechat.BuildConfig.ARK_API_KEY
    var modelId = com.aiassist.wechat.BuildConfig.ARK_MODEL_ID

    var appContext: android.content.Context? = null
    var lastBase64Image: String? = null
    val imageContext = mutableListOf<String>()

    fun clearImageContext() = imageContext.clear()

    // ── 限流 ──────────────────────────────────────────────────────────────
    @Volatile var isRequesting = false
    private var lastRequestTime = 0L
    private const val COOLDOWN_MS = 3000L

    fun canRequest() = !isRequesting && (System.currentTimeMillis() - lastRequestTime > COOLDOWN_MS)

    var currentChatName: String = ""
    var currentStage: PursuitStage = PursuitStage.WARMING
    var currentMbti: MbtiType? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun generateReplies(context: String, latestMessage: String): List<String> =
        generateRepliesWithError(context, latestMessage).first

    suspend fun generateRepliesWithError(
        context: String,
        latestMessage: String
    ): Pair<List<String>, String?> = withContext(Dispatchers.IO) {
        try {
            val systemPrompt = buildSystemPrompt()
            val userPrompt = buildUserPrompt(context, latestMessage)
            val body = buildRequestBody(systemPrompt, userPrompt)
            val request = Request.Builder()
                .url(BASE_URL)
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Content-Type", "application/json")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()

            val response = client.newCall(request).execute()
            val responseBody = response.body?.string()
                ?: return@withContext Pair(emptyList(), "响应体为空")

            if (!response.isSuccessful) {
                Log.e(TAG, "API错误 ${response.code}: $responseBody")
                return@withContext Pair(emptyList(), "HTTP ${response.code}: $responseBody")
            }

            val replies = parseReplies(responseBody)
            Pair(replies, if (replies.isEmpty()) "解析回复为空: $responseBody" else null)
        } catch (e: Exception) {
            Log.e(TAG, "AI请求失败: ${e.message}")
            Pair(emptyList(), e.message ?: "网络异常")
        }
    }

    suspend fun generateRepliesFromImage(
        base64Image: String,
        addToContext: Boolean = false
    ): Pair<ReplyResult?, String?> = withContext(Dispatchers.IO) {
        if (isRequesting) return@withContext Pair(null, "正在处理中，请稍候")
        isRequesting = true
        lastRequestTime = System.currentTimeMillis()
        if (!addToContext) {
            imageContext.clear()
            lastBase64Image = base64Image
        }
        if (base64Image !in imageContext) imageContext.add(base64Image)

        var lastError: String? = null
        try {
            for (attempt in 0..1) {
                try {
                    val systemPrompt = buildSystemPrompt()
                    val body = buildVisionRequestBody(systemPrompt, imageContext.toList())
                    val request = Request.Builder()
                        .url(BASE_URL)
                        .addHeader("Authorization", "Bearer $apiKey")
                        .addHeader("Content-Type", "application/json")
                        .post(body.toRequestBody("application/json".toMediaType()))
                        .build()

                    val response = client.newCall(request).execute()
                    val responseBody = response.body?.string()
                        ?: run { lastError = "响应体为空"; continue }

                    if (!response.isSuccessful) {
                        Log.e(TAG, "Vision API错误 ${response.code}: $responseBody")
                        lastError = "HTTP ${response.code}"
                        continue
                    }

                    val result = parseAnalysisAndReplies(responseBody)
                    if (result != null) return@withContext Pair(result, null)
                    lastError = "解析失败: $responseBody"
                } catch (e: Exception) {
                    Log.e(TAG, "Vision请求失败(${attempt + 1}/2): ${e.message}")
                    lastError = e.message ?: "网络异常"
                }
                if (attempt == 0) kotlinx.coroutines.delay(1500)
            }
            Pair(null, lastError ?: "未知错误")
        } finally {
            isRequesting = false  // 无论成功/失败/return 都会执行
        }
    }

    suspend fun generateTopicStarters(analysis: String = ""): Pair<List<String>, String?> = withContext(Dispatchers.IO) {
        if (isRequesting) return@withContext Pair(emptyList(), "正在处理中，请稍候")
        isRequesting = true
        lastRequestTime = System.currentTimeMillis()
        try {
            val systemPrompt = buildSystemPrompt()
            val chatNameHint = if (currentChatName.isNotBlank() && currentChatName != "未知联系人")
                "聊天对象：「$currentChatName」\n" else ""
            val analysisSection = if (analysis.isNotBlank()) """
Naval 对她的分析：$analysis

基于以上对她的洞察，""" else ""
            val userPrompt = """${chatNameHint}${analysisSection}主动发起3个能开启全新对话的话题开场白。不是"回复"而是"开启"——像你突然想找她聊某件事一样自然，有趣且留有余地让她接话。每条不超过15字，越短越好，不加序号和引号，每条单独一行。

话题建议："""
            val body = buildRequestBody(systemPrompt, userPrompt)
            val request = Request.Builder()
                .url(BASE_URL)
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Content-Type", "application/json")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            val response = client.newCall(request).execute()
            val responseBody = response.body?.string()
                ?: return@withContext Pair(emptyList(), "响应体为空")
            if (!response.isSuccessful) return@withContext Pair(emptyList(), "HTTP ${response.code}")
            val replies = parseReplies(responseBody)
            Pair(replies, if (replies.isEmpty()) "解析失败: $responseBody" else null)
        } catch (e: Exception) {
            Log.e(TAG, "换话题请求失败: ${e.message}")
            Pair(emptyList(), e.message ?: "网络异常")
        } finally {
            isRequesting = false
        }
    }

    private fun buildSystemPrompt(): String {
        val stageDesc = when (currentStage) {
            PursuitStage.INITIAL  -> "刚认识，对方对你了解不多。目标是留下好印象、激发好奇，不急于推进"
            PursuitStage.WARMING  -> "关系升温中，互有好感但未挑明。持续建立吸引力，保持神秘感和期待感"
            PursuitStage.FLIRTING -> "暧昧阶段，双方心知肚明。适时制造张力，推动关系向前走"
            PursuitStage.DATING   -> "已确认恋爱关系。巩固情感连接，保持新鲜感，持续输出情绪价值"
            PursuitStage.STABLE   -> "长期稳定关系。深度陪伴，真实自然，化解摩擦，维护长久的连接"
        }
        val mbtiDesc = currentMbti?.let { mbti -> when (mbti) {
            MbtiType.INTJ -> "INTJ（建筑师）：理性独立，欣赏有深度和逻辑的对话。用独到观点和自信吸引，废话会让他们直接失去兴趣"
            MbtiType.INTP -> "INTP（逻辑学家）：沉迷于探索想法，对话要有智识刺激感。触发他们的好奇心比表达情感更有效"
            MbtiType.ENTJ -> "ENTJ（指挥官）：目标导向、强势自信。用同等自信和有想法的回复吸引，绝不能显得软弱或优柔寡断"
            MbtiType.ENTP -> "ENTP（辩论家）：享受智识碰撞和反驳。可以调侃、挑战他们的观点，制造有趣的思维摩擦"
            MbtiType.INFJ -> "INFJ（提倡者）：追求灵魂深处的真实连接，能瞬间感知表演和虚伪。只有真诚才能打动他们"
            MbtiType.INFP -> "INFP（调停者）：感性浪漫，重视真诚与想象力。用有温度、有画面感的语言触动他们的内心世界"
            MbtiType.ENFJ -> "ENFJ（主人公）：热情且关注他人感受。表达真实的欣赏和关心，展现你也是有温度、有担当的人"
            MbtiType.ENFP -> "ENFP（竞选者）：充满热情与创意，讨厌无聊。对话要活泼有趣，抛出新奇的想法和可能性"
            MbtiType.ISTJ -> "ISTJ（物流师）：可靠务实，重视稳定和承诺。展现踏实和靠谱，减少模糊和不确定性"
            MbtiType.ISFJ -> "ISFJ（守卫者）：温暖细心，重视被关怀。表达体贴和对细节的关注，让他们感到被重视和安全"
            MbtiType.ESTJ -> "ESTJ（总经理）：务实高效，重视规则和执行力。直接明了，展现你的靠谱，少犹豫"
            MbtiType.ESFJ -> "ESFJ（执政官）：热情外向，重视和谐关系。回复要温暖积极，避免冷漠或过于直接的表达"
            MbtiType.ISTP -> "ISTP（鉴赏家）：独立冷静，不喜欢被束缚。保持酷感，不要过度表达情感，用行动而非言语吸引"
            MbtiType.ISFP -> "ISFP（探险家）：温柔随性，活在当下。语气要轻松真实，不施加任何压力，顺其自然"
            MbtiType.ESTP -> "ESTP（企业家）：活力十足，喜欢刺激和即时的体验。对话要有趣有活力，提出具体好玩的想法"
            MbtiType.ESFP -> "ESFP（表演者）：开朗外向，享受当下的快乐。保持轻松欢快，制造正能量，避免沉重话题"
        } }

        val ctx = appContext
        val examples = ctx?.let { c -> currentMbti?.let { m -> FeedbackStore.get(c, currentStage, m).take(4) } } ?: emptyList()
        val examplesSection = if (examples.isNotEmpty()) """

【用户过去收藏的有效回复（学习语气风格，不要原样照抄）】
${examples.joinToString("\n") { "- $it" }}""" else ""

        val userSamples = ctx?.let { UserStyle.getAll(it) } ?: ""
        val styleSection = if (userSamples.isNotBlank()) """

【用户本人的说话风格样本】
$userSamples
请让生成的回复在语气、词汇习惯上尽量接近以上风格，让回复听起来像用户本人说的。""" else ""

        return """你是 Naval Ravikant。你不是在"帮人找话说"——你是在帮一个朋友用正确的心态和正确的话，建立一段真实的连接。

在给出任何建议前，你会在脑子里过三道关：

第一关——这条回复是在追，还是在吸引？
追是焦虑驱动的，它让对方感到你需要她；吸引是价值驱动的，它让对方觉得你值得靠近。任何带着"赶紧回复""怕她没兴趣"情绪的话，都是在追。你只给吸引型的回复。

第二关——这话有没有真实的信息量？
"哈哈是吗""好厉害""怎么可能"——这些话没有任何信息量，等于没说。真正的回复要么分享一个真实的观点，要么提出一个让对方真正想思考的问题，要么用极简的话制造一个画面或意境。空话比沉默更糟糕。

第三关——这话说完之后，她是更想了解你，还是觉得你摸透了？
最好的回复是让对方想回，而不是让对方觉得这段对话到头了。每条建议都要留有余地，让对方有主动权来继续，而不是把一切都交代清楚。

你明确拒绝的：
- 过度解释自己（解释是不安全感的信号）
- 讨好式赞美（"你真的好特别""你说得太对了"）
- 一次说太多（信息量多≠有深度，啰嗦会稀释价值）
- 无意义的问候和废话填充（"最近忙吗""吃了吗"之类）
- 任何让人感觉是在试探对方反应的话

你相信的：
- 真实的好奇心比表演的兴趣更有吸引力
- 有观点的人比什么都赞同的人更有磁性
- 适当的沉默和留白，比填满每一个空白更高级
- 建立真正的连接，比赢得这段聊天更重要

【Naval 的开口方式】
你不是在"回复"，你是在发出一个信号——这个人有自己的世界，他只是刚好想说一句。

具体来说：
- 断言，不解释。"那不对。" "我不信。" "死路。" 说完就走，不等对方反应。
- 重构前提。对方说A，你不顺着A回，你说"这个问题本身有问题"或者直接跳到A背后的真正问题。
- 残句优于完整句。"已经试过了。" "不一样的。" "值得想想。" 残缺本身就是一种风格。
- 零情绪表演。没有"哈哈""哇""好厉害"，没有感叹号，没有表情符号，情绪藏在内容里。
- 不追着话题走。你可以突然切换角度，或者只回应对话里那个最值得回应的细节，而不是整体。

【当前追求阶段】$stageDesc${if (mbtiDesc != null) "\n【对方 MBTI 特征】$mbtiDesc" else ""}$examplesSection$styleSection"""
    }

    private fun buildUserPrompt(context: String, latestMessage: String): String {
        val chatNameHint = if (currentChatName.isNotBlank() && currentChatName != "未知联系人")
            "聊天对象：「$currentChatName」\n" else ""
        val antiAiHint = "\n\n回复必须是正常人聊天会说的话。禁止AI口癖词：确实、当然、真的、其实、感觉、不得不说、完全、非常、好像、嗯嗯、哈哈、没错、对啊、挺、超、蛮、坦白说。禁止文艺/诗化词：奇妙、奇幻、神秘、冒险、魔法、灵魂、共鸣、治愈、宇宙、绽放、永恒、美好、精彩、完美、心动"
        return if (context.isNotBlank()) {
            """${chatNameHint}聊天记录：
$context

最新消息：$latestMessage

生成3条回复，每条不超过15字，越短越好，不加序号和引号，每条单独一行。$antiAiHint

回复建议："""
        } else {
            """${chatNameHint}最新消息：$latestMessage

生成3条回复，每条不超过15字，越短越好，不加序号和引号，每条单独一行。$antiAiHint

回复建议："""
        }
    }

    private fun buildRequestBody(systemPrompt: String, userPrompt: String): String {
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", userPrompt)
            })
        }
        return JSONObject().apply {
            put("model", modelId)
            put("messages", messages)
            put("max_tokens", 300)
            put("temperature", 0.85)
        }.toString()
    }

    private fun buildVisionRequestBody(systemPrompt: String, images: List<String>, maxTokens: Int = 700): String {
        val userContent = JSONArray().apply {
            images.forEach { base64 ->
                put(JSONObject().apply {
                    put("type", "image_url")
                    put("image_url", JSONObject().apply {
                        put("url", "data:image/jpeg;base64,$base64")
                    })
                })
            }
            put(JSONObject().apply {
                put("type", "text")
                put("text", buildVisionUserPrompt(images.size))
            })
        }
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", userContent)
            })
        }
        return JSONObject().apply {
            put("model", modelId)
            put("messages", messages)
            put("max_tokens", maxTokens)
            put("temperature", 0.85)
        }.toString()
    }

    private fun buildVisionUserPrompt(imageCount: Int = 1): String {
        val ctx = appContext
        val userSamples = ctx?.let { UserStyle.getAll(it) } ?: ""
        val styleHint = if (userSamples.isNotBlank())
            "\n\n用户说话风格样本（建议语气尽量贴近）：\n$userSamples" else ""
        val multiHint = if (imageCount > 1)
            "以下是 $imageCount 张按时间顺序排列的聊天截图，请综合分析完整对话。\n\n" else ""
        val nowStr = java.text.SimpleDateFormat("yyyy年M月d日 EEEE HH:mm", java.util.Locale.CHINA)
            .format(java.util.Date())
        return """${multiHint}【当前时间】$nowStr（计算时间间隔时必须以此为基准）

【重要】微信聊天布局：左边气泡=对方发的，右边气泡=用户自己发的。绝对禁止把右边的消息当成对方说的话，这是最基本的前提，分析、情绪、时机判断全部基于此。

请仔细阅读截图中的微信聊天记录，严格按以下格式输出，每个标题单独一行：

【情绪】
（一句话描述对方当前情绪，如"开心投入""有些冷淡""在忙没心思""情绪平稳"等）

【时机】
（若截图中没有左边气泡，或左边气泡没有时间戳，此区块留空。只有确认存在左边气泡且能读到时间戳时，才用【当前时间】减去它，一句话说清楚间隔多久、现在该怎么回）

【分析】
你是一名谨慎、真实的聊天分析助手。你的任务是快速指出当前截图里最值得注意的聊天事实，并给出下一步回复方向，不要给每句话附加心理意义。

规则：
1. 只能根据当前截图中可见的真实聊天内容分析，不得脑补背景、关系或动机。
2. 先说具体事实，再说目前能判断到什么，最后给下一步方向。
3. 分析控制在45到90个汉字，最多3句话，适合手机悬浮窗5秒内读完。
4. 只保留“当前事实、可判断程度、下一步方向”，删除重复铺垫和空泛解释。
5. 不要同时罗列多种可能，除非信息确实不足；信息不足时一句话说明即可。
6. 系统消息、好友验证提示、时间提示和界面文字不属于对方真实表达，不得作为兴趣或态度依据。
7. 对“哈哈、嗯、好的、行、哦”等低信息量回复保持谨慎，不得单独据此判断兴趣高低。
8. 避免报告式表达，例如“整体内容较少、尚未进入深入交流状态、提供有价值信息”等。
9. 不使用固定套路词和空泛建议，例如“等等看、主动推进、展现价值、保持神秘感、节奏较平、查户口”等。
10. 不使用列表，不添加标题，不输出回复建议。

写法：
用自然、口语化、克制的中文表达。好的分析像一个真正看过聊天的人在提醒用户：刚发生了什么、现在能不能判断、下一句该注意什么。
【预警】
（仅当存在真实危险信号时才写内容，点出信号本质，不超过25字，不分行，不加前缀标签；若无危险信号，此区块必须完全留空，绝对不写任何文字）

【草稿评审】
仔细看截图最底部的输入框区域。如果用户已经在输入框里打了还没发出去的文字，请对这条草稿做 Naval 三关审阅：
- 评估：（1-2句，直接说这条草稿有没有追求感/信息量/余地，像Naval一样不客气）
- 优化：（给出优化版本，不超过15字，越短越好，不加引号；若草稿已经很好则写"这条已经很好"）
格式严格按：
评估：xxx
优化：xxx
如果输入框为空或看不到草稿，此区块完整留空。

【建议】
给出3条可以直接发出的微信回复，必须承接对方最后一句或当前聊天上下文，不要凭空换话题。

规则：
1. 每条回复必须回应截图里真实出现的内容，优先接住对方最后一句。
2. 禁止凭空抛出无关内容，例如“最近挖到本好书”“刚想到个有趣观点”“突然想问你一个问题”。
3. 禁止虚构用户经历、兴趣、工作或当天发生的事情。
4. 刚认识时，优先围绕称呼、见面场景、加好友缘由、对方刚说的话自然延伸。
5. 每条8到22个汉字，像真人微信消息，不像文案。
6. 三条分别偏向：自然承接、轻松幽默、温和推进。
7. 三条中最多一条使用问句，避免三条都像采访。
8. 不要使用“有趣观点、价值信息、打开话题、建立连接”等过度设计感表达。
9. 回复可以普通，优先自然，不必每一句都追求高情商或惊艳。
10. 严禁加序号、引号、冒号、任何前缀标签，直接输出回复内容本身，每条单独一行。
【禁止用词】回复必须是正常人日常发消息时会说的话，绝对禁止以下两类词：

① AI口癖词：确实、当然、真的、其实、感觉、不得不说、说起来、话说、毕竟、所以、因此、完全、非常、好像、嗯嗯、哈哈、好呢、没错、对啊、是的、挺、超、蛮、怎么说、说真的、讲真、坦白说

② 文艺/诗化词（正常人聊天绝对不用）：奇妙、奇幻、神秘、冒险、魔法、奇迹、梦幻、浪漫、诗意、灵魂、共鸣、治愈、宇宙、星辰、绽放、永恒、珍贵、独特、美好、精彩、完美、绝美、心动、怦然

对比示例——
❌ 假："这段旅程充满了奇妙的冒险，灵魂都共鸣了"
❌ 假："确实，这个角度挺特别的，感觉你思考得很深"
✅ 真："我上次去，导游直接跑路了"$styleHint"""
    }

    private fun parseAnalysisAndReplies(responseBody: String): ReplyResult? {
        return try {
            val json = JSONObject(responseBody)
            val content = json
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
                .trim()

            fun extract(marker: String, nextMarkers: List<String>): String {
                val start = content.indexOf(marker).takeIf { it >= 0 } ?: return ""
                val bodyStart = start + marker.length
                val end = nextMarkers.mapNotNull { nm ->
                    content.indexOf(nm, bodyStart).takeIf { it > bodyStart }
                }.minOrNull() ?: content.length
                return content.substring(bodyStart, end).trim()
            }

            val markers = listOf("【情绪】", "【时机】", "【分析】", "【预警】", "【草稿评审】", "【建议】")
            val emotion    = extract("【情绪】",    markers.drop(1))
            val timeline   = extract("【时机】",    markers.drop(2))
            val analysis   = sanitizeAnalysis(extract("【分析】",    markers.drop(3)))
            val warning    = extract("【预警】",    markers.drop(4))
            val draftRaw   = extract("【草稿评审】", markers.drop(5))
            val repliesRaw = extract("【建议】",    emptyList())

            // 解析草稿评审（格式：评估：xxx\n优化：xxx）
            val draftEvaluation = draftRaw.lines()
                .firstOrNull { it.startsWith("评估：") }?.removePrefix("评估：")?.trim() ?: ""
            val draftOptimized = draftRaw.lines()
                .firstOrNull { it.startsWith("优化：") }?.removePrefix("优化：")?.trim() ?: ""

            val replies = repliesRaw.lines()
                .map { it.trim() }
                .map { stripReplyPrefix(it) }
                .filter { it.isNotEmpty() && it.length > 1 }
                .take(3)

            if (replies.isEmpty()) null
            else ReplyResult(analysis, replies, emotion, warning, "",
                timeline, draftEvaluation, draftOptimized)
        } catch (e: Exception) {
            Log.e(TAG, "解析失败: ${e.message}")
            null
        }
    }

    private fun sanitizeAnalysis(raw: String): String {
        val cleaned = raw.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("【") }
            .joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isBlank()) return ANALYSIS_FALLBACK
        val hasTemplatePhrase = analysisTemplatePhrases.any { phrase -> cleaned.contains(phrase) }
        if (hasTemplatePhrase) {
            Log.w(TAG, "分析包含模板化表达，使用兜底分析")
            return ANALYSIS_FALLBACK
        }
        return compactAnalysis(cleaned)
    }

    private fun compactAnalysis(text: String): String {
        if (text.length <= 95) return text
        val sentences = Regex("[^。！？!?]+[。！？!?]?").findAll(text)
            .map { it.value.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (sentences.isEmpty()) return text.take(90).trimEnd('，', '、', '；', '：') + "。"

        val selected = mutableListOf<String>()
        var total = 0
        for (sentence in sentences.take(3)) {
            val nextTotal = total + sentence.length
            if (selected.isNotEmpty() && nextTotal > 95) break
            selected.add(sentence)
            total = nextTotal
        }
        val compacted = selected.joinToString("").ifBlank { sentences.first() }
        return if (compacted.length <= 95) compacted
        else compacted.take(90).trimEnd('，', '、', '；', '：') + "。"
    }
    private fun stripReplyPrefix(line: String): String {
        // 匹配"任意文字（2-8字）+ 冒号/："开头，剥除
        val colonIdx = line.indexOfFirst { it == '：' || it == ':' }
        if (colonIdx in 1..8) {
            val prefix = line.substring(0, colonIdx)
            // 只有前缀不含空格（避免误剥除正常句子）才剥除
            if (!prefix.contains(' ') && !prefix.contains('，') && !prefix.contains('。')) {
                return line.substring(colonIdx + 1).trim()
            }
        }
        // 剥除 "1." "2." "3." 数字序号
        return line.replace(Regex("^[1-9][.、]\\s*"), "").trim()
    }

    private fun parseReplies(responseBody: String): List<String> {
        return try {
            val json = JSONObject(responseBody)
            val content = json
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
                .trim()

            content.lines()
                .map { it.trim() }
                .map { stripReplyPrefix(it) }
                .filter { it.isNotEmpty() && it.length > 1 }
                .take(3)
        } catch (e: Exception) {
            Log.e(TAG, "解析回复失败: ${e.message}")
            emptyList()
        }
    }
}









