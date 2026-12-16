package com.anilibertytv.box

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.anilibertytv.box.navigation.RootViewModel
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.navigation.AppRoot
import com.anilibertytv.box.core.update.UpdateManager
import com.anilibertytv.box.core.util.AppLocale
import com.anilibertytv.shared.link.DeepLinks
import com.anilibertytv.shared.link.LinkTarget
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var updates: UpdateManager
    private val root: RootViewModel by viewModels()

    /** Ссылка, по которой открыли приложение (§6.5); AppRoot переходит по ней и сбрасывает. */
    private val link = MutableStateFlow<LinkTarget?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        parseIntent(intent)?.let { link.value = it }
    }

    /** Ссылка на релиз или запрос поиска от Google Assistant (§3.6). */
    private fun parseIntent(intent: Intent?): LinkTarget? = when (intent?.action) {
        Intent.ACTION_SEARCH, SEARCH_ACTION -> DeepLinks.search(intent.getStringExtra(SearchManager.QUERY))
        else -> DeepLinks.parse(intent?.dataString)
    }

    override fun onResume() {
        super.onResume()
        // вернулись из системных настроек «Установка неизвестных приложений» — продолжаем установку
        updates.onPermissionScreenResumed()
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        val system = installSplashScreen()
        super.onCreate(savedInstanceState)
        // системный splash — пустой тёмный экран; держим его, пока не прочитаны настройки,
        // дальше анимированная заставка начинается с того же кадра (§4.1 п.1)
        system.setKeepOnScreenCondition { !root.loaded.value }
        // после пересоздания активности по ссылке уже перешли — граф навигации восстановится сам
        if (savedInstanceState == null) link.value = parseIntent(intent)
        val coldStart = savedInstanceState == null
        setContent {
            val target by link.collectAsStateWithLifecycle()
            AniLibertyTheme { AppRoot(link = target, onLinkHandled = { link.value = null }, splash = coldStart, root = root) }
        }
    }

    private companion object {
        /** Действие Google Assistant «найди … в приложении». */
        const val SEARCH_ACTION = "com.google.android.gms.actions.SEARCH_ACTION"
    }
}
