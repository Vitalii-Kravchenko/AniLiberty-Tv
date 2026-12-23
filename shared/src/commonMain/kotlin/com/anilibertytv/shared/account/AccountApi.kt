package com.anilibertytv.shared.account

import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.model.AgeRatingDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.PageDto
import com.anilibertytv.shared.model.ValueDto
import com.anilibertytv.shared.model.ReleaseDto
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlin.random.Random

/** Токена нет: действие доступно только после входа. */
class NotLoggedInException : Exception("Нужен вход в аккаунт")

/** Сервер больше не принимает токен: сессию закрыли (выход на сайте, «Закрыть все сессии»). */
class SessionExpiredException(cause: Throwable? = null) : Exception("Сессия закончилась", cause)

/** Источник токена. Хранит его приложение (зашифрованно), здесь только чтение и сброс. */
interface TokenSource {
    fun token(): String?

    /** Сессия закрыта на сервере: приложение забывает токен и показывает «Войти». */
    fun onSessionExpired()
}

/** Ответ на попытку входа по коду. */
sealed interface OtpLoginResult {
    data class Success(val token: String) : OtpLoginResult

    /** 401: код ещё не подтверждён на сайте — спрашиваем снова через 3 с. */
    data object Pending : OtpLoginResult

    /** 404: код просрочен или не найден — берём новый. */
    data object Expired : OtpLoginResult
}

/** Ответ на вход по логину и паролю. */
sealed interface PasswordLoginResult {
    data class Success(val token: String) : PasswordLoginResult
    data object WrongCredentials : PasswordLoginResult
}

/**
 * Запросы аккаунта (PLAN §7). Те же зеркала и клиент, что у [com.anilibertytv.shared.api.AniLibertyApi];
 * токен добавляется заголовком `Authorization: Bearer …`.
 */
class AccountApi(
    private val client: HttpClient,
    private val mirrors: MirrorManager,
    private val tokens: TokenSource,
) {
    private suspend fun call(
        method: HttpMethod,
        path: String,
        auth: Boolean,
        block: HttpRequestBuilder.() -> Unit = {},
    ): HttpResponse {
        val token = if (auth) tokens.token() ?: throw NotLoggedInException() else null
        return try {
            mirrors.execute { base ->
                client.request(base + ApiConfig.API_PREFIX + path) {
                    this.method = method
                    if (token != null) {
                        bearerAuth(token)
                        // ответы аккаунта личные: дисковый кэш HTTP их не хранит
                        header(HttpHeaders.CacheControl, "no-store")
                    }
                    block()
                }
            }
        } catch (e: ClientRequestException) {
            if (token == null || !sessionClosed(e, token)) throw e
            // пока шёл ответ, могли войти заново: новый вход не трогаем
            if (tokens.token() == token) tokens.onSessionExpired()
            throw SessionExpiredException(e)
        }
    }

    /**
     * Сессию закрыли на сайте? Сервер отвечает на такой токен не 401, а 403 «This action is
     * unauthorized» (проверено 23.12.2026) — раньше приложение этого не понимало: телевизор считал
     * себя вошедшим, а ♥, «Моё» и прогресс молча не работали. Тем же 403 сервер или Cloudflare могут
     * закрыть и что-то одно, поэтому переспрашиваем профиль — его отдают любому живому токену.
     */
    private suspend fun sessionClosed(e: ClientRequestException, token: String): Boolean = when {
        e.response.status == HttpStatusCode.Unauthorized -> true
        !refused(e) -> false
        tokens.token() != token -> true
        else -> try {
            mirrors.execute { base ->
                client.request(base + ApiConfig.API_PREFIX + "/accounts/users/me/profile") {
                    bearerAuth(token)
                    header(HttpHeaders.CacheControl, "no-store")
                    // без метки сервер ещё минуту отдаёт профиль и закрытой сессии — из своего кэша
                    parameter("_v", "$session-${Random.nextInt(1, Int.MAX_VALUE)}")
                }
            }
            false
        } catch (p: ClientRequestException) {
            p.response.status == HttpStatusCode.Unauthorized || refused(p)
        } catch (p: CancellationException) {
            throw p
        } catch (p: Exception) {
            false
        }
    }

    private suspend fun refused(e: ClientRequestException): Boolean =
        e.response.status == HttpStatusCode.Forbidden && runCatching { e.response.bodyAsText() }.getOrDefault("").contains("unauthorized", ignoreCase = true)

    /**
     * Сервер кэширует ответы аккаунта по адресу запроса (проверено 16.12.2026): сразу после
     * «♥», оценки или коллекции GET ещё минуту-другую отдаёт старое. Заголовки no-cache он
     * не слушает, поэтому к чтениям добавляется метка `_v`: она своя у каждого запуска и меняется
     * после каждого изменения — новый адрес, свежий ответ. Без метки первый запрос после перезапуска
     * получал ответ прошлого запуска: не видел ♥, поставленное минуту назад, серию, досмотренную на
     * телефоне, и закрытую сессию. Между изменениями кэш сервера работает как обычно.
     */
    private val session = Random.nextInt(1, Int.MAX_VALUE)
    private var writes = 0

    private suspend inline fun <reified T> authGet(path: String, noinline block: HttpRequestBuilder.() -> Unit = {}): T =
        call(HttpMethod.Get, path, auth = true) {
            block()
            parameter("_v", "$session-$writes")
        }.body()

    private suspend fun authJson(method: HttpMethod, path: String, body: Any): HttpResponse =
        call(method, path, auth = true) {
            contentType(ContentType.Application.Json)
            setBody(body)
        }.also { writes++ }

    // ── Вход и выход ──

    /** Новый код для входа с телефона. */
    suspend fun otpGet(deviceId: String): OtpGetDto =
        call(HttpMethod.Post, "/accounts/otp/get", auth = false) {
            contentType(ContentType.Application.Json)
            setBody(DeviceIdBody(deviceId))
        }.body()

    /** Проверка кода: подтвердили ли его на сайте. */
    suspend fun otpLogin(code: String, deviceId: String): OtpLoginResult = try {
        val t = call(HttpMethod.Post, "/accounts/otp/login", auth = false) {
            contentType(ContentType.Application.Json)
            setBody(OtpLoginBody(code.toInt(), deviceId))
        }.body<TokenDto>()
        OtpLoginResult.Success(t.token)
    } catch (e: ClientRequestException) {
        when (e.response.status) {
            HttpStatusCode.Unauthorized -> OtpLoginResult.Pending
            HttpStatusCode.NotFound, HttpStatusCode.UnprocessableEntity -> OtpLoginResult.Expired
            else -> throw e
        }
    }

    suspend fun passwordLogin(login: String, password: String): PasswordLoginResult = try {
        val t = call(HttpMethod.Post, "/accounts/users/auth/login", auth = false) {
            contentType(ContentType.Application.Json)
            setBody(PasswordLoginBody(login, password))
        }.body<TokenDto>()
        PasswordLoginResult.Success(t.token)
    } catch (e: ClientRequestException) {
        when (e.response.status) {
            HttpStatusCode.Unauthorized, HttpStatusCode.UnprocessableEntity -> PasswordLoginResult.WrongCredentials
            else -> throw e
        }
    }

    /** Закрывает сессию на сервере. Ошибку сети не пробрасываем: токен приложение забудет в любом случае. */
    suspend fun logout() {
        runCatching { call(HttpMethod.Post, "/accounts/users/auth/logout", auth = true) }
    }

    suspend fun profile(): ProfileDto = authGet("/accounts/users/me/profile")

    // ── Избранное ──

    suspend fun favoriteIds(): Set<Int> = authGet<List<Int>>("/accounts/users/me/favorites/ids").toSet()

    suspend fun favorites(
        page: Int,
        limit: Int = 30,
        sort: FavoriteSort = FavoriteSort.FreshDesc,
        search: String? = null,
        filter: FavoriteFilter = FavoriteFilter(),
    ): PageDto<ReleaseDto> = authGet("/accounts/users/me/favorites/releases") {
        parameter("page", page)
        parameter("limit", limit)
        parameter("exclude", CatalogFilter.GRID_EXCLUDE)
        parameter("f[sorting]", sort.apiValue)
        if (!search.isNullOrBlank()) parameter("f[search]", search)
        filter.params().forEach { (k, v) -> parameter(k, v) }
    }

    /**
     * Значения фильтров избранного — четыре коротких запроса параллельно, только когда
     * открыли «Фильтры». Жанры по алфавиту, годы от новых к старым.
     */
    suspend fun favoriteRefs(): FavoriteRefs = refs("/accounts/users/me/favorites/references")

    /** Значения фильтров коллекций — общие для всех пяти коллекций (так их отдаёт API). */
    suspend fun collectionRefs(): FavoriteRefs = refs("/accounts/users/me/collections/references")

    private suspend fun refs(base: String): FavoriteRefs = coroutineScope {
        val genres = async { authGet<List<GenreDto>>("$base/genres") }
        val types = async { authGet<List<ValueDto>>("$base/types") }
        val years = async { authGet<List<Int>>("$base/years") }
        val ages = async { authGet<List<AgeRatingDto>>("$base/age-ratings") }
        FavoriteRefs(
            genres = genres.await().sortedBy { it.name },
            types = types.await().filter { it.value != null },
            years = years.await().sortedDescending(),
            ageRatings = ages.await().filter { it.value != null },
        )
    }

    suspend fun addFavorite(releaseId: Int) {
        authJson(HttpMethod.Post, "/accounts/users/me/favorites", listOf(ReleaseIdBody(releaseId)))
    }

    suspend fun removeFavorite(releaseId: Int) {
        authJson(HttpMethod.Delete, "/accounts/users/me/favorites", listOf(ReleaseIdBody(releaseId)))
    }

    // ── Коллекции ──

    /** Релиз → коллекция, в которой он лежит (у релиза не больше одной). */
    suspend fun collectionIds(): Map<Int, CollectionType> =
        AccountTuples.collections(authGet<List<JsonArray>>("/accounts/users/me/collections/ids"))

    suspend fun collection(
        type: CollectionType,
        page: Int,
        limit: Int = 30,
        search: String? = null,
        filter: FavoriteFilter = FavoriteFilter(),
    ): PageDto<ReleaseDto> = authGet("/accounts/users/me/collections/releases") {
        parameter("type_of_collection", type.apiValue)
        parameter("page", page)
        parameter("limit", limit)
        parameter("exclude", CatalogFilter.GRID_EXCLUDE)
        if (!search.isNullOrBlank()) parameter("f[search]", search)
        // те же фильтры, что у избранного (`f[genres]`, `f[types]`, `f[years]`, `f[age_ratings]`)
        filter.params().forEach { (k, v) -> parameter(k, v) }
    }

    /** Кладёт релиз в коллекцию; если он был в другой — сервер его переносит. */
    suspend fun setCollection(releaseId: Int, type: CollectionType) {
        authJson(HttpMethod.Post, "/accounts/users/me/collections", listOf(CollectionBody(releaseId, type.apiValue)))
    }

    suspend fun removeFromCollection(releaseId: Int) {
        authJson(HttpMethod.Delete, "/accounts/users/me/collections", listOf(ReleaseIdBody(releaseId)))
    }

    // ── История и таймкоды ──

    suspend fun history(
        page: Int,
        limit: Int = 30,
        period: HistoryPeriod? = null,
        status: HistoryStatus? = null,
    ): HistoryPageDto = authGet("/accounts/users/me/views/history") {
        parameter("page", page)
        parameter("limit", limit)
        period?.let { parameter("f[period]", it.apiValue) }
        status?.let { parameter("f[status]", it.apiValue) }
    }

    /** Все таймкоды аккаунта или только изменённые после [sinceIso]. */
    suspend fun timecodes(sinceIso: String? = null): List<RemoteTimecode> =
        AccountTuples.timecodes(
            authGet<List<JsonArray>>("/accounts/users/me/views/timecodes") {
                if (sinceIso != null) parameter("since", sinceIso)
            },
        )

    /** Таймкоды одного релиза с датами изменения (для страницы релиза и слияния). */
    suspend fun releaseTimecodes(releaseId: Int): List<EpisodeViewDto> =
        authGet("/anime/releases/$releaseId/episodes/timecodes")

    /** Отправка пакета; больше [TimecodeQueue.MAX_BATCH] за раз сервер не принимает. */
    suspend fun saveTimecodes(items: List<TimecodeUpload>) {
        if (items.isEmpty()) return
        authJson(HttpMethod.Post, "/accounts/users/me/views/timecodes", items)
    }

    suspend fun deleteTimecodes(episodeIds: List<String>) {
        if (episodeIds.isEmpty()) return
        authJson(HttpMethod.Delete, "/accounts/users/me/views/timecodes", episodeIds.map(::EpisodeIdBody))
    }

    // ── Оценка ──

    suspend fun rating(releaseId: Int): Int? = authGet<OwnRatingDto>("/anime/releases/$releaseId/rating").score

    suspend fun setRating(releaseId: Int, score: Int): Int? {
        require(score in 1..10) { "Оценка от 1 до 10" }
        return authJson(HttpMethod.Post, "/anime/releases/$releaseId/rating", ScoreBody(score)).body<OwnRatingDto>().score
    }

    suspend fun removeRating(releaseId: Int) {
        call(HttpMethod.Delete, "/anime/releases/$releaseId/rating", auth = true)
        writes++
    }

    // ── Настройки аккаунта (§7.4; форматы из кода сайта, проверены 17.12.2026) ──

    /** POST формы настроек: 422 превращается в [AccountFormException] с полем из [fields]. */
    private suspend fun form(path: String, body: Any, fields: List<String>): HttpResponse = try {
        authJson(HttpMethod.Post, path, body)
    } catch (e: ClientRequestException) {
        if (e.response.status != HttpStatusCode.UnprocessableEntity) throw e
        throw parseFormError(e.response.bodyAsText(), fields)
    }

    /** Новый никнейм; ответ — профиль целиком. */
    suspend fun updateNickname(nickname: String): ProfileDto =
        form("$ACCOUNT_SETTINGS/updateNickname", NicknameBody(nickname), listOf("new_nickname")).body()

    /** Новый логин; ответ — профиль целиком. Проверять формат до вызова: сервер не проверяет ([AccountRules]). */
    suspend fun updateLogin(login: String): ProfileDto =
        form("$ACCOUNT_SETTINGS/updateLogin", LoginBody(login), listOf("new_login")).body()

    /** Смена пароля. Текущий пустой — если пароля не было (так у сайта). */
    suspend fun updatePassword(current: String, new: String, confirmation: String) {
        form(
            "$ACCOUNT_SETTINGS/updatePassword",
            PasswordBody(current, new, confirmation),
            listOf("current_password", "new_password", "new_password_confirmation"),
        )
    }

    /** Устройства, где выполнен вход. */
    suspend fun sessions(): List<UserSessionDto> = authGet("/accounts/users/me/settings/sessions/fetchUserSessions")

    suspend fun closeSession(id: String) {
        call(HttpMethod.Delete, "/accounts/users/me/settings/sessions/deleteUserSession/$id", auth = true)
        writes++
    }

    suspend fun closeOtherSessions() {
        call(HttpMethod.Delete, "/accounts/users/me/settings/sessions/deleteAllOtherSessions", auth = true)
        writes++
    }

    /**
     * Переворачивает рекламный флаг; ответ — профиль с новым значением. Повторный запрос того же
     * флага сразу после первого сервер не выполняет (проверено 17.12.2026), поэтому верим только
     * ответу, а не своему ожиданию.
     */
    suspend fun toggleAd(toggle: AdToggle): ProfileDto =
        call(HttpMethod.Post, "/accounts/users/me/settings/site/${toggle.endpoint}", auth = true).also { writes++ }.body()

    private companion object {
        const val ACCOUNT_SETTINGS = "/accounts/users/me/settings/account"
    }
}
