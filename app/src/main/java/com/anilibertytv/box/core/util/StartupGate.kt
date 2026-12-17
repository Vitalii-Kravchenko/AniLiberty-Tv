package com.anilibertytv.box.core.util

/**
 * Фоновая работа при запуске (§14.1 п.7): проверка обновлений, планировщики WorkManager, канал
 * на главном экране, уборка «Серий заранее». Ничего из этого не нужно для первого экрана,
 * поэтому запускаем через [AFTER_FRAME_MS] после первого кадра интерфейса, когда главная уже
 * грузит свои ряды. Если интерфейс так и не показали (процесс подняли ресивер или WorkManager) —
 * через [FALLBACK_MS] после старта. Работа выполняется один раз. Вызовы — только с главного потока.
 *
 * @param post отложенный запуск на главном потоке (в приложении — Handler, в тестах — список)
 */
class StartupGate(
    private val post: (delayMs: Long, block: () -> Unit) -> Unit,
    private val work: () -> Unit,
) {
    var started = false
        private set
    private var frameSeen = false

    /** Сразу при старте процесса: страховка на случай, если интерфейса не будет. */
    fun onProcessStart() = post(FALLBACK_MS) { run() }

    /** Первый кадр с настоящим интерфейсом (после системного splash). */
    fun onFirstFrame() {
        if (frameSeen) return
        frameSeen = true
        post(AFTER_FRAME_MS) { run() }
    }

    private fun run() {
        if (started) return
        started = true
        work()
    }

    companion object {
        const val AFTER_FRAME_MS = 4_000L
        const val FALLBACK_MS = 20_000L
    }
}
