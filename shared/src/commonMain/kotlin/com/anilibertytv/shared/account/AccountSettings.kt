package com.anilibertytv.shared.account

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

// ── Настройки аккаунта (PLAN §7.4): никнейм, логин, пароль, сессии, реклама ──

/**
 * Сессия из `GET …/settings/sessions/fetchUserSessions` (проверено 17.12.2026).
 * Устройство и браузер сервер отдаёт как попало: неизвестное поле — `false`, версия — число
 * (`18.7`), поэтому они разбираются вручную через [text].
 */
@Serializable
data class UserSessionDto(
    val id: String,
    val device: JsonObject? = null,
    val browser: JsonObject? = null,
    val location: SessionLocationDto? = null,
    @SerialName("is_mobile") val isMobile: Boolean = false,
    @SerialName("is_desktop") val isDesktop: Boolean = false,
    @SerialName("is_current") val isCurrent: Boolean = false,
    @SerialName("last_active") val lastActive: String? = null,
) {
    val deviceName: String? get() = device.text("name")
    val platform: String? get() = device.text("platform")
    val browserName: String? get() = browser.text("name")

    /**
     * Название — как у сайта: «Safari 27.2 · iPhone», без устройства — платформа;
     * ничего не известно — null (экран пишет «Неизвестное устройство»).
     */
    val title: String?
        get() {
            val b = listOfNotNull(browserName, browser.text("version")).joinToString(" ")
            return listOfNotNull(b, deviceName ?: platform).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { null }
        }

    /** Страна: название, а если его нет — код ISO (экран переводит код на русский). */
    val country: String? get() = location?.country?.trim()?.ifEmpty { null } ?: location?.isoCode?.trim()?.ifEmpty { null }
}

@Serializable
data class SessionLocationDto(
    val country: String? = null,
    @SerialName("iso_code") val isoCode: String? = null,
)

/** Строка из поля, где сервер вместо пустоты пишет `false`, а вместо строки — число. */
internal fun JsonObject?.text(key: String): String? {
    val p = this?.get(key) as? JsonPrimitive ?: return null
    if (!p.isString && (p.content == "true" || p.content == "false" || p.content == "null")) return null
    return p.content.trim().ifEmpty { null }
}

/** Три рекламных переключателя сайта (§7.6). Каждый запрос переворачивает флаг и возвращает профиль. */
enum class AdToggle(val endpoint: String) {
    VideoAds("toggleIsWithVideoAds"),
    VideoAdsAlways("toggleIsWithVideoAdsAlways"),
    ContentAds("toggleIsWithContentAds"),
    ;

    fun valueIn(p: ProfileDto): Boolean = when (this) {
        VideoAds -> p.isWithVideoAds ?: true
        VideoAdsAlways -> p.isWithVideoAdsAlways ?: false
        ContentAds -> p.isWithContentAds ?: true
    }
}

/**
 * Сервер не принял форму (422): [field] — поле с ошибкой (`new_login`, `current_password`…),
 * [message] — текст сервера как есть. Без поля — общая ошибка.
 */
class AccountFormException(val field: String?, message: String) : Exception(message)

@Serializable
internal data class NicknameBody(@SerialName("new_nickname") val newNickname: String)

@Serializable
internal data class LoginBody(@SerialName("new_login") val newLogin: String)

@Serializable
internal data class PasswordBody(
    @SerialName("current_password") val currentPassword: String,
    @SerialName("new_password") val newPassword: String,
    @SerialName("new_password_confirmation") val newPasswordConfirmation: String,
)

/**
 * Разбор ответа 422 `{"errors":{"поле":["текст"]}}` (или `{"message": …}`): первое поле из [fields],
 * у которого есть ошибка, — как у сайта; иначе любое.
 */
internal fun parseFormError(body: String, fields: List<String>): AccountFormException {
    val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
    val errors = root?.get("errors") as? JsonObject
    fun first(e: JsonElement?): String? = ((e as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.content
    val field = fields.firstOrNull { first(errors?.get(it)) != null } ?: errors?.keys?.firstOrNull { first(errors[it]) != null }
    val text = field?.let { first(errors?.get(it)) } ?: (root?.get("message") as? JsonPrimitive)?.content.orEmpty()
    return AccountFormException(field, text)
}

/**
 * Проверки до отправки. Сервер их не делает (проверено 17.12.2026): принимает логин с пробелами
 * и «!», а на никнейм длиннее ~250 символов отвечает 500. Поэтому ограничения — свои.
 */
object AccountRules {
    const val NICKNAME_MAX = 32
    const val LOGIN_MIN = 3
    const val LOGIN_MAX = 32
    const val PASSWORD_MIN = 6
    const val PASSWORD_MAX = 120

    enum class Problem { Empty, TooLong, TooShort, BadChars, Same, Mismatch }

    private val loginChars = Regex("^[A-Za-z0-9._-]+$")

    fun nickname(new: String, current: String?): Problem? {
        val t = new.trim()
        return when {
            t.isEmpty() -> Problem.Empty
            t.length > NICKNAME_MAX -> Problem.TooLong
            t == current -> Problem.Same
            else -> null
        }
    }

    fun login(new: String, current: String?): Problem? = when {
        new.isEmpty() -> Problem.Empty
        !loginChars.matches(new) -> Problem.BadChars
        new.length < LOGIN_MIN -> Problem.TooShort
        new.length > LOGIN_MAX -> Problem.TooLong
        new == current -> Problem.Same
        else -> null
    }

    /** Текущий пароль может быть пустым: так сайт меняет пароль тем, у кого его не было. */
    fun password(new: String, confirmation: String): Problem? = when {
        new.isEmpty() -> Problem.Empty
        new.length < PASSWORD_MIN -> Problem.TooShort
        new.length > PASSWORD_MAX -> Problem.TooLong
        new != confirmation -> Problem.Mismatch
        else -> null
    }
}
