package com.anilibertytv.box.core.tvhome

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.content.res.ResourcesCompat
import androidx.core.net.toUri
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.toBitmap
import com.anilibertytv.box.R
import com.anilibertytv.shared.image.ImageUrlResolver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Картинка карточки «Продолжить» для главного экрана телевизора: кадр серии 16:9, на нём плашка
 * «ПРОДОЛЖИТЬ» и полоса прогресса — как у YouTube. Своему ряду «Продолжить просмотр» плашку и полосу
 * рисует Google TV, а каналам приложений — нет, поэтому рисуем сами, прямо на кадре.
 *
 * Файл отдаёт [TvCardProvider]. Имя файла — хеш содержимого карточки и случайной соли установки:
 * сменилась серия или прогресс — новое имя (главный экран запоминает картинки по адресу), а
 * угадать чужому приложению его нельзя.
 */
@Singleton
class ContinueArt @Inject constructor(@ApplicationContext private val context: Context) {

    /** Адрес готовой картинки; null — кадр не загрузился, тогда на карточке обычная картинка. */
    suspend fun card(image: String?, label: String, progress: Float?): Uri? = withContext(Dispatchers.IO) {
        val url = ImageUrlResolver.resolve(image) ?: return@withContext null
        try {
            val dir = TvCardProvider.dir(context).apply { mkdirs() }
            val percent = progress?.let { (it.coerceIn(0f, 1f) * 100).toInt() }
            val file = File(dir, name(salt(dir), "$VERSION|$url|$label|$percent"))
            if (file.exists()) {
                file.setLastModified(System.currentTimeMillis())
            } else {
                val request = ImageRequest.Builder(context).data(url).size(WIDTH, HEIGHT).scale(Scale.FILL).allowHardware(false).build()
                val frame = (context.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap() ?: return@withContext null
                val temp = File(dir, file.name + ".tmp")
                temp.outputStream().use { draw(context, frame, label, percent?.div(100f)).compress(Bitmap.CompressFormat.JPEG, 88, it) }
                if (!temp.renameTo(file)) return@withContext null
            }
            TvCardProvider.uri(context, file.name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TvChannel", "continue card", e)
            null
        }
    }

    /** Картинки карточек, которых в канале уже нет. Час держим: главный экран мог ещё не перечитать ряд. */
    suspend fun cleanup(now: Long = System.currentTimeMillis()) {
        withContext(Dispatchers.IO) {
            TvCardProvider.dir(context).listFiles().orEmpty()
                .filter { it.name != SALT && now - it.lastModified() > KEEP_MS }
                .forEach { it.delete() }
        }
    }

    private fun salt(dir: File): ByteArray {
        val file = File(dir, SALT)
        if (file.length() == SALT_BYTES.toLong()) return file.readBytes()
        return ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it); file.writeBytes(it) }
    }

    private fun name(salt: ByteArray, what: String): String =
        MessageDigest.getInstance("SHA-256").apply { update(salt) }.digest(what.toByteArray())
            .joinToString("", postfix = ".jpg") { "%02x".format(it) }

    companion object {
        const val WIDTH = 640
        const val HEIGHT = 360
        /** Поменяли рисунок карточки — увеличить: имена файлов станут другими. */
        private const val VERSION = 1
        private const val SALT = "salt"
        private const val SALT_BYTES = 32
        private const val KEEP_MS = 60 * 60_000L

        /** Кадр [frame] на всю карточку, затемнение снизу, плашка [label] и полоса ([progress] = null — без неё). */
        fun draw(context: Context, frame: Bitmap, label: String, progress: Float?): Bitmap {
            val out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            c.drawBitmap(frame, crop(frame.width, frame.height), Rect(0, 0, WIDTH, HEIGHT), paint)

            paint.shader = LinearGradient(0f, HEIGHT * 0.45f, 0f, HEIGHT.toFloat(), Color.TRANSPARENT, Color.argb(190, 0, 0, 0), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
            paint.shader = null

            val side = 40f
            val bar = 12f
            val barBottom = HEIGHT - 34f
            if (progress != null) {
                val track = RectF(side, barBottom - bar, WIDTH - side, barBottom)
                paint.color = Color.argb(110, 255, 255, 255)
                c.drawRoundRect(track, bar / 2, bar / 2, paint)
                // начатую серию видно и на первой минуте: не короче кружка
                val filled = (track.width() * progress.coerceIn(0f, 1f)).coerceAtLeast(bar)
                paint.color = Color.WHITE
                c.drawRoundRect(RectF(track.left, track.top, track.left + filled, track.bottom), bar / 2, bar / 2, paint)
            }

            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 30f
                typeface = ResourcesCompat.getFont(context, R.font.inter)
                fontVariationSettings = "'wght' 700"
                letterSpacing = 0.02f
            }
            val height = 52f
            val bottom = if (progress != null) barBottom - bar - 20f else HEIGHT - 32f
            val chip = RectF(side, bottom - height, side + text.measureText(label) + 36f, bottom)
            paint.color = Color.argb(165, 20, 20, 20)
            c.drawRoundRect(chip, 12f, 12f, paint)
            val fm = text.fontMetrics
            c.drawText(label, chip.left + 18f, chip.centerY() - (fm.ascent + fm.descent) / 2, text)
            return out
        }

        /** Какая часть картинки попадает на карточку 16:9: кадр — целиком, постер — полоса в верхней трети (лица). */
        fun crop(w: Int, h: Int): Rect {
            if (w * HEIGHT >= h * WIDTH) {
                val cw = h * WIDTH / HEIGHT
                val x = (w - cw) / 2
                return Rect(x, 0, x + cw, h)
            }
            val ch = w * HEIGHT / WIDTH
            val y = ((h - ch) * 0.2f).toInt()
            return Rect(0, y, w, y + ch)
        }
    }
}

/**
 * Отдаёт главному экрану телевизора картинки [ContinueArt] — только их и только на чтение. Открыт
 * всем (`exported`): каким процессом главный экран читает картинки, система не говорит. Имя файла
 * — 256-битный хеш со случайной солью, узнать его можно только из нашей же карточки в канале.
 */
class TvCardProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val name = uri.lastPathSegment.orEmpty()
        if (mode != "r" || !NAME.matches(name)) throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(File(dir(requireNotNull(context)), name), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "image/jpeg"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private val NAME = Regex("[0-9a-f]{64}\\.jpg")

        fun dir(context: Context) = File(context.noBackupFilesDir, "tvcards")
        fun uri(context: Context, name: String): Uri = "content://${context.packageName}.tvcards/$name".toUri()
    }
}
