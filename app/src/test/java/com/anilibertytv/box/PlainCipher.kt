package com.anilibertytv.box

import com.anilibertytv.box.core.account.TokenCipher

/** Токен как есть: Android Keystore в тестах нет. */
internal object PlainCipher : TokenCipher {
    override fun encrypt(plain: String) = plain
    override fun decrypt(stored: String) = stored
}
