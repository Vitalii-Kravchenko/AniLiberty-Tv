package com.anilibertytv.shared.input

/** Клавиша экранной клавиатуры (§3.6). [weight] — ширина в долях обычной клавиши. */
sealed interface KeyDef {
    val weight: Float

    /** Символ; [alt] — по долгому OK (е → ё, ь → ъ). */
    data class Char(val char: kotlin.Char, val alt: kotlin.Char? = null, override val weight: Float = 1f) : KeyDef
    data class Shift(override val weight: Float = 1f) : KeyDef
    /** «ABC» / «РУС»: переключить язык. */
    data class Lang(val label: String, override val weight: Float = 1.5f) : KeyDef
    /** «#+=» / «АБВ»: символы и обратно. */
    data class Symbols(val label: String, override val weight: Float = 1.25f) : KeyDef
    data class Space(override val weight: Float = 4f) : KeyDef
    data class Backspace(override val weight: Float = 1.25f) : KeyDef
    /** ⌨ — системная клавиатура и ввод с телефона. */
    data class System(override val weight: Float = 1.25f) : KeyDef
    /** 🎤 — голос (в поиске). */
    data class Mic(override val weight: Float = 1.25f) : KeyDef
    /** «Далее» / «Войти» — в формах. */
    data class Action(val label: String, override val weight: Float = 2f) : KeyDef
}

enum class KeyboardLayout { Russian, Latin, Symbols }

/** Что внизу справа: микрофон (поиск), действие формы или ничего (голос недоступен). */
sealed interface KeyboardTrailing {
    data object Mic : KeyboardTrailing
    data class Action(val label: String) : KeyboardTrailing
    data object None : KeyboardTrailing
}

/**
 * Раскладки как на обычной клавиатуре (§3.6): ЙЦУКЕН, QWERTY и символы, сверху ряд цифр.
 * Ряды сдвинуты, как на физической клавиатуре: смещение — в [Row.indent] долях клавиши.
 */
object Keyboards {
    data class Row(val keys: List<KeyDef>, val indent: Float = 0f)

    private fun chars(s: String, alts: Map<kotlin.Char, kotlin.Char> = emptyMap()) = s.filter { it != ' ' }.map { KeyDef.Char(it, alts[it]) }

    private val digits = Row(chars("1234567890-."))
    private val ruAlts = mapOf('е' to 'ё', 'ь' to 'ъ')

    fun rows(layout: KeyboardLayout, trailing: KeyboardTrailing, previous: KeyboardLayout = KeyboardLayout.Russian): List<Row> {
        val letters = when (layout) {
            KeyboardLayout.Russian -> listOf(
                Row(chars("йцукенгшщзхъ", ruAlts)),
                Row(chars("фывапролджэ", ruAlts), indent = 0.5f),
                Row(chars("ячсмитьбюё", ruAlts), indent = 1f),
            )
            KeyboardLayout.Latin -> listOf(
                Row(chars("qwertyuiop")),
                Row(chars("asdfghjkl@"), indent = 0.5f),
                Row(listOf(KeyDef.Shift()) + chars("zxcvbnm_"), indent = 1f),
            )
            KeyboardLayout.Symbols -> listOf(
                Row(chars("!?@#$%&*()")),
                Row(chars("-_+=/\\:;,."), indent = 0.5f),
                Row(chars("\"'<>[]{}~"), indent = 1f),
            )
        }
        val lang = when (layout) {
            KeyboardLayout.Russian -> KeyDef.Lang("ABC")
            KeyboardLayout.Latin -> KeyDef.Lang("РУС")
            KeyboardLayout.Symbols -> KeyDef.Lang(if (previous == KeyboardLayout.Latin) "ABC" else "РУС")
        }
        val symbols = KeyDef.Symbols(if (layout == KeyboardLayout.Symbols) (if (previous == KeyboardLayout.Latin) "abc" else "абв") else "#+=")
        val bottom = buildList {
            add(lang)
            add(symbols)
            add(KeyDef.Space())
            add(KeyDef.Backspace())
            add(KeyDef.System())
            when (trailing) {
                KeyboardTrailing.Mic -> add(KeyDef.Mic())
                is KeyboardTrailing.Action -> add(KeyDef.Action(trailing.label))
                KeyboardTrailing.None -> Unit
            }
        }
        return listOf(digits) + letters + Row(bottom)
    }
}

/** ⇧: одно нажатие — следующая буква заглавная, второе — Caps Lock, третье — выключено (§3.6). */
enum class ShiftState { Off, Once, Locked;

    fun next(): ShiftState = when (this) {
        Off -> Once
        Once -> Locked
        Locked -> Off
    }
}

/**
 * Текст поля, которое заполняет экранная клавиатура. В поиске курсор всегда в конце (§3.6),
 * поэтому это просто строка с ограничением длины.
 */
data class TextInput(
    val text: String = "",
    val shift: ShiftState = ShiftState.Off,
    val maxLength: Int = 100,
) {
    fun type(c: Char): TextInput {
        if (text.length >= maxLength) return this
        val ch = if (shift != ShiftState.Off) c.uppercaseChar() else c
        return copy(text = text + ch, shift = if (shift == ShiftState.Once) ShiftState.Off else shift)
    }

    fun typeAll(s: String): TextInput = s.fold(this) { acc, c -> acc.type(c) }

    fun backspace(count: Int = 1): TextInput = copy(text = text.dropLast(count.coerceAtLeast(0)))

    fun clear(): TextInput = copy(text = "")

    fun toggleShift(): TextInput = copy(shift = shift.next())
}

/**
 * Удержание ⌫ (§3.6): первое нажатие стирает один символ, при удержании — с ускорением,
 * а через [CLEAR_AFTER_MS] поле очищается целиком. Возвращает, сколько символов стереть
 * на очередном повторе клавиши; [Int.MAX_VALUE] — очистить всё.
 */
object BackspaceRepeat {
    const val CLEAR_AFTER_MS = 2_000L

    fun charsFor(heldMs: Long, repeat: Int): Int = when {
        heldMs >= CLEAR_AFTER_MS -> Int.MAX_VALUE
        repeat == 0 -> 1
        // первые повторы по одному, дальше быстрее: по 2, потом по 3 символа за повтор
        repeat < 8 -> 1
        repeat < 16 -> 2
        else -> 3
    }
}
