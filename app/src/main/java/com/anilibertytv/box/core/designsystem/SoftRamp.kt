package com.anilibertytv.box.core.designsystem

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb

/**
 * Плавный переход прозрачности готовой картинкой в одну строку: слева [alpha] от 0, справа — от 1.
 *
 * Не градиентом: у плавной кривой много цветов, а такой градиент Android рисует программой видеокарты, которая берёт
 * цвет из таблицы по вычисленному номеру. Видеодрайвер эмулятора на ней падает целиком (PLAN, 1.0.0), и у дешёвых
 * приставок драйверы не лучше. Картинка — самое простое, что видеокарта умеет.
 */
internal fun softRamp(width: Int, color: Color = Color.Black, alpha: (Float) -> Float): ImageBitmap {
    val w = width.coerceAtLeast(1)
    val line = IntArray(w) { color.copy(alpha = alpha((it + .5f) / w).coerceIn(0f, 1f)).toArgb() }
    return Bitmap.createBitmap(line, w, 1, Bitmap.Config.ARGB_8888).asImageBitmap()
}
