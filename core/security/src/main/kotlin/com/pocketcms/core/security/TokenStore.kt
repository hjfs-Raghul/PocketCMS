package com.pocketcms.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import org.json.JSONObject

class Tokens(
    val clientId: String,
    val accessToken: String,
    /** Epoch millis; 0 means the token does not expire. */
    val expiresAt: Long,
    val refreshToken: String?,
)

/** AES-GCM encrypted with a key that never leaves the Android Keystore. */
@Singleton
class TokenStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("secure_tokens", Context.MODE_PRIVATE)

    fun save(tokens: Tokens) {
        val plain = JSONObject()
            .put("client", tokens.clientId)
            .put("access", tokens.accessToken)
            .put("expires", tokens.expiresAt)
            .put("refresh", tokens.refreshToken ?: "")
            .toString()
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = cipher.iv + cipher.doFinal(plain.toByteArray())
        prefs.edit().putString(ENTRY, Base64.encodeToString(data, Base64.NO_WRAP)).commit()
    }

    fun read(): Tokens? {
        val stored = prefs.getString(ENTRY, null) ?: return null
        return try {
            val data = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, IV_BYTES))
            val json = JSONObject(String(cipher.doFinal(data, IV_BYTES, data.size - IV_BYTES)))
            Tokens(
                json.getString("client"),
                json.getString("access"),
                json.getLong("expires"),
                json.getString("refresh").ifEmpty { null },
            )
        } catch (e: Exception) {
            // Key lost or data damaged: the only safe recovery is signing in again.
            clear()
            null
        }
    }

    fun clear() {
        prefs.edit().remove(ENTRY).commit()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ALIAS = "pocketcms_tokens"
        const val ENTRY = "github"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
