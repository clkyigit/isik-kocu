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
    val classify: Boolean = false,
    val pro: Boolean = false,
    val landscape: Boolean = false
) {
    PORTRE(R.string.tab_portrait, true, true),
    GORUSME(R.string.tab_call, true, true),
    URUN(R.string.tab_product, false, false),
    KISI(R.string.tab_person, false, true, classify = true),
    GRUP(R.string.tab_group, false, true, classify = true),
    MANZARA(R.string.tab_landscape, false, true, pro = true, landscape = true)
}

/** roll: telefonun yana yatması (°). fromVertical: 0 = dik, +90 = ekran yukarı yatay. */
data class Tilt(val roll: Float = 0f, val fromVertical: Float = 0f)

data class Tip(
    val id: String,
    @StringRes val res: Int,
    val weight: Int,
    @StringRes val argRes: Int? = null,
    val argInt: Int? = null
)

fun Tip.text(ctx: Context): String = when {
    argRes != null -> ctx.getString(res, ctx.getString(argRes))
    argInt != null -> ctx.getString(res, argInt)
    else -> ctx.getString(res)
}

data class Guidance(val score: Int, val tips: List<Tip>) {
    val ready: Boolean get() = score >= 85 && tips.none { it.weight >= 20 }
}

/** Yüzün oturması gereken hedef bölge: merkez (0..1) ve yüz genişliği (kısa kenara oranla). */
data class TargetZone(val cx: Float, val cy: Float, val widthShort: Float)

/** Kişi sekmesinde çekim mesafesi. */
enum class Framing(
    @StringRes val label: Int,
    val minW: Float, val maxW: Float,
    val minY: Float, val maxY: Float,
    val zone: TargetZone
) {
    YAKIN(R.string.frame_close, 0.25f, 0.62f, 0.32f, 0.55f, TargetZone(0.5f, 0.435f, 0.42f)),
    ORTA(R.string.frame_mid, 0.12f, 0.27f, 0.20f, 0.38f, TargetZone(0.5f, 0.29f, 0.19f)),
    UZAK(R.string.frame_far, 0.05f, 0.13f, 0.10f, 0.28f, TargetZone(0.5f, 0.19f, 0.09f));

    val spec: FaceSpec get() = FaceSpec(minW, maxW, minY, maxY, 0.5f, zone)
}

object Coach {

    private val regions = listOf(
        R.string.reg_0, R.string.reg_1, R.string.reg_2,
        R.string.reg_3, R.string.reg_4, R.string.reg_5,
        R.string.reg_6, R.string.reg_7, R.string.reg_8
    )

    /** Konum/mesafe önerilerinin id'leri (hedef çerçeve rengi için). */
    val placementIds = setOf("far", "near", "posL", "posR", "posLow", "posHigh")

    private val portraitSpec = FaceSpec(0.25f, 0.62f, 0.32f, 0.55f, 0.5f, TargetZone(0.5f, 0.435f, 0.42f))
    private val callSpec = FaceSpec(0.18f, 0.45f, 0.30f, 0.48f, 0.5f, TargetZone(0.5f, 0.39f, 0.30f))

    /** Bu mod/şablon için yüz hedefi (kırpma koordinatlarında). */
    fun spec(mode: CoachMode, framing: Framing, template: Template?): FaceSpec? = when (mode) {
        CoachMode.PORTRE -> portraitSpec
        CoachMode.GORUSME -> callSpec
        CoachMode.KISI -> template?.faceSpec ?: framing.spec
        else -> null
    }

    /** Şablonun kırpma dikdörtgeni (görüntü koordinatlarında), serbestse null. */
    fun crop(s: FrameStats, template: Template?): NRect? =
        template?.takeIf { !it.free }?.let { centerCrop(s.imageW, s.imageH, it.aw, it.ah) }

    fun evaluate(
        mode: CoachMode,
        s: FrameStats,
        tilt: Tilt,
        framing: Framing = Framing.YAKIN,
        template: Template? = null,
        look: Look? = null
    ): Guidance {
        val tips = mutableListOf<Tip>()
        val c = crop(s, template)
        val cs = if (c != null) s.inCrop(c) else s
        when (mode) {
            CoachMode.PORTRE, CoachMode.GORUSME, CoachMode.KISI ->
                faceRules(cs, tilt, tips, mode, spec(mode, framing, template)!!, template)
            CoachMode.GRUP -> groupRules(s, tilt, tips)
            CoachMode.URUN -> productRules(s, tilt, tips, template)
            CoachMode.MANZARA -> landscapeRules(s, tilt, tips)
        }
        if (look != null) LookCoach.apply(mode, cs, tilt, look, tips)
        val score = (100 - tips.sumOf { it.weight }).coerceIn(0, 100)
        return Guidance(score, tips.sortedByDescending { it.weight })
    }

    private fun r(back: Boolean, front: Int, backRes: Int) = if (back) backRes else front

    // ---------- Portre, görüntülü görüşme ve arka kamera kişi ----------

    private fun faceRules(
        s: FrameStats, tilt: Tilt, tips: MutableList<Tip>,
        mode: CoachMode, spec: FaceSpec, template: Template?
    ) {
        val back = !mode.frontCamera
        val video = mode == CoachMode.GORUSME
        val f = s.face
        if (f == null) {
            tips += Tip("noface", r(back, R.string.noface, R.string.noface_back), 100)
            return
        }

        if (f.widthFrac < spec.minW) tips += Tip("far", r(back, R.string.far, R.string.far_back), 15)
        else if (f.widthFrac > spec.maxW) tips += Tip("near", r(back, R.string.near, R.string.near_back), 15)

        val screenCx = if (back) f.cx else 1f - f.cx
        if (screenCx < spec.cx - 0.12f) tips += Tip("posL", r(back, R.string.posL, R.string.posL_back), 10)
        else if (screenCx > spec.cx + 0.12f) tips += Tip("posR", r(back, R.string.posR, R.string.posR_back), 10)

        if (f.cy > spec.maxY) tips += Tip("posLow", r(back, R.string.posLow, R.string.posLow_back), 10)
        else if (f.cy < spec.minY) tips += Tip("posHigh", r(back, R.string.posHigh, R.string.posHigh_back), 10)

        val lowAngle = if (back) -tilt.fromVertical else tilt.fromVertical
        val belowLimit = if (video) 15f else 20f
        if (lowAngle > belowLimit) {
            tips += Tip("below", r(back, R.string.below, R.string.below_back), 20)
        } else if (lowAngle < if (video) -15f else -35f) {
            tips += Tip("above", r(back, R.string.above, R.string.above_back), 10)
        }
        if (video && abs(tilt.fromVertical) in 8f..15f) tips += Tip("upright", R.string.upright, 5)

        if (f.pitch > 15f) tips += Tip("chinUp", r(back, R.string.chinUp, R.string.chinUp_back), 10)
        else if (f.pitch < -15f) tips += Tip("chinDown", r(back, R.string.chinDown, R.string.chinDown_back), 10)
        if (abs(f.yaw) > if (video) 20f else 30f) tips += Tip("yaw", r(back, R.string.yaw, R.string.yaw_back), 10)
        if (abs(f.roll) > 12f) tips += Tip("headRoll", r(back, R.string.headRoll, R.string.headRoll_back), 5)
        if (abs(tilt.roll) > 6f) tips += Tip("phoneRoll", R.string.phoneRoll, 10)

        when {
            f.luma < 75f -> tips += Tip("dark", r(back, R.string.dark, R.string.dark_back), 25)
            f.luma < 100f -> tips += Tip("dim", R.string.dim, 10)
            f.luma > 205f -> tips += Tip("bright", r(back, R.string.bright, R.string.bright_back), 20)
        }
        if (s.backgroundLuma - f.luma > 45f) {
            tips += Tip("backlit", r(back, R.string.backlit, R.string.backlit_back), 25)
        }
        val hi = max(f.leftLuma, f.rightLuma)
        var sideRatio = 0f
        if (hi > 0f) {
            sideRatio = abs(f.leftLuma - f.rightLuma) / hi
            val limit = if (video) 0.22f else 0.35f
            if (sideRatio > limit) {
                val darkSide = if (f.leftLuma < f.rightLuma) R.string.side_right else R.string.side_left
                tips += Tip("side_$darkSide", r(back, R.string.side, R.string.side_back), 15, darkSide)
            }
        }
        if (s.highClipPct > 0.08f) tips += Tip("clip", R.string.clip, 10)

        if (template != null && template.hasSafeZone) {
            if (f.top < template.safeTop || f.bottom > 1f - template.safeBottom ||
                f.left < template.safeSide || f.right > 1f - template.safeSide
            ) tips += Tip("safe", R.string.safe_face, 15)
        }

        if (template?.biometric == true) biometricRules(s, f, sideRatio, tips)

        colorRules(s, tips)
    }

    private fun biometricRules(s: FrameStats, f: FaceInfo, sideRatio: Float, tips: MutableList<Tip>) {
        val c = s.crop
        if (c != null) {
            if (c.whiteFrac < 0.80f) tips += Tip("bio_bg", R.string.bio_bg, 25)
            else if (c.bgStd > 18f) tips += Tip("bio_bgshadow", R.string.bio_bgshadow, 15)
        }
        // Yüz kutusu ≈ alnın üstünden çeneye; baş (saç ucu–çene) bunun ~1,25 katı.
        // Hedef: baş yüksekliği fotoğrafın ~%53–60'ı (60 mm'de 32–36 mm).
        val headH = (f.bottom - f.top) * 1.25f
        if (headH < 0.50f) tips += Tip("bio_small", R.string.bio_small, 15)
        else if (headH > 0.64f) tips += Tip("bio_big", R.string.bio_big, 15)
        if (abs(f.yaw) > 6f || abs(f.pitch) > 8f) tips += Tip("bio_front", R.string.bio_front, 20)
        if (abs(f.roll) > 4f) tips += Tip("bio_roll", R.string.bio_roll, 15)
        if ((f.eyesOpen ?: 1f) < 0.6f) tips += Tip("bio_eyes", R.string.bio_eyes, 20)
        if ((f.smile ?: 0f) > 0.4f) tips += Tip("bio_smile", R.string.bio_smile, 15)
        if (sideRatio in 0.12f..0.35f) tips += Tip("bio_shadow", R.string.bio_shadow, 15)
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

    private fun productRules(s: FrameStats, tilt: Tilt, tips: MutableList<Tip>, template: Template?) {
        val white = template?.whiteBg == true
        when {
            s.meanLuma < 90f -> tips += Tip("dark", R.string.p_dark, 25)
            s.meanLuma > 195f && !white -> tips += Tip("bright", R.string.p_bright, 15)
        }
        if (s.highClipPct > 0.05f && !white) tips += Tip("clip", R.string.p_clip, 15)
        if (s.lowClipPct > 0.12f) tips += Tip("shadow", R.string.p_shadow, 10)

        val c = s.crop
        if (template != null && !template.free && c != null) {
            if (white) {
                if (c.whiteFrac < 0.85f) tips += Tip("pbg", R.string.p_bg_white, 20)
                else if (c.bgStd > 15f) tips += Tip("pbgshadow", R.string.p_bg_shadow, 10)
            }
            val box = c.box
            if (box == null) {
                tips += Tip("pnone", R.string.p_none, 30)
            } else {
                val edge = 0.015f
                if (box.l < edge || box.t < edge || box.r > 1 - edge || box.b > 1 - edge) {
                    tips += Tip("pcut", R.string.p_cut, 20)
                } else if (template.minFill > 0f && c.fill < template.minFill) {
                    tips += Tip("pfill", R.string.p_fill, 15, argInt = (template.minFill * 100).roundToInt())
                }
                val pcx = (box.l + box.r) / 2f
                val pcy = (box.t + box.b) / 2f
                if (abs(pcx - 0.5f) > 0.1f || abs(pcy - 0.5f) > 0.1f) tips += Tip("pcenter", R.string.p_center, 10)
                if (template.hasSafeZone && (box.t < template.safeTop || box.b > 1 - template.safeBottom ||
                        box.l < template.safeSide || box.r > 1 - template.safeSide)
                ) tips += Tip("psafe", R.string.safe_product, 15)
            }
        } else {
            val edgeCells = s.grid.withIndex().filter { it.index != 4 }
            val darkest = edgeCells.minBy { it.value }
            val brightest = edgeCells.maxBy { it.value }
            if (brightest.value - darkest.value > 55f) {
                tips += Tip("uneven_${darkest.index}", R.string.p_uneven, 15, regions[darkest.index])
            }
        }

        if (tilt.fromVertical < 70f) {
            if (abs(tilt.roll) > 3f) tips += Tip("roll", R.string.p_roll, 10)
        } else if (tilt.fromVertical < 87f) {
            tips += Tip("flat", R.string.p_flat, 10)
        }
        colorRules(s, tips)
    }

    // ---------- Manzara ----------

    private fun landscapeRules(s: FrameStats, tilt: Tilt, tips: MutableList<Tip>) {
        if (abs(tilt.roll) > 1.5f && abs(tilt.fromVertical) < 70f) tips += Tip("l_level", R.string.l_level, 15)
        val l = s.land
        if (l != null) {
            val hy = l.horizonY
            if (hy != null && hy in 0.42f..0.58f) tips += Tip("l_mid", R.string.l_mid, 10)
            if (l.skyClip > 0.10f) tips += Tip("l_sky", R.string.l_sky, 15)
            if (l.groundMean < 60f) tips += Tip("l_ground", R.string.l_ground, 10)
            if (l.skyMean - l.groundMean > 110f) tips += Tip("l_contrast", R.string.l_contrast, 10)

            val f = s.face
            if (f != null) {
                val third = kotlin.math.min(abs(f.cx - 1f / 3f), abs(f.cx - 2f / 3f))
                if (third > 0.1f) tips += Tip("l_person", R.string.l_person, 10)
                if (hy != null && hy in f.top..(f.top + (f.bottom - f.top) * 0.6f)) {
                    tips += Tip("l_head", R.string.l_head, 10)
                }
                if (f.luma < 80f && l.skyMean > 170f) tips += Tip("l_face_dark", R.string.l_face_dark, 15)
            }
        }
        if (s.meanLuma < 50f) tips += Tip("l_dark", R.string.l_dark, 15)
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

    fun reset() {
        tracks.clear()
        ema = -1f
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
