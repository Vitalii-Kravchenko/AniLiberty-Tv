package com.anilibertytv.shared.screensaver

import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** Откуда аниме попало в заставку — от этого зависит плашка («Смотрю», «Избранное»…). */
enum class SaverSource { Watching, Favorite, Planned, Season, Fresh, Local }

/** Кадр без спойлера: из 1-й серии или из уже просмотренной. */
@Serializable
data class SaverFrame(val url: String, val episode: String)

/** Одно аниме в заставке (макет 34). Описания нет специально: в нём бывают сюжетные повороты. */
@Serializable
data class SaverItem(
    val releaseId: Int,
    val alias: String,
    val title: String,
    val year: Int? = null,
    val type: String? = null,
    val episodesTotal: Int? = null,
    val age: String? = null,
    val genres: List<String> = emptyList(),
    val poster: String? = null,
    /** Маленькая версия постера — для «Стены постеров» и размытого фона. */
    val posterSmall: String? = null,
    val source: SaverSource = SaverSource.Season,
    /** Последний просмотренный на этом устройстве эпизод («эпизод 6 из 12»). */
    val episode: String? = null,
    val frames: List<SaverFrame> = emptyList(),
)

/** Что попадает в заставку и в каком порядке (§7.5, макет 34). Чистые функции — под тестами. */
object SaverPlan {
    /** Больше не нужно: смена раз в 15 с — это уже 6 минут без повторов. */
    const val MAX_ITEMS = 24

    /** «Стене постеров» нужно больше: на экране сразу три десятка постеров, и повторяться они не должны. */
    const val WALL_ITEMS = 60

    /** Смена картинки, мс: 15 с; при «Анимации: Выключены» — 30 с. */
    const val SWITCH_MS = 15_000L
    const val SWITCH_STILL_MS = 30_000L

    /** «По очереди»: сколько держится один стиль. */
    const val STYLE_MS = 3 * 60_000L

    /** Через сколько бездействия включается заставка внутри приложения. */
    const val IDLE_MS = 5 * 60_000L

    /** Новые данные — не чаще раза в час. */
    const val REFRESH_MS = 60 * 60_000L

    /**
     * Группы в порядке важности: с входом — «Смотрю», «Избранное», «Запланировано», затем
     * «Аниме сезона» и новые релизы; гостю — только последние два. Повторы убираются (первая группа
     * главнее), заблокированные релизы и релизы без постера — тоже.
     */
    fun mix(groups: List<Pair<SaverSource, List<ReleaseDto>>>, episodes: Map<Int, String> = emptyMap(), max: Int = WALL_ITEMS): List<SaverItem> {
        val seen = HashSet<Int>()
        val out = ArrayList<SaverItem>()
        for ((source, list) in groups) for (r in list) {
            if (out.size >= max) return out
            if (r.isBlockedByCopyrights || r.poster?.best() == null || !seen.add(r.id)) continue
            out += item(r, source, episodes[r.id])
        }
        return out
    }

    fun item(r: ReleaseDto, source: SaverSource, episode: String? = null) = SaverItem(
        releaseId = r.id,
        alias = r.alias,
        title = r.name.main,
        year = r.year,
        type = r.type?.description,
        episodesTotal = r.episodesTotal,
        age = r.ageRating?.label,
        genres = r.genres.map { it.name }.filter { it.isNotBlank() }.take(3),
        poster = ImageUrlResolver.resolve(r.poster?.best()),
        posterSmall = ImageUrlResolver.resolve(r.poster?.optimized?.preview ?: r.poster?.preview ?: r.poster?.best()),
        source = source,
        episode = episode,
    )

    /**
     * Кадры без спойлеров: только 1-я серия и те, что уже посмотрели целиком. Кадр серии,
     * которую смотрят сейчас, не берём: он может быть дальше сохранённого места.
     */
    fun safeFrames(episodes: List<EpisodeDto>, watched: Set<String>): List<SaverFrame> {
        val first = episodes.minByOrNull { it.ordinal }
        return episodes.sortedBy { it.ordinal }
            .filter { it == first || it.id in watched }
            .mapNotNull { e -> ImageUrlResolver.resolve(e.preview?.best())?.let { SaverFrame(it, e.number) } }
            .distinctBy { it.url }
    }

    /**
     * Заставка без сети: из [lists] (сохранённая заставка, главная, просмотренное) — только те аниме,
     * чей постер уже лежит в кеше картинок ([cached]). Иначе вместо картинки был бы чёрный экран.
     */
    fun offline(lists: List<List<SaverItem>>, max: Int = WALL_ITEMS, cached: (String) -> Boolean): List<SaverItem> =
        lists.flatten().distinctBy { it.releaseId }
            .filter { it.poster?.let(cached) == true }
            .take(max)
            .map { it.copy(frames = it.frames.filter { f -> cached(f.url) }) }

    /**
     * Для «Стены»: без аниме, которые выглядят одинаково. У частей одного аниме бывает один и тот же постер под разными
     * адресами («История о перекуре за супермаркетом» и её «Мини-сериал»), поэтому сравниваем и адрес, и название: одно
     * продолжает другое — остаётся первое.
     */
    fun different(items: List<SaverItem>): List<SaverItem> {
        val out = ArrayList<SaverItem>()
        for (i in items) if (out.none { it.releaseId == i.releaseId || it.poster == i.poster || sameTitle(it.title, i.title) }) out += i
        return out
    }

    private fun sameTitle(a: String, b: String): Boolean {
        val (short, long) = listOf(a.trim(), b.trim()).sortedBy { it.length }
        return short.isNotEmpty() && long.startsWith(short, ignoreCase = true) && long.getOrNull(short.length)?.isLetterOrDigit() != true
    }

    /**
     * Сдвиг часов и текста при каждой смене (OLED): 8–24 dp по каждой оси в случайную сторону.
     */
    fun oledShift(random: Random = Random): Pair<Int, Int> {
        fun one() = random.nextInt(8, 25) * if (random.nextBoolean()) 1 else -1
        return one() to one()
    }
}
