package com.anilibertytv.box.core.util

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.Immutable

/**
 * Насколько сильная приставка (PLAN §1.6 п.5, §3.5 п.10). Определяем один раз при запуске
 * по признакам Android, без замеров: на слабых по умолчанию «Анимации: Упрощённые»,
 * картинки в RGB_565, меньше параллельных декодеров и буфер плеера.
 *
 * Xiaomi TV Box S 3-го поколения (2 ГБ, 4 × A55) — не слабая: там всё в полном режиме.
 * Слабые — то, что Android сам помечает как `isLowRamDevice`, приставки с ~1–1,5 ГБ
 * памяти, с маленьким лимитом heap или с 1–2 ядрами. Если память или heap узнать не удалось
 * (0), тоже считаем слабой: лучше упрощённые анимации, чем рывки на неизвестном «железе».
 */
@Immutable
data class DeviceProfile(
    val lowRam: Boolean,
    val totalMemMb: Long,
    val memoryClassMb: Int,
    val cores: Int,
) {
    /** Слабая приставка: экономим на всём, что не видно глазом. */
    val weak: Boolean get() = lowRam || totalMemMb <= WEAK_MEM_MB || memoryClassMb <= WEAK_HEAP_MB || cores <= 2

    companion object {
        /** До 1,5 ГБ памяти (с учётом зарезервированного системой — ~1,4 ГБ видно приложению). */
        const val WEAK_MEM_MB = 1_600L

        /** Лимит heap 96 МБ и меньше — у приставок с 1 ГБ. */
        const val WEAK_HEAP_MB = 96

        @Volatile private var cached: DeviceProfile? = null

        fun of(context: Context): DeviceProfile = cached ?: detect(context.applicationContext).also { cached = it }

        private fun detect(context: Context): DeviceProfile {
            val am = context.getSystemService(ActivityManager::class.java)
            val mem = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
            return DeviceProfile(
                lowRam = am?.isLowRamDevice == true,
                totalMemMb = mem.totalMem / (1024 * 1024),
                memoryClassMb = am?.memoryClass ?: 0,
                cores = Runtime.getRuntime().availableProcessors(),
            )
        }
    }
}
