package com.anilibertytv.shared.ads

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** Место ролика в рекламном блоке (pod): ролики с `sequence` из одного ответа. */
data class AdSlot(val pod: String, val position: Int, val size: Int, val sequence: Int)

/** Ролик, готовый к показу: один медиафайл и все трекеры цепочки обёрток. */
data class AdCandidate(
    val trackers: VastTrackers,
    /** id объявления верхнего уровня (из manifest.xml) — по нему маркировка из `/media/vasts`. */
    val id: String?,
    val media: MediaFile,
    /** Есть ещё файл этого же объявления: ошибку этого файла не отправляем. */
    val hasFallback: Boolean,
    /** Общий для всех файлов объявления: impression и события уходят один раз. */
    val sentOnce: MutableSet<String>,
    val durationSec: Double?,
    val skipOffset: VastOffset?,
    val clickThrough: String?,
    val slot: AdSlot?,
    val adServingId: String?,
    val universalAdId: String?,
)

/**
 * Разворачивает цепочку VAST, как плеер сайта: обёртки до глубины [maxDepth], у каждого документа
 * [timeoutMs]; объявления по `sequence` (без него — в конце, в порядке документа); ролики с
 * `sequence` из ответа обёртки с `allowMultipleAds` — это блок. Ошибки цепочки отправляются в
 * `Error` всех обёрток выше. Ролики отдаются по одному в [visit]; false — дальше не нужно
 * (следующие обёртки даже не запрашиваются).
 */
class VastResolver(
    private val fetch: suspend (String) -> String,
    private val canPlay: (String) -> Boolean,
    private val preferredWidth: Int,
    private val requestMacros: MacroContext,
    private val onChainError: (VastTrackers, Int) -> Unit,
    private val readAbortCode: () -> Int? = { null },
    private val isSlotFilled: (AdSlot) -> Boolean = { false },
    private val timeoutMs: Long = 5_000,
    private val maxDepth: Int = 5,
    /** Для журнала ошибок: почему цепочка ничего не дала (хост и причина, без адресов целиком). */
    private val trace: (String) -> Unit = {},
) {
    private var pods = 0

    private data class Chain(
        val trackers: VastTrackers,
        val id: String?,
        val slot: AdSlot?,
        val extensions: VastExtensions,
        val adServingId: String?,
        val allowsMultipleAds: Boolean,
        val followsAdditionalWrappers: Boolean,
    )

    private class Stop : Exception()

    /** Возвращает false, если [visit] остановил обход. */
    suspend fun resolve(tagUrl: String, visit: suspend (AdCandidate) -> Boolean): Boolean = try {
        walk(tagUrl, 0, Chain(VastTrackers(), null, null, VastExtensions(), null, allowsMultipleAds = true, followsAdditionalWrappers = true), visit)
        true
    } catch (_: Stop) {
        false
    }

    private suspend fun walk(url: String, depth: Int, parent: Chain, visit: suspend (AdCandidate) -> Boolean) {
        val doc = try {
            val body = withTimeout(timeoutMs) { fetch(VastMacros.forRequest(url, requestMacros)) }
            Vast.parse(body)
        } catch (e: TimeoutCancellationException) {
            trace("${hostOf(url)}: нет ответа за ${timeoutMs / 1000} с")
            onChainError(parent.trackers, VastError.WRAPPER_TIMEOUT)
            return
        } catch (e: CancellationException) {
            // показ остановили, пока ждали документ: если причина известна (таймаут показа) — сообщаем
            readAbortCode()?.let { onChainError(parent.trackers, it) }
            throw e
        } catch (e: VastParseException) {
            trace("${hostOf(url)}: ответ не VAST")
            onChainError(parent.trackers, VastError.PARSE)
            return
        } catch (e: Exception) {
            trace("${hostOf(url)}: ${e.message ?: e::class.simpleName}")
            onChainError(parent.trackers, VastError.WRAPPER_TIMEOUT)
            return
        }
        if (doc.ads.isEmpty()) {
            trace("${hostOf(url)}: объявлений нет")
            onChainError(parent.trackers + VastTrackers(errors = doc.errors), VastError.NO_ADS)
            return
        }
        val ordered = doc.ads.sortedBy { it.sequence ?: Int.MAX_VALUE }
        val podOf: Map<VastAd, AdSlot> = if (parent.slot == null && parent.allowsMultipleAds) {
            val seq = ordered.filter { it.sequence != null }
            if (seq.isEmpty()) emptyMap() else {
                val key = "pod-${++pods}"
                seq.mapIndexed { i, ad -> ad to AdSlot(key, i + 1, seq.size, ad.sequence!!) }.toMap()
            }
        } else emptyMap()

        for (ad in ordered) {
            val slot = parent.slot ?: podOf[ad]
            if (slot != null && isSlotFilled(slot)) continue
            val chain = merge(parent, ad, slot)
            when (ad) {
                is VastAd.InLine -> {
                    val files = Vast.orderMedia(ad.mediaFiles, canPlay, preferredWidth)
                    if (files.isEmpty()) {
                        trace("${hostOf(url)}: нет подходящего файла (${ad.mediaFiles.map { it.mimeType }.distinct().joinToString().ifEmpty { "файлов нет" }})")
                        onChainError(chain.trackers, VastError.NO_SUPPORTED_MEDIA)
                        continue
                    }
                    val sent = mutableSetOf<String>()
                    for ((i, f) in files.withIndex()) {
                        if (slot != null && isSlotFilled(slot)) break
                        val c = AdCandidate(
                            trackers = chain.trackers, id = chain.id, media = f, hasFallback = i < files.lastIndex, sentOnce = sent,
                            durationSec = ad.durationSec, skipOffset = ad.skipOffset ?: chain.extensions.skipOffset,
                            clickThrough = if (chain.extensions.isClickable == false) null else ad.clickThrough,
                            slot = chain.slot, adServingId = chain.adServingId, universalAdId = ad.universalAdId,
                        )
                        if (!visit(c)) throw Stop()
                    }
                }
                is VastAd.Wrapper -> when {
                    !parent.followsAdditionalWrappers -> onChainError(chain.trackers, VastError.WRAPPER_LIMIT)
                    ad.adTagUri == null -> onChainError(chain.trackers, VastError.WRAPPER_GENERAL)
                    depth >= maxDepth -> { trace("${hostOf(url)}: слишком много обёрток"); onChainError(chain.trackers, VastError.WRAPPER_LIMIT) }
                    else -> walk(ad.adTagUri, depth + 1, chain, visit)
                }
            }
        }
    }

    private fun merge(parent: Chain, ad: VastAd, slot: AdSlot?) = Chain(
        trackers = parent.trackers + ad.trackers,
        id = parent.id ?: ad.id,
        slot = slot,
        extensions = VastExtensions(
            skipOffset = ad.extensions.skipOffset ?: parent.extensions.skipOffset,
            isClickable = ad.extensions.isClickable ?: parent.extensions.isClickable,
        ),
        adServingId = ad.adServingId ?: parent.adServingId,
        allowsMultipleAds = if (ad is VastAd.Wrapper) ad.allowsMultipleAds else parent.allowsMultipleAds,
        followsAdditionalWrappers = if (ad is VastAd.Wrapper) ad.followsAdditionalWrappers else parent.followsAdditionalWrappers,
    )
}

/** Хост адреса — для журнала (сами адреса содержат IP и User-Agent). */
internal fun hostOf(url: String): String = url.substringAfter("://").substringBefore('/').substringBefore('?').ifEmpty { "?" }
