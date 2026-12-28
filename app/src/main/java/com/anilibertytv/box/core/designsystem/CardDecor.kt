package com.anilibertytv.box.core.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo

/** Украшение на верхней кромке карточки. Сами карточки не знают какое: его рисует сезонное оформление (§16). */
interface CardDecor {
    /** [seed] — у одной карточки всегда одно и то же украшение, у соседних — разные. */
    fun DrawScope.draw(seed: Int)
}

/** Что рисовать на карточках сейчас; null — ничего. Меняется без пересборки экранов. */
class CardDecorHost { var decor: CardDecor? by mutableStateOf(null) }

/** null — на этом экране карточки без украшений (плеер). */
val LocalCardDecor = staticCompositionLocalOf<CardDecorHost?> { null }

/** Карточка без [tvFocus] (большой постер): украшение поверх неё. */
fun Modifier.cardDecor(seed: Int): Modifier = this then CardDecorElement(seed)

private data class CardDecorElement(val seed: Int) : ModifierNodeElement<CardDecorNode>() {
    override fun create() = CardDecorNode(seed)
    override fun update(node: CardDecorNode) { node.seed = seed }
    override fun InspectorInfo.inspectableProperties() { name = "cardDecor" }
}

private class CardDecorNode(var seed: Int) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    override fun ContentDrawScope.draw() {
        drawContent()
        currentValueOf(LocalCardDecor)?.decor?.run { draw(seed) }
    }
}

/** Места, над которыми ничего не должно лететь: QR-код, клавиатура. */
class QuietZones { internal val list = mutableStateListOf<LayoutCoordinates>() }

val LocalQuietZones = staticCompositionLocalOf<QuietZones?> { null }

fun Modifier.quietZone(): Modifier = this then QuietZoneElement

private object QuietZoneElement : ModifierNodeElement<QuietZoneNode>() {
    override fun create() = QuietZoneNode()
    override fun update(node: QuietZoneNode) = Unit
    override fun hashCode() = 1
    override fun equals(other: Any?) = other === this
    override fun InspectorInfo.inspectableProperties() { name = "quietZone" }
}

private class QuietZoneNode : Modifier.Node(), GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {
    private var zones: QuietZones? = null
    private var at: LayoutCoordinates? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (at === coordinates) return
        drop()
        zones = currentValueOf(LocalQuietZones)?.also { it.list += coordinates }
        at = coordinates
    }

    override fun onDetach() = drop()

    private fun drop() {
        at?.let { c -> zones?.list?.remove(c) }
        at = null
    }
}
