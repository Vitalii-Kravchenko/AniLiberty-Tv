package com.anilibertytv.shared.ads

/**
 * Небольшой XML-разбор для VAST: элементы, атрибуты, текст, CDATA, сущности. Комментарии,
 * `<?xml?>` и `<!DOCTYPE>` пропускаются. Имена с префиксом пространства имён сравниваются по
 * локальной части. Отдельная библиотека не нужна: VAST — простой XML, а разбор должен быть
 * в общем модуле (§1.6).
 */
class XmlNode(val name: String, val attrs: Map<String, String>, val children: List<XmlNode>, private val ownText: String) {
    /** Как `textContent` в браузере: весь текст внутри, без краевых пробелов; пусто — null. */
    val text: String? get() = buildString { appendText(this) }.trim().ifEmpty { null }

    private fun appendText(sb: StringBuilder) {
        if (children.isEmpty()) { sb.append(ownText); return }
        sb.append(ownText)
        children.forEach { it.appendText(sb) }
    }

    fun attr(name: String): String? = attrs.entries.firstOrNull { it.key.equals(name, ignoreCase = false) || local(it.key) == name }?.value

    /** Прямые потомки с именем [name]. */
    fun kids(name: String): List<XmlNode> = children.filter { local(it.name) == name }

    /** Все потомки на любой глубине с именем [name], в порядке документа (как `querySelectorAll`). */
    fun all(name: String): List<XmlNode> = buildList { collect(name, this) }

    private fun collect(name: String, out: MutableList<XmlNode>) {
        children.forEach { c ->
            if (local(c.name) == name) out += c
            c.collect(name, out)
        }
    }

    /**
     * Путь из имён через «>» (как CSS-селектор `A > B > C`): первый шаг — любой потомок,
     * дальше — прямые потомки. Порядок — как в документе.
     */
    fun select(path: String): List<XmlNode> {
        val steps = path.split('>').map { it.trim() }
        var nodes = all(steps.first())
        for (s in steps.drop(1)) nodes = nodes.flatMap { it.kids(s) }
        return nodes
    }

    fun first(path: String): XmlNode? = select(path).firstOrNull()

    val localName: String get() = local(name)

    companion object {
        internal fun local(n: String) = n.substringAfter(':')
    }
}

class XmlParseException(message: String) : Exception(message)

object Xml {
    fun parse(src: String): XmlNode {
        val p = Parser(src)
        return p.document()
    }

    private class Parser(val s: String) {
        var i = 0

        fun document(): XmlNode {
            skipMisc()
            if (i >= s.length || s[i] != '<') throw XmlParseException("нет корневого элемента")
            val root = element()
            skipMisc()
            return root
        }

        /** Пробелы, комментарии, `<?…?>`, `<!DOCTYPE…>`. */
        private fun skipMisc() {
            while (true) {
                while (i < s.length && s[i].isWhitespace()) i++
                when {
                    s.startsWith("<!--", i) -> i = s.indexOf("-->", i + 4).let { if (it < 0) throw XmlParseException("комментарий не закрыт") else it + 3 }
                    s.startsWith("<?", i) -> i = s.indexOf("?>", i + 2).let { if (it < 0) throw XmlParseException("инструкция не закрыта") else it + 2 }
                    s.startsWith("<!DOCTYPE", i) || s.startsWith("<!doctype", i) -> i = s.indexOf('>', i).let { if (it < 0) throw XmlParseException("DOCTYPE не закрыт") else it + 1 }
                    else -> return
                }
            }
        }

        private fun name(): String {
            val start = i
            while (i < s.length && !s[i].isWhitespace() && s[i] != '>' && s[i] != '/' && s[i] != '=') i++
            if (i == start) throw XmlParseException("пустое имя в позиции $start")
            return s.substring(start, i)
        }

        private fun spaces() { while (i < s.length && s[i].isWhitespace()) i++ }

        private fun element(): XmlNode {
            i++ // '<'
            val tag = name()
            val attrs = LinkedHashMap<String, String>()
            while (true) {
                spaces()
                if (i >= s.length) throw XmlParseException("тег $tag не закрыт")
                if (s[i] == '/') {
                    if (s.getOrNull(i + 1) != '>') throw XmlParseException("ожидался '>'")
                    i += 2
                    return XmlNode(tag, attrs, emptyList(), "")
                }
                if (s[i] == '>') { i++; break }
                val an = name()
                spaces()
                if (s.getOrNull(i) != '=') throw XmlParseException("атрибут $an без значения")
                i++
                spaces()
                val q = s.getOrNull(i) ?: throw XmlParseException("обрыв")
                if (q != '"' && q != '\'') throw XmlParseException("значение атрибута без кавычек")
                val end = s.indexOf(q, i + 1)
                if (end < 0) throw XmlParseException("значение атрибута не закрыто")
                attrs[an] = decode(s.substring(i + 1, end))
                i = end + 1
            }
            val kids = mutableListOf<XmlNode>()
            val text = StringBuilder()
            while (true) {
                if (i >= s.length) throw XmlParseException("тег $tag не закрыт")
                when {
                    s.startsWith("<![CDATA[", i) -> {
                        val end = s.indexOf("]]>", i + 9)
                        if (end < 0) throw XmlParseException("CDATA не закрыт")
                        text.append(s, i + 9, end)
                        i = end + 3
                    }
                    s.startsWith("<!--", i) -> {
                        val end = s.indexOf("-->", i + 4)
                        if (end < 0) throw XmlParseException("комментарий не закрыт")
                        i = end + 3
                    }
                    s.startsWith("<?", i) -> {
                        val end = s.indexOf("?>", i + 2)
                        if (end < 0) throw XmlParseException("инструкция не закрыта")
                        i = end + 2
                    }
                    s.startsWith("</", i) -> {
                        i += 2
                        val close = name()
                        spaces()
                        if (s.getOrNull(i) != '>') throw XmlParseException("ожидался '>'")
                        i++
                        if (close != tag) throw XmlParseException("закрыт $close вместо $tag")
                        // текст элемента с потомками кладём в собственный текст: для VAST этого хватает
                        return XmlNode(tag, attrs, kids, text.toString())
                    }
                    s[i] == '<' -> kids += element()
                    else -> {
                        val end = s.indexOf('<', i).let { if (it < 0) s.length else it }
                        text.append(decode(s.substring(i, end)))
                        i = end
                    }
                }
            }
        }

        private fun decode(t: String): String {
            if ('&' !in t) return t
            val sb = StringBuilder(t.length)
            var k = 0
            while (k < t.length) {
                val c = t[k]
                if (c != '&') { sb.append(c); k++; continue }
                val semi = t.indexOf(';', k)
                if (semi < 0 || semi - k > 10) { sb.append(c); k++; continue }
                val ent = t.substring(k + 1, semi)
                val rep: String? = when {
                    ent == "amp" -> "&"
                    ent == "lt" -> "<"
                    ent == "gt" -> ">"
                    ent == "quot" -> "\""
                    ent == "apos" -> "'"
                    ent.startsWith("#x") || ent.startsWith("#X") -> ent.drop(2).toIntOrNull(16)?.let { codePoint(it) }
                    ent.startsWith("#") -> ent.drop(1).toIntOrNull()?.let { codePoint(it) }
                    else -> null
                }
                if (rep == null) { sb.append(c); k++ } else { sb.append(rep); k = semi + 1 }
            }
            return sb.toString()
        }

        private fun codePoint(cp: Int): String = if (cp < 0x10000) cp.toChar().toString() else {
            val v = cp - 0x10000
            charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
        }
    }
}
