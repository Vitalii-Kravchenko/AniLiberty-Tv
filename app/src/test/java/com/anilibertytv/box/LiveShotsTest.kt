package com.anilibertytv.box

import com.anilibertytv.shared.schedule.airDay
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.SuccessResult
import com.anilibertytv.shared.progress.ContinueItem
import com.anilibertytv.box.core.data.oneLineDescription
import com.anilibertytv.box.core.data.ReleaseText
import com.anilibertytv.box.core.data.CoverEntry
import com.anilibertytv.box.core.database.ReleaseSeen
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.episodes.EpisodesContent
import com.anilibertytv.box.feature.home.HeroSlide
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.home.HomeData
import com.anilibertytv.box.feature.home.HomeViewModel
import com.anilibertytv.box.feature.my.MyActions
import com.anilibertytv.box.feature.my.MyContent
import com.anilibertytv.box.feature.my.MyPage
import com.anilibertytv.box.feature.my.MyTab
import com.anilibertytv.box.feature.my.MyViewModel.Companion.toMy
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.feature.release.ReleaseData
import com.anilibertytv.box.feature.schedule.ScheduleContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.account.FavoriteSort
import com.anilibertytv.shared.api.ApiJson
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.box.feature.catalog.CatalogActions
import com.anilibertytv.box.feature.catalog.CatalogContent
import com.anilibertytv.box.core.data.CatalogRefs
import com.anilibertytv.box.feature.genres.GenreContent
import com.anilibertytv.shared.model.SortingDto
import com.anilibertytv.shared.catalog.CatalogFilter
import kotlinx.coroutines.awaitCancellation
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.security.MessageDigest
import java.time.Duration
import java.time.LocalDate

/**
 * Снимки экранов на настоящих, свежих данных API — перед каждым релизом (PLAN §10, этап 7).
 * Обычные снимки на выдуманных данных ловят вёрстку; эти — длинные названия, пустые картинки,
 * даты и теги, каких в примерах нет. Набор небольшой, чтобы его действительно просматривать:
 * экраны с данными в 1080p, те же в 720p со шрифтом 130 % (там теснее всего), главная и релиз в 21:9.
 *
 * Без ANILIBERTY_SHOTS пропускается. Данные — `tools/live-shots/fetch.py`, запуск —
 * `tools/live-shots/run.sh`, снимки — `app/build/outputs/roborazzi/live/`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class LiveShotsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val dir = System.getenv("ANILIBERTY_SHOTS")?.let(::File)
    private var hold: String? = null

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Картинки из папки данных по md5 пути; нет файла — пусто, как битая картинка на сайте. */
    private inner class LocalImages : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val url = chain.request.data.toString()
            val path = url.substringAfter("://").let { "/" + it.substringAfter('/') }
            if (hold != null && path == hold) awaitCancellation()
            val bmp = BitmapFactory.decodeFile(File(dir, "img/" + md5(path)).path) ?: error("нет картинки $path")
            // «из кеша»: тогда Coil не запускает crossfade и картинка видна сразу
            return SuccessResult(bmp.asImage(), chain.request, DataSource.MEMORY_CACHE)
        }
    }

    @Before fun setUp() {
        assumeTrue("ANILIBERTY_SHOTS не задан", dir != null)
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ApplicationProvider.getApplicationContext()).components { add(LocalImages()) }.build())
    }

    private val latest by lazy { ApiJson.decodeFromString<List<ReleaseDto>>(File(dir, "latest.json").readText()) }
    private val week by lazy { ApiJson.decodeFromString<List<ScheduleItemDto>>(File(dir, "week.json").readText()) }
    private val full by lazy {
        latest.mapNotNull { r -> File(dir, "r${r.id}.json").takeIf { it.exists() }?.let { ApiJson.decodeFromString<ReleaseDto>(it.readText()) } }
    }

    /** Релиз с широким фоном и самым длинным названием среди таких: теснее всего. */
    private val withCover by lazy { full.filter { it.backgroundCovers.isNotEmpty() }.maxByOrNull { it.name.main.length } ?: full.first() }
    /** Без широкого фона: фон — кадр серии или постер. */
    private val noCover by lazy { full.firstOrNull { it.backgroundCovers.isEmpty() } }

    private fun shot(name: String) = captureScreen("build/outputs/roborazzi/live/$name.png")

    private fun show(fontScale: Float, content: @Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) { AniLibertyTheme { content() } }
        }
        settle()
    }

    private fun settle() {
        // переход Coil идёт по SystemClock, а его в Robolectric двигает только looper
        repeat(6) {
            compose.waitForIdle(); Thread.sleep(150); compose.mainClock.advanceTimeBy(400)
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        }
        compose.waitForIdle()
    }

    private fun keys(k: List<Key>) = k.forEach { key -> compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }; settle() }

    private val todayNumber get() = LocalDate.now().dayOfWeek.value

    // ---- экраны ----

    private fun home(sfx: String, fs: Float = 1f) {
        val covered = full.filter { it.backgroundCovers.isNotEmpty() }
        val covers = mutableStateOf(covered.associate { r -> r.id to r.backgroundCovers.first().let { CoverEntry(it.preview, it.thumbnail, 1) } })
        val slides = latest.take(4).map { HeroSlide(it, R.string.home_over_new_episode, HomeViewModel.backdropOf(it)) }
        val today = week.filter { it.release.publishDay?.value == todayNumber }
        val data = HomeData(slides = slides, latest = latest, today = today, recommended = latest.reversed())
        show(fs) {
            AppScaffold(RailItem.Home, {}) {
                HomeContent(UiState.Content(data), emptyList(), loginHint = false, onRetry = {}, covers = covers)
            }
        }
        shot("home-$sfx")
        // вниз на «Новые эпизоды» и вправо: фон и описание — от карточки в фокусе
        keys(listOf(Key.DirectionDown, Key.DirectionRight))
        shot("home-card-$sfx")
    }

    private fun franchise(id: Int): FranchiseDto? =
        File(dir, "fr$id.json").takeIf { it.exists() }?.let { ApiJson.decodeFromString<List<FranchiseDto>>(it.readText()).firstOrNull() }

    /** Релиз, у которого во франшизе больше одной части. */
    private val inFranchise by lazy { full.firstOrNull { (franchise(it.id)?.releases?.size ?: 0) > 1 } }

    private fun release(r: ReleaseDto, name: String, fs: Float = 1f, focusText: String? = null) {
        show(fs) {
            AppScaffold(RailItem.Home, {}) {
                ReleaseContent(UiState.Content(ReleaseData(r, franchise(r.id), latest.filter { it.id != r.id }.take(8))), emptyMap(), {})
            }
        }
        if (focusText != null) {
            // страница — ленивый список: ряд франшизы появляется только когда до него долистали
            compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Сезоны и части"))
            settle()
            compose.onAllNodes(hasClickAction() and hasText(focusText, substring = true)).onFirst().requestFocus()
            settle()
        }
        shot(name)
    }

    private fun episodes(sfx: String, fs: Float = 1f) {
        show(fs) { AppScaffold(RailItem.Home, {}) { EpisodesContent(UiState.Content(withCover), emptyMap(), {}, {}, {}, {}) } }
        keys(listOf(Key.DirectionDown, Key.DirectionRight))
        shot("episodes-$sfx")
    }

    private fun schedule(sfx: String, fs: Float = 1f) {
        val byDay = week.groupBy { it.release.publishDay?.value ?: 0 }
        show(fs) { AppScaffold(RailItem.Schedule, {}) { ScheduleContent(UiState.Content(byDay), today = todayNumber, onOpen = {}, onRetry = {}) } }
        shot("schedule-$sfx")
    }

    private fun my(sfx: String, fs: Float = 1f) {
        val now = System.currentTimeMillis()
        val items = latest.take(12).mapIndexed { i, r -> r.toMy(if (i % 2 == 0) ReleaseSeen(r.id, 1.0, 1, now - 86_400_000L * 9) else null, flagNew = true) }
        val page = MyPage(MyTab.Watching, releases = PagedState(items, total = items.size, loading = false, end = true))
        val counts = mapOf(MyTab.Favorites to 18, MyTab.Watching to 12, MyTab.Planned to 23, MyTab.Watched to 64, MyTab.Postponed to 3, MyTab.Abandoned to 1)
        show(fs) { AppScaffold(RailItem.My, {}) { MyContent(true, page, counts, FavoriteSort.FreshDesc, null, MyActions(), false) } }
        shot("my-$sfx")
    }

    /** Длинное название бежит под постером в фокусе; второй снимок — короче, через секунду другую. */
    private fun title(name: String, rail: RailItem, fs: Float = 1f, content: @Composable (List<ReleaseDto>) -> Unit) {
        val all = (latest + week.map { it.release }).distinctBy { it.id }.sortedByDescending { it.name.main.length }
        val items = listOf(all[4], all[0], all.last()) + all.subList(1, 4) + all.subList(5, all.size - 1)
        show(fs) { AppScaffold(rail, {}) { content(items) } }
        items.take(2).forEachIndexed { i, r ->
            compose.onAllNodes(hasClickAction() and hasContentDescription(r.name.main, substring = true)).onFirst().requestFocus()
            settle()
            if (i == 1) compose.mainClock.advanceTimeBy(2_500)
            shot("title-$name-$i")
        }
    }

    private val sortings = CatalogRefs(
        sorting = listOf("A" to "Обновлены недавно", "B" to "Обновлены давно", "C" to "Самый высокий рейтинг", "D" to "Самые новые").map { (v, l) -> SortingDto(v, l) },
        genres = emptyList(), types = emptyList(), seasons = emptyList(), ageRatings = emptyList(),
        publishStatuses = emptyList(), productionStatuses = emptyList(), years = (1995..2027).toList(),
    )
    private val catalogActions = object : CatalogActions {
        override fun update(change: (CatalogFilter) -> CatalogFilter) = Unit
        override fun reset() = Unit
        override fun loadMore() = Unit
        override fun retry() = Unit
        override fun lucky() = Unit
        override fun open(key: String) = Unit
    }

    @Test fun titleCatalog() = title("catalog", RailItem.Catalog) { CatalogContent(UiState.Content(sortings), CatalogFilter(sorting = "A"), PagedState(it, total = 1949, loading = false), false, catalogActions) }
    @Test fun titleGenre() = title("genre", RailItem.Genres) { GenreContent("Драма", PagedState(it, total = 377, loading = false), {}, {}, {}) }
    @Test fun titleSchedule() = title("schedule", RailItem.Schedule) { list -> ScheduleContent(UiState.Content((1..7).associateWith { list.map { r -> ScheduleItemDto(r) } }), today = todayNumber, onOpen = {}, onRetry = {}, mine = list.take(9).map { it.id }.toSet()) }
    @Test fun titleMy() = title("my", RailItem.My) { list -> MyContent(true, MyPage(MyTab.Favorites, releases = PagedState(list.map { it.toMy(null, flagNew = false) }, total = list.size, loading = false, end = true)), emptyMap(), FavoriteSort.FreshDesc, null, MyActions(), false) }
    @Test fun titleHome() {
        val all = (latest + week.map { it.release }).distinctBy { it.id }.sortedByDescending { it.name.main.length }
        show(1f) { AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(HomeData(slides = latest.take(4).map { HeroSlide(it, R.string.home_over_new_episode, HomeViewModel.backdropOf(it)) }, latest = all, today = emptyList(), recommended = latest)), emptyList(), loginHint = false, onRetry = {}) } }
        compose.onAllNodes(hasClickAction() and hasContentDescription(all[0].name.main, substring = true)).onFirst().requestFocus()
        repeat(2) { settle(); shot("title-home-$it") }
    }

    @Test fun titleSimilar() {
        val r = withCover
        val list = (latest + week.map { it.release }).distinctBy { it.id }.filter { it.id != r.id }.sortedByDescending { it.name.main.length }.take(9)
        show(1f) { AppScaffold(RailItem.Catalog, {}) { ReleaseContent(UiState.Content(ReleaseData(r, null, list.reversed())), emptyMap(), {}) } }
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Похожие"))
        settle()
        compose.onAllNodes(hasClickAction() and hasContentDescription(list.last().name.main, substring = true)).onFirst().requestFocus()
        settle()
        shot("title-similar-0")
        keys(listOf(Key.DirectionRight))
        shot("title-similar-1")
    }

    // ---- 1080p ----
    @Test fun home1080() = home("1080p")
    @Test fun release1080() = release(withCover, "release-1080p")
    @Test fun releaseNoCover1080() { assumeTrue(noCover != null); release(noCover!!, "release-nocover-1080p") }
    @Test fun releaseLoading1080() { hold = withCover.backgroundCovers.firstOrNull()?.preview; assumeTrue(hold != null); release(withCover, "release-loading-1080p") }
    /** Ряд «Сезоны и части» внизу страницы релиза: эта часть подписана «Вы здесь». */
    @Test fun releaseFranchise1080() { assumeTrue(inFranchise != null); release(inFranchise!!, "release-franchise-1080p", focusText = "Вы здесь") }
    @Test fun episodes1080() = episodes("1080p")
    @Test fun schedule1080() = schedule("1080p")
    @Test fun my1080() = my("1080p")

    // ---- 720p, шрифт 130 % ----
    private val small = 1.3f
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi") @Test fun home720() = home("720p-font130", small)
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi") @Test fun release720() = release(withCover, "release-720p-font130", small)
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi") @Test fun releaseNoCover720() { assumeTrue(noCover != null); release(noCover!!, "release-nocover-720p-font130", small) }
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi") @Test fun releaseFranchise720() { assumeTrue(inFranchise != null); release(inFranchise!!, "release-franchise-720p-font130", small, focusText = "Вы здесь") }
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi") @Test fun episodes720() = episodes("720p-font130", small)
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi") @Test fun schedule720() = schedule("720p-font130", small)
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi") @Test fun my720() = my("720p-font130", small)

    // ---- 21:9 ----
    @Config(qualifiers = "ru-w1280dp-h540dp-land-television-xhdpi") @Test fun home219() = home("21x9")
    @Config(qualifiers = "ru-w1280dp-h540dp-land-television-xhdpi") @Test fun release219() = release(withCover, "release-21x9")

    // ---- «Продолжить просмотр»: жанры, описание, подсказка про долгое OK ----
    private fun continueRow(name: String, fontScale: Float = 1f, deviceOnly: Boolean = true) {
        val pick = full.filter { it.episodes.isNotEmpty() && it.backgroundCovers.isNotEmpty() }.take(4)
        val items = pick.mapIndexed { i, r ->
            val e = r.episodes[minOf(i, r.episodes.lastIndex)]
            ContinueItem(r.id, r.alias, r.name.main, r.poster?.best(), e.id, e.number, e.name, e.preview?.best(), 250 + i * 330, 1420, false, 9L - i)
        }
        val covers = mutableStateOf(pick.associate { r -> r.id to r.backgroundCovers.first().let { CoverEntry(it.preview, it.thumbnail, 1) } })
        val texts = pick.associate { r -> r.id to ReleaseText(r.genres.map { it.name }, r.oneLineDescription()?.take(300), 1, r.airDay) }
        val data = HomeData(slides = latest.take(4).map { HeroSlide(it, R.string.home_over_new_episode, HomeViewModel.backdropOf(it)) }, latest = latest, today = emptyList(), recommended = latest.reversed())
        show(fontScale) { AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(data), items, loginHint = false, onRetry = {}, deviceOnly = deviceOnly, covers = covers, texts = texts) } }
        keys(listOf(Key.DirectionDown))
        shot(name)
    }

    @Test fun homeContinue() = continueRow("home-continue")
    @Test fun homeContinueUser() = continueRow("home-continue-user", deviceOnly = false)
    @Test fun homeContinueBig() = continueRow("home-continue-130", 1.3f)
    @Config(qualifiers = "ru-w1280dp-h540dp-land-television-xhdpi") @Test fun homeContinue219() = continueRow("home-continue-21x9")
}
