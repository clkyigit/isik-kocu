package com.clkyigit.isikkocu

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Bir özne (kişi) maskesi; koordinatlar segmentasyon görüntüsünde. */
class SubjectMask(val x: Int, val y: Int, val w: Int, val h: Int, val conf: FloatArray) {
    fun at(px: Int, py: Int): Float {
        val ix = px - x
        val iy = py - y
        if (ix < 0 || iy < 0 || ix >= w || iy >= h) return 0f
        return conf[iy * w + ix]
    }
}

/** YZ fotoğrafın kadrajını değiştirdi; sonuç orijinale oturtulamaz. */
class ReframedException : Exception("reframed")

class Segmented(val image: Bitmap, val subjects: List<SubjectMask>) {
    /** Dokunulan noktadaki özne (segmentasyon görüntüsü koordinatı). */
    fun pick(px: Int, py: Int): Int? {
        val direct = subjects.indices.maxByOrNull { subjects[it].at(px, py) }
        if (direct != null && subjects[direct].at(px, py) > 0.4f) return direct
        return subjects.indices.minByOrNull {
            val s = subjects[it]
            val cx = s.x + s.w / 2f
            val cy = s.y + s.h / 2f
            (cx - px) * (cx - px) + (cy - py) * (cy - py)
        }
    }
}

object Person {
    private val client by lazy {
        SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder()
                .enableMultipleSubjects(
                    SubjectSegmenterOptions.SubjectResultOptions.Builder().enableConfidenceMask().build()
                )
                .build()
        )
    }

    fun scaled(src: Bitmap, maxSide: Int): Bitmap {
        val m = max(src.width, src.height)
        if (m <= maxSide) return src
        val k = maxSide.toFloat() / m
        return Bitmap.createScaledBitmap(src, (src.width * k).roundToInt().coerceAtLeast(1), (src.height * k).roundToInt().coerceAtLeast(1), true)
    }

    suspend fun segment(bmp: Bitmap): Segmented {
        val res = client.process(InputImage.fromBitmap(bmp, 0)).await()
        val list = res.subjects.mapNotNull { s ->
            val buf = s.confidenceMask ?: return@mapNotNull null
            buf.rewind()
            val arr = FloatArray(s.width * s.height)
            buf.get(arr)
            SubjectMask(s.startX, s.startY, s.width, s.height, arr)
        }.filter { it.w * it.h > bmp.width * bmp.height / 200 } // çok küçükleri at
        return Segmented(bmp, list)
    }

    /** Düzenlenecek bölge (tam görüntü koordinatı): öznenin kutusu, büyüme payıyla. */
    /** Kişi tam boy mu (ayakları kadrajda, fotoğrafın yarısından uzun)? Boy değişimi için gerekli. */
    fun fullBody(seg: Segmented, idx: Int): Boolean {
        val s = seg.subjects[idx]
        val h = seg.image.height
        return s.y + s.h < h * 0.97f && s.h > h * 0.45f
    }

    fun region(seg: Segmented, idx: Int, fullW: Int, fullH: Int): Rect {
        val s = seg.subjects[idx]
        val k = fullW.toFloat() / seg.image.width
        val padX = s.w * 0.30f
        val padY = s.h * 0.22f
        val l = ((s.x - padX) * k).roundToInt().coerceIn(0, fullW - 1)
        val t = ((s.y - padY) * k).roundToInt().coerceIn(0, fullH - 1)
        val r = ((s.x + s.w + padX) * k).roundToInt().coerceIn(l + 1, fullW)
        val b = ((s.y + s.h + padY) * k).roundToInt().coerceIn(t + 1, fullH)
        return Rect(l, t, r, b)
    }

    /**
     * YZ sonucunu yalnızca kişinin (eski + yeni) maskesi içinde orijinale yerleştirir.
     * Maskenin dışındaki her piksel orijinalle birebir aynı kalır.
     */
    suspend fun composite(full: Bitmap, region: Rect, aiRegion: Bitmap, seg: Segmented, idx: Int): Bitmap {
        val rw = region.width()
        val rh = region.height()
        val ai = if (aiRegion.width != rw || aiRegion.height != rh) Bitmap.createScaledBitmap(aiRegion, rw, rh, true) else aiRegion

        // Maske ızgarası (en çok 512 px)
        val ms = min(1f, 512f / max(rw, rh))
        val mw = (rw * ms).roundToInt().coerceAtLeast(8)
        val mh = (rh * ms).roundToInt().coerceAtLeast(8)

        // 1) Orijinal kişinin maskesi bölgeye taşınır
        val sub = seg.subjects[idx]
        val segK = seg.image.width.toFloat() / full.width
        val orig = FloatArray(mw * mh)
        for (y in 0 until mh) for (x in 0 until mw) {
            val fx = region.left + (x + 0.5f) / mw * rw
            val fy = region.top + (y + 0.5f) / mh * rh
            orig[y * mw + x] = sub.at((fx * segK).toInt(), (fy * segK).toInt())
        }

        // 2) YZ sonucundaki kişi maskesi (en çok örtüşen özne)
        val aiSmall = Bitmap.createScaledBitmap(ai, mw, mh, true)
        val aiSeg = runCatching { segment(aiSmall) }.getOrNull()
        val aiMask = FloatArray(mw * mh)
        if (aiSeg != null && aiSeg.subjects.isNotEmpty()) {
            val best = aiSeg.subjects.maxBy { s ->
                var o = 0f
                for (y in s.y until s.y + s.h step 2) for (x in s.x until s.x + s.w step 2) {
                    if (x < mw && y < mh) o += min(orig[y * mw + x], s.at(x, y))
                }
                o
            }
            for (y in 0 until mh) for (x in 0 until mw) aiMask[y * mw + x] = best.at(x, y)
        }

        // 2b) Kadraj kontrolü: YZ fotoğrafı yeniden kadrajladıysa (yakınlaştırma/uzaklaştırma,
        // görünmeyen vücut eklemek) kişi maskeleri örtüşmez -> sonucu kullanma
        if (aiSeg != null) {
            var inter = 0; var uni = 0
            for (i in 0 until mw * mh) {
                val a = orig[i] > 0.4f
                val b = aiMask[i] > 0.4f
                if (a && b) inter++
                if (a || b) uni++
            }
            if (uni == 0 || inter.toFloat() / uni < 0.5f) {
                if (ai !== aiRegion) ai.recycle()
                aiSmall.recycle()
                throw ReframedException()
            }
        }

        // 3) Birleşim (yeni kişi yalnızca eskisinin yakınında) -> genişlet -> yumuşat
        val origBin = FloatArray(mw * mh) { if (orig[it] > 0.4f) 1f else 0f }
        val near = dilate(origBin, mw, mh, max(4, (max(mw, mh) * 0.10f).roundToInt()))
        val bin = FloatArray(mw * mh) { if (origBin[it] > 0f || (aiMask[it] > 0.4f && near[it] > 0f)) 1f else 0f }
        val r = max(3, (max(mw, mh) * 0.03f).roundToInt())
        val dil = dilate(bin, mw, mh, r)
        val alpha = blur(blur(dil, mw, mh, r), mw, mh, r / 2 + 1)

        // 4) Tam çözünürlükte karıştır
        val out = full.copy(Bitmap.Config.ARGB_8888, true)
        val rowO = IntArray(rw)
        val rowA = IntArray(rw)
        for (y in 0 until rh) {
            out.getPixels(rowO, 0, rw, region.left, region.top + y, rw, 1)
            ai.getPixels(rowA, 0, rw, 0, y, rw, 1)
            val gy = ((y + 0.5f) / rh * mh - 0.5f).coerceIn(0f, (mh - 1).toFloat())
            val y0 = gy.toInt()
            val y1 = min(y0 + 1, mh - 1)
            val fy = gy - y0
            for (x in 0 until rw) {
                val gx = ((x + 0.5f) / rw * mw - 0.5f).coerceIn(0f, (mw - 1).toFloat())
                val x0 = gx.toInt()
                val x1 = min(x0 + 1, mw - 1)
                val fx = gx - x0
                val a = (alpha[y0 * mw + x0] * (1 - fx) + alpha[y0 * mw + x1] * fx) * (1 - fy) +
                    (alpha[y1 * mw + x0] * (1 - fx) + alpha[y1 * mw + x1] * fx) * fy
                if (a <= 0.002f) continue
                rowO[x] = mix(rowO[x], rowA[x], a.coerceAtMost(1f))
            }
            out.setPixels(rowO, 0, rw, region.left, region.top + y, rw, 1)
        }
        if (ai !== aiRegion) ai.recycle()
        aiSmall.recycle()
        return out
    }

    private fun mix(o: Int, a: Int, t: Float): Int {
        val f = (t * 256).toInt().coerceIn(0, 256)
        val g = 256 - f
        val r = (((o shr 16) and 0xFF) * g + ((a shr 16) and 0xFF) * f) shr 8
        val gg = (((o shr 8) and 0xFF) * g + ((a shr 8) and 0xFF) * f) shr 8
        val b = ((o and 0xFF) * g + (a and 0xFF) * f) shr 8
        return (0xFF shl 24) or (r shl 16) or (gg shl 8) or b
    }

    private fun dilate(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var m = 0f
            for (k in max(0, x - r)..min(w - 1, x + r)) { val v = src[y * w + k]; if (v > m) { m = v; if (m >= 1f) break } }
            tmp[y * w + x] = m
        }
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var m = 0f
            for (k in max(0, y - r)..min(h - 1, y + r)) { val v = tmp[k * w + x]; if (v > m) { m = v; if (m >= 1f) break } }
            out[y * w + x] = m
        }
        return out
    }

    private fun blur(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(w * h)
        for (y in 0 until h) {
            var sum = 0f
            for (k in -r..r) sum += src[y * w + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[y * w + x] = sum / (2 * r + 1)
                sum += src[y * w + (x + r + 1).coerceIn(0, w - 1)] - src[y * w + (x - r).coerceIn(0, w - 1)]
            }
        }
        val out = FloatArray(w * h)
        for (x in 0 until w) {
            var sum = 0f
            for (k in -r..r) sum += tmp[k.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum / (2 * r + 1)
                sum += tmp[(y + r + 1).coerceIn(0, h - 1) * w + x] - tmp[(y - r).coerceIn(0, h - 1) * w + x]
            }
        }
        return out
    }
}
