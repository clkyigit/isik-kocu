package com.clkyigit.isikkocu

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.annotation.StringRes
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pro: platformlarda öne çıkan fotoğraf görünümleri.
 * gamma < 1 aydınlatır; contrast/sat/warmth -1..1 aralığında küçük değerler;
 * lift: siyahları kaldırır (mat), cap: beyazları yumuşatır; grain 0..12; vignette 0..0.3; sharpen 0..0.6
 */
enum class Style(
    @StringRes val label: Int,
    val gamma: Float = 1f,
    val contrast: Float = 0f,
    val sat: Float = 0f,
    val warmth: Float = 0f,
    val lift: Int = 0,
    val cap: Int = 255,
    val grain: Int = 0,
    val vignette: Float = 0f,
    val sharpen: Float = 0f
) {
    ORIGINAL(R.string.st_original),
    /** Instagram: açık, düşük doygun, sıcak-bej, yumuşak kontrast */
    AIRY(R.string.st_airy, gamma = 0.86f, contrast = -0.10f, sat = -0.14f, warmth = 0.04f, lift = 14, cap = 250, sharpen = 0.15f),
    /** Story/Reels, TikTok: 2026 film görünümü — sıcak, soluk, ince gren */
    FILM(R.string.st_film, gamma = 0.95f, contrast = -0.06f, sat = -0.18f, warmth = 0.06f, lift = 22, cap = 238, grain = 7, vignette = 0.16f),
    /** Facebook: parlak ve doğal */
    NATURAL(R.string.st_natural, gamma = 0.92f, contrast = 0.05f, sat = 0.06f, warmth = 0.02f, lift = 4, sharpen = 0.2f),
    /** X: küçük önizlemede okunan net görüntü */
    CRISP(R.string.st_crisp, gamma = 0.97f, contrast = 0.12f, sat = 0.04f, sharpen = 0.45f),
    /** LinkedIn: filtresiz görünen, hafif düzeltilmiş profesyonel ton */
    PRO(R.string.st_pro, gamma = 0.94f, contrast = 0.04f, sat = -0.06f, lift = 3, cap = 252, sharpen = 0.25f),
    /** YouTube kapak: yüksek kontrast ve doygunluk, keskin, kenarları koyu */
    VIVID(R.string.st_vivid, gamma = 0.9f, contrast = 0.25f, sat = 0.28f, warmth = 0.02f, sharpen = 0.5f, vignette = 0.22f);

    companion object {
        fun recommended(p: Platform): Style = when (p) {
            Platform.IG_POST -> AIRY
            Platform.IG_STORY, Platform.TIKTOK -> FILM
            Platform.FACEBOOK -> NATURAL
            Platform.X -> CRISP
            Platform.LINKEDIN -> PRO
            Platform.YOUTUBE -> VIVID
            Platform.WHATSAPP, Platform.OTHER -> ORIGINAL
        }
    }

    /** Yeni bir bitmap döndürür (ORIGINAL için kaynağın kendisi). */
    fun apply(src: Bitmap): Bitmap {
        if (this == ORIGINAL) return src
        val w = src.width
        val h = src.height

        // 1) Doygunluk + sıcaklık (renk matrisi)
        val m = ColorMatrix().apply { setSaturation(1f + sat) }
        m.postConcat(
            ColorMatrix(
                floatArrayOf(
                    1f + warmth, 0f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f, 0f,
                    0f, 0f, 1f - warmth, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(m) })

        // 2) Ton eğrisi: gama -> kontrast -> mat siyah / yumuşak beyaz
        val lut = IntArray(256) { i ->
            var v = 255f * (i / 255f).pow(gamma)
            v = (v - 128f) * (1f + contrast) + 128f
            v = v.coerceIn(0f, 255f)
            v = lift + v * (cap - lift) / 255f
            v.roundToInt().coerceIn(0, 255)
        }

        // 3) Keskinleştirme için bulanık kopya (küçült-büyüt)
        val blur = if (sharpen > 0f) {
            val s = Bitmap.createScaledBitmap(out, max(1, w / 4), max(1, h / 4), true)
            Bitmap.createScaledBitmap(s, w, h, true).also { s.recycle() }
        } else null

        val row = IntArray(w)
        val brow = IntArray(w)
        val cx = w / 2f
        val cy = h / 2f
        val maxD = cx * cx + cy * cy
        var seed = 0x2545F491
        val k = sharpen
        for (y in 0 until h) {
            out.getPixels(row, 0, w, 0, y, w, 1)
            blur?.getPixels(brow, 0, w, 0, y, w, 1)
            val dy = (y - cy) * (y - cy)
            for (x in 0 until w) {
                val p = row[x]
                var r = (p shr 16) and 0xFF
                var g = (p shr 8) and 0xFF
                var b = p and 0xFF
                if (blur != null) {
                    val q = brow[x]
                    r = (r + k * (r - ((q shr 16) and 0xFF))).roundToInt().coerceIn(0, 255)
                    g = (g + k * (g - ((q shr 8) and 0xFF))).roundToInt().coerceIn(0, 255)
                    b = (b + k * (b - (q and 0xFF))).roundToInt().coerceIn(0, 255)
                }
                r = lut[r]; g = lut[g]; b = lut[b]
                if (vignette > 0f) {
                    val d = ((x - cx) * (x - cx) + dy) / maxD
                    val f = 1f - vignette * d * d
                    r = (r * f).toInt(); g = (g * f).toInt(); b = (b * f).toInt()
                }
                if (grain > 0) {
                    seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
                    val n = (seed % (grain + 1))
                    r = min(255, max(0, r + n)); g = min(255, max(0, g + n)); b = min(255, max(0, b + n))
                }
                row[x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            out.setPixels(row, 0, w, 0, y, w, 1)
        }
        blur?.recycle()
        return out
    }
}
