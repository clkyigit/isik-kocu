package com.clkyigit.isikkocu

import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Yüz bilgisi. Koordinatlar dik (upright) ve aynalanmamış görüntüye göre, 0..1 arası. */
data class FaceInfo(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cx: Float,
    val cy: Float,
    val widthFrac: Float,   // yüz genişliği / görüntünün kısa kenarı
    val pitch: Float,       // + : yüz yukarı bakıyor
    val yaw: Float,
    val roll: Float,
    val luma: Float,
    val leftLuma: Float,    // görüntünün sol yarısı (kişinin SAĞ yanağı)
    val rightLuma: Float,
    val topLuma: Float,
    val bottomLuma: Float,
    val eyesOpen: Float?,
    val smile: Float?
)

/** Şablon kırpmasının içi: arka plan beyazlığı ve ürünün kapladığı alan. */
data class CropStats(
    val whiteFrac: Float,   // kenar şeridindeki neredeyse-beyaz piksel oranı
    val bgStd: Float,       // kenar şeridindeki parlaklık sapması (gölge/desen)
    val fill: Float,        // ürünün uzun kenarı / kadraj kenarı
    val box: NRect?         // ürün kutusu (kırpma koordinatlarında)
)

/** Manzara: ufuk çizgisi ve gökyüzü/zemin parlaklığı. */
data class LandStats(
    val horizonY: Float?,   // 0..1, bulunamadıysa null
    val skyMean: Float,
    val groundMean: Float,
    val skyClip: Float      // gökyüzündeki yanık piksel oranı
)

data class FrameStats(
    val meanLuma: Float,
    val highClipPct: Float,
    val lowClipPct: Float,
    val grid: List<Float>,
    val warmth: Float,
    val backgroundLuma: Float,
    val faces: List<FaceInfo>,
    val imageW: Int,
    val imageH: Int,
    val crop: CropStats? = null,
    val land: LandStats? = null
) {
    val face: FaceInfo? get() = faces.maxByOrNull { it.widthFrac }

    /** Yüzleri şablon kırpmasının koordinatlarına taşır. */
    fun inCrop(c: NRect): FrameStats {
        val cwPx = c.w * imageW
        val chPx = c.h * imageH
        val short = min(cwPx, chPx)
        return copy(
            faces = faces.map { f ->
                val l = (f.left - c.l) / c.w
                val t = (f.top - c.t) / c.h
                val r = (f.right - c.l) / c.w
                val b = (f.bottom - c.t) / c.h
                f.copy(
                    left = l, top = t, right = r, bottom = b,
                    cx = (l + r) / 2f, cy = (t + b) / 2f,
                    widthFrac = (f.right - f.left) * imageW / short
                )
            },
            imageW = cwPx.toInt(),
            imageH = chPx.toInt()
        )
    }
}

class FrameAnalyzer(
    private val detectFaces: Boolean,
    classify: Boolean,
    private val landscape: Boolean,
    private val onResult: (FrameStats) -> Unit
) : ImageAnalysis.Analyzer {

    /** Şablon seçiliyse en-boy oranı (arayüz tarafından ayarlanır). */
    @Volatile
    var cropAspect: Pair<Int, Int>? = null

    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(
                if (classify) FaceDetectorOptions.CLASSIFICATION_MODE_ALL
                else FaceDetectorOptions.CLASSIFICATION_MODE_NONE
            )
            .setMinFaceSize(if (classify) 0.05f else 0.12f)
            .build()
    )

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(proxy: ImageProxy) {
        val media = proxy.image
        if (media == null) { proxy.close(); return }

        val sampler = LumaSampler(proxy)
        var base = sampler.baseStats(landscape)
        cropAspect?.let { (aw, ah) -> base = base.copy(crop = sampler.cropStats(aw, ah)) }

        if (!detectFaces) {
            onResult(base)
            proxy.close()
            return
        }

        val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
        val b = base
        detector.process(input).addOnCompleteListener { task ->
            try {
                val faces = if (task.isSuccessful) task.result.take(12) else emptyList()
                onResult(if (faces.isEmpty()) b else sampler.withFaces(b, faces))
            } finally {
                proxy.close()
            }
        }
    }

    fun close() = detector.close()
}

/** YUV_420_888 karesini dik görüntü koordinatlarında örnekler (döndürme maliyeti olmadan). */
class LumaSampler(proxy: ImageProxy) {
    private val w = proxy.width
    private val h = proxy.height
    private val rot = proxy.imageInfo.rotationDegrees

    private val yBuf = proxy.planes[0].buffer
    private val yRow = proxy.planes[0].rowStride
    private val yPix = proxy.planes[0].pixelStride
    private val uBuf = proxy.planes[1].buffer
    private val uRow = proxy.planes[1].rowStride
    private val uPix = proxy.planes[1].pixelStride
    private val vBuf = proxy.planes[2].buffer
    private val vRow = proxy.planes[2].rowStride
    private val vPix = proxy.planes[2].pixelStride

    private val uw = if (rot == 90 || rot == 270) h else w
    private val uh = if (rot == 90 || rot == 270) w else h
    private val step = max(2, max(uw, uh) / 140)

    private fun rx(ux: Int, uy: Int) = when (rot) { 90 -> uy; 180 -> w - 1 - ux; 270 -> w - 1 - uy; else -> ux }
    private fun ry(ux: Int, uy: Int) = when (rot) { 90 -> h - 1 - ux; 180 -> h - 1 - uy; 270 -> ux; else -> uy }

    private fun luma(ux: Int, uy: Int): Int =
        yBuf.get(ry(ux, uy) * yRow + rx(ux, uy) * yPix).toInt() and 0xFF

    private fun chromaU(ux: Int, uy: Int): Int =
        uBuf.get((ry(ux, uy) / 2) * uRow + (rx(ux, uy) / 2) * uPix).toInt() and 0xFF

    private fun chromaV(ux: Int, uy: Int): Int =
        vBuf.get((ry(ux, uy) / 2) * vRow + (rx(ux, uy) / 2) * vPix).toInt() and 0xFF

    fun baseStats(landscape: Boolean = false): FrameStats {
        var sum = 0L; var n = 0; var hi = 0; var lo = 0
        val gSum = LongArray(9); val gN = IntArray(9)
        var wSum = 0L; var wN = 0
        val bands = 24
        val bSum = LongArray(bands); val bN = IntArray(bands); val bHi = IntArray(bands)

        var uy = step / 2
        while (uy < uh) {
            var ux = step / 2
            val bi = uy * bands / uh
            while (ux < uw) {
                val l = luma(ux, uy)
                sum += l; n++
                if (l >= 245) hi++
                if (l <= 12) lo++
                val gi = (uy * 3 / uh) * 3 + (ux * 3 / uw)
                gSum[gi] += l.toLong(); gN[gi]++
                if (((ux / step) + (uy / step)) % 2 == 0) {
                    wSum += (chromaV(ux, uy) - 128) - (chromaU(ux, uy) - 128); wN++
                }
                if (landscape) {
                    bSum[bi] += l.toLong(); bN[bi]++
                    if (l >= 245) bHi[bi]++
                }
                ux += step
            }
            uy += step
        }
        val total = max(n, 1).toFloat()
        val mean = sum / total

        var land: LandStats? = null
        if (landscape) {
            val rowMean = FloatArray(bands) { if (bN[it] > 0) bSum[it].toFloat() / bN[it] else 0f }
            var bestK = -1; var bestDiff = 0f
            for (k in 4..20) {
                val top = rowMean.copyOfRange(0, k).average().toFloat()
                val bot = rowMean.copyOfRange(k, bands).average().toFloat()
                if (top - bot > bestDiff) { bestDiff = top - bot; bestK = k }
            }
            val k = if (bestK > 0 && bestDiff > 20f) bestK else bands * 2 / 5
            var skyHi = 0; var skyN = 0
            for (i in 0 until k) { skyHi += bHi[i]; skyN += bN[i] }
            land = LandStats(
                horizonY = if (bestK > 0 && bestDiff > 20f) bestK.toFloat() / bands else null,
                skyMean = rowMean.copyOfRange(0, k).average().toFloat(),
                groundMean = rowMean.copyOfRange(k, bands).average().toFloat(),
                skyClip = if (skyN > 0) skyHi.toFloat() / skyN else 0f
            )
        }

        return FrameStats(
            meanLuma = mean,
            highClipPct = hi / total,
            lowClipPct = lo / total,
            grid = List(9) { if (gN[it] > 0) gSum[it].toFloat() / gN[it] else 0f },
            warmth = wSum.toFloat() / max(wN, 1),
            backgroundLuma = mean,
            faces = emptyList(),
            imageW = uw,
            imageH = uh,
            land = land
        )
    }

    /** Şablon kırpmasının içinde: kenar şeridi beyaz mı, ürün ne kadar yer kaplıyor. */
    fun cropStats(aw: Int, ah: Int): CropStats {
        val c = centerCrop(uw, uh, aw, ah)
        val x0 = (c.l * uw).toInt(); val x1 = (c.r * uw).toInt().coerceAtMost(uw)
        val y0 = (c.t * uh).toInt(); val y1 = (c.b * uh).toInt().coerceAtMost(uh)
        val cw = max(1, x1 - x0); val ch = max(1, y1 - y0)
        val st = max(2, max(cw, ch) / 120)
        val band = max(st, (min(cw, ch) * 0.03f).toInt())
        val cols = IntArray(cw / st + 2); val rows = IntArray(ch / st + 2)
        var bgN = 0; var white = 0; var s1 = 0.0; var s2 = 0.0

        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val l = luma(x, y)
                val du = abs(chromaU(x, y) - 128)
                val dv = abs(chromaV(x, y) - 128)
                if (x - x0 < band || x1 - x <= band || y - y0 < band || y1 - y <= band) {
                    bgN++; s1 += l; s2 += l.toDouble() * l
                    if (l >= 235 && du < 10 && dv < 10) white++
                }
                if (l < 222 || du > 14 || dv > 14) {
                    cols[(x - x0) / st]++; rows[(y - y0) / st]++
                }
                x += st
            }
            y += st
        }
        val meanBg = if (bgN > 0) s1 / bgN else 0.0
        val std = if (bgN > 0) sqrt(max(0.0, s2 / bgN - meanBg * meanBg)) else 0.0

        val c0 = cols.indexOfFirst { it >= 2 }; val c1 = cols.indexOfLast { it >= 2 }
        val r0 = rows.indexOfFirst { it >= 2 }; val r1 = rows.indexOfLast { it >= 2 }
        val box = if (c0 >= 0 && r0 >= 0) NRect(
            (c0 * st).toFloat() / cw, (r0 * st).toFloat() / ch,
            ((c1 + 1) * st).toFloat().coerceAtMost(cw.toFloat()) / cw,
            ((r1 + 1) * st).toFloat().coerceAtMost(ch.toFloat()) / ch
        ) else null

        return CropStats(
            whiteFrac = if (bgN > 0) white.toFloat() / bgN else 0f,
            bgStd = std.toFloat(),
            fill = box?.let { max(it.w, it.h) } ?: 0f,
            box = box
        )
    }

    private class Box(val l: Int, val t: Int, val r: Int, val b: Int)

    fun withFaces(base: FrameStats, faces: List<Face>): FrameStats {
        val boxes = ArrayList<Box>()
        val infos = faces.map { face ->
            val bb = face.boundingBox
            val left = bb.left.coerceIn(0, uw - 1)
            val top = bb.top.coerceIn(0, uh - 1)
            val right = bb.right.coerceIn(left + 1, uw)
            val bottom = bb.bottom.coerceIn(top + 1, uh)
            boxes += Box(left, top, right, bottom)
            val fw = right - left
            val fh = bottom - top

            val il = left + (fw * 0.15f).toInt()
            val ir = max(il + 1, right - (fw * 0.15f).toInt())
            val itop = top + (fh * 0.25f).toInt()
            val ib = max(itop + 1, bottom - (fh * 0.10f).toInt())
            val midX = (il + ir) / 2
            val midY = (itop + ib) / 2
            val fs = max(1, min(ir - il, ib - itop) / 24)

            var lS = 0L; var lN = 0; var rS = 0L; var rN = 0
            var tS = 0L; var tN = 0; var bS = 0L; var bN = 0
            var y = itop
            while (y < ib) {
                var x = il
                while (x < ir) {
                    val l = luma(x, y)
                    if (x < midX) { lS += l; lN++ } else { rS += l; rN++ }
                    if (y < midY) { tS += l; tN++ } else { bS += l; bN++ }
                    x += fs
                }
                y += fs
            }
            fun avg(s: Long, n: Int) = if (n > 0) s.toFloat() / n else 0f
            val leftL = avg(lS, lN)
            val rightL = avg(rS, rN)

            val eyes = face.leftEyeOpenProbability?.let { l ->
                face.rightEyeOpenProbability?.let { r -> min(l, r) } ?: l
            } ?: face.rightEyeOpenProbability

            FaceInfo(
                left = left.toFloat() / uw,
                top = top.toFloat() / uh,
                right = right.toFloat() / uw,
                bottom = bottom.toFloat() / uh,
                cx = (left + right) / 2f / uw,
                cy = (top + bottom) / 2f / uh,
                widthFrac = fw.toFloat() / min(uw, uh),
                pitch = face.headEulerAngleX,
                yaw = face.headEulerAngleY,
                roll = face.headEulerAngleZ,
                luma = (leftL + rightL) / 2f,
                leftLuma = leftL,
                rightLuma = rightL,
                topLuma = avg(tS, tN),
                bottomLuma = avg(bS, bN),
                eyesOpen = eyes,
                smile = face.smilingProbability
            )
        }

        var bgSum = 0L; var bgN = 0
        var uy = step / 2
        while (uy < uh) {
            var ux = step / 2
            while (ux < uw) {
                if (boxes.none { ux >= it.l && ux < it.r && uy >= it.t && uy < it.b }) {
                    bgSum += luma(ux, uy); bgN++
                }
                ux += step
            }
            uy += step
        }

        return base.copy(
            backgroundLuma = if (bgN > 0) bgSum.toFloat() / bgN else base.meanLuma,
            faces = infos
        )
    }
}
