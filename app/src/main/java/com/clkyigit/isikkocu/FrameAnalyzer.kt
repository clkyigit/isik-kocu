package com.clkyigit.isikkocu

import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlin.math.max
import kotlin.math.min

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
    val eyesOpen: Float?,   // 0..1, sadece grup modunda
    val smile: Float?
)

data class FrameStats(
    val meanLuma: Float,        // 0..255
    val highClipPct: Float,     // yanık piksel oranı
    val lowClipPct: Float,      // simsiyah piksel oranı
    val grid: List<Float>,      // 3x3 parlaklık, satır satır, dik görüntüye göre
    val warmth: Float,          // + sarı/turuncu, - mavi
    val backgroundLuma: Float,  // yüzler dışındaki alanın parlaklığı
    val faces: List<FaceInfo>,
    val imageW: Int,            // dik görüntü boyutu
    val imageH: Int
) {
    /** En büyük yüz */
    val face: FaceInfo? get() = faces.maxByOrNull { it.widthFrac }
}

class FrameAnalyzer(
    private val detectFaces: Boolean,
    classify: Boolean,
    private val onResult: (FrameStats) -> Unit
) : ImageAnalysis.Analyzer {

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
        val base = sampler.baseStats()

        if (!detectFaces) {
            onResult(base)
            proxy.close()
            return
        }

        val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
        detector.process(input).addOnCompleteListener { task ->
            try {
                val faces = if (task.isSuccessful) task.result.take(12) else emptyList()
                onResult(if (faces.isEmpty()) base else sampler.withFaces(base, faces))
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

    // Dik koordinat -> ham tampon koordinatı
    private fun rx(ux: Int, uy: Int) = when (rot) { 90 -> uy; 180 -> w - 1 - ux; 270 -> w - 1 - uy; else -> ux }
    private fun ry(ux: Int, uy: Int) = when (rot) { 90 -> h - 1 - ux; 180 -> h - 1 - uy; 270 -> ux; else -> uy }

    private fun luma(ux: Int, uy: Int): Int =
        yBuf.get(ry(ux, uy) * yRow + rx(ux, uy) * yPix).toInt() and 0xFF

    private fun warmthAt(ux: Int, uy: Int): Int {
        val x = rx(ux, uy) / 2
        val y = ry(ux, uy) / 2
        val u = uBuf.get(y * uRow + x * uPix).toInt() and 0xFF
        val v = vBuf.get(y * vRow + x * vPix).toInt() and 0xFF
        return (v - 128) - (u - 128)
    }

    fun baseStats(): FrameStats {
        var sum = 0L; var n = 0; var hi = 0; var lo = 0
        val gSum = LongArray(9); val gN = IntArray(9)
        var wSum = 0L; var wN = 0

        var uy = step / 2
        while (uy < uh) {
            var ux = step / 2
            while (ux < uw) {
                val l = luma(ux, uy)
                sum += l; n++
                if (l >= 245) hi++
                if (l <= 12) lo++
                val gi = (uy * 3 / uh) * 3 + (ux * 3 / uw)
                gSum[gi] += l.toLong(); gN[gi]++
                if (((ux / step) + (uy / step)) % 2 == 0) { wSum += warmthAt(ux, uy); wN++ }
                ux += step
            }
            uy += step
        }
        val total = max(n, 1).toFloat()
        val mean = sum / total
        return FrameStats(
            meanLuma = mean,
            highClipPct = hi / total,
            lowClipPct = lo / total,
            grid = List(9) { if (gN[it] > 0) gSum[it].toFloat() / gN[it] else 0f },
            warmth = wSum.toFloat() / max(wN, 1),
            backgroundLuma = mean,
            faces = emptyList(),
            imageW = uw,
            imageH = uh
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

            // Saç ve arka planı dışarıda bırakmak için yüzün iç bölgesi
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
