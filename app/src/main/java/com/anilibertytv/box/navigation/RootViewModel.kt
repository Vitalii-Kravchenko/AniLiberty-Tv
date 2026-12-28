package com.anilibertytv.box.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anilibertytv.box.core.account.Session
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.datastore.Overscan
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.designsystem.AnimationSettings
import com.anilibertytv.box.core.designsystem.AppMotion
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.datastore.UiSettings
import kotlinx.coroutines.flow.first
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Состояние корня: «Поля экрана» и вопрос первого запуска (PLAN §3.7 п.7, §3.8). */
@HiltViewModel
class RootViewModel @Inject constructor(
    private val prefs: UiPrefs,
    private val motion: AppMotion,
    account: SessionRepository,
    library: com.anilibertytv.box.core.account.LibraryRepository,
    tvHome: com.anilibertytv.box.core.tvhome.WatchNextPublisher,
    channel: com.anilibertytv.box.core.tvhome.ChannelPublisher,
) : ViewModel() {

    /** «Продолжить просмотр» в Google TV» (§6.6): null — на устройстве нет TvProvider, строки нет. */
    val watchNext: StateFlow<Boolean?> = if (!tvHome.supported) kotlinx.coroutines.flow.MutableStateFlow(null)
    else prefs.watchNext.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setWatchNext(on: Boolean) {
        viewModelScope.launch { prefs.setWatchNext(on) }
    }

    /** OK в просмотре заставок — выбрать показанную. */
    fun setScreensaver(v: com.anilibertytv.box.core.datastore.ScreensaverStyle) {
        viewModelScope.launch { prefs.setScreensaver(v) }
    }

    /** Канал «AniLiberty: новые серии» (§6.6): null — на устройстве нет TvProvider, строки нет. */
    val tvChannel: StateFlow<Boolean?> = if (!channel.supported) kotlinx.coroutines.flow.MutableStateFlow(null)
    else prefs.tvChannel.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setTvChannel(on: Boolean) {
        viewModelScope.launch { prefs.setTvChannel(on) }
    }

    /** ♥ и коллекции для значков на постерах (§4.3). */
    val favorites = library.favorites
    val collections = library.collections

    /** ♥, коллекция или оценка не сохранились. */
    val saveFailed = library.failures


    /** Гость или вошедший зритель: меню показывает «Войти» или аватар (§4.2). */
    val session: StateFlow<Session> = account.session

    /** Сервер закрыл сессию — подсказка «Войдите снова». */
    val expired: Flow<Unit> = account.expired


    /** «Анимации» для настроек (§3.5 п.10). */
    val animations: StateFlow<AnimationSettings> = combine(motion.choice, motion.systemScale, motion.auto) { c, s, a ->
        AnimationSettings(choice = c, auto = a, systemOff = s == 0f)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AnimationSettings(motion.choice.value, motion.auto.value, motion.systemScale.value == 0f))

    fun setAnimations(m: AnimationMode?) = motion.choose(m)

    /** «Анимации упрощены»: подсказка один раз после вердикта JankStats. */
    val slowNotice: StateFlow<Boolean> = motion.slowNotice

    fun consumeSlowNotice() { motion.slowNotice.value = false }

    /** Сохранённое значение. */
    val saved: StateFlow<Overscan> = prefs.overscan.stateIn(viewModelScope, SharingStarted.Eagerly, Overscan.None)

    /** Что рисуем сейчас: во время калибровки — выбранный вариант, иначе сохранённый. */
    val overscan: StateFlow<Overscan> = combine(prefs.overscan, prefs.overscanPreview) { s, p -> p ?: s }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Overscan.None)

    /** «Размер текста», клавиатура, голос и ряды главной (§7.5). */
    private val _ui = MutableStateFlow(UiSettings())
    val ui: StateFlow<UiSettings> = _ui.asStateFlow()

    /** Настройки прочитаны: до этого держим системный splash (пустой тёмный экран). */
    val loaded = MutableStateFlow(false)

    private val _askOverscan = MutableStateFlow(false)
    /** Первый запуск: «Видны все четыре красных уголка?». */
    val askOverscan: StateFlow<Boolean> = _askOverscan.asStateFlow()

    private val _askSeason = MutableStateFlow(false)
    /** Первый запуск или первый после обновления до 1.0: «Оставить сезонное оформление?». */
    val askSeason: StateFlow<Boolean> = _askSeason.asStateFlow()

    init {
        viewModelScope.launch {
            val asked = prefs.overscanAsked()
            // размер текста известен до первого кадра — экран не «прыгает» после заставки
            _ui.value = prefs.ui.first()
            _askOverscan.value = !asked
            _askSeason.value = !prefs.seasonAsked()
            loaded.value = true
            prefs.ui.collect { _ui.value = it }
        }
    }

    /** Ответ запоминается сразу; повторно не спрашиваем (§3.8 п.3). */
    fun answerOverscan() {
        _askOverscan.value = false
        viewModelScope.launch { prefs.setOverscanAsked() }
    }

    fun answerSeason(keep: Boolean) {
        _askSeason.value = false
        viewModelScope.launch { prefs.answerSeason(keep) }
    }

    fun preview(v: Overscan) { prefs.overscanPreview.value = v }

    fun save(v: Overscan) {
        viewModelScope.launch {
            prefs.setOverscan(v)
            prefs.overscanPreview.value = null
        }
    }

    fun cancelPreview() { prefs.overscanPreview.value = null }
}
