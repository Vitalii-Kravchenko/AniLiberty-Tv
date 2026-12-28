package com.anilibertytv.box.core.qr

import com.anilibertytv.box.core.designsystem.quietZone
import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import com.google.zxing.common.BitMatrix
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR-код, нарисованный локально (ZXing, без сети): чёрные модули на белом с полями. */
@Composable
fun QrCode(text: String, size: Dp, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.cd_qr, text)
    val matrix = remember(text) { encode(text) }
    Box(
        modifier
            .size(size)
            .quietZone()
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White)
            .padding(size * 0.06f)
            .semantics { contentDescription = description },
    ) {
        // путь строится один раз на размер: при анимации перехода экран не перерисовывает
        // сотни квадратиков покадрово (переход «В коллекцию» → вход дёргался)
        Spacer(
            Modifier.size(size * 0.88f).drawWithCache {
                val n = matrix.width
                val cell = this.size.width / n
                val path = Path()
                for (y in 0 until n) for (x in 0 until n) {
                    if (matrix[x, y]) path.addRect(Rect(x * cell, y * cell, (x + 1) * cell + 0.5f, (y + 1) * cell + 0.5f))
                }
                onDrawBehind { drawPath(path, Color.Black) }
            },
        )
    }
}

/** Матрицы кешируются: один и тот же адрес не кодируется заново при каждом открытии экрана. */
private val cache = object : LinkedHashMap<String, BitMatrix>(8, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BitMatrix>?) = size > 8
}

private fun encode(text: String): BitMatrix = synchronized(cache) {
    cache.getOrPut(text) {
        QRCodeWriter().encode(
            text, BarcodeFormat.QR_CODE, 0, 0,
            mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
        )
    }
}
