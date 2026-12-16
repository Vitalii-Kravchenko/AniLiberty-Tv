package com.anilibertytv.shared.account

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Состояние экрана входа по коду (§7.1, макет 22). */
sealed interface OtpState {
    /** Запрашиваем код. */
    data object Loading : OtpState

    /** Код показан; [lifetimeMs] — сколько он ещё живёт (для кольца-таймера). */
    data class Code(val code: String, val lifetimeMs: Long) : OtpState

    /** Нет связи: через [retryInMs] попробуем снова, экран показывает «Нет соединения». */
    data class Offline(val retryInMs: Long) : OtpState

    /** Код подтвердили на сайте. */
    data class Success(val token: String) : OtpState
}

/** Минимальный интерфейс для опроса: удобно подменять в тестах. */
interface OtpClient {
    suspend fun otpGet(deviceId: String): OtpGetDto
    suspend fun otpLogin(code: String, deviceId: String): OtpLoginResult
}

fun AccountApi.asOtpClient(): OtpClient = object : OtpClient {
    override suspend fun otpGet(deviceId: String) = this@asOtpClient.otpGet(deviceId)
    override suspend fun otpLogin(code: String, deviceId: String) = this@asOtpClient.otpLogin(code, deviceId)
}

/**
 * Вход по коду: получить код, показывать его и каждые [pollMs] спрашивать сервер.
 * 401 — ждём дальше; 404 или истёк срок — сразу новый код; сбой сети при опросе
 * не прерывает показ кода. Поток заканчивается на [OtpState.Success]; закрытие экрана
 * отменяет его вместе с опросом.
 */
fun otpLoginFlow(
    client: OtpClient,
    deviceId: String,
    pollMs: Long = 3_000,
    offlineRetryMs: Long = 5_000,
): Flow<OtpState> = flow {
    emit(OtpState.Loading)
    while (true) {
        val otp = try {
            client.otpGet(deviceId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            emit(OtpState.Offline(offlineRetryMs))
            delay(offlineRetryMs)
            continue
        }
        val lifetime = (otp.remainingTime * 1000).toLong().takeIf { it > 0 } ?: DEFAULT_LIFETIME_MS
        emit(OtpState.Code(otp.otp.code, lifetime))
        var waited = 0L
        while (waited < lifetime) {
            delay(pollMs)
            waited += pollMs
            val r = try {
                client.otpLogin(otp.otp.code, deviceId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                continue
            }
            when (r) {
                is OtpLoginResult.Success -> {
                    emit(OtpState.Success(r.token))
                    return@flow
                }
                OtpLoginResult.Pending -> Unit
                OtpLoginResult.Expired -> break
            }
        }
    }
}

private const val DEFAULT_LIFETIME_MS = 300_000L
