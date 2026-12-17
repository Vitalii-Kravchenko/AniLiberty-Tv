package com.anilibertytv.box.core.diag

import android.content.Context
import com.anilibertytv.box.BuildConfig
import java.io.File

/**
 * Падения (§6.8): стек сохраняется в файл, при следующем запуске приложение предлагает
 * отправить отчёт. Свой обработчик вместо ACRA: он умещается в 40 строк и не тянет библиотеку;
 * после записи управление уходит системному обработчику (обычное «Приложение остановлено»).
 */
object CrashCatcher {
    private fun file(context: Context) = File(context.filesDir, "diag/crash.txt")

    fun install(context: Context, log: AppLog) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val f = file(context)
                f.parentFile?.mkdirs()
                f.writeText("${BuildConfig.VERSION_NAME} · ${AppLog.format(System.currentTimeMillis())} · ${thread.name}\n${error.stackTraceToString().take(40_000)}")
                log.e("crash", "${error.javaClass.name}: ${error.message.orEmpty().take(200)}")
                log.saveNow()
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Стек прошлого падения, если оно было и о нём ещё не спросили. */
    fun pending(context: Context): String? = runCatching { file(context).takeIf { it.exists() }?.readText() }.getOrNull()

    fun consume(context: Context) {
        runCatching { file(context).delete() }
    }
}
