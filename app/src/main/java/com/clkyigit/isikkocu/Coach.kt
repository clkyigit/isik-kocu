package com.clkyigit.isikkocu

import android.content.Context
import androidx.annotation.StringRes
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class CoachMode(
    @StringRes val title: Int,
    val frontCamera: Boolean,
    val needsFace: Boolean,
    val classify: Boolean = false
) {
    PORTRE(R.string.tab_portrait, true, true),
    GORUSME(R.string.tab_call, true, true),
    URUN(R.string.tab_product, false, false),
    KISI(R.string.tab_person, false, true),       // arka kamerayla başkasını çekmek
    GRUP(R.string.tab_group, false, true, classify = true)
}

/** roll: telefonun yana yatması (°). fromVertical: 0 = dik, +90 = ekran yukarı yatay. */
data class Tilt(val roll: Float = 0f, val fromVertical: Float = 0f)

data class Tip(
    val id: String,
    @StringRes val res: Int,
    val weight: Int,
    @StringRes val argRes: Int? = null
)

fun Tip.text(ctx: Context): String =
    if (argRes != null) ctx.getString(res, ctx.getString(argRes)) else ctx.getString(res)

data class Guidance(val score: Int, val tips: List<Tip>) {
    val ready: Boolean get() = score >= 85 && tips.none { it.weight >= 20 }
}

/** Yüzün oturması gereken hedef bölge: merkez (0..1) ve yüz genişliği (kısa kenara oranla). */
data class TargetZone(val cx: Float, val cy: Float, val widthShort: Float)

/** Kişi sekmesinde çekim mesafesi: yüz büyüklüğü ve konumu buna göre değerlendirilir. */
enum class Framing(
    @StringRes val label: Int,
    val minW: Float, val maxW: Float,   // yüz genişliği / kısa kenar
    val minY: Float, val maxY: Float,   // yüz merkezinin dikey konumu
    val zone: TargetZone
) {
    YAKIN(R.string.frame_close, 0.25f, 0.62f, 0.32f, 0.55f, TargetZone(0.5f, 0.435f, 0.42f)),
    ORTA(R.string.frame_mid, 0.12f, 0.27f, 0.20f, 0.38f, TargetZone(0.5f, 0.29f, 0.19f)),
    UZAK(R.string.frame_far, 0.05f, 0.13f, 0.10f, 0.28f, TargetZone(0.5f, 0.19f, 0.09f))
}

object Coach {

    private val regions = listOf(
        R.string.reg_0, R.string.reg_1, R.string.reg_2,
        R.string.reg_3, R.string.reg_4, R.string.reg_5,
        R.string.reg_6, R.string.reg_7, R.string.reg_8
    )

    /** Konum/mesafe önerilerinin id'leri (hedef çerçeve rengi için). */
    val placementIds = setOf("far", "near", "posL", "posR", "posLow", "posHigh")

    fun target(mode: CoachMode, framing: Framing = Framing.YAKIN): TargetZone? = when (mode) {
        CoachMode.KISI -> framing.zone
        CoachMode.PORTRE -> TargetZone(0.5f, 0.435f, 0.42f)
        CoachMode.GORUSME -> TargetZone(0.5f, 0.39f, 0.30f)
        else -> null
    }

    fun evaluate(mode: CoachMode, s: FrameStats, tilt: Tilt, framing: Framing = Framing.YAKIN): Guidance {
        val tips = mutableListOf<Tip>()
        when (mode) {
            CoachMode.PORTRE -> faceRules(s, tilt, tips, video = false, back = false)
            CoachMode.GORUSME -> faceRules(s, tilt, tips, video = true, back = false)
            CoachMode.KISI -> faceRules(s, tilt, tips, video = false, back = true, framing = framing)
            CoachMode.GRUP -> groupRules(s, tilt, tips)
            CoachMode.URUN -> productRules(s, tilt, tips)
        }
        val score = (100 - tips.sumOf { it.weight }).coerceIn(0, 100)
        return Guidance(score, tips.sortedByDescending { it.weight })
    }

    private fun r(back: Boolean, front: Int, backRes: Int) = if (back) backRes else front

    // ---------- Portre, görüntülü görüşme ve arka kamera kişi ----------

    private fun faceRules(
        s: FrameStats, tilt: Tilt, tips: MutableList<Tip>,
        video: Boolean, back: Boolean, framing: Framing = Framing.YAKIN
    ) {
        val f = s.face
        if (f == null) {
            tips += Tip("noface", r(back, R.string.noface, R.string.noface_back), 100)
            return
        }

        // Mesafe (yüz genişliği / görüntünün kısa kenarı)
        val (minW, maxW) = when {
            video -> 0.18f to 0.45f
            back -> framing.minW to framing.maxW
            else -> 0.25f to 0.62f
        }
        if (f.widthFrac < minW) tips += Tip("far", r(back, R.string.far, R.string.far_back), 15)
        else if (f.widthFrac > maxW) tips += Tip("near", r(back, R.string.near, R.string.near_back), 15)

        // Yatay konum (ekrana göre). Ön kamerada önizleme aynalı.
        val screenCx = if (back) f.cx else 1f - f.cx
        if (screenCx < 0.38f) tips += Tip("posL", r(back, R.string.posL, R.string.posL_back), 10)
        else if (screenCx > 0.62f) tips += Tip("posR", r(back, R.string.posR, R.string.posR_back), 10)

        // Dikey konum
        val (minY, maxY) = when {
            video -> 0.30f to 0.48f
            back -> framing.minY to framing.maxY
            else -> 0.32f to 0.55f
        }
        if (f.cy > maxY) tips += Tip("posLow", r(back, R.string.posLow, R.string.posLow_back), 10)
        else if (f.cy < minY) tips += Tip("posHigh", r(back, R.string.posHigh, R.string.posHigh_back), 10)

        // Kamera açısı: ön kamerada alttan çekimde ekran yukarı bakar (+), arka kamerada tersi
        val lowAngle = if (back) -tilt.fromVertical else tilt.fromVertical
        val belowLimit = if (video) 15f else 20f
        if (lowAngle > belowLimit) {
            tips += Tip("below", r(back, R.string.below, R.string.below_back), 20)
        } else if (lowAngle < if (video) -15f else -35f) {
            tips += Tip("above", r(back, R.string.above, R.string.above_back), 10)
        }
        if (video && abs(tilt.fromVertical) in 8f..15f) tips += Tip("upright", R.string.upright, 5)

        // Baş pozisyonu
        if (f.pitch > 15f) tips += Tip("chinUp", r(back, R.string.chinUp, R.string.chinUp_back), 10)
        else if (f.pitch < -15f) tips += Tip("chinDown", r(back, R.string.chinDown, R.string.chinDown_back), 10)
        if (abs(f.yaw) > if (video) 20f else 30f) tips += Tip("yaw", r(back, R.string.yaw, R.string.yaw_back), 10)
        if (abs(f.roll) > 12f) tips += Tip("headRoll", r(back, R.string.headRoll, R.string.headRoll_back), 5)
        if (abs(tilt.roll) > 6f) tips += Tip("phoneRoll", R.string.phoneRoll, 10)

        // Işık
        when {
            f.luma < 75f -> tips += Tip("dark", r(back, R.string.dark, R.string.dark_back), 25)
            f.luma < 100f -> tips += Tip("dim", R.string.dim, 10)
            f.luma > 205f -> tips += Tip("bright", r(back, R.string.bright, R.string.bright_back), 20)
        }
        if (s.backgroundLuma - f.luma > 45f) {
            tips += Tip("backlit", r(back, R.string.backlit, R.string.backlit_back), 25)
        }
        val hi = max(f.leftLuma, f.rightLuma)
        if (hi > 0f) {
            val ratio = abs(f.leftLuma - f.rightLuma) / hi
            val limit = if (video) 0.22f else 0.35f
            if (ratio > limit) {
                // Aynalanmamış görüntüde sol yarı = kişinin SAĞ yanağı (iki kamerada da)
                val darkSide = if (f.leftLuma < f.rightLuma) R.string.side_right else R.string.side_left
                tips += Tip("side_$darkSide", r(back, R.string.side, R.string.side_back), 15, darkSide)
            }
        }
        if (s.highClipPct > 0.08f) tips += Tip("clip", R.string.clip, 10)
        colorRules(s, tips)
    }

    // ---------- Grup ----------

    private fun groupRules(s: FrameStats, tilt: Tilt, tips: MutableList<Tip>) {
        val faces = s.faces
        if (faces.isEmpty()) {
            tips += Tip("g_none", R.string.g_none, 100)
            return
        }
        val m = 0.02f
        if (faces.any { it.left < m || it.right > 1 - m || it.top < m || it.bottom > 1 - m }) {
            tips += Tip("g_edge", R.string.g_edge, 20)
        }
        if (faces.minOf { it.widthFrac } < 0.07f) tips += Tip("far", R.string.far_back, 10)
        if (faces.any { (it.eyesOpen ?: 1f) < 0.4f }) tips += Tip("g_eyes", R.string.g_eyes, 25)
        if (faces.any { (it.smile ?: 1f) < 0.3f }) tips += Tip("g_smile", R.string.g_smile, 10)

        val minL = faces.minOf { it.luma }
        val maxL = faces.maxOf { it.luma }
        if (minL < 75f) tips += Tip("g_dark", R.string.g_dark, 20)
        else if (maxL - minL > 60f) tips += Tip("g_uneven", R.string.g_uneven, 15)
        val avg = faces.map { it.luma }.average().toFloat()
        if (s.backgroundLuma - avg > 45f) tips += Tip("backlit", R.string.backlit_back, 25)

        val gcx = (faces.minOf { it.left } + faces.maxOf { it.right }) / 2f
        if (gcx < 0.4f) tips += Tip("g_left", R.string.g_left, 10)
        else if (gcx > 0.6f) tips += Tip("g_right", R.string.g_right, 10)

        if (-tilt.fromVertical > 20f) tips += Tip("below", R.string.below_back, 15)
        if (abs(tilt.roll) > 3f) tips += Tip("phoneRoll", R.string.phoneRoll, 10)
        colorRules(s, tips)
    }

    // ---------- Ürün ----------

    private fun productRules(s: FrameStats, tilt: Tilt, tips: MutableList<Tip>) {
        when {
            s.meanLuma < 90f -> tips += Tip("dark", R.string.p_dark, 25)
            s.meanLuma > 195f -> tips += Tip("bright", R.string.p_bright, 15)
        }
        if (s.highClipPct > 0.05f) tips += Tip("clip", R.string.p_clip, 15)
        if (s.lowClipPct > 0.12f) tips += Tip("shadow", R.string.p_shadow, 10)

        // Ürün genelde ortada; ışık dağılımına kenar hücrelerden bakılır
        val edge = s.grid.withIndex().filter { it.index != 4 }
        val darkest = edge.minBy { it.value }
        val brightest = edge.maxBy { it.value }
        if (brightest.value - darkest.value > 55f) {
            tips += Tip("uneven_${darkest.index}", R.string.p_uneven, 15, regions[darkest.index])
        }

        if (tilt.fromVertical < 70f) {
            if (abs(tilt.roll) > 3f) tips += Tip("roll", R.string.p_roll, 10)
        } else if (tilt.fromVertical < 87f) {
            tips += Tip("flat", R.string.p_flat, 10)
        }
        colorRules(s, tips)
    }

    private fun colorRules(s: FrameStats, tips: MutableList<Tip>) {
        if (s.warmth > 15f) tips += Tip("warm", R.string.warm, 5)
        else if (s.warmth < -12f) tips += Tip("cold", R.string.cold, 5)
    }
}

/**
 * Önerilerin kareden kareye zıplamasını engeller:
 * bir öneri ancak [showAfterMs] boyunca sürerse görünür,
 * kaybolması için de [hideAfterMs] boyunca hiç görülmemesi gerekir.
 * Skor da yavaş yumuşatılır ve 5'in katlarına yuvarlanır.
 */
class TipStabilizer(
    private val showAfterMs: Long = 1200,
    private val hideAfterMs: Long = 2000
) {
    private class Track(var tip: Tip, var firstSeen: Long, var lastSeen: Long, var shown: Boolean)

    private val tracks = HashMap<String, Track>()
    private var ema = -1f

    fun push(g: Guidance, now: Long = android.os.SystemClock.elapsedRealtime()): Guidance {
        for (t in g.tips) {
            val tr = tracks[t.id]
            when {
                tr == null -> tracks[t.id] = Track(t, now, now, false)
                now - tr.lastSeen > 500 && !tr.shown -> { tr.tip = t; tr.firstSeen = now; tr.lastSeen = now }
                else -> { tr.tip = t; tr.lastSeen = now }
            }
        }
        for (tr in tracks.values) {
            if (!tr.shown && tr.lastSeen == now && now - tr.firstSeen >= showAfterMs) tr.shown = true
        }
        tracks.entries.removeAll { now - it.value.lastSeen > hideAfterMs }

        val stable = tracks.values.filter { it.shown }.map { it.tip }
            .sortedWith(compareByDescending<Tip> { it.weight }.thenBy { it.id })

        ema = if (ema < 0f) g.score.toFloat() else ema * 0.92f + g.score * 0.08f
        return Guidance(((ema / 5f).roundToInt() * 5).coerceIn(0, 100), stable)
    }
}

data class CheckResult(val score: Int, val tips: List<Tip>)

fun summarize(samples: List<Guidance>): CheckResult {
    if (samples.isEmpty()) return CheckResult(0, listOf(Tip("none", R.string.check_none, 0)))
    val avg = samples.map { it.score }.average().roundToInt()
    val tips = samples.flatMap { it.tips }
        .groupBy { it.id }
        .filter { it.value.size >= samples.size * 0.4 }
        .map { it.value.last() }
        .sortedByDescending { it.weight }
        .take(4)
    return CheckResult(avg, tips)
}
