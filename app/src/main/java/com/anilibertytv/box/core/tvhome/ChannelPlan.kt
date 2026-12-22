package com.anilibertytv.box.core.tvhome

import com.anilibertytv.shared.model.ReleaseDto

/**
 * Что должно лежать в нашем канале «AniLiberty: новые серии» на главном экране телевизора (§6.6)
 * и как к этому прийти от того, что там уже есть. Без Android: только данные, чтобы проверять тестами.
 */
object ChannelPlan {
    /** Сколько карточек в канале: столько же релизов отдаёт ряд «Новые эпизоды» на главной. */
    const val LIMIT = 20

    /**
     * Карточка релиза с последним вышедшим эпизодом. [mine] — новая серия того, что зритель смотрит
     * или добавил в избранное: такие идут первыми. [weight] — порядок в ряду (больше — левее).
     */
    data class Card(
        val releaseId: Int,
        val alias: String,
        val title: String,
        val description: String,
        val poster: String?,
        val mine: Boolean,
        val weight: Int,
        val episodeNumber: String?,
        /** Карточка «Продолжить»: эпизод, с которого продолжать (null — обычная карточка новой серии). */
        val continueEpisodeId: String? = null,
        /** Ссылка карточки «Продолжить» — сразу в плеер с места остановки. */
        val link: String? = null,
        /** «Продолжить»: где остановились и длина серии. */
        val positionSec: Int = 0,
        val durationSec: Int = 0,
        /** Картинка — 16:9 ([ContinueArt] или кадр серии), а не постер 2:3. */
        val wide: Boolean = false,
    ) {
        /** Ключ карточки: релиз и его последний эпизод. Вышла следующая серия — карточка обновится. */
        val key: String get() = continueEpisodeId?.let { "c:$it" } ?: key(releaseId, episodeNumber)
    }

    /** Сколько недосмотренных серий ставим в начало канала. */
    const val CONTINUE_LIMIT = 3

    /**
     * Канал целиком: сначала «Продолжить» ([cont], уже в нужном порядке), потом новые серии [news]
     * без релизов, которые уже стоят в «Продолжить». Google TV свой ряд «Продолжить просмотр»
     * сторонним приложениям не даёт (только партнёрам Google), поэтому недосмотренное — здесь.
     */
    fun withContinue(cont: List<Card>, news: List<Card>, limit: Int = LIMIT): List<Card> {
        val c = cont.distinctBy { it.releaseId }.take(CONTINUE_LIMIT)
        val ids = c.map { it.releaseId }.toSet()
        val all = (c + news.filter { it.releaseId !in ids }).take(limit)
        return all.mapIndexed { i, card -> card.copy(weight = all.size - i) }
    }

    /** Карточка, которая уже есть в канале. */
    data class Existing(val programId: Long, val key: String, val weight: Int, val description: String, val title: String, val link: String? = null, val wide: Boolean = false, val image: String? = null)

    data class Ops(val insert: List<Card>, val update: List<Pair<Long, Card>>, val delete: List<Long>) {
        val isEmpty: Boolean get() = insert.isEmpty() && update.isEmpty() && delete.isEmpty()
    }

    fun key(releaseId: Int, episodeNumber: String?) = "$releaseId:${episodeNumber.orEmpty()}"

    /**
     * Карточки канала из ряда «Новые эпизоды» [latest]: сначала новые серии релизов из [mine]
     * (с аккаунтом: избранное и «Смотрю»), потом остальные, как пришли с сервера. Релизы без
     * алиаса пропускаем: по ним не открыть страницу.
     */
    fun cards(
        latest: List<ReleaseDto>,
        mine: Set<Int>,
        describe: (ReleaseDto, Boolean) -> String,
        limit: Int = LIMIT,
    ): List<Card> {
        val usable = latest.filter { it.alias.isNotBlank() }.distinctBy { it.id }
        val ordered = (usable.filter { it.id in mine } + usable.filter { it.id !in mine }).take(limit)
        return ordered.mapIndexed { i, r ->
            val own = r.id in mine
            Card(
                releaseId = r.id,
                alias = r.alias,
                title = r.name.main.ifBlank { r.alias },
                description = describe(r, own),
                poster = r.poster?.best(),
                mine = own,
                weight = ordered.size - i,
                episodeNumber = r.latestEpisode?.number,
            )
        }
    }

    /**
     * Разница: лишние и повторы удаляем, у оставшихся меняем то, что видно (порядок, подпись,
     * название), новые добавляем. Пустой список — ничего не трогаем.
     */
    fun diff(existing: List<Existing>, desired: List<Card>): Ops {
        val want = desired.associateBy { it.key }
        val kept = HashMap<String, Existing>()
        val delete = ArrayList<Long>()
        for (e in existing) {
            if (e.key in want && e.key !in kept) kept[e.key] = e else delete += e.programId
        }
        val update = ArrayList<Pair<Long, Card>>()
        val insert = ArrayList<Card>()
        for (c in desired) {
            val e = kept[c.key]
            when {
                e == null -> insert += c
                e.weight != c.weight || e.description != c.description || e.title != c.title || e.link != c.link || e.wide != c.wide ||
                    // у «Продолжить» полоса прогресса нарисована на картинке: сдвинулась — картинка новая
                    (c.continueEpisodeId != null && e.image != c.poster) -> update += e.programId to c
            }
        }
        return Ops(insert, update, delete)
    }
}
