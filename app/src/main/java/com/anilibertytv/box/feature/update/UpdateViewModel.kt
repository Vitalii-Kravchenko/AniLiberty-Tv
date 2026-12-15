package com.anilibertytv.box.feature.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anilibertytv.box.core.update.UpdateManager
import com.anilibertytv.box.core.update.UpdateSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Мост между экранами и UpdateManager. */
@HiltViewModel
class UpdateViewModel @Inject constructor(val manager: UpdateManager) : ViewModel() {
    val state = manager.state
    val needsPermission = manager.needsPermission
    val justUpdatedTo = manager.justUpdatedTo
    val settings: StateFlow<UpdateSettings> =
        manager.prefs.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UpdateSettings())
}
