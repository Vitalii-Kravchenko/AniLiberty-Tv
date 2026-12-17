package com.anilibertytv.shared.mirror

/** Результат проверки одного адреса в «Сеть и зеркала → Проверить соединение» (§7.5). */
sealed interface MirrorCheck {
    data object Checking : MirrorCheck
    /** Ответил за [ms] миллисекунд. */
    data class Ok(val ms: Long) : MirrorCheck
    /** Не ответил: нет сети, таймаут, 5xx или сервер сказал, что не работает. */
    data object Failed : MirrorCheck
}
