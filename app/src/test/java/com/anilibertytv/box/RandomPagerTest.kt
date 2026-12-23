package com.anilibertytv.box

import com.anilibertytv.box.core.util.Pager
import com.anilibertytv.shared.model.PageDto
import com.anilibertytv.shared.model.PageMetaDto
import com.anilibertytv.shared.model.PaginationDto
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.random.Random

/**
 * Случайные действия со списком по страницам: фильтр меняют, листают, жмут «Повторить», список тихо
 * перечитывается, а сеть то медленная, то пропадает. Когда всё успокоилось, на экране — начало того списка,
 * который выбран, без чужих карточек, повторов и дыр, и «пусто» только там, где и правда пусто.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RandomPagerTest {
    private val pageSize = 10

    @Test fun listIsAlwaysTheChosenOne() = runTest {
        val bad = mutableListOf<String>()
        repeat(400) { seed ->
            val random = Random(seed)
            var filter = 0
            var online = true
            // у каждого фильтра свой список; размеры разные, бывает пустой
            fun all(f: Int) = (0 until listOf(47, 0, 8, 120, 10)[f % 5]).map { f * 1000 + it }
            val pager = Pager<Int>(this, key = { it }) { p ->
                val f = filter
                delay(random.nextLong(5, 900))
                if (!online) throw IOException("нет сети")
                val list = all(f)
                PageDto(list.drop((p - 1) * pageSize).take(pageSize), PageMetaDto(PaginationDto(total = list.size, currentPage = p, totalPages = maxOf(1, (list.size + pageSize - 1) / pageSize))))
            }
            pager.reset()
            val path = StringBuilder()
            repeat(random.nextInt(3, 14)) {
                when (random.nextInt(10)) {
                    0, 1 -> { filter = random.nextInt(5); path.append("фильтр $filter "); pager.reset() }
                    2, 3, 4 -> { path.append("дальше "); pager.loadMore() }
                    5, 6 -> { path.append("перечитать "); pager.refresh() }
                    7 -> { path.append("повторить "); if (pager.state.value.error != null) repeat(random.nextInt(1, 3)) { pager.retry() } }
                    else -> { online = !online; path.append(if (online) "[сеть есть] " else "[сети нет] ") }
                }
                val ms = random.nextLong(0, 700)
                path.append("$ms "); advanceTimeBy(ms)
            }
            advanceUntilIdle()
            val s = pager.state.value
            val want = all(filter)
            val what = "очередь $seed: $path → карточек ${s.items.size} из ${want.size}, грузится ${s.loading}, ошибка ${s.error}, конец ${s.end}"
            if (s.loading) bad += "$what: грузится вечно"
            if (s.items != want.take(s.items.size)) bad += "$what: не тот список: ${s.items.take(3)}…"
            if (s.items.isEmpty() && want.isNotEmpty() && s.error == null) bad += "$what: «пусто» вместо ошибки"
            if (s.end && s.items.size != want.size) bad += "$what: конец раньше времени"
        }
        assertTrue("плохо ${bad.size}:\n" + bad.take(8).joinToString("\n"), bad.isEmpty())
    }
}
