package com.anilibertytv.box.core.update

import com.anilibertytv.box.BuildConfig
import com.anilibertytv.shared.update.CheckResult
import com.anilibertytv.shared.update.UpdateChannel
import com.anilibertytv.shared.update.UpdateChecker
import com.anilibertytv.shared.update.VersionInfo
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Обновление приложения (PLAN §6.9): проверка, фоновая загрузка, проверка файла и установка.
 * Один экземпляр на приложение; экраны только читают [state] и вызывают действия.
 */
class UpdateManager(
    private val checker: UpdateChecker,
    private val downloader: ApkDownloader,
    private val verifier: UpdateFileVerifier,
    private val installer: UpdateInstaller,
    val prefs: UpdatePrefs,
    private val scope: CoroutineScope,
    private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    private val sdkInt: Int = android.os.Build.VERSION.SDK_INT,
    private val now: () -> Long = System::currentTimeMillis,
    /** Можно ли ставить из этой сборки (отладочную релизом не обновить). */
    val installable: Boolean = BuildConfig.UPDATES_INSTALLABLE,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Нужно показать экран «Разрешите установку» (макет 41). */
    private val _needsPermission = MutableStateFlow(false)
    val needsPermission: StateFlow<Boolean> = _needsPermission.asStateFlow()

    /** Версия, до которой только что обновились (подсказка «Обновлено до X» на 6 с). */
    private val _justUpdatedTo = MutableStateFlow<String?>(null)
    val justUpdatedTo: StateFlow<String?> = _justUpdatedTo.asStateFlow()

    /** Окно «Доступно обновление» показываем один раз за запуск (макет 39). */
    @Volatile private var dialogShown = false

    private val mutex = Mutex()
    private var downloadJob: Job? = null

    /** При запуске: подсказка после обновления. Автопроверка — [checkOnStart]. */
    fun onAppStart() = scope.launch {
        val previous = prefs.swapLastRunVersion(currentVersionCode)
        if (previous in 1 until currentVersionCode) {
            _justUpdatedTo.value = BuildConfig.VERSION_NAME
            downloader.clear()
        }
    }

    /**
     * Проверка при запуске (отложенная, после первого кадра, §14.1 п.7): не чаще раза в 6 часов —
     * но всегда, если прошлая проверка (например, фоновая) уже нашла версию новее. Иначе фоновая
     * проверка сдвигала время, при запуске проверки не было, и окно «Доступно обновление» не появлялось.
     */
    fun checkOnStart() = scope.launch {
        val s = prefs.settingsNow()
        if (!s.autoCheck) return@launch
        if (now() - prefs.lastCheck() >= STARTUP_INTERVAL_MS || prefs.knownVersion() > currentVersionCode) check(manual = false)
    }

    /**
     * Приложение снова на экране после [awayMs] в фоне. На Google TV кнопка «Домой» не закрывает
     * приложение: процесс часами ждёт в фоне, и проверка «при запуске» не повторялась — вернулись
     * через 10 ч, а окна о новой версии нет. После долгого отсутствия это как новый запуск:
     * проверка (не чаще раза в [STARTUP_INTERVAL_MS]) и окно снова можно показать один раз.
     * «Позже» по-прежнему откладывает версию на сутки.
     */
    fun onReturn(awayMs: Long): Job? {
        if (awayMs < RETURN_AFTER_MS) return null
        dialogShown = false
        return checkOnStart()
    }

    fun consumeJustUpdated() { _justUpdatedTo.value = null }

    /** Проверка. Ручная («Проверить сейчас») работает и при выключенной автопроверке. */
    fun checkNow() = scope.launch { check(manual = true) }

    suspend fun check(manual: Boolean) = mutex.withLock {
        val cur = _state.value
        if (cur is UpdateState.Downloading || cur is UpdateState.Installing) return@withLock
        _state.value = UpdateState.Checking
        val settings = prefs.settingsNow()
        val result = try {
            checker.check(settings.channel, currentVersionCode, sdkInt, if (manual) 0 else prefs.skipped())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(UpdateState.Reason.Network)
            return@withLock
        }
        prefs.setLastCheck(now())
        when (result) {
            CheckResult.UpToDate -> {
                prefs.setKnownVersion(0)
                _state.value = UpdateState.UpToDate(now())
            }
            is CheckResult.Available -> {
                prefs.setKnownVersion(result.info.versionCode)
                val ready = downloader.target(result.info.versionCode)
                _state.value = if (ready.length() == result.info.size && verifier.verify(ready, result.info.size, result.info.sha256)) {
                    UpdateState.Ready(result.info, result.mandatory, ready)
                } else {
                    UpdateState.Available(result.info, result.mandatory)
                }
                if (_state.value is UpdateState.Available && settings.autoDownload && installable) {
                    startDownload(result.info, result.mandatory)
                }
            }
        }
    }

    fun download() {
        when (val s = _state.value) {
            is UpdateState.Available -> startDownload(s.info, s.mandatory)
            is UpdateState.Failed -> s.info?.let { startDownload(it, false) }
            else -> Unit
        }
    }

    private fun startDownload(info: VersionInfo, mandatory: Boolean) {
        if (downloadJob?.isActive == true) return
        // состояние меняется сразу, чтобы экран не мигал «Доступна» между проверкой и загрузкой
        _state.value = UpdateState.Downloading(info, mandatory, 0, info.size)
        downloadJob = scope.launch {
            _state.value = try {
                val file = downloader.download(info.apkUrl, info.versionCode, info.size) { bytes ->
                    _state.value = UpdateState.Downloading(info, mandatory, bytes, info.size)
                }
                if (verifier.verify(file, info.size, info.sha256)) {
                    UpdateState.Ready(info, mandatory, file)
                } else {
                    file.delete()
                    UpdateState.Failed(UpdateState.Reason.BadFile, info)
                }
            } catch (e: CancellationException) {
                downloader.clear()
                UpdateState.Available(info, mandatory)
            } catch (e: ApkDownloader.NoSpaceException) {
                UpdateState.Failed(UpdateState.Reason.NoSpace, info)
            } catch (e: Exception) {
                UpdateState.Failed(UpdateState.Reason.Network, info)
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    /** «Установить»: без разрешения — экран 41, иначе системное окно установки. */
    fun install() {
        val s = _state.value as? UpdateState.Ready ?: return
        if (!installable) return
        if (!installer.canInstall()) {
            _needsPermission.value = true
            return
        }
        _needsPermission.value = false
        _state.value = UpdateState.Installing(s.info)
        scope.launch {
            runCatching { installer.install(s.apk) }.onFailure { onInstallFailed(it.message) }
        }
    }

    /** Вернулись из системных настроек: если разрешили — сразу продолжаем. */
    fun onPermissionScreenResumed() {
        if (_needsPermission.value && installer.canInstall()) install()
    }

    fun dismissPermission() { _needsPermission.value = false }

    fun permissionIntent() = installer.permissionIntent()

    fun onInstallFailed(@Suppress("UNUSED_PARAMETER") message: String?) {
        val info = (_state.value as? UpdateState.Installing)?.info
        val apk = info?.let { downloader.target(it.versionCode) }
        _state.value = if (info != null && apk != null && apk.exists()) {
            // файл цел — можно попробовать ещё раз
            UpdateState.Ready(info, false, apk)
        } else {
            UpdateState.Failed(UpdateState.Reason.InstallFailed, info)
        }
    }

    fun skipCurrent() = scope.launch {
        val info = when (val s = _state.value) {
            is UpdateState.Available -> s.info
            is UpdateState.Ready -> s.info
            else -> null
        } ?: return@launch
        prefs.setSkipped(info.versionCode)
        cancelDownload()
        downloader.clear()
        _state.value = UpdateState.UpToDate(now())
    }

    /** «Позже»: эту версию не предлагаем сутки; вышла новее — предложим сразу. */
    fun snooze() = scope.launch {
        val code = (_state.value as? UpdateState.Ready)?.info?.versionCode ?: (_state.value as? UpdateState.Available)?.info?.versionCode ?: 0
        prefs.snooze(now() + SNOOZE_MS, code)
    }

    /** Показать окно на главной? Один раз за запуск, если файл готов и не отложено. */
    suspend fun shouldShowDialog(): Boolean {
        val s = _state.value as? UpdateState.Ready ?: return false
        if (dialogShown || !installable) return false
        if (!s.mandatory && now() < prefs.snoozeUntil() && s.info.versionCode <= prefs.snoozedVersion()) return false
        dialogShown = true
        return true
    }

    fun setAutoCheck(v: Boolean) = scope.launch { prefs.setAutoCheck(v) }
    fun setAutoDownload(v: Boolean) = scope.launch { prefs.setAutoDownload(v) }
    fun setChannel(v: UpdateChannel) = scope.launch {
        prefs.setChannel(v)
        check(manual = true)
    }

    companion object {
        /**
         * Проверка при запуске и возвращении — не чаще раза в 10 мин: это один маленький файл
         * version.json. Раньше было 6 ч (до 0.8.7) и 1 ч: версия вышла через 40 мин после запуска —
         * и даже после перезагрузки приставки окна не было до конца интервала.
         */
        const val STARTUP_INTERVAL_MS = 10 * 60 * 1000L
        /** Столько в фоне — и возвращение считается новым запуском. */
        const val RETURN_AFTER_MS = 30 * 60 * 1000L
        const val SNOOZE_MS = 24 * 60 * 60 * 1000L
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface UpdateEntryPoint {
    fun updates(): UpdateManager
}
