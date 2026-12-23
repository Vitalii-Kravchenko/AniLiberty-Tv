package com.anilibertytv.box

import androidx.lifecycle.SavedStateHandle
import com.anilibertytv.box.core.util.Pager
import com.anilibertytv.shared.model.PageDto
import com.anilibertytv.shared.model.PageMetaDto
import com.anilibertytv.shared.model.PaginationDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Бесконечная подгрузка каталога (§4.7): страницы, конец списка, ошибка, сброс без смешивания ответов. */
@OptIn(ExperimentalCoroutinesApi::class)
class PagerTest {
    private fun page(items: List<Int>, page: Int, pages: Int, total: Int = 70) =
        PageDto(items, PageMetaDto(PaginationDto(total = total, currentPage = page, totalPages = pages)))

    @Test fun loadsPagesUntilEnd() = runTest(UnconfinedTestDispatcher()) {
        val pager = Pager<Int>(this, key = { it }) { p -> page(((p - 1) * 30 until minOf(p * 30, 70)).toList(), p, 3) }
        pager.reset()
        assertEquals(30, pager.state.value.items.size)
        assertEquals(70, pager.state.value.total)
        pager.loadMore()
        pager.loadMore()
        assertEquals(70, pager.state.value.items.size)
        assertTrue(pager.state.value.end)
        pager.loadMore()
        assertEquals(70, pager.state.value.items.size)
    }

    @Test fun duplicatesBetweenPagesDropped() = runTest(UnconfinedTestDispatcher()) {
        val pager = Pager<Int>(this, key = { it }) { p -> page(if (p == 1) listOf(1, 2, 3) else listOf(3, 4), p, 2) }
        pager.reset()
        pager.loadMore()
        assertEquals(listOf(1, 2, 3, 4), pager.state.value.items)
    }

    @Test fun errorThenRetry() = runTest(UnconfinedTestDispatcher()) {
        var fail = true
        val pager = Pager<Int>(this, key = { it }) { p ->
            if (p == 2 && fail) error("сеть")
            page(listOf(p), p, 3)
        }
        pager.reset()
        pager.loadMore()
        assertNotNull(pager.state.value.error)
        pager.loadMore() // при ошибке сам не повторяет
        assertEquals(listOf(1), pager.state.value.items)
        fail = false
        pager.retry()
        assertEquals(listOf(1, 2), pager.state.value.items)
    }

    /** Дочитали до третьей страницы: тихое перечитывание не обрезает список до первой. */
    @Test fun refreshKeepsLoadedPages() = runTest(UnconfinedTestDispatcher()) {
        var first = 0
        val pager = Pager<Int>(this, key = { it }) { p -> page((first + (p - 1) * 30 until minOf(first + p * 30, 100)).toList(), p, 4, total = 100) }
        pager.reset()
        pager.loadMore()
        pager.loadMore()
        assertEquals(90, pager.state.value.items.size)
        first = 1 // первого больше нет
        pager.refresh()
        assertEquals((1 until 91).toList(), pager.state.value.items)
        assertFalse(pager.state.value.end)
        pager.loadMore()
        assertEquals((1 until 100).toList(), pager.state.value.items)
        assertTrue(pager.state.value.end)
    }

    /** Перечитывание началось, когда следующая страница уже грузилась: она не должна потеряться. */
    @Test fun nextPageSurvivesRefresh() = runTest {
        val slow = CompletableDeferred<Unit>()
        var second = 0
        val pager = Pager<Int>(this, key = { it }) { p -> if (p == 2 && ++second == 1) slow.await(); page(listOf(p), p, 2) }
        pager.reset()
        runCurrent()
        pager.loadMore()
        runCurrent()
        pager.refresh()
        runCurrent()
        assertEquals(listOf(1, 2), pager.state.value.items)
        assertFalse(pager.state.value.loading)
    }

    /** Дошли до конца списка, пока он тихо перечитывался: следующая страница всё равно придёт. */
    @Test fun nextPageWantedDuringRefresh() = runTest {
        val slow = CompletableDeferred<Unit>()
        var calls = 0
        val pager = Pager<Int>(this, key = { it }) { p -> if (++calls == 2) slow.await(); page(listOf(p), p, 2) }
        pager.reset()
        runCurrent()
        pager.refresh()
        runCurrent()
        pager.loadMore()
        assertEquals(listOf(1), pager.state.value.items)
        slow.complete(Unit)
        runCurrent()
        assertEquals(listOf(1, 2), pager.state.value.items)
        assertFalse(pager.state.value.loading)
    }

    /** Сеть вернулась: прежний список на экране, пока не пришёл новый; не пришёл — остаётся. */
    @Test fun refreshKeepsListUntilLoaded() = runTest {
        val slow = CompletableDeferred<PageDto<Int>>()
        var calls = 0
        val pager = Pager<Int>(this, key = { it }) { p ->
            when (++calls) { 1 -> page(listOf(1, 2), p, 1); 2 -> slow.await(); else -> error("сеть") }
        }
        pager.reset()
        runCurrent()
        pager.refresh()
        runCurrent()
        assertEquals(listOf(1, 2), pager.state.value.items)
        slow.complete(page(listOf(3, 1), 1, 1))
        runCurrent()
        assertEquals(listOf(3, 1), pager.state.value.items)
        assertFalse(pager.state.value.loading)
        pager.refresh()
        runCurrent()
        assertEquals(listOf(3, 1), pager.state.value.items)
        assertEquals(null, pager.state.value.error)
    }

    @Test fun resetCancelsOldRequest() = runTest {
        val slow = CompletableDeferred<PageDto<Int>>()
        var source = 0
        val pager = Pager<Int>(this, key = { it }) { p -> if (source == 0) slow.await() else page(listOf(100 + p), p, 1) }
        pager.reset()
        runCurrent()
        assertTrue(pager.state.value.firstLoad)
        source = 1
        pager.reset()
        runCurrent()
        slow.complete(page(listOf(1, 2, 3), 1, 1))
        runCurrent()
        assertEquals(listOf(101), pager.state.value.items)
        assertFalse(pager.state.value.loading)
    }

    /** Дочитали до третьей страницы, а систему подвела память: в новом процессе список сразу из трёх страниц. */
    @Test fun pagesComeBackAfterProcessDeath() = runTest(UnconfinedTestDispatcher()) {
        val saved = SavedStateHandle()
        fun pager() = Pager<Int>(this, key = { it }, saved) { p -> page(((p - 1) * 10 until p * 10).toList(), p, 7) }
        pager().run { reset(); loadMore(); loadMore() }
        val next = pager()
        val sizes = mutableListOf<Int>()
        backgroundScope.launch { next.state.collect { sizes += it.items.size } }
        next.reset()
        assertEquals((0 until 30).toList(), next.state.value.items)
        assertFalse("показали одну страницу, и место потерялось: $sizes", 10 in sizes)
        assertFalse(next.state.value.end)
        next.loadMore()
        assertEquals(40, next.state.value.items.size)
        // новые фильтры — снова с первой страницы
        next.reset()
        assertEquals(10, next.state.value.items.size)
    }

    /** Одна из прежних страниц не пришла: показываем, что есть; остальное догрузится. */
    @Test fun processDeathThenPageFails() = runTest(UnconfinedTestDispatcher()) {
        val saved = SavedStateHandle(mapOf("pages" to 3))
        var fail = true
        val pager = Pager<Int>(this, key = { it }, saved) { p -> if (p == 2 && fail) error("сеть"); page(((p - 1) * 10 until p * 10).toList(), p, 3) }
        pager.reset()
        assertEquals(10, pager.state.value.items.size)
        assertFalse(pager.state.value.loading)
        fail = false
        pager.loadMore()
        pager.loadMore()
        assertEquals(30, pager.state.value.items.size)
        assertTrue(pager.state.value.end)
    }

    /** «Повторить» нажали дважды и сразу сменили фильтр: ответ на старый запрос в новый список не попадает. */
    @Test fun doubleRetryThenReset() = runTest {
        var filter = 0
        var online = false
        val answers = mutableListOf<CompletableDeferred<Unit>>()
        val pager = Pager<Int>(this, key = { it }) { p ->
            val f = filter
            if (!online) error("нет сети")
            CompletableDeferred<Unit>().also { answers += it }.await()
            page((0 until 10).map { f * 100 + it }, p, 1, total = 10)
        }
        pager.reset(); runCurrent()
        assertNotNull(pager.state.value.error)
        online = true
        pager.retry(); pager.retry(); runCurrent()
        filter = 1
        pager.reset(); runCurrent()
        answers.forEach { it.complete(Unit) }
        runCurrent()
        assertEquals((100 until 110).toList(), pager.state.value.items)
    }

    /** Тихое перечитывание не вышло, а показывать нечего: ошибка с «Повторить», а не «пусто». */
    @Test fun failedRefreshOfNothingIsError() = runTest(UnconfinedTestDispatcher()) {
        val pager = Pager<Int>(this, key = { it }) { error("нет сети") }
        pager.reset()
        pager.refresh()
        assertFalse(pager.state.value.loading)
        assertNotNull(pager.state.value.error)
    }
}
