package com.anilibertytv.box.core.util

/**
 * Следит, успевает ли приставка за «Полными» анимациями (PLAN §3.5 п.10). Получает каждый
 * кадр от JankStats и делит время на окна по 30 с. Окно «плохое», если в нём было хотя бы
 * [minFrames] кадров (интерфейс правда двигался, а не стоял) и больше [ratio] из них с
 * подёргиванием. Два плохих окна подряд — вердикт «не успевает».
 *
 * Первые [graceMs] после запуска не считаем: пока ProfileInstaller и JIT не прогрели код,
 * подёргивания бывают и на сильной приставке (§3.5 п.9), а судить по ним нельзя.
 */
class JankMonitor(
    private val windowMs: Long = 30_000,
    private val minFrames: Int = 240,
    private val ratio: Float = 0.10f,
    private val badWindows: Int = 2,
    private val graceMs: Long = 120_000,
) {
    private var firstMs = -1L
    private var windowStart = -1L
    private var frames = 0
    private var janky = 0
    private var bad = 0
    private var done = false

    /** Кадр в момент [nowMs] (монотонное время). true — один раз, когда вердикт вынесен. */
    @Synchronized
    fun onFrame(nowMs: Long, jank: Boolean): Boolean {
        if (done) return false
        if (firstMs < 0) firstMs = nowMs
        if (nowMs - firstMs < graceMs) return false
        if (windowStart >= 0 && nowMs - windowStart >= windowMs) {
            val isBad = frames >= minFrames && janky > frames * ratio
            when {
                isBad -> bad++
                frames >= minFrames -> bad = 0
                // спокойное окно (интерфейс стоял) цепочку не прерывает и не продолжает
            }
            if (bad >= badWindows) {
                done = true
                return true
            }
            // после долгой тишины следующее окно уже не «подряд»
            if (nowMs - windowStart >= 2 * windowMs) bad = 0
            windowStart = -1L
        }
        if (windowStart < 0) {
            windowStart = nowMs
            frames = 0
            janky = 0
        }
        frames++
        if (jank) janky++
        return false
    }

    /** Приложение ушло с экрана: окно не тянется через паузу, цепочка плохих окон обрывается. */
    @Synchronized
    fun pause() {
        windowStart = -1L
        frames = 0
        janky = 0
        bad = 0
    }
}
