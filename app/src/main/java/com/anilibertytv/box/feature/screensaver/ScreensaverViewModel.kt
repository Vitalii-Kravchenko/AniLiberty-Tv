package com.anilibertytv.box.feature.screensaver

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anilibertytv.box.core.datastore.ScreensaverStyle
import com.anilibertytv.shared.screensaver.SaverItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Заставка внутри приложения: данные грузятся, только когда она включилась. */
@HiltViewModel
class ScreensaverViewModel @Inject constructor(private val repo: ScreensaverRepository) : ViewModel() {
    private val _items = MutableStateFlow<List<SaverItem>>(emptyList())
    val items: StateFlow<List<SaverItem>> = _items.asStateFlow()
    private var job: Job? = null

    fun load(style: ScreensaverStyle) {
        job?.cancel()
        // прошлый список не показываем: он сменился бы новым через мгновение, на первой же картинке
        _items.value = emptyList()
        job = viewModelScope.launch {
            _items.value = runCatching { repo.items(frames = style == ScreensaverStyle.Frames) }.getOrDefault(emptyList())
        }
    }
}
