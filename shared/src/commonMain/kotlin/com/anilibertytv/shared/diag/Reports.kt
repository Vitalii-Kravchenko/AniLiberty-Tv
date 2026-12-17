package com.anilibertytv.shared.diag

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** Устройство и приложение — шапка отчёта (§6.8). Ничего, что связывает отчёт с аккаунтом. */
@Serializable
data class DeviceInfo(
    val app: String,
    val device: String,
    val android: String,
    val screen: String,
    val fontScale: Float,
    val network: String,
    val mirror: String,
    /** Случайный, создаётся при установке; с аккаунтом не связан. */
    @SerialName("device_id") val deviceId: String,
)

/** Отчёт для сервера отчётов (Cloudflare Worker, tools/reports-worker). */
@Serializable
data class ReportPayload(
    val id: String,
    val kind: String,
    @SerialName("device_id") val deviceId: String,
    val title: String,
    val body: String,
    val signature: String? = null,
)

@Serializable
data class ReportAnswer(val id: String, val url: String? = null)

object Reports {
    const val KIND_MANUAL = "manual"
    const val KIND_CRASH = "crash"

    /** Отчётов с одного устройства в сутки — столько же пропускает и сервер. */
    const val DAILY_LIMIT = 5
    const val MAX_BYTES = 200_000

    private const val ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"

    /** «R-7K3Q»: коротко, без похожих 0/O и 1/I, легко продиктовать. */
    fun newId(random: Random = Random): String = "R-" + (1..4).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    /** Можно ли отправить ещё один отчёт: не больше [DAILY_LIMIT] за последние сутки. */
    fun allowed(sentAt: List<Long>, now: Long): Boolean = sentAt.count { now - it < DAY_MS } < DAILY_LIMIT

    fun recent(sentAt: List<Long>, now: Long): List<Long> = sentAt.filter { now - it < DAY_MS }

    private const val DAY_MS = 24 * 60 * 60_000L

    /**
     * Подпись падения: класс исключения и первые строки стека без номеров строк. Одинаковые
     * падения в разных версиях дают одну подпись — сервер собирает их в одну задачу.
     */
    fun signature(stack: String): String {
        val lines = stack.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val head = lines.firstOrNull()?.substringBefore(':').orEmpty()
        val frames = lines.filter { it.startsWith("at ") }.take(5).map { it.substringBefore('(') }
        var h = 0x811c9dc5.toInt()
        (listOf(head) + frames).joinToString("|").forEach { c ->
            h = h xor c.code
            h *= 0x01000193
        }
        return h.toUInt().toString(16).padStart(8, '0')
    }

    fun header(d: DeviceInfo): List<String> = listOf(
        "Версия: ${d.app}",
        "Устройство: ${d.device}",
        "Android: ${d.android}",
        "Экран: ${d.screen}, текст ${d.fontScale}",
        "Сеть: ${d.network}, зеркало ${d.mirror}",
    )

    /** Полный отчёт (Markdown) для сервера. */
    fun body(id: String, d: DeviceInfo, log: List<String>, crash: String?): String = buildString {
        appendLine("Отчёт $id")
        appendLine()
        header(d).forEach { appendLine("- $it") }
        appendLine("- Устройство (случайный id): ${d.deviceId}")
        if (crash != null) {
            appendLine()
            appendLine("### Падение")
            appendLine("```")
            appendLine(Redact.text(crash).take(20_000))
            appendLine("```")
        }
        appendLine()
        appendLine("### Журнал (${log.size})")
        appendLine("```")
        log.forEach { appendLine(it) }
        appendLine("```")
    }.take(MAX_BYTES / 2)

    /**
     * Запасной путь, пока нет сервера отчётов: ссылка «новая задача GitHub» с готовым текстом.
     * Ссылка идёт в QR-код, поэтому её длина ограничена ([maxUrl] байт): в текст попадают шапка,
     * начало стека и последние записи журнала, сколько влезет.
     */
    fun githubIssueUrl(repo: String, id: String, d: DeviceInfo, log: List<String>, crash: String?, maxUrl: Int = 2_000): String {
        val base = "https://github.com/$repo/issues/new?title=" + encode("[$id] " + if (crash != null) "Падение" else "Проблема") + "&body="
        val parts = ArrayList<String>()
        parts += header(d).joinToString("\n")
        if (crash != null) parts += "Падение:\n" + Redact.text(crash).lineSequence().take(8).joinToString("\n")
        var body = parts.joinToString("\n\n") + "\n\nОпишите, что случилось:\n\n"
        val tail = ArrayList<String>()
        for (line in log.asReversed()) {
            val candidate = body + "Журнал:\n" + (listOf(line) + tail).joinToString("\n")
            if (base.length + encode(candidate).length > maxUrl) break
            tail.add(0, line)
        }
        if (tail.isNotEmpty()) body += "Журнал:\n" + tail.joinToString("\n")
        while (base.length + encode(body).length > maxUrl && body.isNotEmpty()) body = body.dropLast(40)
        return base + encode(body)
    }

    /** URL-кодирование UTF-8 без зависимостей от платформы. */
    fun encode(s: String): String = buildString {
        s.encodeToByteArray().forEach { b ->
            val c = b.toInt() and 0xff
            val ch = c.toChar()
            if (ch.isLetterOrDigit() && c < 128 || ch in "-_.~") append(ch)
            else append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
    }
}
