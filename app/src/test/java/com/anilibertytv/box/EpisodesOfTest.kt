package com.anilibertytv.box

import androidx.test.core.app.ApplicationProvider
import com.anilibertytv.box.core.util.AppLocale
import com.anilibertytv.box.feature.home.episodesOf
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** «5 из 12 эпизодов» на главной, странице аниме и в плеере: числа не спорят друг с другом. */
@RunWith(RobolectricTestRunner::class)
class EpisodesOfTest {
    private val res = AppLocale.wrap(ApplicationProvider.getApplicationContext()).resources

    private fun text(total: Int?, vararg numbers: Double) = episodesOf(
        res, ReleaseDto(id = 1, episodesTotal = total, episodes = numbers.map { EpisodeDto(id = "$it", ordinal = it) }),
    )

    @Test
    fun usual() {
        assertEquals("2 из 12 эпизодов", text(12, 1.0, 2.0))
        assertEquals("12 эпизодов", text(12))
        assertEquals("2 эпизод", text(null, 1.0, 2.0))
        assertEquals(null, text(null))
    }

    /** Как на сайте: 13 серий при «12», 10 серий с номерами 14–23, «Наруто» — номера до 500 при «450». */
    @Test
    fun siteTotalIsLessThanLastNumber() {
        assertEquals("3 эпизода", text(2, 1.0, 2.0, 3.0))
        assertEquals("2 эпизода", text(2, 14.0, 15.0))
        assertEquals("450 эпизодов", text(450, 499.0, 500.0))
    }
}
