package com.anilibertytv.box.core.diag

import kotlinx.coroutines.flow.update
import android.content.Context
import android.util.Log
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.shared.diag.DiagEntry
import com.anilibertytv.shared.diag.DiagLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Журнал ошибок приложения (§7.5 «О приложении», §6.8): последние 200 записей — сбои сети,
 * переключения зеркал, ошибки плеера. Хранится в файле и переживает перезапуск и падение.
 * Запись в файл — в фоне и не чаще раза в 2 с (ошибки редки, но могут идти пачкой).
 */
@Singleton
class AppLog @Inject constructor(@ApplicationContext context: Context) {
    private val file = File(context.filesDir, "diag/log.json")
    private val log = DiagLog()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saving: Job? = null
    private val _revision = MutableStateFlow(0)
    /** Растёт с каждым изменением журнала (число записей не годится: полный журнал всегда 200). */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    init {
        scope.launch {
            runCatching { log.restore(json.decodeFromString(ListSerializer(DiagEntry.serializer()), file.readText())) }
            _revision.update { it + 1 }
        }
    }

    /** Сбой, который заметил зритель: виден в «Журнале ошибок» и уходит с отчётом. */
    fun e(tag: String, message: String) = add('E', tag, message)

    /** Техническая запись о сбое, с которым приложение справилось само или который не наш: только в отчёт. */
    fun w(tag: String, message: String) = add('W', tag, message)

    /** Техническая справка: только в отчёт. */
    fun i(tag: String, message: String) = add('I', tag, message)

    private fun add(level: Char, tag: String, message: String) {
        log.add(level, tag, message, System.currentTimeMillis())
        // сборка для эмулятора: проверка по отчётам видит, почему что-то не загрузилось
        if (BuildConfig.EMULATOR) Log.i("AppLog", "$level $tag: $message")
        _revision.update { it + 1 }
        if (saving?.isActive == true) return
        saving = scope.launch {
            delay(2_000)
            saveNow()
        }
    }

    /** Сразу на диск — из обработчика падения, пока процесс ещё жив. */
    fun saveNow() {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(ListSerializer(DiagEntry.serializer()), log.snapshot()))
        }
    }

    /** То, что видит зритель: только сбои, которые его касаются ([DiagEntry.forViewer]). */
    fun entries(): List<DiagEntry> = log.snapshot().filter { it.forViewer }

    /** Весь журнал вместе с техническими записями — для отчёта. */
    fun lines(): List<String> = log.snapshot().map { it.line(::format) }

    fun clear() {
        log.clear()
        _revision.update { it + 1 }
        scope.launch { saveNow() }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
        fun format(ms: Long): String = fmt.format(Instant.ofEpochMilli(ms))
    }
}
