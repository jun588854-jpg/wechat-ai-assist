package com.aiassist.wechat

import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 订阅管理器
 *
 * 安全说明：激活码只能由服务端数据库原子兑换。
 * 客户端只保存服务端返回的订阅到期时间，不能在本地生成、校验或增加订阅天数。
 */
object SubscriptionManager {

    const val SUB_DAYS_DEFAULT = 30

    /** 微信号（用户添加微信后付款，你发激活码） */
    const val WECHAT_ID = "YJlifestyle"

    /** 订阅月费标注（仅用于 UI 展示） */
    const val PRICE_LABEL = "月付 ¥28 · 季度 ¥58 · 半年 ¥98"

    private const val PREFS = "subscription"
    private const val K_EXPIRY = "sub_expiry"
    private const val K_INSTALL_ID = "install_id"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    enum class ActivationResult(val message: String) {
        SUCCESS("激活成功"),
        INVALID_FORMAT("激活码格式不正确"),
        INVALID_CODE("激活码无效"),
        ALREADY_USED("此激活码已被使用"),
        EXPIRED("激活码已过期"),
        DISABLED("激活码已停用"),
        RATE_LIMITED("请求过于频繁，请稍后再试"),
        SERVER_REQUIRED("激活码服务未配置，请联系客服处理"),
        NETWORK_ERROR("网络异常，请稍后重试")
    }

    fun isAccessAllowed(context: Context) =
        isSubscriptionActive(context)

    fun isSubscriptionActive(context: Context) =
        System.currentTimeMillis() < prefs(context).getLong(K_EXPIRY, 0L)

    fun subscriptionDaysLeft(context: Context): Int {
        val expiry = prefs(context).getLong(K_EXPIRY, 0L)
        return ((expiry - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0L).toInt()
    }

    fun subscriptionExpiryText(context: Context): String {
        val days = subscriptionDaysLeft(context)
        return if (days > 0) "订阅有效，剩余 $days 天" else ""
    }

    suspend fun activateCode(context: Context, code: String): ActivationResult = withContext(Dispatchers.IO) {
        val clean = normalizeActivationCode(code)
        if (clean.length !in 6..64) return@withContext ActivationResult.INVALID_FORMAT

        val baseUrl = BuildConfig.ACTIVATION_API_BASE_URL.trim().trimEnd('/')
        if (baseUrl.isBlank()) return@withContext ActivationResult.SERVER_REQUIRED

        val requestId = UUID.randomUUID().toString()
        val bodyJson = JSONObject()
            .put("code", clean)
            .put("user_id", installId(context))
            .put("device_id", deviceId(context))
            .put("install_id", installId(context))
            .put("request_id", requestId)

        val request = Request.Builder()
            .url("$baseUrl/api/activation/redeem")
            .addHeader("Content-Type", "application/json")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                val resultCode = json?.optString("result_code").orEmpty()

                if (response.code == 429 || resultCode == "rate_limited") {
                    return@withContext ActivationResult.RATE_LIMITED
                }

                if (response.isSuccessful && json?.optBoolean("ok") == true) {
                    val expireText = json.optString("subscription_expire_at")
                    val expireAt = runCatching { Instant.parse(expireText).toEpochMilli() }.getOrNull()
                    if (expireAt != null && expireAt > System.currentTimeMillis()) {
                        prefs(context).edit().putLong(K_EXPIRY, expireAt).apply()
                        return@withContext ActivationResult.SUCCESS
                    }
                    return@withContext ActivationResult.NETWORK_ERROR
                }

                return@withContext when (resultCode) {
                    "used" -> ActivationResult.ALREADY_USED
                    "expired" -> ActivationResult.EXPIRED
                    "disabled" -> ActivationResult.DISABLED
                    "invalid_code" -> ActivationResult.INVALID_CODE
                    "missing_request_id" -> ActivationResult.INVALID_CODE
                    else -> ActivationResult.NETWORK_ERROR
                }
            }
        } catch (_: Exception) {
            ActivationResult.NETWORK_ERROR
        }
    }

    /**
     * 本地激活码生成已停用。请改用服务端创建 activation_codes 记录。
     */
    fun generateCode(daysFromNow: Int): String = "SERVER-ONLY"

    private fun normalizeActivationCode(code: String): String =
        code.trim().uppercase().replace("-", "").replace(" ", "")

    private fun installId(context: Context): String {
        val p = prefs(context)
        val existing = p.getString(K_INSTALL_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val fresh = UUID.randomUUID().toString()
        p.edit().putString(K_INSTALL_ID, fresh).apply()
        return fresh
    }

    private fun deviceId(context: Context): String =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "default"

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences("${PREFS}_${deviceId(context)}", Context.MODE_PRIVATE)
}
