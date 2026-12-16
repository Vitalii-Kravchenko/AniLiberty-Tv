package com.anilibertytv.box.feature.home

import androidx.annotation.StringRes
import com.anilibertytv.box.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.progress.ContinueItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Слайд hero: релиз из промо или из «Новых эпизодов» и его фон. */
data class HeroSlide(val release: ReleaseDto, @StringRes val overline: Int, val backdrop: String?)

/** Данные главной из сети (§4.3). Ряды, которым нужен аккаунт, появятся на этапе 3. */
data class HomeData(
    val slides: List<HeroSlide>,
    val latest: List<ReleaseDto>,
    val today: List<ScheduleItemDto>,
    val recommended: List<ReleaseDto>,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val api: AniLibertyApi,
    progress: ProgressRepository,
    private val prefs: UiPrefs,
) : ViewModel() {

    private val _state = MutableStateFlow<UiState<HomeData>>(UiState.Loading)
    val state: StateFlow<UiState<HomeData>> = _state.asStateFlow()

    /** «Продолжить просмотр» на этом устройстве (§3.8): из локальных таймкодов, без сети. */
    val continueWatching: StateFlow<List<ContinueItem>> =
        progress.continueWatching.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val launch = MutableStateFlow(0)

    /** Подсказка о входе: гостю, со второго запуска, пока не скрыта (§3.8). */
    val loginHint: StateFlow<Boolean> = combine(launch, prefs.loginHintHidden) { n, hidden -> n >= 2 && !hidden }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        viewModelScope.launch { launch.value = prefs.countLaunch() }
        load()
    }

    fun hideLoginHint() {
        viewModelScope.launch { prefs.setLoginHintHidden(true) }
    }

    fun load() {
        if (_state.value !is UiState.Content) _state.value = UiState.Loading
        viewModelScope.launch {
            _state.value = try {
                // статус API выбирает зеркало; дальше ряды грузятся параллельно
                runCatching { api.appStatus() }
                val data = coroutineScope {
                    val promo = async { runCatching { api.promotions() }.getOrDefault(emptyList()) }
                    val latest = async { api.latestReleases(20) }
                    val today = async { runCatching { api.scheduleNow().today }.getOrDefault(emptyList()) }
                    val rec = async { runCatching { api.recommended(limit = 14) }.getOrDefault(emptyList()) }
                    val l = latest.await()
                    HomeData(slides(promo.await().mapNotNull { p -> p.release.takeIf { !p.isAd }?.let { it to p.image?.best() } }, l), l, today.await(), rec.await())
                }
                if (data.latest.isEmpty() && data.slides.isEmpty()) UiState.Empty else UiState.Content(data)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }

    companion object {
        /**
         * Слайды hero: промо с релизом (рекламные `is_ad` не берём, §7.6), затем свежие эпизоды —
         * всего до 6, без повторов.
         */
        fun slides(promo: List<Pair<ReleaseDto, String?>>, latest: List<ReleaseDto>): List<HeroSlide> {
            val out = LinkedHashMap<Int, HeroSlide>()
            promo.forEach { (r, img) -> out.putIfAbsent(r.id, HeroSlide(r, R.string.home_over_recommended, img ?: backdropOf(r))) }
            latest.forEach { r -> if (out.size < 6) out.putIfAbsent(r.id, HeroSlide(r, R.string.home_over_new_episode, backdropOf(r))) }
            return out.values.take(6)
        }

        /** Фон: кадр последнего эпизода, иначе растянутая миниатюра постера (§4.3, §8). */
        fun backdropOf(r: ReleaseDto): String? =
            r.latestEpisode?.preview?.best() ?: r.episodes.lastOrNull()?.preview?.best() ?: r.poster?.small()
    }
}
