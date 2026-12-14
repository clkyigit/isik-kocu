package com.clkyigit.isikkocu

import androidx.annotation.StringRes

/** 0..1 normalize dikdörtgen (dik görüntüye göre). */
data class NRect(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w: Float get() = r - l
    val h: Float get() = b - t
}

/** Görüntünün ortasından, verilen en-boy oranındaki en büyük kırpma. */
fun centerCrop(imgW: Int, imgH: Int, aw: Int, ah: Int): NRect {
    val imgAspect = imgW.toFloat() / imgH
    val a = aw.toFloat() / ah
    return if (a > imgAspect) {
        val h = imgAspect / a
        NRect(0f, (1 - h) / 2, 1f, (1 + h) / 2)
    } else {
        val w = a / imgAspect
        NRect((1 - w) / 2, 0f, (1 + w) / 2, 1f)
    }
}

/** Yüzün kadrajdaki hedefi: genişlik (kısa kenara oranla) ve merkez aralıkları. */
data class FaceSpec(
    val minW: Float, val maxW: Float,
    val minY: Float, val maxY: Float,
    val cx: Float,
    val zone: TargetZone
)

enum class TemplateKind { PERSON, PRODUCT }

/**
 * Platform şablonları. aw/ah = en-boy oranı (0 = serbest).
 * Güvenli bölgeler: uygulamanın kendi yazı/butonlarının kapladığı kenar payları (kadraj oranı).
 *  - Instagram Story/Reels: üst %14, alt %35, yanlar %6 (Meta'nın yayımladığı değerler)
 *  - TikTok: 1080x1920'de üst 240, alt 660, yanlar 120 px
 */
enum class Template(
    @StringRes val label: Int,
    val kind: TemplateKind,
    val aw: Int,
    val ah: Int,
    val safeTop: Float = 0f,
    val safeBottom: Float = 0f,
    val safeSide: Float = 0f,
    val round: Boolean = false,
    val faceSpec: FaceSpec? = null,   // null = çekim mesafesi seçimi (Yakın/Orta/Uzak) kullanılır
    val whiteBg: Boolean = false,
    val minFill: Float = 0f,
    val biometric: Boolean = false
) {
    P_FREE(R.string.t_free, TemplateKind.PERSON, 0, 0),
    IG_POST(R.string.t_ig_post, TemplateKind.PERSON, 4, 5),
    IG_STORY(R.string.t_ig_story, TemplateKind.PERSON, 9, 16, safeTop = 0.14f, safeBottom = 0.35f, safeSide = 0.06f),
    TIKTOK(R.string.t_tiktok, TemplateKind.PERSON, 9, 16, safeTop = 0.125f, safeBottom = 0.344f, safeSide = 0.111f),
    LINKEDIN(
        R.string.t_linkedin, TemplateKind.PERSON, 1, 1, round = true,
        faceSpec = FaceSpec(0.36f, 0.56f, 0.38f, 0.52f, 0.5f, TargetZone(0.5f, 0.45f, 0.45f))
    ),
    YOUTUBE(
        R.string.t_youtube, TemplateKind.PERSON, 16, 9,
        faceSpec = FaceSpec(0.22f, 0.48f, 0.30f, 0.60f, 0.33f, TargetZone(0.33f, 0.45f, 0.34f))
    ),
    BIOMETRIC(
        R.string.t_biometric, TemplateKind.PERSON, 5, 6, whiteBg = true, biometric = true,
        faceSpec = FaceSpec(0.40f, 0.75f, 0.40f, 0.56f, 0.5f, TargetZone(0.5f, 0.47f, 0.56f))
    ),

    PR_FREE(R.string.t_free, TemplateKind.PRODUCT, 0, 0),
    AMAZON(R.string.t_amazon, TemplateKind.PRODUCT, 1, 1, whiteBg = true, minFill = 0.85f),
    TRENDYOL(R.string.t_trendyol, TemplateKind.PRODUCT, 2, 3, whiteBg = true, minFill = 0.80f),
    MARKET_SQ(R.string.t_market_sq, TemplateKind.PRODUCT, 1, 1, whiteBg = true, minFill = 0.80f),
    PR_IG_POST(R.string.t_ig_post, TemplateKind.PRODUCT, 4, 5),
    PR_IG_STORY(R.string.t_ig_story, TemplateKind.PRODUCT, 9, 16, safeTop = 0.14f, safeBottom = 0.35f, safeSide = 0.06f);

    val free: Boolean get() = aw == 0
    val hasSafeZone: Boolean get() = safeTop > 0f || safeBottom > 0f || safeSide > 0f

    companion object {
        fun of(kind: TemplateKind) = entries.filter { it.kind == kind }
    }
}
