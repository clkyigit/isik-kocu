package com.clkyigit.isikkocu

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class CoachMode(val title: String, val frontCamera: Boolean, val needsFace: Boolean) {
    PORTRE("Portre", true, true),
    GORUSME("Görüşme", true, true),
    URUN("Ürün", false, false),
    KISI("Kişi", false, true)   // arka kamerayla başkasını çekmek
}

/** roll: telefonun yana yatması (°). fromVertical: 0 = dik, +90 = ekran yukarı yatay. */
data class Tilt(val roll: Float = 0f, val fromVertical: Float = 0f)

data class Tip(val id: String, val text: String, val weight: Int)

data class Guidance(val score: Int, val tips: List<Tip>) {
    val ready: Boolean get() = score >= 85 && tips.none { it.weight >= 20 }
}

object Coach {

    private val regions = listOf(
        "sol üst", "üst", "sağ üst",
        "sol", "orta", "sağ",
        "sol alt", "alt", "sağ alt"
    )

    fun evaluate(mode: CoachMode, s: FrameStats, tilt: Tilt): Guidance {
        val tips = mutableListOf<Tip>()
        when (mode) {
            CoachMode.PORTRE -> faceRules(s, tilt, tips, video = false, back = false)
            CoachMode.GORUSME -> faceRules(s, tilt, tips, video = true, back = false)
            CoachMode.KISI -> faceRules(s, tilt, tips, video = false, back = true)
            CoachMode.URUN -> productRules(s, tilt, tips)
        }
        val score = (100 - tips.sumOf { it.weight }).coerceIn(0, 100)
        return Guidance(score, tips.sortedByDescending { it.weight })
    }

    // ---------- Portre, görüntülü görüşme ve arka kamera kişi ----------

    /**
     * back = false: ön kamera, kullanıcı kendini çekiyor, önizleme ayna gibi.
     * back = true : arka kamera, kullanıcı başkasını çekiyor; tavsiyeler fotoğrafçıya.
     */
    private fun faceRules(s: FrameStats, tilt: Tilt, tips: MutableList<Tip>, video: Boolean, back: Boolean) {
        val f = s.face
        if (f == null) {
            tips += Tip("noface", if (back) "Kişinin yüzünü kadraja al" else "Yüzünü kadraja al", 100)
            return
        }

        // Mesafe
        val (minW, maxW) = if (video) 0.18f to 0.45f else 0.25f to 0.62f
        if (f.widthFrac < minW) tips += Tip("far", if (back) "Kişiye biraz yaklaş" else "Biraz yaklaş", 15)
        else if (f.widthFrac > maxW) tips += Tip("near", if (back) "Kişiden biraz uzaklaş" else "Biraz uzaklaş", 15)

        // Yatay konum (ekrana göre). Ön kamerada önizleme aynalı, arka kamerada değil.
        val screenCx = if (back) f.cx else 1f - f.cx
        if (screenCx < 0.38f) {
            tips += Tip("posL", if (back) "Kişi solda kaldı — telefonu biraz sola çevir" else "Yüzün solda kaldı — biraz sağa kay", 10)
        } else if (screenCx > 0.62f) {
            tips += Tip("posR", if (back) "Kişi sağda kaldı — telefonu biraz sağa çevir" else "Yüzün sağda kaldı — biraz sola kay", 10)
        }

        // Dikey konum (görüşmede gözler üst üçte bir çizgisine yakın olmalı)
        val (minY, maxY) = if (video) 0.30f to 0.48f else 0.32f to 0.55f
        if (f.cy > maxY) {
            tips += Tip("posLow", if (back) "Kişi kadrajda aşağıda — telefonu hafifçe aşağı eğ" else "Yüzün kadrajda aşağıda — telefonu biraz indir", 10)
        } else if (f.cy < minY) {
            tips += Tip("posHigh", if (back) "Kişi kadrajda yukarıda — telefonu hafifçe yukarı eğ" else "Yüzün kadrajda yukarıda — telefonu biraz kaldır", 10)
        }

        // Kamera açısı. Ön kamerada alttan çekimde ekran yukarı bakar (+),
        // arka kamerada kamera yukarı bakarken ekran aşağı döner (-).
        val lowAngle = if (back) -tilt.fromVertical else tilt.fromVertical
        val belowLimit = if (video) 15f else 20f
        if (lowAngle > belowLimit) {
            tips += Tip("below", if (back) "Alttan çekiyorsun — telefonu kişinin göz hizasına kaldır" else "Kamera alttan bakıyor — telefonu göz hizasına kaldır", 20)
        } else if (lowAngle < if (video) -15f else -35f) {
            tips += Tip("above", if (back) "Çok tepeden — eğil ya da telefonu indir" else "Çok tepeden — telefonu biraz indir", 10)
        }
        if (video && abs(tilt.fromVertical) in 8f..15f) {
            tips += Tip("upright", "Telefonu/ekranı biraz daha dik tut", 5)
        }

        // Baş pozisyonu
        if (f.pitch > 15f) tips += Tip("chinUp", if (back) "Kişi çenesini hafifçe indirsin" else "Çeneni hafifçe indir", 10)
        else if (f.pitch < -15f) tips += Tip("chinDown", if (back) "Kişi çenesini hafifçe kaldırsın" else "Çeneni hafifçe kaldır", 10)
        if (abs(f.yaw) > if (video) 20f else 30f) {
            tips += Tip("yaw", if (back) "Kişi kameraya biraz daha dönsün" else "Kameraya biraz daha dön", 10)
        }
        if (abs(f.roll) > 12f) tips += Tip("headRoll", if (back) "Kişi başını dik tutsun" else "Başını dik tut", 5)
        if (abs(tilt.roll) > 6f) tips += Tip("phoneRoll", "Telefonu yana yatırma", 10)

        // Işık
        when {
            f.luma < 75f -> tips += Tip("dark", if (back) "Yüz karanlık — kişiyi ışığa yaklaştır ya da pencereye döndür" else "Yüz karanlık — ışığa yaklaş ya da pencereye dön", 25)
            f.luma < 100f -> tips += Tip("dim", "Yüz biraz loş — ışığı artır", 10)
            f.luma > 205f -> tips += Tip("bright", if (back) "Yüz çok parlak — kişiyi doğrudan ışıktan biraz uzaklaştır" else "Yüz çok parlak — doğrudan ışıktan biraz uzaklaş", 20)
        }
        if (s.backgroundLuma - f.luma > 45f) {
            tips += Tip("backlit", if (back) "Kişinin arkasında ışık var — ışık kaynağını kendi arkana al" else "Arkadan ışık var — ışık kaynağına doğru dön", 25)
        }
        val hi = max(f.leftLuma, f.rightLuma)
        if (hi > 0f) {
            val ratio = abs(f.leftLuma - f.rightLuma) / hi
            val limit = if (video) 0.22f else 0.35f
            if (ratio > limit) {
                // Aynalanmamış görüntüde sol yarı = kişinin SAĞ yanağı (iki kamerada da)
                val darkSide = if (f.leftLuma < f.rightLuma) "sağ" else "sol"
                tips += Tip(
                    "side_$darkSide",
                    if (back) "Kişinin yüzünün $darkSide tarafı karanlık — kişiyi ışığa biraz döndür ya da o tarafa beyaz bir yüzey tut"
                    else "Yüzünün $darkSide tarafı karanlık — ışığa biraz dön ya da o tarafa beyaz bir yüzey koy",
                    15
                )
            }
        }
        if (s.highClipPct > 0.08f) tips += Tip("clip", "Bembeyaz yanık bölgeler var — ışığı yumuşat", 10)
        colorRules(s, tips)
    }

    // ---------- Ürün ----------

    private fun productRules(s: FrameStats, tilt: Tilt, tips: MutableList<Tip>) {
        when {
            s.meanLuma < 90f -> tips += Tip("dark", "Sahne karanlık — ışık ekle", 25)
            s.meanLuma > 195f -> tips += Tip("bright", "Sahne çok parlak — ışığı azalt", 15)
        }
        if (s.highClipPct > 0.05f) tips += Tip("clip", "Yanık bölgeler var — ışığı perde/aydınger ile yumuşat", 15)
        if (s.lowClipPct > 0.12f) tips += Tip("shadow", "Gölgeler çok koyu — karşı tarafa beyaz karton koy", 10)

        // Işık dağılımı: ürün genelde ortada, o yüzden kenar hücrelere bakılır
        val edge = s.grid.withIndex().filter { it.index != 4 }
        val darkest = edge.minBy { it.value }
        val brightest = edge.maxBy { it.value }
        if (brightest.value - darkest.value > 55f) {
            tips += Tip("uneven_${darkest.index}", "Işık düzensiz — ${regions[darkest.index]} taraf karanlık", 15)
        }

        // Düzlük: dik (karşıdan) ya da yatay (tepeden) çekim
        if (tilt.fromVertical < 70f) {
            if (abs(tilt.roll) > 3f) {
                tips += Tip("roll", "Telefonu yana yatırma — su terazisini düzle", 10)
            }
        } else if (tilt.fromVertical < 87f) {
            tips += Tip("flat", "Tepeden çekim için telefonu tam yatay tut", 10)
        }
        colorRules(s, tips)
    }

    private fun colorRules(s: FrameStats, tips: MutableList<Tip>) {
        if (s.warmth > 15f) tips += Tip("warm", "Işık çok sarı — gün ışığı ya da beyaz ışık dene", 5)
        else if (s.warmth < -12f) tips += Tip("cold", "Işık çok mavi/soğuk", 5)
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
                // Kısa bir kesintiden sonra sayaç baştan başlar (görünürlük korunur)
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
    if (samples.isEmpty()) return CheckResult(0, listOf(Tip("none", "Yüz algılanamadı, tekrar dene", 0)))
    val avg = samples.map { it.score }.average().roundToInt()
    val tips = samples.flatMap { it.tips }
        .groupBy { it.id }
        .filter { it.value.size >= samples.size * 0.4 }
        .map { it.value.last() }
        .sortedByDescending { it.weight }
        .take(4)
    return CheckResult(avg, tips)
}
