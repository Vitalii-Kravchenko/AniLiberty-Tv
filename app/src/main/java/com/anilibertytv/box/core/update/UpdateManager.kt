package com.anilibertytv.box.core.update

import android.os.SystemClock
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
import kotlinx.coroutines.awaitCancellation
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
    /** Проверять ли при запуске (в сборке для эмуляторов CI — только когда проверяется само окно). */
    private val checksOnStart: () -> Boolean = { true },
    /** Есть ли сеть сейчас и ожидание её возвращения. */
    private val online: () -> Boolean = { true },
    private val networkBack: suspend () -> Unit = { awaitCancellation() },
    /** Часы, которые не прыгают, когда приставка после включения узнаёт время из сети. */
    private val uptime: () -> Long = { SystemClock.elapsedRealtime() },
    /** Запись в журнал (§6.8): по ней видно, где остановилось автообновление. [error] — обновление сорвалось. */
    private val log: (error: Boolean, message: String) -> Unit = { _, _ -> },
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

    /** Когда вошли в приложение: запуск окна или возвращение после долгого отсутствия. */
    @Volatile private var enteredAt = uptime()

    /**
     * Версию нашли посреди сеанса (фоновая проверка раз в 12 ч, сеть вернулась через час): окно не
     * всплывает поверх каталога или сразу после серии, а ждёт следующего входа. До него — только красная
     * точка на «Настройках».
     */
    @Volatile private var quiet = false

    private fun entered() {
        enteredAt = uptime()
        quiet = false
        dialogShown = false
    }

    private val mutex = Mutex()
    private var downloadJob: Job? = null

    /** «Установить» в окне, пока файла нет: после загрузки сразу ставим. */
    @Volatile private var installWhenReady = false

    /** Версия, которую пропустили, пока её файл загружался: отменённая загрузка не предлагает её снова. */
    @Volatile private var dropped = 0

    /** При запуске: подсказка после обновления. Автопроверка — [checkOnStart]. */
    fun onAppStart() = scope.launch {
        val previous = prefs.swapLastRunVersion(currentVersionCode)
        if (previous in 1 until currentVersionCode) {
            _justUpdatedTo.value = BuildConfig.VERSION_NAME
            downloader.clear()
        }
    }

    /**
     * Проверка при запуске (отложенная, после первого кадра, §14.1 п.7): не чаще раза в [STARTUP_INTERVAL_MS] —
     * но всегда, если прошлая проверка (например, фоновая) уже нашла версию новее. Иначе фоновая
     * проверка сдвигала время, при запуске проверки не было, и окно «Доступно обновление» не появлялось.
     */
    fun checkOnStart() = scope.launch {
        waiting?.cancel()
        if (!checksOnStart()) return@launch
        val s = prefs.settingsNow()
        if (!s.autoCheck) return@launch
        if (now() - prefs.lastCheck() >= STARTUP_INTERVAL_MS || prefs.knownVersion() > currentVersionCode) {
            val before = online()
            check(manual = false)
            if (checkFailed()) waiting = scope.launch { checkWhenOnline(now = !before && online()) }
        }
    }

    private var waiting: Job? = null

    private fun checkFailed() = (_state.value as? UpdateState.Failed)?.let { it.reason == UpdateState.Reason.Network && it.info == null } == true

    /**
     * Приставка просыпается раньше, чем Wi-Fi: проверка при запуске попадала на «нет сети», и окна о
     * новой версии не было до следующего запуска. Теперь она повторяется, когда сеть вернулась.
     */
    private suspend fun checkWhenOnline(now: Boolean) {
        var atOnce = now
        while (true) {
            if (!atOnce) networkBack()
            atOnce = false
            if (!checkFailed()) return
            check(manual = false)
        }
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
        forgetInstall()
        entered()
        return checkOnStart()
    }

    /**
     * Новое окно приложения: запуск с иконки или карточки главного экрана ТВ. После «Выйти» процесс
     * на Google TV остаётся жить, и проверка «при запуске процесса» не повторялась: окно о 0.8.8
     * так и не появилось на 0.8.7. Теперь проверка — при каждом запуске окна, и окно о новой
     * версии снова можно показать.
     */
    fun onLaunch(): Job {
        forgetInstall()
        entered()
        return checkOnStart()
    }

    /**
     * Из системного окна «Обновить приложение?» ушли кнопкой «Домой»: ответа от системы не будет, и
     * «Устанавливается…» оставалось до перезапуска процесса — без проверок и без окна о новой версии.
     */
    private fun forgetInstall() {
        val info = (_state.value as? UpdateState.Installing)?.info ?: return
        val apk = downloader.target(info.versionCode)
        _state.value = if (apk.exists()) UpdateState.Ready(info, false, apk) else UpdateState.Available(info, false)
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
            installWhenReady = false
            _state.value = UpdateState.Failed(UpdateState.Reason.Network)
            if (!manual) log(false, "не удалось проверить обновление: ${e.message ?: e::class.simpleName}")
            return@withLock
        }
        prefs.setLastCheck(now())
        when (result) {
            CheckResult.UpToDate -> {
                installWhenReady = false
                prefs.setKnownVersion(0)
                _state.value = UpdateState.UpToDate(now())
            }
            is CheckResult.Available -> {
                if (!manual) log(false, "доступна версия ${result.info.versionName}")
                prefs.setKnownVersion(result.info.versionCode)
                quiet = !manual && uptime() - enteredAt > ENTRY_MS
                val ready = downloader.target(result.info.versionCode)
                when {
                    ready.length() == result.info.size && verifier.verify(ready, result.info.size, result.info.sha256) -> {
                        _state.value = UpdateState.Ready(result.info, result.mandatory, ready)
                        installIfAsked()
                    }
                    // файл заранее качается в фоне, окно о версии показывается сразу — к «Установить» он уже готов
                    settings.autoDownload && installable -> startDownload(result.info, result.mandatory)
                    else -> _state.value = UpdateState.Available(result.info, result.mandatory)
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
        dropped = 0
        // состояние меняется сразу, чтобы экран не мигал «Доступна» между проверкой и загрузкой
        _state.value = UpdateState.Downloading(info, mandatory, 0, info.size)
        downloadJob = scope.launch {
            _state.value = try {
                val file = downloader.download(info.apkUrl, info.versionCode, info.size) { bytes ->
                    _state.value = UpdateState.Downloading(info, mandatory, bytes, info.size)
                }
                if (verifier.verify(file, info.size, info.sha256)) {
                    val dmUrl = info.dmUrl
                    val dmSha = info.dmSha256
                    if (dmUrl != null && dmSha != null) downloader.downloadProfile(dmUrl, info.dmSize, dmSha, file)
                    UpdateState.Ready(info, mandatory, file)
                } else {
                    file.delete()
                    log(true, "обновление ${info.versionName}: файл не прошёл проверку (размер, SHA-256 или подпись)")
                    UpdateState.Failed(UpdateState.Reason.BadFile, info)
                }
            } catch (e: CancellationException) {
                downloader.clear()
                if (dropped == info.versionCode) UpdateState.UpToDate(now()) else UpdateState.Available(info, mandatory)
            } catch (e: ApkDownloader.NoSpaceException) {
                log(false, "обновление ${info.versionName}: мало места для загрузки")
                UpdateState.Failed(UpdateState.Reason.NoSpace, info)
            } catch (e: Exception) {
                log(true, "обновление ${info.versionName}: загрузка не удалась: ${e.message ?: e::class.simpleName}")
                UpdateState.Failed(UpdateState.Reason.Network, info)
            }
            installIfAsked()
        }
    }

    /**
     * Файл готов — ставим, если об этом просили. Не загрузился — просьба забыта: раньше она оставалась,
     * и системное окно установки всплывало само, когда файл через часы докачивала фоновая проверка.
     */
    private fun installIfAsked() {
        if (!installWhenReady) return
        installWhenReady = false
        if (_state.value is UpdateState.Ready) install()
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    /**
     * «Установить»: без разрешения — экран 41, иначе системное окно установки. Из этого окна ушли
     * кнопкой «Домой» — та же кнопка открывает его снова.
     */
    fun install() {
        val (info, apk) = when (val s = _state.value) {
            is UpdateState.Ready -> s.info to s.apk
            is UpdateState.Installing -> s.info to downloader.target(s.info.versionCode)
            else -> return
        }
        if (!installable) return
        if (!installer.canInstall()) {
            _needsPermission.value = true
            return
        }
        _needsPermission.value = false
        _state.value = UpdateState.Installing(info)
        scope.launch {
            runCatching { installer.install(apk) }.onFailure { onInstallFailed(it.message) }
        }
    }

    /** «Установить» в окне: файл готов — ставим, иначе загружаем и ставим сразу после загрузки. */
    fun installOrDownload() {
        if (_state.value is UpdateState.Ready) { install(); return }
        installWhenReady = true
        download()
        // загружать нечего (ошибка без версии) — просьбу не помним
        if (_state.value !is UpdateState.Downloading && _state.value !is UpdateState.Checking) installWhenReady = false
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
        // повтор — без профиля: если система отвергла именно его, обновление всё равно встанет
        apk?.let { downloader.profile(it).delete() }
        _state.value = if (info != null && apk != null && apk.exists()) {
            // файл цел — можно попробовать ещё раз
            UpdateState.Ready(info, false, apk)
        } else {
            UpdateState.Failed(UpdateState.Reason.InstallFailed, info)
        }
    }

    fun skipCurrent() = scope.launch {
        val info = _state.value.offer?.info ?: return@launch
        dropped = info.versionCode
        installWhenReady = false
        prefs.setSkipped(info.versionCode)
        cancelDownload()
        downloader.clear()
        _state.value = UpdateState.UpToDate(now())
    }

    /** «Позже»: эту версию не предлагаем сутки; вышла новее — предложим сразу. */
    fun snooze() = scope.launch {
        val info = _state.value.offer?.info
        prefs.snooze(now() + SNOOZE_MS, info?.versionCode ?: 0)
        log(false, "окно обновления: «Позже»${info?.let { " — ${it.versionName} снова через сутки" }.orEmpty()}")
    }

    /** Показать окно? Один раз за запуск, если есть что предложить ([offer]) и не отложено. */
    suspend fun shouldShowDialog(): Boolean {
        val s = _state.value.offer ?: return false
        if (dialogShown || !installable) return false
        if (quiet && !s.mandatory) return false
        if (!s.mandatory && now() < prefs.snoozeUntil() && s.info.versionCode <= prefs.snoozedVersion()) {
            if (!snoozeLogged) { snoozeLogged = true; log(false, "окно обновления ${s.info.versionName} отложено («Позже») до ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(prefs.snoozeUntil()))}") }
            return false
        }
        dialogShown = true
        log(false, "окно обновления: ${s.info.versionName}")
        return true
    }

    @Volatile private var snoozeLogged = false

    fun setAutoCheck(v: Boolean) = scope.launch { prefs.setAutoCheck(v) }
    fun setAutoDownload(v: Boolean) = scope.launch { prefs.setAutoDownload(v) }
    fun setChannel(v: UpdateChannel) = scope.launch {
        prefs.setChannel(v)
        check(manual = true)
    }

    companion object {
        /** Столько после входа окно о новой версии ещё «при входе»: проверка на медленной сети, Wi-Fi просыпается. */
        const val ENTRY_MS = 2 * 60_000L

        /**
         * Проверка при каждом запуске и возвращении: это один маленький файл version.json. Минута —
         * только чтобы запуск и возвращение подряд не проверяли дважды. Раньше было 6 ч (до 0.8.7),
         * 1 ч и 10 мин: версия вышла вскоре после запуска — и окна не было до конца интервала.
         */
        const val STARTUP_INTERVAL_MS = 60 * 1000L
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
