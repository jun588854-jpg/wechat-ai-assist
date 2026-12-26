package com.aiassist.wechat

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Not a data class: never include credentials in a generated toString().
internal class ArkConfig(val key: String, val model: String) {
    init {
        require(key.length in 8..512 && key.all { it.code in 33..126 } && !key.contains("://"))
        require(model.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{1,159}")) && model != key)
    }
}

internal object ArkSettings {
    const val MISSING = "请先在设置中填写火山方舟 API Key 和视觉模型 ID。"
    private const val ALIAS = "community-ark-v1"
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val IV_LENGTH = 12
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "ark.enc"))
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun createKey() = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        generateKey()
    }

    fun hasSaved(context: Context) = file(context).baseFile.isFile

    @Synchronized fun read(context: Context): ArkConfig? = runCatching {
        val bytes = file(context).readFully()
        val key = store().getKey(ALIAS, null) as SecretKey
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, IV_LENGTH))
        val plain = cipher.doFinal(bytes, IV_LENGTH, bytes.size - IV_LENGTH).decodeToString()
        ArkConfig(plain.substringBefore('\n'), plain.substringAfter('\n'))
    }.getOrNull()

    @Synchronized fun save(context: Context, config: ArkConfig) {
        val key = store().getKey(ALIAS, null) as? SecretKey ?: createKey()
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == IV_LENGTH)
        val encrypted = cipher.iv + cipher.doFinal((config.key + "\n" + config.model).encodeToByteArray())
        val target = file(context)
        val out = target.startWrite()
        try {
            out.write(encrypted)
            target.finishWrite(out)
        } catch (e: Exception) {
            target.failWrite(out)
            throw e
        }
        check(read(context)?.let { it.key == config.key && it.model == config.model } == true)
    }

    @Synchronized fun clear(context: Context) {
        store().deleteEntry(ALIAS)
        file(context).delete()
        check(!hasSaved(context))
    }
}
