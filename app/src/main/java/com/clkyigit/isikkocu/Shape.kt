package com.clkyigit.isikkocu

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pro: vücut şekillendirme.
 * width: -1 (ince) … +1 (dolgun) — merkez sütun etrafında yatay sıkıştırma/genişletme, kenarlar sabit.
 * height: -1 (kısa) … +1 (uzun) — çizginin altındaki bölgeyi (bacaklar) dikeyde uzatır/kısaltır.
 */
data class ShapeParams(
    val width: Float = 0f,
    val height: Float = 0f,
    val centerX: Float = 0.5f,
    val lineY: Float = 0.5f
) {
    val isZero get() = width == 0f && height == 0f
}

object Shape {
    fun apply(src: Bitmap, p: ShapeParams): Bitmap {
        var b = src
        if (p.width != 0f) {
            val o = warpWidth(b, p.width, p.centerX)
            if (b !== src) b.recycle()
            b = o
        }
        if (p.height != 0f) {
            val o = warpHeight(b, p.height, p.lineY)
            if (b !== src) b.recycle()
            b = o
        }
        return b
    }

    private fun lerp(a: Int, b: Int, f: Int): Int {
        if (f == 0 || a == b) return a
        val g = 256 - f
        val aa = (((a ushr 24) and 0xFF) * g + ((b ushr 24) and 0xFF) * f) shr 8
        val r = (((a shr 16) and 0xFF) * g + ((b shr 16) and 0xFF) * f) shr 8
        val gg = (((a shr 8) and 0xFF) * g + ((b shr 8) and 0xFF) * f) shr 8
        val bb = ((a and 0xFF) * g + (b and 0xFF) * f) shr 8
        return (aa shl 24) or (r shl 16) or (gg shl 8) or bb
    }

    private fun warpWidth(src: Bitmap, v: Float, centerX: Float): Bitmap {
        val w = src.width
        val h = src.height
        val k = -v.coerceIn(-1f, 1f) * 0.12f // + : ortası sıkışır (ince)
        val cx = (centerX.coerceIn(0.1f, 0.9f) * (w - 1))
        val x0 = IntArray(w)
        val fr = IntArray(w)
        for (x in 0 until w) {
            val half = if (x < cx) cx else (w - 1 - cx)
            val sx = if (half < 1f) x.toFloat() else {
                val t = (x - cx) / half
                cx + t * (1f + k * (1f - t * t)) * half
            }
            val c = sx.coerceIn(0f, (w - 1).toFloat())
            val i = min(c.toInt(), w - 2).coerceAtLeast(0)
            x0[x] = i
            fr[x] = ((c - i) * 256f).roundToInt().coerceIn(0, 256)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val row = IntArray(w)
        val dst = IntArray(w)
        for (y in 0 until h) {
            src.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val i = x0[x]
                dst[x] = lerp(row[i], row[min(i + 1, w - 1)], fr[x])
            }
            out.setPixels(dst, 0, w, 0, y, w, 1)
        }
        return out
    }

    private fun warpHeight(src: Bitmap, v: Float, lineY: Float): Bitmap {
        val w = src.width
        val h = src.height
        val s = 1f + v.coerceIn(-1f, 1f) * 0.18f // bölgenin ölçeği
        val y0 = lineY.coerceIn(0.2f, 0.9f) * h
        val ramp = min(0.12f * h, h - y0).coerceAtLeast(1f)
        val dRamp = y0 + ramp * (1f + s) / 2f // rampanın bittiği hedef satır
        fun forward(ys: Float): Float = when {
            ys <= y0 -> ys
            ys <= y0 + ramp -> { val u = ys - y0; y0 + u + (s - 1f) * u * u / (2f * ramp) }
            else -> dRamp + (ys - y0 - ramp) * s
        }
        fun inverse(yd: Float): Float = when {
            yd <= y0 -> yd
            yd <= dRamp -> {
                val d = yd - y0
                val a = (s - 1f) / (2f * ramp)
                if (kotlin.math.abs(a) < 1e-6f) y0 + d
                else y0 + (-1f + sqrt(max(0f, 1f + 4f * a * d))) / (2f * a)
            }
            else -> y0 + ramp + (yd - dRamp) / s
        }
        val newH = forward(h.toFloat()).roundToInt().coerceIn(h / 2, h * 2)
        val out = Bitmap.createBitmap(w, newH, Bitmap.Config.ARGB_8888)
        val a = IntArray(w)
        val b = IntArray(w)
        val dst = IntArray(w)
        var la = -1
        var lb = -1
        for (y in 0 until newH) {
            val sy = inverse(y + 0.5f) - 0.5f
            val c = sy.coerceIn(0f, (h - 1).toFloat())
            val i = min(c.toInt(), h - 1)
            val j = min(i + 1, h - 1)
            val f = ((c - i) * 256f).roundToInt().coerceIn(0, 256)
            if (la != i) { src.getPixels(a, 0, w, 0, i, w, 1); la = i }
            if (lb != j) { src.getPixels(b, 0, w, 0, j, w, 1); lb = j }
            for (x in 0 until w) dst[x] = lerp(a[x], b[x], f)
            out.setPixels(dst, 0, w, 0, y, w, 1)
        }
        return out
    }
}
