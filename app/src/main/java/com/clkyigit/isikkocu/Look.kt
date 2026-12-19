package com.clkyigit.isikkocu

import androidx.annotation.StringRes
import kotlin.math.abs
import kotlin.math.max

/** Pro: kişinin nasıl görüneceği (çekim koçluğu). */
enum class BodyLook(@StringRes val label: Int, @StringRes val pose: Int?) {
    NATURAL(R.string.lk_natural, null),
    SLIM(R.string.lk_slim, R.string.lk_slim_pose),
    FULL(R.string.lk_full, R.string.lk_full_pose),
    MUSCULAR(R.string.lk_musc, R.string.lk_musc_pose)
}

enum class HeightLook(@StringRes val label: Int, @StringRes val pose: Int?) {
    NATURAL(R.string.lk_natural, null),
    TALL(R.string.lk_tall, R.string.lk_tall_pose),
    SHORT(R.string.lk_short, R.string.lk_short_pose)
}

data class Look(
    val body: BodyLook = BodyLook.NATURAL,
    val height: HeightLook = HeightLook.NATURAL,
    val zoom: Float? = null
) {
    val active get() = body != BodyLook.NATURAL || height != HeightLook.NATURAL
}

object LookCoach {
    /** Görünüm seçeneklerinin anlamlı olduğu sekmeler. */
    fun supports(mode: CoachMode) =
        mode == CoachMode.PORTRE || mode == CoachMode.KISI || mode == CoachMode.MANZARA

    /** Boy seçeneği yalnız arka kamerada (kişinin tamamı kadrajdayken) anlamlı. */
    fun supportsHeight(mode: CoachMode) = supports(mode) && !mode.frontCamera

    /**
     * Seçilen görünüme göre açı, poz, ışık ve yakınlaştırma önerileri.
     * Çakışan genel öneriler (açı, dikey konum, yan ışık) burada yönetildiği için çıkarılır.
     */
    fun apply(mode: CoachMode, s: FrameStats, tilt: Tilt, look: Look, tips: MutableList<Tip>) {
        if (!look.active || !supports(mode)) return
        val f = s.face ?: return
        val back = !mode.frontCamera
        val height = if (supportsHeight(mode)) look.height else HeightLook.NATURAL

        // + : telefon aşağıda, yukarı bakıyor (alt açı); - : telefon yukarıda, aşağı bakıyor
        val up = if (back) -tilt.fromVertical else tilt.fromVertical
        val hi = max(f.leftLuma, f.rightLuma)
        val side = if (hi > 0f) abs(f.leftLuma - f.rightLuma) / hi else 0f
        val zoom = look.zoom

        tips.removeAll { it.id == "below" || it.id == "above" }
        if (height != HeightLook.NATURAL) tips.removeAll { it.id == "posLow" || it.id == "posHigh" }
        if (look.body == BodyLook.SLIM || look.body == BodyLook.MUSCULAR) tips.removeAll { it.id.startsWith("side_") }

        // Boy, açıyı belirler; seçiliyse vücut seçeneğinin açı önerisi atlanır
        when (height) {
            HeightLook.TALL -> {
                if (up < 5f) tips += Tip("lk_tall_low", R.string.lk_tall_low, 15)
                else if (up > 30f) tips += Tip("lk_tall_toolow", R.string.lk_tall_toolow, 10)
                if (f.cy > 0.25f) tips += Tip("lk_tall_frame", R.string.lk_tall_frame, 10)
            }
            HeightLook.SHORT -> {
                if (up > -8f) tips += Tip("lk_short_high", R.string.lk_short_high, 15)
                if (f.cy < 0.30f) tips += Tip("lk_short_frame", R.string.lk_short_frame, 10)
            }
            HeightLook.NATURAL -> Unit
        }
        val angleFree = height == HeightLook.NATURAL

        when (look.body) {
            BodyLook.SLIM -> {
                if (angleFree) {
                    if (up > -5f) tips += Tip("lk_slim_high", r(back, R.string.lk_slim_high, R.string.lk_slim_high_back), 15)
                    else if (up < -30f) tips += Tip("lk_slim_toohigh", R.string.lk_slim_toohigh, 10)
                }
                if (abs(f.yaw) < 10f) tips += Tip("lk_slim_turn", r(back, R.string.lk_slim_turn, R.string.lk_slim_turn_back), 10)
                if (side < 0.10f) tips += Tip("lk_slim_light", R.string.lk_slim_light, 8)
                if (back && zoom != null && zoom < 1.8f) tips += Tip("lk_slim_zoom", R.string.lk_slim_zoom, 10)
                if (!back && f.widthFrac > 0.50f) tips += Tip("lk_slim_far", R.string.lk_slim_far, 10)
            }
            BodyLook.FULL -> {
                if (angleFree && up < -8f) tips += Tip("lk_full_level", R.string.lk_full_level, 15)
                if (abs(f.yaw) > 12f) tips += Tip("lk_full_front", r(back, R.string.lk_full_front, R.string.lk_full_front_back), 10)
                if (side > 0.20f) tips += Tip("lk_full_light", R.string.lk_full_light, 10)
                if (back && zoom != null && zoom > 1.3f) tips += Tip("lk_full_zoom", R.string.lk_full_zoom, 10)
            }
            BodyLook.MUSCULAR -> {
                if (side < 0.18f) tips += Tip("lk_musc_light", R.string.lk_musc_light, 15)
                if (angleFree && up < 0f) tips += Tip("lk_musc_low", r(back, R.string.lk_musc_low, R.string.lk_musc_low_back), 10)
                if (f.luma > 185f) tips += Tip("lk_musc_bright", R.string.lk_musc_bright, 8)
            }
            BodyLook.NATURAL -> Unit
        }
    }

    private fun r(back: Boolean, front: Int, backRes: Int) = if (back) backRes else front
}
