package com.anilibertytv.box

import com.anilibertytv.box.feature.home.HeroSlide
import com.anilibertytv.box.feature.home.HomeData
import com.anilibertytv.box.feature.player.PlayerUi
import com.anilibertytv.box.feature.release.ReleaseData
import com.anilibertytv.shared.model.AgeRatingDto
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ExternalRatingDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.RatingDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.model.SkipRangeDto
import com.anilibertytv.shared.model.ValueDto
import com.anilibertytv.shared.player.Quality
import com.anilibertytv.shared.progress.ContinueItem
import com.anilibertytv.shared.progress.LocalTimecode

/** Данные для скриншот-тестов: как в макетах (релиз «Ночь дурака»). Картинки в тестах не грузятся. */
object Samples {
    private val names = listOf("Паучья лилия", "Сапфировая ягода", "Лириопе", "Лотос", "Ункария клювовидная", "Вербена")

    val episodes = names.mapIndexed { i, n ->
        EpisodeDto(
            id = "ep${i + 1}", name = n, ordinal = (i + 1).toDouble(), sortOrder = i + 1,
            opening = SkipRangeDto(0, 90), ending = SkipRangeDto(1_400, 1_490),
            hls480 = "https://cache.libria.fun/480.m3u8", hls720 = "https://cache.libria.fun/720.m3u8",
            hls1080 = if (i < 5) "https://cache.libria.fun/1080.m3u8" else null,
            duration = 1_542 + i * 17, releaseId = 1,
        )
    }

    val release = ReleaseDto(
        id = 1, alias = "fool-night", name = NameDto("Ночь дурака", "Fool Night"), year = 2026,
        type = ValueDto("TV", "ТВ"), season = ValueDto("winter", "зима"),
        description = "В будущем Земля погрузилась в вечную ночь: солнце скрыто облаками, и растения больше не растут. " +
            "Чтобы выжить, люди стали превращаться в растения-«Транспланты». Тосиро Курумэ продаёт своё тело за деньги, " +
            "но после операции начинает слышать голоса растений.",
        notification = "Выходит по мере готовности",
        isOngoing = true, ageRating = AgeRatingDto(label = "16+"), episodesTotal = 12, averageDuration = 26,
        favorites = 2_431,
        rating = RatingDto(8.7, 1_284, mapOf("10" to 520, "9" to 310, "8" to 190, "7" to 120, "6" to 60, "5" to 40, "4" to 18, "3" to 10, "2" to 6, "1" to 10)),
        shikimori = ExternalRatingDto(8.2), mal = ExternalRatingDto(8.05),
        genres = listOf("Фантастика", "Драма", "Сэйнэн", "Мистика", "Триллер").mapIndexed { i, g -> GenreDto(i, g) },
        latestEpisode = episodes.last(), episodes = episodes,
    )

    val others = listOf(
        "Магическая битва", "Поднятие уровня в одиночку: Восстание из тени — очень длинное название для проверки",
        "Провожающая в последний путь Фрирен", "Ван-Пис", "Клинок, рассекающий демонов", "Дандадан", "Атака титанов", "Семья шпиона",
    ).mapIndexed { i, n ->
        ReleaseDto(
            id = 10 + i, alias = "r$i", name = NameDto(n), year = 2025 + i % 2, type = ValueDto("TV", "ТВ"),
            rating = RatingDto(if (i % 3 == 0) 9.2 else 8.1, 300), freshAt = null,
            latestEpisode = EpisodeDto(id = "l$i", ordinal = (i + 3).toDouble()),
        )
    }

    val home = HomeData(
        slides = listOf(HeroSlide(release, R.string.home_over_new_episode, null)) + others.take(3).map { HeroSlide(it, R.string.home_over_recommended, null) },
        latest = listOf(release) + others,
        today = others.take(5).map { ScheduleItemDto(it, publishedEpisode = it.latestEpisode) },
        recommended = others.reversed(),
    )

    /** Главная со всеми рядами этапа 2: «Видео AniLiberty» и «Аниме сезона». */
    val homeFull = home.copy(
        videos = listOf(
            "Как АниЛибрия пишет озвучку аниме — большой выпуск о студии" to 30_154,
            "АНИМЕ ЗИМА 2027" to 180_188,
            "Закулисье AniLiberty" to 2_432,
            "Закулисье AniLiberty (Расширенная версия)" to 0,
        ).mapIndexed { i, (t, v) -> com.anilibertytv.shared.model.VideoDto(id = i + 1, title = t, views = v, videoId = "v$i", isAnnounce = i == 1) },
        season = others.shuffled(kotlin.random.Random(3)),
        seasonKey = com.anilibertytv.box.feature.home.SeasonKey(3, 2026),
    )

    /** Ряды «Франшизы» и «Жанры» (§4.3 п.9–10). */
    val homeAll = homeFull.copy(
        franchises = listOf(
            Triple("Дом теней", 2021 to 2022, 2), Triple("Магическая битва", 2020 to 2025, 4),
            Triple("Провожающая в последний путь Фрирен", 2023 to 2026, 2), Triple("Атака титанов", 2013 to 2023, 7),
            Triple("Моб Психо 100", 2016 to 2022, 3),
        ).mapIndexed { i, (n, y, parts) ->
            com.anilibertytv.shared.model.FranchiseDto(
                id = "fr$i", name = n, nameEnglish = "Franchise $i", firstYear = y.first, lastYear = y.second,
                totalReleases = parts, totalEpisodes = parts * 12,
            )
        },
        genres = listOf("Магия" to 110, "Драма" to 862, "Комедия" to 1_204, "Психологическое" to 147, "Фэнтези" to 731, "Сэйнэн" to 288, "Спорт" to 64)
            .mapIndexed { i, (n, c) -> GenreDto(100 + i, n, totalReleases = c) },
    )

    val continueItems = listOf(
        ContinueItem(1, "fool-night", "Ночь дурака", null, "ep5", "5", "Ункария клювовидная", null, 751, 1_579, false, 3),
        ContinueItem(10, "r0", "Магическая битва", null, "x4", "4", null, null, 0, 0, true, 2),
        ContinueItem(12, "r2", "Провожающая в последний путь Фрирен", null, "x9", "9", null, null, 1_400, 1_500, false, 1),
    )

    val timecodes: Map<String, LocalTimecode> = (1..5).associate { n ->
        val ep = episodes[n - 1]
        val watched = n < 5
        ep.id to LocalTimecode(
            ep.id, 1, "fool-night", "Ночь дурака", null, ep.number, ep.name, null,
            if (watched) ep.duration!! else 751, ep.duration!!, watched, n.toLong(),
        )
    }

    val releaseData = ReleaseData(release, null, others)

    val player = PlayerUi(
        release = release, episodes = episodes, episode = episodes[4],
        qualities = Quality.available(episodes[4]), quality = null, playing = Quality.P1080,
        timecodes = timecodes,
    )
}
