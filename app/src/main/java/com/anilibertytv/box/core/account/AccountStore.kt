package com.anilibertytv.box.core.account

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.anilibertytv.box.core.datastore.ResetBroken
import com.anilibertytv.box.core.datastore.save
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.api.ApiJson
import kotlinx.coroutines.flow.first
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.accountPrefs by preferencesDataStore("account", corruptionHandler = ResetBroken)

/**
 * Данные входа (PLAN §7.1): токен, `device_id` для входа по коду, последний профиль
 * (чтобы меню сразу показало ник без сети) и время последней синхронизации.
 *
 * Токен хранится зашифрованным ключом из Android Keystore (AES-GCM): ключ не покидает
 * защищённое хранилище, поэтому копия файла настроек без приставки бесполезна.
 */
class AccountStore(private val context: Context, private val cipher: TokenCipher = KeystoreCipher()) {
    private object K {
        val token = stringPreferencesKey("token")
        val deviceId = stringPreferencesKey("device_id")
        val profile = stringPreferencesKey("profile")
        val lastPull = stringPreferencesKey("last_pull")
    }

    private suspend fun prefs(): Preferences = context.accountPrefs.data.first()

    suspend fun token(): String? = prefs()[K.token]?.let { runCatching { cipher.decrypt(it) }.getOrNull() }

    suspend fun setToken(token: String?) = context.accountPrefs.save {
        if (token == null) {
            it.remove(K.token)
            it.remove(K.profile)
            it.remove(K.lastPull)
        } else {
            // ник прежнего аккаунта новому не показываем
            it.remove(K.profile)
            it[K.token] = cipher.encrypt(token)
        }
    }

    /** UUID устройства: создаётся один раз и не меняется (сайт видит его в списке сессий). */
    suspend fun deviceId(): String {
        prefs()[K.deviceId]?.let { return it }
        val id = UUID.randomUUID().toString()
        context.accountPrefs.save { it[K.deviceId] = id }
        return id
    }

    suspend fun profile(): ProfileDto? =
        prefs()[K.profile]?.let { runCatching { ApiJson.decodeFromString<ProfileDto>(it) }.getOrNull() }

    suspend fun setProfile(p: ProfileDto) = context.accountPrefs.save {
        // почту и прочие личные поля на диск не кладём — для меню хватает ника и аватара
        it[K.profile] = ApiJson.encodeToString(ProfileDto.serializer(), p.copy(email = null, torrents = null))
    }

    suspend fun lastPull(): String? = prefs()[K.lastPull]
    suspend fun setLastPull(iso: String) = context.accountPrefs.save { it[K.lastPull] = iso }
}

interface TokenCipher {
    fun encrypt(plain: String): String
    fun decrypt(stored: String): String
}

/**
 * AES-256-GCM с ключом в Android Keystore. Если Keystore на приставке сломан (бывает на
 * дешёвых прошивках), токен хранится как есть в закрытой папке приложения с пометкой `p:` —
 * иначе такой зритель не смог бы оставаться в аккаунте после перезапуска.
 */
class KeystoreCipher : TokenCipher {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    override fun encrypt(plain: String): String = runCatching {
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.doFinal(plain.toByteArray())
        "k:" + b64(c.iv) + ":" + b64(out)
    }.getOrElse { "p:$plain" }

    override fun decrypt(stored: String): String {
        if (stored.startsWith("p:")) return stored.removePrefix("p:")
        val (_, iv, data) = stored.split(":", limit = 3)
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, unb64(iv)))
        return String(c.doFinal(unb64(data)))
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "account_token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
