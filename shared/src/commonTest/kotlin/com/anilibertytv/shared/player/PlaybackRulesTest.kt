package com.anilibertytv.shared.player

import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.SkipRangeDto
import com.anilibertytv.shared.player.PlaybackRules.Segment
import com.anilibertytv.shared.player.PlaybackRules.Start
import com.anilibertytv.shared.progress.ContinueWatching
import com.anilibertytv.shared.progress.LocalTimecode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackRulesTest {
    private val op = SkipRangeDto(138, 225)
    private val ed = SkipRangeDto(1330, 1420)

    @Test
    fun startDecision() {
        assertEquals(Start.FromBeginning, PlaybackRules.start(null, 1420))
        assertEquals(Start.FromBeginning, PlaybackRules.start(30, 1420))
        assertEquals(Start.Ask(751), PlaybackRules.start(751, 1420))
        // 95% и больше — досмотрено, начинаем сначала без вопроса
        assertEquals(Start.FromBeginning, PlaybackRules.start(1349, 1420))
        assertEquals(Start.FromBeginning, PlaybackRules.start(500, 1420, watched = true))
    }

    @Test
    fun segments() {
        assertEquals(Segment.Opening, PlaybackRules.segmentAt(138.0, op, ed))
        assertNull(PlaybackRules.segmentAt(225.0, op, ed))
        assertEquals(Segment.Ending, PlaybackRules.segmentAt(1400.5, op, ed))
        assertNull(PlaybackRules.segmentAt(150.0, SkipRangeDto(null, null), null))
        assertEquals(225, PlaybackRules.skipTarget(Segment.Opening, op, ed))
    }

    @Test
    fun nextCard() {
        assertEquals(1330, PlaybackRules.nextCardFrom(1420, ed))
        assertEquals(1400, PlaybackRules.nextCardFrom(1420, SkipRangeDto(null, null)))
        // с отсчётом: он кончается вместе с серией
        assertEquals(1410, PlaybackRules.nextCardFrom(1420, null, 10))
        // титры за 5 с до конца: отсчёт всё равно полный
        assertEquals(1405, PlaybackRules.nextCardFrom(1420, SkipRangeDto(1415, 1420), 15))
        // после титров анонс следующей серии — карточка на титрах
        assertEquals(1290, PlaybackRules.nextCardFrom(1420, SkipRangeDto(1290, 1380), 10))
    }

    /** После титров ещё шесть минут серии (Arknights, 8-я): карточка с отсчётом их перескакивала. */
    @Test
    fun sceneAfterCredits() {
        val early = SkipRangeDto(993, 1082)
        assertEquals(1410, PlaybackRules.nextCardFrom(1420, early, 10))
        assertEquals(false, PlaybackRules.isWatched(1100, 1420, early))
        assertEquals(Segment.Ending, PlaybackRules.segmentAt(1000.0, null, early))
        // опенинг, отмеченный как эндинг (Metallic Rouge, 3-я)
        assertEquals(1365, PlaybackRules.nextCardFrom(1375, SkipRangeDto(155, 238), 10))
    }

    /** Следующая включилась сама на титрах: это 91–94%, но серия досмотрена. */
    @Test
    fun creditsMeanWatched() {
        val credits = SkipRangeDto(1290, 1380)
        assertEquals(false, PlaybackRules.isWatched(1289, 1420, credits))
        assertTrue(PlaybackRules.isWatched(1300, 1420, credits))
        assertEquals(false, PlaybackRules.isWatched(1300, 1420))
        assertEquals(Start.FromBeginning, PlaybackRules.start(1300, 1420, ending = credits))
    }

    /** Эндинг не отмечен: досмотрена там, где титры обычно начинаются. Отмечен или неизвестен — как раньше. */
    @Test
    fun watchedWithoutMarks() {
        val none = SkipRangeDto()
        for ((dur, from) in listOf(300 to 270, 1000 to 900, 1420 to 1321, 2700 to 2511, 5400 to 5130)) {
            assertEquals(false, PlaybackRules.isWatched(from - 1, dur, none), "$dur")
            assertTrue(PlaybackRules.isWatched(from, dur, none), "$dur")
        }
        assertEquals(false, PlaybackRules.isWatched(1325, 1420), "отметок не знаем")
        assertEquals(false, PlaybackRules.isWatched(1325, 1420, SkipRangeDto(993, 1082)), "после титров сцена")
        assertEquals(false, PlaybackRules.isWatched(1325, 1420, SkipRangeDto(1330, 1420)), "титры ещё не пошли")
    }

    /** Опечатки в отметках, как они есть на сайте. */
    @Test
    fun marksAreCleaned() {
        fun marks(op: SkipRangeDto?, ed: SkipRangeDto?, dur: Int? = 1422) =
            PlaybackRules.cleaned(ep("x", 1.0, 1).copy(duration = dur, opening = op, ending = ed)).let { it.opening to it.ending }
        val none = SkipRangeDto()
        assertEquals(op to SkipRangeDto(1316, 1422), marks(op, SkipRangeDto(1316, 80606)))
        assertEquals(none to none, marks(SkipRangeDto(7140, 12540), SkipRangeDto(78600, 84000)))
        // только начало: титры до конца; далеко от конца — непонятно, где они кончаются
        assertEquals(null to SkipRangeDto(1330, 1422), marks(null, SkipRangeDto(1330, null)))
        assertEquals(null to SkipRangeDto(128, null), marks(null, SkipRangeDto(128, null)))
        // только конец: опенинг с первой секунды
        assertEquals(SkipRangeDto(0, 90) to null, marks(SkipRangeDto(null, 90), null))
        assertEquals(SkipRangeDto(null, 1263) to null, marks(SkipRangeDto(null, 1263), null))
        assertEquals(none to none, marks(none, none))
        // длительность неизвестна — не трогаем
        assertEquals(op to SkipRangeDto(1316, 80606), marks(op, SkipRangeDto(1316, 80606), null))
    }

    @Test
    fun episodeOrder() {
        val eps = listOf(ep("c", 3.0, 3), ep("a", 1.0, 1), ep("b", 2.0, 2))
        assertEquals("b", PlaybackRules.next(eps, "a")?.id)
        assertNull(PlaybackRules.next(eps, "c"))
        assertEquals("b", PlaybackRules.previous(eps, "c")?.id)
        assertNull(PlaybackRules.previous(eps, "a"))
    }

    @Test
    fun seekAcceleration() {
        assertEquals(10, PlaybackRules.seekStepSec(0))
        assertEquals(30, PlaybackRules.seekStepSec(6))
        assertEquals(60, PlaybackRules.seekStepSec(20))
        // «Шаг перемотки» из настроек: при удержании шаг не меньше выбранного
        assertEquals(5, PlaybackRules.seekStepSec(0, 5))
        assertEquals(30, PlaybackRules.seekStepSec(6, 5))
        assertEquals(30, PlaybackRules.seekStepSec(0, 30))
        assertEquals(30, PlaybackRules.seekStepSec(6, 30))
        assertEquals(60, PlaybackRules.seekStepSec(20, 30))
    }

    @Test
    fun clock() {
        assertEquals("1:18", PlaybackRules.clock(78))
        assertEquals("25:42", PlaybackRules.clock(1542))
        assertEquals("1:02:15", PlaybackRules.clock(3735))
    }

    @Test
    fun qualityPick() {
        val e = EpisodeDto(id = "x", hls480 = "a", hls720 = "b")
        assertEquals(listOf(Quality.P720, Quality.P480), Quality.available(e))
        assertEquals(Quality.P720, Quality.pick(e, Quality.P1080))
        assertEquals(Quality.P480, Quality.pick(e, Quality.P480))
        assertEquals(Quality.P720, Quality.pick(EpisodeDto(id = "y", hls720 = "b"), Quality.P480))
    }

    @Test
    fun continueWatching() {
        val list = listOf(
            tc("r1e1", 1, pos = 1400, upd = 1, next = "r1e2"),
            tc("r1e2", 1, pos = 300, upd = 5),
            tc("r2e5", 2, pos = 1419, upd = 10, next = "r2e6"),
            tc("r3e9", 3, pos = 1419, upd = 20, next = null),
        )
        val items = ContinueWatching.build(list)
        // r3 досмотрен и следующего нет — его в ряду нет; r2 — следующий эпизод с нуля
        assertEquals(listOf(2, 1), items.map { it.releaseId })
        assertTrue(items[0].isNext)
        assertEquals("r2e6", items[0].episodeId)
        assertEquals("r1e2", items[1].episodeId)
        assertEquals(300, items[1].positionSec)
    }

    /** Сняли отметку со 2-й серии, а смотрят 5-ю: «Продолжить» остаётся на 5-й. */
    @Test
    fun unwatchedMarkIsNotWatching() {
        val list = listOf(tc("e5", 1, pos = 700, upd = 10, next = "e6"), tc("e2", 1, pos = 0, upd = 99, next = "e3"))
        assertEquals("e5", ContinueWatching.build(list).single().episodeId)
        assertEquals("e5", ContinueWatching.forRelease(list, 1)?.episodeId)
        assertNull(ContinueWatching.forRelease(list.drop(1), 1))
    }

    /** Досмотрели последнюю вышедшую, потом вышла новая: предлагаем её, а не смотреть с первой. */
    @Test
    fun newEpisodeAfterFinished() {
        val seen = listOf(tc("e2", 1, pos = 1420, upd = 10, next = null))
        val now = listOf(ep("e1", 1.0, 1), ep("e2", 2.0, 2))
        assertNull(ContinueWatching.forRelease(seen, 1, now))
        val item = ContinueWatching.forRelease(seen, 1, now + ep("e3", 3.0, 3))
        assertEquals("e3" to "3", item?.episodeId to item?.episodeNumber)
        // недосмотренная остаётся недосмотренной
        val half = listOf(tc("e2", 1, pos = 700, upd = 10, next = null))
        assertEquals("e2", ContinueWatching.forRelease(half, 1, now + ep("e3", 3.0, 3))?.episodeId)
    }

    /** Досмотрели 2-ю из трёх, 3-я не вышла: последняя просмотренная, а не первая. Вышла или аниме закончено — обычные правила. */
    @Test
    fun upToDateIsNotFromTheStart() {
        val r = ReleaseDto(id = 1, episodesTotal = 3, episodes = listOf(ep("e1", 1.0, 1), ep("e2", 2.0, 2)))
        val seen = listOf(tc("e1", 1, pos = 1420, upd = 5, next = "e2"), tc("e2", 1, pos = 1420, upd = 10, next = null))
        assertEquals("e2", ContinueWatching.upToDate(seen, r)?.id)
        assertNull(ContinueWatching.upToDate(seen, r.copy(episodesTotal = 2)))
        assertNull(ContinueWatching.upToDate(seen, r.copy(episodes = r.episodes + ep("e3", 3.0, 3))))
        assertNull(ContinueWatching.upToDate(emptyList(), r))
        assertNull(ContinueWatching.upToDate(listOf(tc("e2", 1, pos = 700, upd = 10, next = null)), r))
        assertEquals("e2", ContinueWatching.upToDate(seen, r.copy(episodesTotal = null, isOngoing = true))?.id)
        assertNull(ContinueWatching.upToDate(seen, r.copy(episodesTotal = null)))
    }

    /** Остановили на титрах, ✓ у серии стоит — кнопка предлагает следующую, а не последние две минуты. */
    @Test
    fun stoppedOnCreditsOffersNext() {
        val eps = listOf(ep("e1", 1.0, 1).copy(ending = SkipRangeDto(1290, 1380)), ep("e2", 2.0, 2))
        val item = ContinueWatching.forRelease(listOf(tc("e1", 1, pos = 1300, upd = 10, next = "e2")), 1, eps)
        assertEquals("e2" to true, item?.episodeId to item?.isNext)
        assertEquals("e1", ContinueWatching.forRelease(listOf(tc("e1", 1, pos = 1200, upd = 10, next = "e2")), 1, eps)?.episodeId)
    }

    @Test
    fun toggleDuringLoading() {
        assertTrue(PlaybackRules.togglePauses(isPlaying = true, playWhenReady = true, started = true, buffering = false))
        assertTrue(PlaybackRules.togglePauses(isPlaying = false, playWhenReady = true, started = true, buffering = true))
        // серия ещё открывается; уже на паузе; закончилась
        assertEquals(false, PlaybackRules.togglePauses(isPlaying = false, playWhenReady = true, started = false, buffering = true))
        assertEquals(false, PlaybackRules.togglePauses(isPlaying = false, playWhenReady = false, started = true, buffering = true))
        assertEquals(false, PlaybackRules.togglePauses(isPlaying = false, playWhenReady = true, started = true, buffering = false))
    }

    private fun ep(id: String, ord: Double, sort: Int) = EpisodeDto(id = id, ordinal = ord, sortOrder = sort)

    private fun tc(id: String, rel: Int, pos: Int, upd: Long, next: String? = null) = LocalTimecode(
        episodeId = id, releaseId = rel, releaseAlias = "a$rel", releaseName = "R$rel", poster = null,
        episodeNumber = "1", episodeName = null, preview = null, positionSec = pos, durationSec = 1420,
        watched = false, updatedAtMs = upd, nextEpisodeId = next, nextEpisodeNumber = next?.let { "2" },
    )
}
