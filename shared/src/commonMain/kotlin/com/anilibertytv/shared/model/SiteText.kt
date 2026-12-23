package com.anilibertytv.shared.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Текст с сайта, набранный руками: в описаниях и именах попадается разметка страницы — `<br>`, `<b>`,
 * ссылки, `&#039;` вместо апострофа. На телевизоре она показывалась как есть.
 */
typealias SiteText = @Serializable(with = SiteTextSerializer::class) String

object SiteTextSerializer : KSerializer<String> {
    override val descriptor = PrimitiveSerialDescriptor("SiteText", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): String = plainText(decoder.decodeString())
    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
}

private val BREAK = Regex("<\\s*/?\\s*br\\s*/?\\s*>|</\\s*p\\s*>", RegexOption.IGNORE_CASE)

/** Тег — «<» и сразу буква или «/»: «<3» и «a < b» остаются текстом. */
private val TAG = Regex("</?[a-zA-Z][^<>]*>")
private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});")
private val SPACES = Regex("[ \\t\\u00A0]*\\n[ \\t\\u00A0]*")
private val GAP = Regex("\\n{3,}")
private val NAMED = mapOf(
    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
    "laquo" to "«", "raquo" to "»", "ndash" to "–", "mdash" to "—", "hellip" to "…",
)

/** Разметка — в обычный текст; без неё строка возвращается той же. */
fun plainText(s: String): String {
    val tags = '<' in s && TAG.containsMatchIn(s)
    if (!tags && ('&' !in s || !ENTITY.containsMatchIn(s))) return s
    val text = if (tags) s.replace(BREAK, "\n").replace(TAG, "") else s
    val plain = text.replace(ENTITY) { m ->
        val name = m.groupValues[1]
        val code = when {
            name.startsWith("#x", ignoreCase = true) -> name.drop(2).toIntOrNull(16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> return@replace NAMED[name.lowercase()] ?: m.value
        }
        // неизвестный знак оставляем как есть
        if (code == null || code < 32 || code > 0xFFFF || code in 0xD800..0xDFFF) m.value else code.toChar().toString()
    }
    if (!tags) return plain
    // теги стояли на своих строках: после них остались пустые
    return plain.replace("\r", "").replace(SPACES, "\n").replace(GAP, "\n\n").trim()
}
