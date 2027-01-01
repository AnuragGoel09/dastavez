package com.anurag.dastavez.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.anurag.dastavez.core.ai.AiConfig
import com.anurag.dastavez.core.ai.AiProvider
import com.anurag.dastavez.core.ai.AiProviderRegistry
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Remembers the chosen AI provider and one configuration per provider. */
class AiSettings(context: Context, private val registry: AiProviderRegistry) {
    private val preferences = context.getSharedPreferences("ai", Context.MODE_PRIVATE)
    private val secrets = KeystoreCipher()

    var providerId: String
        get() = preferences.getString("provider", OFF) ?: OFF
        set(value) {
            preferences.edit().putString("provider", value).apply()
            active = null
        }

    /** The service also gives the second opinion on scanned papers. Off until the user saves a service. */
    var sortsPapers: Boolean
        get() = preferences.getBoolean("sorts", false)
        set(value) = preferences.edit().putBoolean("sorts", value).apply()

    val isNew: Boolean get() = !preferences.contains("sorts")

    fun config(id: String): AiConfig {
        val factory = registry.find(id)
        return AiConfig(
            apiKey = preferences.getString("$id.key", null)?.let(secrets::decrypt).orEmpty(),
            model = preferences.getString("$id.model", null) ?: factory?.defaultModel.orEmpty(),
            baseUrl = preferences.getString("$id.url", null) ?: factory?.defaultBaseUrl.orEmpty(),
            account = preferences.getString("$id.account", null).orEmpty(),
        )
    }

    fun save(id: String, config: AiConfig) {
        preferences.edit()
            .putString("$id.key", if (config.apiKey.isBlank()) null else secrets.encrypt(config.apiKey.trim()))
            .putString("$id.model", config.model.trim())
            .putString("$id.url", config.baseUrl.trim())
            .putString("$id.account", config.account.trim())
            .apply()
        active = null
    }

    /** Null when AI is off or not set up. */
    fun activeProvider(): AiProvider? = (active ?: Active(providerId.let { registry.create(it, config(it)) }).also { active = it }).provider

    /** Reading the key from the Keystore is slow, and a scan asks for the provider for every paper. */
    private class Active(val provider: AiProvider?)
    @Volatile private var active: Active? = null

    companion object {
        const val OFF = "off"
    }
}

/** Encrypts with a key that the phone's Keystore never reveals. */
private class KeystoreCipher {
    fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val encrypted = cipher.doFinal(value.toByteArray())
        return "${encode(cipher.iv)}:${encode(encrypted)}"
    }

    fun decrypt(value: String): String? = try {
        val (iv, encrypted) = value.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        }
        String(cipher.doFinal(encrypted))
    } catch (_: GeneralSecurityException) {
        null // The Keystore key is gone, so the user enters the API key again.
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "dastavez.ai"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
